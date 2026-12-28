package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.alexandr5476.lifetracing.ui.theme.spacing

/** Reserves native Material target space even when app interface density is reduced. */
@Composable
@Suppress("FunctionNaming", "MagicNumber")
internal fun LifeTracingAccessibleTargets(content: @Composable () -> Unit) {
    val systemDensity = LocalContext.current.resources.displayMetrics.density
    val minimumTarget = with(LocalDensity.current) { (48 * systemDensity).toDp() }.coerceAtLeast(48.dp)
    val parentConfiguration = LocalViewConfiguration.current
    val targetConfiguration =
        remember(parentConfiguration, minimumTarget) {
            object : ViewConfiguration by parentConfiguration {
                override val minimumTouchTargetSize =
                    DpSize(
                        parentConfiguration.minimumTouchTargetSize.width.coerceAtLeast(minimumTarget),
                        parentConfiguration.minimumTouchTargetSize.height.coerceAtLeast(minimumTarget),
                    )
            }
        }
    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize provides
            maxOf(
                targetConfiguration.minimumTouchTargetSize.width,
                targetConfiguration.minimumTouchTargetSize.height,
            ),
        LocalViewConfiguration provides targetConfiguration,
        content = content,
    )
}

/** Retain the screen's language, scale and touch targets while leaving the new window its own focus owner. */
@Composable
internal fun dialogPresentation(): @Composable (@Composable () -> Unit) -> Unit {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    return { content ->
        CompositionLocalProvider(
            LocalContext provides context,
            LocalConfiguration provides configuration,
            LocalDensity provides density,
        ) {
            LifeTracingAccessibleTargets(content)
        }
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun LifeTracingDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val present = dialogPresentation()
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        present { content() }
    }
}

private val maxDialogWidth = 560.dp

/** Use the available width on compact windows and the Material dialog limit on wider screens. */
@Composable
@Suppress("FunctionNaming")
internal fun LifeTracingAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    text: @Composable () -> Unit,
    title: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val present = dialogPresentation()
    AlertDialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier =
            Modifier
                .padding(
                    horizontal = MaterialTheme.spacing.large,
                ).widthIn(max = maxDialogWidth)
                .fillMaxWidth(),
        title =
            title?.let { heading ->
                { present { ProvideTextStyle(MaterialTheme.typography.titleLarge) { heading() } } }
            },
        text = { present { text() } },
        confirmButton = { present { confirmButton() } },
        dismissButton = dismissButton?.let { cancel -> { present { cancel() } } },
    )
}
