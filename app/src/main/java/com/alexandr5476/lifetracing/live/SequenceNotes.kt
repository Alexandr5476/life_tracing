@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.live

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordDialog

@Composable
internal fun ActiveSequenceRuntime.openPause(): SequenceInterval? =
    remember(execution.intervals) {
        execution.intervals.singleOrNull { it.endedAt == null && it.kind == SequenceIntervalKind.EXPLICIT_PAUSE }
    }

@Composable
internal fun ActivePauseNote(runtime: ActiveSequenceRuntime) {
    runtime
        .openPause()
        ?.comment
        ?.takeIf(
            String::isNotBlank,
        )?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
internal fun PauseNoteDialog(
    pause: SequenceInterval,
    state: ExpandedLiveSequenceState,
    save: (String?) -> Unit,
    dismiss: () -> Unit,
) {
    var note by rememberSaveable { mutableStateOf(pause.comment.orEmpty()) }
    val title = stringResource(R.string.live_pause_comment)
    val enabled = !state.commandInFlight
    RecordDialog(
        title = title,
        onDismissRequest = { if (enabled) dismiss() },
        confirmButton = {
            LifeTracingPrimaryButton(
                enabled = enabled,
                onClick = {
                    val value = note.trim().ifEmpty { null }
                    if (value == pause.comment) dismiss() else save(value)
                },
            ) { Text(stringResource(R.string.activity_editor_done)) }
        },
        dismissButton = {
            LifeTracingTextButton(
                enabled = enabled,
                onClick = dismiss,
            ) { Text(stringResource(R.string.launcher_cancel)) }
        },
    ) {
        LifeTracingOutlinedTextField(
            value = note,
            onValueChange = { note = it },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
            enabled = enabled,
        )
        state.commandFailure?.let { CommandFailure(it) }
    }
}
