package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R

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
    onChecked: (Boolean) -> Unit,
) {
    val state =
        when (checked) {
            true -> ToggleableState.On
            false -> ToggleableState.Off
            null -> ToggleableState.Indeterminate
        }
    val answer =
        stringResource(
            when (checked) {
                true -> R.string.field_yes
                false -> R.string.field_no
                null -> R.string.field_unanswered
            },
        )
    Row(
        modifier =
            Modifier
                .triStateToggleable(
                    state,
                    enabled,
                    Role.Checkbox,
                ) { onChecked(checked != true) }
                .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TriStateCheckbox(state, onClick = null, enabled = enabled)
        Text("$label · $answer")
    }
}
