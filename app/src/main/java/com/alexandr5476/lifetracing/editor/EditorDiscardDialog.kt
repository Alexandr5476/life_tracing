package com.alexandr5476.lifetracing.editor

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.components.ConfirmationReview
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import com.alexandr5476.lifetracing.ui.components.RecordDialogHeading
import com.alexandr5476.lifetracing.ui.components.TextActionStyle

@Composable
@Suppress("FunctionNaming")
internal fun EditorDiscardDialog(
    context: String,
    name: String?,
    admit: (() -> Unit) -> Unit,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val visible = LocalEditorVisible.current
    RecordDialog(
        title = {
            RecordDialogHeading(
                stringResource(R.string.editor_discard_title),
                editorDescription(R.string.editor_discard_title, context),
            )
        },
        onDismissRequest = { admit(onKeep) },
        confirmButton = {
            LifeTracingTextButton(onClick = { admit(onDiscard) }, style = TextActionStyle.DESTRUCTIVE) {
                Text(stringResource(R.string.editor_discard))
            }
        },
        dismissButton = {
            val window = LocalWindowInfo.current
            val inputMode = LocalInputModeManager.current.inputMode
            var pending by remember { mutableStateOf(true) }
            LaunchedEffect(window.isWindowFocused, inputMode, pending, visible) {
                if (window.isWindowFocused && pending && visible) {
                    withFrameNanos { }
                    admit { pending = !focus.requestFocus() }
                }
            }
            LifeTracingTextButton(onClick = { admit(onKeep) }, modifier = Modifier.focusRequester(focus)) {
                Text(stringResource(R.string.editor_continue))
            }
        },
    ) {
        val message = stringResource(R.string.editor_discard_message)
        if (name.isNullOrBlank()) {
            Text(message)
        } else {
            ConfirmationReview(name) { Text(message) }
        }
    }
}
