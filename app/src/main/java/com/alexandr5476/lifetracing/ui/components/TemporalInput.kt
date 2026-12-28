@file:Suppress("FunctionNaming", "MatchingDeclarationName")

package com.alexandr5476.lifetracing.ui.components

import android.widget.NumberPicker
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.alexandr5476.lifetracing.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoField
import java.util.Locale

internal enum class TemporalPart { MOMENT, DATE, TIME, MONTH, YEAR }

@Composable
@Suppress("LongParameterList") // Shared form control exposes the same options as its call sites.
internal fun TemporalInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable () -> Unit,
    enabled: Boolean = true,
    part: TemporalPart = TemporalPart.MOMENT,
    optional: Boolean = false,
    minutePrecision: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault(),
    validation: String? = null,
    yearRange: IntRange? = null,
    supportingText: (@Composable () -> Unit)? = null,
    acceptText: (String) -> Boolean = { text ->
        onValueChange(text)
        true
    },
) {
    val locale = LocalConfiguration.current.locales[0]
    var editing by rememberSaveable { mutableStateOf(false) }
    val parsed =
        remember(value, part) {
            parseTemporalValue(value, part)
        }
    val display =
        parsed?.format(temporalFormatter(part, minutePrecision, locale)) ?: stringResource(R.string.pick_value)
    OutlinedButton(
        onClick = { editing = true },
        shape = MaterialTheme.shapes.small,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().calendarTextAction(enabled, optional, part, validation, acceptText),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            ProvideTextStyle(MaterialTheme.typography.labelMedium) { label() }
            Text(display, style = MaterialTheme.typography.bodyLarge)
        }
    }
    supportingText?.invoke()
    if (editing && enabled) {
        val initial = remember { parsed ?: LocalDateTime.now(zone).withNano(0) }
        var chosen by rememberSaveable { mutableStateOf(initial.withNano(0)) }
        LifeTracingAlertDialog(
            onDismissRequest = { editing = false },
            title = label,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (part != TemporalPart.TIME) DateWheels(chosen, part, yearRange) { chosen = it }
                    if (part == TemporalPart.MOMENT || part == TemporalPart.TIME) {
                        ClockWheels(chosen, minutePrecision) { chosen = it }
                    }
                    if (optional) {
                        TextButton(onClick = {
                            onValueChange("")
                            editing = false
                        }) {
                            Text(stringResource(R.string.wheel_clear))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // A confirmation with the same wall time must not reset the chosen UTC offset.
                    if (parsed?.withNano(0) != chosen) onValueChange(chosen.toInputText(part, minutePrecision))
                    editing = false
                }) { Text(stringResource(R.string.activity_editor_done)) }
            },
        )
    }
}

private fun temporalFormatter(
    part: TemporalPart,
    minutesOnly: Boolean,
    locale: Locale,
): DateTimeFormatter {
    val clock = if (minutesOnly) "HH:mm" else "HH:mm:ss"
    val pattern =
        when (part) {
            TemporalPart.MOMENT -> "d MMMM yyyy    $clock"
            TemporalPart.DATE -> "d MMMM yyyy"
            TemporalPart.TIME -> clock
            TemporalPart.MONTH -> "LLLL yyyy"
            TemporalPart.YEAR -> "yyyy"
        }
    return DateTimeFormatter.ofPattern(pattern, locale)
}

private fun LocalDateTime.toInputText(
    part: TemporalPart,
    minutesOnly: Boolean,
): String =
    when (part) {
        TemporalPart.MOMENT ->
            if (minutesOnly) {
                format(
                    DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm"),
                )
            } else {
                toString()
            }
        TemporalPart.DATE -> toLocalDate().toString()
        TemporalPart.TIME -> toLocalTime().toString()
        TemporalPart.MONTH -> YearMonth.from(this).toString()
        TemporalPart.YEAR -> year.toString()
    }

private const val LAST_PICKER_YEAR = 9999
private val monthRange = Month.JANUARY.value..Month.DECEMBER.value

