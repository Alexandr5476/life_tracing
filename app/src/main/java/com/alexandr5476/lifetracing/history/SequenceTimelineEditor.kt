@file:Suppress("FunctionNaming", "TooManyFunctions", "MatchingDeclarationName", "LongParameterList")

package com.alexandr5476.lifetracing.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CategorySequenceExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.NumberSequenceExecutionValue
import com.alexandr5476.lifetracing.domain.RecordedTime
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionFieldValue
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryActualValue
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceHistoryField
import com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrence
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.SequenceTimelineDurations
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TextSequenceExecutionValue
import com.alexandr5476.lifetracing.domain.TimelineConflict
import com.alexandr5476.lifetracing.domain.TimelineSpan
import com.alexandr5476.lifetracing.domain.isStepClassification
import com.alexandr5476.lifetracing.domain.previewStepTime
import com.alexandr5476.lifetracing.domain.previewTimeline
import com.alexandr5476.lifetracing.domain.sequenceCommentValue
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.FeedbackLabel
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.OffsetChoices
import com.alexandr5476.lifetracing.ui.components.OffsetTarget
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordedResult
import com.alexandr5476.lifetracing.ui.components.ScreenHeading
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.components.ValidationMessage
import com.alexandr5476.lifetracing.ui.components.closingDialogAction
import com.alexandr5476.lifetracing.ui.components.highlightText
import com.alexandr5476.lifetracing.ui.stepIndicators
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal data class TimelineActions(
    val change: (SequenceHistoryDetail, SequenceTimelineEdit) -> Unit,
    val save: (SequenceHistoryDetail) -> Unit,
    val deleteRoot: ((SequenceHistoryDetail) -> Unit)? = null,
    val stage: ((SequenceHistoryDetail, SequenceTimelineEdit) -> Unit)? = null,
    val replacements: HistoryReplacementSource? = null,
    val prepareStepChange: ((SequenceHistoryDetail) -> Unit)? = null,
) {
    fun replacementsFor(step: SequenceHistoryOccurrence): HistoryReplacementSource? =
        replacements?.takeIf { stage != null && step.canDeleteChild() }
}

internal val LocalTimelineActions = staticCompositionLocalOf<TimelineActions?> { null }

private data class TimelineRow(
    val key: String,
    val step: SequenceHistoryOccurrence? = null,
    val interval: SequenceInterval? = null,
    val span: TimelineSpan?,
)

