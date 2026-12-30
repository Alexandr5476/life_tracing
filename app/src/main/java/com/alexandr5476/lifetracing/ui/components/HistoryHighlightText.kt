package com.alexandr5476.lifetracing.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.HistoryHighlight
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber

@Composable
internal fun HistoryHighlight.displayText(): String? =
    highlightText(
        name,
        when (val value = actual) {
            is ActivityHistoryActualValue.Category -> value.label
            is ActivityHistoryActualValue.Number -> formatLauncherNumber(value.scaledValue, displayPrecision)
            is ActivityHistoryActualValue.Text -> value.value
            ActivityHistoryActualValue.Missing -> null
        },
        unit,
    )

@Composable
internal fun highlightText(
    name: String,
    value: String?,
    unit: String?,
): String? {
    if (value.isNullOrBlank()) return null
    val result = listOfNotNull(value, unit?.takeIf(String::isNotBlank)).joinToString(" ")
    return stringResource(R.string.record_highlight, name, result)
}
