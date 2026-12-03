@file:Suppress("FunctionNaming", "TooManyFunctions", "MatchingDeclarationName", "LongParameterList")

package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrence
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimelineSpan
import com.alexandr5476.lifetracing.domain.isStepClassification
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.components.dialogPresentation
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

internal data class TimelineActions(
    val change: (SequenceHistoryDetail, SequenceTimelineEdit) -> Unit,
    val save: (SequenceHistoryDetail) -> Unit,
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
    detail: SequenceHistoryDetail,
    onDeleteChild: ((SequenceOccurrenceId) -> Unit)? = null,
    onRemoveOccurrence: ((SequenceOccurrenceId) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    issue: SequenceHistoryMutationIssue? = null,
    showTitle: Boolean = true,
    edit: SequenceTimelineEdit = SequenceTimelineEdit(),
    enabled: Boolean = true,
) {
    val actions = LocalTimelineActions.current
    val changed = edit != SequenceTimelineEdit()
    var selected by rememberSaveable(detail.root.executionId.value, detail.updatedAt.toEpochMilli()) {
        mutableStateOf<String?>(null)
    }
    val rows = remember(detail, edit.stepTimes, edit.intervalTimes, edit.addedPauses) { rows(detail, edit) }
    val spanChanged = edit.stepTimes.isNotEmpty() || edit.intervalTimes.isNotEmpty() || edit.addedPauses.isNotEmpty()
    val displayedSpan =
        remember(rows, detail.root, spanChanged) {
            val bounds = if (spanChanged) rows.mapNotNull { it.span } else emptyList()
            TimelineSpan(
                bounds.minOfOrNull { it.start } ?: detail.root.startedAt,
                bounds.maxOfOrNull { it.end } ?: detail.root.completedAt,
            )
        }
    val locale = LocalConfiguration.current.locales[0]
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("sequence-history-detail-list"),
        ) {
            item("sequence:root") {
                if (showTitle) Text(detail.root.title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    historyRootTimingInZone(displayedSpan.start, displayedSpan.end, detail.originalZoneId),
                    Modifier.testTag("sequence-history-root"),
                )
                TextButton(onClick = { selected = "root" }, enabled = enabled) {
                    Text(stringResource(R.string.timeline_root_details))
                }
            }
            items(rows, key = { it.key }) { row ->
                val step = row.step
                val title =
                    step?.activity?.title ?: stringResource(intervalKindResource(requireNotNull(row.interval).kind))
                val range =
                    row.span?.let {
                        compactHistoryRange(
                            it.start,
                            it.end,
                            detail.originalZoneId,
                            locale,
                            includeDate =
                                it.start.atZone(detail.originalZoneId).toLocalDate() != detail.root.primaryLocalDate,
                        )
                    }
                val tag =
                    if (step !=
                        null
                    ) {
                        "history-occurrence-${step.occurrenceId.value}"
                    } else {
                        "history-interval-${row.interval!!.id.value}"
                    }
                Surface(
                    onClick = { selected = row.key },
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth().testTag(tag),
                ) {
                    Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        val status =
                            step
                                ?.takeIf {
                                    it.status != RuntimeOccurrenceStatus.COMPLETED
                                }?.let { stringResource(occurrenceStatusResource(it.status)) }
                        Text(
                            listOfNotNull(range, status).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                HorizontalDivider()
            }
            if (actions != null) {
                item("sequence:add-pause") {
                    TextButton(onClick = {
                        selected = "new-pause"
                    }, enabled = enabled) { Text(stringResource(R.string.timeline_add_pause)) }
                }
            }
        }
        issue?.let { SequenceMutationIssue(it) }
        if (changed && actions != null) {
            Button(onClick = {
                actions.save(detail)
            }, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("timeline-save")) {
                Text(stringResource(R.string.timeline_save))
            }
            TextButton(onClick = { actions.change(detail, SequenceTimelineEdit()) }, enabled = enabled) {
                Text(stringResource(R.string.timeline_discard))
            }
        }
    }
    val row = rows.firstOrNull { it.key == selected }
    val close = { selected = null }
    val commit: (SequenceTimelineEdit) -> Unit = { next ->
        actions?.change?.invoke(detail, next)
        close()
    }
    key(selected) {
        when {
            selected == "root" -> TimelineRootDialog(detail, edit, enabled && actions != null, close, commit)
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
                    edit,
                    enabled && actions != null,
                    close,
                    commit,
                    onDeleteChild?.takeIf { !changed }?.let {
                        {
                            close()
                            it(row.step.occurrenceId)
                        }
                    },
                    onRemoveOccurrence?.takeIf { !changed }?.let {
                        {
                            close()
                            it(row.step.occurrenceId)
                        }
                    },
                )
        }
    }
}

