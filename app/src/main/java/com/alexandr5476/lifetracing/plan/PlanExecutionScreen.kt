@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList", "MagicNumber", "MaxLineLength", "TooManyFunctions")

package com.alexandr5476.lifetracing.plan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOption
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.FocusedPlanAction
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.history.HistoricalLocalDateTimeResolution
import com.alexandr5476.lifetracing.history.resolveHistoricalLocalDateTime
import com.alexandr5476.lifetracing.launcher.LauncherCommit
import com.alexandr5476.lifetracing.launcher.PreflightCard
import com.alexandr5476.lifetracing.launcher.SequenceStartInputs
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.CatalogTap
import com.alexandr5476.lifetracing.ui.components.CategoryCheckbox
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingDropdownMenu
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.StartOptionsButton
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.components.asCheckboxOptions
import com.alexandr5476.lifetracing.ui.occurrenceLabel
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.ZoneOffset

@Composable
internal fun PlanExecutionRoute(
    session: PlanExecutionRouteSession,
    onBack: () -> Unit,
    onReloadOrigin: () -> Unit,
    onCommitted: (LauncherCommit) -> Unit,
    isRouteVisible: Boolean = true,
) {
    val state by session.controller.state.collectAsState()
    PendingScreenRead(state.prepared == PlanExecutionLoad.Loading)
    val exit = {
        if (state.command == PlanExecutionCommandState.Stale) {
            onReloadOrigin()
        } else {
            session.exitPolicy.requestExit(session.controller, onBack, onCommitted)
        }
    }
    BackHandler(enabled = isRouteVisible) {
        if (session.editingTime &&
            state.command == PlanExecutionCommandState.Idle
        ) {
            session.closeTimeEntry()
        } else {
            exit()
        }
    }
    LaunchedEffect(state.command) { session.exitPolicy.onCommand(state.command, onCommitted) }
    val prepared = (state.prepared as? PlanExecutionLoad.Content)?.value
    LaunchedEffect(prepared) {
        val activity = (prepared?.action?.snapshot as? FocusedPlanAction.Snapshot.Activity)?.value
        if (activity != null) session.prepareQuickDraft(activity)
    }
    PlanExecutionScreen(state, session, exit, onReloadOrigin, isRouteVisible)
}

@Composable
internal fun PlanExecutionScreen(
    state: PlanExecutionState,
    session: PlanExecutionRouteSession,
    onBack: () -> Unit,
    onReloadOrigin: () -> Unit,
    isRouteVisible: Boolean = true,
) {
    val backFocus = remember(session) { FocusRequester() }
    val timeEntryOpen = session.editingTime
    LaunchedEffect(session, isRouteVisible) {
        if (isRouteVisible && !timeEntryOpen) backFocus.requestFocus()
    }
    var hadTimeEntry by remember(session) { mutableStateOf(false) }
    LaunchedEffect(timeEntryOpen) {
        if (isRouteVisible && hadTimeEntry && !timeEntryOpen) backFocus.requestFocus()
        hadTimeEntry = timeEntryOpen
    }
    LifeTracingAccessibleTargets {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier
                    .fillMaxSize()
                    .semantics { isTraversalGroup = true }
                    .verticalScroll(rememberScrollState())
                    .padding(MaterialTheme.spacing.xLarge),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large),
            ) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        stringResource(R.string.plan_execution_title),
                        modifier =
                            Modifier
                                .testTag(
                                    "plan-execution-heading",
                                ).focusRequester(backFocus)
                                .focusable()
                                .semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
                when (val prepared = state.prepared) {
                    PlanExecutionLoad.Loading ->
                        if (state.command !=
                            PlanExecutionCommandState.Stale
                        ) {
                            StatusText(stringResource(R.string.plan_execution_loading))
                        }
                    is PlanExecutionLoad.Failure ->
                        FailureCard(R.string.plan_execution_load_failed) {
                            session.controller.retryPreparation()
                        }
                    is PlanExecutionLoad.Content ->
                        if (state.command !is PlanExecutionCommandState.Conflict &&
                            state.command !is PlanExecutionCommandState.Preflight
                        ) {
                            PreparedContent(prepared.value, state.command, session)
                        }
                }
                val selectedName =
                    (state.prepared as? PlanExecutionLoad.Content)
                        ?.value
                        ?.action
                        ?.snapshot
                        ?.title
                CommandContent(state.command, session.controller, selectedName, onBack, onReloadOrigin)
            }
        }
    }
}

