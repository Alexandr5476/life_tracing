@file:Suppress(
    "ComplexCondition",
    "CyclomaticComplexMethod",
    "MaxLineLength",
    "LongParameterList",
    "ReturnCount",
    "TooGenericExceptionCaught",
    "TooManyFunctions",
)

package com.alexandr5476.lifetracing.plan

import com.alexandr5476.lifetracing.domain.ActivityExecutionValueOverride
import com.alexandr5476.lifetracing.domain.EffectiveSequenceStepSettingsResolver
import com.alexandr5476.lifetracing.domain.ExpiredFinishTimerStartException
import com.alexandr5476.lifetracing.domain.FocusedPlanAction
import com.alexandr5476.lifetracing.domain.LiveSessionConflictException
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanHistoricalOverlapException
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.StalePlanActionException
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.firstEffectiveStep
import com.alexandr5476.lifetracing.launcher.LauncherCommit
import com.alexandr5476.lifetracing.launcher.LiveSwitchPreview
import com.alexandr5476.lifetracing.launcher.PreflightHandle
import com.alexandr5476.lifetracing.launcher.PreflightScheduler
import com.alexandr5476.lifetracing.launcher.PreflightTiming
import com.alexandr5476.lifetracing.launcher.emptyLiveSwitchPreviews
import com.alexandr5476.lifetracing.runtime.RuntimeMutationAdmission
import com.alexandr5476.lifetracing.runtime.RuntimeMutationGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

sealed interface PlanExecutionLoad<out T> {
    data object Loading : PlanExecutionLoad<Nothing>

    data class Content<T>(
        val value: T,
    ) : PlanExecutionLoad<T>

    data class Failure(
        val message: String,
    ) : PlanExecutionLoad<Nothing>
}

data class PreparedPlanExecution(
    val action: FocusedPlanAction,
    val countdown: Duration,
    val isLive: Boolean,
)

sealed interface PlanExecutionCommandState {
    data object Idle : PlanExecutionCommandState

    data class Checking(
        val attemptId: Long,
    ) : PlanExecutionCommandState

    data class Preflight(
        override val attemptId: Long,
        override val duration: Duration,
        val startedAt: Instant,
        override val endsAt: Instant,
    ) : PlanExecutionCommandState,
        PreflightTiming

    data class Overlap(
        val request: PlanTimeEntryRequest,
    ) : PlanExecutionCommandState

    data class Committing(
        val attemptId: Long,
    ) : PlanExecutionCommandState

    data object Stale : PlanExecutionCommandState

    data class Conflict(
        val message: String,
        val values: List<ActivityExecutionValueOverride> = emptyList(),
        val timeEntry: PlanTimeEntryRequest? = null,
    ) : PlanExecutionCommandState

    data object ExpiredFinish : PlanExecutionCommandState

    data object ZoneChanged : PlanExecutionCommandState

    data class Rejected(
        val message: String,
    ) : PlanExecutionCommandState

    data class Committed(
        val result: LauncherCommit,
    ) : PlanExecutionCommandState

    data class CommittedCoordinationFailure(
        val result: LauncherCommit,
        val message: String,
    ) : PlanExecutionCommandState
}

data class PlanExecutionState(
    val prepared: PlanExecutionLoad<PreparedPlanExecution> = PlanExecutionLoad.Loading,
    val command: PlanExecutionCommandState = PlanExecutionCommandState.Idle,
)

data class PlanTimeEntryRequest(
    val startedAt: Instant?,
    val completedAt: Instant?,
    val zoneId: ZoneId,
    val values: List<ActivityExecutionValueOverride>,
    val overlapApproved: Boolean = false,
) {
    internal val isSequenceStart: Boolean
        get() = startedAt != null && completedAt == null && values.isEmpty() && !overlapApproved
}

internal data class PlanExecutionDurableCommand(
    val identity: PlanActionIdentity,
    val noLive: Boolean,
    val values: List<ActivityExecutionValueOverride>,
    val at: Instant,
    val zoneId: ZoneId,
    val timeEntry: PlanTimeEntryRequest? = null,
)

