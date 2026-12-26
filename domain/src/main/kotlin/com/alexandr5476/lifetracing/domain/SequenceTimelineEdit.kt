package com.alexandr5476.lifetracing.domain

import java.time.Instant

data class TimelineSpan(
    val start: Instant,
    val end: Instant,
)

class SequenceTimelineOverlapException : IllegalArgumentException("Timeline intervals overlap")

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
) {
    internal fun resolve(
        execution: SequenceExecution,
        snapshot: SequenceConfigSnapshot,
        children: List<SequenceHistoryChildExecution>,
    ): SequenceHistoryTimingCorrection {
        val visible = execution.occurrences.filterNot { it.isDeletedFromHistory }.associateBy { it.id }
        validateTargets(visible, execution.intervals)
        val pauseEdits =
            execution.intervals
                .filter {
                    it.kind == SequenceIntervalKind.EXPLICIT_PAUSE &&
                        it.id in intervalTimes
                }.associate { it.span() to intervalTimes.getValue(it.id) }
        val childTimings = children.mapNotNull { correctedChild(it.execution, pauseEdits) }
        if (stepTimes.isEmpty() && intervalTimes.isEmpty() && addedPauses.isEmpty()) {
            return SequenceHistoryTimingCorrection(execution.updatedAt, childTimings = childTimings)
        }
        val intervals =
            correctedIntervals(
                execution.intervals,
                visible,
                pauseEdits,
                children.associateBy { it.execution.sequenceOccurrenceId },
                snapshot.settings.noLiveTimeAccounting,
            )
        val stepSpans =
            visible.values.mapNotNull { occurrence ->
                stepTimes[occurrence.id] ?: occurrence.enteredAt?.let { start ->
                    occurrence.completedAt?.let { end -> TimelineSpan(start, end) }
                }
            }
        requireDisjoint(stepSpans)
        val intervalSpans = intervals.map { it.span() }
        requireDisjoint(intervalSpans)
        val points = stepSpans + intervalSpans
        return SequenceHistoryTimingCorrection(
            execution.updatedAt,
            points.minOfOrNull { it.start },
            points.maxOfOrNull { it.end },
            stepTimes.map { (id, span) -> SequenceOccurrenceTimingCorrection(id, span.start, span.end) },
            intervals.sortedBy { it.startedAt },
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

    private fun correctedIntervals(
        originalIntervals: List<SequenceInterval>,
        visible: Map<SequenceOccurrenceId, RuntimeOccurrence>,
        pauseEdits: Map<TimelineSpan, TimelineSpan>,
        byOccurrence: Map<SequenceOccurrenceId?, SequenceHistoryChildExecution>,
        noLiveAccounting: NoLiveTimeAccounting,
    ): List<SequenceInterval> {
        val pauseStarts = pauseEdits.mapKeys { it.key.start }.mapValues { it.value.start }
        val pauseEnds = pauseEdits.mapKeys { it.key.end }.mapValues { it.value.end }
        val intervals =
            originalIntervals
                .map { interval ->
                    val original = interval.span()
                    val span =
                        if (interval.isStepClassification) {
                            val owner = visible.getValue(requireNotNull(interval.occurrenceId))
                            val edit = stepTimes[owner.id]
                            TimelineSpan(
                                if (original.start ==
                                    owner.enteredAt
                                ) {
                                    edit?.start ?: original.start
                                } else {
                                    pauseEnds[original.start] ?: original.start
                                },
                                if (original.end ==
                                    owner.completedAt
                                ) {
                                    edit?.end ?: original.end
                                } else {
                                    pauseStarts[original.end] ?: original.end
                                },
                            )
                        } else {
                            intervalTimes[interval.id] ?: original
                        }
                    interval.copy(startedAt = span.start, endedAt = span.end)
                }.toMutableList()
        intervals.addAll(addedPauses)
        val classified = originalIntervals.filter { it.isStepClassification }.mapTo(hashSetOf()) { it.occurrenceId }
        stepTimes.forEach { (id, span) ->
            if (id !in classified && span.start < span.end) {
                val child = byOccurrence.getValue(id)
                // An immediate step may previously have had no materialized interval.
                intervals +=
                    SequenceInterval(
                        SequenceIntervalId(
                            java.util.UUID
                                .randomUUID()
                                .toString(),
                        ),
                        stepIntervalKind(child.snapshot, noLiveAccounting),
                        span.start,
                        span.end,
                        id,
                    )
            }
        }
        return intervals
    }

    private fun correctedChild(
        child: ActivityExecution,
        pauseEdits: Map<TimelineSpan, TimelineSpan>,
    ): SequenceChildTimingCorrection? {
        val id = requireNotNull(child.sequenceOccurrenceId)
        val span = stepTimes[id]
        val pauses =
            child.pauses.map { pause ->
                pauseEdits[TimelineSpan(pause.startedAt, requireNotNull(pause.endedAt))]?.let {
                    pause.copy(startedAt = it.start, endedAt = it.end)
                } ?: pause
            }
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
        var previous: Instant? = null
        spans.sortedBy { it.start }.forEach {
            require(it.end >= it.start) { "Interval ends before it starts" }
            if (it.end == it.start) return@forEach
            if (previous != null && it.start < previous) throw SequenceTimelineOverlapException()
            previous = it.end
        }
    }
}

private fun SequenceInterval.span() = TimelineSpan(startedAt, requireNotNull(endedAt))

val SequenceInterval.isStepClassification: Boolean
    get() = kind == SequenceIntervalKind.ACTIVE_STEP || kind == SequenceIntervalKind.STEP_PAUSE
