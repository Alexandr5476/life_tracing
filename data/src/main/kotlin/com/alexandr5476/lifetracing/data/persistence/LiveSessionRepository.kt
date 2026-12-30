@file:Suppress(
    "CyclomaticComplexMethod",
    "LongMethod",
    "ReturnCount",
    "TooManyFunctions",
    "LargeClass",
    "ComplexCondition",
    "LongParameterList",
    "TooGenericExceptionCaught",
) // One coordinator owns the single atomic live-runtime boundary.

package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import android.util.Log
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceStateResolver
import com.alexandr5476.lifetracing.domain.ActiveSession
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivityExecutionContext
import com.alexandr5476.lifetracing.domain.ActivityExecutionFactory
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatus
import com.alexandr5476.lifetracing.domain.ActivityExecutionValidator
import com.alexandr5476.lifetracing.domain.ActivityExecutionValueOverride
import com.alexandr5476.lifetracing.domain.ActivityExecutionValuePolicy
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.EffectiveSequenceStepSettingsResolver
import com.alexandr5476.lifetracing.domain.ExpandedLiveSequenceProjector
import com.alexandr5476.lifetracing.domain.ExpandedLiveSequenceRead
import com.alexandr5476.lifetracing.domain.ExpiredFinishTimerStartException
import com.alexandr5476.lifetracing.domain.LiveSessionConflictException
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntry
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.PlanningPrecision
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineKind
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.RuntimeInsertionPlacement
import com.alexandr5476.lifetracing.domain.RuntimeReconciliationResult
import com.alexandr5476.lifetracing.domain.SequenceConfigSnapshot
import com.alexandr5476.lifetracing.domain.SequenceExecutionFactory
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionValidator
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceRuntimeEngine
import com.alexandr5476.lifetracing.domain.SequenceRuntimeState
import com.alexandr5476.lifetracing.domain.SequenceSnapshotActivityStep
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotRepeatBlock
import com.alexandr5476.lifetracing.domain.StalePlanActionException
import com.alexandr5476.lifetracing.domain.StaleSequenceRouteException
import com.alexandr5476.lifetracing.domain.StaleSequenceTargetException
import com.alexandr5476.lifetracing.domain.TemplateLibraryPlacement
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerDeadlineCalculator
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.domain.measuredActivityDuration
import com.alexandr5476.lifetracing.domain.nextRemainingOccurrence
import com.alexandr5476.lifetracing.domain.previousCompletedStep
import com.alexandr5476.lifetracing.domain.returnToPreviousStep
import com.alexandr5476.lifetracing.domain.toOneOffDraft
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.Callable

internal data class LivePlanLink(
    val planId: String,
    val kind: PlanTrackableKind,
    val executionId: String,
    val snapshotId: String,
    val status: String,
)