private fun rows(
    detail: SequenceHistoryDetail,
    edit: SequenceTimelineEdit,
): List<TimelineRow> =
    buildList {
        detail.occurrences.filterNot { it.isDeletedFromHistory }.forEach { step ->
            val canonical = step.enteredAt?.let { start -> step.completedAt?.let { TimelineSpan(start, it) } }
            add(
                TimelineRow(
                    "occurrence:${step.occurrenceId.value}",
                    step = step,
                    span =
                        edit.stepTimes[step.occurrenceId] ?: canonical,
                ),
            )
        }
        (detail.intervals.filterNot { it.isStepClassification } + edit.addedPauses).forEach { interval ->
            val span = edit.intervalTimes[interval.id] ?: interval.endedAt?.let { TimelineSpan(interval.startedAt, it) }
            add(TimelineRow("interval:${interval.id.value}", interval = interval, span = span))
        }
    }.sortedWith(
        compareBy<TimelineRow> { it.span == null }.thenBy { it.span?.start }.thenBy {
            it.step?.runtimePosition
                ?: Int.MAX_VALUE
        },
    )

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod")
internal fun SequenceDetail(
    canonical: SequenceHistoryDetail,
    onDeleteChild: ((SequenceOccurrenceId) -> Unit)? = null,
    onRemoveOccurrence: ((SequenceOccurrenceId) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    issue: SequenceHistoryMutationIssue? = null,
    showTitle: Boolean = true,
    edit: SequenceTimelineEdit = SequenceTimelineEdit(),
    projected: SequenceHistoryDetail? = null,
    stepPreview: SequenceHistoryDetail? = null,
    conflict: TimelineConflict? = null,
    enabled: Boolean = true,
) {
    val detail = projected ?: canonical
    val actions = LocalTimelineActions.current
    val changed = edit != SequenceTimelineEdit()
    val inputScope = rememberTimelineInputScope(canonical, changed)
    var invalidRootFields by key(inputScope) {
        rememberSaveable(edit.operations.size) { mutableStateOf<List<String>>(arrayListOf()) }
    }
    var discardGeneration by key(inputScope) { rememberSaveable { mutableIntStateOf(0) } }
    var selected by key(inputScope) { rememberSaveable { mutableStateOf<String?>(null) } }
    val dirty = changed || invalidRootFields.isNotEmpty()
    val discard: () -> Unit = {
        discardGeneration++
        invalidRootFields = arrayListOf()
        actions?.change?.invoke(canonical, SequenceTimelineEdit())
    }
    BackHandler(enabled && actions != null && dirty && selected == null, discard)
    val rows = remember(detail, edit.stepTimes, edit.intervalTimes, edit.addedPauses) { rows(detail, edit) }
    val times = remember(detail, edit.stepTimes, edit.intervalTimes, edit.addedPauses) { detail.previewTimeline(edit) }
    val displayedSpan = times.span
    val locale = LocalConfiguration.current.locales[0]
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("sequence-history-detail-list"),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            item("sequence:root") {
                Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium)) {
                    if (showTitle) ScreenHeading(detail.root.title)
                    RecordTiming(
                        HistoricalRange(
                            displayedSpan.start,
                            displayedSpan.end,
                            detail.originalZoneId,
                            detail.root.endZoneId,
                        ),
                        times.durations?.let { recordMetrics(it.active, it.pause, it.wall) }.orEmpty(),
                        Modifier.testTag("sequence-history-root"),
                    )
                    key(inputScope, discardGeneration) {
                        TimelineRootFields(
                            detail,
                            edit,
                            times.durations,
                            enabled && actions != null,
                            { id, valid ->
                                invalidRootFields =
                                    if (valid) {
                                        ArrayList(invalidRootFields - id)
                                    } else {
                                        ArrayList((invalidRootFields + id).distinct())
                                    }
                            },
                        ) { actions?.change?.invoke(canonical, it) }
                    }
                }
            }
            items(rows, key = { it.key }) { row ->
                val step = row.step
                val tag =
                    if (step !=
                        null
                    ) {
                        "history-occurrence-${step.occurrenceId.value}"
                    } else {
                        "history-interval-${row.interval!!.id.value}"
                    }
                RecordList(
                    onClick = { selected = row.key },
                    enabled = enabled && invalidRootFields.isEmpty(),
                    modifier = Modifier.fillMaxWidth().testTag(tag),
                ) {
                    if (step != null) {
                        StepResult(step, edit, times.performed[step.occurrenceId], row.span, detail.originalZoneId)
                    } else {
                        val interval = requireNotNull(row.interval)
                        val span = row.span
                        val range =
                            span?.let {
                                HistoricalRange(it.start, it.end, detail.originalZoneId).clocks(locale)
                            }
                        Text(
                            listOfNotNull(
                                stringResource(intervalKindResource(interval.kind)),
                                range,
                                edit.commentFor(interval)?.takeIf(String::isNotBlank),
                            ).joinToString(" · "),
                            modifier =
                                Modifier
                                    .heightIn(
                                        min = LocalMinimumInteractiveComponentSize.current,
                                    ).padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (actions != null) {
                item("sequence:add-pause") {
                    LifeTracingTextButton(onClick = {
                        selected = "new-pause"
                    }, enabled = enabled) { Text(stringResource(R.string.timeline_add_pause)) }
                }
            }
        }
        if (issue == SequenceHistoryMutationIssue.TIMELINE_OVERLAP && conflict != null) {
            FeedbackLabel(
                stringResource(
                    R.string.record_conflict,
                    conflict.first.display(detail.originalZoneId, locale),
                    conflict.second.display(detail.originalZoneId, locale),
                    detail.originalZoneId.id,
                ),
                error = true,
            )
        } else {
            issue?.let { SequenceMutationIssue(it) }
        }
        if (actions != null) {
            HistoryEditActions(
                dirty,
                EditAction(
                    discard,
                    Modifier.testTag("timeline-discard"),
                    enabled,
                ),
                EditAction(
                    { if (invalidRootFields.isEmpty()) actions.save(canonical) },
                    Modifier.testTag("timeline-save"),
                    enabled && invalidRootFields.isEmpty(),
                ),
                stringResource(R.string.history_action_save),
            ) {
                if (actions.deleteRoot != null) {
                    HistoryDeleteAction(
                        canonical.root,
                        EditAction(
                            { if (!dirty && selected == null) selected = "delete-sequence" },
                            enabled = enabled && selected == null,
                        ),
                    )
                }
            }
        }
    }
    val row = rows.firstOrNull { it.key == selected }
    key(inputScope, selected) {
        val decide = rememberHistoryDialogDecision()
        val close = { decide { selected = null } }
        val commit: (SequenceTimelineEdit) -> Unit = { next ->
            decide {
                actions?.change?.invoke(canonical, next)
                selected = null
            }
        }
        when {
            selected?.startsWith("delete-step:") == true -> {
                val id = SequenceOccurrenceId(requireNotNull(selected).removePrefix("delete-step:"))
                // The preview belongs only to this dialog. Cancelling must restore the same editable baseline.
                val source = if (edit.pendingChanges() == null) detail else stepPreview
                val target = source?.occurrences?.singleOrNull { it.occurrenceId == id }
                if (source == null) {
                    LaunchedEffect(enabled, issue) {
                        if (enabled && issue != null) close()
                    }
                } else if (target != null && actions != null) {
                    val dismiss = {
                        decide {
                            if (stepPreview != null) actions.change(canonical, edit)
                            selected = null
                        }
                    }
                    HistoryStepDeleteDialog(source, target, actions, enabled, dismiss) { operation ->
                        decide {
                            actions.stage?.invoke(canonical, edit.staged(operation))
                            selected = null
                        }
                    }
                }
            }
            selected == "delete-sequence" && !dirty && enabled -> {
                HistoryDeletionDialog(
                    canonical.root,
                    onCancel = close,
                    onDelete = {
                        decide {
                            selected = null
                            actions?.deleteRoot?.invoke(canonical)
                        }
                    },
                    completedSteps = canonical.occurrences.count { it.child != null && !it.isDeletedFromHistory },
                )
            }
            selected == "new-pause" || row?.interval != null -> {
                val interval = row?.interval
                val original = row?.span ?: TimelineSpan(detail.root.completedAt, detail.root.completedAt)
                TimelineIntervalDialog(
                    original,
                    detail.originalZoneId,
                    interval?.let { it.copy(comment = edit.commentFor(it)) },
                    enabled && actions != null,
                    close,
                ) { span, comment ->
                    val next =
                        when {
                            interval == null ->
                                edit.copy(
                                    addedPauses =
                                        edit.addedPauses +
                                            SequenceInterval(
                                                SequenceIntervalId(UUID.randomUUID().toString()),
                                                SequenceIntervalKind.EXPLICIT_PAUSE,
                                                span.start,
                                                span.end,
                                                null,
                                                comment.ifBlank { null },
                                            ),
                                )
                            interval in edit.addedPauses ->
                                edit.copy(
                                    addedPauses =
                                        edit.addedPauses.map {
                                            if (it.id ==
                                                interval.id
                                            ) {
                                                it.copy(
                                                    startedAt = span.start,
                                                    endedAt = span.end,
                                                    comment = comment.ifBlank { null },
                                                )
                                            } else {
                                                it
                                            }
                                        },
                                )
                            else ->
                                edit.copy(
                                    pauseComments =
                                        edit.pauseComments.changed(
                                            interval.id,
                                            comment.sequenceCommentValue(),
                                            interval.comment.orEmpty().sequenceCommentValue(),
                                        ),
                                    intervalTimes =
                                        edit.intervalTimes.changed(
                                            interval.id,
                                            span,
                                            TimelineSpan(interval.startedAt, requireNotNull(interval.endedAt)),
                                        ),
                                )
                        }
                    commit(next)
                }
            }
            row?.step != null ->
                TimelineStepDialog(
                    detail,
                    row.step,
                    row.span,
                    edit,
                    enabled && actions != null,
                    close,
                    commit,
                    if (actions?.stage != null &&
                        (edit.pendingChanges() == null || actions.prepareStepChange != null)
                    ) {
                        {
                            decide {
                                if (edit.pendingChanges() != null) {
                                    actions.prepareStepChange?.invoke(canonical)
                                }
                                selected = "delete-step:${row.step.occurrenceId.value}"
                            }
                        }
                    } else {
                        onDeleteChild?.takeIf { row.step.canDeleteChild() && !changed }?.let {
                            {
                                decide {
                                    selected = null
                                    it(row.step.occurrenceId)
                                }
                            }
                        }
                    },
                    onRemoveOccurrence
                        ?.takeIf { actions?.stage == null && !changed && row.step.canRemoveOccurrence() }
                        ?.let {
                            {
                                decide {
                                    selected = null
                                    it(row.step.occurrenceId)
                                }
                            }
                        },
                )
        }
    }
}

@Composable
private fun StepResult(
    step: SequenceHistoryOccurrence,
    edit: SequenceTimelineEdit,
    time: RecordedTime?,
    span: TimelineSpan?,
    zone: ZoneId,
) {
    val child = step.child
    val id = step.occurrenceId
    val values = edit.stepValues[id] ?: child?.fields.orEmpty().mapNotNull { it.recordedValue() }
    val actual = values.associateBy { it.snapshotFieldId }
    var highlight: String? = null
    val summary =
        buildList {
            addAll(stepIndicators(step.repeatIteration, step.status, step.completionReason))
            child?.fields?.forEach { field ->
                val value = actual[field.id]
                val label =
                    when (value) {
                        is CategoryExecutionValue ->
                            field.categoryOptions
                                .firstOrNull { it.id == value.optionId }
                                ?.label
                        else -> field.input(value)
                    }
                if (field.id == child.historyFieldId) {
                    highlight = highlightText(field.name, label, field.unit)
                } else if (!label.isNullOrBlank()) {
                    add(
                        stringResource(
                            R.string.history_field_value,
                            field.name,
                            listOfNotNull(label, field.unit).joinToString(" "),
                        ),
                    )
                }
            }
        }
    val timing =
        if (span != null && step.status == RuntimeOccurrenceStatus.DELETED_EXECUTION) {
            RecordedTime(span.start, span.end, zone, null, null)
        } else {
            time
        }
    CompletedContent(
        RecordedResult(
            step.activity.title,
            edit.stepComments[id] ?: step.activity.shortComment,
            timing,
            summary.joinToString(" · "),
            highlight,
        ),
    )
}

/**
 * Saved input values belong to the exact history revision that supplied their initial values.
 * The route retains its draft across rotation, but a new process reloads only canonical facts.
 * Validate the saved owner explicitly: rememberSaveable inputs alone do not validate a restored value.
 */
@Composable
private fun rememberTimelineInputScope(
    detail: SequenceHistoryDetail,
    hasDraft: Boolean,
): String {
    val id = detail.root.executionId.value
    val revision = detail.updatedAt.toEpochMilli()
    val owner = listOf<Any>(id, revision, hasDraft)
    val saver =
        listSaver<String, Any>(
            save = { scope -> owner + scope },
            restore = { saved -> (saved.lastOrNull() as? String)?.takeIf { saved.dropLast(1) == owner } },
        )
    return rememberSaveable(id, revision, saver = saver) { UUID.randomUUID().toString() }
}

/** A dismissed confirmation cannot authorize a later write, even if its native callback is retained. */
@Composable
private fun rememberHistoryDialogDecision(): (() -> Unit) -> Unit {
    val consumed = remember { AtomicBoolean(false) }
    DisposableEffect(consumed) { onDispose { consumed.set(true) } }
    return { action -> if (consumed.compareAndSet(false, true)) action() }
}

private fun <K, V> Map<K, V>.changed(
    key: K,
    value: V,
    original: V,
): Map<K, V> = if (value == original) this - key else this + (key to value)

@Composable
private fun TimelineRootFields(
    detail: SequenceHistoryDetail,
    edit: SequenceTimelineEdit,
    durations: SequenceTimelineDurations?,
    editable: Boolean,
    validate: (String, Boolean) -> Unit,
    change: (SequenceTimelineEdit) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TimelineSummary(detail, durations)
        if (!editable && LocalTimelineActions.current == null) {
            detail.root.shortComment
                ?.takeIf(String::isNotBlank)
                ?.let { Text(it) }
            if (detail.fields.isEmpty()) return@Column
        } else {
            val original = detail.root.shortComment.orEmpty()
            var raw by rememberSaveable(edit.operations.size) { mutableStateOf(edit.rootComment ?: original) }
            LifeTracingOutlinedTextField(
                raw,
                { next ->
                    raw = next
                    val value = next.sequenceCommentValue().takeUnless { it == original.sequenceCommentValue() }
                    change(edit.copy(rootComment = value))
                },
                enabled = editable,
                label = stringResource(R.string.history_short_comment),
                modifier = Modifier.fillMaxWidth().testTag("timeline-root-comment"),
            )
        }
        val originals = remember(detail) { detail.fields.mapNotNull { it.recordedValue() } }
        val values = edit.rootValues ?: originals
        detail.fields.forEach { field ->
            key(field.id, edit.operations.size) {
                RootFieldInput(
                    field,
                    values.firstOrNull { it.snapshotFieldId == field.id },
                    editable,
                    validate,
                ) { next ->
                    val updated = values.filterNot { it.snapshotFieldId == field.id } + listOfNotNull(next)
                    change(edit.copy(rootValues = updated.takeUnless { it.toSet() == originals.toSet() }))
                }
            }
        }
    }
}

