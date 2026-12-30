package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.constrainHeight
import com.alexandr5476.lifetracing.ui.describedByParent

@Composable
@Suppress("FunctionNaming", "LongParameterList")
fun LifeTracingOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    spokenLabel: String? = label,
    readOnly: Boolean = false,
    enabled: Boolean = true,
    errorMessage: String? = null,
    supportingText: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val invalid = errorMessage != null
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier =
            (if (label == null) modifier else modifier.reserveLabelSpace())
                .controlName(spokenLabel)
                .validationError(errorMessage)
                .revealNewError(invalid && enabled && !readOnly),
        label =
            label?.let {
                { Text(it, Modifier.publishLabelTop().describedByParent(!spokenLabel.isNullOrBlank())) }
            },
        keyboardOptions = keyboardOptions,
        readOnly = readOnly,
        enabled = enabled,
        isError = invalid,
        singleLine = singleLine,
        supportingText = errorMessage?.let { { FeedbackLabel(it, error = true) } } ?: supportingText,
        trailingIcon = trailingIcon,
        shape = MaterialTheme.shapes.small,
    )
}

/** Associate a message with each invalid control. Its field or group renders the message once. */
internal fun Modifier.validationError(message: String?): Modifier =
    if (message == null) this else semantics { this.error(message) }

/** Put a validation error next to its input. Keep this call in the composition while the input is valid. */
@Composable
@Suppress("FunctionNaming")
internal fun ValidationMessage(message: String?) {
    val target = Modifier.revealNewError(message != null)
    if (message != null) FeedbackLabel(message, target, error = true)
}

@Composable
private fun Modifier.revealNewError(invalid: Boolean): Modifier {
    val field = remember { BringIntoViewRequester() }
    val previous = remember { mutableStateOf(invalid) }
    // Only a newly shown error should move the viewport. Re-entering a lazy list must not pull it back.
    LaunchedEffect(invalid) {
        val reveal = invalid && !previous.value
        previous.value = invalid
        if (reveal) field.bringIntoView()
    }
    return bringIntoViewRequester(field)
}

// Material's floating label may wrap above its reserved one-line inset. Propagate its actual top
// through the decoration, so long names and large type get space in the same layout pass.
private val LabelTop = HorizontalAlignmentLine(::minOf)

private fun Modifier.publishLabelTop() =
    layout { measurable, constraints ->
        val label = measurable.measure(constraints)
        layout(label.width, label.height, mapOf(LabelTop to 0)) { label.placeRelative(0, 0) }
    }

private fun Modifier.reserveLabelSpace() =
    layout { measurable, constraints ->
        val field = measurable.measure(constraints)
        val top = field[LabelTop]
        val inset = if (top == AlignmentLine.Unspecified) 0 else (-top).coerceAtLeast(0)
        layout(field.width, constraints.constrainHeight(field.height + inset)) {
            field.placeRelative(0, inset)
        }
    }
