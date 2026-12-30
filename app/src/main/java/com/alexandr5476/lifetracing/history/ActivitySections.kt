@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.DurationMetric
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.OffsetChoices
import com.alexandr5476.lifetracing.ui.components.OffsetTarget
import com.alexandr5476.lifetracing.ui.components.ReadOnlyMoment
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@Composable
internal fun ActivitySections(
    pauses: List<PauseDraft>,
    range: HistoricalRange,
    editable: Boolean?,
) {
    if (pauses.isEmpty()) return
    val finish = range.last.toInstant()
    var cursor = range.first?.toInstant()
    pauses.forEachIndexed { index, pause ->
        key(pause.source.id) {
            val start = pause.start.instant
            val end = if (pause.end == null) finish else pause.end.instant
            SectionDuration(cursor, start, paused = false)
            PausePoint(pause, index, PausePart.START, range, editable)
            SectionDuration(start, end, paused = true)
            if (pause.end != null) PausePoint(pause, index, PausePart.END, range, editable)
            cursor = end
        }
    }
    if (pauses.last().end != null) SectionDuration(cursor, finish, paused = false)
}

@Composable
private fun SectionDuration(
    start: Instant?,
    end: Instant?,
    paused: Boolean,
) {
    if (start == null || end == null) return
    if (start > end || (!paused && start == end)) return
    val colors = MaterialTheme.colorScheme
    val style =
        if (paused) {
            MaterialTheme.typography.labelLarge.copy(color = colors.tertiary)
        } else {
            MaterialTheme.typography.bodyMedium.copy(color = colors.onSurfaceVariant)
        }
    androidx.compose.foundation.layout.Box(Modifier.padding(start = MaterialTheme.spacing.medium)) {
        val label = if (paused) R.string.segment_paused else R.string.segment_active
        DurationMetric(label, Duration.between(start, end), style)
    }
}

@Composable
private fun PausePoint(
    pause: PauseDraft,
    index: Int,
    part: PausePart,
    range: HistoricalRange,
    editable: Boolean?,
) {
    val start = part == PausePart.START
    val point = if (start) pause.start else requireNotNull(pause.end)
    val title = stringResource(if (start) R.string.pause_begin_label else R.string.pause_end_label, index + 1)
    val time = (point.instant ?: point.original).atZone(point.zone)
    val label = range.endpointLabel(title, time)
    if (editable == null) {
        ReadOnlyMoment(time, label)
        return
    }
    val owner = LocalActivityCorrectionAdmission.current
    val id = pause.source.id
    val tag = "history-pause-${id.value}-${if (start) "start" else "end"}"
    val change = owner.input { ActivityHistoryMutationAction.EditPause(id, part, it) }
    MomentInput(point, label, tag, editable) { text, offset ->
        if (offset == null) {
            change(text)
        } else {
            owner.action(ActivityHistoryMutationAction.EditPause(id, part, point.text, offset)).invoke()
            true
        }
    }
}

@Composable
internal fun MomentInput(
    point: RecordedMoment,
    label: String,
    tag: String,
    enabled: Boolean,
    update: (String, ZoneOffset?) -> Boolean,
) {
    val error =
        when (point.resolution) {
            HistoricalLocalDateTimeResolution.Nonexistent -> R.string.manual_history_nonexistent_time
            HistoricalLocalDateTimeResolution.Invalid -> R.string.manual_history_invalid_datetime
            is HistoricalLocalDateTimeResolution.Ambiguous -> R.string.manual_history_ambiguous_time
            is HistoricalLocalDateTimeResolution.Resolved -> null
        }
    val change = { text: String -> update(text, null) }
    TemporalInput(
        point.text,
        { change(it) },
        Modifier.testTag(tag),
        { Text(label) },
        enabled,
        zone = point.zone,
        validation = error?.let { stringResource(it) },
        acceptText = change,
    )
    OffsetChoices(label, point.offsets, point.offset, enabled) { index, offset, _ ->
        OffsetTarget(Modifier.testTag("$tag-offset-$index")) { update(point.text, offset) }
    }
}
