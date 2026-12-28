@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "LongParameterList",
    "TooManyFunctions",
    "MagicNumber",
    "CyclomaticComplexMethod",
    "ComplexCondition",
)

package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.theme.spacing

/** One bounded vertical scroller for idle content; Back is always attached for recovery. */
@Composable
internal fun SequenceHistoryDetailSurface(
    state: SequenceHistoryMutationState,
    onAction: (SequenceHistoryMutationAction) -> Unit,
    onBack: () -> Unit,
    load: HistoryDetailLoad<SequenceHistoryDetail>,
    onRetry: () -> Unit,
    backEnabled: Boolean,
    retryEnabled: Boolean,
    mutationContent: @Composable (SequenceHistoryDetail) -> Unit,
) {
    androidx.activity.compose.BackHandler(enabled = backEnabled, onBack = onBack)
    val listState = rememberLazyListState()
    val focus = LocalHistoryFocus.current
    LaunchedEffect(state.hasSequenceTransient()) {
        if (state.hasSequenceTransient() &&
            state.timingDraft == null &&
            focus.lazyOwner != null
        ) {
            focus.removed = focus.owner
        }
    }
    LaunchedEffect(load is HistoryDetailLoad.Loading) {
        if (load is HistoryDetailLoad.Loading && focus.lazyOwner != null) focus.awaitingRead = true
    }
    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(MaterialTheme.spacing.large)) {
            val maxHeadingHeight = maxHeight / 3
            Column(Modifier.fillMaxSize()) {
                // The keyboard return target must stay attached when the timeline scrolls off its first item.
                Column(Modifier.heightIn(max = maxHeadingHeight).verticalScroll(rememberScrollState())) {
                    Text(
                        (load as? HistoryDetailLoad.Content)?.value?.root?.title
                            ?: stringResource(R.string.daily_completed),
                        historyFocusTarget(
                            LocalHistoryFocus.current.back,
                            backEnabled,
                        ).testTag("history-heading").focusable().semantics {
                            heading()
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    if (state.committedMutation != null) {
                        SequenceCommittedStatus(state)
                    }
                }
                if (load is HistoryDetailLoad.Content &&
                    (state.timingDraft != null || state.timingProposal != null || state.structuralTarget != null)
                ) {
                    Column(Modifier.weight(1f).fillMaxWidth()) { mutationContent(load.value) }
                } else if (load is HistoryDetailLoad.Content && !state.hasSequenceTransient()) {
                    SequenceDetail(
                        load.value,
                        onDeleteChild = { onAction(SequenceHistoryMutationAction.RequestChildDeletion(it)) },
                        onRemoveOccurrence = { onAction(SequenceHistoryMutationAction.BeginStructuralRemoval(it)) },
                        listState = listState,
                        showTitle = false,
                        issue = state.issue,
                        edit = state.timelineEdit,
                        projected = state.draftDetail,
                        conflict = state.conflict,
                        enabled = backEnabled && !state.isMutating,
                    )
                } else {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
                    ) {
                        when (load) {
                            HistoryDetailLoad.Loading ->
                                RecordList {
                                    HistoryReadStatus(R.string.history_detail_loading)
                                }
                            HistoryDetailLoad.Unavailable ->
                                RecordList {
                                    HistoryReadStatus(R.string.history_unavailable)
                                }
                            is HistoryDetailLoad.Failure -> FailureCard(onRetry, retryEnabled)
                            is HistoryDetailLoad.Content -> mutationContent(load.value)
                        }
                    }
                }
            }
        }
    }
}

internal fun completionReasonResource(reason: OccurrenceCompletionReason?): Int =
    when (reason) {
        OccurrenceCompletionReason.NATURAL_TIMER_END -> R.string.sequence_history_reason_timer
        OccurrenceCompletionReason.MANUAL_FINISH -> R.string.sequence_history_reason_manual
        OccurrenceCompletionReason.ADVANCED_TO_NEXT -> R.string.sequence_history_reason_advance
        OccurrenceCompletionReason.JUMP -> R.string.sequence_history_reason_jump
        OccurrenceCompletionReason.SEQUENCE_ENDED_EARLY -> R.string.sequence_history_reason_early
        null -> R.string.sequence_history_reason_missing
    }

@Composable
internal fun SequenceCommittedStatus(state: SequenceHistoryMutationState) {
    val family =
        stringResource(
            when (state.committedMutation) {
                SequenceHistoryCommittedMutation.TIMING -> R.string.sequence_timing_correction
                SequenceHistoryCommittedMutation.CHILD_DELETION -> R.string.sequence_timing_child_deleted
                else -> R.string.sequence_timing_structure_changed
            },
        )
    Text(
        stringResource(
            when (state.load) {
                HistoryDetailLoad.Loading -> R.string.sequence_timing_committed_loading
                is HistoryDetailLoad.Content -> R.string.sequence_timing_committed_loaded
                else -> R.string.sequence_timing_committed_read_failure
            },
            family,
        ),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
