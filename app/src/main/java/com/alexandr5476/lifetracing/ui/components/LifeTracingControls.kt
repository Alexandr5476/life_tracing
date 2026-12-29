package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R

private val actionShape @Composable get() = MaterialTheme.shapes.small

@Composable
@Suppress("FunctionNaming")
fun LifeTracingPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    FilledAction(true, onClick, modifier, enabled, content = content)
}

@Composable
@Suppress("FunctionNaming")
fun LifeTracingSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    FilledAction(false, onClick, modifier, enabled, content = content)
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
    val target =
        modifier.semantics {
            this.selected = selected
            role = Role.RadioButton
        }
    FilledAction(selected, onClick, target, enabled, choicePadding) {
        if (selected) {
            SelectionMark(Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        }
        content()
    }
}

private val choicePadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)

@Composable
@Suppress("FunctionNaming", "LongParameterList") // One Material surface with role-specific color and padding.
private fun FilledAction(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    padding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = actionShape,
        contentPadding = padding,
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
@Suppress("FunctionNaming")
internal fun AddIconButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    LifeTracingIconButton(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = label },
        enabled = enabled,
        filled = filled,
    ) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = null)
    }
}

internal val textActionPadding get() = ButtonDefaults.TextButtonContentPadding

internal enum class TextActionStyle { DEFAULT, DESTRUCTIVE, PERIOD }

@Composable
@Suppress("FunctionNaming")
internal fun LifeTracingTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: TextActionStyle = TextActionStyle.DEFAULT,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        contentPadding =
            if (style == TextActionStyle.PERIOD) {
                // A date is already separated from both arrows by their full touch targets.
                PaddingValues(vertical = textActionPadding.calculateTopPadding())
            } else {
                textActionPadding
            },
        modifier = modifier,
        enabled = enabled,
        shape = actionShape,
        colors =
            ButtonDefaults.textButtonColors(
                contentColor = if (style == TextActionStyle.DESTRUCTIVE) scheme.error else scheme.primary,
            ),
        content = content,
    )
}

/** Same outline and content insets as the action, with no click, focus or disabled semantics. */
@Composable
@Suppress("FunctionNaming")
internal fun LifeTracingReadOnlyOutline(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        modifier = modifier.minimumInteractiveComponentSize(),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = actionShape,
        border = ButtonDefaults.outlinedButtonBorder(enabled = true),
    ) {
        Row(
            Modifier
                .defaultMinSize(ButtonDefaults.MinWidth, ButtonDefaults.MinHeight)
                .padding(ButtonDefaults.ContentPadding),
            content = content,
        )
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun LifeTracingOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = actionShape,
        content = content,
    )
}

@Composable
@Suppress("FunctionNaming")
internal fun LifeTracingIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (filled) {
        FilledIconButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
    } else {
        IconButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
    }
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
        color = LocalContentColor.current,
        trackColor = LocalContentColor.current.copy(alpha = 0.24f),
        strokeCap = StrokeCap.Butt,
    )
}
