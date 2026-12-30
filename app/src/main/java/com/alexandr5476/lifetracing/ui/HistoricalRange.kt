package com.alexandr5476.lifetracing.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

internal fun clockPattern(seconds: Boolean) = if (seconds) "HH:mm:ss" else "HH:mm"

internal fun listClock(
    locale: Locale,
    seconds: Boolean = false,
): DateTimeFormatter = DateTimeFormatter.ofPattern(clockPattern(seconds), locale)

internal fun datedClock(
    locale: Locale,
    seconds: Boolean,
): DateTimeFormatter =
    DateTimeFormatterBuilder()
        .appendLocalized(FormatStyle.MEDIUM, null)
        .appendLiteral(" · ")
        .append(listClock(locale, seconds))
        .toFormatter(locale)

private enum class RangeUse { DETAILS, CONFLICT, CHANGE, REVIEW }

/** Endpoints always use their own capture zone. A legacy null end zone inherits the original zone. */
internal class HistoricalRange(
    start: Instant?,
    end: Instant,
    zone: ZoneId,
    endZone: ZoneId? = null,
) {
    val first = start?.atZone(zone)
    val last = end.atZone(endZone ?: zone)
    val splitZones = first != null && first.zone != last.zone
    val changesDate = first?.toLocalDate() != last.toLocalDate()
    private val offsetChanges = first != null && first.offset != last.offset

    fun showOffset(at: ZonedDateTime): Boolean =
        offsetChanges ||
            at.zone.rules
                .getValidOffsets(at.toLocalDateTime())
                .size > 1

    private fun offset(at: ZonedDateTime) = at.offset.utcLabel()

    @Composable
    fun endpointLabel(
        label: Int,
        at: ZonedDateTime,
    ): String = endpointLabel(stringResource(label), at)

    fun endpointLabel(
        label: String,
        at: ZonedDateTime,
    ): String =
        listOfNotNull(
            label,
            at.zone.id.takeIf { splitZones },
            offset(at).takeIf { showOffset(at) },
        ).joinToString(" · ")

    /** No dates, names, offsets, or subsecond precision in list rows. */
    fun clocks(locale: Locale): String {
        val clock = listClock(locale)
        return listOfNotNull(first, last).joinToString("–") { clock.format(it) }
    }

    fun details(
        locale: Locale,
        seconds: Boolean = false,
    ): String = formatted(locale, RangeUse.DETAILS, seconds)

    /** The conflict message identifies the common reference zone once for both intervals. */
    fun conflict(locale: Locale): String = formatted(locale, RangeUse.CONFLICT, seconds = true)

    /** Before and after are ordered by the proposed edit, even when time moves backwards. */
    fun change(locale: Locale): String = formatted(locale, RangeUse.CHANGE, seconds = true)

    /** A one-off review must identify the original UTC offset, including outside overlaps. */
    fun review(locale: Locale): String = formatted(locale, RangeUse.REVIEW, seconds = true)

    private fun formatted(
        locale: Locale,
        use: RangeUse,
        seconds: Boolean,
    ): String {
        val conflict = use == RangeUse.CONFLICT
        val date = datedClock(locale, seconds)
        val clock = listClock(locale, seconds)

        fun endpoint(
            at: ZonedDateTime,
            dateNeeded: Boolean,
        ) = buildString {
            append(if (dateNeeded) date.format(at) else clock.format(at))
            if (showOffset(at) || use == RangeUse.REVIEW) append(" (").append(offset(at)).append(")")
            if (splitZones) append(" · ").append(at.zone.id)
        }
        return buildString {
            if (first != null) {
                append(endpoint(first, !conflict || changesDate))
                append(if (use == RangeUse.CHANGE) " → " else " – ")
            }
            append(endpoint(last, changesDate))
            if (!splitZones && !conflict) append(" · ").append(last.zone.id)
        }
    }
}

internal fun ZoneOffset.displayOffset(): String = if (totalSeconds == 0) "+00:00" else id

internal fun ZoneOffset.utcLabel(): String = "UTC" + displayOffset()

@Composable
internal fun ZoneOffset.occurrenceLabel(index: Int): String =
    stringResource(
        if (index == 0) R.string.manual_history_first_occurrence else R.string.manual_history_second_occurrence,
        utcLabel(),
    )