class LiveSessionRepository internal constructor(
    internal val database: LifeTracingDatabase,
    nextActivityExecutionId: () -> ActivityExecutionId,
    private val nextActivityPauseId: () -> ActivityExecutionPauseId,
    nextSequenceExecutionId: () -> SequenceExecutionId,
    nextOccurrenceId: () -> SequenceOccurrenceId,
    private val nextIntervalId: () -> SequenceIntervalId,
    private val activitySnapshotFactory: ActivitySnapshotFactory =
        ActivitySnapshotFactory(
            { ActivitySnapshotId(UUID.randomUUID().toString()) },
            { ActivitySnapshotFieldId(UUID.randomUUID().toString()) },
            { ActivitySnapshotCategoryOptionId(UUID.randomUUID().toString()) },
        ),
    private val onTimerStarted: ((CommittedLiveTimerStart) -> Unit)? = null,
    private val endpointZones: CurrentZoneIdProvider? = null,
) {
    private class TimerWrite(
        var start: CommittedLiveTimerStart? = null,
    )

    private val timerWrite = ThreadLocal<TimerWrite>()
    private val activityFactory = ActivityExecutionFactory(nextActivityExecutionId)
    private val sequenceEngine =
        SequenceRuntimeEngine(
            SequenceExecutionFactory(
                nextSequenceExecutionId,
                com.alexandr5476.lifetracing.domain
                    .RuntimeOccurrenceMaterializer(nextOccurrenceId),
            ),
            activityFactory,
            nextActivityPauseId,
            nextIntervalId,
            nextOccurrenceId,
        )

    fun getActiveSession(): ActiveSession? = transaction(::getActiveSessionLocked)

    /** A queued interaction belongs to the version rendered before it entered the FIFO gate. */
    fun <T> withCurrentRuntime(
        expected: RuntimeDisplayIdentity,
        command: () -> T,
    ): T =
        transactionWithTimerStarts {
            val current = getActiveRuntimeLocked()
            if (expected is RuntimeDisplayIdentity.Sequence) {
                if (current !is ActiveSequenceRuntime || current.execution.id != expected.executionId) {
                    throw StaleSequenceRouteException()
                }
                if (!expected.matches(current)) throw StaleSequenceTargetException("The current step changed")
            } else if (current == null || !expected.matches(current)) {
                throw ConcurrentModificationException("The live execution changed")
            }
            command()
        }

    /** Confirm only the execution and step reviewed by the user, within the destination transaction. */
    fun <T> finishAndStart(
        expected: RuntimeDisplayIdentity,
        at: Instant,
        start: () -> T,
    ): T =
        transactionWithTimerStarts {
            val current = getActiveRuntimeLocked()
            if (current == null || !expected.matches(current)) throw LiveSessionConflictException()
            when (current) {
                is ActiveActivityRuntime -> completeActiveActivity(at)
                is ActiveSequenceRuntime -> {
                    if (reconcileActiveSession(at).finalSession != null) {
                        endSequenceEarly(current.execution.id, at)
                    }
                }
            }
            // Reconciliation may have entered an intermediate Timer in the outgoing Sequence.
            timerWrite.get()?.start = null
            val result = start()
            check(database.activeSessionDao().get() != null) { "A switch requires a live destination" }
            result
        }

    fun getActiveRuntime(): ActiveRuntime? = transaction(::getActiveRuntimeLocked)

    /** Advisory projection for foreground presentation. Never qualifies a committed Timer start. */
    fun hasCurrentTimer(expectedSequence: SequenceExecutionId?): Boolean =
        database.activeSessionDao().hasCurrentTimer(expectedSequence?.value)

    internal fun getActivePlanIdentityLocked(): LivePlanLink? {
        val session = database.activeSessionDao().get() ?: return null
        return when (session.kind) {
            ActiveSessionKind.ACTIVITY -> {
                val link =
                    database
                        .planEntryDao()
                        .activityExecutionLinks(listOf(requireNotNull(session.activityExecutionId).value))
                        .singleOrNull()
                require(
                    link != null && link.contextType == "STANDALONE" && session.state.name == link.status,
                ) { "Canonical active Activity linkage is inconsistent" }
                link.planEntryId?.let {
                    LivePlanLink(it, PlanTrackableKind.ACTIVITY, link.id, link.snapshotId, link.status)
                }
            }
            ActiveSessionKind.SEQUENCE -> {
                val link =
                    database
                        .planEntryDao()
                        .sequenceExecutionLinks(listOf(requireNotNull(session.sequenceExecutionId).value))
                        .singleOrNull()
                require(
                    link != null &&
                        (session.state == ActiveSessionState.PAUSED) == (link.status == "PAUSED") &&
                        link.status in setOf("RUNNING", "PAUSED"),
                ) { "Canonical active Sequence linkage is inconsistent" }
                link.planEntryId?.let {
                    LivePlanLink(it, PlanTrackableKind.SEQUENCE, link.id, link.snapshotId, link.status)
                }
            }
        }
    }

    fun getExpandedSequence(expectedExecutionId: SequenceExecutionId): ExpandedLiveSequenceRead =
        transaction {
            val session =
                database.activeSessionDao().get()
                    ?: return@transaction ExpandedLiveSequenceRead.StaleOrInactive
            if (session.kind != ActiveSessionKind.SEQUENCE || session.sequenceExecutionId != expectedExecutionId) {
                return@transaction ExpandedLiveSequenceRead.StaleOrInactive
            }
            val execution =
                requireNotNull(database.sequenceExecutionDao().getAggregate(expectedExecutionId.value)) {
                    "Active SequenceExecution is missing"
                }.toDomain()
            val snapshot = loadSequenceSnapshot(execution.snapshotId)
            val activities = loadActivitySnapshots(snapshot, execution.occurrences.map { it.activitySnapshotId })
            val children =
                database
                    .activityExecutionDao()
                    .getSequenceChildAggregates(expectedExecutionId.value)
                    .map(ActivityExecutionAggregateEntity::toDomain)
            val currentChild =
                execution.currentOccurrenceId?.let { currentId ->
                    children.singleOrNull { it.sequenceOccurrenceId == currentId }
                }
            val runtime =
                ActiveSequenceRuntime(
                    session,
                    execution,
                    snapshot,
                    activities,
                    currentChild,
                    transitionCountdownTargetId(session, execution),
                )
            val preferences = database.historyPreferences(activities.values)
            ExpandedLiveSequenceRead.Active(
                ExpandedLiveSequenceProjector.project(withComments(runtime), children, preferences),
            )
        }

    fun startStandaloneTimedActivityFromSnapshot(
        snapshotId: ActivitySnapshotId,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
    ): ActivityExecution =
        transaction {
            requireLiveSlot()
            val snapshot = loadActivitySnapshot(snapshotId)
            val execution =
                ActivityExecutionValuePolicy.apply(
                    activityFactory.startTimed(snapshot, startedAt, createdAt, zoneId),
                    snapshot,
                    valueOverrides,
                )
            database.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
            database.activeSessionDao().insert(
                ActiveSession(
                    ActiveSessionKind.ACTIVITY,
                    ActiveSessionState.RUNNING,
                    execution.id,
                    null,
                    execution.updatedAt,
                ),
            )
            recordTimerStart(snapshot, execution)
            execution
        }

    internal fun startActivityFromPlan(
        planEntryId: PlanEntryId,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
    ): ActivityExecution = startActivityFromPlan(null, planEntryId, startedAt, createdAt, zoneId, valueOverrides)

    fun startActivityFromPlan(
        expected: PlanActionIdentity,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
    ): ActivityExecution =
        startActivityFromPlan(expected, expected.planEntryId, startedAt, createdAt, zoneId, valueOverrides)

    private fun startActivityFromPlan(
        expected: PlanActionIdentity?,
        planEntryId: PlanEntryId,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
        valueOverrides: List<ActivityExecutionValueOverride>,
    ): ActivityExecution =
        transaction {
            val plan = requireStartablePlan(planEntryId, PlanTrackableKind.ACTIVITY, expected)
            requireLiveSlot()
            val snapshot = loadActivitySnapshot(requireNotNull(plan.activitySnapshotId))
            require(snapshot.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING) {
                "NO_LIVE_TRACKING Plan requires quick completion"
            }
            val startedAtMs = startedAt.toEpochMilli()
            val createdAtMs = createdAt.toEpochMilli()
            require(startedAtMs <= createdAtMs) { "Start must not be in the future" }
            if (snapshot.timeTrackingMode == TimeTrackingMode.TIMER &&
                snapshot.settings.timerZeroBehavior == TimerZeroBehavior.FINISH &&
                Math.addExact(startedAtMs, requireNotNull(snapshot.timerTarget).toMillis()) <= createdAtMs
            ) {
                throw ExpiredFinishTimerStartException()
            }
            val execution =
                ActivityExecutionValuePolicy.apply(
                    activityFactory.startTimed(snapshot, startedAt, createdAt, zoneId, planEntryId),
                    snapshot,
                    valueOverrides,
                )
            database.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
            database.activeSessionDao().insert(
                ActiveSession(
                    ActiveSessionKind.ACTIVITY,
                    ActiveSessionState.RUNNING,
                    execution.id,
                    null,
                    execution.updatedAt,
                ),
            )
            plan.sourceActivityTemplateId?.let {
                check(database.planEntryDao().touchActivitySource(it.value, createdAt.toEpochMilli()) == 1) {
                    "Plan Activity source Recent update failed"
                }
            }
            recordTimerStart(snapshot, execution)
            execution
        }

    fun completeNoLiveActivityFromSnapshot(
        snapshotId: ActivitySnapshotId,
        completedAt: Instant,
        zoneId: ZoneId,
        createdAt: Instant = completedAt,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
    ): ActivityExecution =
        transaction {
            val snapshot = loadActivitySnapshot(snapshotId)
            require(snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                "Quick completion requires NO_LIVE_TRACKING"
            }
            val execution = noLiveExecution(snapshot, completedAt, zoneId, null, createdAt, valueOverrides)
            database.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
            execution
        }

    internal fun completeNoLiveActivityFromPlan(
        planEntryId: PlanEntryId,
        completedAt: Instant,
        zoneId: ZoneId,
        createdAt: Instant = completedAt,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
    ): ActivityExecution =
        completeNoLiveActivityFromPlan(null, planEntryId, completedAt, zoneId, createdAt, valueOverrides)

    fun completeNoLiveActivityFromPlan(
        expected: PlanActionIdentity,
        completedAt: Instant,
        zoneId: ZoneId,
        createdAt: Instant = completedAt,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
    ): ActivityExecution =
        completeNoLiveActivityFromPlan(expected, expected.planEntryId, completedAt, zoneId, createdAt, valueOverrides)

    private fun completeNoLiveActivityFromPlan(
        expected: PlanActionIdentity?,
        planEntryId: PlanEntryId,
        completedAt: Instant,
        zoneId: ZoneId,
        createdAt: Instant,
        valueOverrides: List<ActivityExecutionValueOverride>,
    ): ActivityExecution =
        transaction {
            val plan = requireStartablePlan(planEntryId, PlanTrackableKind.ACTIVITY, expected)
            val snapshot = loadActivitySnapshot(requireNotNull(plan.activitySnapshotId))
            require(snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                "Quick Plan completion requires NO_LIVE_TRACKING"
            }
            val execution = noLiveExecution(snapshot, completedAt, zoneId, planEntryId, createdAt, valueOverrides)
            database.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
            check(
                database.planEntryDao().fulfillActivity(
                    plan.id.value,
                    snapshot.id.value,
                    execution.id.value,
                    execution.completedAt!!.toEpochMilli(),
                ) == 1,
            ) { "Plan changed before quick completion" }
            plan.sourceActivityTemplateId?.let {
                check(database.planEntryDao().touchActivitySource(it.value, createdAt.toEpochMilli()) == 1) {
                    "Plan Activity source Recent update failed"
                }
            }
            execution
        }

    fun pauseActiveActivity(
        pauseId: ActivityExecutionPauseId,
        at: Instant,
    ) {
        transaction {
            reconcileActivityLocked(at)
            if (getActiveSessionLocked() == null) return@transaction
            val session = requireActivitySession(ActiveSessionState.RUNNING)
            database.activityExecutionDao().pause(
                requireNotNull(session.activityExecutionId).value,
                pauseId.value,
                at.toEpochMilli(),
            )
            updateSession(ActiveSessionState.PAUSED, at)
        }
    }

    fun resumeActiveActivity(at: Instant) {
        transaction {
            val session = requireActivitySession(ActiveSessionState.PAUSED)
            database.activityExecutionDao().resume(requireNotNull(session.activityExecutionId).value, at.toEpochMilli())
            updateSession(ActiveSessionState.RUNNING, at)
        }
    }

    fun completeActiveActivity(at: Instant) {
        transaction {
            reconcileActivityLocked(at)
            val session = getActiveSessionLocked() ?: return@transaction
            require(session.kind == ActiveSessionKind.ACTIVITY) { "Active session is not an Activity" }
            val id = requireNotNull(session.activityExecutionId).value
            val cutoff =
                database.previewDao().continuous()?.automaticId?.takeIf { it == id }?.let {
                    requireNotNull(database.activityExecutionDao().getById(id)?.startedAtMs) +
                        PreviewRepository.MAXIMUM.toMillis()
                }
            val end =
                if (cutoff != null && at.toEpochMilli() >= cutoff) {
                    database.previewDao().disable()
                    cutoff
                } else {
                    at.toEpochMilli()
                }
            completeObservedActivity(id, end, at)
            fulfillActivityPlanIfLinked(requireNotNull(session.activityExecutionId))
            check(database.activeSessionDao().clear() == 1)
        }
    }

    fun startSequenceFromSnapshot(
        snapshotId: SequenceSnapshotId,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
    ): SequenceRuntimeState = transaction { startSequenceLocked(snapshotId, startedAt, createdAt, zoneId) }

    /** A template and a plan enter the same engine. No intermediate timers escape the transaction. */
    private fun startSequenceLocked(
        snapshotId: SequenceSnapshotId,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
        planId: PlanEntryId? = null,
    ): SequenceRuntimeState {
        require(startedAt <= createdAt) { "Sequence start cannot be in the future" }
        requireLiveSlot()
        val snapshot = loadSequenceSnapshot(snapshotId)
        val activities = loadActivitySnapshots(snapshot)
        val initial = sequenceEngine.start(snapshot, activities, startedAt, createdAt, zoneId)
        val recovered =
            if (initial.execution.startedAt < initial.execution.createdAt) {
                sequenceEngine.reconcile(initial, snapshot, activities, initial.execution.createdAt)
            } else {
                initial
            }
        val state =
            if (planId ==
                null
            ) {
                recovered
            } else {
                recovered.copy(execution = recovered.execution.copy(planEntryId = planId))
            }
        database.sequenceExecutionDao().insertAggregate(state.execution.toEntityAggregate())
        state.children.values.forEach { database.activityExecutionDao().insertAggregate(it.toEntityAggregate()) }
        if (state.execution.endedAt == null) {
            database.activeSessionDao().insert(sequenceSession(state.execution))
            state.currentChild?.let { child -> recordTimerStart(activities.getValue(child.snapshotId), child) }
        } else if (planId != null) {
            fulfillSequencePlanIfLinked(state.execution.id, createdAt)
        }
        return state
    }

    internal fun startSequenceFromPlan(
        planEntryId: PlanEntryId,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
    ): SequenceRuntimeState = startSequenceFromPlan(null, planEntryId, startedAt, createdAt, zoneId)

    fun startSequenceFromPlan(
        expected: PlanActionIdentity,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
    ): SequenceRuntimeState = startSequenceFromPlan(expected, expected.planEntryId, startedAt, createdAt, zoneId)

    private fun startSequenceFromPlan(
        expected: PlanActionIdentity?,
        planEntryId: PlanEntryId,
        startedAt: Instant,
        createdAt: Instant,
        zoneId: ZoneId,
    ): SequenceRuntimeState =
        transaction {
            val plan = requireStartablePlan(planEntryId, PlanTrackableKind.SEQUENCE, expected)
            val snapshotId = requireNotNull(plan.sequenceSnapshotId)
            val state = startSequenceLocked(snapshotId, startedAt, createdAt, zoneId, planEntryId)
            plan.sourceSequenceTemplateId?.let {
                check(database.planEntryDao().touchSequenceSource(it.value, createdAt.toEpochMilli()) == 1) {
                    "Plan Sequence source Recent update failed"
                }
            }
            state
        }

    fun reconcileActiveSession(now: Instant): RuntimeReconciliationResult =
        transaction {
            val before =
                getActiveRuntimeLocked()
                    ?: return@transaction RuntimeReconciliationResult(null, emptyList())
            val events =
                when (before) {
                    is ActiveActivityRuntime -> reconcileActivityLocked(now, before)
                    is ActiveSequenceRuntime -> reconcileSequenceLocked(now, before)
                }
            RuntimeReconciliationResult(getActiveSessionLocked(), events)
        }

    companion object {
        fun create(
            context: Context,
            onTimerStarted: ((CommittedLiveTimerStart) -> Unit)? = null,
        ): LiveSessionRepository =
            create(LifeTracingDatabase.builder(context.applicationContext, DATABASE_NAME).build(), onTimerStarted)

        internal fun create(
            database: LifeTracingDatabase,
            onTimerStarted: ((CommittedLiveTimerStart) -> Unit)? = null,
        ): LiveSessionRepository = create(database, CurrentZoneIdProvider { ZoneId.systemDefault() }, onTimerStarted)

        internal fun create(
            database: LifeTracingDatabase,
            endpointZones: CurrentZoneIdProvider,
            onTimerStarted: ((CommittedLiveTimerStart) -> Unit)? = null,
        ): LiveSessionRepository =
            LiveSessionRepository(
                database,
                { ActivityExecutionId(UUID.randomUUID().toString()) },
                { ActivityExecutionPauseId(UUID.randomUUID().toString()) },
                { SequenceExecutionId(UUID.randomUUID().toString()) },
                { SequenceOccurrenceId(UUID.randomUUID().toString()) },
                { SequenceIntervalId(UUID.randomUUID().toString()) },
                endpointZones = endpointZones,
                onTimerStarted = onTimerStarted,
            )

        private const val DATABASE_NAME = "lifetracing.db"
        private const val SQLITE_SAFE_BIND_COUNT = 900
    }

    fun completeCurrentSequenceStep(
        expectedOccurrenceId: SequenceOccurrenceId,
        at: Instant,
    ): SequenceRuntimeState = completeCurrentSequenceStepFor(null, expectedOccurrenceId, emptyList(), at)

    fun completeCurrentSequenceStep(
        expectedExecutionId: SequenceExecutionId,
        expectedOccurrenceId: SequenceOccurrenceId,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
        at: Instant,
    ): SequenceRuntimeState =
        completeCurrentSequenceStepFor(expectedExecutionId, expectedOccurrenceId, valueOverrides, at)

    private fun completeCurrentSequenceStepFor(
        expectedExecutionId: SequenceExecutionId?,
        expectedOccurrenceId: SequenceOccurrenceId,
        valueOverrides: List<ActivityExecutionValueOverride>,
        at: Instant,
    ): SequenceRuntimeState =
        runSequenceCommand(expectedExecutionId, at) { loaded, reconciled ->
            sequenceEngine.completeCurrent(
                reconciled,
                expectedOccurrenceId,
                at,
                loaded.snapshot,
                loaded.activities,
                valueOverrides,
            )
        }

    fun updateCurrentSequenceStepValues(
        expectedExecutionId: SequenceExecutionId,
        expectedOccurrenceId: SequenceOccurrenceId,
        valueOverrides: List<ActivityExecutionValueOverride>,
        at: Instant,
    ): ActivityExecution =
        transaction {
            requireSequenceSession(expectedExecutionId)
            val loaded = loadSequenceRuntime(expectedExecutionId)
            val reconciled = sequenceEngine.reconcile(loaded.state, loaded.snapshot, loaded.activities, at)
            persistSequenceRuntime(loaded, reconciled, at)
            try {
                if (reconciled.execution.currentOccurrenceId != expectedOccurrenceId) {
                    throw StaleSequenceTargetException("Current value target changed before the command")
                }
                val occurrence = reconciled.execution.occurrences.single { it.id == expectedOccurrenceId }
                val activity = loaded.activities.getValue(occurrence.activitySnapshotId)
                require(activity.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING) {
                    "No-live values remain transient until completion"
                }
                val before =
                    requireNotNull(reconciled.currentChild) {
                        "Timed current occurrence is missing its child execution"
                    }
                val after = ActivityExecutionValuePolicy.apply(before, activity, valueOverrides)
                database.activityExecutionDao().replaceLiveSequenceChildValues(
                    expectedExecutionId.value,
                    expectedOccurrenceId.value,
                    after.toEntityAggregate(),
                )
                Result.success(after)
            } catch (failure: IllegalArgumentException) {
                Result.failure(failure)
            }
        }.getOrThrow()

    fun goNow(
        targetOccurrenceId: SequenceOccurrenceId,
        at: Instant,
    ): SequenceRuntimeState = goNowFor(null, targetOccurrenceId, at)

    fun goNow(
        expectedExecutionId: SequenceExecutionId,
        targetOccurrenceId: SequenceOccurrenceId,
        at: Instant,
    ): SequenceRuntimeState = goNowFor(expectedExecutionId, targetOccurrenceId, at)

    private fun goNowFor(
        expectedExecutionId: SequenceExecutionId?,
        targetOccurrenceId: SequenceOccurrenceId,
        at: Instant,
    ): SequenceRuntimeState =
        runSequenceCommand(expectedExecutionId, at) { loaded, reconciled ->
            sequenceEngine.goNow(
                reconciled,
                targetOccurrenceId,
                at,
                loaded.snapshot,
                loaded.activities,
            )
        }

    fun makeNext(
        targetOccurrenceId: SequenceOccurrenceId,
        at: Instant,
    ): SequenceRuntimeState = makeNextFor(null, targetOccurrenceId, at)

    fun makeNext(
        expectedExecutionId: SequenceExecutionId,
        targetOccurrenceId: SequenceOccurrenceId,
        at: Instant,
    ): SequenceRuntimeState = makeNextFor(expectedExecutionId, targetOccurrenceId, at)

    private fun makeNextFor(
        expectedExecutionId: SequenceExecutionId?,
        targetOccurrenceId: SequenceOccurrenceId,
        at: Instant,
    ): SequenceRuntimeState =
        runSequenceCommand(expectedExecutionId, at) { loaded, reconciled ->
            sequenceEngine.makeNext(
                reconciled,
                targetOccurrenceId,
                at,
                loaded.snapshot,
                loaded.activities,
            )
        }

    fun doAgain(
        occurrenceId: SequenceOccurrenceId,
        placement: RuntimeInsertionPlacement,
        at: Instant,
    ): SequenceRuntimeState = doAgainFor(null, occurrenceId, placement, at)

    fun doAgain(
        expectedExecutionId: SequenceExecutionId,
        occurrenceId: SequenceOccurrenceId,
        placement: RuntimeInsertionPlacement,
        at: Instant,
    ): SequenceRuntimeState = doAgainFor(expectedExecutionId, occurrenceId, placement, at)

    private fun doAgainFor(
        expectedExecutionId: SequenceExecutionId?,
        occurrenceId: SequenceOccurrenceId,
        placement: RuntimeInsertionPlacement,
        at: Instant,
    ): SequenceRuntimeState =
        runSequenceCommand(expectedExecutionId, at) { loaded, reconciled ->
            sequenceEngine.doAgain(
                reconciled,
                occurrenceId,
                placement,
                at,
                loaded.snapshot,
                loaded.activities,
            )
        }

    fun runtimeAdd(
        source: ActivityEntrySource,
        placement: RuntimeInsertionPlacement,
        at: Instant,
    ): SequenceRuntimeState = runtimeAddFor(null, placement, at) { source }

    fun runtimeAdd(
        expectedExecutionId: SequenceExecutionId,
        source: ActivityEntrySource,
        placement: RuntimeInsertionPlacement,
        at: Instant,
    ): SequenceRuntimeState = runtimeAddFor(expectedExecutionId, placement, at) { source }

    fun runtimeAddNewActivity(
        expectedExecutionId: SequenceExecutionId,
        draft: ActivityTemplateDraft,
        saveToLibrary: Boolean,
        placement: RuntimeInsertionPlacement,
        at: Instant,
    ): SequenceRuntimeState =
        runtimeAddFor(expectedExecutionId, placement, at) { commandAt ->
            require(draft.name.isNotBlank()) { "Activity name is required" }
            if (saveToLibrary) {
                val authoring = TemplateAuthoringRepository(database, TemplateAuthoringIds.random())
                val template = authoring.createActivityTemplateLocked(draft, TemplateLibraryPlacement(), commandAt)
                ActivityEntrySource.Template(template.id)
            } else {
                ActivityEntrySource.OneOff(draft.toOneOffDraft())
            }
        }

    // Roll back the insertion while retaining elapsed timer reconciliation.
    @Suppress("TooGenericExceptionCaught")
    private fun runtimeAddFor(
        expectedExecutionId: SequenceExecutionId?,
        placement: RuntimeInsertionPlacement,
        at: Instant,
        source: (Instant) -> ActivityEntrySource,
    ): SequenceRuntimeState =
        transaction {
            requireSequenceSession(expectedExecutionId)
            val loaded = loadSequenceRuntime(expectedExecutionId)
            val commandAt = persisted(at)
            val reconciled = sequenceEngine.reconcile(loaded.state, loaded.snapshot, loaded.activities, commandAt)
            persistSequenceRuntime(loaded, reconciled, at)
            val sql = database.openHelper.writableDatabase
            sql.execSQL("SAVEPOINT runtime_add")
            val result =
                try {
                    val prepared = prepareRuntimeAdd(source(commandAt), commandAt)
                    val activities = loaded.activities + (prepared.snapshot.id to prepared.snapshot)
                    val preparedLoaded = loaded.copy(state = reconciled, activities = activities)
                    val updated =
                        sequenceEngine.addRuntimeOccurrence(
                            reconciled,
                            prepared.snapshot,
                            placement,
                            commandAt,
                            loaded.snapshot,
                            activities,
                        )
                    database.activitySnapshotDao().insertAggregate(prepared.snapshot.toEntityAggregate())
                    persistSequenceRuntime(preparedLoaded, updated, commandAt, recordTimer = false)
                    prepared.templateId?.let { templateId ->
                        check(database.libraryDao().touchActivity(templateId, commandAt.toEpochMilli()) == 1) {
                            "ActivityTemplate is missing user state"
                        }
                    }
                    sql.execSQL("RELEASE SAVEPOINT runtime_add")
                    Result.success(RuntimeAddMutation(preparedLoaded, updated))
                } catch (failure: RuntimeException) {
                    sql.execSQL("ROLLBACK TO SAVEPOINT runtime_add")
                    sql.execSQL("RELEASE SAVEPOINT runtime_add")
                    Result.failure(failure)
                }
            result.map {
                recordSequenceTimerStart(it.loaded.state.children, it.updated, it.loaded.activities)
                it.updated
            }
        }.getOrThrow()

    fun endSequenceEarly(at: Instant): SequenceRuntimeState = endSequenceEarlyFor(null, at)

    fun endSequenceEarly(
        expectedExecutionId: SequenceExecutionId,
        at: Instant,
    ): SequenceRuntimeState = endSequenceEarlyFor(expectedExecutionId, at)

    private fun endSequenceEarlyFor(
        expectedExecutionId: SequenceExecutionId?,
        at: Instant,
    ): SequenceRuntimeState =
        runSequenceCommand(expectedExecutionId, at) { loaded, reconciled ->
            sequenceEngine.endEarly(reconciled, at, loaded.snapshot, loaded.activities)
        }

    fun returnToPrevious(
        id: SequenceExecutionId,
        expectedPrevious: SequenceOccurrenceId,
        expectedCurrent: SequenceOccurrenceId?,
        expectedUpdate: Instant,
        at: Instant,
    ) = transaction {
        val loaded = loadSequenceRuntime(id)
        val before = loaded.state
        val root = before.execution
        val previous = root.previousCompletedStep()
        if (previous == null ||
            previous.id != expectedPrevious ||
            root.currentOccurrenceId != expectedCurrent ||
            root.updatedAt != expectedUpdate
        ) {
            throw StaleSequenceTargetException("Sequence step changed")
        }
        val childDao = database.activityExecutionDao()
        val previousChild = requireNotNull(childDao.getAggregateByOccurrence(previous.id.value)).toDomain()
        val updatedAt = maxOf(persisted(at), root.updatedAt.plusMillis(1))
        val result =
            before.returnToPreviousStep(
                loaded.activities.getValue(previous.activitySnapshotId),
                previousChild,
                updatedAt,
                nextIntervalId,
                nextActivityPauseId,
            )
        val afterById = result.execution.intervals.associateBy { it.id }
        val removed = root.intervals.filter { afterById[it.id] != it }
        val dao = database.sequenceExecutionDao()
        removed.chunked(SQLITE_SAFE_BIND_COUNT).forEach { batch ->
            check(dao.discardIntervals(id.value, batch.map { it.id.value }) == batch.size)
        }
        before.currentChild?.let { check(childDao.discardSequenceChild(id.value, it.id.value) == 1) }
        val priorChildren =
            if (result.currentChild == null) {
                check(childDao.discardSequenceChild(id.value, previousChild.id.value) == 1)
                emptyMap()
            } else {
                mapOf(previous.id to previousChild)
            }
        val persistedBefore =
            before.copy(
                execution = root.copy(intervals = root.intervals.filter { afterById[it.id] == it }),
                children = priorChildren,
            )
        persistSequenceRuntime(loaded.copy(state = persistedBefore), result, at)
    }

    fun setSequencePauseComment(
        id: SequenceExecutionId,
        pauseId: SequenceIntervalId,
        comment: String?,
    ) = transaction {
        val loaded = loadSequenceRuntime(id)
        val pause =
            loaded.state.execution.intervals.singleOrNull {
                it.endedAt == null &&
                    it.kind == SequenceIntervalKind.EXPLICIT_PAUSE
            }
        if (pause?.id != pauseId) throw StaleSequenceTargetException("Pause changed")
        check(database.sequenceExecutionDao().updateOpenPauseComment(id.value, pauseId.value, comment) == 1)
    }

    fun startNextSequenceStep(at: Instant): SequenceRuntimeState = startNextSequenceStepFor(null, at)

    fun startNextSequenceStep(
        expectedExecutionId: SequenceExecutionId,
        at: Instant,
    ): SequenceRuntimeState = startNextSequenceStepFor(expectedExecutionId, at)

    private fun startNextSequenceStepFor(
        expectedExecutionId: SequenceExecutionId?,
        at: Instant,
    ): SequenceRuntimeState =
        transaction {
            requireSequenceSession(expectedExecutionId, ActiveSessionState.WAITING_NEXT)
            val loaded = loadSequenceRuntime(expectedExecutionId)
            val updated = sequenceEngine.startNext(loaded.state, at, loaded.snapshot, loaded.activities)
            persistSequenceRuntime(loaded, updated, at)
            updated
        }

    fun pauseActiveSequence(at: Instant): SequenceRuntimeState = pauseActiveSequenceFor(null, at)

    fun pauseActiveSequence(
        expectedExecutionId: SequenceExecutionId,
        at: Instant,
    ): SequenceRuntimeState = pauseActiveSequenceFor(expectedExecutionId, at)

    private fun pauseActiveSequenceFor(
        expectedExecutionId: SequenceExecutionId?,
        at: Instant,
    ): SequenceRuntimeState {
        val result =
            transaction {
                requireSequenceSession(expectedExecutionId)
                val loaded = loadSequenceRuntime(expectedExecutionId)
                val reconciled = sequenceEngine.reconcile(loaded.state, loaded.snapshot, loaded.activities, at)
                if (reconciled.execution.status == SequenceExecutionStatus.COMPLETED) {
                    persistSequenceRuntime(loaded, reconciled, at)
                    return@transaction PauseSequenceResult(reconciled, true)
                }
                if (reconciled.execution.currentOccurrenceId == null &&
                    reconciled.execution.intervals
                        .singleOrNull { it.endedAt == null }
                        ?.kind ==
                    SequenceIntervalKind.IMPLICIT_IDLE
                ) {
                    persistSequenceRuntime(loaded, reconciled, at)
                    return@transaction PauseSequenceResult(reconciled, false)
                }
                val paused = sequenceEngine.pause(reconciled, at, loaded.snapshot, loaded.activities)
                persistSequenceRuntime(loaded, paused, at)
                PauseSequenceResult(paused, true)
            }
        require(result.applied) { "WAITING_NEXT is already an idle state" }
        return result.state
    }

    fun resumeActiveSequence(at: Instant): SequenceRuntimeState = resumeActiveSequenceFor(null, at)

    fun resumeActiveSequence(
        expectedExecutionId: SequenceExecutionId,
        at: Instant,
    ): SequenceRuntimeState = resumeActiveSequenceFor(expectedExecutionId, at)

    private fun resumeActiveSequenceFor(
        expectedExecutionId: SequenceExecutionId?,
        at: Instant,
    ): SequenceRuntimeState =
        transaction {
            requireSequenceSession(expectedExecutionId, ActiveSessionState.PAUSED)
            val loaded = loadSequenceRuntime(expectedExecutionId)
            val resumed = sequenceEngine.resume(loaded.state, at, loaded.snapshot, loaded.activities)
            persistSequenceRuntime(loaded, resumed, at)
            resumed
        }

    private fun reconcileActivityLocked(
        now: Instant,
        before: ActiveActivityRuntime? = null,
    ): List<RuntimeDeadlineFeedback> {
        val runtime = before ?: (getActiveRuntimeLocked() as? ActiveActivityRuntime) ?: return emptyList()
        val session = runtime.session
        if (session.state == ActiveSessionState.PAUSED) return emptyList()
        val id = requireNotNull(session.activityExecutionId).value
        val execution = runtime.execution
        val snapshot = runtime.snapshot
        if (snapshot.timeTrackingMode != TimeTrackingMode.TIMER) return emptyList()
        val deadline =
            TimerDeadlineCalculator.deadline(
                execution,
                requireNotNull(snapshot.timerTarget),
                snapshot.settings.timerZeroBehavior,
            ) ?: return emptyList()
        if (deadline <= persisted(now)) {
            if (deadline < execution.updatedAt) {
                // A corrected start can put zero before the edit (even before creation).
                // Keep the mutation clock monotonic and the completion at the logical timer boundary.
                val duration = measuredActivityDuration(requireNotNull(execution.startedAt), deadline, execution.pauses)
                check(duration == snapshot.timerTarget)
                val finished =
                    execution.copy(
                        status = ActivityExecutionStatus.COMPLETED,
                        completedAt = deadline,
                        activeDuration = duration,
                        updatedAt = maxOf(execution.updatedAt, persisted(now)),
                        endZoneId = endpointZones?.takeIf { deadline == persisted(now) }?.currentZoneId(),
                    )
                ActivityExecutionValidator.requireValid(finished, snapshot)
                database.activityExecutionDao().replaceActivityAggregate(finished.toEntityAggregate())
            } else {
                completeObservedActivity(id, deadline.toEpochMilli(), now)
            }
            fulfillActivityPlanIfLinked(ActivityExecutionId(id))
            check(database.activeSessionDao().clear() == 1)
            return listOf(
                RuntimeDeadlineFeedback(
                    com.alexandr5476.lifetracing.domain.RuntimeDeadline(
                        deadline,
                        RuntimeDeadlineKind.ACTIVITY_TIMER_ZERO,
                        ActiveSessionKind.ACTIVITY,
                        id,
                    ),
                    snapshot.settings.timerEndSound,
                    snapshot.settings.timerEndVibration,
                ),
            )
        }
        return emptyList()
    }

    private fun completeObservedActivity(
        id: String,
        endMs: Long,
        observedAt: Instant,
    ) {
        val dao = database.activityExecutionDao()
        dao.complete(id, endMs)
        if (endMs == observedAt.toEpochMilli()) {
            endpointZones?.currentZoneId()?.let { zone -> dao.recordEndZone(id, endMs, zone.id) }
        }
    }

    private fun reconcileSequenceLocked(
        now: Instant,
        beforeRuntime: ActiveSequenceRuntime? = null,
    ): List<RuntimeDeadlineFeedback> {
        val loaded = loadSequenceRuntime()
        val before = beforeRuntime?.execution ?: loaded.state.execution
        val after = sequenceEngine.reconcile(loaded.state, loaded.snapshot, loaded.activities, now)
        val events = sequenceEvents(before, after.execution, loaded.snapshot, loaded.activities)
        persistSequenceRuntime(loaded, after, now)
        return events
    }

    private fun sequenceEvents(
        before: com.alexandr5476.lifetracing.domain.SequenceExecution,
        after: com.alexandr5476.lifetracing.domain.SequenceExecution,
        snapshot: SequenceConfigSnapshot,
        activities: Map<ActivitySnapshotId, ActivityConfigSnapshot>,
    ): List<RuntimeDeadlineFeedback> {
        val previous = before.occurrences.associateBy { it.id }
        val steps =
            snapshot.nodes
                .flatMap {
                    when (it) {
                        is SequenceSnapshotActivityStep -> listOf(it)
                        is SequenceSnapshotRepeatBlock -> it.children
                    }
                }.associateBy { it.id }
        val countdownEntries =
            after.intervals
                .asSequence()
                .filter { it.kind == SequenceIntervalKind.TRANSITION_COUNTDOWN && it.endedAt != null }
                .map { requireNotNull(it.occurrenceId) to requireNotNull(it.endedAt) }
                .toHashSet()
        return after.occurrences
            .flatMap { occurrence ->
                val old = previous.getValue(occurrence.id)
                val naturalTimerEnd =
                    old.completedAt == null &&
                        occurrence.completionReason ==
                        com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason.NATURAL_TIMER_END
                val enteredAt = occurrence.enteredAt
                val countdownEntry =
                    old.enteredAt == null && enteredAt != null && (occurrence.id to enteredAt) in countdownEntries
                if (!naturalTimerEnd && !countdownEntry) return@flatMap emptyList()
                val source = occurrence.sourceSequenceSnapshotNodeId
                val activity = activities.getValue(occurrence.activitySnapshotId)
                val settings =
                    source?.let {
                        EffectiveSequenceStepSettingsResolver.resolve(
                            steps.getValue(it),
                            activity,
                            snapshot.settings,
                            false,
                        )
                    } ?: EffectiveSequenceStepSettingsResolver.resolve(activity, snapshot.settings, false)
                buildList {
                    if (naturalTimerEnd) {
                        add(
                            RuntimeDeadlineFeedback(
                                com.alexandr5476.lifetracing.domain.RuntimeDeadline(
                                    requireNotNull(occurrence.completedAt),
                                    RuntimeDeadlineKind.SEQUENCE_TIMER_ZERO,
                                    ActiveSessionKind.SEQUENCE,
                                    after.id.value,
                                    occurrence.id,
                                ),
                                settings.timerEndSound,
                                settings.timerEndVibration,
                            ),
                        )
                    }
                    if (countdownEntry) {
                        add(
                            RuntimeDeadlineFeedback(
                                com.alexandr5476.lifetracing.domain.RuntimeDeadline(
                                    enteredAt,
                                    RuntimeDeadlineKind.SEQUENCE_TRANSITION_COUNTDOWN,
                                    ActiveSessionKind.SEQUENCE,
                                    after.id.value,
                                    occurrence.id,
                                ),
                                settings.timerEndSound,
                                settings.timerEndVibration,
                            ),
                        )
                    }
                }
            }.sortedBy { it.deadline.at }
    }

    private fun persistSequenceRuntime(
        loaded: LoadedSequenceRuntime,
        after: SequenceRuntimeState,
        observedAt: Instant,
        recordTimer: Boolean = true,
    ) {
        val before = loaded.state
        val snapshot = loaded.snapshot
        val activities = loaded.activities
        require(after.children.keys.containsAll(before.children.keys)) {
            "Runtime transitions cannot remove known child executions"
        }
        SequenceExecutionValidator.requireValid(after.execution, snapshot)
        if (after.execution.status == SequenceExecutionStatus.RUNNING ||
            after.execution.status == SequenceExecutionStatus.PAUSED
        ) {
            val session = sequenceSession(after.execution)
            ActiveSequenceStateResolver.resolve(
                ActiveSequenceRuntime(
                    session,
                    after.execution,
                    snapshot,
                    activities,
                    after.currentChild,
                    transitionCountdownTargetId(session, after.execution),
                ),
            )
        }
        requireValidSequenceRuntimeChildren(after, activities)
        database.sequenceExecutionDao().persistRuntimeDelta(
            before.execution.toEntityAggregate(),
            after.execution.toEntityAggregate(),
        )
        val zone = endpointZones?.currentZoneId()
        val boundary = persisted(observedAt)
        if (zone != null && after.execution.endedAt == boundary && before.execution.endedAt == null) {
            database.sequenceExecutionDao().recordEndZone(after.execution.id.value, boundary.toEpochMilli(), zone.id)
        }
        val children =
            after.children.mapValues { (occurrence, child) ->
                val primaryInstant = child.startedAt ?: child.completedAt
                if (zone != null && before.children[occurrence] == null && primaryInstant == boundary) {
                    val local = boundary.atZone(zone)
                    child
                        .copy(
                            originalZoneId = zone,
                            originalUtcOffsetMinutes = local.offset.totalSeconds / 60,
                            primaryLocalDate = local.toLocalDate(),
                        ).toEntityAggregate()
                } else {
                    child.toEntityAggregate()
                }
            }
        val childDao = database.activityExecutionDao()
        val validationScope = childDao.sequenceChildValidationScope(children.values.toList())
        children.forEach { (occurrenceId, child) ->
            val previous = before.children[occurrenceId]
            if (previous == null) {
                childDao.insertAggregate(child, validationScope)
            } else {
                childDao.persistSequenceChildDelta(
                    previous.toEntityAggregate(),
                    child,
                    validationScope,
                )
            }
            if (zone != null &&
                child.execution.completedAtMs == boundary.toEpochMilli() &&
                previous?.completedAt == null
            ) {
                childDao.recordEndZone(child.execution.id, boundary.toEpochMilli(), zone.id)
            }
        }
        when (after.execution.status) {
            SequenceExecutionStatus.COMPLETED,
            SequenceExecutionStatus.ENDED_EARLY,
            -> {
                fulfillSequencePlanIfLinked(after.execution.id)
                check(database.activeSessionDao().clear() == 1)
            }
            SequenceExecutionStatus.RUNNING,
            SequenceExecutionStatus.PAUSED,
            ->
                if (before.execution != after.execution) {
                    val session = sequenceSession(after.execution)
                    check(
                        database.activeSessionDao().updateState(
                            session.state.name,
                            session.updatedAt.toEpochMilli(),
                        ) == 1,
                    )
                }
        }
        if (recordTimer) recordSequenceTimerStart(before.children, after, activities)
    }

    private fun runSequenceCommand(
        expectedExecutionId: SequenceExecutionId?,
        at: Instant,
        command: (LoadedSequenceRuntime, SequenceRuntimeState) -> SequenceRuntimeState,
    ): SequenceRuntimeState =
        transaction {
            requireSequenceSession(expectedExecutionId)
            val loaded = loadSequenceRuntime(expectedExecutionId)
            val reconciled = sequenceEngine.reconcile(loaded.state, loaded.snapshot, loaded.activities, at)
            val result =
                try {
                    Result.success(command(loaded, reconciled))
                } catch (failure: IllegalArgumentException) {
                    Result.failure(failure)
                } catch (failure: NoSuchElementException) {
                    Result.failure(failure)
                }
            persistSequenceRuntime(loaded, result.getOrElse { reconciled }, at)
            result
        }.getOrThrow()

    private fun prepareRuntimeAdd(
        source: ActivityEntrySource,
        commandAt: Instant,
    ): RuntimeAddSource =
        when (source) {
            is ActivityEntrySource.Template -> {
                val template =
                    requireNotNull(database.activityTemplateDao().getAggregate(source.id.value)) {
                        "Unknown ActivityTemplate: ${source.id.value}"
                    }.toDomain()
                require(template.deletedAt == null) { "Archived ActivityTemplate cannot be used directly" }
                RuntimeAddSource(activitySnapshotFactory.fromTemplate(template, commandAt), source.id.value)
            }
            is ActivityEntrySource.OneOff ->
                RuntimeAddSource(activitySnapshotFactory.fromOneOff(source.draft, commandAt).snapshot)
            is ActivityEntrySource.Plan ->
                throw IllegalArgumentException("Plan is not a Runtime Add source")
        }

    private fun loadSequenceRuntime(expectedExecutionId: SequenceExecutionId? = null): LoadedSequenceRuntime {
        val session = requireSequenceSession(expectedExecutionId)
        val id = requireNotNull(session.sequenceExecutionId).value
        val execution = requireNotNull(database.sequenceExecutionDao().getAggregate(id)).toDomain()
        val snapshot = loadSequenceSnapshot(execution.snapshotId)
        val activities = loadActivitySnapshots(snapshot, execution.occurrences.map { it.activitySnapshotId })
        SequenceExecutionValidator.requireValid(execution, snapshot)
        val child =
            execution.currentOccurrenceId?.let { occurrenceId ->
                database.activityExecutionDao().getAggregateByOccurrence(occurrenceId.value)?.toDomain()
            }
        return LoadedSequenceRuntime(
            SequenceRuntimeState(
                execution,
                child?.let { mapOf(requireNotNull(execution.currentOccurrenceId) to it) }.orEmpty(),
            ),
            snapshot,
            activities,
        )
    }

    internal fun getActiveSessionLocked(): ActiveSession? {
        val session = database.activeSessionDao().get() ?: return null
        when (session.kind) {
            ActiveSessionKind.ACTIVITY -> validateActivitySession(session)
            ActiveSessionKind.SEQUENCE -> validateSequenceSession(session)
        }
        return session
    }

    private fun requireLiveSlot() {
        if (getActiveSessionLocked() != null) throw LiveSessionConflictException()
    }

    internal fun getActiveRuntimeLocked(): ActiveRuntime? {
        val session = getActiveSessionLocked() ?: return null
        return when (session.kind) {
            ActiveSessionKind.ACTIVITY -> {
                val execution =
                    requireNotNull(
                        database.activityExecutionDao().getAggregate(requireNotNull(session.activityExecutionId).value),
                    ).toDomain()
                ActiveActivityRuntime(session, execution, loadActivitySnapshot(execution.snapshotId))
            }
            ActiveSessionKind.SEQUENCE -> {
                val loaded = loadSequenceRuntime()
                withComments(
                    ActiveSequenceRuntime(
                        session,
                        loaded.state.execution,
                        loaded.snapshot,
                        loaded.activities,
                        loaded.state.currentChild,
                        transitionCountdownTargetId(session, loaded.state.execution),
                    ),
                )
            }
        }
    }

    private fun withComments(runtime: ActiveSequenceRuntime): ActiveSequenceRuntime {
        val notes =
            database.sequenceExecutionDao().historyComments(runtime.execution.id.value).associate {
                it.target to
                    it.text
            }
        val root = notes[ROOT_COMMENT]
        return runtime.copy(
            snapshot =
                if (root ==
                    null
                ) {
                    runtime.snapshot
                } else {
                    runtime.snapshot.copy(shortComment = root.ifBlank { null })
                },
            stepComments =
                runtime.execution.occurrences
                    .mapNotNull { row ->
                        notes[stepCommentKey(row.id.value)]?.let { row.id to it }
                    }.toMap(),
        )
    }

    private fun validateActivitySession(session: ActiveSession) {
        val execution =
            requireNotNull(
                database.activityExecutionDao().getAggregate(requireNotNull(session.activityExecutionId).value),
            ) {
                "Active ActivityExecution is missing"
            }.toDomain()
        val snapshot = loadActivitySnapshot(execution.snapshotId)
        ActivityExecutionValidator.requireValid(execution, snapshot)
        require(execution.context == ActivityExecutionContext.STANDALONE && execution.deletedAt == null) {
            "Active Activity must point to a non-deleted standalone execution"
        }
        require(
            (session.state == ActiveSessionState.RUNNING && execution.status == ActivityExecutionStatus.RUNNING) ||
                (session.state == ActiveSessionState.PAUSED && execution.status == ActivityExecutionStatus.PAUSED),
        ) { "Active Activity state disagrees with its execution" }
    }

    private fun validateSequenceSession(session: ActiveSession) {
        val id = requireNotNull(session.sequenceExecutionId).value
        val execution =
            requireNotNull(database.sequenceExecutionDao().getAggregate(id)) { "Active SequenceExecution is missing" }
                .toDomain()
        val snapshot = loadSequenceSnapshot(execution.snapshotId)
        val activities = loadActivitySnapshots(snapshot, execution.occurrences.map { it.activitySnapshotId })
        SequenceExecutionValidator.requireValid(execution, snapshot)
        val current =
            execution.currentOccurrenceId?.let { currentId ->
                execution.occurrences.single { it.id == currentId }
            }
        val currentChild =
            current?.let { database.activityExecutionDao().getAggregateByOccurrence(it.id.value)?.toDomain() }
        if (current != null) {
            validateCurrentChild(
                execution.id,
                current.id,
                activities.getValue(current.activitySnapshotId),
                session.state == ActiveSessionState.PAUSED,
                currentChild,
            )
        }
        val runtime =
            ActiveSequenceRuntime(
                session,
                execution,
                snapshot,
                activities,
                currentChild,
                transitionCountdownTargetId(session, execution),
            )
        ActiveSequenceStateResolver.resolve(runtime)
    }

    private fun transitionCountdownTargetId(
        session: ActiveSession,
        execution: com.alexandr5476.lifetracing.domain.SequenceExecution,
    ): SequenceOccurrenceId? =
        when {
            execution.currentOccurrenceId != null || session.state == ActiveSessionState.WAITING_NEXT -> null
            else -> requireNotNull(nextRemainingOccurrence(execution)).id
        }

    private fun validateCurrentChild(
        sequenceId: SequenceExecutionId,
        occurrenceId: SequenceOccurrenceId,
        snapshot: ActivityConfigSnapshot,
        paused: Boolean,
        child: ActivityExecution?,
    ) {
        if (snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
            require(child == null) { "Current No-live Step cannot have a running child execution" }
            return
        }
        requireNotNull(child) { "Current timed Step is missing its child execution" }
        ActivityExecutionValidator.requireValid(child, snapshot)
        require(child.sequenceExecutionId == sequenceId && child.sequenceOccurrenceId == occurrenceId) {
            "Current child ownership disagrees with its Sequence"
        }
        require(child.status == if (paused) ActivityExecutionStatus.PAUSED else ActivityExecutionStatus.RUNNING) {
            "Current child state disagrees with its Sequence session"
        }
    }

    private fun sequenceSession(execution: com.alexandr5476.lifetracing.domain.SequenceExecution): ActiveSession {
        val state =
            when (execution.status) {
                SequenceExecutionStatus.PAUSED -> ActiveSessionState.PAUSED
                SequenceExecutionStatus.RUNNING ->
                    if (execution.currentOccurrenceId == null &&
                        execution.intervals.singleOrNull { it.endedAt == null }?.kind ==
                        SequenceIntervalKind.IMPLICIT_IDLE
                    ) {
                        ActiveSessionState.WAITING_NEXT
                    } else {
                        ActiveSessionState.RUNNING
                    }
                else -> error("Terminal Sequence cannot own an active session")
            }
        return ActiveSession(ActiveSessionKind.SEQUENCE, state, null, execution.id, execution.updatedAt)
    }

    private fun requireActivitySession(state: ActiveSessionState): ActiveSession =
        requireNotNull(getActiveSessionLocked()).also {
            require(it.kind == ActiveSessionKind.ACTIVITY && it.state == state) { "Activity session state mismatch" }
        }

    private fun requireSequenceSession(
        expectedExecutionId: SequenceExecutionId? = null,
        expectedState: ActiveSessionState? = null,
    ): ActiveSession {
        if (expectedExecutionId != null) {
            val raw = database.activeSessionDao().get()
            if (raw?.kind != ActiveSessionKind.SEQUENCE || raw.sequenceExecutionId != expectedExecutionId) {
                throw StaleSequenceRouteException()
            }
        }
        return requireNotNull(getActiveSessionLocked()).also {
            require(it.kind == ActiveSessionKind.SEQUENCE && (expectedState == null || it.state == expectedState)) {
                "Sequence session state mismatch"
            }
        }
    }

    private fun updateSession(
        state: ActiveSessionState,
        at: Instant,
    ) {
        check(database.activeSessionDao().updateState(state.name, persisted(at).toEpochMilli()) == 1)
    }

    private fun loadActivitySnapshot(id: ActivitySnapshotId): ActivityConfigSnapshot =
        requireNotNull(
            database.activitySnapshotDao().displayAggregate(id.value),
        ) { "Unknown Activity snapshot: ${id.value}" }
            .toDomain()

    private fun noLiveExecution(
        snapshot: ActivityConfigSnapshot,
        completedAt: Instant,
        zoneId: ZoneId,
        planEntryId: PlanEntryId?,
        createdAt: Instant,
        valueOverrides: List<ActivityExecutionValueOverride>,
    ): ActivityExecution {
        val generated = activityFactory.completeNoLiveNow(snapshot, completedAt, zoneId, planEntryId, createdAt)
        return ActivityExecutionValuePolicy
            .apply(generated, snapshot, valueOverrides)
            .also { ActivityExecutionValidator.requireValid(it, snapshot) }
    }

    private fun requireStartablePlan(
        id: PlanEntryId,
        kind: PlanTrackableKind,
        expected: PlanActionIdentity? = null,
    ): PlanEntry {
        val plan =
            requireNotNull(database.planEntryDao().getById(id.value)) { "Unknown Plan: ${id.value}" }
                .toDomain()
        if (expected != null) {
            if (plan.actionIdentity() != expected) throw StalePlanActionException()
            require(plan.target.precision != PlanningPrecision.MONTH) { "Month Plan actions are deferred" }
        }
        require(plan.kind == kind && plan.status == PlanEntryStatus.PLANNED) { "Plan is not startable for $kind" }
        val engaged =
            when (kind) {
                PlanTrackableKind.ACTIVITY -> database.planEntryDao().hasLiveActivity(id.value)
                PlanTrackableKind.SEQUENCE -> database.planEntryDao().hasLiveSequence(id.value)
            }
        require(!engaged) { "Plan already has a linked live execution" }
        when (kind) {
            PlanTrackableKind.ACTIVITY -> {
                val snapshot = loadActivitySnapshot(requireNotNull(plan.activitySnapshotId))
                plan.requireSnapshotProvenance(
                    snapshot.sourceTemplateId?.value,
                    snapshot.sourceRevision,
                    "Activity snapshot",
                )
            }
            PlanTrackableKind.SEQUENCE -> {
                val snapshot = loadSequenceSnapshot(requireNotNull(plan.sequenceSnapshotId))
                plan.requireSnapshotProvenance(
                    snapshot.sourceTemplateId?.value,
                    snapshot.sourceRevision,
                    "Sequence snapshot",
                )
            }
        }
        return plan
    }

    private fun fulfillActivityPlanIfLinked(id: ActivityExecutionId) {
        val execution = requireNotNull(database.activityExecutionDao().getAggregate(id.value)).toDomain()
        val planId = execution.planEntryId ?: return
        val completedAt = requireNotNull(execution.completedAt)
        val original = requireNotNull(database.planEntryDao().getById(planId.value)?.activitySnapshotId)
        check(database.activityExecutionDao().matchingActivityConfiguration(original, execution.snapshotId.value))
        check(
            database.planEntryDao().fulfillActivity(
                planId.value,
                original,
                execution.id.value,
                completedAt.toEpochMilli(),
            ) == 1,
        ) { "Linked Activity Plan cannot be fulfilled" }
    }

    private fun fulfillSequencePlanIfLinked(
        id: SequenceExecutionId,
        commandTime: Instant? = null,
    ) {
        val execution = requireNotNull(database.sequenceExecutionDao().getAggregate(id.value)).toDomain()
        val planId = execution.planEntryId ?: return
        require(
            execution.status == SequenceExecutionStatus.COMPLETED ||
                execution.status == SequenceExecutionStatus.ENDED_EARLY,
        ) { "Only terminal Sequence fulfills a Plan" }
        val endedAt = requireNotNull(execution.endedAt)
        check(
            database.planEntryDao().fulfillSequence(
                planId.value,
                execution.snapshotId.value,
                execution.id.value,
                endedAt.toEpochMilli(),
                (commandTime ?: endedAt).toEpochMilli(),
            ) == 1,
        ) { "Linked Sequence Plan cannot be fulfilled" }
    }

    private fun loadSequenceSnapshot(id: SequenceSnapshotId): SequenceConfigSnapshot =
        requireNotNull(
            database.sequenceSnapshotDao().getAggregate(id.value),
        ) { "Unknown Sequence snapshot: ${id.value}" }
            .toDomain()

    private fun loadActivitySnapshots(
        snapshot: SequenceConfigSnapshot,
        occurrenceSnapshotIds: Collection<ActivitySnapshotId> = emptyList(),
    ): Map<ActivitySnapshotId, ActivityConfigSnapshot> {
        val ids =
            (
                snapshot.nodes.flatMap {
                    when (it) {
                        is com.alexandr5476.lifetracing.domain.SequenceSnapshotActivityStep ->
                            listOf(it.activitySnapshotId)
                        is com.alexandr5476.lifetracing.domain.SequenceSnapshotRepeatBlock ->
                            it.children.map(
                                com.alexandr5476.lifetracing.domain.SequenceSnapshotActivityStep::activitySnapshotId,
                            )
                    }
                } + occurrenceSnapshotIds
            ).distinct()
        return ids
            .map(ActivitySnapshotId::value)
            .chunked(SQLITE_SAFE_BIND_COUNT)
            .flatMap(database.activitySnapshotDao()::displayAggregates)
            .associate {
                val domain = it.toDomain()
                domain.id to domain
            }.also { loaded ->
                require(loaded.keys == ids.toSet()) { "Sequence is missing Activity snapshot metadata" }
            }
    }

    private fun recordTimerStart(
        snapshot: ActivityConfigSnapshot,
        execution: ActivityExecution,
    ) {
        if (snapshot.timeTrackingMode == TimeTrackingMode.TIMER) {
            timerWrite.get()?.record(execution)
        }
    }

    private fun recordSequenceTimerStart(
        previousChildren: Map<SequenceOccurrenceId, ActivityExecution>,
        state: SequenceRuntimeState,
        activities: Map<ActivitySnapshotId, ActivityConfigSnapshot>,
    ) {
        val write = timerWrite.get() ?: return
        if (write.start != null) return
        // The canonical engine creates a child only when a timed occurrence actually enters.
        // Children created and completed inside reconciliation are also present in this delta.
        val timer =
            state.children.entries.firstOrNull { (occurrence, child) ->
                occurrence !in previousChildren &&
                    activities.getValue(child.snapshotId).timeTrackingMode == TimeTrackingMode.TIMER
            }
        timer?.let { write.record(it.value) }
    }

    private fun TimerWrite.record(execution: ActivityExecution) {
        if (start == null) start = CommittedLiveTimerStart(execution.id, execution.sequenceExecutionId)
    }

    private fun <T> transaction(block: () -> T): T = transactionWithTimerStarts(block)

    @Suppress("TooGenericExceptionCaught") // A post-commit observer must never fail the accepted writer.
    internal fun <T> transactionWithTimerStarts(block: () -> T): T {
        val observer = onTimerStarted
        if (observer == null || timerWrite.get() != null || database.inTransaction()) {
            return database.runInTransaction(Callable(block))
        }
        val write = TimerWrite()
        timerWrite.set(write)
        val result =
            try {
                database.runInTransaction(Callable(block))
            } finally {
                timerWrite.remove()
            }
        write.start?.let {
            try {
                observer(it)
            } catch (failure: RuntimeException) {
                Log.w("LiveSessionRepository", "Committed Timer observation failed", failure)
            }
        }
        return result
    }

    private data class LoadedSequenceRuntime(
        val state: SequenceRuntimeState,
        val snapshot: SequenceConfigSnapshot,
        val activities: Map<ActivitySnapshotId, ActivityConfigSnapshot>,
    )

    private data class PauseSequenceResult(
        val state: SequenceRuntimeState,
        val applied: Boolean,
    )

    private data class RuntimeAddSource(
        val snapshot: ActivityConfigSnapshot,
        val templateId: String? = null,
    )

    private data class RuntimeAddMutation(
        val loaded: LoadedSequenceRuntime,
        val updated: SequenceRuntimeState,
    )
}

