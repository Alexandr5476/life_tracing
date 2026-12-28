@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList", "MagicNumber", "TooManyFunctions")

package com.alexandr5476.lifetracing.live

import android.os.SystemClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveSequenceState
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.ExpandedLiveSequence
import com.alexandr5476.lifetracing.domain.ExpandedLiveSequenceOccurrence
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.RecordedTime
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeInsertionPlacement
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.previousCompletedStep
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorController
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorLoad
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorTarget
import com.alexandr5476.lifetracing.editor.EmbeddedActivityEditor
import com.alexandr5476.lifetracing.editor.SaveToLibrarySwitch
import com.alexandr5476.lifetracing.ui.components.CategoryCheckbox
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingAlertDialog
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingDropdownMenu
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.RecordLabel
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.components.RecordedResult
import com.alexandr5476.lifetracing.ui.components.asCheckboxOptions
import com.alexandr5476.lifetracing.ui.components.contextKey
import com.alexandr5476.lifetracing.ui.durationText
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Duration

@Composable
internal fun ExpandedLiveSequenceRoute(
    controller: ExpandedLiveSequenceController,
    onBack: () -> Unit,
    onStale: () -> Unit,
    isRouteVisible: Boolean = true,
    inputAllowed: () -> Boolean = { true },
    inputCovered: Boolean = false,
) {
    val state by controller.state.collectAsState()
    PendingScreenRead(state.loading || state.catalogLoading)
    LaunchedEffect(state.stale, isRouteVisible) {
        if (isRouteVisible && state.stale) onStale()
    }
    CompositionLocalProvider(LocalExpandedInputAdmission provides inputAllowed) {
        ExpandedLiveSequenceScreen(state, controller, onBack, isRouteVisible = isRouteVisible && !inputCovered)
    }
}

@Composable
internal fun ExpandedLiveSequenceScreen(
    state: ExpandedLiveSequenceState,
    controller: ExpandedLiveSequenceController,
    onBack: () -> Unit,
    displayElapsedRealtimeMs: Long? = null,
    isRouteVisible: Boolean = true,
) {
    LifeTracingAccessibleTargets {
        ExpandedSequenceContent(state, controller, onBack, displayElapsedRealtimeMs, isRouteVisible)
    }
}

@Composable
private fun ExpandedSequenceContent(
    state: ExpandedLiveSequenceState,
    controller: ExpandedLiveSequenceController,
    onBack: () -> Unit,
    displayElapsedRealtimeMs: Long?,
    isRouteVisible: Boolean,
) {
    // A retained projection cannot expose commands while its canonical replacement is unconfirmed.
    val sequence = state.confirmedSequence
    val elapsedNow = displayTick(state.displayBaseline.takeIf { sequence != null }, displayElapsedRealtimeMs)
    // Retain ephemeral input, never command authority. Changed current/state, failed reads
    // and stale routes permanently invalidate the context; loading alone does not.
    val ui = rememberSequenceUiContext(state)
    val context = LocalContext.current
    DisposableEffect(ui.runtimeAdd?.editor) {
        val editor = ui.runtimeAdd?.editor
        onDispose { editor?.close() }
    }
    val callbacks = rememberComposedActions()
    val runtime = state.sequence?.runtime
    val suspended by rememberUpdatedState(sequence == null || !isRouteVisible)
    val backFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    androidx.activity.compose.BackHandler(enabled = isRouteVisible, onBack = onBack)
    val pane = stringResource(R.string.expanded_sequence_pane)
    LaunchedEffect(runtime?.execution?.id, state.stale, isRouteVisible) {
        if (isRouteVisible && !state.stale) {
            if (sequence != null) listState.scrollToItem(0)
            backFocus.requestFocus()
        }
    }
    Surface(modifier = Modifier.semantics { paneTitle = pane }, color = MaterialTheme.colorScheme.background) {
        if (sequence == null) {
            SequenceRecoveryContent(state, controller, backFocus)
            return@Surface
        }
        val actions = expandedActions(sequence.state)
        val earlier = remember(sequence.occurrences) { sequence.earlierCount() }
        var showEarlier by rememberSaveable(sequence.runtime.execution.id.value) { mutableStateOf(false) }
        val visible = sequence.visibleRows(earlier, showEarlier)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        ) {
            item {
                var edit by remember(runtime?.execution?.id) { mutableStateOf(false) }
                SequenceHeader(
                    sequence,
                    state.displayBaseline,
                    elapsedNow,
                    backFocus,
                    !state.commandInFlight,
                    edit = { callbacks.runIfActive { edit = true } },
                ) {
                    GlobalActions(
                        actions,
                        state.commandInFlight,
                        onRuntimeAdd = {
                            controller.loadRuntimeAddCatalog()
                            ui.runtimeAdd =
                                RuntimeAddDraft(
                                    validRuntimePlacements(sequence.state).first(),
                                    LifeTracingRuntimeGraph
                                        .from(
                                            context,
                                        ).createActivityTemplateEditorController(ActivityTemplateEditorTarget.New),
                                )
                        },
                        onEndEarly = controller::requestEndEarly,
                    )
                }
                if (edit) {
                    com.alexandr5476.lifetracing.daily.SequenceNote(sequence.runtime) {
                        edit = false
                        controller.refresh()
                    }
                }
            }
            item { RouteFeedback(state, controller) }
            state.commandFailure?.let { failure ->
                item { CommandFailure(failure) }
            }
            item {
                PrimaryControls(sequence, state.currentValueDraft, state.commandInFlight, controller)
            }
            if (earlier > 1) {
                item {
                    val expanded =
                        stringResource(if (showEarlier) R.string.library_expanded else R.string.library_collapsed)
                    TextButton(
                        onClick = { showEarlier = !showEarlier },
                        modifier =
                            Modifier.padding(horizontal = MaterialTheme.spacing.xLarge).semantics {
                                stateDescription =
                                    expanded
                            },
                    ) {
                        Text(
                            if (showEarlier) {
                                stringResource(
                                    R.string.day_collapse_earlier,
                                )
                            } else {
                                stringResource(R.string.day_show_earlier, earlier)
                            },
                        )
                    }
                }
            }
            items(
                visible,
                key = { it.occurrence.id.value },
                contentType = { it.occurrence.status },
            ) { row ->
                OccurrenceRow(
                    sequence,
                    row,
                    state.currentValueDraft,
                    state.displayBaseline,
                    elapsedNow,
                    state.commandInFlight,
                    controller,
                    ui.editorFocus,
                    isSuspended = { suspended },
                )
            }
        }
    }
    if (sequence != null) ConfirmationDialog(state, sequence, controller)
    val addDraft = ui.runtimeAdd
    val valid = sequence?.state?.let(::validRuntimePlacements).orEmpty()
    if (addDraft != null && addDraft.placement in valid) {
        RuntimeAddDialog(
            state,
            valid,
            controller,
            addDraft,
            isSuspended = { suspended },
            onDismiss = { ui.runtimeAdd = null },
        )
    }
}