@Composable
private fun PreparedContent(
    prepared: PreparedPlanExecution,
    command: PlanExecutionCommandState,
    session: PlanExecutionRouteSession,
) {
    val idle = command == PlanExecutionCommandState.Idle
    FrozenPlanContext(prepared.action)
    when (val snapshot = prepared.action.snapshot) {
        is FocusedPlanAction.Snapshot.Activity -> {
            snapshot.value.shortComment
                ?.takeIf(String::isNotBlank)
                ?.let { Text(it) }
            if (session.timeDraft != null) {
                TimeEntryEditor(snapshot.value, session, command)
            } else {
                if (!prepared.isLive) {
                    NoLiveEditor(snapshot.value, session, idle)
                } else {
                    LifeTracingPrimaryButton(
                        enabled = idle,
                        onClick = session.controller::launch,
                        modifier = Modifier.testTag("plan-execution-submit"),
                    ) {
                        Text(stringResource(R.string.plan_start_action))
                    }
                }
                LifeTracingSecondaryButton(
                    onClick = { session.openTimeEntry(snapshot.value) },
                    enabled = idle,
                    modifier = Modifier.testTag("plan-execution-time-entry"),
                ) { Text(stringResource(R.string.plan_time_entry_action)) }
            }
        }
        is FocusedPlanAction.Snapshot.Sequence -> {
            snapshot.value.shortComment
                ?.takeIf(String::isNotBlank)
                ?.let { Text(it) }
            SequencePlanStart(snapshot.value.name, command, session)
        }
    }
}

@Composable
private fun SequencePlanStart(
    name: String,
    command: PlanExecutionCommandState,
    session: PlanExecutionRouteSession,
) {
    val draft = session.sequenceDraft
    val idle = command == PlanExecutionCommandState.Idle
    if (draft == null) {
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            LifeTracingPrimaryButton(
                enabled = idle,
                onClick = session.controller::launch,
                modifier = Modifier.testTag("plan-execution-submit"),
            ) { Text(stringResource(R.string.plan_start_action)) }
            StartOptionsButton(
                CatalogTap(
                    stringResource(R.string.launcher_sequence_options_for, name),
                    session::openSequenceOptions,
                    Modifier.testTag("plan-sequence-options"),
                ),
                idle,
            )
        }
        return
    }
    val editable =
        idle || command == PlanExecutionCommandState.ZoneChanged || command is PlanExecutionCommandState.Rejected
    SequenceStartInputs(
        draft,
        editable,
        session::editSequenceStart,
        session::editSequenceElapsed,
        session::chooseSequenceOffset,
    )
    if (command == PlanExecutionCommandState.ZoneChanged) {
        StatusText(stringResource(R.string.plan_time_entry_zone_changed))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        LifeTracingPrimaryButton(
            enabled = editable,
            onClick = { session.submitSequence(draft) },
            modifier = Modifier.testTag("launcher-options-save"),
        ) { Text(stringResource(R.string.plan_start_action)) }
        LifeTracingSecondaryButton(
            onClick = session::closeTimeEntry,
            enabled = editable,
            modifier = Modifier.testTag("plan-sequence-cancel"),
        ) { Text(stringResource(R.string.launcher_cancel)) }
    }
}

private val FocusedPlanAction.Snapshot.title: String
    get() =
        when (this) {
            is FocusedPlanAction.Snapshot.Activity -> value.name
            is FocusedPlanAction.Snapshot.Sequence -> value.name
        }

