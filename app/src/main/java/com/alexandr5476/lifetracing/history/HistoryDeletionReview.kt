@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.history

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.ConfirmationReview
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import com.alexandr5476.lifetracing.ui.components.TextActionStyle
import com.alexandr5476.lifetracing.ui.describedByParent

private val CompletedHistoryRoot.deleteTag: String
    get() = if (this is CompletedActivityHistoryRoot) "history-delete" else "history-delete-sequence"

@Composable
internal fun HistoryDeleteAction(
    root: CompletedHistoryRoot,
    action: EditAction,
) {
    val label = stringResource(R.string.history_delete_target_action, deletionTarget(root))
    val modifier =
        action.modifier
            .testTag(root.deleteTag)
            .historyActionSemantics({ if (action.enabled) action.click() }, label)
            .semantics { contentDescription = label }
    HistoryActionButton(HistoryActionRole.DELETE, action.click, modifier, action.enabled) {
        Text(stringResource(R.string.history_delete), Modifier.describedByParent())
    }
}

@Composable
private fun deletionTarget(root: CompletedHistoryRoot): String = root.title + ". " + deletionTime(root)

@Composable
private fun deletionTime(root: CompletedHistoryRoot): String =
    HistoricalRange(root.startedAt, root.completedAt, root.originalZoneId, root.endZoneId)
        .details(LocalConfiguration.current.locales[0], seconds = true)

internal enum class DeleteProgress { READY, SAVING, RETRY }

@Composable
internal fun HistoryDeletionDialog(
    root: CompletedHistoryRoot,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    completedSteps: Int = 0,
    progress: DeleteProgress = DeleteProgress.READY,
) {
    val enabled = progress != DeleteProgress.SAVING
    val retry = progress == DeleteProgress.RETRY
    val cancelFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    val description = stringResource(R.string.history_delete_confirm_action, deletionTarget(root))
    RecordDialog(
        title = stringResource(R.string.history_delete_title),
        onDismissRequest = { if (enabled) onCancel() },
        content = {
            when (progress) {
                DeleteProgress.SAVING ->
                    Text(
                        stringResource(R.string.history_deleting),
                        Modifier.semantics {
                            liveRegion =
                                LiveRegionMode.Polite
                        },
                    )
                DeleteProgress.RETRY -> MutationIssue(ActivityHistoryMutationIssue.DELETE_FAILURE)
                DeleteProgress.READY -> Unit
            }
            HistoryDeletionReview(root, completedSteps)
        },
        confirmButton = {
            LifeTracingTextButton(
                onClick = onDelete,
                enabled = enabled,
                style = TextActionStyle.DESTRUCTIVE,
                modifier =
                    Modifier
                        .focusRequester(confirmFocus)
                        .testTag(root.deleteTag + "-confirm")
                        .historyActionSemantics({ if (enabled) onDelete() }, description)
                        .semantics { contentDescription = description },
            ) {
                Text(
                    stringResource(if (retry) R.string.history_delete_retry else R.string.history_delete),
                    Modifier.describedByParent(),
                )
            }
        },
        dismissButton = {
            // This dialog has its own window. Enter must not confirm the initial review by default.
            val window = LocalWindowInfo.current
            LaunchedEffect(progress, window.isWindowFocused) {
                if (enabled && window.isWindowFocused) {
                    withFrameNanos { }
                    if (window.isWindowFocused) (if (retry) confirmFocus else cancelFocus).requestFocus()
                }
            }
            LifeTracingTextButton(
                onClick = onCancel,
                enabled = enabled,
                modifier = Modifier.focusRequester(cancelFocus).testTag(root.deleteTag + "-cancel"),
            ) { Text(stringResource(R.string.launcher_cancel)) }
        },
    )
}

@Composable
private fun HistoryDeletionReview(
    root: CompletedHistoryRoot,
    completedSteps: Int = 0,
) {
    val plan =
        when (root) {
            is CompletedActivityHistoryRoot -> root.planEntryId
            is CompletedSequenceHistoryRoot -> root.planEntryId
        }
    ConfirmationReview(
        subject = root.title,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        detail = deletionTime(root),
    ) {
        if (completedSteps > 0) {
            Text(pluralStringResource(R.plurals.history_delete_sequence_count, completedSteps, completedSteps))
        }
        if (root is CompletedActivityHistoryRoot && root.groupPath.isNotEmpty()) {
            Text(stringResource(R.string.history_delete_group_effect))
        }
        if (plan != null) Text(stringResource(R.string.history_delete_plan_preserved))
        Text(stringResource(R.string.history_delete_message))
        Text(stringResource(R.string.history_delete_template_preserved))
    }
}
