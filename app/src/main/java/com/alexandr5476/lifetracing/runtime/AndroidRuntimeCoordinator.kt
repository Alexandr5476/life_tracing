package com.alexandr5476.lifetracing.runtime

import android.util.Log
import com.alexandr5476.lifetracing.data.persistence.LiveSessionRepository
import com.alexandr5476.lifetracing.data.persistence.PreviewRepository
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.LiveControl
import com.alexandr5476.lifetracing.domain.MonotonicClock
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineKind
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.RuntimeReconciliationResult
import com.alexandr5476.lifetracing.domain.WallClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** Read the localized one-off title when a command actually needs it, including in a cold process. */
internal class RuntimeCommands(
    val repository: PreviewRepository,
    val lossTitle: () -> String,
)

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
    private val commands: RuntimeCommands? = null,
) {
    internal val preview: PreviewRepository? get() = commands?.repository

    private fun advanceMeasurement() {
        commands?.run { repository.reconcileMeasurement(wallClock.now(), lossTitle(), ZoneId.systemDefault()) }
    }

    private fun nextDeadline(
        runtime: ActiveRuntime?,
        includeDueDisplay: Boolean = false,
    ): RuntimeDeadline? {
        val overtime =
            runtime?.let(RuntimeDisplayBaseline::overtimeBoundary)?.takeIf {
                (includeDueDisplay || it.at > wallClock.now()) && mayNotify()
            }
        return listOfNotNull(
            runtime?.let(NextRuntimeDeadlineResolver::resolve),
            preview?.measurementDeadline(),
            overtime,
        ).minByOrNull { it.at }
    }

    private fun mayNotify(): Boolean {
        var allowed = false
        bestEffort("runtime_notification_failed") { allowed = notificationPublisher.canPostRuntimeNotifications() }
        return allowed
    }

    internal suspend fun awaitNotificationDelivery() = notificationPublisher.awaitDelivery()

    internal suspend fun currentForNavigation(): ActiveRuntime? =
        withContext(Dispatchers.IO) {
            mutationGate.admit().run { mutex.withLock { loadRuntime() } }
        }

    /** Both phone and bridged actions queue with the screen and alarms. Never await a second gate here. */
    internal suspend fun onNotification(
        expected: RuntimeDisplayIdentity,
        action: LiveControl?,
    ) {
        val admission = requireNotNull(mutationGate.admit { wallClock.now() })
        admission.turn.run {
            mutex.withLock {
                if (action == null) {
                    restoreDismissed(expected)
                    return@withLock
                }
                val source = commands ?: return@withLock
                val result =
                    source.repository.controls.perform(
                        expected,
                        action,
                        admission.command,
                        source.lossTitle(),
                        ZoneId.systemDefault(),
                    ) ?: return@withLock
                advanceMeasurement()
                finishEvent(loadRuntime(), result.latestDeadline)
            }
        }
    }

    private fun restoreDismissed(expected: RuntimeDisplayIdentity) {
        if (!mayNotify()) return
        val current = loadRuntime()?.takeIf(expected::matches) ?: return
        if (nextDeadline(current)?.at?.let { it <= wallClock.now() } == true) {
            reconcileAndScheduleLocked(emitFeedback = true)
            invalidateSemanticState()
        } else {
            publishNotification(current, null)
        }
    }

    internal suspend fun setMeasurement(enabled: Boolean) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            mutationGate.admit().run {
                mutex.withLock {
                    commands?.run {
                        repository.setMeasurement(
                            enabled,
                            wallClock.now(),
                            lossTitle(),
                            ZoneId.systemDefault(),
                        )
                    }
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

    internal constructor(
        repository: LiveSessionRepository,
        wallClock: WallClock,
        monotonicClock: MonotonicClock,
        scheduler: RuntimeDeadlineScheduler,
        localDeadlineDriver: InProcessRuntimeDeadlineDriver,
        feedbackDispatcher: RuntimeFeedbackDispatcher,
        notificationPublisher: RuntimeNotificationPublisher,
        commands: RuntimeCommands? = null,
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
        commands = commands,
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
                val deadline = nextDeadline(runtime)
                when {
                    deadline == null -> cancelAlarm()
                    deadline.at > wallClock.now() -> scheduleAlarm(deadline)
                }
                publishNotification(runtime, null)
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

    /** A language change can update a posted control even with no open Activity. Alarms retain their turn. */
    internal suspend fun onLanguageChanged() {
        mutationGate.admit().run {
            mutex.withLock {
                if (mayNotify()) publishNotification(loadRuntime(), null)
            }
        }
    }

    /** Refresh labels against the current slot without advancing measurement or resetting any clocks. */
    internal suspend fun onActivityRenamed(source: ActivityTemplateId) {
        mutationGate.admit().run {
            mutex.withLock {
                when (val active = loadRuntime()) {
                    is ActiveActivityRuntime -> {
                        if (active.snapshot.sourceTemplateId != source) return@withLock
                        publishNotification(active, null)
                    }
                    is ActiveSequenceRuntime -> {
                        if (active.activitySnapshots.values.none { it.sourceTemplateId == source }) return@withLock
                        val step = active.notificationStep()
                        if (step != null &&
                            active.activitySnapshots.getValue(step.activitySnapshotId).sourceTemplateId == source
                        ) {
                            publishNotification(active, null)
                        }
                    }
                    null -> return@withLock
                }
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
                val displayOnly = expected.kind == RuntimeDeadlineKind.OVERTIME_DISPLAY
                val current = nextDeadline(before, includeDueDisplay = displayOnly)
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
                if (displayOnly) {
                    schedule(before)
                    publishNotification(before, null)
                    return@withLock
                }
                val result = reconcile(now)
                advanceMeasurement()
                val runtime = loadRuntime()
                val latest = result.appliedEvents.maxByOrNull { it.deadline.at }
                finishEvent(runtime, latest)
            }
        }
    }

    private fun finishEvent(
        runtime: ActiveRuntime?,
        latest: RuntimeDeadlineFeedback?,
    ) {
        schedule(runtime)
        latest?.let { bestEffort("runtime_feedback_failed") { feedbackDispatcher.dispatch(it) } }
        publishNotification(runtime, latest)
        invalidateSemanticState()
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
    ) = bestEffort("runtime_notification_failed") {
        if (completion == null) {
            // State refresh (including app startup) may clear controls, never an unacknowledged alarm.
            notificationPublisher.synchronize(runtime)
        } else {
            notificationPublisher.publish(runtime, completion)
        }
    }

    private fun invalidateSemanticState() {
        mutableSemanticGeneration.value = Math.incrementExact(mutableSemanticGeneration.value)
    }

    private fun bestEffort(
        failureMessage: String,
        effect: () -> Unit,
    ) = runtimeEffect(failureMessage, log, effect)

    private companion object {
        const val TAG = "LifeTracingRuntime"
    }
}

// Platform effects are isolated. Never place durable writes or domain commands in this block.
@Suppress("TooGenericExceptionCaught")
internal fun runtimeEffect(
    failureMessage: String,
    log: (String) -> Unit,
    effect: () -> Unit,
) {
    try {
        effect()
    } catch (error: RuntimeException) {
        log("$failureMessage type=${error::class.java.simpleName}")
    }
}
