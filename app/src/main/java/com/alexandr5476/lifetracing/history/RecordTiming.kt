package com.alexandr5476.lifetracing.history

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionPause
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.ui.DurationMetric
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.ReadOnlyMoment
import com.alexandr5476.lifetracing.ui.components.readableWords
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.ZonedDateTime

/** A single zone applies to both boundaries. Different zones and ambiguous offsets travel with each clock. */
@Composable
@Suppress("FunctionNaming")
internal fun RecordTiming(
    range: HistoricalRange,
    metrics: List<RecordMetric>,
    modifier: Modifier = Modifier,
    between: @Composable () -> Unit = {},
    editor: (@Composable (RecordBoundary, String) -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        range.first?.let { RecordMoment(RecordBoundary.STARTED, range, it, editor) }
        between()
        RecordMoment(RecordBoundary.COMPLETED, range, range.last, editor)
        if (!range.splitZones) {
            val zone = stringResource(R.string.record_time_zone, range.last.zone.id)
            Text(
                zone,
                style = MaterialTheme.typography.bodySmall.readableWords(zone),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for (metric in metrics) {
            val style =
                if (metric.label != R.string.history_wall_duration) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.bodyMedium
                }
            DurationMetric(metric.label, metric.duration, style)
        }
    }
}

internal data class RecordMetric(
    @param:StringRes val label: Int,
    val duration: Duration,
) {
    @Composable
    fun spoken(): String = stringResource(label, spokenDuration(duration))
}

internal fun recordMetrics(
    active: Duration?,
    pause: Duration = Duration.ZERO,
    wall: Duration? = null,
): List<RecordMetric> =
    buildList {
        if (active == null) return@buildList
        add(RecordMetric(R.string.history_active_duration, active))
        if (pause > Duration.ZERO && wall != null) {
            add(RecordMetric(R.string.history_pause_duration, pause))
            add(RecordMetric(R.string.history_wall_duration, wall))
        }
    }

/** Use the measured result, including edited pauses. A stay on an untimed step isn't a measurement. */
internal fun HistoricalRange.activityMetrics(
    active: Duration?,
    pauses: List<ActivityExecutionPause>,
): List<RecordMetric> {
    if (active == null || first == null || pauses.isEmpty()) return recordMetrics(active)
    val wall = Duration.between(first.toInstant(), last.toInstant())
    return recordMetrics(active, wall.minus(active), wall)
}

@Composable
@Suppress("FunctionNaming")
internal fun ActivityHistoryDetail.PauseComments() {
    val locale = LocalConfiguration.current.locales[0]
    for (pause in pauses) {
        val text = pause.comment?.takeIf(String::isNotBlank) ?: continue
        val range = HistoricalRange(pause.startedAt, pause.endedAt ?: pause.startedAt, originalZoneId)
        Text(
            stringResource(R.string.live_pause_detail, range.clocks(locale), text),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

internal val RecordBoundary.label: Int
    get() =
        when (this) {
            RecordBoundary.STARTED -> R.string.history_correction_started
            RecordBoundary.COMPLETED -> R.string.history_correction_completed
        }

@Composable
@Suppress("FunctionNaming")
private fun RecordMoment(
    boundary: RecordBoundary,
    range: HistoricalRange,
    time: ZonedDateTime,
    editor: (@Composable (RecordBoundary, String) -> Unit)?,
) {
    val label = range.endpointLabel(boundary.label, time)
    if (editor != null) {
        editor(boundary, label)
    } else {
        ReadOnlyMoment(time, label)
    }
}
