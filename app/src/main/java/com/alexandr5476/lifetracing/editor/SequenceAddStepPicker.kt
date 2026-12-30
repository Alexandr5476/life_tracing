@file:Suppress("FunctionNaming", "LongMethod")

package com.alexandr5476.lifetracing.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.DisplayValue
import com.alexandr5476.lifetracing.ui.components.CatalogTap
import com.alexandr5476.lifetracing.ui.components.LifeTracingAlertDialog
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.StepCatalogActions
import com.alexandr5476.lifetracing.ui.components.StepCatalogPicker

/** The dialog owns native focus; the controller's single-use offer owns insertion and pagination. */
@Composable
internal fun SequenceAddStepPicker(
    offer: SequenceStepInsertionOffer,
    state: SequenceTemplateEditorState,
    controller: SequenceTemplateEditorController,
    parentContext: DisplayValue?,
    closed: () -> Unit,
) {
    val lease =
        rememberSequenceEditorActions(controller, state, normalModeOnly = true, available = {
            controller.ownsStepInsertion(offer)
        })
    val focus = remember(offer) { EditorFocus() }
    val locals: @Composable (@Composable () -> Unit) -> Unit = { content ->
        CompositionLocalProvider(
            LocalEditorFocus provides focus,
            LocalEditorTargetExists provides { controller.ownsStepInsertion(offer) },
            content = content,
        )
    }
    val dismiss = {
        lease.invoke {
            controller.dismissStepInsertion(offer)
            closed()
        }
    }
    DisposableEffect(offer) { onDispose { controller.dismissStepInsertion(offer) } }
    val destination =
        parentContext?.let { stringResource(R.string.sequence_editor_add_step_to_repeat, it.spoken) }
            ?: stringResource(R.string.sequence_step_top_destination)
    LifeTracingAlertDialog(
        onDismissRequest = dismiss,
        title = {
            locals { Text(stringResource(R.string.sequence_editor_pick_activity)) }
        },
        text = {
            locals {
                // Track the focus of the choices separately from Cancel, the fallback landing target.
                Column(focus.root) {
                    val catalog = state.stepCatalog
                    StepCatalogPicker(
                        catalog,
                        StepCatalogActions(
                            browse = { location ->
                                lease.invoke { controller.browseStepInsertion(offer, location) }
                            },
                            nextPage = {
                                lease.invoke {
                                    if (controller.state.value.stepCatalog === catalog) {
                                        if (catalog.page == null) {
                                            controller.loadActivityPicker()
                                        } else {
                                            controller.loadMoreStepInsertion(
                                                offer,
                                                catalog.page.items
                                                    .lastOrNull()
                                                    ?.activityId,
                                            )
                                        }
                                    }
                                }
                            },
                            destination = parentContext?.visible,
                            retryTarget = { editorFocusTarget() },
                        ),
                    ) { choice, ordinal ->
                        val fact = choice.compactFact()
                        val description =
                            stringResource(
                                R.string.sequence_step_picker_choice,
                                ordinal,
                                choice.name,
                                fact.spoken,
                                destination,
                            )
                        CatalogTap(
                            description,
                            {
                                lease.invoke {
                                    if (controller.state.value.stepCatalog !== catalog) return@invoke
                                    controller.chooseStepInsertion(offer, choice.activityId)
                                    closed()
                                }
                            },
                            editorFocusTarget().fillMaxWidth(),
                            supportingText = fact.visible,
                            actionLabel = destination,
                        )
                    }
                }
            }
        },
        confirmButton = { locals { PickerCancel(lease, focus, dismiss) } },
    )
}

@Composable
private fun PickerCancel(
    lease: SequenceTemplateEditorActions,
    focus: EditorFocus,
    dismiss: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    val input = LocalInputModeManager.current.inputMode
    var initialFocusPending by remember { mutableStateOf(true) }
    LaunchedEffect(window.isWindowFocused, input, initialFocusPending, focus.removed) {
        val ownsKeyboardWindow = window.isWindowFocused && input == InputMode.Keyboard
        val needsLanding = initialFocusPending || focus.removed
        if (ownsKeyboardWindow && needsLanding) {
            withFrameNanos { }
            lease.invoke {
                if (initialFocusPending || !focus.hasFocus) initialFocusPending = !cancelFocus.requestFocus()
                focus.removed = false
            }
        }
    }
    LifeTracingTextButton(onClick = dismiss, modifier = editorFocusTarget().focusRequester(cancelFocus)) {
        Text(stringResource(R.string.sequence_editor_cancel))
    }
}
