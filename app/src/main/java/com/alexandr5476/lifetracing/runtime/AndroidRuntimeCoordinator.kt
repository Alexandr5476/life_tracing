package com.alexandr5476.lifetracing.runtime

import android.util.Log
import com.alexandr5476.lifetracing.data.persistence.LiveSessionRepository
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.MonotonicClock
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeReconciliationResult
import com.alexandr5476.lifetracing.domain.WallClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Suppress("LongParameterList", "TooManyFunctions") // Production dependencies stay explicit; tests replace boundaries.
class AndroidRuntimeCoordinator internal constructor(
    private val loadRuntime: () -> ActiveRuntime?,
    private val reconcile: (java.time.Instant) -> RuntimeReconciliationResult,
    private val wallClock: WallClock,
    monotonicClock: MonotonicClock,
    private val scheduler: RuntimeDeadlineScheduler,
    private val localDeadlineDriver: InProcessRuntimeDeadlineDriver,
    private val feedbackDispatcher: RuntimeFeedbackDispatcher,
    private val notificationPublisher: RuntimeNotificationPublisher,
    private val log: (String) -> Unit,
    internal val mutationGate: RuntimeMutationGate = RuntimeMutationGate(),
) {
    internal var preview: com.alexandr5476.lifetracing.data.persistence.PreviewRepository? = null
    internal var lossTitle: () -> String = { "Потеря времени" }

    private fun advanceMeasurement() {
        preview?.reconcileMeasurement(wallClock.now(), lossTitle(), java.time.ZoneId.systemDefault())
    }

    private fun nextDeadline(runtime: ActiveRuntime?): RuntimeDeadline? =
        listOfNotNull(
            runtime?.let(NextRuntimeDeadlineResolver::resolve),
            preview?.measurementDeadline(),
        ).minByOrNull { it.at }

    internal suspend fun setMeasurement(enabled: Boolean) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            mutationGate.admit().run {
                mutex.withLock {
                    preview?.setMeasurement(enabled, wallClock.now(), lossTitle(), java.time.ZoneId.systemDefault())
                    reconcileAndScheduleLocked(false)
                    invalidateSemanticState()
                }
            }
        }
    }

    private val mutex = Mutex()
    private val mutableSemanticGeneration = MutableStateFlow(0L)
    val semanticGeneration: StateFlow<Long> = mutableSemanticGeneration.asStateFlow()
    val clockAnchor = RuntimeClockAnchor(wallClock, monotonicClock)

    @Volatile
    var displayBaseline: RuntimeDisplayBaseline? = null
        private set

    constructor(
        repository: LiveSessionRepository,
        wallClock: WallClock,
        monotonicClock: MonotonicClock,
        scheduler: RuntimeDeadlineScheduler,
        localDeadlineDriver: InProcessRuntimeDeadlineDriver,
        feedbackDispatcher: RuntimeFeedbackDispatcher,
        notificationPublisher: RuntimeNotificationPublisher,
    ) : this(
        repository::getActiveRuntime,
        repository::reconcileActiveSession,
        wallClock,
        monotonicClock,
        scheduler,
        localDeadlineDriver,
        feedbackDispatcher,
        notificationPublisher,
        { Log.i(TAG, it) },
    )

    suspend fun recoverAndSchedule() {
        mutationGate.admit().run {
            mutex.withLock {
                reconcileAndScheduleLocked(emitFeedback = false)
                invalidateSemanticState()
            }
        }
    }

    /** Permission results and external returns update advisory effects from current durable state. */
    internal suspend fun onAuthorizationBoundary() {
        mutationGate.admit().run {
            mutex.withLock {
                val runtime = loadRuntime()
                val deadline = runtime?.let(NextRuntimeDeadlineResolver::resolve)
                when {
                    deadline == null -> cancelAlarm()
                    deadline.at > wallClock.now() -> scheduleAlarm(deadline)
                }
                bestEffort("runtime_notification_failed") { notificationPublisher.synchronize(runtime) }
            }
        }
    }

    suspend fun onForeground() {
        mutationGate.admit().run {
            mutex.withLock {
                clockAnchor.reset()
                reconcileAndScheduleLocked(emitFeedback = true)
                invalidateSemanticState()
            }
        }
    }

    suspend fun onSystemTimeChanged() {
        mutationGate.admit().run {
            mutex.withLock {
                localDeadlineDriver.cancel()
                cancelAlarm()
                clockAnchor.reset()
                reconcileAndScheduleLocked(emitFeedback = false)
                invalidateSemanticState()
            }
        }
    }

    suspend fun onBootCompleted() {
        mutationGate.admit().run {
            mutex.withLock {
                clockAnchor.reset()
                reconcileAndScheduleLocked(emitFeedback = false)
                invalidateSemanticState()
            }
        }
    }

    suspend fun onRuntimeStateChanged() {
        mutationGate.admit().run {
            mutex.withLock {
                advanceMeasurement()
                val runtime = loadRuntime()
                schedule(runtime)
                publishNotification(runtime, null)
                invalidateSemanticState()
            }
        }
    }

    suspend fun onDeadlineSignal(expected: RuntimeDeadline) {
        mutationGate.admit().run {
            mutex.withLock {
                val before = loadRuntime()
                val current = nextDeadline(before)
                val now = wallClock.now()
                val elapsedNow = clockAnchor.elapsedRealtimeNow()
                if (current != expected || now < expected.at) {
                    log("stale_runtime_deadline_signal_ignored kind=${expected.kind}")
                    if (current != null &&
                        now < current.at &&
                        clockAnchor.snapshot().elapsedAt(current.at) <= elapsedNow
                    ) {
                        clockAnchor.reset(now, elapsedNow)
                    }
                    schedule(before)
                    return@withLock
                }
                val result = reconcile(now)
                advanceMeasurement()
                val runtime = loadRuntime()
                val latest = result.appliedEvents.maxByOrNull { it.deadline.at }
                schedule(runtime)
                latest?.let { bestEffort("runtime_feedback_failed") { feedbackDispatcher.dispatch(it) } }
                publishNotification(runtime, latest)
                invalidateSemanticState()
            }
        }
    }

    private fun reconcileAndScheduleLocked(emitFeedback: Boolean) {
        log("runtime_recovery_started")
        val result = reconcile(wallClock.now())
        advanceMeasurement()
        val runtime = loadRuntime()
        val latest = result.appliedEvents.maxByOrNull { it.deadline.at }
        schedule(runtime)
        if (emitFeedback) latest?.let { bestEffort("runtime_feedback_failed") { feedbackDispatcher.dispatch(it) } }
        publishNotification(runtime, latest.takeIf { emitFeedback })
    }

    private fun schedule(runtime: ActiveRuntime?) {
        val anchor = clockAnchor.snapshot()
        val elapsedNow = clockAnchor.elapsedRealtimeNow()
        displayBaseline = runtime?.let { RuntimeDisplayBaseline.capture(it, anchor, elapsedNow) }
        val deadline = nextDeadline(runtime)
        if (deadline == null) {
            localDeadlineDriver.cancel()
            cancelAlarm()
        } else {
            localDeadlineDriver.arm(deadline, anchor, ::onDeadlineSignal)
            scheduleAlarm(deadline)
        }
    }

    // Every boundary can replace the same slot. A past request cannot establish that it still exists.
    private fun scheduleAlarm(deadline: RuntimeDeadline) =
        bestEffort("runtime_alarm_schedule_failed") { scheduler.schedule(deadline) }

    private fun cancelAlarm() = bestEffort("runtime_alarm_cancel_failed") { scheduler.cancel() }

    private fun publishNotification(
        runtime: ActiveRuntime?,
        completion: RuntimeDeadlineFeedback?,
    ) = bestEffort("runtime_notification_failed") { notificationPublisher.publish(runtime, completion) }

    private fun invalidateSemanticState() {
        mutableSemanticGeneration.value = Math.incrementExact(mutableSemanticGeneration.value)
    }

    // Platform effects are isolated; durable/domain work stays outside this block.
    @Suppress("TooGenericExceptionCaught")
    private fun bestEffort(
        failureMessage: String,
        effect: () -> Unit,
    ) {
        try {
            effect()
        } catch (error: RuntimeException) {
            log("$failureMessage type=${error::class.java.simpleName}")
        }
    }

    private companion object {
        const val TAG = "LifeTracingRuntime"
    }
}
