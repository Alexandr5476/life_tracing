package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.theme.spacing

internal data class CheckboxOptions<T>(
    val yes: T,
    val no: T,
)

// A presentation preset over ordinary category data, including categories created in the other app language.
internal fun <T> List<T>.asCheckboxOptions(label: (T) -> String): CheckboxOptions<T>? {
    if (size != 2) return null
    val yes = singleOrNull { label(it) in setOf("Yes", "Да") }
    val no = singleOrNull { label(it) in setOf("No", "Нет") }
    return if (yes != null && no != null) CheckboxOptions(yes, no) else null
}

@Composable
@Suppress("FunctionNaming")
internal fun CategoryCheckbox(
    label: String,
    checked: Boolean?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onChecked: (Boolean) -> Unit,
) {
    val answer =
        stringResource(
            when (checked) {
                true -> R.string.field_yes
                false -> R.string.field_no
                null -> R.string.field_unanswered
            },
        )
    LabeledCheckbox("$label · $answer", checked, enabled, modifier, onChecked)
}

/** Share one focus, action and touch target between the label and its indicator. */
@Composable
@Suppress("FunctionNaming")
internal fun LabeledCheckbox(
    label: String,
    checked: Boolean?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    val state =
        when (checked) {
            true -> ToggleableState.On
            false -> ToggleableState.Off
            null -> ToggleableState.Indeterminate
        }
    // A retained accessibility action requests the value that was presented when it was obtained.
    val change = { onCheckedChange(checked != true) }
    val minimum = LocalMinimumInteractiveComponentSize.current
    Row(
        modifier
            .sizeIn(minWidth = minimum, minHeight = minimum)
            .semantics {
                if (enabled) {
                    onClick {
                        change()
                        true
                    }
                }
            }.triStateToggleable(state, enabled, Role.Checkbox, onClick = change)
            .padding(MaterialTheme.spacing.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        TriStateCheckbox(state, onClick = null, enabled = enabled)
        Text(label)
    }
}
