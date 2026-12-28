package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp

@Composable
@Suppress("FunctionNaming")
fun LifeTracingPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        content = content,
    )
}

@Composable
@Suppress("FunctionNaming")
fun LifeTracingSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.primary,
            ),
        content = content,
    )
}

/** Keeps the pressed/focused surface alive when only its selected appearance changes. */
@Composable
@Suppress("FunctionNaming")
fun LifeTracingChoiceButton(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        colors =
            if (selected) {
                ButtonDefaults.buttonColors()
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.primary,
                )
            },
        content = content,
    )
}

@Composable
@Suppress("FunctionNaming", "LongParameterList")
fun LifeTracingOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    readOnly: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (label == null) modifier else modifier.reserveLabelSpace(),
        label = label?.let { content -> { Box(Modifier.publishLabelTop()) { content() } } },
        keyboardOptions = keyboardOptions,
        readOnly = readOnly,
        enabled = enabled,
        isError = isError,
        singleLine = singleLine,
        supportingText = supportingText,
        shape = MaterialTheme.shapes.small,
    )
}

@Composable
@Suppress("FunctionNaming")
fun LifeTracingLinearProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    LinearProgressIndicator(
        progress = progress,
        modifier = modifier.height(4.dp),
        strokeCap = StrokeCap.Butt,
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
