@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.ui.describedByParent
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun calendarDateLabel(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale, date) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(date)
    }
}

/** Shorten only a date that would wrap. Preserve its full reading alongside the field label. */
@Composable
internal fun CalendarText(
    full: String,
    compact: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints {
        val measurer = rememberTextMeasurer()
        val regular = measurer.measure(full, style, softWrap = false)
        val available = constraints.maxWidth
        val abbreviate =
            regular.size.width > available &&
                (
                    regular.multiParagraph.intrinsics.minIntrinsicWidth > available ||
                        measurer.measure(compact, style, softWrap = false).size.width <= available
                )
        Text(
            if (abbreviate) compact else full,
            if (abbreviate) modifier.semantics { text = AnnotatedString(full) } else modifier,
            style = style,
        )
    }
}

internal data class CalendarDay(
    val date: LocalDate,
    val description: String,
    val marked: Boolean = false,
)

@Composable
internal fun CalendarWeek(
    days: List<CalendarDay?>,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    target: @Composable (LocalDate) -> Modifier = { Modifier },
) {
    val locale = LocalConfiguration.current.locales[0]
    val weekday = remember(locale) { DateTimeFormatter.ofPattern("EE", locale) }
    val minimum = calendarDayWidth(days.filterNotNull(), weekday)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val capacity = (maxWidth / minimum).toInt().coerceAtLeast(1)
        val count = days.size.coerceAtLeast(1)
        // Balance a wrapped week while keeping every day independently actionable.
        val lines = (count + capacity - 1) / capacity
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            maxItemsInEachRow = (count + lines - 1) / lines,
        ) {
            days.forEachIndexed { index, day ->
                key(day?.date ?: index) {
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        CalendarDayButton(
                            day,
                            day.date.format(weekday),
                            day.date == selected,
                            target(day.date).weight(1f),
                        ) { onSelect(day.date) }
                    }
                }
            }
        }
    }
}

@Composable
private fun calendarDayWidth(
    days: List<CalendarDay>,
    weekday: DateTimeFormatter,
): androidx.compose.ui.unit.Dp {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall
    val dayStyle = MaterialTheme.typography.titleMedium
    val width =
        remember(days, weekday, measurer, density, labelStyle, dayStyle) {
            val pixels =
                days.maxOfOrNull {
                    maxOf(
                        measurer.measure(it.date.format(weekday), style = labelStyle).size.width,
                        measurer.measure(it.date.dayOfMonth.toString(), style = dayStyle).size.width,
                    )
                } ?: 0
            with(density) { pixels.toDp() } + 4.dp
        }
    return maxOf(width, LocalMinimumInteractiveComponentSize.current)
}

@Composable
private fun CalendarDayButton(
    day: CalendarDay,
    weekday: String,
    active: Boolean,
    modifier: Modifier,
    select: () -> Unit,
) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(active, role = Role.Button, onClick = select)
            .semantics { contentDescription = day.description }
            .heightIn(min = maxOf(60.dp, LocalMinimumInteractiveComponentSize.current))
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(weekday, Modifier.describedByParent(), style = MaterialTheme.typography.labelSmall)
        Text(day.date.dayOfMonth.toString(), Modifier.describedByParent(), style = MaterialTheme.typography.titleMedium)
        if (day.marked) {
            // The calendar's spoken date already includes the plan count.
            Text("•", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelSmall)
        }
    }
}
