@file:Suppress("FunctionNaming", "MatchingDeclarationName")

package com.alexandr5476.lifetracing.ui.components

import android.graphics.Paint
import android.os.Build
import android.widget.NumberPicker
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.LocalDateTime
import java.time.Month
import java.time.format.TextStyle
import java.time.temporal.ChronoField

private const val LAST_PICKER_YEAR = 9999

// Leave more space for four-digit years, especially when both interface and type scale up.
private const val BASIC_WEIGHT = 4
private const val YEAR_WEIGHT = 5
private const val MONTH_WEIGHT = 8

private enum class WheelUnit(
    val field: ChronoField,
    @param:StringRes val full: Int,
    @param:StringRes val short: Int,
    val weight: Int = BASIC_WEIGHT,
) {
    DAY(ChronoField.DAY_OF_MONTH, R.string.wheel_day, R.string.wheel_short_day),
    MONTH(ChronoField.MONTH_OF_YEAR, R.string.wheel_month, R.string.wheel_short_month, weight = MONTH_WEIGHT),
    YEAR(ChronoField.YEAR, R.string.wheel_year, R.string.wheel_short_year, weight = YEAR_WEIGHT),
    HOUR(ChronoField.HOUR_OF_DAY, R.string.wheel_hour, R.string.wheel_short_hour),
    MINUTE(ChronoField.MINUTE_OF_HOUR, R.string.wheel_minute, R.string.wheel_short_minute),
    SECOND(ChronoField.SECOND_OF_MINUTE, R.string.wheel_second, R.string.wheel_short_second),
}

@Composable
internal fun DateWheels(
    value: LocalDateTime,
    part: TemporalPart,
    yearRange: IntRange?,
    change: (LocalDateTime) -> Unit,
) {
    val units =
        when (part) {
            TemporalPart.YEAR -> listOf(WheelUnit.YEAR)
            TemporalPart.MONTH -> listOf(WheelUnit.MONTH, WheelUnit.YEAR)
            else -> listOf(WheelUnit.DAY, WheelUnit.MONTH, WheelUnit.YEAR)
        }
    val years = yearRange ?: (minOf(1, value.year)..maxOf(LAST_PICKER_YEAR, value.year))
    WheelRow(units, value, years, change)
}

@Composable
internal fun ClockWheels(
    value: LocalDateTime,
    minutesOnly: Boolean,
    change: (LocalDateTime) -> Unit,
) {
    val units =
        if (minutesOnly) {
            listOf(WheelUnit.HOUR, WheelUnit.MINUTE)
        } else {
            listOf(WheelUnit.HOUR, WheelUnit.MINUTE, WheelUnit.SECOND)
        }
    WheelRow(units, value, null, change)
}

// Measure one row of labels, including the full touch target of the month menu. Use exactly
// the same weights for the pickers, so a longer translation never shifts a value off its axis.
@Composable
private fun WheelRow(
    units: List<WheelUnit>,
    value: LocalDateTime,
    years: IntRange?,
    change: (LocalDateTime) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val months =
        remember(locale, units) {
            if (WheelUnit.MONTH in
                units
            ) {
                Month.values().map { it.getDisplayName(TextStyle.FULL_STANDALONE, locale) }
            } else {
                emptyList()
            }
        }

    fun update(
        unit: WheelUnit,
        next: Int,
    ) = change(value.with(unit.field, next.toLong()))

    Column {
        WheelHeadings(units, months, value.monthValue) { update(WheelUnit.MONTH, it) }
        Row {
            for (unit in units) {
                val bounds = value.range(unit.field)
                val range =
                    if (unit == WheelUnit.YEAR) {
                        requireNotNull(years)
                    } else {
                        bounds.minimum.toInt()..bounds.maximum.toInt()
                    }
                Wheel(
                    value.get(unit.field),
                    range,
                    unit,
                    Modifier.weight(unit.weight.toFloat()),
                    names = months.takeIf { unit == WheelUnit.MONTH },
                ) { update(unit, it) }
            }
        }
    }
}

