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

import androidx.annotation.StringRes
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.ui.components.ScreenHeading
import com.alexandr5476.lifetracing.ui.components.readingFocus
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
                Column(
                    Modifier
                        .padding(
                            bottom = MaterialTheme.spacing.medium,
                        ).heightIn(max = maxHeadingHeight)
                        .verticalScroll(rememberScrollState()),
                ) {
                    ScreenHeading(
                        (load as? HistoryDetailLoad.Content)?.value?.root?.title
                            ?: stringResource(R.string.daily_completed),
                        historyFocusTarget(
                            LocalHistoryFocus.current.back,
                            backEnabled,
                        ).testTag("history-heading").readingFocus(),
                    )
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
                        stepPreview = state.stepPreview,
                        conflict = state.conflict,
                        enabled = backEnabled && !state.isMutating,
                    )
                } else {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
                    ) {
                        if (load is HistoryDetailLoad.Content) {
                            mutationContent(load.value)
                        } else {
                            HistoryReadFeedback(load, state.committedMutation?.confirmation(), onRetry, retryEnabled)
                        }
                    }
                }
            }
        }
    }
}

@StringRes
private fun SequenceHistoryCommittedMutation.confirmation() =
    when (this) {
        SequenceHistoryCommittedMutation.TIMING -> R.string.history_changes_saved
        SequenceHistoryCommittedMutation.CHILD_DELETION -> R.string.sequence_timing_child_deleted
        SequenceHistoryCommittedMutation.STRUCTURAL -> R.string.sequence_timing_structure_changed
    }