private fun SequenceHistoryField.recordedValue(): SequenceExecutionFieldValue? =
    when (val value = actualValue) {
        SequenceHistoryActualValue.Missing -> null
        is SequenceHistoryActualValue.Number -> NumberSequenceExecutionValue(id, value.scaledValue)
        is SequenceHistoryActualValue.Category -> CategorySequenceExecutionValue(id, value.optionId)
        is SequenceHistoryActualValue.Text -> TextSequenceExecutionValue(id, value.value)
    }

private fun SequenceHistoryField.parse(text: String): SequenceExecutionFieldValue? =
    when (type) {
        CustomFieldType.NUMBER ->
            parseLauncherNumber(
                text,
                displayPrecision,
            )?.let { NumberSequenceExecutionValue(id, it) }
        CustomFieldType.CATEGORY -> CategorySequenceExecutionValue(id, SequenceSnapshotCategoryOptionId(text))
        CustomFieldType.TEXT -> TextSequenceExecutionValue(id, text)
    }

private fun SequenceHistoryField.parsedInput(text: String?): SequenceExecutionFieldValue? {
    val actual = actualValue as? SequenceHistoryActualValue.Number
    return if (actual != null && text == formatLauncherNumber(actual.scaledValue, displayPrecision)) {
        recordedValue()
    } else {
        text?.let(::parse)
    }
}

