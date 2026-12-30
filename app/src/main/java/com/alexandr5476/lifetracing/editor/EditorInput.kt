@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.editor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.ui.components.LabeledCheckbox
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField

@Composable
internal fun editorDescription(
    operation: Int,
    context: String,
): String {
    val label = stringResource(operation)
    return if (context.isEmpty()) label else stringResource(R.string.activity_editor_control_context, label, context)
}

@Composable
@Suppress("LongParameterList") // Shared field value, accessible label and context, editing state and change handler.
internal fun EditorInput(
    value: String,
    label: Int,
    context: String,
    editable: Boolean,
    error: Int? = null,
    onChange: (String) -> Unit,
) = LifeTracingOutlinedTextField(
    value = value,
    onValueChange = { if (editable) onChange(it) },
    modifier = editorInputFocusTarget(editorDescription(label, context)).fillMaxWidth(),
    label = stringResource(label),
    enabled = editable,
    errorMessage = error?.let { stringResource(it) },
)

internal data class NumberEditorValues(
    val number: Long?,
    val precision: Int?,
    val defaultInput: EditorTextInput?,
    val precisionInput: EditorTextInput?,
    val unit: String?,
    val mainValue: Boolean,
)

internal class NumberEditorActions(
    val onUnit: (String) -> Unit,
    val onPrecision: (String) -> Unit,
    val onDefault: (String) -> Unit,
    val onMainValue: (Boolean) -> Unit,
)

@Composable
internal fun NumberEditorInputs(
    values: NumberEditorValues,
    context: String,
    editable: Boolean,
    actions: NumberEditorActions,
) {
    EditorInput(values.unit.orEmpty(), R.string.activity_editor_unit, context, editable, onChange = actions.onUnit)
    EditorInput(
        values.precisionInput?.text ?: values.precision?.toString().orEmpty(),
        R.string.activity_editor_precision,
        context,
        editable,
        R.string.activity_editor_precision_guidance.takeIf { values.precisionInput?.isValid == false },
        actions.onPrecision,
    )
    EditorInput(
        values.defaultInput?.text ?: formatLauncherNumber(values.number, values.precision),
        R.string.activity_editor_default,
        context,
        editable,
        R.string.activity_editor_number_invalid.takeIf { values.defaultInput?.isValid == false },
        actions.onDefault,
    )
    LabeledCheckbox(
        label = stringResource(R.string.activity_editor_main_value),
        checked = values.mainValue,
        modifier = editorFocusTarget(editorDescription(R.string.activity_editor_main_value, context)).fillMaxWidth(),
        enabled = editable,
    ) { checked -> if (editable) actions.onMainValue(checked) }
}
