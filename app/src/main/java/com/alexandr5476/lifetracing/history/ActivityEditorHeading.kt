@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.history

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.components.AdaptiveActionRow
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import com.alexandr5476.lifetracing.ui.components.ScreenHeading
import com.alexandr5476.lifetracing.ui.components.readingFocus

@Composable
internal fun ActivityEditorHeading(
    state: ActivityHistoryMutationState,
    replacements: HistoryReplacementSource?,
) {
    val detail = (state.load as? HistoryDetailLoad.Content)?.value
    val title =
        state.draft
            ?.replacement
            ?.snapshot
            ?.name ?: detail?.root?.title
            ?: stringResource(R.string.daily_completed)
    val modifier =
        historyFocusTarget(LocalHistoryFocus.current.back, !state.isMutating)
            .testTag("history-heading")
            .readingFocus()
    val editing = state.draft != null && !state.overlapWarning
    // Keep the same focus node while the asynchronous read introduces the action.
    AdaptiveActionRow(label = { ScreenHeading(title, modifier) }) {
        if (detail != null && replacements != null && editing) {
            ReplaceActivityAction(detail, replacements, state)
        }
    }
}

@Composable
private fun ReplaceActivityAction(
    detail: ActivityHistoryDetail,
    replacements: HistoryReplacementSource,
    state: ActivityHistoryMutationState,
) {
    val owner = LocalActivityCorrectionAdmission.current
    var choosing by rememberSaveable(detail.root.executionId.value, state.draftGeneration) { mutableStateOf(false) }
    LifeTracingTextButton(
        onClick = owner.back { choosing = true },
        enabled = !state.isMutating && !state.deleteConfirmation && owner.canFocus(),
        modifier = historyFocusTarget().testTag("history-replace"),
    ) { Text(stringResource(R.string.history_replace)) }
    if (choosing) {
        ReplacementDialog(detail, replacements) { choosing = false }
    }
}

@Composable
private fun ReplacementDialog(
    detail: ActivityHistoryDetail,
    replacements: HistoryReplacementSource,
    close: () -> Unit,
) {
    val owner = LocalActivityCorrectionAdmission.current
    RecordDialog(
        stringResource(R.string.history_step_replace),
        onDismissRequest = close,
        confirmButton = {},
        dismissButton = {
            LifeTracingTextButton(onClick = close) { Text(stringResource(R.string.launcher_cancel)) }
        },
    ) {
        HistoryActivityPicker(
            replacements.choices,
            replacements.prepare,
            choose = { candidate ->
                owner.action(ActivityHistoryMutationAction.ChooseActivity(candidate))()
                close()
            },
            incompatible = { candidate ->
                if (candidate.snapshot.sourceTemplateId == detail.sourceTemplateId) {
                    null
                } else {
                    detail.replacementIssue(candidate.snapshot.timeTrackingMode)
                }
            },
        )
    }
}

private fun ActivityHistoryDetail.replacementIssue(mode: TimeTrackingMode): Int? =
    when {
        canReplaceWith(mode) -> null
        mode == TimeTrackingMode.NO_LIVE_TRACKING -> R.string.history_replace_would_lose_time
        else -> R.string.history_replace_missing_time
    }
