@file:Suppress("FunctionNaming", "MatchingDeclarationName")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.clockPattern
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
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
    var selection by rememberPickerSelection(value, part, zone, minutePrecision, yearRange)
    val parsed =
        remember(value, part) {
            parseTemporalValue(value, part)
        }
    LifeTracingOutlinedButton(
        onClick = { selection = (parsed ?: LocalDateTime.now(zone)).withNano(0) },
        enabled = enabled,
        modifier = modifier.fillMaxWidth().calendarTextAction(enabled, optional, part, validation, acceptText),
    ) {
        TemporalContent(parsed, part, minutePrecision, label)
    }
    supportingText?.invoke()
    val chosen = selection ?: return
    if (enabled) {
        LifeTracingAlertDialog(
            onDismissRequest = { selection = null },
            title = label,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (part != TemporalPart.TIME) DateWheels(chosen, part, yearRange) { selection = it }
                    if (part == TemporalPart.MOMENT || part == TemporalPart.TIME) {
                        ClockWheels(chosen, minutePrecision) { selection = it }
                    }
                    if (optional) {
                        LifeTracingTextButton(onClick = {
                            selection = null
                            onValueChange("")
                        }) {
                            Text(stringResource(R.string.wheel_clear))
                        }
                    }
                }
            },
            confirmButton = {
                LifeTracingTextButton(onClick = {
                    // A confirmation with the same wall time must not reset the chosen UTC offset.
                    val next = selection ?: return@LifeTracingTextButton
                    selection = null
                    if (parsed?.withNano(0) != next) onValueChange(next.toInputText(part, minutePrecision))
                }) { Text(stringResource(R.string.activity_editor_done)) }
            },
        )
    }
}

/** Save the open picker and its pending value together. A newly loaded moment owns neither. */
@Composable
private fun rememberPickerSelection(
    value: String,
    part: TemporalPart,
    zone: ZoneId,
    minutePrecision: Boolean,
    yearRange: IntRange?,
): MutableState<LocalDateTime?> {
    val owner = listOf(value, part.name, zone.id, minutePrecision, yearRange?.toString().orEmpty())
    val saver =
        listSaver<MutableState<LocalDateTime?>, Any>(
            save = { state -> state.value?.let { owner + it }.orEmpty() },
            restore = { saved ->
                if (saved.dropLast(1) == owner) mutableStateOf(saved.lastOrNull() as? LocalDateTime) else null
            },
        )
    return rememberSaveable(owner, saver = saver) { mutableStateOf<LocalDateTime?>(null) }
}

@Composable
internal fun ReadOnlyMoment(
    time: TemporalAccessor,
    label: String,
) {
    LifeTracingReadOnlyOutline(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        TemporalContent(time, TemporalPart.MOMENT, false) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TemporalContent(
    time: TemporalAccessor?,
    part: TemporalPart,
    minutesOnly: Boolean,
    label: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
        ProvideTextStyle(MaterialTheme.typography.labelMedium) { label() }
        TemporalValue(time, part, minutesOnly)
    }
}

@Composable
internal fun TemporalValue(
    time: TemporalAccessor?,
    part: TemporalPart,
    minutesOnly: Boolean = false,
) {
    val locale = LocalConfiguration.current.locales[0]
    val style = MaterialTheme.typography.bodyLarge
    val display = time?.let { temporalFormatter(part, minutesOnly, locale).format(it) }
    if (display == null || part == TemporalPart.TIME || part == TemporalPart.YEAR) {
        Text(display ?: stringResource(R.string.pick_value), style = style)
    } else {
        CalendarText(display, temporalFormatter(part, minutesOnly, locale, abbreviated = true).format(time), style)
    }
}

internal fun temporalFormatter(
    part: TemporalPart,
    minutesOnly: Boolean,
    locale: Locale,
    abbreviated: Boolean = false,
): DateTimeFormatter {
    val date = if (abbreviated) "d MMM yyyy" else "d MMMM yyyy"
    val clock = clockPattern(seconds = !minutesOnly)
    val pattern =
        when (part) {
            TemporalPart.MOMENT -> "$date    $clock"
            TemporalPart.DATE -> date
            TemporalPart.TIME -> clock
            TemporalPart.MONTH -> if (abbreviated) "LLL yyyy" else "LLLL yyyy"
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
