package com.alexandr5476.lifetracing.runtime

import android.util.Log
import com.alexandr5476.lifetracing.data.persistence.LiveSessionRepository
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSession
import com.alexandr5476.lifetracing.domain.MonotonicClock
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeReconciliationResult
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.WallMonotonicAnchor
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
    private val mutex = Mutex()
    private val mutableSemanticGeneration = MutableStateFlow(0L)
    val semanticGeneration: StateFlow<Long> = mutableSemanticGeneration.asStateFlow()
    val clockAnchor = RuntimeClockAnchor(wallClock, monotonicClock)

    private var alarm: ArmedRuntimeAlarm? = null
    private var localArm: Pair<RuntimeDeadline, WallMonotonicAnchor>? = null
    private var notification: RuntimeNotificationProjection? = null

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
                reconcileAndScheduleLocked(PlatformBoundary.AUTHORIZATION)
                invalidateSemanticState()
            }
        }
    }

    /** Permission results and external returns update advisory effects from current durable state. */
    internal suspend fun onAuthorizationBoundary() {
        mutationGate.admit().run {
            mutex.withLock {
                val runtime = loadRuntime()
                val future = runtime?.let(NextRuntimeDeadlineResolver::resolve)?.takeIf { it.at > wallClock.now() }
                if (future != null) {
                    bestEffort("runtime_alarm_failed") { scheduleAlarm(future, PlatformBoundary.AUTHORIZATION) }
                }
                if (runtime != null) publishNotification(runtime, null, PlatformBoundary.AUTHORIZATION)
            }
        }
    }

    suspend fun onForeground() {
        mutationGate.admit().run {
            mutex.withLock {
                clockAnchor.reset()
                reconcileAndScheduleLocked(PlatformBoundary.FOREGROUND)
                invalidateSemanticState()
            }
        }
    }

    suspend fun onSystemTimeChanged() {
        mutationGate.admit().run {
            mutex.withLock {
                localDeadlineDriver.cancel()
                localArm = null
                scheduler.cancel()
                alarm = null
                clockAnchor.reset()
                reconcileAndScheduleLocked()
                invalidateSemanticState()
            }
        }
    }

    suspend fun onBootCompleted() {
        mutationGate.admit().run {
            mutex.withLock {
                clockAnchor.reset()
                reconcileAndScheduleLocked()
                invalidateSemanticState()
            }
        }
    }

    suspend fun onRuntimeStateChanged() {
        mutationGate.admit().run {
            mutex.withLock {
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
                val current = before?.let(NextRuntimeDeadlineResolver::resolve)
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
                val runtime = loadRuntime()
                val latest = result.appliedEvents.maxByOrNull { it.deadline.at }
                schedule(runtime)
                latest?.let { bestEffort("runtime_feedback_failed") { feedbackDispatcher.dispatch(it) } }
                publishNotification(runtime, latest)
                invalidateSemanticState()
            }
        }
    }

    private fun reconcileAndScheduleLocked(boundary: PlatformBoundary = PlatformBoundary.RUNTIME) {
        log("runtime_recovery_started")
        val result = reconcile(wallClock.now())
        val runtime = loadRuntime()
        val latest = result.appliedEvents.maxByOrNull { it.deadline.at }
        val emitFeedback = boundary == PlatformBoundary.FOREGROUND
        val reuseUnchangedLocalArm = boundary == PlatformBoundary.AUTHORIZATION && latest == null
        schedule(runtime, boundary, reuseLocalArm = reuseUnchangedLocalArm)
        if (emitFeedback) latest?.let { bestEffort("runtime_feedback_failed") { feedbackDispatcher.dispatch(it) } }
        val notificationBoundary =
            if (boundary == PlatformBoundary.AUTHORIZATION && latest != null) PlatformBoundary.RUNTIME else boundary
        publishNotification(runtime, latest.takeIf { emitFeedback }, notificationBoundary)
    }

    private fun schedule(
        runtime: ActiveRuntime?,
        boundary: PlatformBoundary = PlatformBoundary.RUNTIME,
        reuseLocalArm: Boolean = false,
    ) {
        val anchor = clockAnchor.snapshot()
        val elapsedNow = clockAnchor.elapsedRealtimeNow()
        displayBaseline = runtime?.let { RuntimeDisplayBaseline.capture(it, anchor, elapsedNow) }
        val deadline = runtime?.let(NextRuntimeDeadlineResolver::resolve)
        if (deadline == null) {
            localDeadlineDriver.cancel()
            localArm = null
            scheduler.cancel()
            alarm = null
        } else {
            val nextLocalArm = deadline to anchor
            if (!reuseLocalArm || localArm != nextLocalArm) {
                localArm = null
                localDeadlineDriver.arm(deadline, anchor, ::onDeadlineSignal)
                localArm = nextLocalArm
            }
            scheduleAlarm(deadline, boundary)
        }
    }

    private fun scheduleAlarm(
        deadline: RuntimeDeadline,
        boundary: PlatformBoundary,
    ) {
        val exact = scheduler.canScheduleExactRuntimeDeadlines()
        val previous = alarm
        val advisory = boundary == PlatformBoundary.AUTHORIZATION
        val canReuse = advisory || boundary == PlatformBoundary.FOREGROUND && previous?.advisory == true
        val sameAlarm = previous?.deadline == deadline && previous.exact == exact
        if (!canReuse || !sameAlarm) {
            alarm = null
            alarm = ArmedRuntimeAlarm(deadline, scheduler.scheduleWithAccess(deadline, exact), advisory)
        } else if (boundary == PlatformBoundary.FOREGROUND) {
            alarm = previous?.copy(advisory = false)
        }
    }

    private fun publishNotification(
        runtime: ActiveRuntime?,
        completion: RuntimeDeadlineFeedback?,
        boundary: PlatformBoundary = PlatformBoundary.RUNTIME,
    ) {
        bestEffort("runtime_notification_failed") {
            val previous = notification
            val deliverable = notificationPublisher.canPostRuntimeNotifications()
            val advisory = boundary == PlatformBoundary.AUTHORIZATION
            val current =
                RuntimeNotificationProjection(
                    runtime?.session,
                    deliverable,
                    completion != null && deliverable,
                    advisory,
                )
            val sameDelivery = previous?.session == current.session && previous?.deliverable == current.deliverable
            val canReuse = advisory || boundary == PlatformBoundary.FOREGROUND && previous?.advisory == true
            val replacesCompletion = completion != null || previous?.completion == true && !advisory
            if (!canReuse || !sameDelivery || replacesCompletion) {
                notification = null
                notificationPublisher.publishWithAccess(runtime, completion, deliverable)
                notification = current
            } else if (boundary == PlatformBoundary.FOREGROUND) {
                notification = current
            }
        }
    }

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

private data class ArmedRuntimeAlarm(
    val deadline: RuntimeDeadline,
    val exact: Boolean,
    val advisory: Boolean,
)

private data class RuntimeNotificationProjection(
    val session: ActiveSession?,
    val deliverable: Boolean,
    val completion: Boolean,
    val advisory: Boolean,
)

private enum class PlatformBoundary {
    RUNTIME,
    FOREGROUND,
    AUTHORIZATION,
}
