@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList", "CyclomaticComplexMethod", "TooManyFunctions")

package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.semantics.stateDescription
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.ZoneOffset

@Composable
internal fun ActivityCorrectionEditor(
    detail: ActivityHistoryDetail,
    state: ActivityHistoryMutationState,
) {
    val draft = requireNotNull(state.draft)
    val enabled = !state.isMutating && LocalActivityCorrectionAdmission.current.canFocus()
    val initial = remember { FocusRequester() }
    val recovery = remember { FocusRequester() }
    CorrectionRecoveryTarget(initial)
    CorrectionEditorFocus(state, initial, recovery)
    val splitZones = draft.eventZoneId != draft.endZoneId
    if (!splitZones) Text(stringResource(R.string.history_event_zone, draft.eventZoneId.id))
    detail.root.activeDuration?.let { Text(stringResource(R.string.history_active_duration, durationText(it))) }
    if (detail.root.planEntryId == null) {
        draft.startedText?.let { started ->
            CorrectionTimeInput(
                started,
                ActivityHistoryMutationAction::EditStarted,
                endpointLabel(
                    R.string.history_correction_started,
                    draft.eventZoneId,
                    detail.root.startedAt,
                    detail,
                    splitZones,
                ),
                "history-correction-started",
                draft.eventZoneId,
                enabled,
                state.issue.takeIf { state.issueEndpoint == ActivityCorrectionEndpoint.STARTED },
                initial,
            )
            CorrectionOffsets(draft.startedOffsets, draft.startedOffset, true, enabled)
        }
        CorrectionTimeInput(
            draft.completedText,
            ActivityHistoryMutationAction::EditCompleted,
            endpointLabel(
                R.string.history_correction_completed,
                draft.endZoneId,
                detail.root.completedAt,
                detail,
                splitZones,
            ),
            "history-correction-completed",
            draft.endZoneId,
            enabled,
            state.issue.takeIf { state.issueEndpoint == ActivityCorrectionEndpoint.COMPLETED },
            initial.takeIf { draft.startedText == null },
        )
        CorrectionOffsets(draft.completedOffsets, draft.completedOffset, false, enabled)
    } else {
        Text(
            historyRootTimingInZone(
                detail.root.startedAt,
                detail.root.completedAt,
                detail.originalZoneId,
                detail.root.endZoneId,
            ),
        )
    }
    CorrectionInput(
        draft.shortComment,
        ActivityHistoryMutationAction::EditComment,
        stringResource(R.string.history_short_comment),
        "history-correction-comment",
        enabled,
        requester = initial.takeIf { detail.root.planEntryId != null },
    )
    detail.fields.forEach { field ->
        key(field.id) {
            CorrectionField(field, draft.values.getValue(field.id), state, enabled)
        }
    }
    state.issue?.let { MutationIssue(it) }
    if (state.isMutating) CorrectionStatus(R.string.history_saving)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        CorrectionButton(
            ActivityHistoryMutationAction.Cancel,
            stringResource(R.string.timeline_discard),
            "history-correction-cancel",
            enabled,
        )
        CorrectionButton(
            ActivityHistoryMutationAction.Save,
            stringResource(
                if (state.isMutating) {
                    R.string.history_saving
                } else if (state.issue ==
                    ActivityHistoryMutationIssue.SAVE_FAILURE
                ) {
                    R.string.history_correction_retry_save
                } else {
                    R.string.history_action_save
                },
            ),
            "history-correction-save",
            enabled,
            primary = true,
            requester = recovery,
        )
    }
}

@Composable
private fun CorrectionEditorFocus(
    state: ActivityHistoryMutationState,
    initial: FocusRequester,
    recovery: FocusRequester,
) {
    val admission by rememberUpdatedState(LocalActivityCorrectionAdmission.current)
    val window = LocalWindowInfo.current
    LaunchedEffect(state.draftGeneration) {
        withFrameNanos { }
        val enteredFromDetail = !state.directEditor && !state.isMutating
        if (enteredFromDetail && admission.canFocus() && window.isWindowFocused) {
            initial.requestFocus()
        }
    }
    LaunchedEffect(state.issue) {
        if (state.issue != null) {
            withFrameNanos { }
            if (admission.canFocus() && window.isWindowFocused) recovery.requestFocus()
        }
    }
}

