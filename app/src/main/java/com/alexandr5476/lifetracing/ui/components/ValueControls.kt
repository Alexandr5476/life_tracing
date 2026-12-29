@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOption
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.ui.describedByParent

@Composable
internal fun ActivitySnapshotField.caption(): String {
    val name = listOfNotNull(localNameOverride ?: nameAtCreation, unit).joinToString(" ")
    return if (isMainValue) stringResource(R.string.field_main_value, name) else name
}

internal fun ActivitySnapshotCategoryOption.caption(): String = localLabelOverride ?: labelAtCreation

/** Presence is independent of the rendered text (zero, empty text and incomplete numbers can be cleared). */
internal fun clearValueIcon(
    present: Boolean,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    clear: () -> Unit,
): (@Composable () -> Unit)? =
    if (present) {
        { ClearValueButton(label, enabled, modifier, clear) }
    } else {
        null
    }

@Composable
private fun ClearValueButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier,
    clear: () -> Unit,
) {
    LifeTracingIconButton(onClick = clear, enabled = enabled, modifier = modifier) {
        Icon(painterResource(R.drawable.ic_clear_value), stringResource(R.string.field_clear, label))
    }
}

@Composable
private fun SnapshotCategory(
    field: ActivitySnapshotField,
    optionId: ActivitySnapshotCategoryOptionId?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    choose: (ActivitySnapshotCategoryOptionId?) -> Unit,
) {
    val label = field.caption()
    val options = remember(field) { field.categoryOptions.sortedBy { it.position } }
    val checkbox = options.asCheckboxOptions { it.caption() }
    if (checkbox != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryCheckbox(
                label,
                optionId?.let { it == checkbox.yes.id },
                enabled,
                Modifier.weight(1f, false).then(modifier),
            ) {
                choose(if (it) checkbox.yes.id else checkbox.no.id)
            }
            if (optionId != null) ClearValueButton(label, enabled, Modifier) { choose(null) }
        }
        return
    }
    val answer = options.singleOrNull { it.id == optionId }?.caption() ?: stringResource(R.string.field_missing)
    val caption = stringResource(R.string.field_value, label, answer)
    var open by remember(field.id, enabled) { mutableStateOf(false) }
    Box {
        LifeTracingSecondaryButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = modifier.semantics { contentDescription = caption },
        ) { Text(caption, Modifier.describedByParent()) }
        LifeTracingDropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            val select: (ActivitySnapshotCategoryOptionId?) -> Unit = {
                open = false
                choose(it)
            }
            CategoryChoice(
                label,
                stringResource(R.string.manual_history_set_missing),
                optionId == null,
            ) {
                select(null)
            }
            options.forEach { option ->
                CategoryChoice(label, option.caption(), option.id == optionId) { select(option.id) }
            }
        }
    }
}

@Composable
private fun CategoryChoice(
    field: String,
    choice: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    choose: () -> Unit,
) {
    val description = stringResource(R.string.field_value, field, choice)
    LifeTracingMenuItem(
        label = choice,
        modifier = modifier.semantics { contentDescription = description },
        checked = checked,
        onClick = choose,
    )
}

internal fun fieldKeyboard(number: Boolean): KeyboardOptions =
    if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default

/** Raw numbers are kept separately: a partially entered value must remain editable even if parsing failed. */
internal data class SnapshotInput(
    val field: ActivitySnapshotField,
    val value: ActivityExecutionFieldValue?,
    val numberText: String?,
    val invalid: Boolean,
) {
    val number get() = field.type == CustomFieldType.NUMBER
    val text get() = if (number) numberText.orEmpty() else (value as? TextExecutionValue)?.value.orEmpty()
}

internal class FieldEdits(
    val enabled: Boolean,
    val input: (String) -> Unit,
    val choose: (ActivitySnapshotCategoryOptionId) -> Unit,
    val clear: () -> Unit,
)

@Composable
internal fun SnapshotValueEditor(
    input: SnapshotInput,
    edits: FieldEdits,
    modifier: Modifier = Modifier,
    clearModifier: Modifier = Modifier,
    labelDescription: String? = null,
) {
    if (input.field.type == CustomFieldType.CATEGORY) {
        SnapshotCategory(input.field, (input.value as? CategoryExecutionValue)?.optionId, edits.enabled, modifier) {
            if (it == null) edits.clear() else edits.choose(it)
        }
        return
    }
    val name = input.field.caption()
    LifeTracingOutlinedTextField(
        value = input.text,
        onValueChange = edits.input,
        modifier = modifier.fillMaxWidth(),
        label = {
            Text(
                name,
                Modifier.semantics {
                    if (labelDescription !=
                        null
                    ) {
                        contentDescription = labelDescription
                    }
                },
            )
        },
        isError = input.invalid,
        supportingText =
            if (input.invalid) {
                { Text(stringResource(R.string.launcher_invalid_number)) }
            } else {
                null
            },
        enabled = edits.enabled,
        singleLine = input.number,
        keyboardOptions = fieldKeyboard(input.number),
        trailingIcon =
            clearValueIcon(
                input.value != null || input.text.isNotEmpty(),
                name,
                edits.enabled,
                clearModifier,
                edits.clear,
            ),
    )
}