private fun persisted(instant: Instant): Instant = Instant.ofEpochMilli(instant.toEpochMilli())

// The caller validates the Sequence aggregate before validating its child ownership.
internal fun requireValidSequenceRuntimeChildren(
    state: SequenceRuntimeState,
    activities: Map<ActivitySnapshotId, ActivityConfigSnapshot>,
) {
    val occurrencesById = state.execution.occurrences.associateBy { it.id }
    state.children.forEach { (occurrenceId, child) ->
        val occurrence = occurrencesById.getValue(occurrenceId)
        ActivityExecutionValidator.requireValid(child, activities.getValue(occurrence.activitySnapshotId))
        require(
            child.context == ActivityExecutionContext.SEQUENCE_CHILD &&
                child.sequenceExecutionId == state.execution.id &&
                child.sequenceOccurrenceId == occurrenceId,
        ) { "Sequence child ownership disagrees with the intended runtime state" }
    }
    val current = state.execution.currentOccurrenceId?.let(state.children::get)
    val currentOccurrence =
        state.execution.currentOccurrenceId?.let(occurrencesById::getValue)
    if (currentOccurrence != null) {
        if (activities.getValue(currentOccurrence.activitySnapshotId).timeTrackingMode ==
            TimeTrackingMode.NO_LIVE_TRACKING
        ) {
            require(current == null) { "Current No-live Step cannot have a child execution" }
        } else {
            requireNotNull(current) { "Current timed Step requires its child execution" }
            require(
                current.status ==
                    if (state.execution.status == SequenceExecutionStatus.PAUSED) {
                        ActivityExecutionStatus.PAUSED
                    } else {
                        ActivityExecutionStatus.RUNNING
                    },
            ) { "Current child state disagrees with the intended Sequence state" }
        }
    }
}
