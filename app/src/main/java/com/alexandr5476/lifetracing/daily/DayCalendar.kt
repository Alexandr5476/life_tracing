@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.components.CalendarDay
import com.alexandr5476.lifetracing.ui.components.CalendarWeek
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.components.TemporalPart
import com.alexandr5476.lifetracing.ui.components.calendarDateLabel
import com.alexandr5476.lifetracing.ui.components.dialogPresentation
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.temporal.WeekFields

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayCalendar(
    date: LocalDate,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit,
) {
    val defaultYears = androidx.compose.material3.DatePickerDefaults.YearRange
    val picker =
        rememberDatePickerState(
            initialSelectedDateMillis = date.calendarMillis(),
            yearRange = minOf(defaultYears.first, date.year)..maxOf(defaultYears.last, date.year),
        )
    val present = dialogPresentation()
    // Material's DatePickerDialog requires 360 dp even if the window is narrower.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        present {
            Surface(
                Modifier.widthIn(max = calendarWidth).fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column {
                    BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                        val minimum = LocalMinimumInteractiveComponentSize.current * DAYS_PER_WEEK + 24.dp
                        if (maxWidth < maxOf(calendarWidth, minimum) ||
                            LocalDensity.current.fontScale > LARGE_CALENDAR_TEXT
                        ) {
                            CompactMonth(picker)
                        } else {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                DatePicker(picker, title = null)
                            }
                        }
                    }
                    FlowRow(
                        Modifier.fillMaxWidth().padding(MaterialTheme.spacing.small),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onDismiss) { Text(stringResource(R.string.launcher_cancel)) }
                        TextButton(
                            enabled = picker.selectedDateMillis != null,
                            onClick = {
                                picker.selectedDateMillis?.let {
                                    onSelect(it.calendarDate())
                                }
                            },
                        ) { Text(stringResource(R.string.activity_editor_done)) }
                    }
                }
            }
        }
    }
}

private val calendarWidth = 360.dp
private const val LARGE_CALENDAR_TEXT = 1.25f
private const val DAYS_PER_WEEK = 7

// A DatePicker uses the UTC start of a date independently of the device zone.
private fun LocalDate.calendarMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.calendarDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

internal fun YearMonth.calendarWeeks(firstDay: DayOfWeek): List<List<LocalDate?>> {
    val offset = Math.floorMod(atDay(1).dayOfWeek.value - firstDay.value, DAYS_PER_WEEK)
    val end = lengthOfMonth() + offset
    val cells = end + Math.floorMod(-end, DAYS_PER_WEEK)
    return List(cells) { index ->
        if (index in
            offset until end
        ) {
            atDay(index - offset + 1)
        } else {
            null
        }
    }.chunked(DAYS_PER_WEEK)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactMonth(picker: DatePickerState) {
    val locale = LocalConfiguration.current.locales[0]
    val month = YearMonth.from(picker.displayedMonthMillis.calendarDate())
    val selected = picker.selectedDateMillis?.calendarDate()
    val weeks = remember(month, locale) { month.calendarWeeks(WeekFields.of(locale).firstDayOfWeek) }
    Column(Modifier.fillMaxWidth().padding(MaterialTheme.spacing.small).verticalScroll(rememberScrollState())) {
        MonthNavigation(month, picker.yearRange) { picker.displayedMonthMillis = it.atDay(1).calendarMillis() }
        weeks.forEach { week ->
            HorizontalDivider()
            CalendarWeek(
                days = week.map { date -> date?.let { CalendarDay(it, calendarDateLabel(it)) } },
                selected = selected,
                onSelect = { picker.selectedDateMillis = it.calendarMillis() },
            )
        }
    }
}

@Composable
private fun MonthNavigation(
    month: YearMonth,
    years: IntRange,
    select: (YearMonth) -> Unit,
) {
    val change: (String) -> Boolean = { text ->
        val target = YearMonth.parse(text)
        (target.year in years).also { allowed -> if (allowed) select(target) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MonthButton(month.minusMonths(1), years, R.string.previous_calendar_month, "‹", select)
        Box(Modifier.weight(1f)) {
            TemporalInput(
                value = month.toString(),
                onValueChange = { change(it) },
                label = { Text(stringResource(R.string.wheel_month)) },
                part = TemporalPart.MONTH,
                acceptText = change,
                yearRange = years,
            )
        }
        MonthButton(month.plusMonths(1), years, R.string.next_calendar_month, "›", select)
    }
}

@Composable
private fun MonthButton(
    month: YearMonth,
    years: IntRange,
    label: Int,
    arrow: String,
    select: (YearMonth) -> Unit,
) {
    val description = stringResource(label)
    IconButton(
        onClick = { select(month) },
        enabled = month.year in years,
        modifier = Modifier.semantics { contentDescription = description },
    ) { Text(arrow, Modifier.clearAndSetSemantics {}) }
}
