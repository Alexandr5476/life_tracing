@file:Suppress("FunctionNaming", "TooManyFunctions", "MatchingDeclarationName", "LongParameterList")

package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CategorySequenceExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.NumberSequenceExecutionValue
import com.alexandr5476.lifetracing.domain.RecordedTime
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionFieldValue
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
import com.alexandr5476.lifetracing.domain.previewTimeline
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordedResult
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.durationText
import com.alexandr5476.lifetracing.ui.occurrenceLabel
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
    val choices: suspend (
        String,
        Int,
    ) -> List<com.alexandr5476.lifetracing.domain.HistoryLibraryChoice> = { _, _ -> emptyList() },
    val prepare: (suspend (String) -> com.alexandr5476.lifetracing.domain.HistoryReplacementActivity)? = null,
)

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
    conflict: TimelineConflict? = null,
    enabled: Boolean = true,
) {
    val detail = projected ?: canonical
    val actions = LocalTimelineActions.current
    val changed = edit != SequenceTimelineEdit()
    var invalidRootFields by rememberSaveable(canonical.updatedAt.toEpochMilli(), edit.operations.size) {
        mutableStateOf(arrayListOf<String>())
    }
    var discardGeneration by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable(detail.root.executionId.value, detail.updatedAt.toEpochMilli()) {
        mutableStateOf<String?>(null)
    }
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
                if (showTitle) Text(detail.root.title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    historyRootTimingInZone(
                        displayedSpan.start,
                        displayedSpan.end,
                        detail.originalZoneId,
                        detail.root.endZoneId,
                    ),
                    Modifier.testTag("sequence-history-root"),
                )
                key(discardGeneration) {
                    TimelineRootFields(
                        detail,
                        edit,
                        times.durations,
                        enabled && actions != null,
                        invalidRootFields
                            .isEmpty(),
                        { id, valid ->
                            invalidRootFields =
                                ArrayList(if (valid) invalidRootFields - id else (invalidRootFields + id).distinct())
                        },
                    ) { actions?.change?.invoke(canonical, it) }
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
                                interval.comment?.takeIf(String::isNotBlank),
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
                    TextButton(onClick = {
                        selected = "new-pause"
                    }, enabled = enabled) { Text(stringResource(R.string.timeline_add_pause)) }
                }
            }
        }
        if (actions?.deleteRoot != null && !changed) {
            TextButton(onClick = {
                selected = "delete-sequence"
            }, enabled = enabled, modifier = Modifier.testTag("history-delete-sequence")) {
                Text(stringResource(R.string.history_delete))
            }
        }
        if (issue == SequenceHistoryMutationIssue.TIMELINE_OVERLAP && conflict != null) {
            Text(
                stringResource(
                    R.string.record_conflict,
                    conflict.first.display(detail.originalZoneId, locale),
                    conflict.second.display(detail.originalZoneId, locale),
                    detail.originalZoneId.id,
                ),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            issue?.let { SequenceMutationIssue(it) }
        }
        if ((changed || invalidRootFields.isNotEmpty()) && actions != null) {
            Button(
                onClick = {
                    actions.save(canonical)
                },
                enabled = enabled && invalidRootFields.isEmpty(),
                modifier =
                    Modifier.fillMaxWidth().testTag(
                        "timeline-save",
                    ),
            ) {
                Text(stringResource(R.string.timeline_save))
            }
            TextButton(onClick = {
                discardGeneration++
                invalidRootFields = arrayListOf()
                actions.change(canonical, SequenceTimelineEdit())
            }, enabled = enabled) {
                Text(stringResource(R.string.timeline_discard))
            }
        }
    }
    val row = rows.firstOrNull { it.key == selected }
    val close = { selected = null }
    val commit: (SequenceTimelineEdit) -> Unit = { next ->
        actions?.change?.invoke(canonical, next)
        close()
    }
    key(selected) {
        when {
            selected?.startsWith("delete-step:") == true -> {
                val id = SequenceOccurrenceId(requireNotNull(selected).removePrefix("delete-step:"))
                val target = detail.occurrences.singleOrNull { it.occurrenceId == id }
                if (target != null && actions != null) {
                    val decide = rememberHistoryDialogDecision()
                    HistoryStepDeleteDialog(detail, target, actions, enabled, { decide(close) }) { operation ->
                        decide {
                            actions.stage?.invoke(canonical, edit.staged(operation))
                            close()
                        }
                    }
                }
            }
            selected == "delete-sequence" -> {
                val decide = rememberHistoryDialogDecision()
                RecordDialog(
                    onDismissRequest = { decide(close) },
                    title = stringResource(R.string.history_delete),
                    content = {
                        Text(
                            stringResource(
                                R.string.history_delete_sequence_count,
                                canonical.root.title,
                                canonical.occurrences.count { it.child != null },
                            ),
                        )
                    },
                    confirmButton = {
                        TextButton(modifier = Modifier.testTag("history-delete-sequence-confirm"), onClick = {
                            decide {
                                close()
                                actions?.deleteRoot?.invoke(canonical)
                            }
                        }) {
                            Text(stringResource(R.string.history_delete))
                        }
                    },
                    dismissButton = {
                        TextButton(
                            modifier = Modifier.testTag("history-delete-sequence-cancel"),
                            onClick = { decide(close) },
                        ) {
                            Text(stringResource(R.string.launcher_cancel))
                        }
                    },
                )
            }
            selected == "new-pause" || row?.interval != null -> {
                val interval = row?.interval
                val original = row?.span ?: TimelineSpan(detail.root.completedAt, detail.root.completedAt)
                TimelineIntervalDialog(
                    original,
                    detail.originalZoneId,
                    interval,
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
                    times.performed[row.step.occurrenceId]?.duration,
                    edit,
                    enabled && actions != null,
                    close,
                    commit,
                    if (actions?.stage != null) {
                        {
                            if (edit.copy(operations = emptyList()) != SequenceTimelineEdit()) {
                                actions.stage.invoke(canonical, edit.staged(null))
                            }
                            selected = "delete-step:${row.step.occurrenceId.value}"
                        }
                    } else {
                        onDeleteChild?.takeIf { row.step.canDeleteChild() && !changed }?.let {
                            {
                                close()
                                it(row.step.occurrenceId)
                            }
                        }
                    },
                    onRemoveOccurrence
                        ?.takeIf { actions?.stage == null && !changed && row.step.canRemoveOccurrence() }
                        ?.let {
                            {
                                close()
                                it(row.step.occurrenceId)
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
    val summary =
        buildList {
            step.repeatIteration?.let { add(stringResource(R.string.history_repeat_iteration, it)) }
            if (step.status !=
                RuntimeOccurrenceStatus.COMPLETED
            ) {
                add(stringResource(occurrenceStatusResource(step.status)))
            }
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
                if (!label.isNullOrBlank()) {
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
        ),
    )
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
    canCollapse: Boolean,
    validate: (String, Boolean) -> Unit,
    change: (SequenceTimelineEdit) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TimelineSummary(detail, durations)
        var expanded by rememberSaveable(detail.root.executionId.value) { mutableStateOf(false) }
        val toggle = stringResource(if (expanded) R.string.library_expanded else R.string.library_collapsed)
        if (!expanded) {
            (edit.rootComment ?: detail.root.shortComment)?.takeIf(String::isNotBlank)?.let { Text(it) }
        }
        if (!editable && detail.fields.isEmpty()) return@Column
        TextButton(
            enabled = canCollapse || !expanded,
            onClick = { expanded = !expanded },
            modifier = Modifier.semantics { stateDescription = toggle },
        ) { Text(stringResource(R.string.timeline_root_details)) }
        if (!expanded) return@Column
        LifeTracingOutlinedTextField(
            edit.rootComment ?: detail.root.shortComment.orEmpty(),
            { next -> change(edit.copy(rootComment = next.takeIf { it != detail.root.shortComment.orEmpty() })) },
            enabled = editable,
            label = { Text(stringResource(R.string.history_short_comment)) },
            modifier = Modifier.fillMaxWidth(),
        )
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
    val invalid = raw?.let { field.parse(it) == null } == true

    fun update(text: String?) {
        raw = text
        val parsed = text?.let(field::parse)
        val valid = text == null || parsed != null
        validate(field.id.value, valid)
        if (valid) change(parsed)
    }
    val display =
        FactInput(
            fieldCaption(field.name, field.unit),
            field.type,
            field.categoryOptions.map { it.id.value to it.label },
            raw,
            if (invalid) stringResource(R.string.manual_history_invalid_number) else null,
        )
    TimelineFieldControl(display, "timeline-root-field-${field.id.value}", editable, ::update)
}

@Composable
private fun TimelineDialog(
    title: String,
    close: () -> Unit,
    done: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    RecordDialog(
        title = title,
        onDismissRequest = close,
        confirmButton = {
            TextButton(onClick = done, modifier = Modifier.testTag("timeline-apply")) {
                Text(stringResource(R.string.activity_editor_done))
            }
        },
        dismissButton = {
            TextButton(onClick = close) { Text(stringResource(R.string.launcher_cancel)) }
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
            androidx.compose.runtime.saveable.listSaver<MutableState<TimelineMoment>, String>(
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
private fun TimelineMomentInput(
    label: Int,
    moment: MutableState<TimelineMoment>,
    zone: ZoneId,
    editable: Boolean,
    tag: String,
    labelText: String = stringResource(label),
) {
    val current = moment.value
    TemporalInput(value = current.text, onValueChange = { next ->
        if (next != current.text) moment.value = TimelineMoment(next, null)
    }, zone = zone, label = { Text(labelText) }, enabled = editable, modifier = Modifier.testTag(tag))
    val resolution = resolveHistoricalLocalDateTime(current.text, zone, null, allowClockPrecision = true)
    when (resolution) {
        is HistoricalLocalDateTimeResolution.Ambiguous -> {
            Text(stringResource(R.string.manual_history_ambiguous_time))
            androidx.compose.foundation.layout.FlowRow {
                resolution.offsets.forEachIndexed { index, offset ->
                    FilterChip(
                        selected = offset == current.offset,
                        enabled = editable,
                        modifier = Modifier.testTag("$tag-offset-${offset.id}"),
                        onClick = { moment.value = TimelineMoment(current.text, offset) },
                        label = { Text(offset.occurrenceLabel(index)) },
                    )
                }
            }
        }
        HistoricalLocalDateTimeResolution.Nonexistent -> Text(stringResource(R.string.manual_history_nonexistent_time))
        else -> Unit
    }
}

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
    var issue by rememberSaveable { mutableIntStateOf(0) }
    TimelineDialog(
        stringResource(
            interval?.let { intervalKindResource(it.kind) } ?: R.string.timeline_add_pause,
        ),
        close,
        {
            if (!editable) {
                close()
            } else {
                val first = start.value.resolve(zone)
                val last = end.value.resolve(zone)
                if (first == null || last == null) {
                    issue = R.string.manual_history_invalid_datetime
                } else if (last < first || interval == null && last == first) {
                    issue = R.string.timeline_invalid_pause
                } else {
                    apply(TimelineSpan(first, last), comment)
                }
            }
        },
    ) {
        val range =
            HistoricalRange(start.value.resolve(zone) ?: initial.start, end.value.resolve(zone) ?: initial.end, zone)
        TimelineMomentInput(
            R.string.timeline_start,
            start,
            zone,
            editable,
            "timeline-start",
            range.endpointLabel(R.string.timeline_start, requireNotNull(range.first)),
        )
        TimelineMomentInput(
            R.string.timeline_end,
            end,
            zone,
            editable,
            "timeline-end",
            range.endpointLabel(R.string.timeline_end, range.last),
        )
        Text(zone.id, style = MaterialTheme.typography.bodySmall)
        if (interval == null) {
            LifeTracingOutlinedTextField(
                comment,
                { comment = it },
                label = { Text(stringResource(R.string.history_short_comment)) },
            )
        } else {
            interval.comment?.let { Text(it) }
        }
        if (issue != 0) Text(stringResource(issue), color = MaterialTheme.colorScheme.error)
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

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod")
private fun TimelineStepDialog(
    detail: SequenceHistoryDetail,
    step: SequenceHistoryOccurrence,
    span: TimelineSpan?,
    activeDuration: java.time.Duration?,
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
    var comment by rememberSaveable { mutableStateOf(edit.stepComments[id] ?: originalComment) }
    val fields = step.child?.fields.orEmpty()
    val originalValues = remember(step) { fields.mapNotNull { it.recordedValue() } }
    val currentValues = edit.stepValues[id] ?: originalValues
    val initialValues = remember(currentValues) { currentValues.associateBy { it.snapshotFieldId } }
    var inputs by rememberSaveable {
        mutableStateOf(
            HashMap(
                fields.associate {
                    it.id.value to
                        it.input(initialValues[it.id])
                },
            ),
        )
    }
    var issue by rememberSaveable { mutableIntStateOf(0) }
    val canTime = editable && step.status == RuntimeOccurrenceStatus.COMPLETED && span != null
    TimelineDialog(
        step.activity.title,
        close,
        done@{
            if (!editable) {
                close()
                return@done
            }
            var next = edit.copy(stepComments = edit.stepComments.changed(id, comment, originalComment))
            if (canTime && (start.value.changed(span.start, zone) || end.value.changed(span.end, endZone))) {
                val first = start.value.resolve(zone)
                val last = end.value.resolve(endZone)
                if (first == null || last == null) {
                    issue = R.string.manual_history_invalid_datetime
                    return@done
                }
                if (first > last) {
                    issue = R.string.manual_history_reversed_interval
                    return@done
                }
                val original = TimelineSpan(requireNotNull(step.enteredAt), requireNotNull(step.completedAt))
                next = next.copy(stepTimes = next.stepTimes.changed(id, TimelineSpan(first, last), original))
            }
            if (step.child != null) {
                val values =
                    fields.mapNotNull { field ->
                        val text = inputs[field.id.value] ?: return@mapNotNull null
                        if (text == field.input(initialValues[field.id])) return@mapNotNull initialValues[field.id]
                        when (field.type) {
                            CustomFieldType.NUMBER -> {
                                val number = parseLauncherNumber(text, field.displayPrecision)
                                if (number == null) {
                                    issue = R.string.manual_history_invalid_number
                                    return@done
                                }
                                NumberExecutionValue(field.id, number)
                            }
                            CustomFieldType.TEXT -> TextExecutionValue(field.id, text)
                            CustomFieldType.CATEGORY ->
                                CategoryExecutionValue(
                                    field.id,
                                    field.categoryOptions
                                        .first {
                                            it.id.value ==
                                                text
                                        }.id,
                                )
                        }
                    }
                next = next.copy(stepValues = next.stepValues.changed(id, values, originalValues))
            }
            commit(next)
        },
    ) {
        if (span != null) {
            val range =
                HistoricalRange(
                    start.value.resolve(zone) ?: span.start,
                    end.value.resolve(endZone) ?: span.end,
                    zone,
                    endZone,
                )
            TimelineMomentInput(
                R.string.timeline_start,
                start,
                zone,
                canTime,
                "timeline-start",
                range.endpointLabel(R.string.timeline_start, requireNotNull(range.first)),
            )
            TimelineMomentInput(
                R.string.timeline_end,
                end,
                endZone,
                canTime,
                "timeline-end",
                range.endpointLabel(R.string.timeline_end, range.last),
            )
            if (!range.splitZones) Text(zone.id, style = MaterialTheme.typography.bodySmall)
        }
        LifeTracingOutlinedTextField(
            comment,
            { comment = it },
            enabled = editable,
            label = { Text(stringResource(R.string.history_short_comment)) },
            modifier = Modifier.fillMaxWidth().testTag("timeline-comment"),
        )
        fields.forEach { field ->
            key(field.id) {
                TimelineField(field, inputs[field.id.value], editable) { next ->
                    inputs = HashMap(inputs).apply { put(field.id.value, next) }
                }
            }
        }
        if (step.child == null) {
            step.activity.mainValue?.let { field ->
                Text(
                    stringResource(
                        R.string.history_field_value,
                        field.name,
                        field.configuredText(),
                    ),
                )
            }
        }
        if (step.status !=
            RuntimeOccurrenceStatus.COMPLETED
        ) {
            Text(stringResource(occurrenceStatusResource(step.status)))
        }
        if (step.status == RuntimeOccurrenceStatus.DELETED_EXECUTION) {
            Text(stringResource(R.string.history_deleted_child), Modifier.testTag("sequence-deleted-${id.value}"))
        }
        Text(historyTracking(step.activity.timeTrackingMode, step.activity.timerTarget))
        activeDuration?.let { Text(stringResource(R.string.history_actual_duration, durationText(it))) }
        if (step.completionReason in
            setOf(
                com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason.JUMP,
                com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason.SEQUENCE_ENDED_EARLY,
            )
        ) {
            Text(stringResource(completionReasonResource(step.completionReason)))
        }
        if (step.isRuntimeAdded) Text(stringResource(R.string.history_runtime_added))
        step.repeatIteration?.let { Text(stringResource(R.string.history_repeat_iteration, it)) }
        if (issue != 0) Text(stringResource(issue), color = MaterialTheme.colorScheme.error)
        if (delete != null && step.canRemoveOccurrence()) {
            TextButton(onClick = delete, modifier = Modifier.testTag("sequence-history-delete-child-${id.value}")) {
                Text(stringResource(R.string.history_delete))
            }
        }
        if (remove != null) {
            TextButton(
                onClick = remove,
                modifier = Modifier.testTag("sequence-history-remove-occurrence-${id.value}"),
            ) {
                Text(stringResource(R.string.sequence_history_remove_occurrence))
            }
        }
    }
}

@Composable
private fun TimelineField(
    field: ActivityHistoryField,
    value: String?,
    editable: Boolean,
    change: (String?) -> Unit,
) {
    val display =
        FactInput(
            fieldCaption(field.name, field.unit),
            field.type,
            field.categoryOptions.map { it.id.value to it.label },
            value,
            null,
        )
    TimelineFieldControl(display, "timeline-field-${field.id.value}", editable, change)
}

@Composable
private fun TimelineFieldControl(
    field: FactInput,
    tag: String,
    enabled: Boolean,
    change: (String?) -> Unit,
) {
    val restored = if (field.type == CustomFieldType.CATEGORY) field.options.firstOrNull()?.first else ""
    FactValueField(
        field,
        FieldTargets(tag),
        EntryFieldActions(
            enabled,
            input = {
                change(it)
                true
            },
            choose = change,
            toggleMissing = { change(if (field.missing) restored else null) },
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
    Text(stringResource(sequenceStatusResource(detail.root.status)))
    if (durations != null) {
        sequenceMetrics(durations.active, durations.pause, durations.wall).forEach { Text(it) }
    } else {
        Text(stringResource(R.string.timeline_check_times), color = MaterialTheme.colorScheme.error)
    }
    if (detail.root.planEntryId != null) Text(stringResource(R.string.history_from_plan))
}
