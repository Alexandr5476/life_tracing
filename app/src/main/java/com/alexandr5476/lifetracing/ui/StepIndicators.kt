package com.alexandr5476.lifetracing.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus

internal fun occurrenceStatusResource(status: RuntimeOccurrenceStatus): Int =
    when (status) {
        RuntimeOccurrenceStatus.NOT_STARTED -> R.string.history_occurrence_not_started
        RuntimeOccurrenceStatus.CURRENT -> R.string.history_occurrence_current
        RuntimeOccurrenceStatus.COMPLETED -> R.string.history_occurrence_performed
        RuntimeOccurrenceStatus.SKIPPED -> R.string.history_occurrence_skipped
        RuntimeOccurrenceStatus.DELETED_EXECUTION -> R.string.history_occurrence_deleted_execution
    }

/** A completed child can have ended with a jump, or because its parent ended early. */
internal fun stepOutcome(
    status: RuntimeOccurrenceStatus,
    reason: OccurrenceCompletionReason?,
): Int? =
    when {
        status != RuntimeOccurrenceStatus.COMPLETED -> occurrenceStatusResource(status)
        reason == OccurrenceCompletionReason.JUMP -> R.string.sequence_history_reason_jump
        reason == OccurrenceCompletionReason.SEQUENCE_ENDED_EARLY -> R.string.sequence_history_reason_early
        else -> null
    }

@Composable
internal fun stepIndicators(
    iteration: Int?,
    status: RuntimeOccurrenceStatus,
    reason: OccurrenceCompletionReason?,
): List<String> =
    listOfNotNull(
        iteration?.let { stringResource(R.string.history_repeat_iteration, it) },
        stepOutcome(status, reason)?.let { stringResource(it) },
    )
