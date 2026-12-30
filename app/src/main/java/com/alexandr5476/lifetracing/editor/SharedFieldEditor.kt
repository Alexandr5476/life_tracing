@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.ui.DisplayValue
import com.alexandr5476.lifetracing.ui.components.AdaptiveActionRow
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.SectionHeading
import com.alexandr5476.lifetracing.ui.theme.spacing

@StringRes
private fun fieldTypeLabel(type: CustomFieldType) =
    when (type) {
        CustomFieldType.NUMBER -> R.string.activity_editor_number
        CustomFieldType.CATEGORY -> R.string.activity_editor_category
        CustomFieldType.TEXT -> R.string.activity_editor_text
    }

/** The name is already in the input. Native actions must still distinguish namesakes and repeated steps. */
@Composable
internal fun fieldLabel(
    position: Int,
    type: CustomFieldType,
    name: String,
    step: String = "",
): DisplayValue {
    val kind = stringResource(fieldTypeLabel(type))
    val title = stringResource(R.string.activity_editor_field_ordinal, kind, position)
    val context = stringResource(R.string.activity_editor_field_context, kind, position, name)
    return DisplayValue(
        title,
        if (step.isEmpty()) context else stringResource(R.string.activity_editor_control_context, context, step),
    )
}

@Composable
internal fun FieldSection(
    @StringRes title: Int = R.string.activity_editor_fields,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        SectionHeading(stringResource(title))
        content()
    }
}

@Composable
internal fun FieldGroup(
    label: DisplayValue,
    editable: Boolean,
    remove: () -> Unit,
    content: @Composable () -> Unit,
) {
    RecordList {
        AdaptiveActionRow(
            label = { SectionHeading(label.visible, Modifier.semantics { contentDescription = label.spoken }) },
        ) {
            RemoveFieldAction(label.spoken, editable, remove)
        }
        content()
    }
}

@Composable
internal fun RemoveFieldAction(
    context: String,
    editable: Boolean,
    remove: () -> Unit,
) {
    LifeTracingTextButton(
        onClick = { if (editable) remove() },
        modifier = editorFocusTarget(editorDescription(R.string.activity_editor_remove, context)),
        enabled = editable,
    ) { Text(stringResource(R.string.activity_editor_remove)) }
}

@Composable
internal fun FieldTypeChoices(
    current: CustomFieldType,
    context: String,
    editable: Boolean,
    change: (CustomFieldType) -> Unit,
) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        CustomFieldType.entries.forEach { type ->
            val label = stringResource(fieldTypeLabel(type))
            val description = stringResource(R.string.activity_editor_change_type_context, label, context)
            LifeTracingChoiceButton(
                selected = current == type,
                onClick = { if (editable) change(type) },
                modifier = editorFocusTarget(description),
                enabled = editable,
            ) { Text(label) }
        }
    }
}

@Composable
internal fun AddFieldActions(
    editable: Boolean,
    step: String = "",
    checkbox: (String, String) -> Unit,
    add: (CustomFieldType) -> Unit,
) {
    val yes = stringResource(R.string.field_yes)
    val no = stringResource(R.string.field_no)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        @Composable
        fun Add(
            @StringRes labelId: Int,
            action: () -> Unit,
        ) {
            val label = stringResource(labelId)
            val context = stringResource(R.string.activity_editor_add_field_context, label)
            val description =
                if (step.isEmpty()) context else stringResource(R.string.activity_editor_control_context, context, step)
            LifeTracingSecondaryButton(
                onClick = { if (editable) action() },
                modifier = editorFocusTarget(description),
                enabled = editable,
            ) { Text(label) }
        }
        Add(R.string.field_checkbox) { checkbox(yes, no) }
        CustomFieldType.entries.forEach { type -> Add(fieldTypeLabel(type)) { add(type) } }
    }
}