class PlanExecutionController internal constructor(
    private val scope: CoroutineScope,
    val expectedIdentity: PlanActionIdentity,
    private val readFocusedAction: suspend (PlanEntryId) -> FocusedPlanAction,
    private val hasLiveSession: suspend () -> Boolean,
    private val execute: suspend (PlanExecutionDurableCommand) -> LauncherCommit,
    private val coordinateRuntimeStateChanged: suspend () -> Unit,
    private val wallClock: WallClock,
    private val zoneId: () -> ZoneId,
    private val preflightScheduler: PreflightScheduler,
    private val mutationGate: RuntimeMutationGate = RuntimeMutationGate(),
    private val overlapsCompletedHistory: suspend (Instant, Instant) -> Boolean = { _, _ -> false },
    internal val liveSwitchPreviews: kotlinx.coroutines.flow.Flow<LiveSwitchPreview?> = emptyLiveSwitchPreviews,
    private val switchLive: suspend (RuntimeDisplayIdentity, PlanExecutionDurableCommand) -> LauncherCommit =
        { _, _ -> error("Switch unavailable") },
) {
    private val lock = Any()
    private val generation = AtomicLong()
    private val mutableState = MutableStateFlow(PlanExecutionState())
    val state: StateFlow<PlanExecutionState> = mutableState

    private var visible = true
    private var closed = false
    private var job: Job? = null
    private var preflight: PreflightHandle? = null

    @Volatile private var approvedSwitch: Pair<Long, RuntimeDisplayIdentity>? = null

    private fun expectedSession(attempt: Long) = approvedSwitch?.takeIf { it.first == attempt }?.second

    fun confirmSwitch(expected: RuntimeDisplayIdentity?) {
        synchronized(lock) {
            if (closed || !visible) return
            val state = mutableState.value
            val conflict = state.command as? PlanExecutionCommandState.Conflict ?: return
            val target = (state.prepared as? PlanExecutionLoad.Content)?.value ?: return
            val attempt = generation.incrementAndGet()
            approvedSwitch = expected?.let { attempt to it }
            mutableState.update { it.copy(command = PlanExecutionCommandState.Checking(attempt)) }
            job =
                scope.launch {
                    val entry = conflict.timeEntry
                    if (entry == null) {
                        checkAndStart(attempt, target, conflict.values)
                    } else {
                        checkTimeEntry(attempt, target, entry, entry.overlapApproved)
                    }
                }
        }
    }

    init {
        prepare()
    }

    fun retryPreparation() = prepare()

    fun launch(values: List<ActivityExecutionValueOverride> = emptyList()) {
        val target = (mutableState.value.prepared as? PlanExecutionLoad.Content)?.value ?: return
        synchronized(lock) {
            if (closed || !visible || mutableState.value.command != PlanExecutionCommandState.Idle) return
            val attempt = generation.incrementAndGet()
            mutableState.update { it.copy(command = PlanExecutionCommandState.Checking(attempt)) }
            job = scope.launch { checkAndStart(attempt, target, values) }
        }
    }

    fun launchTimeEntry(
        request: PlanTimeEntryRequest,
        confirmOverlap: Boolean = false,
    ) {
        val target = (mutableState.value.prepared as? PlanExecutionLoad.Content)?.value ?: return
        if (target.action.snapshot is FocusedPlanAction.Snapshot.Sequence && !request.isSequenceStart) return
        synchronized(lock) {
            if (closed || !visible) return
            val previous = mutableState.value.command
            if (confirmOverlap) {
                if (previous !is PlanExecutionCommandState.Overlap || previous.request != request) return
            } else if (previous != PlanExecutionCommandState.Idle &&
                previous !is PlanExecutionCommandState.Rejected &&
                previous !is PlanExecutionCommandState.Conflict &&
                previous != PlanExecutionCommandState.ExpiredFinish &&
                previous != PlanExecutionCommandState.ZoneChanged
            ) {
                return
            }
            val attempt = generation.incrementAndGet()
            mutableState.update { it.copy(command = PlanExecutionCommandState.Checking(attempt)) }
            job = scope.launch { checkTimeEntry(attempt, target, request, confirmOverlap) }
        }
    }

    fun resetTimeEntryIssue() {
        synchronized(lock) {
            when (mutableState.value.command) {
                is PlanExecutionCommandState.Overlap,
                is PlanExecutionCommandState.Conflict,
                is PlanExecutionCommandState.Rejected,
                PlanExecutionCommandState.ExpiredFinish,
                PlanExecutionCommandState.ZoneChanged,
                -> mutableState.update { it.copy(command = PlanExecutionCommandState.Idle) }
                else -> Unit
            }
        }
    }

    private suspend fun checkTimeEntry(
        attempt: Long,
        target: PreparedPlanExecution,
        request: PlanTimeEntryRequest,
        confirmed: Boolean,
    ) {
        try {
            if (request.zoneId != zoneId()) {
                publish(attempt, PlanExecutionCommandState.ZoneChanged)
                return
            }
            val commandBoundary = wallClock.now()
            request.validate(target, commandBoundary)
            if (request.completedAt == null && expectedSession(attempt) == null && hasLiveSession()) {
                publish(attempt, PlanExecutionCommandState.Conflict("Active session", request.values, request))
                return
            }
            if (target.action.snapshot is FocusedPlanAction.Snapshot.Activity &&
                request.completedAt == null &&
                request.startedAt == commandBoundary
            ) {
                checkAndStart(attempt, target, request.values)
                return
            }
            if (!confirmed &&
                request.startedAt != null &&
                request.completedAt != null &&
                overlapsCompletedHistory(request.startedAt, request.completedAt)
            ) {
                publish(attempt, PlanExecutionCommandState.Overlap(request))
                return
            }
            beginTimeEntryCommit(attempt, target, request.copy(overlapApproved = confirmed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            publish(attempt, PlanExecutionCommandState.Rejected(failure.message()))
        }
    }

    private fun beginTimeEntryCommit(
        attempt: Long,
        target: PreparedPlanExecution,
        request: PlanTimeEntryRequest,
    ) {
        synchronized(lock) {
            if (closed ||
                !visible ||
                generation.get() != attempt ||
                mutableState.value.command !is PlanExecutionCommandState.Checking
            ) {
                return
            }
            if (request.zoneId != zoneId()) {
                mutableState.update {
                    it.copy(
                        command = PlanExecutionCommandState.ZoneChanged,
                    )
                }
                return
            }
            mutableState.update { it.copy(command = PlanExecutionCommandState.Committing(attempt)) }
            job = scope.launch { commit(attempt, target, request.values, request) }
        }
    }

    fun cancelPreflight() = synchronized(lock) { cancelPendingLocked() }

    fun setVisible(value: Boolean) {
        synchronized(lock) {
            visible = value
            if (!value) cancelPendingLocked()
        }
    }

    fun close() {
        synchronized(lock) {
            if (mutableState.value.command !is PlanExecutionCommandState.Committing) job?.cancel()
            closed = true
            cancelPendingLocked()
        }
    }

    private fun prepare() {
        var readGeneration = 0L
        synchronized(lock) {
            if (closed || mutableState.value.command is PlanExecutionCommandState.Committing) return
            readGeneration = generation.incrementAndGet()
            job?.cancel()
            mutableState.value = PlanExecutionState()
            job =
                scope.launch {
                    try {
                        val action = readFocusedAction(expectedIdentity.planEntryId)
                        if (action.identity != expectedIdentity || action.engaged) throw StalePlanActionException()
                        val target = preparePlanExecutionTarget(action)
                        synchronized(lock) {
                            if (!closed && generation.get() == readGeneration) {
                                mutableState.update { it.copy(prepared = PlanExecutionLoad.Content(target)) }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: StalePlanActionException) {
                        synchronized(lock) {
                            if (!closed && generation.get() == readGeneration) {
                                mutableState.update { it.copy(command = PlanExecutionCommandState.Stale) }
                            }
                        }
                    } catch (failure: Exception) {
                        synchronized(lock) {
                            if (!closed && generation.get() == readGeneration) {
                                mutableState.update {
                                    it.copy(prepared = PlanExecutionLoad.Failure(failure.message()))
                                }
                            }
                        }
                    }
                }
        }
    }

    private suspend fun checkAndStart(
        attempt: Long,
        target: PreparedPlanExecution,
        values: List<ActivityExecutionValueOverride>,
    ) {
        try {
            if (target.isLive && expectedSession(attempt) == null && hasLiveSession()) {
                publish(attempt, PlanExecutionCommandState.Conflict("Active session", values))
            } else if (target.countdown.isZero) {
                beginCommit(attempt, target, values, false)
            } else {
                startPreflight(attempt, target, values)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            publish(attempt, PlanExecutionCommandState.Rejected(failure.message()))
        }
    }

    private fun startPreflight(
        attempt: Long,
        target: PreparedPlanExecution,
        values: List<ActivityExecutionValueOverride>,
    ) {
        val startedAt = wallClock.now()
        if (!publish(
                attempt,
                PlanExecutionCommandState.Preflight(
                    attempt,
                    target.countdown,
                    startedAt,
                    startedAt.plus(target.countdown),
                ),
            )
        ) {
            return
        }
        val handle = preflightScheduler.schedule(target.countdown) { beginCommit(attempt, target, values, true) }
        synchronized(lock) {
            if (generation.get() == attempt && mutableState.value.command is PlanExecutionCommandState.Preflight) {
                preflight = handle
            } else {
                handle.cancel()
            }
        }
    }

    private fun beginCommit(
        attempt: Long,
        target: PreparedPlanExecution,
        values: List<ActivityExecutionValueOverride>,
        fromPreflight: Boolean,
    ) {
        synchronized(lock) {
            val command = mutableState.value.command
            val expected =
                if (fromPreflight) {
                    command is PlanExecutionCommandState.Preflight
                } else {
                    command is PlanExecutionCommandState.Checking
                }
            if (!expected || generation.get() != attempt || closed || !visible) return
            preflight?.cancel()
            preflight = null
            mutableState.update { it.copy(command = PlanExecutionCommandState.Committing(attempt)) }
            job = scope.launch { commit(attempt, target, values) }
        }
    }

    private suspend fun commit(
        attempt: Long,
        target: PreparedPlanExecution,
        values: List<ActivityExecutionValueOverride>,
        timeEntry: PlanTimeEntryRequest? = null,
    ) {
        val admission = admitPlanCommand(target, values, timeEntry)
        if (admission == null) {
            publishCommit(attempt, PlanExecutionCommandState.ZoneChanged)
            return
        }
        val committed =
            try {
                admission.turn.run {
                    expectedSession(attempt)?.let { switchLive(it, admission.command) } ?: execute(admission.command)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: StalePlanActionException) {
                publishCommit(attempt, PlanExecutionCommandState.Stale)
                return
            } catch (conflict: LiveSessionConflictException) {
                publishCommit(attempt, PlanExecutionCommandState.Conflict(conflict.message(), values, timeEntry))
                return
            } catch (_: ExpiredFinishTimerStartException) {
                publishCommit(attempt, PlanExecutionCommandState.ExpiredFinish)
                return
            } catch (_: PlanHistoricalOverlapException) {
                publishCommit(
                    attempt,
                    PlanExecutionCommandState.Overlap(requireNotNull(timeEntry).copy(overlapApproved = false)),
                )
                return
            } catch (failure: Exception) {
                publishCommit(attempt, PlanExecutionCommandState.Rejected(failure.message()))
                return
            }
        if (!committed.isLive && expectedSession(attempt) == null) {
            publishCommit(attempt, PlanExecutionCommandState.Committed(committed))
            return
        }
        try {
            coordinateRuntimeStateChanged()
            publishCommit(attempt, PlanExecutionCommandState.Committed(committed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            publishCommit(
                attempt,
                PlanExecutionCommandState.CommittedCoordinationFailure(committed, failure.message()),
            )
        }
    }

    private fun admitPlanCommand(
        target: PreparedPlanExecution,
        values: List<ActivityExecutionValueOverride>,
        timeEntry: PlanTimeEntryRequest?,
    ): RuntimeMutationAdmission<PlanExecutionDurableCommand>? =
        mutationGate.admit {
            if (timeEntry != null && timeEntry.zoneId != zoneId()) {
                null
            } else {
                PlanExecutionDurableCommand(
                    target.action.identity,
                    !target.isLive,
                    values,
                    wallClock.now(),
                    timeEntry?.zoneId ?: zoneId(),
                    timeEntry,
                )
            }
        }

    private fun publish(
        attempt: Long,
        command: PlanExecutionCommandState,
    ): Boolean =
        synchronized(lock) {
            if (closed || !visible || generation.get() != attempt) {
                false
            } else {
                mutableState.update { it.copy(command = command) }
                true
            }
        }

    private fun publishCommit(
        attempt: Long,
        command: PlanExecutionCommandState,
    ) {
        synchronized(lock) {
            val current = mutableState.value.command
            if (generation.get() == attempt && current is PlanExecutionCommandState.Committing) {
                mutableState.update { it.copy(command = command) }
            }
        }
    }

    private fun cancelPendingLocked() {
        when (mutableState.value.command) {
            is PlanExecutionCommandState.Checking,
            is PlanExecutionCommandState.Preflight,
            -> {
                generation.incrementAndGet()
                job?.cancel()
                job = null
                preflight?.cancel()
                preflight = null
                mutableState.update { it.copy(command = PlanExecutionCommandState.Idle) }
            }
            else -> Unit
        }
    }

    private fun Throwable.message() = message ?: javaClass.simpleName
}

internal fun preparePlanExecutionTarget(action: FocusedPlanAction): PreparedPlanExecution {
    require(
        action.identity.status == PlanEntryStatus.PLANNED &&
            !action.engaged &&
            action.identity.target !is PlanTarget.Month,
    ) { "Plan is not startable" }
    return when (val snapshot = action.snapshot) {
        is FocusedPlanAction.Snapshot.Activity -> {
            require(action.identity.kind == PlanTrackableKind.ACTIVITY)
            require(action.identity.activitySnapshotId == snapshot.value.id)
            val live = snapshot.value.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING
            PreparedPlanExecution(action, if (live) snapshot.value.settings.startCountdown else Duration.ZERO, live)
        }
        is FocusedPlanAction.Snapshot.Sequence -> {
            require(action.identity.kind == PlanTrackableKind.SEQUENCE)
            require(action.identity.sequenceSnapshotId == snapshot.value.id)
            val step = requireNotNull(snapshot.value.firstEffectiveStep()) { "Sequence has no Steps" }
            val activity = requireNotNull(snapshot.activitySnapshots[step.activitySnapshotId])
            val countdown =
                EffectiveSequenceStepSettingsResolver
                    .resolve(step, activity, snapshot.value.settings, true)
                    .startCountdown
            PreparedPlanExecution(action, countdown, true)
        }
    }
}

private fun PlanTimeEntryRequest.validate(
    target: PreparedPlanExecution,
    boundary: Instant,
) {
    when (val snapshot = target.action.snapshot) {
        is FocusedPlanAction.Snapshot.Sequence -> require(isSequenceStart)
        is FocusedPlanAction.Snapshot.Activity -> {
            if (snapshot.value.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                require(startedAt == null && completedAt != null)
            } else {
                require(startedAt != null)
            }
        }
    }
    require(completedAt == null || completedAt <= boundary)
    require(startedAt == null || startedAt <= boundary)
    require(startedAt == null || completedAt == null || startedAt <= completedAt)
}