private fun ExpandedLiveSequence.earlierCount() =
    occurrences
        .indexOfFirst {
            it.occurrence.status == RuntimeOccurrenceStatus.CURRENT ||
                it.occurrence.status == RuntimeOccurrenceStatus.NOT_STARTED
        }.coerceAtLeast(0)

private fun ExpandedLiveSequence.visibleRows(
    earlier: Int,
    expanded: Boolean,
) = if (earlier > 1 && !expanded) occurrences.subList(earlier, occurrences.size) else occurrences

@Composable
private fun SequenceRecoveryContent(
    state: ExpandedLiveSequenceState,
    controller: ExpandedLiveSequenceController,
    backFocus: FocusRequester,
) {
    val callbacks = rememberComposedActions()
    Column(
        Modifier
            .fillMaxSize()
            .focusRequester(backFocus)
            .focusable()
            .padding(MaterialTheme.spacing.xLarge),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
    ) {
        FeedbackText(
            if (state.stale) {
                stringResource(R.string.expanded_sequence_stale)
            } else if (state.readFailure != null) {
                stringResource(R.string.expanded_sequence_read_failure)
            } else {
                stringResource(R.string.expanded_sequence_loading)
            },
        )
        if (state.readFailure != null && !state.stale) {
            LifeTracingPrimaryButton(onClick = callbacks.wrap(controller::refresh)) {
                Text(stringResource(R.string.expanded_sequence_retry))
            }
        }
    }
}

@Composable
private fun rememberSequenceUiContext(state: ExpandedLiveSequenceState): ExpandedSequenceUiContext {
    val execution = state.sequence?.runtime?.execution
    return remember(
        execution?.id,
        execution?.currentOccurrenceId,
        state.sequence?.state,
        state.stale,
        state.readFailure != null,
    ) { ExpandedSequenceUiContext() }
}

private class ExpandedSequenceUiContext {
    var runtimeAdd by mutableStateOf<RuntimeAddDraft?>(null)
    val editorFocus = EphemeralEditorFocus()
}

private class RuntimeAddDraft(
    initialPlacement: RuntimeInsertionPlacement,
    val editor: ActivityTemplateEditorController,
) {
    var placement by mutableStateOf(initialPlacement)
    var saveToLibrary by mutableStateOf(true)
    val scroll = ScrollState(0)
    val focus = EphemeralEditorFocus()
}

private val LocalExpandedInputAdmission = staticCompositionLocalOf<() -> Boolean> { { true } }

// Disposed or covered callbacks cannot mutate a surviving draft or submit against a newer projection.
private class ComposedActions(
    private val inputAllowed: () -> Boolean,
) {
    private var attached = true
    val active: Boolean get() = attached && inputAllowed()

    fun retire() {
        attached = false
    }

    fun wrap(action: () -> Unit): () -> Unit = { runIfActive(action) }

    fun runIfActive(action: () -> Unit) {
        if (active) action()
    }
}

@Composable
private fun rememberComposedActions(): ComposedActions {
    val admission = LocalExpandedInputAdmission.current
    val callbacks = remember(admission) { ComposedActions(admission) }
    DisposableEffect(callbacks) { onDispose(callbacks::retire) }
    return callbacks
}

private class EphemeralEditorFocus {
    var focused: String? = null
}

@Composable
private fun Modifier.restoreEditorFocus(
    focus: EphemeralEditorFocus,
    target: String,
    enabled: Boolean,
    isSuspended: () -> Boolean,
): Modifier {
    val requester = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(requester) {
        // Only a revalidated, authorized editor is composed here. Requesting focus
        // never invokes an edit callback or a runtime command.
        if (enabled && !isSuspended() && focus.focused == target) requester.requestFocus()
    }
    return this.focusRequester(requester).onFocusChanged {
        if (it.isFocused) {
            focus.focused = target
        } else if (hadFocus && !isSuspended() && focus.focused == target) {
            focus.focused = null
        }
        hadFocus = it.isFocused
    }
}

