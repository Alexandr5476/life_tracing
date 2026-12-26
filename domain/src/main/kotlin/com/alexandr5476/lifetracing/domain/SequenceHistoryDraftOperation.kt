package com.alexandr5476.lifetracing.domain

sealed interface SequenceHistoryDraftOperation {
    data class Edit(
        val edit: SequenceTimelineEdit,
    ) : SequenceHistoryDraftOperation

    data class Remove(
        val command: SequenceHistoryStructuralRemovalCommand,
        val pauses: List<SequenceInterval> = emptyList(),
    ) : SequenceHistoryDraftOperation

    data class Replace(
        val occurrenceId: SequenceOccurrenceId,
        val candidate: HistoryReplacementActivity,
    ) : SequenceHistoryDraftOperation
}

data class HistoryReplacementActivity(
    val snapshot: ActivityConfigSnapshot,
    val fields: List<ActivityHistoryField>,
)

data class HistoryLibraryChoice(
    val id: String,
    val name: String,
)

/** Only uncovered parts need new pause rows when a performed span becomes a pause. */
fun TimelineSpan.uncoveredBy(intervals: List<SequenceInterval>): List<TimelineSpan> =
    buildList {
        require(start <= end)
        var cursor = start
        intervals.sortedBy { it.startedAt }.forEach { interval ->
            val stop = requireNotNull(interval.endedAt)
            if (stop <= cursor || interval.startedAt >= end) return@forEach
            if (interval.startedAt > cursor) add(TimelineSpan(cursor, interval.startedAt))
            cursor = maxOf(cursor, stop)
        }
        if (cursor < end) add(TimelineSpan(cursor, end))
    }
