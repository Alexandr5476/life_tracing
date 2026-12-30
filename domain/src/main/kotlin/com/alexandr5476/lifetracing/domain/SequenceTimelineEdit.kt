package com.alexandr5476.lifetracing.domain

import java.time.Instant

data class TimelineSpan(
    val start: Instant,
    val end: Instant,
)

data class TimelineConflict(
    val first: TimelineSpan,
    val second: TimelineSpan,
)

class SequenceTimelineOverlapException(
    val conflict: TimelineConflict,
) : IllegalArgumentException("Timeline intervals overlap: $conflict")

/** Comment overrides persist without surrounding whitespace. Editors compare the same value before submitting. */
fun String.sequenceCommentValue(): String = trim()

/** Edits are keyed by frozen execution identity. Gaps have no stored interval. */
data class SequenceTimelineEdit(
    val stepTimes: Map<SequenceOccurrenceId, TimelineSpan> = emptyMap(),
    val intervalTimes: Map<SequenceIntervalId, TimelineSpan> = emptyMap(),
    val addedPauses: List<SequenceInterval> = emptyList(),
    val stepComments: Map<SequenceOccurrenceId, String> = emptyMap(),
    val stepValues: Map<SequenceOccurrenceId, List<ActivityExecutionFieldValue>> = emptyMap(),
    val rootComment: String? = null,
    val rootValues: List<SequenceExecutionFieldValue>? = null,
    val operations: List<SequenceHistoryDraftOperation> = emptyList(),
    val pauseComments: Map<SequenceIntervalId, String> = emptyMap(),
) {
    fun commentFor(interval: SequenceInterval): String? =
        pauseComments[interval.id]?.sequenceCommentValue()?.ifEmpty { null }
            ?: interval.comment.takeUnless { interval.id in pauseComments }

    private fun withComments(intervals: List<SequenceInterval>): List<SequenceInterval> =
        if (pauseComments.isEmpty()) {
            intervals
        } else {
            intervals.map { it.copy(comment = commentFor(it)) }
        }

    internal fun resolve(
        execution: SequenceExecution,
        snapshot: SequenceConfigSnapshot,
        children: List<SequenceHistoryChildExecution>,
    ): SequenceHistoryTimingCorrection {
        val visible = execution.occurrences.filterNot { it.isDeletedFromHistory }.associateBy { it.id }
        validateTargets(visible, execution.intervals)
        val changes = TimelineAdjustments(this, execution.intervals)
        val childTimings = children.mapNotNull { correctedChild(it.execution, changes) }
        if (stepTimes.isEmpty() && intervalTimes.isEmpty() && addedPauses.isEmpty()) {
            return SequenceHistoryTimingCorrection(
                execution.updatedAt,
                finalIntervals = execution.intervals.takeIf { pauseComments.isNotEmpty() }?.let(::withComments),
                childTimings = childTimings,
            )
        }
        val byOccurrence = children.associateBy { it.execution.sequenceOccurrenceId }
        val originals =
            visible.values
                .mapNotNull { occurrence ->
                    val start = occurrence.enteredAt ?: return@mapNotNull null
                    val end = occurrence.completedAt ?: return@mapNotNull null
                    occurrence.id to TimelineSpan(start, end)
                }.toMap()
        val intervals =
            changes.correctedIntervals(originals, snapshot.settings.noLiveTimeAccounting, {
                byOccurrence.getValue(it).snapshot.timeTrackingMode
            }) {
                SequenceIntervalId(
                    java.util.UUID
                        .randomUUID()
                        .toString(),
                )
            }
        val stepSpans = (originals + stepTimes).values.toList()
        requireDisjoint(stepSpans)
        val intervalSpans = intervals.map { it.span() }
        requireDisjoint(intervalSpans)
        val points = stepSpans + intervalSpans
        return SequenceHistoryTimingCorrection(
            execution.updatedAt,
            points.minOfOrNull { it.start },
            points.maxOfOrNull { it.end },
            stepTimes.map { (id, span) -> SequenceOccurrenceTimingCorrection(id, span.start, span.end) },
            withComments(intervals.sortedBy { it.startedAt }),
            childTimings,
        )
    }

    private fun validateTargets(
        visible: Map<SequenceOccurrenceId, RuntimeOccurrence>,
        intervals: List<SequenceInterval>,
    ) {
        val performed = visible.filterValues { it.status == RuntimeOccurrenceStatus.COMPLETED }
        require(stepTimes.keys.all(performed::containsKey) && stepValues.keys.all(performed::containsKey))
        require(stepComments.keys.all(visible::containsKey))
        val originals = intervals.associateBy { it.id }
        require(intervalTimes.keys.all { originals[it]?.isStepClassification == false })
        require(pauseComments.keys.all { originals[it]?.kind == SequenceIntervalKind.EXPLICIT_PAUSE })
        require(
            addedPauses.all {
                it.kind == SequenceIntervalKind.EXPLICIT_PAUSE &&
                    it.occurrenceId == null &&
                    it.id !in originals &&
                    it.endedAt != null &&
                    it.startedAt < it.endedAt
            },
        )
        require(addedPauses.distinctBy { it.id }.size == addedPauses.size)
    }

    private fun correctedChild(
        child: ActivityExecution,
        changes: TimelineAdjustments,
    ): SequenceChildTimingCorrection? {
        val id = requireNotNull(child.sequenceOccurrenceId)
        val span = stepTimes[id]
        val pauses = changes.correctedPauses(child.pauses)
        val values = stepValues[id]
        if (span == null && pauses == child.pauses && values == null) return null
        val end = span?.end ?: requireNotNull(child.completedAt)
        val time =
            if (child.startedAt == null) {
                ActivityHistoryTimeCorrection.NoLive(end)
            } else {
                ActivityHistoryTimeCorrection.Timed(span?.start ?: child.startedAt, end)
            }
        return SequenceChildTimingCorrection(child.id, time, values, pauses.takeIf { it != child.pauses })
    }

    private fun requireDisjoint(spans: List<TimelineSpan>) {
        var previous: TimelineSpan? = null
        spans.sortedBy { it.start }.forEach {
            require(it.end >= it.start) { "Interval ends before it starts" }
            if (it.end == it.start) return@forEach
            previous?.let { earlier ->
                if (it.start < earlier.end) throw SequenceTimelineOverlapException(TimelineConflict(earlier, it))
            }
            previous = it
        }
    }
}

internal fun SequenceInterval.span() = TimelineSpan(startedAt, requireNotNull(endedAt))

val SequenceInterval.isStepClassification: Boolean
    get() = kind == SequenceIntervalKind.ACTIVE_STEP || kind == SequenceIntervalKind.STEP_PAUSE
