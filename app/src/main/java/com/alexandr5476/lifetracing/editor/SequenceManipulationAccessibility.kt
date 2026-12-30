@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList")

package com.alexandr5476.lifetracing.editor

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.SequenceNodeId
import com.alexandr5476.lifetracing.ui.DisplayValue
import com.alexandr5476.lifetracing.ui.components.DisclosureIndicator
import com.alexandr5476.lifetracing.ui.components.LifeTracingAlertDialog
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.SectionHeading
import com.alexandr5476.lifetracing.ui.components.announceStatus
import com.alexandr5476.lifetracing.ui.components.contextKey
import com.alexandr5476.lifetracing.ui.components.readableWords
import com.alexandr5476.lifetracing.ui.describedByParent

@Composable
private fun placement(
    previous: String?,
    next: String?,
): String =
    when {
        previous != null && next != null -> stringResource(R.string.sequence_manipulation_between, previous, next)
        previous != null -> stringResource(R.string.sequence_manipulation_after, previous)
        next != null -> stringResource(R.string.sequence_manipulation_before, next)
        else -> stringResource(R.string.sequence_manipulation_empty)
    }

@Composable
private fun SequenceDestinationChoice.destinationLabel(contexts: EditorNodeLabels): DisplayValue {
    val group = destination.repeat?.let { contexts[it]?.label }
    val before = previous?.let { contexts[it] }
    val after = next?.let { contexts[it] }
    val index = destination.position + 1
    val short = stringResource(R.string.sequence_manipulation_slot, index, placement(before?.name, after?.name))
    return DisplayValue(
        if (group == null) short else stringResource(R.string.sequence_manipulation_indexed, group.visible, short),
        stringResource(
            R.string.sequence_manipulation_destination,
            group?.spoken ?: stringResource(R.string.sequence_manipulation_top_level),
            index,
            placement(before?.label?.spoken, after?.label?.spoken),
        ),
    )
}

private fun SequenceTemplateEditorController.activateNode(
    identity: DraftIdentity<SequenceNodeId>,
    presented: SequenceTemplateEditorState,
    edit: (() -> Unit)?,
) {
    if (state.value.manipulation?.selected != presented.manipulation?.selected) return
    when {
        edit != null -> edit()
        presented.manipulation != null -> selectManipulation(identity)
        else -> enterManipulation(identity)
    }
}

/** One focus target per node. Select first in structure mode, then tap the selected step to edit. */
@Composable
internal fun SequenceNodeHeader(
    identity: DraftIdentity<SequenceNodeId>,
    context: String,
    state: SequenceTemplateEditorState,
    controller: SequenceTemplateEditorController,
    enabled: Boolean,
    detail: String? = null,
    edit: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val actions = LocalSequenceEditorActions.current
    val active = state.manipulation != null
    val chosen = state.manipulation?.selected == identity
    val canEdit = edit != null && state.permitsEditingStep(identity)
    val primary =
        stringResource(
            when {
                canEdit -> R.string.sequence_editor_edit_step
                active -> R.string.sequence_manipulation_select
                else -> R.string.sequence_manipulation_enter
            },
        )
    val description = stringResource(R.string.activity_editor_control_context, primary, context)
    val enterLabel =
        stringResource(
            R.string.activity_editor_control_context,
            stringResource(R.string.sequence_manipulation_enter),
            context,
        )
    val identityState =
        stringResource(
            if (identity is DraftIdentity.Existing) {
                R.string.sequence_manipulation_existing
            } else {
                R.string.sequence_manipulation_new
            },
        )
    val status = listOfNotNull(detail, identityState.takeIf { active }).joinToString(" · ")
    val enter: () -> Unit = { actions.invoke { controller.enterManipulation(identity) } }
    val hold = enter.takeIf { enabled && !active }
    key(actions) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                .then(if (canEdit) Modifier.testTag("step-disclosure-${identity.editorKey()}") else Modifier)
                .then(editorFocusTarget(description))
                .clip(MaterialTheme.shapes.small)
                .contextKey(hold)
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = primary,
                    onLongClickLabel = enterLabel.takeIf { hold != null },
                    onLongClick = hold,
                    onClick = {
                        actions.invoke {
                            controller.activateNode(identity, state, edit.takeIf { canEdit })
                        }
                    },
                ).semantics {
                    if (active) selected = chosen
                    if (status.isNotBlank()) stateDescription = status
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) { content() }
            if (canEdit) DisclosureIndicator(expanded = false)
        }
    }
}

