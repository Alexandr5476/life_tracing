@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.history

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.ConfirmationReview

@Composable
internal fun HistoryDeletionReview(
    root: CompletedHistoryRoot,
    completedSteps: Int = 0,
) {
    val time = HistoricalRange(root.startedAt, root.completedAt, root.originalZoneId, root.endZoneId)
    val plan =
        when (root) {
            is CompletedActivityHistoryRoot -> root.planEntryId
            is CompletedSequenceHistoryRoot -> root.planEntryId
        }
    ConfirmationReview(
        subject = root.title,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        detail = time.details(LocalConfiguration.current.locales[0], seconds = true),
    ) {
        Text(stringResource(R.string.history_delete_message))
        if (completedSteps > 0) Text(stringResource(R.string.history_delete_sequence_count, completedSteps))
        if (root is CompletedActivityHistoryRoot && root.groupPath.isNotEmpty()) {
            Text(stringResource(R.string.history_delete_group_effect))
        }
        Text(stringResource(R.string.history_delete_template_preserved))
        if (plan != null) Text(stringResource(R.string.history_delete_plan_preserved))
    }
}