@Composable
private fun RootFieldInput(
    field: SequenceHistoryField,
    value: SequenceExecutionFieldValue?,
    editable: Boolean,
    validate: (String, Boolean) -> Unit,
    change: (SequenceExecutionFieldValue?) -> Unit,
) {
    val initial =
        when (value) {
            is NumberSequenceExecutionValue -> formatLauncherNumber(value.scaledValue, field.displayPrecision)
            is CategorySequenceExecutionValue -> value.optionId.value
            is TextSequenceExecutionValue -> value.value
            null -> null
        }
    var raw by rememberSaveable { mutableStateOf(initial) }
    var retainedNumber by rememberSaveable { mutableStateOf<Long?>(null) }
    val invalid = raw?.let { field.parse(it) == null } == true

    fun update(text: String?) {
        raw = text
        val parsed = field.parsedInput(text)
        val valid = text == null || parsed != null
        validate(field.id.value, valid)
        if (valid) change(parsed)
    }

    fun toggle(text: String?) {
        val exact = retainedNumber
        if (text == null) {
            retainedNumber = (value as? NumberSequenceExecutionValue)?.scaledValue?.takeUnless { invalid }
            update(null)
        } else if (exact == null) {
            update(text)
        } else {
            // The user restored the same answer. Never parse its rounded display as a new measurement.
            raw = text
            validate(field.id.value, true)
            change(NumberSequenceExecutionValue(field.id, exact))
        }
    }
    val display =
        FactInput(
            fieldCaption(field.name, field.unit),
            field.type,
            field.categoryOptions.map { it.id.value to it.label },
            raw,
            if (invalid) stringResource(R.string.field_invalid_number) else null,
        )
    TimelineFieldControl(display, "timeline-root-field-${field.id.value}", editable, ::update, ::toggle)
}