@Composable
private fun GlobalActions(
    actions: ExpandedSequenceActions,
    inFlight: Boolean,
    onRuntimeAdd: () -> Unit,
    onEndEarly: () -> Unit,
) {
    var open by remember(actions, inFlight) { mutableStateOf(false) }
    val description = stringResource(R.string.expanded_sequence_global_actions)
    val callbacks = rememberComposedActions()
    Box {
        IconButton(
            enabled = !inFlight,
            onClick = { callbacks.runIfActive { open = true } },
            modifier =
                Modifier
                    .testTag("expanded-sequence-global-actions")
                    .semantics { contentDescription = description },
        ) { Icon(painterResource(R.drawable.ic_catalog_more), contentDescription = null) }
        LifeTracingDropdownMenu(expanded = open && !inFlight, onDismissRequest = { open = false }) {
            if (actions.runtimeAdd) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.expanded_sequence_runtime_add)) },
                    onClick = {
                        callbacks.runIfActive {
                            open = false
                            onRuntimeAdd()
                        }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.expanded_sequence_end_early)) },
                onClick = {
                    callbacks.runIfActive {
                        open = false
                        onEndEarly()
                    }
                },
            )
        }
    }
}

@Composable
private fun SequenceHeader(
    sequence: ExpandedLiveSequence,
    baseline: RuntimeDisplayBaseline?,
    elapsedNow: Long,
    backFocus: FocusRequester,
    enabled: Boolean,
    edit: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val runtimeState = sequenceState(sequence.state)
    val completed =
        remember(sequence.occurrences) {
            sequence.occurrences.count { it.occurrence.status == RuntimeOccurrenceStatus.COMPLETED }
        }
    Column(
        Modifier.fillMaxWidth().padding(MaterialTheme.spacing.xLarge),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Row(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                    .testTag("expanded-heading")
                    .focusRequester(backFocus)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(enabled = enabled, onClickLabel = stringResource(R.string.live_comment), onClick = edit)
                    .semantics {
                        heading()
                        stateDescription = runtimeState
                    },
                verticalArrangement = Arrangement.Center,
            ) {
                Text(sequence.runtime.snapshot.name, style = MaterialTheme.typography.headlineSmall)
                sequence.runtime.snapshot.shortComment
                    ?.takeIf(String::isNotBlank)
                    ?.let { Text(it) }
            }
            menu()
        }
        Text(runtimeState, Modifier.testTag("expanded-sequence-state"))
        Text(stringResource(R.string.expanded_sequence_progress, completed, sequence.occurrences.size))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large)) {
            TimingText(R.string.expanded_sequence_active_time, baseline?.activeElapsed(elapsedNow))
            baseline?.pauseElapsed(elapsedNow)?.takeUnless { it.isZero }?.let {
                TimingText(R.string.expanded_sequence_pause_time, it)
            }
        }
        baseline?.currentPauseElapsed(elapsedNow)?.let { TimingText(R.string.live_pause_clock, it) }
        if (sequence.state == ActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN ||
            sequence.state == ActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN
        ) {
            TimingText(
                R.string.expanded_sequence_transition_remaining,
                baseline?.transitionCountdownRemaining(elapsedNow),
            )
        }
    }
}

@Composable
private fun PrimaryControls(
    sequence: ExpandedLiveSequence,
    draft: CurrentValueDraft?,
    inFlight: Boolean,
    controller: ExpandedLiveSequenceController,
) {
    val callbacks = rememberComposedActions()
    val actions = expandedActions(sequence.state)
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.xLarge),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        when {
            actions.completeCurrent && sequence.runtime.execution.currentOccurrenceId != null ->
                LifeTracingPrimaryButton(
                    onClick = callbacks.wrap(controller::completeCurrent),
                    enabled = !inFlight && draft?.invalidNumberFields.isNullOrEmpty(),
                ) {
                    Text(stringResource(R.string.expanded_sequence_complete))
                }
            actions.startNext ->
                LifeTracingPrimaryButton(onClick = callbacks.wrap(controller::startNext), enabled = !inFlight) {
                    Text(stringResource(R.string.expanded_sequence_start_next))
                }
            actions.resume ->
                LifeTracingPrimaryButton(onClick = callbacks.wrap(controller::resume), enabled = !inFlight) {
                    Text(stringResource(R.string.expanded_sequence_resume))
                }
        }
        if (sequence.runtime.execution.previousCompletedStep() != null) {
            LifeTracingSecondaryButton(onClick = controller::previous, enabled = !inFlight) {
                Text(stringResource(R.string.live_previous))
            }
        }
        val pause =
            sequence.runtime.execution.intervals.singleOrNull {
                it.endedAt == null &&
                    it.kind == com.alexandr5476.lifetracing.domain.SequenceIntervalKind.EXPLICIT_PAUSE
            }
        pause?.let {
            var text by remember(it.id, it.comment) { mutableStateOf(it.comment.orEmpty()) }
            Column {
                LifeTracingOutlinedTextField(text, { value -> text = value }, label = {
                    Text(stringResource(R.string.live_pause_comment))
                })
                if (text != it.comment.orEmpty()) {
                    LifeTracingSecondaryButton(onClick = {
                        controller.savePauseComment(it.id, text.trim().ifEmpty { null })
                    }, enabled = !inFlight) {
                        Text(stringResource(R.string.activity_editor_done))
                    }
                }
            }
        }
        if (actions.pause) {
            LifeTracingSecondaryButton(onClick = callbacks.wrap(controller::pause), enabled = !inFlight) {
                Text(stringResource(R.string.expanded_sequence_pause))
            }
        }
    }
}

