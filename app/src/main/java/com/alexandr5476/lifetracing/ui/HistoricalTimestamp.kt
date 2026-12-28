package com.alexandr5476.lifetracing.ui

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal data class HistoricalTimestamp(
    val localText: String,
    val utcOffset: String,
    val zoneId: String,
)

internal fun historicalTimestampParts(
    instant: Instant,
    zoneId: ZoneId,
    locale: Locale,
    includeDate: Boolean,
): HistoricalTimestamp {
    val zoned = instant.atZone(zoneId)
    val formatter =
        if (includeDate) {
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        } else {
            DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        }
    return HistoricalTimestamp(
        formatter.withLocale(locale).format(zoned),
        zoned.offset.displayOffset(),
        zoneId.id,
    )
}

/** Presentation only. Commands and saved editor state retain the original Instant. */
internal fun exactHistoricalTimestamp(
    instant: Instant,
    zoneId: ZoneId,
): String = DateTimeFormatter.ISO_ZONED_DATE_TIME.format(instant.atZone(zoneId).withNano(0))

@Composable
internal fun historicalTimestamp(
    instant: Instant,
    zoneId: ZoneId,
    includeDate: Boolean,
): String {
    val parts = historicalTimestampParts(instant, zoneId, LocalConfiguration.current.locales[0], includeDate)
    return historicalTimestamp(parts)
}

internal fun HistoricalRange.timestampParts(locale: Locale): Pair<HistoricalTimestamp, HistoricalTimestamp> {
    val start = requireNotNull(first)
    return historicalTimestampParts(start.toInstant(), start.zone, locale, changesDate) to
        historicalTimestampParts(last.toInstant(), last.zone, locale, changesDate)
}

@Composable
internal fun historicalTimestampRange(
    startedAt: Instant,
    completedAt: Instant,
    zoneId: ZoneId,
    endZoneId: ZoneId = zoneId,
): String {
    val range = HistoricalRange(startedAt, completedAt, zoneId, endZoneId)
    val (start, end) = range.timestampParts(LocalConfiguration.current.locales[0])
    if (range.splitZones) {
        return stringResource(R.string.daily_time_range, historicalTimestamp(start), historicalTimestamp(end))
    }
    val first =
        if (!range.showOffset(
                requireNotNull(range.first),
            )
        ) {
            start.localText
        } else {
            "${start.localText} (UTC${start.utcOffset})"
        }
    return stringResource(R.string.daily_time_range, first, historicalTimestamp(end))
}

@Composable
private fun historicalTimestamp(parts: HistoricalTimestamp): String =
    stringResource(R.string.history_timestamp_context, parts.localText, parts.utcOffset, parts.zoneId)

/** Elapsed clocks shared by runtime, editing and details. The underlying facts retain milliseconds. */
internal fun durationText(value: Duration): String = DateUtils.formatElapsedTime(value.seconds.coerceAtLeast(0))