private fun <K, V> Map<K, V>.changed(
    key: K,
    value: V,
    original: V,
): Map<K, V> = if (value == original) this - key else this + (key to value)

@Composable
private fun TimelineRootDialog(
    detail: SequenceHistoryDetail,
    edit: SequenceTimelineEdit,
    editable: Boolean,
    close: () -> Unit,
    commit: (SequenceTimelineEdit) -> Unit,
) {
    var comment by rememberSaveable { mutableStateOf(edit.rootComment ?: detail.root.shortComment.orEmpty()) }
    TimelineDialog(detail.root.title, close, {
        if (editable) {
            commit(
                edit.copy(
                    rootComment =
                        comment.takeIf {
                            it !=
                                detail.root.shortComment.orEmpty()
                        },
                ),
            )
        } else {
            close()
        }
    }) {
        Text(stringResource(sequenceStatusResource(detail.root.status)))
        Text(detail.originalZoneId.id)
        Text(stringResource(R.string.history_active_duration, sequenceDurationText(detail.root.activeDuration)))
        Text(stringResource(R.string.history_pause_duration, sequenceDurationText(detail.root.pauseDuration)))
        Text(stringResource(R.string.history_wall_duration, sequenceDurationText(detail.root.wallDuration)))
        if (detail.root.planEntryId != null) Text(stringResource(R.string.history_from_plan))
        OutlinedTextField(comment, {
            comment = it
        }, enabled = editable, label = { Text(stringResource(R.string.history_short_comment)) })
        detail.fields.forEach { field ->
            Text(field.name, style = MaterialTheme.typography.titleSmall)
            val configured =
                historyConfigured(
                    field.configuredValue,
                    field.categoryOptions.associate {
                        it.id to
                            it.label
                    },
                    field.displayPrecision,
                    field.unit,
                )
            val actual = historyActual(field.actualValue, field.displayPrecision, field.unit)
            Text(
                stringResource(
                    R.string.history_configured_value,
                    historyAccessibleValue(field.configuredValue, configured),
                ),
            )
            Text(
                stringResource(
                    R.string.history_actual_field,
                    field.name,
                    historyAccessibleValue(field.actualValue, actual),
                ),
            )
        }
    }
}

@Composable
private fun TimelineDialog(
    title: String,
    close: () -> Unit,
    done: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val present = dialogPresentation()
    AlertDialog(
        onDismissRequest = close,
        title = { present { Text(title) } },
        text = {
            present {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content,
                )
            }
        },
        confirmButton = {
            present {
                TextButton(onClick = done, modifier = Modifier.testTag("timeline-apply")) {
                    Text(stringResource(R.string.activity_editor_done))
                }
            }
        },
        dismissButton = {
            present { TextButton(onClick = close) { Text(stringResource(R.string.launcher_cancel)) } }
        },
    )
}

