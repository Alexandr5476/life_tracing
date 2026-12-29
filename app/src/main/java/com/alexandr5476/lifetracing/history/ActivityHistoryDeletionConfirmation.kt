@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.history

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail

@Composable
internal fun ActivityDeletionButton(
    detail: ActivityHistoryDetail,
    state: ActivityHistoryMutationState,
    requester: FocusRequester,
) {
    if (detail.isGroup) return
    val owner = LocalActivityCorrectionAdmission.current
    val click = owner.action(ActivityHistoryMutationAction.RequestDelete)
    val enabled = owner.canFocus() && state.canRequestActivityDeletion(detail.root.executionId)
    HistoryDeleteAction(detail.root, EditAction(click, historyFocusTarget(requester, enabled), enabled))
}

@Composable
internal fun ActivityDeletionConfirmation(
    detail: ActivityHistoryDetail,
    state: ActivityHistoryMutationState,
) {
    val owner = LocalActivityCorrectionAdmission.current
    if (!owner.canFocus()) return
    val progress =
        when {
            state.isMutating -> DeleteProgress.SAVING
            !state.canConfirmActivityDeletion(detail.root.executionId) -> return
            state.issue == ActivityHistoryMutationIssue.DELETE_FAILURE -> DeleteProgress.RETRY
            else -> DeleteProgress.READY
        }
    HistoryDeletionDialog(
        detail.root,
        onCancel = owner.action(ActivityHistoryMutationAction.Cancel),
        onDelete = owner.action(ActivityHistoryMutationAction.ConfirmDelete),
        progress = progress,
    )
}

/** Cancellation restores the current execution's Delete; stale recovery uses current navigation. */
@Composable
internal fun ActivityDeletionReturnFocus(
    state: ActivityHistoryMutationState,
    delete: FocusRequester,
) {
    var wasConfirming by remember { mutableStateOf(false) }
    val admission by rememberUpdatedState(LocalActivityCorrectionAdmission.current)
    val current by rememberUpdatedState(state)
    val focus = LocalHistoryFocus.current
    val window = LocalWindowInfo.current
    LaunchedEffect(state.deleteConfirmation, window.isWindowFocused) {
        if (state.deleteConfirmation) {
            wasConfirming = true
        } else if (wasConfirming && window.isWindowFocused) {
            withFrameNanos { }
            if (admission.canFocus() && window.isWindowFocused && !current.isMutating) {
                wasConfirming = false
                val detail = (current.load as? HistoryDetailLoad.Content)?.value
                if (detail != null && current.canRequestActivityDeletion(detail.root.executionId)) {
                    focus.landOn(delete)
                } else {
                    focus.landOn(focus.back)
                }
            }
        }
    }
}
