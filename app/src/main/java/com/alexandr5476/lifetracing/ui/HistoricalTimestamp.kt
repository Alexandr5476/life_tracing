package com.alexandr5476.lifetracing.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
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
        zoned.offset.id.takeUnless { it == "Z" } ?: "+00:00",
        zoneId.id,
    )
}

/** Exact endpoint in its original zone; preserves every stored fractional digit. */
internal fun exactHistoricalTimestamp(
    instant: Instant,
    zoneId: ZoneId,
): String = DateTimeFormatter.ISO_ZONED_DATE_TIME.format(instant.atZone(zoneId))

@Composable
internal fun historicalTimestamp(
    instant: Instant,
    zoneId: ZoneId,
    includeDate: Boolean,
): String {
    val parts = historicalTimestampParts(instant, zoneId, LocalConfiguration.current.locales[0], includeDate)
    return historicalTimestamp(parts)
}

internal fun historicalTimestampRangeParts(
    startedAt: Instant,
    completedAt: Instant,
    zoneId: ZoneId,
    locale: Locale,
    endZoneId: ZoneId = zoneId,
): Pair<HistoricalTimestamp, HistoricalTimestamp> {
    val includeDate = startedAt.atZone(zoneId).toLocalDate() != completedAt.atZone(endZoneId).toLocalDate()
    return historicalTimestampParts(startedAt, zoneId, locale, includeDate) to
        historicalTimestampParts(completedAt, endZoneId, locale, includeDate)
}

@Composable
internal fun historicalTimestampRange(
    startedAt: Instant,
    completedAt: Instant,
    zoneId: ZoneId,
    endZoneId: ZoneId = zoneId,
): String {
    val (start, end) =
        historicalTimestampRangeParts(startedAt, completedAt, zoneId, LocalConfiguration.current.locales[0], endZoneId)
    if (start.zoneId != end.zoneId) {
        return stringResource(R.string.daily_time_range, historicalTimestamp(start), historicalTimestamp(end))
    }
    val first = if (start.utcOffset == end.utcOffset) start.localText else "${start.localText} (UTC${start.utcOffset})"
    return stringResource(R.string.daily_time_range, first, historicalTimestamp(end))
}

@Composable
private fun historicalTimestamp(parts: HistoricalTimestamp): String =
    stringResource(R.string.history_timestamp_context, parts.localText, parts.utcOffset, parts.zoneId)
