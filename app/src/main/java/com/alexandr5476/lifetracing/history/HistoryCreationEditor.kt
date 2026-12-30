@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.history

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.RetainedEffect
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorController
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorTarget
import com.alexandr5476.lifetracing.editor.EmbeddedActivityEditor
import com.alexandr5476.lifetracing.editor.SaveToLibrarySwitch
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.time.Instant

/** Only the enclosing history command can create a library entry. */
internal class HistoryCreationEditor {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var saveToLibrary by mutableStateOf(true)
    private val editor =
        ActivityTemplateEditorController(
            scope,
            ActivityTemplateEditorTarget.New,
            { null },
            { _, _, _ -> error("Submitted as a draft") },
            { _, _, _, _ -> error("Submitted as a draft") },
            Instant::now,
        )

    @Composable
    fun Form() {
        val state by editor.state.collectAsState()
        SaveToLibrarySwitch(saveToLibrary, true) { saveToLibrary = it }
        EmbeddedActivityEditor(state, editor, true) { Modifier }
    }

    @Composable
    fun Done(accept: (ActivityTemplateDraft, Boolean) -> Unit) {
        val state by editor.state.collectAsState()
        LifeTracingTextButton(
            enabled = state.canUseDraft,
            onClick = { editor.submit { accept(it, saveToLibrary) } },
        ) { Text(stringResource(R.string.activity_editor_done)) }
    }

    fun close() {
        editor.close()
        scope.cancel()
    }
}

@Composable
internal fun CreateManualActivity(
    enabled: Boolean,
    collapse: () -> Unit,
) {
    val owner = LocalManualEntryAdmission.current
    var creating by rememberSaveable { mutableStateOf(false) }
    LifeTracingTextButton(
        enabled = enabled,
        onClick = owner.back { creating = true },
        modifier = Modifier.testTag("manual-history-new"),
    ) { Text(stringResource(R.string.group_create_activity)) }
    if (!creating) return
    val editor = retain { HistoryCreationEditor() }
    RetainedEffect(editor) { onRetire { editor.close() } }
    val dismiss = { creating = false }
    RecordDialog(
        title = stringResource(R.string.library_new_activity),
        onDismissRequest = dismiss,
        confirmButton = {
            editor.Done { draft, save ->
                if (creating && enabled && owner.canFocus()) {
                    creating = false
                    collapse()
                    owner.action(ManualActivityEntryAction.Create(draft, save))()
                }
            }
        },
        dismissButton = {
            LifeTracingTextButton(onClick = dismiss) { Text(stringResource(R.string.manual_history_cancel)) }
        },
    ) { editor.Form() }
}