@Composable
private fun endpointLabel(
    label: Int,
    zone: java.time.ZoneId,
    at: java.time.Instant?,
    detail: ActivityHistoryDetail,
    splitZones: Boolean,
): String {
    val start = detail.root.startedAt
    val endZone = detail.root.endZoneId ?: detail.originalZoneId
    val offsetChanges =
        start != null &&
            detail.originalZoneId.rules.getOffset(start) != endZone.rules.getOffset(detail.root.completedAt)
    return historicalEndpointLabel(label, zone, at, splitZones, offsetChanges)
}

@Composable
internal fun historicalEndpointLabel(
    label: Int,
    zone: java.time.ZoneId,
    at: java.time.Instant?,
    splitZones: Boolean,
    offsetChanges: Boolean,
): String {
    val context = if (splitZones) zone.id else ""
    val offset =
        at?.takeIf { offsetChanges }?.let {
            "UTC" +
                zone.rules
                    .getOffset(it)
                    .id
                    .replace("Z", "+00:00")
        }
    return listOfNotNull(stringResource(label), context.takeIf(String::isNotEmpty), offset).joinToString(" · ")
}

@Composable
private fun CorrectionTimeInput(
    value: String,
    action: (String) -> ActivityHistoryMutationAction,
    label: String,
    tag: String,
    zone: java.time.ZoneId,
    enabled: Boolean,
    issue: ActivityHistoryMutationIssue?,
    requester: FocusRequester?,
) {
    val input = LocalActivityCorrectionAdmission.current.input(action)
    val focus = requester?.let { Modifier.focusRequester(it) } ?: Modifier
    val message = issue?.let { stringResource(it.correctionMessage()) }
    TemporalInput(
        value,
        { input(it) },
        focus.testTag(tag).semantics { message?.let { error(it) } },
        { Text(label) },
        enabled,
        supportingText = issue?.let { { MutationIssue(it) } },
        acceptText = input,
        zone = zone,
    )
}

@Composable
private fun CorrectionInput(
    value: String,
    action: (String) -> ActivityHistoryMutationAction,
    label: String,
    tag: String,
    enabled: Boolean,
    issue: ActivityHistoryMutationIssue? = null,
    requester: FocusRequester? = null,
    presence: String? = null,
) {
    val input = LocalActivityCorrectionAdmission.current.input(action)
    val target = requester?.let { Modifier.focusRequester(it) } ?: Modifier
    LifeTracingOutlinedTextField(
        value,
        { input(it) },
        modifier =
            target.then(manualEntryInputTarget(enabled)).fillMaxWidth().testTag(tag).semantics {
                if (presence != null) stateDescription = presence
                setText { enabled && input(it.text) }
            },
        label = { Text(label) },
        enabled = enabled,
        isError = issue != null,
        supportingText = issue?.let { { MutationIssue(it) } },
    )
}

@Composable
private fun CorrectionField(
    field: ActivityHistoryField,
    draft: ActivityHistoryFieldDraft,
    state: ActivityHistoryMutationState,
    enabled: Boolean,
) {
    val presence =
        stringResource(
            when {
                draft.missing -> R.string.manual_history_missing_value
                field.type == CustomFieldType.TEXT && draft.text.isEmpty() -> R.string.manual_history_present_empty
                else -> R.string.manual_history_present_value
            },
        )
    val issue = state.issue.takeIf { state.issueFieldId == field.id }
    val owner = LocalActivityCorrectionAdmission.current
    val input =
        owner.input { text ->
            if (field.type == CustomFieldType.NUMBER) {
                ActivityHistoryMutationAction.EditNumber(field.id, text)
            } else {
                ActivityHistoryMutationAction.EditText(field.id, text)
            }
        }
    val options =
        field.categoryOptions.associate {
            it.id.value to
                owner.action(ActivityHistoryMutationAction.SelectCategory(field.id, it.id))
        }
    val setMissing = owner.action(ActivityHistoryMutationAction.SetMissing(field.id, !draft.missing))
    val value =
        when (field.type) {
            CustomFieldType.CATEGORY -> draft.selectedOptionId?.value
            CustomFieldType.NUMBER -> draft.numberText
            CustomFieldType.TEXT -> draft.text
        }.takeUnless { draft.missing }
    HistoryFieldInput(
        field.name + field.unit?.let { " ($it)" }.orEmpty(),
        field.type,
        field.categoryOptions.map {
            it.id.value to
                it.label
        },
        value,
        enabled,
        "history-correction-field-${field.id.value}",
        presence,
        issue?.let { stringResource(it.correctionMessage()) },
        input,
        { options[it]?.invoke() },
        { setMissing() },
        { "history-correction-option-$it" },
    )
}

