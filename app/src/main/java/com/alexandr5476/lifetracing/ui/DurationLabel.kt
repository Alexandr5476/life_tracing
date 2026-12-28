package com.alexandr5476.lifetracing.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import java.time.Duration

private const val PER_HOUR = 3600L
private const val PER_MINUTE = 60L

internal fun durationParts(duration: Duration): List<Pair<Int, Long>> {
    val seconds = duration.seconds.coerceAtLeast(0)
    val minutes = seconds / PER_MINUTE % PER_MINUTE
    return buildList {
        if (seconds >= PER_HOUR) add(R.string.record_hours to seconds / PER_HOUR)
        if (minutes != 0L) add(R.string.record_minutes to minutes)
        if (seconds == 0L || seconds % PER_MINUTE != 0L) add(R.string.record_seconds to seconds % PER_MINUTE)
    }
}

/** Compact timer target or countdown. Keep the hours only when they are significant. */
internal fun shortClock(value: Duration): String {
    val seconds = value.seconds.coerceAtLeast(0)
    val hours = seconds / PER_HOUR
    val minutes = seconds % PER_HOUR / PER_MINUTE
    val remainder = seconds % PER_MINUTE
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, remainder) else "%d:%02d".format(minutes, remainder)
}

@Composable
internal fun shortDuration(value: Duration): String =
    durationParts(value).map { (id, count) -> stringResource(id, count) }.joinToString(" ")

@Composable
internal fun spokenDuration(
    duration: Duration,
    showSeconds: Boolean = true,
): String {
    val seconds = duration.seconds.coerceAtLeast(0)
    val hours = seconds / PER_HOUR
    val minutes = seconds / PER_MINUTE % PER_MINUTE
    return if (showSeconds) {
        stringResource(R.string.daily_duration_seconds, hours, minutes, seconds % PER_MINUTE)
    } else {
        stringResource(R.string.daily_duration_minutes, hours, minutes)
    }
}
