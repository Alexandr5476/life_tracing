package com.alexandr5476.lifetracing.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal fun listClock(locale: Locale): DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", locale)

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
    ): String =
        listOfNotNull(
            stringResource(label),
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
    ): String = formatted(locale, conflict = false, seconds = seconds)

    /** The conflict message identifies the common reference zone once for both intervals. */
    fun conflict(locale: Locale): String = formatted(locale, conflict = true, seconds = true)

    private fun formatted(
        locale: Locale,
        conflict: Boolean,
        seconds: Boolean,
    ): String {
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        val clock = if (seconds) DateTimeFormatter.ofPattern("HH:mm:ss", locale) else listClock(locale)

        fun endpoint(
            at: ZonedDateTime,
            dateNeeded: Boolean,
        ) = buildString {
            if (dateNeeded) append(date.format(at)).append(" · ")
            append(clock.format(at))
            if (showOffset(at)) append(" (").append(offset(at)).append(")")
            if (splitZones) append(" · ").append(at.zone.id)
        }
        return buildString {
            if (first != null) append(endpoint(first, !conflict || changesDate)).append(" – ")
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