private class TimelineMoment(
    val text: String,
    val offset: ZoneOffset?,
) {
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
) {
    val current = moment.value
    TemporalInput(value = current.text, onValueChange = { next ->
        if (next != current.text) moment.value = TimelineMoment(next, null)
    }, zone = zone, label = { Text(stringResource(label)) }, enabled = editable, modifier = Modifier.testTag(tag))
    val resolution = resolveHistoricalLocalDateTime(current.text, zone, null, allowClockPrecision = true)
    when (resolution) {
        is HistoricalLocalDateTimeResolution.Ambiguous -> {
            Text(stringResource(R.string.manual_history_ambiguous_time))
            Row {
                resolution.offsets.forEach { offset ->
                    FilterChip(
                        selected = offset == current.offset,
                        enabled = editable,
                        modifier = Modifier.testTag("$tag-offset-${offset.id}"),
                        onClick = { moment.value = TimelineMoment(current.text, offset) },
                        label = { Text(offset.id) },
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
        TimelineMomentInput(R.string.timeline_start, start, zone, editable, "timeline-start")
        TimelineMomentInput(R.string.timeline_end, end, zone, editable, "timeline-end")
        if (interval == null) {
            OutlinedTextField(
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
    edit: SequenceTimelineEdit,
    editable: Boolean,
    close: () -> Unit,
    commit: (SequenceTimelineEdit) -> Unit,
    delete: (() -> Unit)?,
    remove: (() -> Unit)?,
) {
    val zone = detail.originalZoneId
    val start = rememberMoment(span?.start ?: detail.root.startedAt, zone)
    val end = rememberMoment(span?.end ?: detail.root.completedAt, zone)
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
            if (canTime) {
                val first = start.value.resolve(zone)
                val last = end.value.resolve(zone)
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
            TimelineMomentInput(R.string.timeline_start, start, zone, canTime, "timeline-start")
            TimelineMomentInput(R.string.timeline_end, end, zone, canTime, "timeline-end")
            Text(zone.id, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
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
                        historyConfigured(
                            field.configuredValue,
                            field.categoryOptions.associate {
                                it.id to
                                    it.label
                            },
                            field.displayPrecision,
                            field.unit,
                        ),
                    ),
                )
            }
        }
        Text(stringResource(occurrenceStatusResource(step.status)))
        if (step.status == RuntimeOccurrenceStatus.DELETED_EXECUTION) {
            Text(stringResource(R.string.history_deleted_child), Modifier.testTag("sequence-deleted-${id.value}"))
        }
        Text(historyTracking(step.activity.timeTrackingMode, step.activity.timerTarget))
        step.child?.let { child ->
            Text(
                stringResource(
                    R.string.history_actual_duration,
                    child.activeDuration?.let(::sequenceDurationText) ?: stringResource(R.string.history_missing_value),
                ),
            )
            if (child.originalZoneId != zone && child.completedAt != null) {
                val endpoint = requireNotNull(child.completedAt)
                Text(
                    compactHistoryRange(
                        child.startedAt,
                        endpoint,
                        child.originalZoneId,
                        LocalConfiguration.current.locales[0],
                    ) +
                        " · " +
                        child.originalZoneId.id,
                    Modifier.testTag("sequence-child-${child.executionId.value}"),
                )
            }
        }
        Text(
            stringResource(
                R.string.sequence_history_completion_reason,
                stringResource(completionReasonResource(step.completionReason)),
            ),
        )
        if (step.isRuntimeAdded) Text(stringResource(R.string.history_runtime_added))
        step.repeatIteration?.let { Text(stringResource(R.string.history_repeat_iteration, it)) }
        if (issue != 0) Text(stringResource(issue), color = MaterialTheme.colorScheme.error)
        if (delete != null && step.canDeleteChild()) {
            TextButton(onClick = delete, modifier = Modifier.testTag("sequence-history-delete-child-${id.value}")) {
                Text(stringResource(R.string.sequence_history_delete_child))
            }
        }
        if (remove != null && step.canRemoveOccurrence()) {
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
    val name = field.name + field.unit?.let { " ($it)" }.orEmpty()
    Column {
        if (field.type == CustomFieldType.CATEGORY) {
            Text(name)
            field.categoryOptions.forEach { option ->
                FilterChip(
                    value == option.id.value,
                    { change(option.id.value) },
                    enabled = editable,
                    label = { Text(option.label) },
                )
            }
        } else {
            OutlinedTextField(
                value.orEmpty(),
                { change(it) },
                enabled = editable,
                label = { Text(name) },
                modifier = Modifier.fillMaxWidth().testTag("timeline-field-${field.id.value}"),
            )
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(value == null, onCheckedChange = { missing ->
                change(
                    if (missing) {
                        null
                    } else if (field.type ==
                        CustomFieldType.CATEGORY
                    ) {
                        field.categoryOptions
                            .firstOrNull()
                            ?.id
                            ?.value
                    } else {
                        ""
                    },
                )
            }, enabled = editable)
            Text(stringResource(R.string.history_missing_value))
        }
    }
}