@Composable
private fun OccurrenceRow(
    sequence: ExpandedLiveSequence,
    row: ExpandedLiveSequenceOccurrence,
    draft: CurrentValueDraft?,
    baseline: RuntimeDisplayBaseline?,
    elapsedNow: Long,
    inFlight: Boolean,
    controller: ExpandedLiveSequenceController,
    editorFocus: EphemeralEditorFocus,
    isSuspended: () -> Boolean,
) {
    val current = row.occurrence.status == RuntimeOccurrenceStatus.CURRENT
    val currentDraft = draft?.takeIf { current && it.occurrenceId == row.occurrence.id }
    val style =
        when (row.occurrence.status) {
            RuntimeOccurrenceStatus.CURRENT -> RecordStyle.ACTIVE
            RuntimeOccurrenceStatus.COMPLETED -> RecordStyle.STANDARD
            RuntimeOccurrenceStatus.DELETED_EXECUTION -> RecordStyle.ERROR
            else -> RecordStyle.UPCOMING
        }
    RecordList(
        modifier =
            Modifier
                .padding(horizontal = MaterialTheme.spacing.xLarge)
                .testTag("expanded-sequence-occurrence-${row.occurrence.id.value}"),
        style = style,
    ) {
        OccurrenceMenu(sequence, row, inFlight, controller, editorFocus, isSuspended) {
            OccurrenceContent(sequence, row, baseline, elapsedNow)
        }
        if (row.occurrence.status != RuntimeOccurrenceStatus.DELETED_EXECUTION &&
            row.occurrence.status != RuntimeOccurrenceStatus.SKIPPED
        ) {
            ValueSummary(row, currentDraft)
        }
        if (currentDraft != null &&
            expandedActions(sequence.state).editCurrentValues &&
            row.activity.fields.isNotEmpty()
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.padding(MaterialTheme.spacing.small)) {
                    CurrentValueEditor(row, currentDraft, inFlight, controller, editorFocus, isSuspended)
                }
            }
        }
    }
}

