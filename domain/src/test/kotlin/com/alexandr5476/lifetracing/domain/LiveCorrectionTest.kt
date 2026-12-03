package com.alexandr5476.lifetracing.domain

import com.alexandr5476.lifetracing.domain.LiveRuntimePolicyFixtures.activity
import com.alexandr5476.lifetracing.domain.LiveRuntimePolicyFixtures.engine
import com.alexandr5476.lifetracing.domain.LiveRuntimePolicyFixtures.instant
import com.alexandr5476.lifetracing.domain.LiveRuntimePolicyFixtures.sequence
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.ZoneOffset

class LiveCorrectionTest {
    @Test
    fun replacingAStopwatchRespectsAPauseAcrossTheNewTimerDeadline() {
        val watch = activity("watch", TimeTrackingMode.STOPWATCH)
        val timer = activity("timer", TimeTrackingMode.TIMER, 30)
        val started =
            ActivityExecutionFactory { ActivityExecutionId("same") }
                .startTimed(watch, instant(0), instant(0), ZoneOffset.UTC)
        val paused = ActivityExecutionTransitions.pause(started, ActivityExecutionPauseId("phone"), instant(10))
        val open = replaceLiveActivity(paused, timer, instant(60))
        assertEquals(ActivityExecutionStatus.PAUSED, open.status)
        assertEquals(paused.pauses, open.pauses)
        assertEquals(started.id, open.id)
        assertEquals(started.startedAt, open.startedAt)

        val resumed = ActivityExecutionTransitions.resume(paused, instant(50))
        val early = replaceLiveActivity(resumed, timer, instant(69))
        val expired = replaceLiveActivity(resumed, timer, instant(80))
        assertEquals(ActivityExecutionStatus.RUNNING, early.status)
        assertEquals(instant(70), expired.completedAt)
        assertEquals(Duration.ofSeconds(30), expired.activeDuration)
        assertEquals(resumed.pauses, expired.pauses)
        val instantEvent =
            replaceLiveActivity(resumed, activity("tick", TimeTrackingMode.NO_LIVE_TRACKING), instant(80))
        assertEquals(instant(0), instantEvent.completedAt)
        assertNull(instantEvent.activeDuration)
    }

    @Test
    fun undoingAdvanceAfterARealPauseContinuesTheOriginalTimerInOvertime() {
        val timer = activity("first", TimeTrackingMode.TIMER, 10)
        val watch = activity("second", TimeTrackingMode.STOPWATCH)
        val activities = listOf(timer, watch).associateBy { it.id }
        val config = sequence(listOf(timer.id, watch.id), autoAdvance = true, countdownSeconds = 2)
        val engine = engine()
        val started = engine.start(config, activities, instant(0), instant(0), ZoneOffset.UTC)
        val next = engine.reconcile(started, config, activities, instant(12))
        val paused = engine.pause(next, instant(15), config, activities)
        val resumed = engine.resume(paused, instant(18), config, activities)
        val previous = requireNotNull(resumed.execution.previousCompletedStep())
        val original = resumed.children.getValue(previous.id)
        val back =
            resumed.returnToPreviousStep(
                timer,
                original,
                instant(20),
                { SequenceIntervalId("restored-interval") },
                { ActivityExecutionPauseId("restored-pause") },
            )

        val restored = requireNotNull(back.currentChild)
        assertEquals(original.id, restored.id)
        assertEquals(instant(0), restored.startedAt)
        assertEquals(instant(15), restored.pauses.single().startedAt)
        assertEquals(instant(18), restored.pauses.single().endedAt)
        assertTrue(
            back.execution.occurrences
                .first()
                .allowOvertime,
        )
        val later = engine.reconcile(back, config, activities, instant(500))
        assertEquals(previous.id, later.execution.currentOccurrenceId)
        assertEquals(
            RuntimeOccurrenceStatus.NOT_STARTED,
            later.execution.occurrences
                .last()
                .status,
        )
        assertEquals(
            SequenceIntervalKind.ACTIVE_STEP,
            later.execution.intervals
                .single { it.endedAt == null }
                .kind,
        )
    }
}
