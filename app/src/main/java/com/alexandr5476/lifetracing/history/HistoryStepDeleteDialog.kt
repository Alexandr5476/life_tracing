@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList")

package com.alexandr5476.lifetracing.history

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.HistoryLibraryChoice
import com.alexandr5476.lifetracing.domain.HistoryReplacementActivity
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceHistoryDraftOperation
import com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrence
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalMode
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.TimelineSpan
import com.alexandr5476.lifetracing.domain.uncoveredBy
import com.alexandr5476.lifetracing.ui.DurationMetric
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.CatalogSearchField
import com.alexandr5476.lifetracing.ui.components.ConfirmationReview
import com.alexandr5476.lifetracing.ui.components.LifeTracingFilterChip
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Duration
import java.util.UUID

internal fun SequenceTimelineEdit.pendingChanges(): SequenceTimelineEdit? =
    copy(operations = emptyList()).takeUnless { it == SequenceTimelineEdit() }

internal fun SequenceTimelineEdit.staged(op: SequenceHistoryDraftOperation?): SequenceTimelineEdit =
    SequenceTimelineEdit(
        operations =
            buildList {
                addAll(this@staged.operations)
                pendingChanges()?.let { add(SequenceHistoryDraftOperation.Edit(it)) }
                if (op != null) add(op)
            },
    )

@Composable
internal fun HistoryStepDeleteDialog(
    detail: SequenceHistoryDetail,
    step: SequenceHistoryOccurrence,
    actions: TimelineActions,
    enabled: Boolean,
    close: () -> Unit,
    apply: (SequenceHistoryDraftOperation) -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(StepChangeMode.CHOOSE) }
    var placements by remember(detail) { mutableStateOf(emptyMap<SequenceIntervalId, OwnerlessIntervalPlacement>()) }
    val proposal =
        remember(detail, step, mode, placements) {
            mode.removal?.let { SequenceHistoryProposalBuilder.structural(detail, step.occurrenceId, it, placements) }
        }
    var candidate by remember { mutableStateOf<HistoryReplacementActivity?>(null) }
    var approvedOverlap by remember(mode, placements) { mutableStateOf(false) }
    val needsApproval = proposal?.hasIntervalOverlap == true && !approvedOverlap
    val span = Duration.between(step.enteredAt, step.completedAt)
    val cancel = { if (enabled) close() }
    RecordDialog(
        onDismissRequest = cancel,
        title = step.activity.title,
        content = {
            StepContext(step, detail.occurrences.size)
            when (mode) {
                StepChangeMode.CHOOSE ->
                    StepChangeChoices(step.canDeleteChild() && actions.prepare != null, span.isZero, enabled) {
                        mode =
                            it
                    }
                StepChangeMode.REPLACE -> ReplacementChoice(actions, candidate) { candidate = it }
                StepChangeMode.PAUSE, StepChangeMode.CLOSE ->
                    RemovalPreview(mode, proposal, span, detail, enabled) { id, place ->
                        placements = placements + (id to place)
                    }
            }
        },
        confirmButton = {
            if (needsApproval) {
                LifeTracingTextButton(
                    onClick = { approvedOverlap = true },
                    enabled = enabled && proposal?.command != null,
                    modifier = Modifier.testTag("sequence-history-overlap-proceed"),
                ) { Text(stringResource(R.string.history_overlap_proceed)) }
            } else if (mode != StepChangeMode.CHOOSE) {
                LifeTracingTextButton(enabled = enabled && (candidate != null || proposal?.command != null), onClick = {
                    step.operation(mode, candidate, proposal)?.let(apply)
                }, modifier = Modifier.testTag("sequence-history-confirm-structural")) {
                    Text(stringResource(R.string.activity_editor_done))
                }
            }
        },
        dismissButton = {
            LifeTracingTextButton(onClick = cancel, modifier = Modifier.testTag("sequence-history-overlap-cancel")) {
                Text(stringResource(R.string.launcher_cancel))
            }
        },
    )
}

private fun SequenceHistoryOccurrence.operation(
    mode: StepChangeMode,
    candidate: HistoryReplacementActivity?,
    proposal: SequenceHistoryStructuralProposal?,
): SequenceHistoryDraftOperation? {
    if (candidate != null) return SequenceHistoryDraftOperation.Replace(occurrenceId, candidate)
    return proposal?.command?.let { command ->
        val pauses = if (mode == StepChangeMode.PAUSE) pauseFragments(command.finalIntervals) else emptyList()
        SequenceHistoryDraftOperation.Remove(command, pauses)
    }
}

private enum class StepChangeMode(
    val removal: SequenceHistoryStructuralRemovalMode? = null,
) {
    CHOOSE,
    REPLACE,
    PAUSE(SequenceHistoryStructuralRemovalMode.LEAVE_GAP),
    CLOSE(SequenceHistoryStructuralRemovalMode.CLOSE_GAP),
}

@Composable
private fun StepChangeChoices(
    replace: Boolean,
    instantaneous: Boolean,
    enabled: Boolean,
    choose: (StepChangeMode) -> Unit,
) {
    if (replace) {
        LifeTracingTextButton(onClick = {
            choose(StepChangeMode.REPLACE)
        }, enabled = enabled, modifier = Modifier.testTag("history-step-replace")) {
            Text(stringResource(R.string.history_step_replace))
        }
    }
    LifeTracingTextButton(onClick = {
        choose(StepChangeMode.PAUSE)
    }, enabled = enabled, modifier = Modifier.testTag("history-step-pause")) {
        Text(stringResource(if (instantaneous) R.string.history_delete else R.string.history_step_pause))
    }
    if (!instantaneous) {
        LifeTracingTextButton(onClick = {
            choose(StepChangeMode.CLOSE)
        }, enabled = enabled, modifier = Modifier.testTag("sequence-history-close-gap")) {
            Text(stringResource(R.string.history_step_close))
        }
    }
}

