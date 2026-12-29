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
    isError: Boolean = false,
    supportingText: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val field = remember { BringIntoViewRequester() }
    val invalid = isError && supportingText != null && enabled && !readOnly
    val previous = remember { mutableStateOf(invalid) }
    // Only a newly shown error should move the viewport. Re-entering a lazy list must not pull it back.
    LaunchedEffect(invalid) {
        val reveal = invalid && !previous.value
        previous.value = invalid
        if (reveal) field.bringIntoView()
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier =
            (if (label == null) modifier else modifier.reserveLabelSpace())
                .controlName(spokenLabel)
                .bringIntoViewRequester(field),
        label =
            label?.let {
                { Text(it, Modifier.publishLabelTop().describedByParent(!spokenLabel.isNullOrBlank())) }
            },
        keyboardOptions = keyboardOptions,
        readOnly = readOnly,
        enabled = enabled,
        isError = isError,
        singleLine = singleLine,
        supportingText = supportingText,
        trailingIcon = trailingIcon,
        shape = MaterialTheme.shapes.small,
    )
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