@Composable
private fun FrozenPlanContext(action: FocusedPlanAction) {
    val title = action.snapshot.title
    Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    FrozenPlanStatus(action.identity.status)
    Text(
        stringResource(
            when (val snapshot = action.snapshot) {
                is FocusedPlanAction.Snapshot.Sequence -> R.string.plan_execution_sequence
                is FocusedPlanAction.Snapshot.Activity -> snapshot.value.timeTrackingMode.planModeLabel()
            },
        ),
    )
    FrozenTargetContext(action.identity.target)
    Text(action.sourceState.sourceLabel())
}

@Composable
private fun FrozenPlanStatus(status: PlanEntryStatus) {
    val label =
        stringResource(
            when (status) {
                PlanEntryStatus.PLANNED -> R.string.plan_planned
                PlanEntryStatus.FULFILLED -> R.string.plan_fulfilled
                PlanEntryStatus.CANCELLED -> R.string.daily_plan_cancelled
            },
        )
    Text(stringResource(R.string.plan_execution_status, label))
}

@Composable
private fun FrozenTargetContext(target: PlanTarget) {
    if (target !is PlanTarget.Month) Text(target.scheduleLabel())
}

@Composable
private fun NoLiveEditor(
    snapshot: ActivityConfigSnapshot,
    session: PlanExecutionRouteSession,
    enabled: Boolean,
) {
    val draft = session.quickDraft ?: return
    PlanValuesEditor(snapshot, draft, session, enabled)
    LifeTracingPrimaryButton(
        enabled = enabled && draft.invalid.isEmpty(),
        onClick = { session.controller.launch(draft.overrides(snapshot.fields)) },
        modifier = Modifier.testTag("plan-execution-submit"),
    ) { Text(stringResource(R.string.plan_complete_action)) }
}

@Composable
private fun PlanValuesEditor(
    snapshot: ActivityConfigSnapshot,
    draft: PlanQuickCompletionDraft,
    session: PlanExecutionRouteSession,
    enabled: Boolean,
) {
    snapshot.fields
        .sortedWith(compareByDescending<ActivitySnapshotField> { it.isMainValue }.thenBy { it.position })
        .forEach { field ->
            val fieldLabel = field.accessibleLabel()
            val valueState =
                stringResource(
                    when {
                        field.id in draft.invalid -> R.string.plan_time_entry_invalid_number
                        draft.values[field.id] == null -> R.string.plan_execution_missing
                        field.id !in draft.changed -> R.string.launcher_value_default
                        else -> R.string.launcher_value_edited
                    },
                )
            when (field.type) {
                CustomFieldType.NUMBER ->
                    LifeTracingOutlinedTextField(
                        value = draft.numberTexts[field.id].orEmpty(),
                        onValueChange = { session.editNumber(field, it) },
                        modifier =
                            Modifier.fillMaxWidth().semantics { stateDescription = valueState }.testTag(
                                "plan-value-${field.id.value}",
                            ),
                        label = { Text(fieldLabel) },
                        supportingText = {
                            if (field.id in draft.invalid) Text(stringResource(R.string.plan_time_entry_invalid_number))
                        },
                        isError = field.id in draft.invalid,
                        enabled = enabled,
                    )
                CustomFieldType.TEXT ->
                    LifeTracingOutlinedTextField(
                        value = (draft.values[field.id] as? TextExecutionValue)?.value.orEmpty(),
                        onValueChange = { session.editText(field, it) },
                        modifier =
                            Modifier.fillMaxWidth().semantics { stateDescription = valueState }.testTag(
                                "plan-value-${field.id.value}",
                            ),
                        label = { Text(fieldLabel) },
                        enabled = enabled,
                    )
                CustomFieldType.CATEGORY -> CategoryEditor(field, draft.values[field.id], valueState, enabled, session)
            }
            TextButton(
                onClick = { session.markMissing(field) },
                enabled = enabled,
                modifier = Modifier.testTag("plan-missing-${field.id.value}"),
            ) { Text(stringResource(R.string.plan_execution_field_missing, fieldLabel)) }
        }
}

