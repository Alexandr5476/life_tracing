@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.components.CategoryCheckbox
import com.alexandr5476.lifetracing.ui.components.DisclosureHeading
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.asCheckboxOptions
import com.alexandr5476.lifetracing.ui.components.selectionAction
import com.alexandr5476.lifetracing.ui.theme.spacing

/** The adapter keeps template and snapshot option identities typed, including locally renamed options. */
internal class CategoryOptions<T : Any, Id : Any>(
    val items: List<T>,
    val selected: Id?,
    val identity: (T) -> Id,
    val label: (T) -> String,
) {
    /** A previously published Clear must not unset a newer choice, or toggle the old choice back on. */
    fun selection(
        requested: T?,
        current: Id?,
        available: List<T>,
    ): Id? =
        when {
            selected != current || items != available -> current
            requested == null -> null
            requested in available -> identity(requested)
            else -> current
        }
}

internal class EditorOption<T : Any>(
    val label: String,
    val context: String,
    val selected: Boolean,
    val requested: T?,
)

@Composable
internal fun <T : Any, Id : Any> CategoryOptions<T, Id>.CategoryFields(
    context: String,
    editable: Boolean,
    choose: (T?) -> Unit,
    add: () -> Unit,
    content: @Composable (T, EditorOption<T>) -> Unit,
) {
    val preset = items.asCheckboxOptions(label)
    // Renaming ordinary options to Yes and No must never close the inputs under the user's cursor.
    var expanded by remember { mutableStateOf(preset == null) }
    if (preset != null) {
        CategoryCheckbox(
            label = stringResource(R.string.field_checkbox_default),
            checked = selected?.let { it == identity(preset.yes) },
            enabled = editable,
            modifier = editorFocusTarget(editorDescription(R.string.field_checkbox_default, context)),
        ) { checked ->
            if (editable) choose(if (checked) preset.yes else preset.no)
        }
        if (selected != null) {
            val clear = { if (editable) choose(null) }
            LifeTracingTextButton(
                onClick = clear,
                modifier =
                    editorFocusTarget(editorDescription(R.string.field_unanswered, context))
                        .selectionAction(editable, clear),
                enabled = editable,
            ) { Text(stringResource(R.string.field_unanswered)) }
        }
        DisclosureHeading(
            title = stringResource(R.string.field_category_options),
            expanded = expanded,
            modifier = editorFocusTarget(editorDescription(R.string.field_category_options, context)),
            enabled = editable,
        ) { expanded = !expanded }
        if (!expanded) return
    }
    items.forEachIndexed { ordinal, item ->
        val id = identity(item)
        key(id) {
            val title = label(item)
            val spoken = stringResource(R.string.activity_editor_option_context, context, ordinal + 1, title)
            val isDefault = selected == id
            content(item, EditorOption(title, spoken, isDefault, item.takeUnless { isDefault }))
        }
    }
    LifeTracingSecondaryButton(
        onClick = { if (editable) add() },
        modifier = editorFocusTarget(editorDescription(R.string.activity_editor_add_option, context)),
        enabled = editable,
    ) { Text(stringResource(R.string.activity_editor_add_option)) }
}

@Composable
internal fun <T : Any> CategoryOptionEditor(
    option: EditorOption<T>,
    editable: Boolean,
    rename: (String) -> Unit,
    remove: () -> Unit,
    select: (T?) -> Unit,
) {
    EditorInput(option.label, R.string.activity_editor_option, option.context, editable, onChange = rename)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        val label =
            if (option.selected) R.string.activity_editor_clear_default else R.string.activity_editor_make_default
        val change = { if (editable) select(option.requested) }
        LifeTracingChoiceButton(
            selected = option.selected,
            onClick = change,
            modifier =
                editorFocusTarget(editorDescription(label, option.context))
                    .selectionAction(editable, change)
                    .semantics { role = Role.Button },
            enabled = editable,
        ) { Text(stringResource(R.string.activity_editor_default)) }
        RemoveFieldAction(option.context, editable, remove)
    }
}
