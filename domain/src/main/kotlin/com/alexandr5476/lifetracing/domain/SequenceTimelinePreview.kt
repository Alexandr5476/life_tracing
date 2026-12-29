package com.alexandr5476.lifetracing.domain

/** Final validation remains in resolve. A partially edited interval may still be invalid until Save. */
data class SequenceTimelinePreview(
    val span: TimelineSpan,
    val durations: SequenceTimelineDurations?,
    val performed: Map<SequenceOccurrenceId, RecordedTime>,
)

fun SequenceHistoryDetail.previewTimeline(edit: SequenceTimelineEdit): SequenceTimelinePreview {
    val changes = TimelineAdjustments(edit, intervals)
    val steps = occurrences.filterNot { it.isDeletedFromHistory }
    val performed =
        steps
            .mapNotNull { step ->
                step.previewTime(edit, changes)?.let { step.occurrenceId to it }
            }.toMap()
    if (edit.stepTimes.isEmpty() && edit.intervalTimes.isEmpty() && edit.addedPauses.isEmpty()) {
        return SequenceTimelinePreview(
            TimelineSpan(root.startedAt, root.completedAt),
            SequenceTimelineDurations(root.activeDuration, root.pauseDuration, root.wallDuration),
            performed,
        )
    }
    val originals =
        steps
            .mapNotNull {
                val start = it.enteredAt ?: return@mapNotNull null
                val end = it.completedAt ?: return@mapNotNull null
                it.occurrenceId to TimelineSpan(start, end)
            }.toMap()
    val modes = steps.associate { it.occurrenceId to it.activity.timeTrackingMode }
    val corrected =
        changes.correctedIntervals(originals, settings.noLiveTimeAccounting, modes::getValue) {
            SequenceIntervalId("preview-" + it.value)
        }
    val points = (originals + edit.stepTimes).values + corrected.map { it.span() }
    val span =
        TimelineSpan(
            points.minOfOrNull { it.start } ?: root.startedAt,
            points.maxOfOrNull { it.end } ?: root.completedAt,
        )
    val durations = validDuration { SequenceTimelineCalculator.calculate(span.start, span.end, corrected) }
    return SequenceTimelinePreview(span, durations, performed)
}

/** Preview a still-open step dialog against the parent's pending pause edits, without rebuilding other steps. */
fun SequenceHistoryDetail.previewStepTime(
    step: SequenceHistoryOccurrence,
    edit: SequenceTimelineEdit,
    span: TimelineSpan,
): RecordedTime? {
    val changed = span.takeUnless { it.start == step.enteredAt && it.end == step.completedAt }
    return step.previewTime(edit, TimelineAdjustments(edit, intervals), changed)
}

private fun SequenceHistoryOccurrence.previewTime(
    edit: SequenceTimelineEdit,
    changes: TimelineAdjustments,
    replacement: TimelineSpan? = edit.stepTimes[occurrenceId],
): RecordedTime? {
    val performed = child
    val end = replacement?.end ?: performed?.completedAt
    if (performed == null || end == null) return null
    val start = performed.startedAt?.let { replacement?.start ?: it }
    val duration =
        when {
            start == null -> null
            replacement == null && edit.intervalTimes.isEmpty() -> performed.activeDuration
            else ->
                validDuration {
                    val pauses = changes.correctedPauses(childMutationFacts?.pauses.orEmpty())
                    ActivityExecutionDurationCalculator.calculate(start, end, pauses)
                }
        }
    return RecordedTime(start, end, performed.originalZoneId, performed.endZoneId, duration)
}

private inline fun <T> validDuration(calculate: () -> T): T? =
    try {
        calculate()
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

/** Move both neighboring pieces of a step and the child's own pause at the exact same boundaries. */
internal class TimelineAdjustments(
    private val edit: SequenceTimelineEdit,
    private val intervals: List<SequenceInterval>,
) {
    private val pauses =
        intervals
            .filter {
                it.kind == SequenceIntervalKind.EXPLICIT_PAUSE && it.id in edit.intervalTimes
            }.associate { it.span() to edit.intervalTimes.getValue(it.id) }
    private val starts = pauses.entries.associate { it.key.start to it.value.start }
    private val ends = pauses.entries.associate { it.key.end to it.value.end }

    fun correctedPauses(original: List<ActivityExecutionPause>): List<ActivityExecutionPause> =
        original.map { pause ->
            pauses[TimelineSpan(pause.startedAt, requireNotNull(pause.endedAt))]?.let {
                pause.copy(startedAt = it.start, endedAt = it.end)
            } ?: pause
        }

    fun correctedIntervals(
        originalSteps: Map<SequenceOccurrenceId, TimelineSpan>,
        accounting: NoLiveTimeAccounting,
        tracking: (SequenceOccurrenceId) -> TimeTrackingMode,
        newId: (SequenceOccurrenceId) -> SequenceIntervalId,
    ): List<SequenceInterval> =
        buildList {
            val classified = mutableSetOf<SequenceOccurrenceId>()
            intervals.forEach { interval ->
                val span =
                    if (interval.isStepClassification) {
                        val id = requireNotNull(interval.occurrenceId)
                        classified.add(id)
                        classifiedSpan(id, originalSteps.getValue(id), interval.span())
                    } else {
                        edit.intervalTimes[interval.id] ?: interval.span()
                    }
                add(interval.copy(startedAt = span.start, endedAt = span.end))
            }
            addAll(edit.addedPauses)
            edit.stepTimes.forEach { (id, span) ->
                if (id !in classified && span.start < span.end) {
                    // An immediate step may have had no materialized interval.
                    add(
                        SequenceInterval(
                            newId(id),
                            stepIntervalKind(tracking(id), accounting),
                            span.start,
                            span.end,
                            id,
                        ),
                    )
                }
            }
        }

    private fun classifiedSpan(
        id: SequenceOccurrenceId,
        owner: TimelineSpan,
        original: TimelineSpan,
    ): TimelineSpan {
        val replacement = edit.stepTimes[id]
        return TimelineSpan(
            if (original.start ==
                owner.start
            ) {
                replacement?.start ?: original.start
            } else {
                ends[original.start] ?: original.start
            },
            if (original.end == owner.end) replacement?.end ?: original.end else starts[original.end] ?: original.end,
        )
    }
}
