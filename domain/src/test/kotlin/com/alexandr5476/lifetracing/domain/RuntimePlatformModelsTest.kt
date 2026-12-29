package com.alexandr5476.lifetracing.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class RuntimePlatformModelsTest {
    @Test
    fun controlsUseTheCurrentOccurrenceAndNeverCompleteAWaitingOrCountdownTarget() {
        val first = activity("first", TimeTrackingMode.TIMER, 10)
        val second = activity("second", TimeTrackingMode.NO_LIVE_TRACKING)
        val activities = mapOf(first.id to first, second.id to second)
        for ((countdown, auto) in listOf(0L to false, 0L to true, 3L to true)) {
            val template = sequence(listOf(first.id, second.id), countdown, auto)
            val engine = engine()
            val initial = engine.start(template, activities, instant(0), instant(0), ZoneOffset.UTC)

            fun controls(state: SequenceRuntimeState) = sequenceRuntime(state, template, activities).availableControls()
            assertEquals(listOf(LiveControl.COMPLETE_STEP), controls(initial))
            val due = engine.reconcile(initial, template, activities, instant(10))
            val last = listOf(LiveControl.COMPLETE_STEP, LiveControl.PREVIOUS_STEP, LiveControl.SWITCH)
            if (!auto || countdown > 0) {
                assertEquals(listOf(LiveControl.PREVIOUS_STEP), controls(due))
            } else {
                assertEquals(last, controls(due))
            }
            if (auto) {
                val entered = engine.reconcile(due, template, activities, instant(15))
                assertEquals(last, controls(entered))
            }
        }
    }

    @Test
    fun standaloneCommandsDoNotDependOnTheTimerOrPause() {
        val snapshot = activity("watch", TimeTrackingMode.STOPWATCH)
        val execution =
            ActivityExecutionFactory { ActivityExecutionId("live") }
                .startTimed(snapshot, instant(0), instant(0), ZoneOffset.UTC)
        val runtime = ActiveActivityRuntime(activitySession(execution), execution, snapshot)
        assertEquals(listOf(LiveControl.FINISH_ACTIVITY, LiveControl.SWITCH), runtime.availableControls())
        val paused =
            runtime.copy(
                session = runtime.session.copy(state = ActiveSessionState.PAUSED),
                execution =
                    execution.copy(
                        status = ActivityExecutionStatus.PAUSED,
                        pauses = listOf(ActivityExecutionPause(ActivityExecutionPauseId("pause"), instant(3), null)),
                    ),
            )
        assertEquals(runtime.availableControls(), paused.availableControls())
    }

    @Test
    fun wallAnchorUsesOnlyMonotonicProgressUntilRebuilt() {
        val anchor = WallMonotonicAnchor(instant(100), 1_000)

        assertEquals(instant(105), anchor.wallAt(6_000))
        assertEquals(6_000, anchor.elapsedAt(instant(105)))
        assertThrows(ArithmeticException::class.java) { anchor.wallAt(Long.MIN_VALUE) }

        val rebuilt = WallMonotonicAnchor(instant(1_000), 6_000)
        assertEquals(instant(1_001), rebuilt.wallAt(7_000))
    }

    @Test
    fun standaloneDeadlineReusesTimerPolicyAndExcludesPausedOvertimeAndStopwatch() {
        val timer = activity("timer", TimeTrackingMode.TIMER, 60)
        val execution =
            ActivityExecutionFactory { ActivityExecutionId("execution") }
                .startTimed(timer, instant(0), instant(0), ZoneOffset.UTC)
        val running = ActiveActivityRuntime(activitySession(execution), execution, timer)

        assertEquals(instant(60), NextRuntimeDeadlineResolver.resolve(running)?.at)
        assertNull(
            NextRuntimeDeadlineResolver.resolve(
                running.copy(
                    session = running.session.copy(state = ActiveSessionState.PAUSED),
                    execution =
                        ActivityExecutionTransitions.pause(
                            execution,
                            ActivityExecutionPauseId("pause"),
                            instant(10),
                        ),
                ),
            ),
        )
        assertNull(
            NextRuntimeDeadlineResolver.resolve(
                running.copy(
                    snapshot =
                        timer.copy(
                            settings = timer.settings.copy(timerZeroBehavior = TimerZeroBehavior.OVERTIME),
                        ),
                ),
            ),
        )
        assertNull(
            NextRuntimeDeadlineResolver.resolve(running.copy(snapshot = activity("watch", TimeTrackingMode.STOPWATCH))),
        )
    }

    @Test
    fun transitionDeadlineIncludesConsumedCountdownSegments() {
        val first = activity("first", TimeTrackingMode.TIMER, 10)
        val second = activity("second", TimeTrackingMode.STOPWATCH)
        val snapshot = sequence(listOf(first.id, second.id), countdownSeconds = 5)
        val engine = engine()
        val started =
            engine.start(
                snapshot,
                mapOf(first.id to first, second.id to second),
                instant(0),
                instant(0),
                ZoneOffset.UTC,
            )
        val countdown = engine.reconcile(started, snapshot, mapOf(first.id to first, second.id to second), instant(10))
        val initiallyPaused =
            engine.pause(countdown, instant(12), snapshot, mapOf(first.id to first, second.id to second))
        val resumed =
            engine.resume(initiallyPaused, instant(20), snapshot, mapOf(first.id to first, second.id to second))
        val runtime = sequenceRuntime(resumed, snapshot, mapOf(first.id to first, second.id to second))

        val deadline = NextRuntimeDeadlineResolver.resolve(runtime)

        assertEquals(RuntimeDeadlineKind.SEQUENCE_TRANSITION_COUNTDOWN, deadline?.kind)
        assertEquals(instant(23), deadline?.at)
        val baseline = RuntimeDisplayBaseline.capture(runtime, WallMonotonicAnchor(instant(20), 1_000), 1_000)
        assertEquals(Duration.ofSeconds(3), baseline.transitionCountdownRemaining(1_000))
        val counting = requireNotNull(baseline.mainClock(1_000))
        assertEquals(LiveClock(LiveClockKind.TRANSITION, Duration.ofSeconds(3), true), counting)
        assertEquals(instant(23), counting.originAt(instant(20)))
        assertEquals(Duration.ZERO, baseline.transitionCountdownRemaining(4_000))

        val paused = engine.pause(resumed, instant(21), snapshot, mapOf(first.id to first, second.id to second))
        val pausedRuntime = sequenceRuntime(paused, snapshot, mapOf(first.id to first, second.id to second))
        val pausedBaseline =
            RuntimeDisplayBaseline.capture(pausedRuntime, WallMonotonicAnchor(instant(21), 2_000), 2_000)
        assertEquals(
            pausedRuntime.transitionCountdownTargetId,
            pausedBaseline.identity.let {
                (it as RuntimeDisplayIdentity.Sequence).transitionCountdownTargetId
            },
        )
        assertEquals(Duration.ofSeconds(2), pausedBaseline.transitionCountdownRemaining(2_000))
        assertEquals(Duration.ofSeconds(2), pausedBaseline.transitionCountdownRemaining(2_000_000))
        val stopped = requireNotNull(pausedBaseline.mainClock(2_000_000))
        assertEquals(LiveClock(LiveClockKind.TRANSITION, Duration.ofSeconds(2), false), stopped)
        assertNull(stopped.originAt(instant(30)))
        assertEquals(Duration.ofSeconds(10), pausedBaseline.activeElapsed(7_000))
        assertEquals(Duration.ofSeconds(16), pausedBaseline.pauseElapsed(7_000))
    }

    @Test
    fun overtimeAndBackwardWallNeverProduceNegativeDisplayDurations() {
        val timer = activity("timer", TimeTrackingMode.TIMER, 10, TimerZeroBehavior.OVERTIME)
        val execution =
            ActivityExecutionFactory { ActivityExecutionId("execution") }
                .startTimed(timer, instant(100), instant(100), ZoneOffset.UTC)
        val runtime = ActiveActivityRuntime(activitySession(execution), execution, timer)

        val baseline = RuntimeDisplayBaseline.capture(runtime, WallMonotonicAnchor(instant(100), 1_000), 1_000)
        assertEquals(Duration.ZERO, baseline.activeElapsed(1_000))
        assertEquals(Duration.ZERO, baseline.timerOvertime(6_000))
        assertEquals(Duration.ofSeconds(5), baseline.timerOvertime(16_000))
        val boundary = requireNotNull(RuntimeDisplayBaseline.overtimeBoundary(runtime))
        assertEquals(RuntimeDeadlineKind.OVERTIME_DISPLAY, boundary.kind)
        assertEquals(instant(110), boundary.at)
        val remaining = requireNotNull(baseline.mainClock(6_000))
        assertEquals(LiveClock(LiveClockKind.REMAINING, Duration.ofSeconds(5), true), remaining)
        assertEquals(instant(110), remaining.originAt(instant(105)))
        assertEquals(LiveClock(LiveClockKind.OVERTIME, Duration.ZERO, true), baseline.mainClock(11_000))
        val over = requireNotNull(baseline.mainClock(16_000))
        assertEquals(LiveClock(LiveClockKind.OVERTIME, Duration.ofSeconds(5), true), over)
        assertEquals(instant(110), over.originAt(instant(115)))

        val pausedExecution =
            ActivityExecutionTransitions.pause(execution, ActivityExecutionPauseId("pause"), instant(105))
        val paused =
            RuntimeDisplayBaseline.capture(
                runtime.copy(
                    session = runtime.session.copy(state = ActiveSessionState.PAUSED),
                    execution = pausedExecution,
                ),
                WallMonotonicAnchor(instant(110), 20_000),
                20_000,
            )
        assertEquals(Duration.ofSeconds(5), paused.timerRemaining(20_000))
        assertEquals(Duration.ofSeconds(5), paused.timerRemaining(120_000))
        assertEquals(LiveClock(LiveClockKind.REMAINING, Duration.ofSeconds(5), false), paused.mainClock(120_000))
    }

    @Test
    fun standalonePauseClockStartsAgainForEachPauseWhileActiveTimeStaysFrozen() {
        val watch = activity("watch", TimeTrackingMode.STOPWATCH)
        val started =
            ActivityExecutionFactory { ActivityExecutionId("clock") }
                .startTimed(watch, instant(0), instant(0), ZoneOffset.UTC)
        val first = ActivityExecutionTransitions.pause(started, ActivityExecutionPauseId("first"), instant(10))
        val resumed = ActivityExecutionTransitions.resume(first, instant(15))
        val second = ActivityExecutionTransitions.pause(resumed, ActivityExecutionPauseId("second"), instant(20))
        val session = activitySession(second).copy(state = ActiveSessionState.PAUSED)
        val runtime = ActiveActivityRuntime(session, second, watch)
        val baseline = RuntimeDisplayBaseline.capture(runtime, WallMonotonicAnchor(instant(23), 500), 500)

        assertEquals(Duration.ofSeconds(3), baseline.currentPauseElapsed(500))
        assertEquals(Duration.ofSeconds(5), baseline.currentPauseElapsed(2_500))
        assertEquals(Duration.ofSeconds(15), baseline.activeElapsed(2_500))
        assertEquals(Duration.ofSeconds(25), baseline.wallElapsed(2_500))
        val running = ActiveActivityRuntime(activitySession(resumed), resumed, watch)
        val afterResume = RuntimeDisplayBaseline.capture(running, WallMonotonicAnchor(instant(16), 500), 500)
        assertEquals(Duration.ofSeconds(18), afterResume.wallElapsed(2_500))
        assertEquals(Duration.ofSeconds(13), afterResume.activeElapsed(2_500))
        assertNull(requireNotNull(baseline.mainClock(50_000)).originAt(instant(80)))
        assertEquals(instant(5), requireNotNull(afterResume.mainClock(2_500)).originAt(instant(18)))
    }

    @Test
    fun delayedStandaloneStartUsesTheBaselineCaptureObservationAsItsTimeOrigin() {
        val stopwatch = activity("watch", TimeTrackingMode.STOPWATCH)
        val execution =
            ActivityExecutionFactory { ActivityExecutionId("execution") }
                .startTimed(stopwatch, instant(100), instant(100), ZoneOffset.UTC)
        val runtime = ActiveActivityRuntime(activitySession(execution), execution, stopwatch)

        val baseline = RuntimeDisplayBaseline.capture(runtime, WallMonotonicAnchor(instant(0), 0), 100_000)

        assertEquals(Duration.ZERO, baseline.activeElapsed(100_000))
        assertEquals(Duration.ofSeconds(1), baseline.activeElapsed(101_000))
        assertEquals(Duration.ofSeconds(10), baseline.activeElapsed(110_000))
    }

    @Test
    fun sequenceTransitionBaselineDoesNotDoubleCountTimeBeforeCurrentStep() {
        val first = activity("first", TimeTrackingMode.TIMER, 10)
        val second = activity("second", TimeTrackingMode.STOPWATCH)
        val snapshot = sequence(listOf(first.id, second.id), countdownSeconds = 0)
        val engine = engine()
        val started =
            engine.start(
                snapshot,
                mapOf(first.id to first, second.id to second),
                instant(0),
                instant(0),
                ZoneOffset.UTC,
            )
        val transitioned =
            engine.reconcile(started, snapshot, mapOf(first.id to first, second.id to second), instant(10))
        val runtime = sequenceRuntime(transitioned, snapshot, mapOf(first.id to first, second.id to second))

        val baseline = RuntimeDisplayBaseline.capture(runtime, WallMonotonicAnchor(instant(0), 0), 10_000)

        assertEquals(Duration.ofSeconds(10), baseline.activeElapsed(10_000))
        assertEquals(Duration.ofSeconds(11), baseline.activeElapsed(11_000))
        assertEquals(Duration.ofSeconds(15), baseline.activeElapsed(15_000))
        assertEquals(Duration.ZERO, baseline.currentStepStopwatchElapsed(10_000))
        assertEquals(Duration.ofSeconds(5), baseline.currentStepStopwatchElapsed(15_000))
        assertEquals(LiveClock(LiveClockKind.ELAPSED, Duration.ofSeconds(5), true), baseline.mainClock(15_000))
        assertNull(baseline.timerRemaining(15_000))
        assertNull(baseline.timerOvertime(15_000))
    }

    @Test
    fun waitingSequencePauseDisplayAdvancesFromOneImmutableBaseline() {
        val timer = activity("timer", TimeTrackingMode.TIMER, 10)
        val next = activity("next", TimeTrackingMode.STOPWATCH)
        val snapshot = sequence(listOf(timer.id, next.id), countdownSeconds = 0, autoAdvance = false)
        val engine = engine()
        val started =
            engine.start(snapshot, mapOf(timer.id to timer, next.id to next), instant(0), instant(0), ZoneOffset.UTC)
        val waiting = engine.reconcile(started, snapshot, mapOf(timer.id to timer, next.id to next), instant(10))
        val runtime =
            sequenceRuntime(
                waiting,
                snapshot,
                mapOf(timer.id to timer, next.id to next),
            )

        val baseline = RuntimeDisplayBaseline.capture(runtime, WallMonotonicAnchor(instant(10), 10_000), 10_000)

        assertEquals(Duration.ofSeconds(10), baseline.activeElapsed(15_000))
        assertEquals(Duration.ofSeconds(5), baseline.pauseElapsed(15_000))
        repeat(1_000) { baseline.pauseElapsed(15_000L + it) }
        assertEquals(Duration.ofSeconds(5), baseline.pauseElapsed(15_000))
    }

    @Test
    fun pausedCurrentStopwatchKeepsChildElapsedDistinctFromSequenceTotal() {
        val first = activity("first", TimeTrackingMode.TIMER, 10)
        val second =
            activity("second", TimeTrackingMode.STOPWATCH).let {
                it.copy(settings = it.settings.copy(showSeconds = false))
            }
        val snapshot = sequence(listOf(first.id, second.id), countdownSeconds = 0)
        val engine = engine()
        val started =
            engine.start(
                snapshot,
                mapOf(first.id to first, second.id to second),
                instant(0),
                instant(0),
                ZoneOffset.UTC,
            )
        val running = engine.reconcile(started, snapshot, mapOf(first.id to first, second.id to second), instant(10))
        val paused = engine.pause(running, instant(12), snapshot, mapOf(first.id to first, second.id to second))
        val runtime = sequenceRuntime(paused, snapshot, mapOf(first.id to first, second.id to second))
        val baseline = RuntimeDisplayBaseline.capture(runtime, WallMonotonicAnchor(instant(12), 1_000), 1_000)

        assertEquals(
            LiveClock(LiveClockKind.ELAPSED, Duration.ofSeconds(2), running = false, showSeconds = false),
            baseline.mainClock(1_000_000),
        )
        assertEquals(running.execution.currentOccurrenceId, paused.execution.currentOccurrenceId)
        assertEquals(running.currentChild?.id, paused.currentChild?.id)
        assertEquals(Duration.ofSeconds(12), baseline.activeElapsed(1_000))
        assertEquals(Duration.ofSeconds(2), baseline.currentStepStopwatchElapsed(1_000))
        assertEquals(Duration.ofSeconds(12), baseline.activeElapsed(1_000_000))
        assertEquals(Duration.ofSeconds(2), baseline.currentStepStopwatchElapsed(1_000_000))
        assertEquals(Duration.ofSeconds(999), baseline.pauseElapsed(1_000_000))
        assertEquals(Duration.ofSeconds(999), baseline.currentPauseElapsed(1_000_000))
    }

    @Test
    fun pausedCurrentTimerFreezesWhileExplicitPauseDisplayAdvances() {
        val timer = activity("timer", TimeTrackingMode.TIMER, 10)
        val activities = mapOf(timer.id to timer)
        val snapshot = sequence(listOf(timer.id), countdownSeconds = 0)
        val engine = engine()
        val started = engine.start(snapshot, activities, instant(0), instant(0), ZoneOffset.UTC)
        val paused = engine.pause(started, instant(2), snapshot, activities)
        val baseline =
            RuntimeDisplayBaseline.capture(
                sequenceRuntime(paused, snapshot, activities),
                WallMonotonicAnchor(instant(2), 1_000),
                1_000,
            )

        repeat(1_000) { delta ->
            val tick = 1_000L + delta
            assertEquals(Duration.ofSeconds(2), baseline.activeElapsed(tick))
            assertEquals(Duration.ofSeconds(8), baseline.timerRemaining(tick))
            assertEquals(Duration.ofMillis(delta.toLong()), baseline.pauseElapsed(tick))
        }
    }

    @Test
    fun currentTimerUsesChildRemainingAndNoLiveAndWaitingHaveNoTimedDisplay() {
        val first = activity("first", TimeTrackingMode.TIMER, 5)
        val second = activity("second", TimeTrackingMode.TIMER, 10, TimerZeroBehavior.OVERTIME)
        val activities = mapOf(first.id to first, second.id to second)
        val snapshot = sequence(listOf(first.id, second.id), countdownSeconds = 0)
        val engine = engine()
        val started = engine.start(snapshot, activities, instant(0), instant(0), ZoneOffset.UTC)
        val timerRuntime =
            sequenceRuntime(engine.reconcile(started, snapshot, activities, instant(5)), snapshot, activities)
        val timer = RuntimeDisplayBaseline.capture(timerRuntime, WallMonotonicAnchor(instant(7), 1_000), 1_000)

        assertEquals(Duration.ofSeconds(7), timer.activeElapsed(1_000))
        assertEquals(Duration.ofSeconds(8), timer.timerRemaining(1_000))
        assertEquals(Duration.ZERO, timer.timerOvertime(1_000))
        assertEquals(Duration.ZERO, timer.timerRemaining(11_000))
        assertEquals(Duration.ofSeconds(2), timer.timerOvertime(11_000))

        val noLive = activity("no-live", TimeTrackingMode.NO_LIVE_TRACKING)
        val noLiveSnapshot = sequence(listOf(noLive.id), countdownSeconds = 0)
        val noLiveState =
            engine().start(
                noLiveSnapshot,
                mapOf(noLive.id to noLive),
                instant(0),
                instant(0),
                ZoneOffset.UTC,
            )
        val noLiveBaseline =
            RuntimeDisplayBaseline.capture(
                sequenceRuntime(noLiveState, noLiveSnapshot, mapOf(noLive.id to noLive)),
                WallMonotonicAnchor(instant(3), 1_000),
                1_000,
            )
        assertNull(noLiveBaseline.currentStepStopwatchElapsed(1_000))
        assertNull(noLiveBaseline.timerRemaining(1_000))
        assertNull(noLiveBaseline.timerOvertime(1_000))
        assertNull(noLiveBaseline.mainClock(1_000))

        val waitingSnapshot = sequence(listOf(first.id, second.id), countdownSeconds = 0, autoAdvance = false)
        val waitingStarted = engine().start(waitingSnapshot, activities, instant(0), instant(0), ZoneOffset.UTC)
        val waiting =
            engine().completeCurrent(
                waitingStarted,
                requireNotNull(waitingStarted.execution.currentOccurrenceId),
                instant(1),
                waitingSnapshot,
                activities,
            )
        val waitingBaseline =
            RuntimeDisplayBaseline.capture(
                sequenceRuntime(waiting, waitingSnapshot, activities),
                WallMonotonicAnchor(instant(1), 1_000),
                1_000,
            )
        assertNull(waitingBaseline.currentStepStopwatchElapsed(2_000))
        assertNull(waitingBaseline.timerRemaining(2_000))
        assertNull(waitingBaseline.transitionCountdownRemaining(2_000))
        assertNull(waitingBaseline.mainClock(2_000))
    }

    @Test
    fun baselineIdentityRejectsAChangedSequenceOccurrenceOrCountdownTarget() {
        val first = activity("first", TimeTrackingMode.TIMER, 5)
        val second = activity("second", TimeTrackingMode.STOPWATCH)
        val activities = mapOf(first.id to first, second.id to second)
        val snapshot = sequence(listOf(first.id, second.id), countdownSeconds = 3)
        val engine = engine()
        val started = engine.start(snapshot, activities, instant(0), instant(0), ZoneOffset.UTC)
        val baseline =
            RuntimeDisplayBaseline.capture(
                sequenceRuntime(started, snapshot, activities),
                WallMonotonicAnchor(instant(0), 1_000),
                1_000,
            )
        val transitioned = engine.reconcile(started, snapshot, activities, instant(5))
        val transitionedRuntime = sequenceRuntime(transitioned, snapshot, activities)

        assertTrue(baseline.matches(sequenceRuntime(started, snapshot, activities)))
        assertFalse(baseline.matches(transitionedRuntime))
    }

    @Test
    fun largeHistoryIsConsumedOnlyWhenBuildingConstantInputTickBaseline() {
        val stopwatch = activity("watch", TimeTrackingMode.STOPWATCH)
        val snapshot = sequence(listOf(stopwatch.id), countdownSeconds = 0)
        val started = engine().start(snapshot, mapOf(stopwatch.id to stopwatch), instant(0), instant(0), ZoneOffset.UTC)
        val occurrenceId = requireNotNull(started.execution.currentOccurrenceId)
        val intervals =
            (0 until 2_000).map { index ->
                SequenceInterval(
                    SequenceIntervalId("closed-$index"),
                    SequenceIntervalKind.ACTIVE_STEP,
                    instant(index.toLong()),
                    instant(index + 1L),
                    occurrenceId,
                )
            } +
                SequenceInterval(
                    SequenceIntervalId("open"),
                    SequenceIntervalKind.ACTIVE_STEP,
                    instant(2_000),
                    null,
                    occurrenceId,
                )
        val state =
            started.copy(
                execution = started.execution.copy(intervals = intervals, updatedAt = instant(2_000)),
            )
        val baseline =
            RuntimeDisplayBaseline.capture(
                sequenceRuntime(state, snapshot, mapOf(stopwatch.id to stopwatch)),
                WallMonotonicAnchor(instant(2_010), 5_000),
                5_000,
            )

        repeat(10_000) {
            baseline.activeElapsed(5_000L + it)
            baseline.currentStepStopwatchElapsed(5_000L + it)
        }

        assertEquals(Duration.ofSeconds(2_020), baseline.activeElapsed(15_000))
    }

    private fun activitySession(execution: ActivityExecution) =
        ActiveSession(
            ActiveSessionKind.ACTIVITY,
            ActiveSessionState.RUNNING,
            execution.id,
            null,
            execution.updatedAt,
        )

    private fun sequenceRuntime(
        state: SequenceRuntimeState,
        snapshot: SequenceConfigSnapshot,
        activities: Map<ActivitySnapshotId, ActivityConfigSnapshot>,
    ): ActiveSequenceRuntime {
        val sessionState =
            when {
                state.execution.status == SequenceExecutionStatus.PAUSED -> ActiveSessionState.PAUSED
                state.execution.currentOccurrenceId == null &&
                    state.execution.intervals
                        .singleOrNull { it.endedAt == null }
                        ?.kind ==
                    SequenceIntervalKind.IMPLICIT_IDLE -> ActiveSessionState.WAITING_NEXT
                else -> ActiveSessionState.RUNNING
            }
        return ActiveSequenceRuntime(
            ActiveSession(
                ActiveSessionKind.SEQUENCE,
                sessionState,
                null,
                state.execution.id,
                state.execution.updatedAt,
            ),
            state.execution,
            snapshot,
            activities,
            state.currentChild,
            if (sessionState == ActiveSessionState.WAITING_NEXT) {
                null
            } else {
                if (state.execution.currentOccurrenceId == null) nextRemainingOccurrence(state.execution)?.id else null
            },
        )
    }

    private fun engine(): SequenceRuntimeEngine {
        var occurrence = 0
        var child = 0
        var pause = 0
        var interval = 0
        return SequenceRuntimeEngine(
            SequenceExecutionFactory(
                { SequenceExecutionId("sequence-execution") },
                RuntimeOccurrenceMaterializer { SequenceOccurrenceId("occurrence-${++occurrence}") },
            ),
            ActivityExecutionFactory { ActivityExecutionId("child-${++child}") },
            { ActivityExecutionPauseId("pause-${++pause}") },
            { SequenceIntervalId("interval-${++interval}") },
            { SequenceOccurrenceId("occurrence-${++occurrence}") },
        )
    }

    private fun activity(
        id: String,
        mode: TimeTrackingMode,
        timerSeconds: Long? = null,
        zeroBehavior: TimerZeroBehavior = TimerZeroBehavior.FINISH,
    ) = ActivityConfigSnapshot(
        ActivitySnapshotId(id),
        id,
        null,
        mode,
        timerSeconds?.let(Duration::ofSeconds),
        null,
        null,
        null,
        false,
        instant(0),
        ActivityTemplateSettings(timerZeroBehavior = zeroBehavior),
    )

    private fun sequence(
        activityIds: List<ActivitySnapshotId>,
        countdownSeconds: Long,
        autoAdvance: Boolean = true,
    ) = SequenceConfigSnapshot(
        SequenceSnapshotId("sequence"),
        "Sequence",
        null,
        null,
        null,
        null,
        instant(0),
        SequenceSnapshotSettings(
            autoAdvance,
            Duration.ZERO,
            Duration.ofSeconds(countdownSeconds),
            true,
            true,
            false,
            true,
            true,
            NoLiveTimeAccounting.ACTIVE,
        ),
        nodes =
            activityIds.mapIndexed {
                index,
                id,
                ->
                SequenceSnapshotActivityStep(SequenceSnapshotNodeId("step-$index"), index, id)
            },
    )

    private fun instant(seconds: Long): Instant = Instant.ofEpochSecond(seconds)
}
