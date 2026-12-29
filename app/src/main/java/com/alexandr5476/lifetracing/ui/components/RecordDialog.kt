@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.ui.theme.spacing

/** A user-supplied title can be taller than the window. Scroll it with the facts, keeping actions reachable. */
@Composable
internal fun RecordDialog(
    title: String,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = RecordDialog(
    title = { RecordDialogHeading(title) },
    onDismissRequest = onDismissRequest,
    confirmButton = confirmButton,
    dismissButton = dismissButton,
    content = content,
)

@Composable
internal fun RecordDialogHeading(
    title: String,
    titleDescription: String? = null,
) {
    // Opening the dialog must not focus the comment and let the IME pan the title and facts off screen.
    DialogHeading(
        Modifier.readingFocus().semantics {
            if (titleDescription != null) contentDescription = titleDescription
        },
        title = title,
    ) { Text(title, color = MaterialTheme.colorScheme.onSurface) }
}

@Composable
internal fun RecordDialog(
    title: @Composable () -> Unit,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    LifeTracingAlertDialog(
        onDismissRequest = onDismissRequest,
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            ) {
                title()
                content()
            }
        },
        confirmButton = confirmButton,
        dismissButton = dismissButton,
    )
}

/** The object stays distinct from the decision heading and consequences, even when text wraps. */
@Composable
internal fun ConfirmationReview(
    subject: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    consequences: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium)) {
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            Text(subject, style = MaterialTheme.typography.titleMedium)
            detail?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) { consequences() }
    }
}
