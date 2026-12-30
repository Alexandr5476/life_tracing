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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.FeedbackLabel
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.OffsetChoices
import com.alexandr5476.lifetracing.ui.components.OffsetTarget
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.components.ValidationMessage
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.ZoneOffset

@Composable
internal fun ActivityCorrectionEditor(
    detail: ActivityHistoryDetail,
    state: ActivityHistoryMutationState,
    recovery: FocusRequester,
) {
    val draft = requireNotNull(state.draft)
    val enabled = !state.isMutating && !state.deleteConfirmation && LocalActivityCorrectionAdmission.current.canFocus()
    val initial = remember { FocusRequester() }
    if (!state.directEditor) CorrectionRecoveryTarget(initial)
    CorrectionEditorFocus(state, initial, recovery)
    val preview = remember(detail, draft) { draft.timePreview(detail) }
    val sections: @Composable () -> Unit = { ActivitySections(draft.pauses, preview.range, enabled) }
    val metrics = preview.range.activityMetrics(preview.duration, detail.pauses)
    if (detail.canEditTime) {
        RecordTiming(preview.range, metrics, between = sections) { point, label ->
            val start = point == RecordBoundary.STARTED
            CorrectionTimeInput(
                if (start) requireNotNull(draft.startedText) else draft.completedText,
                if (start) ActivityHistoryMutationAction::EditStarted else ActivityHistoryMutationAction::EditCompleted,
                label,
                if (start) "history-correction-started" else "history-correction-completed",
                if (start) draft.eventZoneId else draft.endZoneId,
                enabled,
                state.issue.takeIf { state.issueEndpoint == point },
                initial.takeIf { start || draft.startedText == null },
            )
            CorrectionOffsets(
                if (start) draft.startedOffsets else draft.completedOffsets,
                if (start) draft.startedOffset else draft.completedOffset,
                start,
                enabled,
            )
        }
    } else {
        RecordTiming(preview.range, metrics, between = sections)
    }
    CorrectionInput(
        draft.shortComment,
        ActivityHistoryMutationAction::EditComment,
        stringResource(R.string.history_short_comment),
        "history-correction-comment",
        enabled,
        requester = initial.takeUnless { detail.canEditTime },
    )
    draft.pauses.forEachIndexed { index, pause ->
        key(pause.source.id) {
            CorrectionInput(
                pause.comment,
                { ActivityHistoryMutationAction.EditPause(pause.source.id, PausePart.COMMENT, it) },
                stringResource(R.string.pause_comment_label, index + 1),
                "history-pause-${pause.source.id.value}-comment",
                enabled,
            )
        }
    }
    draft.fields(detail).forEach { field ->
        key(field.id) {
            CorrectionField(field, draft.values.getValue(field.id), state, enabled)
        }
    }
    if (!state.deleteConfirmation) {
        val timeError = detail.canEditTime && state.issueEndpoint != null
        val formError = state.issue?.takeIf { !timeError && state.issueFieldId == null }
        ValidationMessage(formError?.let { stringResource(it.correctionMessage()) })
        if (state.isMutating) CorrectionStatus(R.string.history_saving)
    }
}

@Composable
internal fun ActivityEditActions(
    detail: ActivityHistoryDetail,
    state: ActivityHistoryMutationState,
    deleteFocus: FocusRequester,
    recovery: FocusRequester,
) {
    val owner = LocalActivityCorrectionAdmission.current
    val enabled = !state.isMutating && owner.canFocus()
    val saveLabel =
        stringResource(
            when {
                state.isMutating -> R.string.history_saving
                state.issue == ActivityHistoryMutationIssue.SAVE_FAILURE -> R.string.history_correction_retry_save
                else -> R.string.history_action_save
            },
        )
    val discard = owner.action(ActivityHistoryMutationAction.Cancel)
    val save = owner.action(ActivityHistoryMutationAction.Save)
    HistoryEditActions(
        state.unsavedChanges,
        EditAction(
            discard,
            historyFocusTarget(enabled = enabled)
                .testTag("history-correction-cancel")
                .historyActionSemantics(discard, stringResource(R.string.timeline_discard)),
            enabled,
        ),
        EditAction(
            save,
            historyFocusTarget(recovery, enabled)
                .testTag("history-correction-save")
                .historyActionSemantics(save, saveLabel),
            enabled,
        ),
        saveLabel,
    ) { ActivityDeletionButton(detail, state, deleteFocus) }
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
        if (state.issue != null && state.unsavedChanges) {
            withFrameNanos { }
            if (admission.canFocus() && window.isWindowFocused) recovery.requestFocus()
        }
    }
}

