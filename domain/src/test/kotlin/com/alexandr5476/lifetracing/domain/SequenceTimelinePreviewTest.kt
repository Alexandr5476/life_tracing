package com.alexandr5476.lifetracing.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class SequenceTimelinePreviewTest {
    private val instant = Instant.parse("2026-10-25T00:15:00.481Z")
    private val zone = ZoneId.of("Europe/Berlin")
    private val endZone = ZoneId.of("Asia/Yekaterinburg")
    private val stepId = SequenceOccurrenceId("walk")
    private val pauseId = SequenceIntervalId("pause")
    private val pause = ActivityExecutionPause(ActivityExecutionPauseId("pause"), at(30), at(50))

    private fun at(second: Long) = instant.plusSeconds(second)

    private fun seconds(value: Long) = Duration.ofSeconds(value)

    @Test
    fun draftChangesAreKeyedByOccurrenceAndPreservePauseDurationAtSharedBoundaries() {
        val detail = detail()
        val valueOnly = SequenceTimelineEdit(stepValues = mapOf(stepId to emptyList()))
        val initial = detail.previewTimeline(valueOnly)
        assertEquals(RecordedTime(at(0), at(100), zone, endZone, seconds(80)), initial.performed[stepId])
        val adjusted =
            valueOnly.copy(
                stepTimes = mapOf(stepId to TimelineSpan(at(-10), at(120))),
                intervalTimes = mapOf(pauseId to TimelineSpan(at(20), at(60))),
            )
        val preview = detail.previewTimeline(adjusted)
        assertEquals(TimelineSpan(at(-10), at(120)), preview.span)
        assertEquals(RecordedTime(at(-10), at(120), zone, endZone, seconds(90)), preview.performed[stepId])
        assertEquals(SequenceTimelineDurations(seconds(90), seconds(40), seconds(130)), preview.durations)
        val secondEdit = TimelineSpan(at(-10), at(121))
        val step = detail.occurrences.single()
        assertEquals(
            preview.performed[stepId],
            detail.previewStepTime(step, adjusted, adjusted.stepTimes.getValue(stepId)),
        )
        assertEquals(
            RecordedTime(at(-10), at(121), zone, endZone, seconds(91)),
            detail.previewStepTime(step, adjusted, secondEdit),
        )
        assertEquals(
            RecordedTime(at(0), at(100), zone, endZone, seconds(60)),
            detail.previewStepTime(step, adjusted, TimelineSpan(at(0), at(100))),
        )
        assertEquals(initial, detail.previewTimeline(SequenceTimelineEdit()))
    }

    @Test
    fun inconsistentDraftDoesNotKeepDisplayingAnObsoleteMeasuredDuration() {
        val invalid = SequenceTimelineEdit(stepTimes = mapOf(stepId to TimelineSpan(at(0), at(40))))
        val preview = detail().previewTimeline(invalid)
        assertNull(preview.durations)
        assertNull(requireNotNull(preview.performed[stepId]).duration)
        val source = detail()
        val span = invalid.stepTimes.getValue(stepId)
        assertNull(source.previewStepTime(source.occurrences.single(), SequenceTimelineEdit(), span)?.duration)
    }

    @Test
    fun extendingAnInstantNoLiveStepAffectsSequenceAccountingOnly() {
        val detail = detail()
        val original = detail.occurrences.single()
        val child = requireNotNull(original.child).copy(startedAt = null, completedAt = at(0), activeDuration = null)
        val noLive =
            original.copy(
                completedAt = at(0),
                child = child,
                childMutationFacts = SequenceHistoryChildMutationFacts(child.executionId, null, at(0), emptyList()),
                activity = original.activity.copy(timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING),
            )
        val edit = SequenceTimelineEdit(stepTimes = mapOf(stepId to TimelineSpan(at(0), at(60))))
        for (accounting in NoLiveTimeAccounting.entries) {
            val preview =
                detail
                    .copy(
                        occurrences = listOf(noLive),
                        intervals = emptyList(),
                        settings = detail.settings.copy(noLiveTimeAccounting = accounting),
                        root =
                            detail.root.copy(
                                completedAt = at(0),
                                activeDuration = Duration.ZERO,
                                wallDuration = Duration.ZERO,
                                pauseDuration = Duration.ZERO,
                            ),
                    ).previewTimeline(edit)
            assertEquals(RecordedTime(null, at(60), zone, endZone, null), preview.performed.getValue(stepId))
            val active = if (accounting == NoLiveTimeAccounting.ACTIVE) seconds(60) else Duration.ZERO
            assertEquals(SequenceTimelineDurations(active, seconds(60) - active, seconds(60)), preview.durations)
        }
    }

    private fun detail(): SequenceHistoryDetail {
        val root =
            CompletedSequenceHistoryRoot(
                SequenceExecutionId("sequence"),
                SequenceSnapshotId("root"),
                instant.atZone(zone).toLocalDate(),
                at(100),
                at(0),
                SequenceExecutionStatus.COMPLETED,
                seconds(80),
                seconds(20),
                seconds(100),
                null,
                "Walk",
                null,
                zone,
                120,
                endZone,
            )
        return SequenceHistoryDetail(
            root,
            at(100),
            zone,
            SequenceSnapshotSettings(
                true,
                Duration.ZERO,
                Duration.ZERO,
                true,
                true,
                false,
                true,
                true,
                NoLiveTimeAccounting.ACTIVE,
            ),
            emptyList(),
            listOf(performedStep()),
            listOf(
                SequenceInterval(SequenceIntervalId("first"), SequenceIntervalKind.ACTIVE_STEP, at(0), at(30), stepId),
                SequenceInterval(pauseId, SequenceIntervalKind.EXPLICIT_PAUSE, at(30), at(50), null),
                SequenceInterval(
                    SequenceIntervalId("second"),
                    SequenceIntervalKind.ACTIVE_STEP,
                    at(50),
                    at(100),
                    stepId,
                ),
            ),
        )
    }

    private fun performedStep(): SequenceHistoryOccurrence {
        val child =
            SequenceHistoryChildActivity(
                ActivityExecutionId("performed"),
                ActivityExecutionStatus.COMPLETED,
                at(0),
                at(100),
                seconds(80),
                emptyList(),
                zone,
                120,
                endZone,
            )
        val activity =
            SequenceHistoryOccurrenceActivity(
                ActivitySnapshotId("walk"),
                "Walk",
                null,
                TimeTrackingMode.STOPWATCH,
                null,
                ActivityTemplateSettings(),
                null,
            )
        return SequenceHistoryOccurrence(
            stepId,
            0,
            activity.snapshotId,
            null,
            null,
            null,
            true,
            false,
            RuntimeOccurrenceStatus.COMPLETED,
            at(0),
            at(100),
            OccurrenceCompletionReason.MANUAL_FINISH,
            activity,
            child,
            SequenceHistoryChildMutationFacts(child.executionId, at(0), at(100), listOf(pause)),
        )
    }
}
