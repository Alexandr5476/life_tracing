package com.alexandr5476.lifetracing

import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import com.alexandr5476.lifetracing.data.persistence.StatisticsRepository
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CompletedHistoryQuery
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DailyRead
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.FocusedPlanAction
import com.alexandr5476.lifetracing.domain.HistoryDateRange
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason
import com.alexandr5476.lifetracing.domain.PlanEntry
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanSchedule
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineKind
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceRepeatBlockDraft
import com.alexandr5476.lifetracing.domain.SequenceSnapshotRepeatBlock
import com.alexandr5476.lifetracing.domain.SequenceStepOverrides
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateSettings
import com.alexandr5476.lifetracing.domain.StatisticsFieldDetail
import com.alexandr5476.lifetracing.domain.StatisticsFieldId
import com.alexandr5476.lifetracing.domain.StatisticsOverview
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesDetail
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.plan.PlanExecutionCommit
import com.alexandr5476.lifetracing.plan.PlanExecutionDurableCommand
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeCoordinator
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeDeadlineScheduler
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeFeedbackDispatcher
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeNotificationPublisher
import com.alexandr5476.lifetracing.runtime.RuntimeAlarmBackend
import com.alexandr5476.lifetracing.runtime.RuntimeCoordinatorRecoveryTest
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** A physical Plan journey driven by the production writer, coordinator and platform adapters. */
internal class SequenceAuthorizationJourney(
    private val store: RuntimeRecoveryStore,
) : AutoCloseable {
    private val start = Instant.parse("2026-01-12T22:00:00Z")
    private val zone = ZoneOffset.ofHours(3)
    private val date = start.atOffset(zone).toLocalDate()
    private val second = Duration.ofSeconds(1)
    private val timerTarget = second.multipliedBy(5)
    private val transition = second.multipliedBy(3)
    private val notification = SequenceAuthorizationNotificationSlot()
    private val alarm = InexactAlarmSlot()
    private val local = RuntimeCoordinatorRecoveryTest.RecordingLocalDriver()
    private val clock = RuntimeCoordinatorRecoveryTest.MutableWallClock(start)
    private val elapsed = RuntimeCoordinatorRecoveryTest.MutableMonotonicClock(0)
    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(dispatcher)
    private var sounds = 0
    private var vibrations = 0
    private val coordinator =
        AndroidRuntimeCoordinator(
            store.live,
            clock,
            elapsed,
            AndroidRuntimeDeadlineScheduler(alarm),
            local,
            AndroidRuntimeFeedbackDispatcher({ sounds++ }, { vibrations++ }),
            AndroidRuntimeNotificationPublisher(notification),
        )
    val graph =
        LifeTracingRuntimeGraph(
            scope,
            coordinator,
            DailyControllerOwner { error("Authorization must not read Daily UI state") },
            { error("Launcher is outside this journey") },
            { error("Library UI is outside this journey") },
            { error("Editor is outside this journey") },
        )
    private val activity =
        store.authoring.createActivityTemplate(
            ActivityTemplateDraft(
                "Repeated Timer",
                null,
                TimeTrackingMode.TIMER,
                timerTarget,
                settings =
                    ActivityTemplateSettings(
                        timerZeroBehavior = TimerZeroBehavior.OVERTIME,
                        timerEndSound = false,
                    ),
                fields =
                    listOf(
                        ActivityFieldDraft(
                            DraftIdentity.New("repetitions"),
                            0,
                            "Repetitions",
                            CustomFieldType.NUMBER,
                            displayPrecision = 0,
                            defaultNumberScaled = 0,
                            isMainValue = true,
                        ),
                    ),
            ),
            createdAt = start,
        )
    private val template =
        store.authoring.createSequenceTemplate(
            SequenceTemplateDraft(
                "Planned Repeat",
                null,
                settings =
                    SequenceTemplateSettings(
                        beforeEachStepCountdown = transition,
                        transitionSound = false,
                        transitionVibration = false,
                    ),
                nodes =
                    listOf(
                        SequenceNodeDraft.Repeat(
                            SequenceRepeatBlockDraft(
                                DraftIdentity.New("repeat"),
                                0,
                                2,
                                listOf(
                                    ActivityStepDraft(
                                        DraftIdentity.New("step"),
                                        0,
                                        StepActivityDraft.FromTemplate(activity.id),
                                        SequenceStepOverrides(
                                            timerZeroBehavior = TimerZeroBehavior.FINISH,
                                            timerEndSound = true,
                                            timerEndVibration = true,
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
            ),
            createdAt = start,
        )
    private val plan =
        store.plans.createSequencePlanFromTemplate(
            template.id,
            PlanSchedule.ExactDay(start.atOffset(zone).toLocalDateTime(), zone),
            start,
        )
    private val focused = store.planReads.getFocusedAction(plan.id)
    private val execution =
        (
            executePlanCommand(
                PlanExecutionDurableCommand(focused.identity, false, emptyList(), start, zone),
                store.live,
            ) as PlanExecutionCommit.Sequence
        ).executionId
    private val accepted = runtime()
    private val paused = store.live.pauseActiveSequence(execution, start.plusSeconds(1))
    private val resumed = store.live.resumeActiveSequence(execution, start.plusSeconds(3))
    private val before = runtime()
    private val firstDeadline = deadline()
    private val beforeAuthorization = store.durableFacts()
    private var secondChild: ActivityExecutionId? = null

    fun assertAccepted() =
        runBlocking {
            val child = requireNotNull(accepted.currentChild)
            val frozen = accepted.activitySnapshots.getValue(child.snapshotId)
            val repeat = accepted.snapshot.nodes.single() as SequenceSnapshotRepeatBlock
            val step = repeat.children.single()
            assertEquals(execution, accepted.session.sequenceExecutionId)
            assertEquals(plan.id, accepted.execution.planEntryId)
            assertEquals(plan.sequenceSnapshotId, accepted.snapshot.id)
            assertEquals(template.id, accepted.snapshot.sourceTemplateId)
            assertEquals(template.revision, accepted.snapshot.sourceRevision)
            assertEquals(activity.id, frozen.sourceTemplateId)
            assertEquals(activity.revision, frozen.sourceRevision)
            assertEquals(timerTarget, frozen.timerTarget)
            assertEquals(TimerZeroBehavior.OVERTIME, frozen.settings.timerZeroBehavior)
            assertEquals(TimerZeroBehavior.FINISH, step.overrides.timerZeroBehavior)
            assertEquals(child.snapshotId, step.activitySnapshotId)
            assertEquals(execution, child.sequenceExecutionId)
            assertEquals(accepted.execution.currentOccurrenceId, child.sequenceOccurrenceId)
            assertNull(child.planEntryId)
            assertEquals(start, child.startedAt)
            assertEquals(start, accepted.execution.startedAt)
            assertEquals(listOf(1, 2), accepted.execution.occurrences.map { it.repeatIteration })
            assertTrue(
                accepted.execution.occurrences.all {
                    it.sourceSequenceSnapshotNodeId == step.id &&
                        it.repeatSourceSnapshotNodeId == repeat.id &&
                        !it.isRuntimeAdded
                },
            )
            assertEquals(child.id, paused.currentChild?.id)
            assertEquals(child.id, resumed.currentChild?.id)
            val pause = requireNotNull(before.currentChild).pauses.single()
            assertEquals(start.plusSeconds(1), pause.startedAt)
            assertEquals(start.plusSeconds(3), pause.endedAt)
            assertEquals(start.plusSeconds(7), firstDeadline.at)
            assertEquals(RuntimeDeadlineKind.SEQUENCE_TIMER_ZERO, firstDeadline.kind)
            assertEquals(plan, store.plans.getPlan(plan.id))
            assertTrue(store.planReads.getFocusedAction(plan.id).engaged)
            setClock(start.plusSeconds(4))
            coordinator.onRuntimeStateChanged()
            assertProjection(firstDeadline)
        }

    fun assertAuthorizationOnly() {
        drain()
        assertEquals(beforeAuthorization, store.durableFacts())
        assertEquals(before, runtime())
        assertEquals(before.session, store.live.getActiveSession())
        assertEquals(plan, store.plans.getPlan(plan.id))
        assertEquals(focused.snapshot, store.planReads.getFocusedAction(plan.id).snapshot)
        assertTrue(store.history.getCompletedRoots(historyQuery()).isEmpty())
        assertTrue(StatisticsRepository.create(store.live).overview(StatisticsPeriod.Day(date)).isEmpty)
        assertEquals(1L, coordinator.semanticGeneration.value)
        assertEquals(0, sounds)
        assertEquals(0, vibrations)
        assertProjection(firstDeadline)
    }

    fun completeWhilePending() =
        runBlocking {
            val firstLocal = requireNotNull(local.callback)
            val firstAnchor = local.anchor
            setClock(firstDeadline.at)
            coordinator.onAuthorizationBoundary()
            assertEquals(before, runtime())
            assertSame(firstLocal, local.callback)
            assertSame(firstAnchor, local.anchor)
            assertProjection(firstDeadline)
            firstLocal(firstDeadline)
            val countdown = deadline()
            assertEquals(RuntimeDeadlineKind.SEQUENCE_TRANSITION_COUNTDOWN, countdown.kind)
            assertEquals(start.plusSeconds(10), countdown.at)
            val target =
                accepted.execution.occurrences
                    .last()
                    .id
            assertEquals(target, countdown.expectedOccurrenceId)
            assertNull(runtime().currentChild)
            assertEquals(plan, store.plans.getPlan(plan.id))
            assertProjection(countdown)
            coordinator.onDeadlineSignal(firstDeadline)
            assertProjection(countdown)
            assertEquals(1, sounds)
            assertEquals(1, vibrations)
            setClock(countdown.at)
            coordinator.onDeadlineSignal(countdown)
            val second = deadline()
            val child = requireNotNull(runtime().currentChild)
            secondChild = child.id
            assertEquals(target, child.sequenceOccurrenceId)
            assertEquals(execution, child.sequenceExecutionId)
            assertNull(child.planEntryId)
            assertEquals(countdown.at, child.startedAt)
            assertEquals(start.plusSeconds(15), second.at)
            assertProjection(second)
            setClock(second.at.plusMillis(1))
            coordinator.onForeground()
            assertNull(store.live.getActiveRuntime())
            assertNull(store.live.getActiveSession())
            assertProjection(null)
            assertEquals(3, sounds)
            assertEquals(3, vibrations)
        }

    fun enableDeliveryAfterCompletion() {
        notification.allowed = true
    }

    fun readCompleted(reader: RuntimeRecoveryStore): CompletedFacts {
        assertNull(reader.live.getActiveRuntime())
        assertNull(reader.live.getActiveSession())
        assertEquals(2L to 1L, reader.executionCounts())
        val fulfilled = requireNotNull(reader.plans.getPlan(plan.id))
        val ended = start.plusSeconds(15)
        assertEquals(
            plan.copy(
                status = PlanEntryStatus.FULFILLED,
                fulfilledSequenceExecutionId = execution,
                fulfilledAt = ended,
                updatedAt = ended,
            ),
            fulfilled,
        )
        val focus = reader.planReads.getFocusedAction(plan.id)
        assertFalse(focus.engaged)
        val snapshot = focus.snapshot as FocusedPlanAction.Snapshot.Sequence
        assertEquals(focused.snapshot, snapshot)
        assertEquals(accepted.snapshot, snapshot.value)
        val roots = reader.history.getCompletedRoots(historyQuery())
        val history = requireNotNull(reader.history.getSequenceDetail(execution))
        assertEquals(listOf(history.root), roots)
        assertEquals(plan.id, history.root.planEntryId)
        assertEquals(execution, history.root.executionId)
        assertEquals(plan.sequenceSnapshotId, history.root.snapshotId)
        assertEquals(SequenceExecutionStatus.COMPLETED, history.root.status)
        assertEquals(start, history.root.startedAt)
        assertEquals(ended, history.root.completedAt)
        assertEquals(zone, history.root.originalZoneId)
        assertEquals(date, history.root.primaryLocalDate)
        assertEquals(timerTarget.multipliedBy(2), history.root.activeDuration)
        assertEquals(second.multipliedBy(5), history.root.pauseDuration)
        assertEquals(second.multipliedBy(15), history.root.wallDuration)
        assertEquals(accepted.execution.occurrences.map { it.id }, history.occurrences.map { it.occurrenceId })
        assertEquals(
            accepted.execution.occurrences.map {
                it.activitySnapshotId
            },
            history.occurrences.map { it.activitySnapshotId },
        )
        assertEquals(listOf(1, 2), history.occurrences.map { it.repeatIteration })
        assertEquals(listOf(start, start.plusSeconds(10)), history.occurrences.map { it.enteredAt })
        assertEquals(listOf(firstDeadline.at, ended), history.occurrences.map { it.completedAt })
        val reasons = history.occurrences.map { it.completionReason }
        assertEquals(List(2) { OccurrenceCompletionReason.NATURAL_TIMER_END }, reasons)
        assertEquals(
            accepted.currentChild?.id,
            history.occurrences
                .first()
                .child
                ?.executionId,
        )
        assertEquals(
            requireNotNull(secondChild),
            history.occurrences
                .last()
                .child
                ?.executionId,
        )
        assertEquals(
            requireNotNull(before.currentChild).pauses,
            history.occurrences
                .first()
                .childMutationFacts
                ?.pauses,
        )
        assertTrue(
            history.occurrences.all { occurrence ->
                val value = occurrence.activity.mainValue
                val recorded = occurrence.child?.fields?.single()
                value?.isMainValue == true &&
                    value.configuredValue == ActivityHistoryConfiguredValue.Number(0) &&
                    recorded?.id == value.id &&
                    recorded.actualValue == ActivityHistoryActualValue.Number(0)
            },
        )
        val daily = reader.daily.getDaily(DailyQuery(date, ended, 10, zone))
        assertNull(daily.active)
        assertEquals(zone, daily.temporalContext?.zoneId)
        assertEquals(fulfilled, daily.dayPlans.single().plan)
        assertEquals(zone, daily.dayPlans.single().exactUtcOffset)
        assertEquals(roots, daily.completedHistory)
        return CompletedFacts(fulfilled, focus, history, daily, readStatistics(reader))
    }

    private fun readStatistics(reader: RuntimeRecoveryStore): StatisticsFacts {
        val statistics = StatisticsRepository.create(reader.live)
        val period = StatisticsPeriod.Day(date)
        val overview = statistics.overview(period)
        val tracked = timerTarget.multipliedBy(2)
        assertEquals(statistics.global(period), overview.global)
        assertEquals(1L, overview.global.topLevelExecutionCount)
        assertEquals(tracked, overview.global.totalTrackedDuration)
        assertEquals(second.multipliedBy(5), overview.global.totalSequencePauseIdleDuration)
        assertEquals(0L, statistics.global(StatisticsPeriod.Day(date.minusDays(1))).topLevelExecutionCount)
        val contributions = overview.series.filter { it.executionCount > 0 }.associateBy { it.series.id }
        assertEquals(setOf(template.statisticsSeriesId, activity.statisticsSeriesId), contributions.keys)
        assertEquals(1L, contributions.getValue(template.statisticsSeriesId).executionCount)
        assertEquals(2L, contributions.getValue(activity.statisticsSeriesId).executionCount)
        assertTrue(contributions.values.all { it.totalDuration == tracked })
        val sequence = statistics.seriesDetail(template.statisticsSeriesId, period) as StatisticsSeriesDetail.Sequence
        assertEquals(1L, sequence.statistics.activeDurations.sampleCount)
        assertEquals(tracked, sequence.statistics.activeDurations.total)
        val children = statistics.seriesDetail(activity.statisticsSeriesId, period) as StatisticsSeriesDetail.Activity
        assertEquals(2L, children.statistics.durations.sampleCount)
        assertEquals(tracked, children.statistics.durations.total)
        val field = (children.fields.single() as StatisticsFieldDetail.Number).statistics
        assertEquals(StatisticsFieldId.Activity(activity.fields.single().id), field.field.id)
        assertEquals(2L, field.recordedCount)
        assertEquals(0L, field.missingCount)
        assertEquals(0L, field.values.minimumScaled)
        return StatisticsFacts(overview, sequence, children)
    }

    fun assertLateAuthorizationIsAdvisory() {
        drain()
        assertProjection(null)
        assertEquals(3, sounds)
        assertEquals(3, vibrations)
    }

    private fun historyQuery() = CompletedHistoryQuery(HistoryDateRange(date, date), 10)

    private fun assertProjection(deadline: RuntimeDeadline?) {
        assertEquals(deadline, alarm.deadline)
        assertEquals(deadline, local.deadline)
        assertEquals(0, notification.posts)
    }

    private fun setClock(at: Instant) {
        clock.value = at
        elapsed.value = Duration.between(start, at).toMillis()
    }

    private fun runtime() = store.live.getActiveRuntime() as ActiveSequenceRuntime

    private fun deadline() = requireNotNull(NextRuntimeDeadlineResolver.resolve(runtime()))

    private fun drain() = dispatcher.scheduler.runCurrent()

    override fun close() {
        scope.cancel()
        drain()
        check(requireNotNull(scope.coroutineContext[Job]).isCompleted)
    }

    data class CompletedFacts(
        val plan: PlanEntry,
        val focused: FocusedPlanAction,
        val history: SequenceHistoryDetail,
        val daily: DailyRead,
        val statistics: StatisticsFacts,
    )

    data class StatisticsFacts(
        val overview: StatisticsOverview,
        val sequence: StatisticsSeriesDetail.Sequence,
        val children: StatisticsSeriesDetail.Activity,
    )
}

private class InexactAlarmSlot : RuntimeAlarmBackend {
    var deadline: RuntimeDeadline? = null
        private set

    override fun canScheduleExactAlarms() = false

    override fun scheduleExact(deadline: RuntimeDeadline) = error("Exact access is unavailable")

    override fun scheduleInexact(deadline: RuntimeDeadline) {
        this.deadline = deadline
    }

    override fun cancel() {
        deadline = null
    }
}

private class SequenceAuthorizationNotificationSlot : RuntimeNotificationBackend {
    var allowed = false
    var posts = 0
        private set

    override fun canPost() = allowed

    override fun post(
        runtime: ActiveRuntime?,
        completion: RuntimeDeadlineFeedback?,
    ) {
        posts++
    }

    override fun cancel() = Unit

    override fun cancelOngoing() = Unit
}
