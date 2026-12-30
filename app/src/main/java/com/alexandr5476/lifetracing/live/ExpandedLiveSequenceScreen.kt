@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList", "MagicNumber", "TooManyFunctions")

package com.alexandr5476.lifetracing.live

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import com.alexandr5476.lifetracing.domain.mainClock
import com.alexandr5476.lifetracing.domain.nextRemainingOccurrence
import com.alexandr5476.lifetracing.domain.previousCompletedStep
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorController
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorTarget
import com.alexandr5476.lifetracing.editor.EmbeddedActivityEditor
import com.alexandr5476.lifetracing.editor.SaveToLibrarySwitch
import com.alexandr5476.lifetracing.editor.compactFact
import com.alexandr5476.lifetracing.ui.DurationMetric
import com.alexandr5476.lifetracing.ui.components.CatalogTap
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.ConfirmationReview
import com.alexandr5476.lifetracing.ui.components.FeedbackLabel
import com.alexandr5476.lifetracing.ui.components.FieldEdits
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingAlertDialog
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingDropdownMenu
import com.alexandr5476.lifetracing.ui.components.LifeTracingIconButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingMenuItem
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import com.alexandr5476.lifetracing.ui.components.RecordDialogHeading
import com.alexandr5476.lifetracing.ui.components.RecordLabel
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordReading
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.components.RecordedResult
import com.alexandr5476.lifetracing.ui.components.SnapshotInput
import com.alexandr5476.lifetracing.ui.components.SnapshotValueEditor
import com.alexandr5476.lifetracing.ui.components.StepCatalogActions
import com.alexandr5476.lifetracing.ui.components.StepCatalogPicker
import com.alexandr5476.lifetracing.ui.components.caption
import com.alexandr5476.lifetracing.ui.components.contextKey
import com.alexandr5476.lifetracing.ui.components.highlightText
import com.alexandr5476.lifetracing.ui.components.readingFocus
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.durationText
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.stepIndicators
import com.alexandr5476.lifetracing.ui.theme.spacing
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
    val displayTime =
        rememberDisplayTime(state.displayBaseline.forRuntime(sequence?.runtime), displayElapsedRealtimeMs)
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
        val earlier = remember(sequence.occurrences) { sequence.earlierCount() }
        var showEarlier by rememberSaveable(sequence.runtime.execution.id.value) { mutableStateOf(false) }
        val featured =
            remember(sequence.occurrences, sequence.state, sequence.runtime.execution.currentOccurrenceId) {
                sequence.featuredStep()
            }
        val visible =
            remember(sequence.occurrences, showEarlier, featured) {
                sequence.visibleRows(earlier, showEarlier).filterNot {
                    it.occurrence.status == RuntimeOccurrenceStatus.CURRENT ||
                        it.occurrence.id == featured?.occurrence?.id
                }
            }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        ) {
            item {
                var edit by remember(runtime?.execution?.id) { mutableStateOf(false) }
                SequenceHeader(
                    sequence,
                    displayTime,
                    backFocus,
                    !state.commandInFlight,
                    edit = { callbacks.runIfActive { edit = true } },
                ) {
                    GlobalActions(
                        sequence,
                        state,
                        controller,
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
                    )
                }
                if (edit) {
                    com.alexandr5476.lifetracing.daily.SequenceNote(sequence.runtime) {
                        edit = false
                        controller.refresh()
                    }
                }
            }
            if (state.feedbackMessage != null) {
                item { RouteFeedback(state, controller) }
            }
            state.commandFailure?.let { failure ->
                item { CommandFailure(failure) }
            }
            item {
                key(featured?.occurrence?.id, sequence.state) {
                    CurrentPanel(sequence, featured, state, displayTime, controller, ui.editorFocus) { suspended }
                }
            }
            if (earlier > 1) {
                item {
                    EarlierSteps(earlier, showEarlier, Modifier.padding(horizontal = MaterialTheme.spacing.xLarge)) {
                        showEarlier = !showEarlier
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

private fun ExpandedLiveSequence.featuredStep(): ExpandedLiveSequenceOccurrence? {
    val execution = runtime.execution
    val current = expandedActions(state).editCurrentValues
    val id = if (current) execution.currentOccurrenceId else nextRemainingOccurrence(execution)?.id
    val status = if (current) RuntimeOccurrenceStatus.CURRENT else RuntimeOccurrenceStatus.NOT_STARTED
    return occurrences.firstOrNull { it.occurrence.id == id && it.occurrence.status == status }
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
            .verticalScroll(rememberScrollState())
            .padding(MaterialTheme.spacing.xLarge),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
    ) {
        FeedbackLabel(
            if (state.stale) {
                stringResource(R.string.expanded_sequence_stale)
            } else if (state.readFailure != null) {
                stringResource(R.string.expanded_sequence_read_failure)
            } else {
                stringResource(R.string.expanded_sequence_loading)
            },
            Modifier.focusRequester(backFocus).readingFocus(),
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
    sequence: ExpandedLiveSequence,
    state: ExpandedLiveSequenceState,
    controller: ExpandedLiveSequenceController,
    onRuntimeAdd: () -> Unit,
) {
    val actions = expandedActions(sequence.state)
    val inFlight = state.commandInFlight
    val pause = sequence.runtime.openPause()
    var noteFor by rememberSaveable(pause?.id, pause?.comment) { mutableStateOf<String?>(null) }
    var open by remember(actions, inFlight) { mutableStateOf(false) }
    val description = stringResource(R.string.expanded_sequence_global_actions)
    val callbacks = rememberComposedActions()
    Box {
        LifeTracingIconButton(
            enabled = !inFlight,
            onClick = { callbacks.runIfActive { open = true } },
            modifier =
                Modifier
                    .testTag("expanded-sequence-global-actions")
                    .semantics { contentDescription = description },
        ) { Icon(painterResource(R.drawable.ic_catalog_more), contentDescription = null) }
        LifeTracingDropdownMenu(expanded = open && !inFlight, onDismissRequest = { open = false }) {
            if (pause != null) {
                LifeTracingMenuItem(
                    label = stringResource(R.string.live_pause_comment),
                    onClick =
                        callbacks.wrap {
                            open = false
                            noteFor = pause.id.value
                        },
                )
            }
            if (actions.runtimeAdd) {
                LifeTracingMenuItem(
                    label = stringResource(R.string.expanded_sequence_runtime_add),
                    onClick = {
                        callbacks.runIfActive {
                            open = false
                            onRuntimeAdd()
                        }
                    },
                )
            }
            LifeTracingMenuItem(
                label = stringResource(R.string.expanded_sequence_end_early),
                onClick = {
                    callbacks.runIfActive {
                        open = false
                        controller.requestEndEarly()
                    }
                },
            )
        }
    }
    if (pause != null && noteFor == pause.id.value) {
        key(pause.id.value) {
            PauseNoteDialog(
                pause,
                state,
                save = { text -> callbacks.runIfActive { controller.savePauseComment(pause.id, text) } },
                dismiss = { noteFor = null },
            )
        }
    }
}

@Composable
private fun SequenceHeader(
    sequence: ExpandedLiveSequence,
    displayTime: DisplayTime,
    backFocus: FocusRequester,
    enabled: Boolean,
    edit: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val runtimeState = sequenceStateDescription(sequence.state)
    Column {
        Row(
            Modifier.fillMaxWidth().padding(
                start = MaterialTheme.spacing.xLarge,
                end = MaterialTheme.spacing.medium,
                top = MaterialTheme.spacing.small,
            ),
        ) {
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
                SequenceHeading(sequence.runtime, MaterialTheme.typography.headlineSmall)
            }
            menu()
        }
        Column(
            Modifier.padding(horizontal = MaterialTheme.spacing.xLarge),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            SequenceTimes(sequence.runtime, displayTime, Modifier.padding(top = MaterialTheme.spacing.xSmall))
            SequencePauseSummary(displayTime.forRuntime(sequence.runtime), displayTime.now)
        }
    }
}

@Composable
private fun CurrentPanel(
    sequence: ExpandedLiveSequence,
    row: ExpandedLiveSequenceOccurrence?,
    state: ExpandedLiveSequenceState,
    displayTime: DisplayTime,
    controller: ExpandedLiveSequenceController,
    editorFocus: EphemeralEditorFocus,
    isSuspended: () -> Boolean,
) {
    val id = row?.occurrence?.id
    val current = row?.occurrence?.status == RuntimeOccurrenceStatus.CURRENT
    val draft = state.currentValueDraft?.takeIf { current && it.occurrenceId == id }
    val busy = state.commandInFlight
    val baseline = displayTime.forRuntime(sequence.runtime)
    val tick = displayTime.now
    val modifier = Modifier.padding(horizontal = MaterialTheme.spacing.xLarge)
    RecordList(
        modifier = if (id == null) modifier else modifier.testTag("expanded-sequence-occurrence-${id.value}"),
        style = RecordStyle.ACTIVE,
    ) {
        SequenceStatus(sequence.runtime, sequence.state, displayTime) {
            if (row != null) {
                OccurrenceMenu(sequence, row, busy, controller, editorFocus, isSuspended) {
                    UpcomingStep(row.occurrence, row.activity.name, Modifier.describedByParent())
                    UpcomingTiming(row)
                }
            }
        }
        if (current) {
            OccurrenceMenu(sequence, row, busy, controller, editorFocus, isSuspended) {
                CurrentStep(sequence.runtime, row.occurrence, row.activity, baseline?.mainClock(tick), mainValue = null)
            }
        } else if (expandedActions(sequence.state).editCurrentValues) {
            Text(stringResource(R.string.daily_timing_unavailable))
        }
        PrimaryControls(sequence, draft, busy, controller)
        if (row != null) {
            row.commentIn(sequence)?.takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            RuntimeAddition(row)
            if (draft == null) {
                ValueSummary(row, null)
            } else if (row.activity.fields.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.padding(MaterialTheme.spacing.small)) {
                        CurrentValueEditor(row, draft, busy, controller, editorFocus, isSuspended)
                    }
                }
            }
        }
        sequence.runtime.snapshot.shortComment?.takeIf(String::isNotBlank)?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SequencePauseSummary(
    baseline: RuntimeDisplayBaseline?,
    tick: Long,
) {
    val paused = baseline?.pauseElapsed(tick)?.takeUnless { it.isZero } ?: return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium)) {
        DurationMetric(
            R.string.expanded_sequence_active_time,
            baseline.activeElapsed(tick),
            MaterialTheme.typography.labelMedium,
        )
        if (baseline.currentPauseElapsed(tick) != paused) {
            DurationMetric(R.string.expanded_sequence_pause_time, paused, MaterialTheme.typography.labelMedium)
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
    val execution = sequence.runtime.execution
    val previous = remember(execution) { execution.previousCompletedStep() }
    StepControls(
        sequence.state,
        execution.currentOccurrenceId,
        enabled = !inFlight,
        commands =
            StepCommands(
                pause = callbacks.wrap(controller::pause),
                resume = callbacks.wrap(controller::resume),
                finish = callbacks.wrap(controller::requestEndEarly),
                next = callbacks.wrap(controller::startNext),
                complete = callbacks.wrap(controller::completeCurrent),
                previous = previous?.let { callbacks.wrap(controller::previous) },
            ),
        valid = draft?.invalidNumberFields.isNullOrEmpty(),
    )
    ActivePauseNote(sequence.runtime)
}

@Composable
private fun OccurrenceRow(
    sequence: ExpandedLiveSequence,
    row: ExpandedLiveSequenceOccurrence,
    inFlight: Boolean,
    controller: ExpandedLiveSequenceController,
    editorFocus: EphemeralEditorFocus,
    isSuspended: () -> Boolean,
) {
    val style =
        when (row.occurrence.status) {
            RuntimeOccurrenceStatus.COMPLETED -> RecordStyle.STANDARD
            RuntimeOccurrenceStatus.DELETED_EXECUTION -> RecordStyle.ERROR
            else -> RecordStyle.UPCOMING
        }
    val highlight = row.completedHighlight()
    RecordList(
        modifier =
            Modifier
                .padding(horizontal = MaterialTheme.spacing.xLarge)
                .testTag("expanded-sequence-occurrence-${row.occurrence.id.value}"),
        style = style,
    ) {
        OccurrenceMenu(sequence, row, inFlight, controller, editorFocus, isSuspended) {
            OccurrenceContent(sequence, row, highlight)
        }
        if (row.occurrence.status != RuntimeOccurrenceStatus.DELETED_EXECUTION &&
            row.occurrence.status != RuntimeOccurrenceStatus.SKIPPED
        ) {
            ValueSummary(row, null, shownInHeading = highlight?.id)
        }
    }
}

@Composable
private fun OccurrenceContent(
    sequence: ExpandedLiveSequence,
    row: ExpandedLiveSequenceOccurrence,
    highlight: CompletedField?,
) {
    val step = row.occurrence
    val note = row.commentIn(sequence)
    val status = occurrenceState(step.status)
    if (step.status == RuntimeOccurrenceStatus.COMPLETED) {
        val child = row.childExecution
        val time =
            child?.completedAt?.let { end ->
                RecordedTime(child.startedAt, end, child.originalZoneId, child.endZoneId, child.activeDuration)
            }
        val summary = stepIndicators(step.repeatIteration, step.status, step.completionReason)
        CompletedContent(
            RecordedResult(
                row.activity.name,
                note,
                time,
                summary.joinToString(" · "),
                highlight?.text,
                highlight?.spoken,
            ),
            modifier = Modifier.semantics { heading() },
            reading = RecordReading.FACTS_ONLY,
        )
    } else {
        RecordLabel(
            row.activity.name,
            note,
            status,
            reading = RecordReading.FACTS_ONLY,
        )
        if (step.status == RuntimeOccurrenceStatus.NOT_STARTED) UpcomingTiming(row)
        step.repeatIteration?.let {
            Text(stringResource(R.string.history_repeat_iteration, it), style = MaterialTheme.typography.labelMedium)
        }
    }
    RuntimeAddition(row)
}

private fun ExpandedLiveSequenceOccurrence.commentIn(sequence: ExpandedLiveSequence) =
    sequence.runtime.stepComments[occurrence.id] ?: activity.shortComment

@Composable
private fun RuntimeAddition(row: ExpandedLiveSequenceOccurrence) {
    if (row.occurrence.isRuntimeAdded) {
        Text(stringResource(R.string.expanded_sequence_runtime_added), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun UpcomingTiming(row: ExpandedLiveSequenceOccurrence) {
    val spokenTiming = configuredTiming(row, spoken = true)
    Text(
        configuredTiming(row),
        modifier = Modifier.semantics { contentDescription = spokenTiming },
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Modifier.stepReading(
    row: ExpandedLiveSequenceOccurrence,
    state: ActiveSequenceState,
): Modifier {
    val current = row.occurrence.status == RuntimeOccurrenceStatus.CURRENT
    if (!current) {
        val actions = stringResource(R.string.expanded_sequence_row_actions, occurrenceIdentity(row))
        val status = occurrenceState(row.occurrence.status)
        return semantics {
            contentDescription = actions
            stateDescription = status
        }
    }
    // The current heading already identifies the step. Its pause also matters when entering from below.
    return if (state == ActiveSequenceState.PAUSED_CURRENT) {
        val paused = stringResource(R.string.daily_paused)
        semantics { stateDescription = paused }
    } else {
        this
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
    var edit by remember(sequence.runtime.execution.id, row.occurrence.id) { mutableStateOf(false) }
    val hasCommands = listOf(go, next, again).any { it }
    val show = callbacks.wrap { if (hasCommands) open = true else edit = true }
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
                .stepReading(row, sequence.state),
        ) { content() }
        LifeTracingDropdownMenu(expanded = open && !inFlight, onDismissRequest = { open = false }) {
            LifeTracingMenuItem(
                label = stringResource(R.string.live_comment),
                onClick =
                    callbacks.wrap {
                        open = false
                        edit = true
                    },
            )
            if (go) {
                LifeTracingMenuItem(
                    label = stringResource(R.string.expanded_sequence_go_now),
                    onClick = {
                        callbacks.runIfActive {
                            open = false
                            controller.requestGoNow(row.occurrence.id)
                        }
                    },
                )
            }
            if (next) {
                LifeTracingMenuItem(
                    label = stringResource(R.string.expanded_sequence_make_next),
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
                    LifeTracingMenuItem(
                        label =
                            stringResource(
                                R.string.expanded_sequence_do_again_placement,
                                placementLabel(placement),
                            ),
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
    val label = stringResource(R.string.expanded_sequence_draft_values)
    Text(label, style = MaterialTheme.typography.labelLarge)
    row.activity.fields.sortedBy(ActivitySnapshotField::position).forEach { field ->
        val input =
            SnapshotInput(
                field,
                draft.values[field.id],
                draft.numberTexts[field.id],
                field.id in draft.invalidNumberFields,
            )
        val tag = Modifier.testTag("expanded-sequence-current-value-${field.id.value}")
        val target =
            if (field.type ==
                CustomFieldType.CATEGORY
            ) {
                tag
            } else {
                tag.restoreEditorFocus(editorFocus, field.id.value, !inFlight, isSuspended)
            }
        SnapshotValueEditor(
            input,
            FieldEdits(
                enabled = !inFlight,
                input = { text ->
                    callbacks.runIfActive {
                        if (input.number) controller.editNumber(field.id, text) else controller.editText(field.id, text)
                    }
                },
                choose = { option -> callbacks.runIfActive { controller.editCategory(field.id, option) } },
                clear = callbacks.wrap { controller.markMissing(field.id) },
            ),
            modifier = target,
            clearModifier = Modifier.testTag("expanded-sequence-current-missing-${field.id.value}"),
            labelDescription =
                field.valueDescription(label, if (input.invalid) input.text else field.valueText(input.value)),
        )
    }
    if (row.activity.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING && row.activity.fields.isNotEmpty()) {
        LifeTracingSecondaryButton(
            enabled = !inFlight && draft.invalidNumberFields.isEmpty(),
            onClick = callbacks.wrap(controller::saveCurrentValues),
        ) { Text(stringResource(R.string.expanded_sequence_save_values)) }
    }
}

private data class CompletedField(
    val id: ActivitySnapshotFieldId,
    val text: String,
    val spoken: String,
)

@Composable
private fun ExpandedLiveSequenceOccurrence.completedHighlight(): CompletedField? {
    val field = activity.fields.firstOrNull { it.id == historyFieldId }
    val actual = childExecution?.values?.firstOrNull { it.snapshotFieldId == historyFieldId }
    if (occurrence.status != RuntimeOccurrenceStatus.COMPLETED || field == null || actual == null) return null
    val value = field.valueText(actual)
    return highlightText(field.localNameOverride ?: field.nameAtCreation, value, field.unit)?.let { text ->
        val spoken = field.valueDescription(stringResource(R.string.expanded_sequence_actual_values), value)
        CompletedField(field.id, text, spoken)
    }
}

@Composable
internal fun ValueSummary(
    row: ExpandedLiveSequenceOccurrence,
    draft: CurrentValueDraft?,
    shownInHeading: ActivitySnapshotFieldId? = null,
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
        if (field.id == shownInHeading) return@forEach
        val fieldName = field.caption()
        val value = field.valueText(values[field.id])
        val description = field.valueDescription(projectionLabel, value)
        Text(
            stringResource(R.string.field_value, fieldName, value),
            Modifier.testTag("expanded-sequence-value-${row.occurrence.id.value}-${field.id.value}").semantics {
                contentDescription = description
            },
        )
    }
}

@Composable
private fun ActivitySnapshotField.valueDescription(
    projection: String,
    value: String,
): String {
    val typeLabel =
        stringResource(
            when (type) {
                CustomFieldType.NUMBER -> R.string.activity_editor_number
                CustomFieldType.CATEGORY -> R.string.activity_editor_category
                CustomFieldType.TEXT -> R.string.activity_editor_text
            },
        )
    return stringResource(R.string.expanded_sequence_field_summary, projection, caption(), typeLabel, value)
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
            categoryOptions.singleOrNull { it.id == value.optionId }?.caption()
                ?: stringResource(R.string.field_missing)
        is TextExecutionValue -> value.value
        null -> stringResource(R.string.field_missing)
    }

@Composable
private fun configuredTiming(
    row: ExpandedLiveSequenceOccurrence,
    spoken: Boolean = false,
): String =
    when {
        row.activity.timeTrackingMode == TimeTrackingMode.TIMER ->
            stringResource(
                R.string.record_timer_target,
                row.activity.timerTarget?.accessibleDuration(spoken)
                    ?: stringResource(R.string.daily_timing_unavailable),
            )
        row.activity.timeTrackingMode == TimeTrackingMode.STOPWATCH ->
            stringResource(
                R.string.expanded_sequence_stopwatch,
            )
        else -> stringResource(R.string.expanded_sequence_no_live)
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
    val callbacks = rememberComposedActions()
    val dismiss = callbacks.wrap(controller::dismissConfirmation)
    val confirm = callbacks.wrap(controller::confirmPending)
    if (target == null) {
        SequenceEndConfirmation(sequence.runtime.snapshot.name, !state.commandInFlight, dismiss, confirm)
    } else {
        SequenceActionConfirmation(
            stringResource(R.string.expanded_sequence_confirm_jump_title),
            occurrenceIdentity(target),
            !state.commandInFlight,
            dismiss,
            confirm,
        ) { JumpEffects(sequence, target) }
    }
}

@Composable
internal fun SequenceEndConfirmation(
    name: String,
    enabled: Boolean,
    dismiss: () -> Unit,
    confirm: () -> Unit,
) {
    SequenceActionConfirmation(
        stringResource(R.string.expanded_sequence_confirm_end_title),
        name,
        enabled,
        dismiss,
        confirm,
    ) { Text(stringResource(R.string.expanded_sequence_confirm_detail)) }
}

@Composable
private fun SequenceActionConfirmation(
    title: String,
    subject: String,
    enabled: Boolean,
    dismiss: () -> Unit,
    confirm: () -> Unit,
    effects: @Composable () -> Unit,
) {
    RecordDialog(
        onDismissRequest = dismiss,
        title = title,
        content = { ConfirmationReview(subject) { effects() } },
        confirmButton = {
            LifeTracingTextButton(
                enabled = enabled,
                onClick = confirm,
            ) { Text(stringResource(R.string.expanded_sequence_confirm)) }
        },
        dismissButton = {
            LifeTracingTextButton(onClick = dismiss) {
                Text(stringResource(R.string.expanded_sequence_cancel))
            }
        },
    )
}

@Composable
private fun JumpEffects(
    sequence: ExpandedLiveSequence,
    target: ExpandedLiveSequenceOccurrence,
) {
    val skipped =
        remember(sequence.occurrences, target.occurrence.id) {
            sequence.occurrences.count {
                it.occurrence.status == RuntimeOccurrenceStatus.NOT_STARTED &&
                    it.occurrence.runtimePosition < target.occurrence.runtimePosition
            }
        }
    Text(
        stringResource(
            if (sequence.runtime.execution.currentOccurrenceId ==
                null
            ) {
                R.string.live_jump_wait
            } else {
                R.string.live_jump_current
            },
        ),
    )
    if (skipped > 0) Text(stringResource(R.string.live_jump_skipped, skipped))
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
                modifier = Modifier.verticalScroll(draft.scroll),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            ) {
                RecordDialogHeading(title)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                    placements.forEach { candidate ->
                        LifeTracingChoiceButton(
                            selected = candidate == placement,
                            onClick = { if (callbacks.active) placement = candidate },
                            enabled = !state.commandInFlight,
                        ) { Text(placementLabel(candidate)) }
                    }
                }
                RuntimeAddCatalog(state, canAdd, placement, controller, callbacks, dismiss)
                RecordDialogHeading(stringResource(R.string.library_new_activity))
                SaveToLibrarySwitch(draft.saveToLibrary, canAdd) { checked ->
                    callbacks.runIfActive { draft.saveToLibrary = checked }
                }
                EmbeddedActivityEditor(editorState, draft.editor, canAdd) { field ->
                    Modifier.restoreEditorFocus(draft.focus, field, canAdd, isSuspended)
                }
            }
        },
        confirmButton = {
            LifeTracingTextButton(
                enabled = canAdd && editorState.canUseDraft,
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
            LifeTracingTextButton(onClick = dismiss) { Text(stringResource(R.string.expanded_sequence_cancel)) }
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
internal fun CommandFailure(failure: ExpandedSequenceFailure) {
    FeedbackLabel(
        text =
            stringResource(
                when (failure) {
                    is ExpandedSequenceFailure.Rejected -> R.string.expanded_sequence_command_rejected
                    is ExpandedSequenceFailure.StaleTarget -> R.string.expanded_sequence_target_stale
                    is ExpandedSequenceFailure.Coordination -> R.string.expanded_sequence_coordination_failed
                },
            ),
        error = true,
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.xLarge),
    )
}

@Composable
private fun occurrenceIdentity(row: ExpandedLiveSequenceOccurrence): String =
    stringResource(
        R.string.expanded_sequence_occurrence_identity,
        row.activity.name,
        row.occurrence.runtimePosition + 1,
    )

private val ExpandedLiveSequenceState.feedbackMessage: Int?
    get() =
        when {
            readFailure != null -> R.string.expanded_sequence_read_failure
            commandInFlight -> R.string.expanded_sequence_command_in_flight
            loading -> R.string.expanded_sequence_refreshing
            else -> null
        }

@Composable
private fun RouteFeedback(
    state: ExpandedLiveSequenceState,
    controller: ExpandedLiveSequenceController,
) {
    val callbacks = rememberComposedActions()
    val message = state.feedbackMessage ?: return
    Column(Modifier.padding(horizontal = MaterialTheme.spacing.xLarge)) {
        FeedbackLabel(stringResource(message))
        if (state.readFailure != null) {
            LifeTracingTextButton(onClick = callbacks.wrap(controller::refresh), enabled = !state.loading) {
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
    val catalog = state.stepCatalog
    StepCatalogPicker(
        catalog,
        StepCatalogActions(
            browse = { location -> callbacks.runIfActive { controller.loadRuntimeAddCatalog(location) } },
            nextPage =
                callbacks.wrap {
                    if (controller.state.value.stepCatalog === catalog) {
                        if (catalog.page == null) {
                            controller.loadRuntimeAddCatalog()
                        } else {
                            controller.loadMoreRuntimeAddCatalog()
                        }
                    }
                },
        ),
        modifier = Modifier.testTag("expanded-sequence-add-catalog"),
        enabled = canAdd,
    ) { item, ordinal ->
        val mode = modeLabel(requireNotNull(item.activityMetadata).timeTrackingMode)
        val fact = item.compactFact()
        val spoken =
            if (item.mainValue == null &&
                item.activityMetadata?.timerTarget == null
            ) {
                mode
            } else {
                listOf(mode, fact.spoken).distinct().joinToString(", ")
            }
        val identity = stringResource(R.string.expanded_sequence_catalog_identity, item.name, spoken, ordinal)
        CatalogTap(
            identity,
            callbacks.wrap {
                if (controller.state.value.stepCatalog === catalog) {
                    controller.runtimeAddTemplate(
                        item.activityId,
                        placement,
                        expectedSequence = state.confirmedSequence,
                        onAdmitted = onDismiss,
                    )
                }
            },
            supportingText = fact.visible,
        )
    }
}

@Composable
private fun Duration.accessibleDuration(spoken: Boolean): String {
    if (!spoken) return durationText(this)
    return spokenDuration(this)
}
