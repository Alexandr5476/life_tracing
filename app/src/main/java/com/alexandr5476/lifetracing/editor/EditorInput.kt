@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.editor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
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
    label = { Text(stringResource(label)) },
    enabled = editable,
    isError = error != null,
    supportingText = error?.let { { Text(stringResource(it)) } },
)

internal data class NumberEditorValues(
    val number: Long?,
    val precision: Int?,
    val defaultInput: EditorTextInput?,
    val precisionInput: EditorTextInput?,
)

@Composable
internal fun NumberEditorInputs(
    values: NumberEditorValues,
    context: String,
    editable: Boolean,
    onPrecision: (String) -> Unit,
    onDefault: (String) -> Unit,
) {
    EditorInput(
        values.precisionInput?.text ?: values.precision?.toString().orEmpty(),
        R.string.activity_editor_precision,
        context,
        editable,
        R.string.activity_editor_precision_guidance.takeIf { values.precisionInput?.isValid == false },
        onPrecision,
    )
    EditorInput(
        values.defaultInput?.text ?: formatLauncherNumber(values.number, values.precision),
        R.string.activity_editor_default,
        context,
        editable,
        R.string.activity_editor_number_invalid.takeIf { values.defaultInput?.isValid == false },
        onDefault,
    )
}