@Composable
private fun OccurrenceContent(
    sequence: ExpandedLiveSequence,
    row: ExpandedLiveSequenceOccurrence,
    baseline: RuntimeDisplayBaseline?,
    elapsedNow: Long,
) {
    val step = row.occurrence
    val note = sequence.runtime.stepComments[step.id] ?: row.activity.shortComment
    val status = occurrenceState(step.status)
    if (step.status == RuntimeOccurrenceStatus.COMPLETED) {
        val child = row.childExecution
        val time =
            child?.completedAt?.let { end ->
                RecordedTime(child.startedAt, end, child.originalZoneId, child.endZoneId, child.activeDuration)
            }
        CompletedContent(RecordedResult(row.activity.name, note, time), modifier = Modifier.semantics { heading() })
    } else {
        val identity = occurrenceIdentity(row)
        val current = step.status == RuntimeOccurrenceStatus.CURRENT
        RecordLabel(
            row.activity.name,
            note,
            status,
            Modifier.semantics {
                if (current) {
                    heading()
                    contentDescription = identity
                }
            },
        )
        if (step.status == RuntimeOccurrenceStatus.CURRENT || step.status == RuntimeOccurrenceStatus.NOT_STARTED) {
            val spokenTiming = activityTimingText(row, baseline, elapsedNow, spoken = true)
            Text(
                activityTimingText(row, baseline, elapsedNow),
                modifier = Modifier.semantics { contentDescription = spokenTiming },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    step.repeatIteration?.let {
        Text(stringResource(R.string.history_repeat_iteration, it), style = MaterialTheme.typography.labelMedium)
    }
    if (step.isRuntimeAdded) {
        Text(stringResource(R.string.expanded_sequence_runtime_added), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun OccurrenceMenu(
    sequence: ExpandedLiveSequence,
    row: ExpandedLiveSequenceOccurrence,
    inFlight: Boolean,
    controller: ExpandedLiveSequenceController,
    editorFocus: EphemeralEditorFocus,
    isSuspended: () -> Boolean,
    content: @Composable () -> Unit,
) {
    val actions = expandedActions(sequence.state)
    val future = row.occurrence.status == RuntimeOccurrenceStatus.NOT_STARTED
    val go = actions.goNow && future
    val next = actions.makeNext && future
    val again = actions.doAgain && row.occurrence.status == RuntimeOccurrenceStatus.COMPLETED
    val callbacks = rememberComposedActions()
    var open by remember(row.occurrence.id, sequence.state, row.occurrence.status, inFlight) { mutableStateOf(false) }
    val actionsDescription = stringResource(R.string.expanded_sequence_row_actions, occurrenceIdentity(row))
    var edit by remember(sequence.runtime.execution.id, row.occurrence.id) { mutableStateOf(false) }
    val hasCommands = listOf(go, next, again).any { it }
    val show = callbacks.wrap { if (hasCommands) open = true else edit = true }
    val status = occurrenceState(row.occurrence.status)
    val label = stringResource(if (hasCommands) R.string.expanded_sequence_more else R.string.live_comment)
    if (edit) {
        com.alexandr5476.lifetracing.daily.SequenceNote(sequence.runtime, row) {
            edit = false
            controller.refresh()
        }
    }
    Box {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                .restoreEditorFocus(editorFocus, "occurrence-${row.occurrence.id.value}", !inFlight, isSuspended)
                .clip(MaterialTheme.shapes.small)
                .contextKey(show.takeUnless { inFlight })
                .clickable(enabled = !inFlight, role = Role.Button, onClickLabel = label, onClick = show)
                .semantics {
                    if (row.occurrence.status !=
                        RuntimeOccurrenceStatus.CURRENT
                    ) {
                        contentDescription = actionsDescription
                    }
                    stateDescription = status
                },
        ) { content() }
        LifeTracingDropdownMenu(expanded = open && !inFlight, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.live_comment)) },
                onClick =
                    callbacks.wrap {
                        open = false
                        edit = true
                    },
            )
            if (go) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.expanded_sequence_go_now)) },
                    onClick = {
                        callbacks.runIfActive {
                            open = false
                            controller.requestGoNow(row.occurrence.id)
                        }
                    },
                )
            }
            if (next) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.expanded_sequence_make_next)) },
                    onClick = {
                        callbacks.runIfActive {
                            open = false
                            controller.makeNext(row.occurrence.id)
                        }
                    },
                )
            }
            if (again) {
                validRuntimePlacements(sequence.state).forEach { placement ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    R.string.expanded_sequence_do_again_placement,
                                    placementLabel(placement),
                                ),
                            )
                        },
                        onClick = {
                            callbacks.runIfActive {
                                open = false
                                controller.doAgain(row.occurrence.id, placement)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CurrentValueEditor(
    row: ExpandedLiveSequenceOccurrence,
    draft: CurrentValueDraft,
    inFlight: Boolean,
    controller: ExpandedLiveSequenceController,
    editorFocus: EphemeralEditorFocus,
    isSuspended: () -> Boolean,
) {
    val callbacks = rememberComposedActions()
    row.activity.fields.sortedBy(ActivitySnapshotField::position).forEach { field ->
        when (field.type) {
            CustomFieldType.NUMBER ->
                LifeTracingOutlinedTextField(
                    value = draft.numberTexts[field.id].orEmpty(),
                    onValueChange = { if (callbacks.active) controller.editNumber(field.id, it) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("expanded-sequence-current-value-${field.id.value}")
                            .restoreEditorFocus(editorFocus, field.id.value, !inFlight, isSuspended),
                    label = { Text(field.label()) },
                    isError = field.id in draft.invalidNumberFields,
                    enabled = !inFlight,
                )
            CustomFieldType.TEXT ->
                LifeTracingOutlinedTextField(
                    value = (draft.values[field.id] as? TextExecutionValue)?.value.orEmpty(),
                    onValueChange = { if (callbacks.active) controller.editText(field.id, it) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("expanded-sequence-current-value-${field.id.value}")
                            .restoreEditorFocus(editorFocus, field.id.value, !inFlight, isSuspended),
                    label = { Text(field.label()) },
                    enabled = !inFlight,
                )
            CustomFieldType.CATEGORY -> CategoryEditor(field, draft.values[field.id], inFlight, controller)
        }
        val missingLabel = stringResource(R.string.expanded_sequence_missing_field, field.label())
        TextButton(
            onClick = { callbacks.runIfActive { controller.markMissing(field.id) } },
            enabled = !inFlight,
            modifier =
                Modifier.testTag("expanded-sequence-current-missing-${field.id.value}").semantics {
                    contentDescription = missingLabel
                },
        ) {
            Text(stringResource(R.string.expanded_sequence_set_missing))
        }
    }
    if (row.activity.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING && row.activity.fields.isNotEmpty()) {
        LifeTracingSecondaryButton(
            enabled = !inFlight && draft.invalidNumberFields.isEmpty(),
            onClick = callbacks.wrap(controller::saveCurrentValues),
        ) { Text(stringResource(R.string.expanded_sequence_save_values)) }
    }
}

@Composable
private fun CategoryEditor(
    field: ActivitySnapshotField,
    value: ActivityExecutionFieldValue?,
    inFlight: Boolean,
    controller: ExpandedLiveSequenceController,
) {
    val callbacks = rememberComposedActions()
    var open by remember(field.id, inFlight) { mutableStateOf(false) }
    val selected = (value as? CategoryExecutionValue)?.optionId
    val checkbox = field.categoryOptions.asCheckboxOptions { it.label() }
    if (checkbox != null) {
        CategoryCheckbox(field.label(), selected?.let { it == checkbox.yes.id }, !inFlight) {
            controller.editCategory(field.id, if (it) checkbox.yes.id else checkbox.no.id)
        }
        return
    }
    val valueLabel =
        field.categoryOptions.singleOrNull { it.id == selected }?.label()
            ?: stringResource(R.string.expanded_sequence_missing)
    val fieldLabel = stringResource(R.string.expanded_sequence_field_value, field.label(), valueLabel)
    Box {
        LifeTracingSecondaryButton(
            onClick = { callbacks.runIfActive { open = true } },
            enabled = !inFlight,
            modifier =
                Modifier.testTag("expanded-sequence-current-value-${field.id.value}").semantics {
                    contentDescription = fieldLabel
                    stateDescription = valueLabel
                },
        ) {
            Text(
                field.categoryOptions.singleOrNull { it.id == selected }?.label()
                    ?: stringResource(R.string.expanded_sequence_missing),
            )
        }
        LifeTracingDropdownMenu(expanded = open && !inFlight, onDismissRequest = { open = false }) {
            field.categoryOptions.sortedBy { it.position }.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label()) },
                    modifier = Modifier.semantics { this.selected = option.id == selected },
                    onClick = {
                        callbacks.runIfActive {
                            open = false
                            controller.editCategory(field.id, option.id)
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun ValueSummary(
    row: ExpandedLiveSequenceOccurrence,
    draft: CurrentValueDraft?,
) {
    val values = draft?.values ?: row.displayValues()
    val projectionLabel =
        stringResource(
            when {
                draft != null -> R.string.expanded_sequence_draft_values
                row.hasActualValues -> R.string.expanded_sequence_actual_values
                else -> R.string.expanded_sequence_configured_values
            },
        )
    if (row.activity.fields.isNotEmpty() && draft != null) Text(projectionLabel)
    row.activity.fields.sortedBy(ActivitySnapshotField::position).forEach { field ->
        if (draft == null && values[field.id] == null) return@forEach
        val fieldName = field.label()
        val type =
            stringResource(
                when (field.type) {
                    CustomFieldType.NUMBER -> R.string.activity_editor_number
                    CustomFieldType.CATEGORY -> R.string.activity_editor_category
                    CustomFieldType.TEXT -> R.string.activity_editor_text
                },
            )
        val value = field.valueText(values[field.id])
        val description =
            stringResource(
                R.string.expanded_sequence_field_summary,
                projectionLabel,
                fieldName,
                type,
                value,
            )
        Text(
            stringResource(R.string.expanded_sequence_field_value, fieldName, value),
            Modifier.testTag("expanded-sequence-value-${row.occurrence.id.value}-${field.id.value}").semantics {
                contentDescription = description
            },
        )
    }
}

private val ExpandedLiveSequenceOccurrence.hasActualValues: Boolean
    get() =
        occurrence.status == RuntimeOccurrenceStatus.COMPLETED ||
            occurrence.status == RuntimeOccurrenceStatus.CURRENT &&
            childExecution != null

private fun ExpandedLiveSequenceOccurrence.displayValues(): Map<ActivitySnapshotFieldId, ActivityExecutionFieldValue?> {
    if (hasActualValues) {
        return childExecution
            ?.values
            ?.associateBy(
                ActivityExecutionFieldValue::snapshotFieldId,
            ).orEmpty()
    }
    return activity.fields.associate { field ->
        field.id to
            when (field.type) {
                CustomFieldType.NUMBER -> field.defaultNumberScaled?.let { NumberExecutionValue(field.id, it) }
                CustomFieldType.CATEGORY -> field.defaultCategoryOptionId?.let { CategoryExecutionValue(field.id, it) }
                CustomFieldType.TEXT -> field.defaultText?.let { TextExecutionValue(field.id, it) }
            }
    }
}

@Composable
private fun ActivitySnapshotField.valueText(value: ActivityExecutionFieldValue?): String =
    when (value) {
        is NumberExecutionValue ->
            com.alexandr5476.lifetracing.launcher.formatLauncherNumber(
                value.scaledValue,
                displayPrecision,
            )
        is CategoryExecutionValue ->
            categoryOptions.singleOrNull { it.id == value.optionId }?.label()
                ?: stringResource(R.string.expanded_sequence_missing)
        is TextExecutionValue -> value.value
        null -> stringResource(R.string.expanded_sequence_missing)
    }

@Composable
private fun activityTimingText(
    row: ExpandedLiveSequenceOccurrence,
    baseline: RuntimeDisplayBaseline?,
    elapsedNow: Long,
    spoken: Boolean = false,
): String =
    when {
        row.occurrence.status == RuntimeOccurrenceStatus.CURRENT &&
            row.activity.timeTrackingMode == TimeTrackingMode.STOPWATCH ->
            stringResource(
                R.string.expanded_sequence_stopwatch_elapsed,
                baseline?.currentStepStopwatchElapsed(elapsedNow)?.accessibleDuration(spoken)
                    ?: stringResource(R.string.expanded_sequence_timing_unavailable),
            )
        row.occurrence.status == RuntimeOccurrenceStatus.CURRENT &&
            row.activity.timeTrackingMode == TimeTrackingMode.TIMER -> {
            val overtime = baseline?.timerOvertime(elapsedNow)
            if (overtime != null && !overtime.isZero) {
                stringResource(R.string.expanded_sequence_overtime, overtime.accessibleDuration(spoken))
            } else {
                stringResource(
                    R.string.expanded_sequence_timer_remaining,
                    baseline?.timerRemaining(elapsedNow)?.accessibleDuration(spoken)
                        ?: stringResource(R.string.expanded_sequence_timing_unavailable),
                )
            }
        }
        row.activity.timeTrackingMode == TimeTrackingMode.TIMER ->
            stringResource(
                R.string.expanded_sequence_timer_target,
                row.activity.timerTarget?.accessibleDuration(spoken)
                    ?: stringResource(R.string.expanded_sequence_timing_unavailable),
            )
        row.activity.timeTrackingMode == TimeTrackingMode.STOPWATCH ->
            stringResource(
                R.string.expanded_sequence_stopwatch,
            )
        else -> stringResource(R.string.expanded_sequence_no_live)
    }

@Composable
private fun SequenceDialogHeading(title: String) {
    Text(
        title,
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun ConfirmationDialog(
    state: ExpandedLiveSequenceState,
    sequence: ExpandedLiveSequence,
    controller: ExpandedLiveSequenceController,
) {
    val confirmation = state.confirmation ?: return
    val target =
        if (confirmation is ExpandedSequenceConfirmation.GoNow) {
            sequence.occurrences.singleOrNull { it.occurrence.id == confirmation.occurrenceId }
        } else {
            null
        }
    val available =
        when (confirmation) {
            is ExpandedSequenceConfirmation.GoNow ->
                expandedActions(sequence.state).goNow &&
                    target?.occurrence?.status == RuntimeOccurrenceStatus.NOT_STARTED
            ExpandedSequenceConfirmation.EndEarly -> expandedActions(sequence.state).endEarly
        }
    if (!available) {
        LaunchedEffect(confirmation) { controller.dismissConfirmation() }
        return
    }
    val title =
        stringResource(
            if (confirmation is ExpandedSequenceConfirmation.GoNow) {
                R.string.expanded_sequence_confirm_jump_title
            } else {
                R.string.expanded_sequence_confirm_end_title
            },
        )
    val callbacks = rememberComposedActions()
    val dismiss = callbacks.wrap(controller::dismissConfirmation)
    LifeTracingAlertDialog(
        onDismissRequest = dismiss,
        text = {
            // Keep the heading in the weighted, scrollable body so long localized
            // titles cannot consume the space reserved for both dialog actions.
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
            ) {
                SequenceDialogHeading(title)
                Column {
                    Text(target?.let { occurrenceIdentity(it) } ?: sequence.runtime.snapshot.name)
                    Text(stringResource(R.string.expanded_sequence_confirm_detail))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.commandInFlight,
                onClick = callbacks.wrap(controller::confirmPending),
            ) { Text(stringResource(R.string.expanded_sequence_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = dismiss) {
                Text(stringResource(R.string.expanded_sequence_cancel))
            }
        },
    )
}

@Composable
private fun RuntimeAddDialog(
    state: ExpandedLiveSequenceState,
    placements: Set<RuntimeInsertionPlacement>,
    controller: ExpandedLiveSequenceController,
    draft: RuntimeAddDraft,
    isSuspended: () -> Boolean,
    onDismiss: () -> Unit,
) {
    var placement by draft::placement
    val canAdd = !state.commandInFlight && placement in placements
    val editorState by draft.editor.state.collectAsState()
    val activity = (editorState.load as? ActivityTemplateEditorLoad.Ready)?.draft
    val callbacks = rememberComposedActions()
    val dismiss = {
        callbacks.runIfActive {
            // Cancel/Back and admitted Add revoke callbacks before composition disposal.
            callbacks.retire()
            onDismiss()
        }
    }
    val title = stringResource(R.string.expanded_sequence_runtime_add)
    LifeTracingAlertDialog(
        onDismissRequest = dismiss,
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(draft.scroll),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            ) {
                SequenceDialogHeading(title)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                    placements.forEach { candidate ->
                        LifeTracingChoiceButton(
                            selected = candidate == placement,
                            onClick = { if (callbacks.active) placement = candidate },
                            enabled = !state.commandInFlight,
                            modifier =
                                Modifier.semantics {
                                    selected = candidate == placement
                                    role = Role.RadioButton
                                },
                        ) { Text(placementLabel(candidate)) }
                    }
                }
                RuntimeAddCatalog(state, canAdd, placement, controller, callbacks, dismiss)
                SequenceDialogHeading(stringResource(R.string.library_new_activity))
                SaveToLibrarySwitch(draft.saveToLibrary, canAdd) { checked ->
                    callbacks.runIfActive { draft.saveToLibrary = checked }
                }
                EmbeddedActivityEditor(editorState, draft.editor, canAdd) { field ->
                    Modifier.restoreEditorFocus(draft.focus, field, canAdd, isSuspended)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled =
                    canAdd &&
                        !activity?.name.isNullOrBlank() &&
                        !editorState.timerTargetError &&
                        editorState.invalidNumberFields.isEmpty(),
                onClick =
                    callbacks.wrap {
                        draft.editor.submit { authored ->
                            controller.runtimeAddAuthored(
                                authored,
                                draft.saveToLibrary,
                                placement,
                                state.confirmedSequence,
                                dismiss,
                            )
                        }
                    },
            ) { Text(stringResource(R.string.expanded_sequence_add)) }
        },
        dismissButton = {
            TextButton(onClick = dismiss) { Text(stringResource(R.string.expanded_sequence_cancel)) }
        },
    )
}

@Composable
private fun occurrenceState(status: RuntimeOccurrenceStatus): String =
    stringResource(
        when (status) {
            RuntimeOccurrenceStatus.NOT_STARTED -> R.string.expanded_sequence_upcoming
            RuntimeOccurrenceStatus.CURRENT -> R.string.expanded_sequence_current
            RuntimeOccurrenceStatus.COMPLETED -> R.string.expanded_sequence_completed
            RuntimeOccurrenceStatus.SKIPPED -> R.string.expanded_sequence_skipped
            RuntimeOccurrenceStatus.DELETED_EXECUTION -> R.string.expanded_sequence_deleted
        },
    )

@Composable
private fun placementLabel(placement: RuntimeInsertionPlacement): String =
    stringResource(
        when (placement) {
            RuntimeInsertionPlacement.TO_END -> R.string.expanded_sequence_to_end
            RuntimeInsertionPlacement.AFTER_CURRENT -> R.string.expanded_sequence_after_current
            RuntimeInsertionPlacement.START_NOW -> R.string.expanded_sequence_start_now
        },
    )

@Composable
private fun modeLabel(mode: TimeTrackingMode): String =
    stringResource(
        when (mode) {
            TimeTrackingMode.STOPWATCH -> R.string.expanded_sequence_stopwatch
            TimeTrackingMode.TIMER -> R.string.expanded_sequence_timer
            TimeTrackingMode.NO_LIVE_TRACKING -> R.string.expanded_sequence_no_live
        },
    )

@Composable
private fun ActivitySnapshotField.label(): String {
    val name = listOfNotNull(localNameOverride ?: nameAtCreation, unit).joinToString(" ")
    return if (isMainValue) stringResource(R.string.expanded_sequence_main_value_field, name) else name
}

private fun com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOption.label(): String =
    localLabelOverride ?: labelAtCreation

@Composable
private fun CommandFailure(failure: ExpandedSequenceFailure) {
    Text(
        text =
            stringResource(
                when (failure) {
                    is ExpandedSequenceFailure.Rejected -> R.string.expanded_sequence_command_rejected
                    is ExpandedSequenceFailure.StaleTarget -> R.string.expanded_sequence_target_stale
                    is ExpandedSequenceFailure.Coordination -> R.string.expanded_sequence_coordination_failed
                },
            ),
        color = MaterialTheme.colorScheme.error,
        modifier =
            Modifier
                .padding(
                    horizontal = MaterialTheme.spacing.xLarge,
                ).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun displayTick(
    baseline: RuntimeDisplayBaseline?,
    fixed: Long?,
): Long {
    if (fixed != null) return fixed
    var elapsed by remember(baseline?.identity) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(baseline?.identity) {
        if (baseline == null) return@LaunchedEffect
        while (isActive) {
            delay(1_000)
            elapsed = SystemClock.elapsedRealtime()
        }
    }
    return elapsed
}

@Composable
private fun FeedbackText(text: String) {
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun occurrenceIdentity(row: ExpandedLiveSequenceOccurrence): String =
    stringResource(
        R.string.expanded_sequence_occurrence_identity,
        row.activity.name,
        row.occurrence.runtimePosition + 1,
    )

@Composable
private fun sequenceState(state: ActiveSequenceState): String =
    stringResource(
        when (state) {
            ActiveSequenceState.RUNNING_CURRENT -> R.string.expanded_sequence_running_current
            ActiveSequenceState.PAUSED_CURRENT -> R.string.expanded_sequence_paused_current
            ActiveSequenceState.WAITING_NEXT -> R.string.expanded_sequence_waiting_next
            ActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN -> R.string.expanded_sequence_running_countdown
            ActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN -> R.string.expanded_sequence_paused_countdown
        },
    )

@Composable
private fun RouteFeedback(
    state: ExpandedLiveSequenceState,
    controller: ExpandedLiveSequenceController,
) {
    val callbacks = rememberComposedActions()
    val message =
        when {
            state.readFailure != null -> R.string.expanded_sequence_read_failure
            state.commandInFlight -> R.string.expanded_sequence_command_in_flight
            state.loading -> R.string.expanded_sequence_refreshing
            else -> return
        }
    Column(Modifier.padding(horizontal = MaterialTheme.spacing.xLarge)) {
        FeedbackText(stringResource(message))
        if (state.readFailure != null) {
            TextButton(onClick = callbacks.wrap(controller::refresh), enabled = !state.loading) {
                Text(stringResource(R.string.expanded_sequence_retry))
            }
        }
    }
}

@Composable
private fun RuntimeAddCatalog(
    state: ExpandedLiveSequenceState,
    canAdd: Boolean,
    placement: RuntimeInsertionPlacement,
    controller: ExpandedLiveSequenceController,
    callbacks: ComposedActions,
    onDismiss: () -> Unit,
) {
    Text(stringResource(R.string.expanded_sequence_reusable_activity))
    if (state.catalogLoading) FeedbackText(stringResource(R.string.expanded_sequence_catalog_loading))
    if (state.catalogFailure != null) {
        FeedbackText(stringResource(R.string.expanded_sequence_catalog_failure))
        TextButton(
            onClick = {
                callbacks.runIfActive {
                    if (state.catalog == null) {
                        controller.loadRuntimeAddCatalog()
                    } else {
                        controller.loadMoreRuntimeAddCatalog()
                    }
                }
            },
            enabled = !state.catalogLoading && !state.commandInFlight,
        ) { Text(stringResource(R.string.expanded_sequence_retry)) }
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp).testTag("expanded-sequence-add-catalog")) {
        itemsIndexed(state.catalog.orEmpty(), key = { _, item -> item.id.value }) { index, item ->
            // Appending a page preserves existing positions. Dispatch still captures the Template ID.
            val identity =
                stringResource(
                    R.string.expanded_sequence_catalog_identity,
                    item.name,
                    modeLabel(item.timeTrackingMode),
                    index + 1,
                )
            TextButton(
                modifier = Modifier.semantics { contentDescription = identity },
                enabled = canAdd,
                onClick = {
                    if (!callbacks.active) return@TextButton
                    controller.runtimeAddTemplate(
                        item.id,
                        placement,
                        expectedSequence = state.confirmedSequence,
                        onAdmitted = onDismiss,
                    )
                },
            ) { Text(item.name) }
        }
        if (state.catalogCanLoadMore) {
            item {
                TextButton(
                    onClick = callbacks.wrap(controller::loadMoreRuntimeAddCatalog),
                    enabled = !state.catalogLoading && !state.commandInFlight,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            if (state.catalogLoading) {
                                R.string.sequence_editor_saving
                            } else {
                                R.string.sequence_editor_load_more
                            },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimingText(
    label: Int,
    duration: Duration?,
) {
    val unavailable = stringResource(R.string.expanded_sequence_timing_unavailable)
    val description = stringResource(label, duration?.accessibleDuration(spoken = true) ?: unavailable)
    Text(
        stringResource(label, duration?.let(::durationText) ?: unavailable),
        modifier = Modifier.semantics { contentDescription = description },
    )
}

@Composable
private fun Duration.accessibleDuration(spoken: Boolean): String {
    if (!spoken) return durationText(this)
    return spokenDuration(this)
}