@Composable
private fun TimelineDialog(
    title: String,
    close: () -> Unit,
    tryApply: () -> Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    RecordDialog(
        title = title,
        onDismissRequest = close,
        confirmButton = {
            LifeTracingTextButton(
                onClick = closingDialogAction(tryApply),
                modifier = Modifier.testTag("timeline-apply"),
            ) {
                Text(stringResource(R.string.activity_editor_done))
            }
        },
        dismissButton = {
            LifeTracingTextButton(
                onClick =
                    closingDialogAction {
                        close()
                        true
                    },
            ) { Text(stringResource(R.string.launcher_cancel)) }
        },
        content = content,
    )
}

private class TimelineMoment(
    val text: String,
    val offset: ZoneOffset?,
) {
    fun changed(
        initial: Instant,
        zone: ZoneId,
    ): Boolean {
        val original = initial.toHistoricalLocalDateTime(zone)
        return text != original.text || offset != original.selectedOffset
    }

    fun resolve(zone: ZoneId): Instant? =
        (
            resolveHistoricalLocalDateTime(
                text,
                zone,
                offset,
                allowClockPrecision = true,
            ) as? HistoricalLocalDateTimeResolution.Resolved
        )?.instant
}

@Composable
private fun rememberMoment(
    initial: Instant,
    zone: ZoneId,
): MutableState<TimelineMoment> {
    val local = remember(initial, zone) { initial.toHistoricalLocalDateTime(zone) }
    val saver =
        remember {
            listSaver<MutableState<TimelineMoment>, String>(
                save = {
                    listOf(
                        it.value.text,
                        it.value.offset
                            ?.id
                            .orEmpty(),
                    )
                },
                restore = {
                    mutableStateOf(
                        TimelineMoment(it[0], it[1].takeIf(String::isNotEmpty)?.let(ZoneOffset::of)),
                    )
                },
            )
        }
    return rememberSaveable(initial.toEpochMilli(), zone.id, saver = saver) {
        mutableStateOf(TimelineMoment(local.text, local.selectedOffset))
    }
}