@Composable
private fun ReplacementChoice(
    actions: TimelineActions,
    candidate: HistoryReplacementActivity?,
    choose: (HistoryReplacementActivity) -> Unit,
) {
    if (candidate == null) {
        ReplacementLibrary(actions, choose)
        return
    }
    ConfirmationReview(
        subject = candidate.snapshot.name,
        detail = candidate.snapshot.shortComment,
    ) {
        Text(stringResource(R.string.history_step_replace_preview))
        candidate.fields.filterNot { it.actualValue == ActivityHistoryActualValue.Missing }.forEach { HistoryField(it) }
    }
}

@Composable
private fun RemovalPreview(
    mode: StepChangeMode,
    proposal: SequenceHistoryStructuralProposal?,
    span: Duration,
    detail: SequenceHistoryDetail,
    enabled: Boolean,
    place: (SequenceIntervalId, OwnerlessIntervalPlacement) -> Unit,
) {
    if (span.isZero) {
        Text(stringResource(R.string.history_step_instant_delete_preview))
    } else {
        DurationMetric(
            if (mode ==
                StepChangeMode.PAUSE
            ) {
                R.string.history_step_pause_preview
            } else {
                R.string.history_step_close_preview
            },
            span,
        )
    }
    if (proposal == null) {
        Text(stringResource(R.string.sequence_history_invalid_proposal))
        return
    }
    if (proposal.command != null) StructuralResult(detail, proposal)
    if (proposal.hasIntervalOverlap) {
        Text(
            stringResource(R.string.history_step_overlap),
            modifier = Modifier.testTag("sequence-structural-overlap-warning"),
        )
    }
    proposal.ownerlessChoices.forEach { choice ->
        Text(stringResource(intervalKindResource(choice.kind)))
        val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        for (placement in OwnerlessIntervalPlacement.entries) {
            val fixed = placement == OwnerlessIntervalPlacement.FIXED
            val label =
                HistoricalRange(
                    if (fixed) choice.fixedStartedAt else choice.translatedStartedAt,
                    if (fixed) choice.fixedEndedAt else choice.translatedEndedAt,
                    detail.originalZoneId,
                ).details(locale, seconds = true)
            LifeTracingFilterChip(
                choice.selectedPlacement == placement,
                {
                    place(choice.intervalId, placement)
                },
                label = {
                    Text(label)
                },
                enabled = enabled,
                modifier =
                    Modifier.testTag(
                        "sequence-history-ownerless-${choice.intervalId.value}-${placement.name.lowercase()}",
                    ),
            )
        }
    }
}

private fun SequenceHistoryOccurrence.pauseFragments(retained: List<SequenceInterval>): List<SequenceInterval> =
    TimelineSpan(requireNotNull(enteredAt), requireNotNull(completedAt)).uncoveredBy(retained).map { gap ->
        SequenceInterval(
            SequenceIntervalId(UUID.randomUUID().toString()),
            SequenceIntervalKind.EXPLICIT_PAUSE,
            gap.start,
            gap.end,
            null,
        )
    }

@Composable
private fun ReplacementLibrary(
    actions: TimelineActions,
    choose: (HistoryReplacementActivity) -> Unit,
) {
    HistoryActivityPicker(actions.choices, { id -> requireNotNull(actions.prepare).invoke(id) }, choose)
}

@Composable
internal fun <T> HistoryActivityPicker(
    choices: suspend (String, Int) -> List<HistoryLibraryChoice>,
    prepare: suspend (String) -> T,
    choose: (T) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var offset by rememberSaveable(query) { mutableIntStateOf(0) }
    var entries by remember(query, offset) { mutableStateOf(emptyList<HistoryLibraryChoice>()) }
    var failed by remember(query, offset) { mutableStateOf(false) }
    var loading by remember(query, offset) { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    LaunchedEffect(query, offset, retry) {
        try {
            loading = true
            failed = false
            entries = choices(query, offset)
        } catch (
            e: CancellationException,
        ) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    CatalogSearchField(query, { query = it }, Modifier.testTag("history-replacement-search"), enabled = !preparing)
    entries.forEach { item ->
        LifeTracingTextButton(
            modifier = Modifier.testTag("history-replacement-choice-${item.id}"),
            enabled =
                !loading && !preparing,
            onClick = {
                if (preparing) return@LifeTracingTextButton
                preparing = true
                scope.launch {
                    try {
                        loading = true
                        choose(prepare(item.id))
                    } catch (
                        e: CancellationException,
                    ) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        preparing = false
                        loading = false
                    }
                }
            },
        ) { Text(item.name) }
    }
    if (!loading && entries.isEmpty() && !failed) Text(stringResource(R.string.history_step_no_results))
    if (failed) LifeTracingTextButton(onClick = { retry++ }) { Text(stringResource(R.string.history_retry)) }
    if (offset >
        0
    ) {
        LifeTracingTextButton(
            onClick = { offset = maxOf(0, offset - LIBRARY_PAGE_SIZE) },
        ) { Text(stringResource(R.string.history_step_previous)) }
    }
    if (entries.size == LIBRARY_PAGE_SIZE) {
        LifeTracingTextButton(
            onClick = { offset += LIBRARY_PAGE_SIZE },
        ) { Text(stringResource(R.string.manual_history_load_more)) }
    }
}

private const val LIBRARY_PAGE_SIZE = 40