@Composable
private fun TimeEntryEditor(
    snapshot: ActivityConfigSnapshot,
    session: PlanExecutionRouteSession,
    command: PlanExecutionCommandState,
) {
    val draft = session.timeDraft ?: return
    val editable =
        command is PlanExecutionCommandState.Idle ||
            command is PlanExecutionCommandState.Overlap ||
            command is PlanExecutionCommandState.Rejected ||
            command is PlanExecutionCommandState.Conflict ||
            command == PlanExecutionCommandState.ExpiredFinish ||
            command == PlanExecutionCommandState.ZoneChanged
    val firstFocus = remember(session) { FocusRequester() }
    val firstInView = remember(session) { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        firstInView.bringIntoView()
        firstFocus.requestFocus()
    }
    Text(
        stringResource(R.string.plan_time_entry_title),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    Text(stringResource(R.string.plan_time_entry_zone, draft.zoneId.id))
    if (snapshot.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING) {
        TemporalInput(
            value = draft.startedText,
            onValueChange = session::editStarted,
            enabled = editable,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRequester(
                        firstFocus,
                    ).bringIntoViewRequester(firstInView)
                    .testTag("plan-time-start"),
            label = { Text(stringResource(R.string.plan_time_entry_start)) },
            zone = draft.zoneId,
        )
        TimeOffsetChoices(draft.startedText, draft.zoneId, draft.startedOffset, editable, true, session)
    }
    TemporalInput(
        value = draft.completedText,
        onValueChange = session::editCompleted,
        enabled = editable,
        modifier =
            Modifier
                .fillMaxWidth()
                .then(
                    if (snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                        Modifier.focusRequester(firstFocus).bringIntoViewRequester(firstInView)
                    } else {
                        Modifier
                    },
                ).testTag("plan-time-end"),
        label = {
            Text(
                stringResource(
                    if (snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                        R.string.plan_time_entry_completion
                    } else {
                        R.string.plan_time_entry_optional_end
                    },
                ),
            )
        },
        zone = draft.zoneId,
        optional = snapshot.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING,
    )
    if (draft.completedText.isNotBlank()) {
        TimeOffsetChoices(draft.completedText, draft.zoneId, draft.completedOffset, editable, false, session)
    }
    TimeEntryIssueMessage(draft, command, session, editable)
    session.quickDraft?.let { PlanValuesEditor(snapshot, it, session, editable) }
    if (command is PlanExecutionCommandState.Overlap) {
        StatusText(
            stringResource(
                R.string.plan_execution_overlap_interval,
                HistoricalRange(
                    requireNotNull(command.request.startedAt),
                    requireNotNull(command.request.completedAt),
                    command.request.zoneId,
                ).details(LocalConfiguration.current.locales[0], seconds = true),
            ),
        )
        LifeTracingPrimaryButton(
            enabled = editable,
            onClick = { session.submitTimeEntry(snapshot, true) },
            modifier = Modifier.testTag("plan-time-confirm-overlap"),
        ) { Text(stringResource(R.string.plan_time_entry_confirm)) }
        LifeTracingSecondaryButton(onClick = session.controller::resetTimeEntryIssue, enabled = editable) {
            Text(stringResource(R.string.plan_execution_cancel_overlap))
        }
    } else {
        LifeTracingPrimaryButton(
            enabled = editable && session.quickDraft?.invalid?.isEmpty() == true,
            onClick = { session.submitTimeEntry(snapshot) },
            modifier = Modifier.testTag("plan-time-save"),
        ) { Text(stringResource(R.string.plan_time_entry_save)) }
    }
}

@Composable
private fun TimeOffsetChoices(
    text: String,
    zone: java.time.ZoneId,
    selected: ZoneOffset?,
    enabled: Boolean,
    started: Boolean,
    session: PlanExecutionRouteSession,
) {
    val resolution = resolveHistoricalLocalDateTime(text, zone, null)
    val offsets = (resolution as? HistoricalLocalDateTimeResolution.Ambiguous)?.offsets ?: return
    val context = stringResource(if (started) R.string.plan_time_entry_start else R.string.plan_time_entry_completion)
    Text(stringResource(R.string.plan_execution_offset_prompt, context))
    offsets.forEachIndexed { index, offset ->
        LifeTracingChoiceButton(
            selected = selected == offset,
            enabled = enabled,
            onClick = {
                if (started) session.selectStartedOffset(offset) else session.selectCompletedOffset(offset)
            },
            modifier =
                Modifier
                    .semantics { this.selected = selected == offset }
                    .testTag("plan-time-" + (if (started) "start" else "end") + "-offset-" + index),
        ) {
            val offsetLabel = stringResource(R.string.plan_execution_offset, context, offset.occurrenceLabel(index))
            Text(
                if (selected == offset) {
                    stringResource(R.string.plan_time_entry_selected_offset, offsetLabel)
                } else {
                    offsetLabel
                },
            )
        }
    }
}

@Composable
private fun TimeEntryIssueMessage(
    draft: PlanTimeEntryDraft,
    command: PlanExecutionCommandState,
    session: PlanExecutionRouteSession,
    editable: Boolean,
) {
    val issue =
        draft.issue ?: if (command == PlanExecutionCommandState.ZoneChanged) PlanTimeEntryIssue.ZONE_CHANGED else null
    issue?.let {
        StatusText(stringResource(it.label()))
        if (it == PlanTimeEntryIssue.ZONE_CHANGED) {
            LifeTracingSecondaryButton(
                onClick = session::reviewDeviceZone,
                enabled = editable,
            ) { Text(stringResource(R.string.plan_time_entry_review_zone)) }
        }
    }
}

private fun PlanTimeEntryIssue.label(): Int =
    when (this) {
        PlanTimeEntryIssue.INVALID_TIME -> R.string.plan_time_entry_invalid
        PlanTimeEntryIssue.NONEXISTENT_TIME -> R.string.plan_time_entry_nonexistent
        PlanTimeEntryIssue.AMBIGUOUS_START -> R.string.plan_execution_ambiguous_start
        PlanTimeEntryIssue.AMBIGUOUS_END -> R.string.plan_execution_ambiguous_end
        PlanTimeEntryIssue.FUTURE -> R.string.plan_time_entry_future
        PlanTimeEntryIssue.REVERSED -> R.string.plan_time_entry_reversed
        PlanTimeEntryIssue.EXPIRED_FINISH -> R.string.plan_time_entry_expired_finish
        PlanTimeEntryIssue.ZONE_CHANGED -> R.string.plan_time_entry_zone_changed
        PlanTimeEntryIssue.INVALID_NUMBER -> R.string.plan_time_entry_invalid_number
    }

@Composable
private fun CategoryEditor(
    field: ActivitySnapshotField,
    value: ActivityExecutionFieldValue?,
    valueState: String,
    enabled: Boolean,
    session: PlanExecutionRouteSession,
) {
    var open by remember(field.id) { mutableStateOf(false) }
    val selected = (value as? CategoryExecutionValue)?.optionId
    val label = field.accessibleLabel()
    val checkbox = field.categoryOptions.asCheckboxOptions { it.label() }
    if (checkbox != null) {
        CategoryCheckbox(label, selected?.let { it == checkbox.yes.id }, enabled) {
            session.editCategory(field, if (it) checkbox.yes.id else checkbox.no.id)
        }
        return
    }
    Box {
        LifeTracingSecondaryButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.semantics { stateDescription = valueState }.testTag("plan-value-${field.id.value}"),
        ) {
            Text(
                stringResource(
                    R.string.plan_execution_category_value,
                    label,
                    field.categoryOptions.singleOrNull { it.id == selected }?.label()
                        ?: stringResource(R.string.plan_execution_missing),
                ),
            )
        }
        LifeTracingDropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = {
                    val missing = stringResource(R.string.plan_execution_field_missing, label)
                    Text(
                        if (selected == null) {
                            stringResource(R.string.plan_execution_selected_category, missing)
                        } else {
                            missing
                        },
                    )
                },
                modifier =
                    Modifier.minimumInteractiveComponentSize().semantics {
                        this.selected =
                            selected == null
                    },
                onClick = {
                    open = false
                    session.markMissing(field)
                },
            )
            field.categoryOptions.sortedBy { it.position }.forEach { option ->
                DropdownMenuItem(
                    text = {
                        val optionLabel =
                            stringResource(R.string.plan_execution_category_value, label, option.label())
                        Text(
                            if (selected == option.id) {
                                stringResource(R.string.plan_execution_selected_category, optionLabel)
                            } else {
                                optionLabel
                            },
                        )
                    },
                    modifier =
                        Modifier.minimumInteractiveComponentSize().semantics {
                            this.selected =
                                selected == option.id
                        },
                    onClick = {
                        open = false
                        session.editCategory(field, option.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun CommandContent(
    command: PlanExecutionCommandState,
    controller: PlanExecutionController,
    selectedName: String?,
    cancel: () -> Unit,
    reload: () -> Unit,
) {
    when (command) {
        PlanExecutionCommandState.Idle -> Unit
        is PlanExecutionCommandState.Checking -> MessageCard(R.string.plan_execution_checking)
        is PlanExecutionCommandState.Preflight -> PreflightCard(command, selectedName, cancel)
        is PlanExecutionCommandState.Overlap -> Unit
        is PlanExecutionCommandState.Committing -> MessageCard(R.string.plan_execution_committing)
        PlanExecutionCommandState.Stale ->
            FailureCard(R.string.plan_execution_stale, R.string.plan_execution_reload, reload)
        is PlanExecutionCommandState.Conflict ->
            com.alexandr5476.lifetracing.launcher.LiveSwitchCard(
                controller.liveSwitchPreviews,
                selectedName,
                controller::confirmSwitch,
            )
        is PlanExecutionCommandState.Rejected ->
            FailureCard(
                R.string.plan_execution_rejected,
                action = controller::retryPreparation,
            )
        PlanExecutionCommandState.ExpiredFinish -> MessageCard(R.string.plan_time_entry_expired_finish)
        PlanExecutionCommandState.ZoneChanged -> Unit
        is PlanExecutionCommandState.Committed -> MessageCard(R.string.plan_execution_committed)
        is PlanExecutionCommandState.CommittedCoordinationFailure ->
            MessageCard(R.string.plan_execution_committed_coordination)
    }
}

@Composable
private fun StatusText(message: String) {
    Text(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun ActivitySnapshotField.accessibleLabel(): String =
    if (isMainValue) stringResource(R.string.plan_execution_main_value, label()) else label()

@Composable
private fun FailureCard(
    message: Int,
    actionLabel: Int = R.string.plan_execution_retry,
    action: () -> Unit,
) = MessageCard(message) {
    LifeTracingSecondaryButton(onClick = action) { Text(stringResource(actionLabel)) }
}

@Composable
private fun MessageCard(
    message: Int,
    vararg formatArgs: Any,
    content: @Composable () -> Unit = {},
) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(
            Modifier.padding(MaterialTheme.spacing.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            StatusText(stringResource(message, *formatArgs))
            content()
        }
    }
}

private fun ActivitySnapshotField.label(): String =
    listOfNotNull(localNameOverride ?: nameAtCreation, unit).joinToString(" ")

private fun ActivitySnapshotCategoryOption.label(): String = localLabelOverride ?: labelAtCreation