@Composable
private fun DateWheels(
    value: LocalDateTime,
    part: TemporalPart,
    yearRange: IntRange?,
    change: (LocalDateTime) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val months = remember(locale) { Month.values().map { it.getDisplayName(TextStyle.FULL_STANDALONE, locale) } }
    if (part != TemporalPart.YEAR) MonthMenu(months, value.monthValue) { change(value.withMonth(it)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (part == TemporalPart.DATE || part == TemporalPart.MOMENT) {
            Wheel(
                value.dayOfMonth,
                1..YearMonth.from(value).lengthOfMonth(),
                stringResource(R.string.wheel_day),
                Modifier.weight(1f),
            ) {
                change(value.withDayOfMonth(it))
            }
        }
        if (part != TemporalPart.YEAR) {
            Wheel(value.monthValue, monthRange, stringResource(R.string.wheel_month), Modifier.weight(2f), months) {
                change(value.withMonth(it))
            }
        }
        val years = yearRange ?: (minOf(1, value.year)..maxOf(LAST_PICKER_YEAR, value.year))
        Wheel(
            value.year,
            years,
            stringResource(R.string.wheel_year),
            Modifier.weight(1f),
        ) { change(value.withYear(it)) }
    }
}

@Composable
private fun MonthMenu(
    months: List<String>,
    selected: Int,
    change: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(months[selected - 1] + " ▾") }
        LifeTracingDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            months.forEachIndexed { index, name ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    change(index + 1)
                    open = false
                })
            }
        }
    }
}

private fun ChronoField.wheelRange() = range().minimum.toInt()..range().maximum.toInt()

@Composable
private fun ClockWheels(
    value: LocalDateTime,
    minutesOnly: Boolean,
    change: (LocalDateTime) -> Unit,
) {
    Row {
        Wheel(
            value.hour,
            ChronoField.HOUR_OF_DAY.wheelRange(),
            stringResource(R.string.wheel_hour),
            Modifier.weight(1f),
        ) {
            change(value.withHour(it))
        }
        Wheel(
            value.minute,
            ChronoField.MINUTE_OF_HOUR.wheelRange(),
            stringResource(R.string.wheel_minute),
            Modifier.weight(1f),
        ) {
            change(value.withMinute(it))
        }
        if (!minutesOnly) {
            Wheel(
                value.second,
                ChronoField.SECOND_OF_MINUTE.wheelRange(),
                stringResource(R.string.wheel_second),
                Modifier.weight(1f),
            ) {
                change(value.withSecond(it))
            }
        }
    }
}

@Composable
@Suppress("LongParameterList") // Native NumberPicker value, bounds, label, optional month names and change handler.
private fun Wheel(
    value: Int,
    range: IntRange,
    label: String,
    modifier: Modifier,
    names: List<String>? = null,
    onChange: (Int) -> Unit,
) {
    val latest by rememberUpdatedState(onChange)
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        AndroidView(factory = { context ->
            NumberPicker(context).apply {
                descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
                contentDescription = label
                setOnValueChangedListener { _, _, next -> latest(next) }
            }
        }, update = { wheel ->
            wheel.minValue = range.first
            wheel.maxValue = range.last
            if (names != null &&
                !wheel.displayedValues.contentEquals(names.toTypedArray())
            ) {
                wheel.displayedValues = names.toTypedArray()
            }
            if (wheel.value != value) wheel.value = value
            if (android.os.Build.VERSION.SDK_INT >= 29) wheel.textColor = color
        }, modifier = Modifier.fillMaxWidth().height(112.dp))
    }
}

private fun parseTemporalValue(
    value: String,
    part: TemporalPart,
): LocalDateTime? =
    runCatching {
        when (part) {
            TemporalPart.MOMENT -> LocalDateTime.parse(value.replace(' ', 'T'))
            TemporalPart.DATE -> LocalDate.parse(value).atStartOfDay()
            TemporalPart.TIME -> LocalDate.ofEpochDay(0).atTime(LocalTime.parse(value))
            TemporalPart.MONTH -> YearMonth.parse(value).atDay(1).atStartOfDay()
            TemporalPart.YEAR -> LocalDate.of(value.toInt(), 1, 1).atStartOfDay()
        }
    }.getOrNull()

private fun Modifier.calendarTextAction(
    enabled: Boolean,
    optional: Boolean,
    part: TemporalPart,
    validation: String?,
    change: (String) -> Boolean,
) = semantics {
    validation?.let { this.error(it) }
    setText { input ->
        val text = input.text.trim()
        val valid = (optional && text.isEmpty()) || parseTemporalValue(text, part) != null
        enabled && valid && change(text)
    }
}