@Composable
@Suppress("CyclomaticComplexMethod") // Native operation, modal authority and focus have separate admission conditions.
internal fun SequenceManipulationControls(
    state: SequenceTemplateEditorState,
    controller: SequenceTemplateEditorController,
    contexts: EditorNodeLabels,
    enabled: Boolean,
) {
    val actions = LocalSequenceEditorActions.current
    val focus = LocalEditorFocus.current
    val selected = state.manipulation?.selected ?: return
    val ready = state.load as? SequenceTemplateEditorLoad.Ready ?: return
    val valid = selected in contexts
    val visible = LocalEditorVisible.current
    val window = LocalWindowInfo.current
    val inputMode = LocalInputModeManager.current.inputMode
    var offer by remember { mutableStateOf<SequenceDestinationOffer?>(null) }
    var rejected by remember(selected) { mutableStateOf(false) }
    var origin by remember { mutableStateOf<EditorFocusHandle?>(null) }
    var restorePending by remember { mutableStateOf(false) }
    val close = {
        offer?.let(controller::dismissManipulationDestinations)
        offer = null
        restorePending = true
    }
    LaunchedEffect(visible, enabled) { if (!visible || !enabled) close() }
    LaunchedEffect(offer, window.isWindowFocused, inputMode, restorePending, visible, enabled) {
        val canRestore = visible && enabled && window.isWindowFocused && inputMode == InputMode.Keyboard
        if (offer == null && restorePending && canRestore) {
            withFrameNanos { }
            if (!focus.hasFocus || focus.owner === origin) {
                val restored = origin?.takeIf { it.attached }?.requester?.requestFocus() == true
                if (!restored) focus.land()
            }
            restorePending = false
        }
    }
    val label =
        contexts[selected]?.label
            ?: DisplayValue(stringResource(R.string.sequence_manipulation_selection_unavailable))
    val description = stringResource(R.string.sequence_manipulation_selected, label.spoken)
    val changes =
        stringResource(
            if (controller.manipulationModified) {
                R.string.sequence_manipulation_modified
            } else {
                R.string.sequence_manipulation_unchanged
            },
        )
    Column(Modifier.fillMaxWidth()) {
        SectionHeading(
            label.visible,
            Modifier.semantics {
                contentDescription = description
                stateDescription = changes
                announceStatus(visible)
            },
        )
        FlowRow {
            LifeTracingTextButton(
                onClick = {
                    actions.invoke {
                        origin = focus.owner
                        offer = controller.offerManipulationDestinations(SequenceDestinationOperation.Move)
                        rejected = offer == null
                    }
                },
                modifier =
                    editorFocusTarget().then(if (enabled) Modifier.focusRequester(focus.landing) else Modifier),
                enabled = enabled && valid,
            ) { Text(stringResource(R.string.sequence_manipulation_move)) }
            LifeTracingTextButton(
                onClick = {
                    actions.invoke {
                        origin = focus.owner
                        offer = controller.offerManipulationDestinations(SequenceDestinationOperation.Duplicate)
                        rejected = offer == null
                    }
                },
                modifier = editorFocusTarget(),
                enabled = enabled && valid && ready.draft.canDuplicateManipulation(selected, ready.original),
            ) { Text(stringResource(R.string.sequence_manipulation_duplicate)) }
        }
        if (rejected) EditorStatus(R.string.sequence_manipulation_rejected)
    }
    offer?.takeIf { visible && enabled }?.let { current ->
        key(current) {
            SequenceDestinationDialog(
                current,
                controller,
                state,
                contexts,
                dismiss = close,
                choose = { choice ->
                    actions.invoke {
                        rejected = !controller.chooseManipulationDestination(current, choice)
                        close()
                    }
                },
            )
        }
    }
}

@Composable
private fun SequenceDestinationDialog(
    offer: SequenceDestinationOffer,
    controller: SequenceTemplateEditorController,
    state: SequenceTemplateEditorState,
    contexts: EditorNodeLabels,
    dismiss: () -> Unit,
    choose: (SequenceDestinationChoice) -> Unit,
) {
    val lease = rememberSequenceEditorActions(controller, state)
    DisposableEffect(offer) {
        onDispose {
            lease.attached = false
            controller.dismissManipulationDestinations(offer)
        }
    }
    val first = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val operation =
        stringResource(
            if (offer.operation == SequenceDestinationOperation.Move) {
                R.string.sequence_manipulation_move
            } else {
                R.string.sequence_manipulation_duplicate
            },
        )
    // Labels describe the exact slots in the offer, even if its source is concurrently removed.
    val offeredLabels = remember(offer) { contexts }
    val subject = offeredLabels[offer.source]?.label
    val sourceContext =
        stringResource(R.string.sequence_manipulation_destination_title, operation, subject?.spoken.orEmpty())
    LifeTracingAlertDialog(
        onDismissRequest = { lease.invoke(dismiss) },
        title = {
            Text(
                operation,
                Modifier.semantics { contentDescription = sourceContext },
            )
        },
        text = {
            val window = LocalWindowInfo.current
            val inputMode = LocalInputModeManager.current.inputMode
            var pending by remember { mutableStateOf(true) }
            LaunchedEffect(window.isWindowFocused, inputMode, pending) {
                if (pending && window.isWindowFocused && inputMode == InputMode.Keyboard) {
                    // The full source context can exceed a viewport at accessible font sizes.
                    listState.scrollToItem(1)
                    withFrameNanos { }
                    lease.invoke { pending = !first.requestFocus() }
                }
            }
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp).testTag("sequence-destinations"),
                state = listState,
            ) {
                item(key = "source-context") {
                    SectionHeading(
                        subject?.visible ?: stringResource(R.string.sequence_manipulation_selection_unavailable),
                        Modifier.describedByParent(),
                    )
                }
                items(offer.choices, key = { sequenceDestinationKey(it.destination) }) { choice ->
                    val label = choice.destinationLabel(offeredLabels)
                    LifeTracingTextButton(
                        onClick = { lease.invoke { choose(choice) } },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (choice === offer.choices.first()) {
                                        Modifier.focusRequester(first)
                                    } else {
                                        Modifier
                                    },
                                ).testTag(sequenceDestinationKey(choice.destination))
                                .semantics { contentDescription = label.spoken },
                    ) {
                        Text(
                            label.visible,
                            Modifier.describedByParent(),
                            style = MaterialTheme.typography.labelLarge.readableWords(label.visible),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            LifeTracingTextButton(onClick = {
                lease.invoke(dismiss)
            }) { Text(stringResource(R.string.sequence_manipulation_cancel_destination)) }
        },
    )
}

internal fun sequenceDestinationKey(destination: SequenceDropDestination) =
    "sequence-destination-${destination.repeat?.editorKey() ?: "top"}-${destination.position}"

internal fun SequenceTemplateEditorState.permitsEditingStep(identity: DraftIdentity<SequenceNodeId>): Boolean =
    manipulation?.let { it.selected == identity } ?: true