@Composable
private fun TimelineTiming(
    start: MutableState<TimelineMoment>,
    end: MutableState<TimelineMoment>,
    span: TimelineSpan,
    zone: ZoneId,
    endZone: ZoneId,
    editable: Boolean,
    recorded: TimelineSpan = span,
    measurements: @Composable (HistoricalRange, TimelineSpan) -> List<RecordMetric> = { _, _ -> emptyList() },
) {
    val first = start.value.resolve(zone)
    val last = end.value.resolve(endZone)
    val range = HistoricalRange(first ?: span.start, last ?: span.end, zone, endZone)
    val metrics =
        if (first == null || last == null || first > last) {
            emptyList()
        } else {
            measurements(range, TimelineSpan(first, last))
        }
    if (editable) {
        RecordTiming(range, metrics) { point, label ->
            when (point) {
                RecordBoundary.STARTED ->
                    TimelineMomentInput(
                        label,
                        start,
                        zone,
                        RecordBoundary.STARTED,
                        recorded.start,
                    )
                RecordBoundary.COMPLETED ->
                    TimelineMomentInput(
                        label,
                        end,
                        endZone,
                        RecordBoundary.COMPLETED,
                        recorded.end,
                    )
            }
        }
    } else {
        RecordTiming(range, metrics)
    }
}

@Composable
private fun TimelineMomentInput(
    labelText: String,
    moment: MutableState<TimelineMoment>,
    zone: ZoneId,
    boundary: RecordBoundary,
    recorded: Instant,
) {
    val tag = if (boundary == RecordBoundary.STARTED) "timeline-start" else "timeline-end"
    val current = moment.value
    val resolution = resolveHistoricalLocalDateTime(current.text, zone, null, allowClockPrecision = true)
    val message =
        when (resolution) {
            is HistoricalLocalDateTimeResolution.Resolved -> null
            HistoricalLocalDateTimeResolution.Invalid -> R.string.manual_history_invalid_datetime
            HistoricalLocalDateTimeResolution.Nonexistent -> R.string.manual_history_nonexistent_time
            is HistoricalLocalDateTimeResolution.Ambiguous ->
                R.string.manual_history_ambiguous_time.takeUnless { current.offset in resolution.offsets }
        }
    TemporalInput(
        value = current.text,
        onValueChange = { next ->
            if (next != current.text) {
                val restored = recorded.restoredSecond(next, zone)
                moment.value = TimelineMoment(restored?.text ?: next, restored?.selectedOffset)
            }
        },
        zone = zone,
        label = { Text(labelText) },
        modifier = Modifier.testTag(tag),
        validation = message?.let { stringResource(it) },
    )
    if (resolution is HistoricalLocalDateTimeResolution.Ambiguous) {
        OffsetChoices(stringResource(boundary.label), resolution.offsets, current.offset, true) { _, offset, _ ->
            OffsetTarget(Modifier.testTag("$tag-offset-${offset.id}")) {
                moment.value = TimelineMoment(current.text, offset)
            }
        }
    }
}

private fun SequenceInterval?.canAnnotate() = this == null || kind == SequenceIntervalKind.EXPLICIT_PAUSE

@Composable
private fun TimelineIntervalDialog(
    initial: TimelineSpan,
    zone: ZoneId,
    interval: SequenceInterval?,
    editable: Boolean,
    close: () -> Unit,
    apply: (TimelineSpan, String) -> Unit,
) {
    val start = rememberMoment(initial.start, zone)
    val end = rememberMoment(initial.end, zone)
    var comment by rememberSaveable { mutableStateOf(interval?.comment.orEmpty()) }
    var reversed by rememberSaveable(start.value, end.value) { mutableStateOf(false) }
    TimelineDialog(
        stringResource(
            interval?.let { intervalKindResource(it.kind) } ?: R.string.timeline_add_pause,
        ),
        close,
        done@{
            if (!editable) {
                close()
                return@done true
            }
            val first = start.value.resolve(zone) ?: return@done false
            val last = end.value.resolve(zone) ?: return@done false
            if (last < first || interval == null && last == first) {
                reversed = true
                return@done false
            }
            apply(TimelineSpan(first, last), comment)
            true
        },
    ) {
        val recorded = interval?.let { TimelineSpan(it.startedAt, requireNotNull(it.endedAt)) } ?: initial
        TimelineTiming(start, end, initial, zone, zone, editable, recorded)
        ValidationMessage(stringResource(R.string.timeline_invalid_pause).takeIf { reversed })
        if (editable && interval.canAnnotate()) {
            LifeTracingOutlinedTextField(
                comment,
                { comment = it },
                label = stringResource(R.string.history_short_comment),
                modifier = Modifier.fillMaxWidth().testTag("timeline-pause-comment"),
            )
        } else {
            interval?.comment?.let { Text(it) }
        }
    }
}

private fun ActivityHistoryField.recordedValue(): ActivityExecutionFieldValue? =
    when (val actual = actualValue) {
        ActivityHistoryActualValue.Missing -> null
        is ActivityHistoryActualValue.Number -> NumberExecutionValue(id, actual.scaledValue)
        is ActivityHistoryActualValue.Category -> CategoryExecutionValue(id, actual.optionId)
        is ActivityHistoryActualValue.Text -> TextExecutionValue(id, actual.value)
    }

