package com.alexandr5476.lifetracing.history
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal typealias SequenceCommentWriter = suspend (SequenceOccurrenceId?, String) -> Unit

internal val LocalSequenceCommentEditor = staticCompositionLocalOf<SequenceCommentWriter?> { null }

@Composable
@Suppress("FunctionNaming")
internal fun SequenceComment(
    occurrence: SequenceOccurrenceId?,
    current: String?,
) {
    val available = LocalSequenceCommentEditor.current
    var writer by remember { mutableStateOf<SequenceCommentWriter?>(null) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (available == null) {
        current?.let { Text(it) }
    } else {
        TextButton(onClick = {
            draft = current.orEmpty()
            failed = false
            writer = available
        }) {
            Text(current ?: stringResource(R.string.live_comment))
        }
    }
    writer?.let { save ->
        AlertDialog(
            onDismissRequest = { if (!busy) writer = null },
            title = { Text(stringResource(R.string.live_comment)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    OutlinedTextField(draft, { draft = it }, enabled = !busy)
                    if (failed) Text(stringResource(R.string.history_correction_failure))
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            save(occurrence, draft)
                            writer = null
                        } catch (
                            cancel: CancellationException,
                        ) {
                            throw cancel
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.activity_editor_done)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { writer = null },
                    enabled = !busy,
                ) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}