private data class CorrectionTimePreview(
    val range: HistoricalRange,
    val duration: Duration?,
)

private fun ActivityHistoryCorrectionDraft.timePreview(detail: ActivityHistoryDetail): CorrectionTimePreview {
    val start = startedText?.let { resolveHistoricalLocalDateTime(it, eventZoneId, startedOffset) }
    val end = resolveHistoricalLocalDateTime(completedText, endZoneId, completedOffset)
    val first = (start as? HistoricalLocalDateTimeResolution.Resolved)?.instant
    val last = (end as? HistoricalLocalDateTimeResolution.Resolved)?.instant
    val root = detail.root
    val range = HistoricalRange(first ?: root.startedAt, last ?: root.completedAt, eventZoneId, endZoneId)
    val duration =
        when {
            first == null || last == null || root.activeDuration == null -> null
            first == root.startedAt && last == root.completedAt && pauses.isEmpty() -> root.activeDuration
            else -> pauses.preview(first, last)?.active
        }
    return CorrectionTimePreview(range, duration)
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
        focus.testTag(tag),
        { Text(label) },
        enabled,
        validation = message,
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
    requester: FocusRequester? = null,
) {
    val input = LocalActivityCorrectionAdmission.current.input(action)
    val target = requester?.let { Modifier.focusRequester(it) } ?: Modifier
    LifeTracingOutlinedTextField(
        value,
        { input(it) },
        modifier =
            target.then(manualEntryInputTarget(enabled)).fillMaxWidth().testTag(tag).semantics {
                setText { enabled && input(it.text) }
            },
        label = label,
        enabled = enabled,
    )
}

@Composable
private fun CorrectionField(
    field: ActivityHistoryField,
    draft: ActivityHistoryFieldDraft,
    state: ActivityHistoryMutationState,
    enabled: Boolean,
) {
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
        }
    FactValueField(
        FactInput(
            fieldCaption(field.name, field.unit),
            field.type,
            field.categoryOptions.map { it.id.value to it.label },
            value.takeUnless { draft.missing },
            issue?.let { stringResource(it.correctionMessage()) },
            missing = draft.missing,
            retained = value,
        ),
        FieldTargets("history-correction-field-${field.id.value}") { "history-correction-option-$it" },
        EntryFieldActions(enabled, input, { options[it]?.invoke() }, { setMissing() }),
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
    val owner = LocalActivityCorrectionAdmission.current
    val actionable = enabled && owner.canFocus()
    OffsetChoices(endpoint, offsets, selected, actionable) { index, offset, description ->
        val command =
            if (started) {
                ActivityHistoryMutationAction.SelectStartedOffset(offset)
            } else {
                ActivityHistoryMutationAction.SelectCompletedOffset(offset)
            }
        val click = owner.action(command)
        OffsetTarget(
            historyFocusTarget(null, actionable)
                .testTag("history-correction-${if (started) "started" else "completed"}-offset-$index")
                .historyActionSemantics(click, description),
            click,
        )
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
        )
    }
}

@Composable
internal fun CorrectionButton(
    action: ActivityHistoryMutationAction,
    label: String,
    tag: String,
    enabled: Boolean = true,
    requester: FocusRequester? = null,
) {
    val owner = LocalActivityCorrectionAdmission.current
    val actionable = enabled && owner.canFocus()
    val click = owner.action(action)
    val modifier =
        historyFocusTarget(requester, actionable)
            .testTag(tag)
            .historyActionSemantics(click, label)
    val role =
        when (action) {
            ActivityHistoryMutationAction.Save,
            ActivityHistoryMutationAction.ProceedOverlap,
            -> HistoryActionRole.CONFIRM
            else -> HistoryActionRole.OTHER
        }
    HistoryActionButton(
        role,
        click,
        modifier,
        actionable,
    ) { Text(label) }
}

@Composable
private fun CorrectionStatus(resource: Int) {
    FeedbackLabel(stringResource(resource))
}

@Composable
private fun CorrectionRecoveryTarget(requester: FocusRequester) {
    val focus = LocalHistoryFocus.current
    DisposableEffect(focus, requester) {
        focus.recoveryTarget = requester
        onDispose { if (focus.recoveryTarget === requester) focus.recoveryTarget = null }
    }
}
