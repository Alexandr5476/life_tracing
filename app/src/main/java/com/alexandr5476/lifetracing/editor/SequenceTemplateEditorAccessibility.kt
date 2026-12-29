@file:Suppress("FunctionNaming", "LongMethod")

package com.alexandr5476.lifetracing.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R

internal val LocalSequenceEditorActions =
    staticCompositionLocalOf<SequenceTemplateEditorActions> { error("Sequence actions missing") }

@Composable
internal fun SequenceEditorDiscard(
    controller: SequenceTemplateEditorController,
    onBack: () -> Unit,
    state: SequenceTemplateEditorState,
) {
    val lease = rememberSequenceEditorActions(controller, state, dialog = true)
    EditorDiscardDialog(
        stringResource(R.string.sequence_editor_title),
        state.readyDraft()?.name,
        lease::invoke,
        controller::dismissDiscard,
    ) { controller.discard(onBack) }
}

@Composable
@Suppress("LongParameterList") // Controller generation, mode and logical disclosure jointly own a presentation lease.
internal fun rememberSequenceEditorActions(
    controller: SequenceTemplateEditorController,
    state: SequenceTemplateEditorState,
    dialog: Boolean = false,
    normalModeOnly: Boolean = false,
    disclosure: State<Boolean>? = null,
    available: () -> Boolean = { true },
): SequenceTemplateEditorActions {
    val currentAvailable = androidx.compose.runtime.rememberUpdatedState(available)
    val discardGeneration = state.discardGeneration.takeIf { dialog }
    val visible = LocalEditorVisible.current
    val actions =
        remember(
            controller,
            state.generation,
            discardGeneration,
            controller.presentationModeGeneration,
            disclosure?.value,
            visible,
        ) {
            SequenceTemplateEditorActions(controller, state.generation, discardGeneration, normalModeOnly) {
                disclosure?.value != false && currentAvailable.value()
            }
        }
    actions.visible = visible
    DisposableEffect(actions) { onDispose { actions.attached = false } }
    return actions
}
