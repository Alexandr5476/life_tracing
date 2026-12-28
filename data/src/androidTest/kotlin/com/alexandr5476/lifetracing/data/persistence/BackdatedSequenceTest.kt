package com.alexandr5476.lifetracing.data.persistence

import androidx.test.core.app.ApplicationProvider
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceRepeatBlockDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateSettings
import com.alexandr5476.lifetracing.domain.StalePlanActionException
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class BackdatedSequenceTest {
    private lateinit var database: LifeTracingDatabase
    private lateinit var store: LifeTracingRepositories
    private var offers = 0
    private val start = Instant.parse("2026-10-15T08:00:00.123Z")
    private val now = start.plusSeconds(420)

    @Before
    fun setUp() {
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext())
                .allowMainThreadQueries()
                .build()
        store = LifeTracingRepositories(database) { offers++ }
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun selectedPlanUsesFrozenSequenceAndActualUseTimeWhileTheSecondStepIsLive() {
        val sequence = create()
        val day = PlanTarget.FloatingDay(start.atZone(ZoneOffset.UTC).toLocalDate())
        val plan = store.plans.createSequencePlanFromTemplate(sequence.id, day, start.minusSeconds(1))
        val action = store.planReads.getFocusedAction(plan.id)
        val state = store.live.startSequenceFromPlan(action.identity, start, now, ZoneOffset.UTC)
        assertEquals(start.plusSeconds(300), state.currentChild?.startedAt)
        assertEquals(plan.sequenceSnapshotId, state.execution.snapshotId)
        assertEquals(plan.id, state.execution.planEntryId)
        assertEquals(plan, store.plans.getPlan(plan.id))
        assertEquals(now.toEpochMilli(), database.sequenceTemplateDao().getUserState(sequence.id.value)?.lastUsedAtMs)
        assertEquals(0, offers)
        store.live.completeCurrentSequenceStep(requireNotNull(state.execution.currentOccurrenceId), now.plusSeconds(1))
        assertEquals(state.execution.id, store.plans.getPlan(plan.id)?.fulfilledSequenceExecutionId)
    }

    @Test
    fun alreadyFinishedRunFulfillsExactlyThisPlanAtItsLogicalEndAndRejectsAReplay() {
        val sequence = create(repeat = true)
        val day = PlanTarget.FloatingDay(start.atZone(ZoneOffset.UTC).toLocalDate())
        val later = start.plusSeconds(900)
        val plan = store.plans.createSequencePlanFromTemplate(sequence.id, day, later.minusSeconds(1))
        val other = store.plans.createSequencePlanFromTemplate(sequence.id, day, later.minusSeconds(1))
        val action = store.planReads.getFocusedAction(plan.id)
        val state = store.live.startSequenceFromPlan(action.identity, start, later, ZoneOffset.UTC)
        assertEquals(start.plusSeconds(600), state.execution.endedAt)
        assertNull(store.live.getActiveRuntime())
        assertEquals(0, offers)
        val saved = requireNotNull(store.plans.getPlan(plan.id))
        assertEquals(PlanEntryStatus.FULFILLED, saved.status)
        assertEquals(state.execution.id, saved.fulfilledSequenceExecutionId)
        assertEquals(later, saved.updatedAt)
        assertEquals(state.execution.endedAt, saved.fulfilledAt)
        assertEquals(other, store.plans.getPlan(other.id))
        assertEquals(later.toEpochMilli(), database.sequenceTemplateDao().getUserState(sequence.id.value)?.lastUsedAtMs)
        assertThrows(StalePlanActionException::class.java) {
            store.live.startSequenceFromPlan(action.identity, start, later, ZoneOffset.UTC)
        }
        assertEquals(saved, store.plans.getPlan(plan.id))
    }

    @Test
    fun automaticTimerCatchesUpSilentlyAndRecentUsesTheCommandClock() {
        val sequence = create()
        val state = store.library.startSequenceFromTemplate(sequence.id, start, now, ZoneOffset.UTC, sequence.revision)
        assertEquals(start.plusSeconds(300), state.currentChild?.startedAt)
        assertEquals(
            start.plusSeconds(300),
            state.children.values
                .single { it.completedAt != null }
                .completedAt,
        )
        assertEquals(state.execution.id, database.activeSessionDao().get()?.sequenceExecutionId)
        assertEquals(now.toEpochMilli(), database.sequenceTemplateDao().getUserState(sequence.id.value)?.lastUsedAtMs)
        assertEquals(0, offers)
        store.live.reconcileActiveSession(now)
        assertEquals(
            2,
            database
                .sequenceExecutionDao()
                .getAggregate(state.execution.id.value)
                ?.toDomain()
                ?.occurrences
                ?.size,
        )
    }

    @Test
    fun manualAdvanceDoesNotInventConfirmationOrASecondChild() {
        val sequence = create(advance = false)
        val state = store.library.startSequenceFromTemplate(sequence.id, start, now, ZoneOffset.UTC)
        assertNull(state.currentChild)
        assertEquals(1, state.children.size)
        assertEquals(
            start.plusSeconds(300),
            state.execution.intervals
                .last()
                .startedAt,
        )
        assertNull(state.execution.endedAt)
        assertEquals(0, offers)
    }

    @Test
    fun repeatedTimersFinishAtLogicalEndWithoutAStaleSessionOrPastOffer() {
        val sequence = create(repeat = true)
        val state = store.library.startSequenceFromTemplate(sequence.id, start, start.plusSeconds(800), ZoneOffset.UTC)
        assertEquals(start.plusSeconds(600), state.execution.endedAt)
        assertEquals(2, state.children.size)
        assertNull(database.activeSessionDao().get())
        assertEquals(0, offers)
        val saved = requireNotNull(database.sequenceExecutionDao().getAggregate(state.execution.id.value)).toDomain()
        assertEquals(state.execution.endedAt, saved.endedAt)
        assertEquals(Duration.ofMinutes(10), saved.activeDuration)
    }

    @Test
    fun countdownKeepsItsOriginalStartAndRemainingTime() {
        val sequence = create(countdown = Duration.ofSeconds(10))
        val state = store.library.startSequenceFromTemplate(sequence.id, start, start.plusSeconds(303), ZoneOffset.UTC)
        assertEquals(
            SequenceIntervalKind.TRANSITION_COUNTDOWN,
            state.execution.intervals
                .last()
                .kind,
        )
        assertEquals(
            start.plusSeconds(300),
            state.execution.intervals
                .last()
                .startedAt,
        )
        assertNull(state.currentChild)
        assertEquals(0, offers)
        store.live.reconcileActiveSession(start.plusSeconds(312))
        val saved = requireNotNull(database.sequenceExecutionDao().getAggregate(state.execution.id.value)).toDomain()
        assertEquals(start.plusSeconds(310), saved.intervals.last().startedAt)
    }

    private fun create(
        advance: Boolean = true,
        repeat: Boolean = false,
        countdown: Duration = Duration.ZERO,
    ) = store.authoring.createSequenceTemplate(
        SequenceTemplateDraft(
            "Workout",
            null,
            settings = SequenceTemplateSettings(autoAdvance = advance, beforeEachStepCountdown = countdown),
            nodes =
                if (repeat) {
                    listOf(
                        SequenceNodeDraft.Repeat(
                            SequenceRepeatBlockDraft(DraftIdentity.New("repeat"), 0, 2, listOf(step(0))),
                        ),
                    )
                } else {
                    listOf(SequenceNodeDraft.Step(step(0)), SequenceNodeDraft.Step(step(1)))
                },
        ),
        createdAt = start.minusSeconds(30),
    )

    private fun step(position: Int) =
        ActivityStepDraft(
            DraftIdentity.New("step" + position),
            position,
            StepActivityDraft.Local(
                ActivitySnapshotDraft(
                    "Step " + position,
                    null,
                    if (position == 0) TimeTrackingMode.TIMER else TimeTrackingMode.STOPWATCH,
                    if (position == 0) Duration.ofMinutes(5) else null,
                ),
                false,
            ),
        )
}
