package com.alexandr5476.lifetracing.ui.components

import android.app.Dialog
import android.os.Build
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.theme.spacing

/** The control retains its name even when a scroll viewport clips the printed label. */
internal fun Modifier.controlName(label: String?): Modifier =
    if (label.isNullOrBlank()) this else semantics { contentDescription = label }

/** A retained selection action must request the value it described, even after the same button changes role. */
internal fun Modifier.selectionAction(
    enabled: Boolean,
    change: () -> Unit,
): Modifier =
    if (!enabled) {
        this
    } else {
        semantics {
            onClick {
                change()
                true
            }
        }
    }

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

/** Headings and other readable keyboard destinations need a visible focus state without a click action. */
@Composable
internal fun Modifier.readingFocus(enabled: Boolean = true): Modifier {
    val interactions = remember { MutableInteractionSource() }
    return indication(interactions, ripple()).focusable(enabled, interactions)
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

/** Keep neighbouring menu actions separate even when the user reduces the app's interface scale. */
@Composable
@Suppress("FunctionNaming")
internal fun LifeTracingMenuItem(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checked: Boolean? = null,
) {
    DropdownMenuItem(
        text = { Text(label) },
        modifier =
            modifier.heightIn(min = LocalMinimumInteractiveComponentSize.current).semantics {
                checked?.let { selected = it }
            },
        onClick = onClick,
        enabled = enabled,
        trailingIcon =
            if (checked == true) {
                { SelectionMark() }
            } else {
                null
            },
    )
}

private val maxDialogWidth = 560.dp

private val isOreo = Build.VERSION.SDK_INT <= Build.VERSION_CODES.O_MR1

/**
 * Oreo matches a retained window to its replacement by title. An empty title can change
 * between attachment and layout, leaving the retired dialog over the restored editor.
 * Use a stable app label without putting the user's data in the system window list.
 */
@Composable
internal fun dialogProperties(usePlatformDefaultWidth: Boolean = true): DialogProperties =
    DialogProperties(
        usePlatformDefaultWidth = usePlatformDefaultWidth,
        windowTitle = if (isOreo) stringResource(R.string.app_name) else "",
    )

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
        properties = dialogProperties(usePlatformDefaultWidth = false),
        modifier =
            Modifier
                .padding(
                    horizontal = MaterialTheme.spacing.large,
                ).widthIn(max = maxDialogWidth)
                .fillMaxWidth(),
        title = title?.let { header -> { present { DialogHeading(content = header) } } },
        text = { present { text() } },
        confirmButton = { present { confirmButton() } },
        dismissButton = dismissButton?.let { cancel -> { present { cancel() } } },
    )
}

/**
 * On Oreo a relaunch before the next frame can retain the closing window as the input target.
 * Finish that window in the accepted click. Rejected input must keep the editor and its focus.
 */
@Composable
internal fun closingDialogAction(tryClose: () -> Boolean): () -> Unit {
    val dialog =
        if (isOreo) {
            (LocalView.current.parent as? DialogWindowProvider)?.window?.callback as? Dialog
        } else {
            null
        }
    return { if (tryClose()) dialog?.dismiss() }
}