@Composable
private fun WheelHeadings(
    units: List<WheelUnit>,
    months: List<String>,
    month: Int,
    changeMonth: (Int) -> Unit,
) {
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val labels = units.map { stringResource(it.full) }
    val gap = MaterialTheme.spacing.small
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val column = constraints.maxWidth.toFloat() / units.sumOf { it.weight }
        val space = with(LocalDensity.current) { gap.roundToPx() }
        val menuInset = monthPadding()
        val compact =
            units.indices.any { index ->
                val unit = units[index]
                val title = labels[index] + unit.suffix()
                val width = measurer.measure(title, style, softWrap = false).size.width
                val inset = if (unit == WheelUnit.MONTH) space + menuInset else space
                width + inset > column * unit.weight
            }
        Row(verticalAlignment = Alignment.CenterVertically) {
            units.forEachIndexed { index, unit ->
                val label = labels[index]
                val visible = if (compact) stringResource(unit.short) else label
                val title: @Composable () -> Unit = {
                    Text(visible + unit.suffix(), Modifier.semantics { contentDescription = label }, style = style)
                }
                Box(Modifier.weight(unit.weight.toFloat()), contentAlignment = Alignment.Center) {
                    if (unit == WheelUnit.MONTH) MonthMenu(months, month, changeMonth, title) else title()
                }
            }
        }
    }
}

private fun WheelUnit.suffix() = if (this == WheelUnit.MONTH) " ▾" else ""

@Composable
private fun monthPadding(): Int {
    val padding = textActionPadding
    val direction = LocalLayoutDirection.current
    return with(LocalDensity.current) {
        (padding.calculateLeftPadding(direction) + padding.calculateRightPadding(direction)).roundToPx()
    }
}

@Composable
private fun MonthMenu(
    months: List<String>,
    selected: Int,
    change: (Int) -> Unit,
    title: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        LifeTracingTextButton(
            onClick = { open = true },
            modifier = Modifier.semantics { stateDescription = months[selected - 1] },
        ) { title() }
        LifeTracingDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            months.forEachIndexed { index, name ->
                LifeTracingMenuItem(label = name, checked = selected == index + 1, onClick = {
                    change(index + 1)
                    open = false
                })
            }
        }
    }
}

@Composable
@Suppress("LongParameterList") // Native NumberPicker value, bounds, label, optional month names and change handler.
private fun Wheel(
    value: Int,
    range: IntRange,
    unit: WheelUnit,
    modifier: Modifier,
    names: List<String>? = null,
    onChange: (Int) -> Unit,
) {
    val label = stringResource(unit.full)
    val latest by rememberUpdatedState(onChange)
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val typography = MaterialTheme.typography.bodyMedium
    val locale = LocalConfiguration.current.locales[0]
    val margin = MaterialTheme.spacing.small
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val size = with(density) { typography.fontSize.toPx() }
        val available = constraints.maxWidth - with(density) { margin.roundToPx() }
        val options =
            remember(names, available, size, locale) {
                if (names != null && !namesFit(names, size, available)) {
                    Month.values().map { it.getDisplayName(TextStyle.SHORT_STANDALONE, locale) }
                } else {
                    names
                }
            }
        val pixels =
            remember(size, range, available, options) {
                pickerSize(size, range, available, options)
            }
        val height = maxOf(112.dp, with(density) { typography.lineHeight.toDp() * VISIBLE_ROWS })
        AndroidView(factory = { context ->
            NumberPicker(context).apply {
                descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
                setOnValueChangedListener { _, _, next -> latest(next) }
            }
        }, update = { wheel ->
            wheel.contentDescription = label
            wheel.minValue = range.first
            wheel.maxValue = range.last
            if (options != null && !wheel.displayedValues.contentEquals(options.toTypedArray())) {
                wheel.displayedValues = options.toTypedArray()
            }
            if (wheel.value != value) wheel.value = value
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                wheel.textColor = color
                if (wheel.textSize != pixels) wheel.textSize = pixels
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && names != null) {
                wheel.stateDescription = names.takeIf { it != options }?.get(value - 1)
            }
        }, modifier = Modifier.fillMaxWidth().height(height))
    }
}

private const val VISIBLE_ROWS = 3

private fun namesFit(
    names: List<String>,
    size: Float,
    available: Int,
): Boolean {
    val paint = Paint().apply { textSize = size }
    return names.all { paint.measureText(it) <= available }
}

// Size against the widest choice rather than the selected one. Scrolling must not resize a wheel.
private fun pickerSize(
    size: Float,
    range: IntRange,
    available: Int,
    names: List<String>?,
): Float {
    val paint = Paint().apply { textSize = size }
    val labels = names ?: listOf(range.first.toString(), range.last.toString())
    val width = labels.maxOf { paint.measureText(it) }
    return if (width > available && available > 0) size * available / width else size
}