private fun ActivityHistoryField.input(value: ActivityExecutionFieldValue?): String? =
    when (value) {
        is NumberExecutionValue -> formatLauncherNumber(value.scaledValue, displayPrecision)
        is CategoryExecutionValue -> value.optionId.value
        is TextExecutionValue -> value.value
        null -> null
    }

private data class StepFieldInput(
    val field: ActivityHistoryField,
    val text: String?,
    val value: ActivityExecutionFieldValue?,
) {
    val invalid get() = text != null && value == null
}

// The displayed number may have fewer decimal places than the saved measurement.
private fun ActivityHistoryField.parseStepValue(
    text: String?,
    initial: ActivityExecutionFieldValue?,
): ActivityExecutionFieldValue? {
    val recorded = recordedValue()
    return when {
        text == null -> null
        text == input(initial) -> initial
        text == input(recorded) -> recorded
        type == CustomFieldType.NUMBER ->
            parseLauncherNumber(text, displayPrecision)?.let { NumberExecutionValue(id, it) }
        type == CustomFieldType.TEXT -> TextExecutionValue(id, text)
        else -> categoryOptions.firstOrNull { it.id.value == text }?.let { CategoryExecutionValue(id, it.id) }
    }
}

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod")
private fun TimelineStepDialog(
    detail: SequenceHistoryDetail,
    step: SequenceHistoryOccurrence,
    span: TimelineSpan?,
    edit: SequenceTimelineEdit,
    editable: Boolean,
    close: () -> Unit,
    commit: (SequenceTimelineEdit) -> Unit,
    delete: (() -> Unit)?,
    remove: (() -> Unit)?,
) {
    val zone = step.startZone(detail.originalZoneId)
    val endZone = step.endZone(detail.originalZoneId)
    val start = rememberMoment(span?.start ?: detail.root.startedAt, zone)
    val end = rememberMoment(span?.end ?: detail.root.completedAt, endZone)
    val id = step.occurrenceId
    val originalComment = step.activity.shortComment.orEmpty()
    val initialComment = edit.stepComments[id] ?: originalComment
    var comment by rememberSaveable { mutableStateOf(initialComment) }
    val fields = step.child?.fields.orEmpty()
    val originalValues = remember(step) { fields.mapNotNull { it.recordedValue() } }
    val currentValues = edit.stepValues[id] ?: originalValues
    val initialValues = remember(currentValues) { currentValues.associateBy { it.snapshotFieldId } }
    var inputs by rememberSaveable {
        mutableStateOf(
            fields.associate { it.id.value to it.input(initialValues[it.id]) },
        )
    }
    var reversed by rememberSaveable(start.value, end.value) { mutableStateOf(false) }
    val entries =
        remember(inputs, fields, initialValues) {
            fields.map { field ->
                val text = inputs[field.id.value]
                StepFieldInput(field, text, field.parseStepValue(text, initialValues[field.id]))
            }
        }
    val canTime = editable && step.status == RuntimeOccurrenceStatus.COMPLETED && span != null
    val recorded = if (canTime) TimelineSpan(requireNotNull(step.enteredAt), requireNotNull(step.completedAt)) else span

    fun timeChanged() = canTime && (start.value.changed(span.start, zone) || end.value.changed(span.end, endZone))
    val pendingInput =
        timeChanged() ||
            comment.sequenceCommentValue() != initialComment.sequenceCommentValue() ||
            entries.any { it.invalid || it.value != initialValues[it.field.id] }
    TimelineDialog(
        step.activity.title,
        close,
        done@{
            if (!editable) {
                close()
                return@done true
            }
            val comments =
                edit.stepComments.changed(id, comment.sequenceCommentValue(), originalComment.sequenceCommentValue())
            var next = edit.copy(stepComments = comments)
            if (timeChanged()) {
                val first = start.value.resolve(zone) ?: return@done false
                val last = end.value.resolve(endZone) ?: return@done false
                if (first > last) {
                    reversed = true
                    return@done false
                }
                next =
                    next.copy(
                        stepTimes = next.stepTimes.changed(id, TimelineSpan(first, last), requireNotNull(recorded)),
                    )
            }
            if (step.child != null) {
                if (entries.any { it.invalid }) return@done false
                val values = entries.mapNotNull { it.value }
                next = next.copy(stepValues = next.stepValues.changed(id, values, originalValues))
            }
            commit(next)
            true
        },
    ) {
        StepContext(step, detail.occurrences.size)
        if (span != null) {
            TimelineTiming(start, end, span, zone, endZone, canTime, requireNotNull(recorded)) { range, input ->
                remember(detail, step, edit, input) {
                    val time = detail.previewStepTime(step, edit, input)
                    range.activityMetrics(time?.duration, step.childMutationFacts?.pauses.orEmpty())
                }
            }
            ValidationMessage(stringResource(R.string.manual_history_reversed_interval).takeIf { reversed })
        }
        LifeTracingOutlinedTextField(
            comment,
            { comment = it },
            enabled = editable,
            label = stringResource(R.string.history_short_comment),
            modifier = Modifier.fillMaxWidth().testTag("timeline-comment"),
        )
        entries.forEach { entry ->
            key(entry.field.id) {
                TimelineField(entry, editable) { next ->
                    inputs = inputs + (entry.field.id.value to next)
                }
            }
        }
        if (step.child == null) {
            step.activity.mainValue
                ?.takeUnless { it.configuredValue == ActivityHistoryConfiguredValue.Missing }
                ?.let { field ->
                    val value = stringResource(R.string.history_field_value, field.name, field.configuredText())
                    Text(stringResource(R.string.history_configured_value, value))
                }
        }
        HistoryTrackingLabel(step.activity.timeTrackingMode, step.activity.timerTarget)
        // A structural command would leave this dialog and discard its uncommitted inputs.
        if (!pendingInput) StepChangeActions(step, delete, remove)
    }
}

