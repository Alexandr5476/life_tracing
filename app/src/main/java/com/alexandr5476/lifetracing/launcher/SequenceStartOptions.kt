package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.history.HistoricalLocalDateTimeResolution
import com.alexandr5476.lifetracing.history.resolveHistoricalLocalDateTime
import com.alexandr5476.lifetracing.history.toHistoricalLocalDateTime
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

internal data class SequenceStartResolution(
    val instant: Instant? = null,
    val issue: StartOptionsIssue? = null,
    val offsets: List<ZoneOffset> = emptyList(),
)

internal typealias CatalogSequenceStart = SequenceStartDraft<LibraryLaunchTarget.Sequence>

/** Elapsed time is converted at input. Admission, confirmation and retries keep that same instant. */
data class SequenceStartDraft<T>(
    val target: T,
    val zone: ZoneId,
    val startedText: String,
    val startedOffset: ZoneOffset?,
    val elapsed: String? = null,
    val offsets: List<ZoneOffset> = emptyList(),
    val issue: StartOptionsIssue? = null,
) {
    internal fun withLocal(text: String): SequenceStartDraft<T> =
        if (text == startedText) {
            copy(elapsed = null, issue = null)
        } else {
            copy(startedText = text, startedOffset = null, elapsed = null, offsets = emptyList(), issue = null)
        }

    internal fun withElapsed(
        text: String,
        now: Instant,
    ): SequenceStartDraft<T> {
        val start = elapsedStart(text, now)
        val local = start?.toHistoricalLocalDateTime(zone)
        return copy(
            startedText = local?.text.orEmpty(),
            startedOffset = local?.selectedOffset,
            elapsed = text,
            offsets = emptyList(),
            issue = null,
        )
    }

    internal fun choose(offset: ZoneOffset) = copy(startedOffset = offset, issue = null)

    internal fun reviewIssue(
        result: SequenceStartResolution,
        currentZone: ZoneId,
    ): SequenceStartDraft<T> {
        if (result.issue != StartOptionsIssue.ZONE_CHANGED) {
            return copy(issue = result.issue, offsets = result.offsets)
        }
        // A relative entry denotes a fixed instant. An explicitly typed local time needs review
        // in the new wall clock, including a fresh offset selection in a repeated hour.
        val elapsedMoment =
            elapsed?.let {
                val local = resolveHistoricalLocalDateTime(startedText, zone, startedOffset, true)
                (local as? HistoricalLocalDateTimeResolution.Resolved)?.instant?.toHistoricalLocalDateTime(currentZone)
            }
        return copy(
            zone = currentZone,
            startedText = elapsedMoment?.text ?: startedText,
            startedOffset = elapsedMoment?.selectedOffset,
            offsets = elapsedMoment?.validOffsets.orEmpty(),
            issue = result.issue,
        )
    }

    internal fun resolve(
        now: Instant,
        currentZone: ZoneId,
    ): SequenceStartResolution {
        val issue =
            when {
                zone != currentZone -> StartOptionsIssue.ZONE_CHANGED
                elapsed != null && startedText.isEmpty() -> StartOptionsIssue.INVALID_ELAPSED
                else -> null
            }
        if (issue != null) return SequenceStartResolution(issue = issue)
        return when (val result = resolveHistoricalLocalDateTime(startedText, zone, startedOffset, true)) {
            HistoricalLocalDateTimeResolution.Invalid ->
                SequenceStartResolution(
                    issue = StartOptionsIssue.INVALID_START,
                )
            HistoricalLocalDateTimeResolution.Nonexistent ->
                SequenceStartResolution(
                    issue = StartOptionsIssue.NONEXISTENT_START,
                )
            is HistoricalLocalDateTimeResolution.Ambiguous ->
                SequenceStartResolution(issue = StartOptionsIssue.AMBIGUOUS_START, offsets = result.offsets)
            is HistoricalLocalDateTimeResolution.Resolved ->
                if (result.instant > now) {
                    SequenceStartResolution(issue = StartOptionsIssue.FUTURE_START)
                } else {
                    SequenceStartResolution(result.instant)
                }
        }
    }

    companion object {
        internal fun <T> initial(
            target: T,
            now: Instant,
            zone: ZoneId,
        ): SequenceStartDraft<T> {
            val local = now.toHistoricalLocalDateTime(zone)
            return SequenceStartDraft(target, zone, local.text, local.selectedOffset, offsets = local.validOffsets)
        }
    }
}

private const val MINUTES_PER_HOUR = 60L
private const val SECONDS_PER_MINUTE = 60L

private const val CLOCK_PARTS = 3

private fun elapsedStart(
    text: String,
    now: Instant,
): Instant? =
    try {
        elapsedDuration(text)?.let { duration ->
            Instant.ofEpochMilli(Math.subtractExact(now.toEpochMilli(), duration.toMillis())).takeIf {
                it.atOffset(ZoneOffset.UTC).year > 0
            }
        }
    } catch (_: ArithmeticException) {
        null
    }

private fun elapsedDuration(text: String): Duration? {
    val parts = text.trim().split(':')
    val numbers = parts.mapNotNull { part -> part.takeIf { it.all(Char::isDigit) }?.toLongOrNull() }
    if (numbers.size != parts.size) return null
    return when (numbers.size) {
        1 -> Duration.ofMinutes(numbers.first())
        CLOCK_PARTS -> {
            val (hours, minutes, seconds) = numbers
            if (minutes >= MINUTES_PER_HOUR || seconds >= SECONDS_PER_MINUTE) {
                null
            } else {
                Duration.ofHours(hours).plusMinutes(minutes).plusSeconds(seconds)
            }
        }
        else -> null
    }
}
