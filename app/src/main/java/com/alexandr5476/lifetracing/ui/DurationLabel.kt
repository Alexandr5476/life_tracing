package com.alexandr5476.lifetracing.ui

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.LiveClock
import com.alexandr5476.lifetracing.domain.LiveClockKind
import java.time.Duration

private const val PER_HOUR = 3600L
private const val PER_MINUTE = 60L

internal enum class DurationUnit(
    @param:StringRes val symbol: Int,
    @param:PluralsRes val words: Int,
) {
    HOURS(R.string.record_hours, R.plurals.spoken_hours),
    MINUTES(R.string.record_minutes, R.plurals.spoken_minutes),
    SECONDS(R.string.record_seconds, R.plurals.spoken_seconds),
}

/** The screen and its spoken description use the same precision and the same nonempty units. */
internal fun durationParts(
    duration: Duration,
    showSeconds: Boolean = true,
): List<Pair<DurationUnit, Long>> {
    val seconds = duration.seconds.coerceAtLeast(0)
    val minutes = seconds / PER_MINUTE % PER_MINUTE
    return buildList {
        if (seconds >= PER_HOUR) add(DurationUnit.HOURS to seconds / PER_HOUR)
        if (minutes != 0L || (!showSeconds && isEmpty())) add(DurationUnit.MINUTES to minutes)
        val remainder = seconds % PER_MINUTE
        if (showSeconds && (isEmpty() || remainder != 0L)) add(DurationUnit.SECONDS to remainder)
    }
}

internal fun Resources.durationLabel(
    value: Duration,
    showSeconds: Boolean = true,
): String = durationParts(value, showSeconds).joinToString(" ") { (unit, count) -> getString(unit.symbol, count) }

@Composable
internal fun durationText(
    value: Duration,
    showSeconds: Boolean = true,
): String = LocalResources.current.durationLabel(value, showSeconds)

@Composable
internal fun spokenDuration(
    duration: Duration,
    showSeconds: Boolean = true,
): String = LocalResources.current.spokenDuration(duration, showSeconds)

internal fun Resources.spokenDuration(
    duration: Duration,
    showSeconds: Boolean = true,
): String =
    durationParts(duration, showSeconds).joinToString(", ") { (unit, count) ->
        getQuantityString(unit.words, pluralQuantity(count), count)
    }

// Resources takes an Int. For very long histories preserve the last two digits used by Russian
// and distinguish quantities larger than one in English. The spoken number itself stays a Long.
private const val PLURAL_PERIOD = 100

private fun pluralQuantity(count: Long): Int =
    if (count <= Int.MAX_VALUE) count.toInt() else PLURAL_PERIOD + (count % PLURAL_PERIOD).toInt()

@Composable
internal fun durationValue(duration: Duration): DisplayValue =
    DisplayValue(durationText(duration), spokenDuration(duration))

@Composable
@Suppress("FunctionNaming")
internal fun DurationMetric(
    @StringRes label: Int,
    value: Duration,
    style: TextStyle = LocalTextStyle.current,
) {
    ValueText(durationValue(value).formatted(label), style)
}

internal fun Resources.timerReading(
    clock: LiveClock,
    duration: String,
): String =
    when {
        clock.value.isZero -> getString(R.string.daily_timer_complete)
        clock.kind == LiveClockKind.OVERTIME -> getString(R.string.daily_overtime, duration)
        else -> getString(R.string.daily_remaining, duration)
    }

@Composable
internal fun timerLabel(
    clock: LiveClock?,
    spoken: Boolean,
): String {
    if (clock == null) return stringResource(R.string.daily_timing_unavailable)
    val duration = if (spoken) spokenDuration(clock.value) else durationText(clock.value)
    return LocalResources.current.timerReading(clock, duration)
}