@Composable
private fun StepChangeActions(
    step: SequenceHistoryOccurrence,
    change: (() -> Unit)?,
    remove: (() -> Unit)?,
) {
    val decide = rememberHistoryDialogDecision()
    val id = step.occurrenceId
    if (change != null && step.canRemoveOccurrence()) {
        val canReplace = LocalTimelineActions.current?.replacementsFor(step) != null
        LifeTracingTextButton(
            onClick = { decide(change) },
            modifier = Modifier.testTag("sequence-history-delete-child-${id.value}"),
        ) {
            Text(stringResource(if (canReplace) R.string.history_step_change else R.string.history_delete))
        }
    }
    if (remove != null) {
        LifeTracingTextButton(
            onClick = { decide(remove) },
            modifier = Modifier.testTag("sequence-history-remove-occurrence-${id.value}"),
        ) {
            Text(stringResource(R.string.sequence_history_remove_occurrence))
        }
    }
}

@Composable
private fun TimelineField(
    entry: StepFieldInput,
    editable: Boolean,
    change: (String?) -> Unit,
) {
    val field = entry.field
    val error =
        when {
            !entry.invalid -> null
            field.type == CustomFieldType.CATEGORY -> stringResource(R.string.manual_history_invalid_category)
            else -> stringResource(R.string.field_invalid_number)
        }
    val display =
        FactInput(
            fieldCaption(field.name, field.unit),
            field.type,
            field.categoryOptions.map { it.id.value to it.label },
            entry.text,
            error,
        )
    TimelineFieldControl(display, "timeline-field-${field.id.value}", editable, change)
}

@Composable
private fun TimelineFieldControl(
    field: FactInput,
    tag: String,
    enabled: Boolean,
    change: (String?) -> Unit,
    toggle: (String?) -> Unit = change,
) {
    var cleared by rememberSaveable(tag) { mutableStateOf<String?>(null) }
    FactValueField(
        field.copy(retained = cleared),
        FieldTargets(tag),
        EntryFieldActions(
            enabled,
            input = {
                change(it)
                true
            },
            choose = change,
            toggleMissing = {
                if (field.missing) {
                    cleared?.let(toggle)
                } else {
                    cleared = field.value
                    toggle(null)
                }
            },
        ),
    )
}

private fun TimelineSpan.display(
    zone: ZoneId,
    locale: java.util.Locale,
): String = HistoricalRange(start, end, zone).conflict(locale)

@Composable
private fun TimelineSummary(
    detail: SequenceHistoryDetail,
    durations: SequenceTimelineDurations?,
) {
    if (detail.root.status != SequenceExecutionStatus.COMPLETED) {
        Text(stringResource(sequenceStatusResource(detail.root.status)))
    }
    if (durations == null) {
        FeedbackLabel(stringResource(R.string.timeline_check_times), error = true, announce = { false })
    }
    if (detail.root.planEntryId != null) Text(stringResource(R.string.history_from_plan))
}

/** Identify repeated steps above both the editor and its destructive choices. */
@Composable
internal fun StepContext(
    step: SequenceHistoryOccurrence,
    count: Int,
) {
    val labels =
        buildList {
            if (count > 1) add(stringResource(R.string.history_step_number, step.runtimePosition + 1))
            addAll(stepIndicators(step.repeatIteration, step.status, step.completionReason))
            if (step.isRuntimeAdded) add(stringResource(R.string.history_runtime_added))
        }
    if (labels.isEmpty()) return
    val tag =
        if (step.status == RuntimeOccurrenceStatus.DELETED_EXECUTION) {
            Modifier.testTag("sequence-deleted-${step.occurrenceId.value}")
        } else {
            Modifier
        }
    FlowRow(modifier = tag, horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium)) {
        labels.forEach { Text(it, style = MaterialTheme.typography.labelLarge) }
    }
}
