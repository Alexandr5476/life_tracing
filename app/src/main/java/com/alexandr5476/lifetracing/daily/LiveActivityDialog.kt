@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.live.ActivityClock
import com.alexandr5476.lifetracing.live.DisplayTime
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordDialog

/** Draft ownership follows the immutable input execution, not the label or the current session slot. */
private class LiveDraft(
    val original: ActiveActivityRuntime,
) {
    val pause = original.execution.pauses.singleOrNull { it.endedAt == null }
    var pauseComment by mutableStateOf(pause?.comment.orEmpty())
    val facts = ActivityFactsDraft(original.snapshot.shortComment, original.execution.values)
    val dirty get() =
        pauseComment != pause?.comment.orEmpty() || facts.differsFrom(original.snapshot, original.execution.values)
}

@Composable
private fun LiveDraft.Content(
    stale: Boolean,
    busy: Boolean,
    displayTime: DisplayTime,
) {
    if (stale) {
        Text(
            stringResource(R.string.live_draft_stale),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
    } else {
        displayTime.forRuntime(original)?.let { clock -> ActivityClock(original, clock, displayTime.now) }
    }
    facts.Inputs(original.snapshot, enabled = !busy, readOnly = stale)
    if (pause != null) {
        NoteInput(pauseComment, stringResource(R.string.live_pause_comment), !busy, stale) { pauseComment = it }
    }
}

internal class LiveEditorTarget(
    val opened: ActiveActivityRuntime,
    latest: ActiveActivityRuntime?,
) {
    val current = latest?.takeIf { it.execution == opened.execution }
}

@Composable
internal fun LiveActivityDialog(
    target: LiveEditorTarget,
    save: SaveLiveDetails,
    onReplace: ((ActiveActivityRuntime) -> Unit)?,
    onDismiss: () -> Unit,
    displayTime: DisplayTime,
) {
    val runtime = target.opened
    val draft = retain(runtime.execution) { LiveDraft(runtime) }
    val command = rememberRecordSubmission(R.string.live_edit_failed, onDismiss)
    val busy = command.saving
    val current by rememberUpdatedState(target.current)
    val stale = current == null && !busy
    if (stale && !draft.dirty) {
        LaunchedEffect(runtime) { onDismiss() }
        return
    }
    RecordDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = (current ?: runtime).snapshot.name,
        content = {
            draft.Content(stale, busy, displayTime)
            if (onReplace != null && !stale) {
                LifeTracingTextButton(enabled = !busy, onClick = { current?.let(onReplace) }) {
                    Text(stringResource(R.string.live_replace))
                }
            }
            if (command.failed &&
                !stale
            ) {
                Text(stringResource(command.failureText), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            LifeTracingTextButton(enabled = !busy && !stale && draft.facts.valid, onClick = {
                val active = current?.takeIf { draft.facts.valid } ?: return@LifeTracingTextButton
                val note =
                    draft.facts.comment
                        .trim()
                        .ifEmpty { null }
                val fields = draft.facts.values.sortedBy { it.snapshotFieldId.value }
                val pauseNote = draft.pauseComment.trim().ifEmpty { null }
                command.submit { save(active, note, fields, pauseNote) }
            }) { Text(stringResource(R.string.activity_editor_done)) }
        },
        dismissButton = {
            LifeTracingTextButton(
                onClick = onDismiss,
                enabled = !busy,
            ) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
internal fun LiveFieldSummary(runtime: ActiveActivityRuntime) {
    val actual = remember(runtime.execution.values) { runtime.execution.values.associateBy { it.snapshotFieldId } }
    runtime.snapshot.fields.sortedBy { it.position }.forEach { field ->
        val value =
            when (val stored = actual[field.id]) {
                is NumberExecutionValue ->
                    listOfNotNull(
                        formatLauncherNumber(stored.scaledValue, field.displayPrecision),
                        field.unit,
                    ).joinToString(" ")
                is CategoryExecutionValue -> field.optionLabel(stored)
                is TextExecutionValue -> stored.value
                null -> return@forEach
            }
        Text(
            (field.localNameOverride ?: field.nameAtCreation) + " · " + value,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