@Composable
private fun CorrectionOffsets(
    offsets: List<ZoneOffset>,
    selected: ZoneOffset?,
    started: Boolean,
    enabled: Boolean,
) {
    if (offsets.size != 2) return
    val endpoint =
        stringResource(if (started) R.string.history_correction_started else R.string.history_correction_completed)
    offsets.forEachIndexed { index, offset ->
        key(offset) {
            val label =
                stringResource(
                    if (index ==
                        0
                    ) {
                        R.string.manual_history_first_occurrence
                    } else {
                        R.string.manual_history_second_occurrence
                    },
                    "UTC${if (offset == ZoneOffset.UTC) "+00:00" else offset.id}",
                )
            CorrectionButton(
                if (started) {
                    ActivityHistoryMutationAction.SelectStartedOffset(
                        offset,
                    )
                } else {
                    ActivityHistoryMutationAction.SelectCompletedOffset(offset)
                },
                label,
                "history-correction-${if (started) "started" else "completed"}-offset-$index",
                enabled,
                selected = offset == selected,
                description = stringResource(R.string.manual_history_choice_context, endpoint, label),
            )
        }
    }
}

@Composable
internal fun CorrectionOverlapWarning(state: ActivityHistoryMutationState) {
    val cancel = remember { FocusRequester() }
    CorrectionRecoveryTarget(cancel)
    val admission by rememberUpdatedState(LocalActivityCorrectionAdmission.current)
    val window = LocalWindowInfo.current
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (admission.canFocus() && window.isWindowFocused) cancel.requestFocus()
    }
    state.draft?.let { draft ->
        val start =
            draft.startedText?.let {
                (
                    resolveHistoricalLocalDateTime(
                        it,
                        draft.eventZoneId,
                        draft.startedOffset,
                    ) as? HistoricalLocalDateTimeResolution.Resolved
                )?.instant
            }
        val end =
            (
                resolveHistoricalLocalDateTime(draft.completedText, draft.endZoneId, draft.completedOffset)
                    as? HistoricalLocalDateTimeResolution.Resolved
            )?.instant
        if (end != null) Text(historyRootTimingInZone(start, end, draft.eventZoneId, draft.endZoneId))
    }
    CorrectionStatus(R.string.history_overlap_warning)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        CorrectionButton(
            ActivityHistoryMutationAction.CancelOverlap,
            stringResource(R.string.manual_history_cancel),
            "history-overlap-cancel",
            !state.isMutating,
            requester = cancel,
        )
        CorrectionButton(
            ActivityHistoryMutationAction.ProceedOverlap,
            stringResource(R.string.history_overlap_proceed),
            "history-overlap-proceed",
            !state.isMutating,
            primary = true,
        )
    }
}

@Composable
internal fun CorrectionButton(
    action: ActivityHistoryMutationAction,
    label: String,
    tag: String,
    enabled: Boolean = true,
    primary: Boolean = false,
    selected: Boolean? = null,
    description: String? = null,
    presence: String? = null,
    requester: FocusRequester? = null,
) {
    val owner = LocalActivityCorrectionAdmission.current
    val actionable = enabled && owner.canFocus()
    val click = owner.action(action)
    val modifier =
        historyFocusTarget(requester, actionable)
            .testTag(tag)
            .historyActionSemantics(
                click,
                description ?: label,
            ).semantics {
                if (description != null) contentDescription = description
                if (selected != null) {
                    this.selected = selected
                    role = Role.RadioButton
                }
                if (presence != null) stateDescription = presence
            }
    if (selected != null) {
        LifeTracingChoiceButton(selected, click, modifier.fillMaxWidth(), actionable) { Text(label) }
    } else if (primary) {
        LifeTracingPrimaryButton(click, modifier, actionable) { Text(label) }
    } else {
        LifeTracingSecondaryButton(click, modifier, actionable) { Text(label) }
    }
}

@Composable
private fun CorrectionStatus(resource: Int) {
    Text(stringResource(resource), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun CorrectionRecoveryTarget(requester: FocusRequester) {
    val focus = LocalHistoryFocus.current
    DisposableEffect(focus, requester) {
        focus.recoveryTarget = requester
        onDispose { if (focus.recoveryTarget === requester) focus.recoveryTarget = null }
    }
}
