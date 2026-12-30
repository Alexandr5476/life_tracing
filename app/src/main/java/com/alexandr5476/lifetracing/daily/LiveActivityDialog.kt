@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.LiveActivityTimingEdit
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.WallMonotonicAnchor
import com.alexandr5476.lifetracing.domain.editLiveTiming
import com.alexandr5476.lifetracing.history.MomentInput
import com.alexandr5476.lifetracing.history.RecordedMoment
import com.alexandr5476.lifetracing.history.pauseNote
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.live.ActivityClock
import com.alexandr5476.lifetracing.live.DisplayTime
import com.alexandr5476.lifetracing.ui.components.FeedbackLabel
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import java.time.Instant

/** Draft ownership follows the immutable input execution, not the label or the current session slot. */
private class LiveDraft(
    val original: ActiveActivityRuntime,
) {
    private val execution = original.execution
    var start by mutableStateOf(RecordedMoment(requireNotNull(execution.startedAt), execution.originalZoneId))
    val notes = mutableStateMapOf<ActivityExecutionPauseId, String>()
    val facts = ActivityFactsDraft(original.snapshot.shortComment, execution.values)
    val dirty get() =
        start.instant != execution.startedAt ||
            notes.isNotEmpty() ||
            facts.differsFrom(original.snapshot, execution.values)

    fun timing(): LiveActivityTimingEdit? {
        val selected = start.instant ?: return null
        val comments =
            execution.pauses.associate {
                it.id to pauseNote(notes[it.id] ?: it.comment.orEmpty(), it.comment)
            }
        return LiveActivityTimingEdit(selected, comments)
    }

    fun canSave(
        busy: Boolean,
        stale: Boolean,
        preview: ActiveActivityRuntime?,
    ): Boolean = !busy && !stale && facts.valid && preview != null

    fun preview(now: Instant): ActiveActivityRuntime? {
        val edit = timing() ?: return null
        return try {
            if (edit.startedAt == execution.startedAt) {
                original
            } else {
                original.copy(execution = execution.editLiveTiming(edit, original.snapshot, now))
            }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

@Composable
private fun LiveDraft.Content(
    stale: Boolean,
    busy: Boolean,
    displayTime: DisplayTime,
    preview: ActiveActivityRuntime?,
) {
    val tick = displayTime.now
    if (stale) {
        FeedbackLabel(stringResource(R.string.live_draft_stale), error = true)
    } else if (preview != null) {
        val clock =
            if (preview === original) {
                displayTime.forRuntime(original)
            } else {
                remember(preview) {
                    RuntimeDisplayBaseline.capture(preview, WallMonotonicAnchor(Instant.now(), tick), tick)
                }
            }
        clock?.let { ActivityClock(preview, it, tick) }
    }
    StartEditor(enabled = !busy && !stale, rejected = !stale && preview == null)
    facts.Inputs(original.snapshot, enabled = !busy, readOnly = stale) {
        original.execution.pauses.forEachIndexed { index, pause ->
            key(pause.id) {
                NoteInput(
                    notes[pause.id] ?: pause.comment.orEmpty(),
                    stringResource(R.string.pause_comment_label, index + 1),
                    !busy,
                    stale,
                ) { text ->
                    if (text == pause.comment.orEmpty()) notes.remove(pause.id) else notes[pause.id] = text
                }
            }
        }
    }
}

@Composable
private fun LiveDraft.StartEditor(
    enabled: Boolean,
    rejected: Boolean,
) {
    val label = stringResource(R.string.live_start_label, start.zone.id)
    MomentInput(start, label, "live-start", enabled) { text, offset ->
        if (enabled) start = if (offset == null) start.edited(text) else start.copy(offset = offset)
        enabled
    }
    val proposed = start.instant
    if (rejected && proposed != null) {
        val first = original.execution.pauses.firstOrNull()
        val order = proposed > Instant.now() || (first != null && proposed > first.startedAt)
        val message = if (order) R.string.live_start_invalid else R.string.live_pause_cutoff
        FeedbackLabel(stringResource(message), error = true)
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
    val preview = draft.preview(Instant.now())
    val enabled = draft.canSave(busy, stale, preview)
    if (stale && !draft.dirty) {
        LaunchedEffect(runtime) { onDismiss() }
        return
    }
    RecordDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = (current ?: runtime).snapshot.name,
        content = {
            draft.Content(stale, busy, displayTime, preview)
            if (onReplace != null && !stale) {
                LifeTracingTextButton(enabled = !busy, onClick = { current?.let(onReplace) }) {
                    Text(stringResource(R.string.live_replace))
                }
            }
            if (command.failed && !stale) {
                FeedbackLabel(stringResource(command.failureText), error = true)
            }
        },
        confirmButton = {
            LifeTracingTextButton(enabled = enabled, onClick = {
                val active = current?.takeIf { draft.facts.valid } ?: return@LifeTracingTextButton
                val note = pauseNote(draft.facts.comment, runtime.snapshot.shortComment)
                val fields = draft.facts.values.sortedBy { it.snapshotFieldId.value }
                val timing = draft.timing() ?: return@LifeTracingTextButton
                command.submit { save(active, note, fields, timing) }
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
