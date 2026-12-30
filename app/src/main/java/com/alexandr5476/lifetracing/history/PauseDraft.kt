package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.domain.ActivityExecutionPause
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.domain.measuredActivityDuration
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Retain hidden milliseconds and the exact occurrence of a repeated local second. */
data class RecordedMoment(
    val original: Instant,
    val zone: ZoneId,
    val text: String = original.toHistoricalLocalDateTime(zone).text,
    val offset: ZoneOffset? = original.atZone(zone).offset,
) {
    internal val resolution = resolveHistoricalLocalDateTime(text, zone, offset)
    val instant: Instant? get() = (resolution as? HistoricalLocalDateTimeResolution.Resolved)?.instant
    val offsets: List<ZoneOffset>
        get() =
            when (val result = resolution) {
                is HistoricalLocalDateTimeResolution.Ambiguous -> result.offsets
                is HistoricalLocalDateTimeResolution.Resolved ->
                    result.instant.toHistoricalLocalDateTime(zone).validOffsets
                else -> emptyList()
            }

    fun edited(value: String): RecordedMoment =
        when {
            text == value -> this
            original.restoredSecond(value, zone) != null -> RecordedMoment(original, zone)
            else -> copy(text = value, offset = null)
        }
}

enum class PausePart { START, END, COMMENT }

data class PauseDraft(
    val source: ActivityExecutionPause,
    val start: RecordedMoment,
    val end: RecordedMoment?,
    val comment: String = source.comment.orEmpty(),
) {
    internal fun edit(change: ActivityHistoryMutationAction.EditPause): PauseDraft {
        fun RecordedMoment.updated(): RecordedMoment =
            if (change.offset == null) {
                edited(change.text)
            } else if (change.text == text && change.offset in offsets) {
                copy(offset = change.offset)
            } else {
                this
            }
        return when (change.part) {
            PausePart.COMMENT -> copy(comment = change.text)
            PausePart.START -> copy(start = start.updated())
            PausePart.END -> copy(end = end?.updated())
        }
    }

    internal fun resolved(completion: Instant): ActivityExecutionPause? {
        val begin = start.instant
        val finish = if (end == null) completion else end.instant
        if (begin == null || finish == null) return null
        return source.copy(
            startedAt = begin,
            endedAt = finish,
            comment = pauseNote(comment, source.comment),
        )
    }
}

internal fun pauseNote(
    note: String,
    original: String?,
): String? = if (note == original.orEmpty()) original else note.ifBlank { null }

internal fun ActivityHistoryDetail.pauseDrafts(): List<PauseDraft> =
    pauses.mapIndexed { index, pause ->
        // Legacy pauses have no time zone. Use the original zone as the reference for both points.
        val shared = index == pauses.lastIndex && pause.endedAt == root.completedAt
        PauseDraft(
            pause,
            RecordedMoment(pause.startedAt, originalZoneId),
            if (shared) null else RecordedMoment(requireNotNull(pause.endedAt), originalZoneId),
        )
    }

internal data class PauseResult(
    val pauses: List<ActivityExecutionPause>,
    val active: Duration,
)

internal fun List<PauseDraft>.preview(
    start: Instant,
    completion: Instant,
): PauseResult? {
    val revised = map { it.resolved(completion) ?: return null }
    return try {
        PauseResult(revised, measuredActivityDuration(start, completion, revised))
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: ArithmeticException) {
        null
    }
}
