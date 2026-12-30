@file:Suppress("FunctionNaming", "TooManyFunctions")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.RuntimeOccurrence
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.live.EarlierSteps
import com.alexandr5476.lifetracing.live.activeSupportingColor
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.RecordedResult
import com.alexandr5476.lifetracing.ui.components.displayText
import com.alexandr5476.lifetracing.ui.durationValue
import com.alexandr5476.lifetracing.ui.spokenText
import com.alexandr5476.lifetracing.ui.stepIndicators
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

private const val RECENT_COUNT = 3

@Composable
internal fun ActivityPauseTimeline(runtime: ActiveActivityRuntime) {
    val pauses = remember(runtime.execution.pauses) { runtime.execution.pauses.sortedBy { it.startedAt } }
    pauses.forEach { pause ->
        val end = pause.endedAt
        if (end == null) {
            pause.comment?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        } else {
            TimelineRow { PauseItem(pause.startedAt, end, runtime.execution.originalZoneId, pause.comment) }
        }
    }
}

private sealed interface DayTimelineEvent {
    val start: Instant

    data class Step(
        val occurrence: RuntimeOccurrence,
        override val start: Instant,
    ) : DayTimelineEvent

    data class Interval(
        val interval: SequenceInterval,
    ) : DayTimelineEvent {
        override val start = interval.startedAt
    }
}

private fun com.alexandr5476.lifetracing.domain.SequenceExecution.dayTimeline(): List<DayTimelineEvent> =
    buildList<DayTimelineEvent> {
        occurrences.filterNot { it.isDeletedFromHistory }.forEach { occurrence ->
            val time = occurrence.enteredAt ?: occurrence.completedAt
            if (time != null) add(DayTimelineEvent.Step(occurrence, time))
        }
        intervals
            .filter {
                it.endedAt != null &&
                    (
                        it.kind == SequenceIntervalKind.EXPLICIT_PAUSE ||
                            it.kind == SequenceIntervalKind.IMPLICIT_IDLE ||
                            it.kind == SequenceIntervalKind.TRANSITION_COUNTDOWN
                    )
            }.forEach { add(DayTimelineEvent.Interval(it)) }
    }.sortedBy { it.start }

@Composable
internal fun SequenceDayTimeline(active: DailyActive.Sequence) {
    val runtime = active.runtime
    val events = remember(runtime.execution) { runtime.execution.dayTimeline() }
    val zone = runtime.execution.originalZoneId
    val current = active.current?.occurrence
    val earlier =
        remember(events, current?.id) {
            events.filterNot { it is DayTimelineEvent.Step && it.occurrence.id == current?.id }.asReversed()
        }
    var all by rememberSaveable(runtime.execution.id.value) { mutableStateOf(false) }
    for (event in if (all) earlier else earlier.take(RECENT_COUNT)) {
        when (event) {
            is DayTimelineEvent.Interval -> IntervalItem(event.interval, zone)
            is DayTimelineEvent.Step -> {
                val step = event.occurrence
                val activity = runtime.activitySnapshots.getValue(step.activitySnapshotId)
                val summary = stepIndicators(step.repeatIteration, step.status, step.completionReason)
                TimelineRow {
                    CompletedContent(
                        RecordedResult(
                            activity.name,
                            runtime.stepComments[step.id] ?: activity.shortComment,
                            active.completedSteps[step.id],
                            summary.joinToString(" · "),
                            active.completedHighlights[step.id]?.displayText(),
                        ),
                    )
                }
            }
        }
    }
    if (earlier.size > RECENT_COUNT) {
        EarlierSteps(earlier.size - RECENT_COUNT, all) { all = !all }
    }
}

@Composable
private fun IntervalItem(
    interval: SequenceInterval,
    zone: ZoneId,
) {
    TimelineRow {
        if (interval.kind == SequenceIntervalKind.EXPLICIT_PAUSE) {
            PauseItem(interval.startedAt, interval.endedAt, zone, interval.comment)
        } else {
            Text(
                stringResource(
                    if (interval.kind ==
                        SequenceIntervalKind.IMPLICIT_IDLE
                    ) {
                        R.string.daily_waiting
                    } else {
                        R.string.daily_transition_countdown
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            TimelineTime(interval.startedAt, interval.endedAt, zone)
        }
    }
}

@Composable
private fun PauseItem(
    start: Instant,
    end: Instant?,
    zone: ZoneId,
    comment: String?,
) {
    Text(stringResource(R.string.day_pause), style = MaterialTheme.typography.labelLarge)
    TimelineTime(start, end, zone)
    comment?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun TimelineRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        CompositionLocalProvider(LocalContentColor provides activeSupportingColor()) {
            // Use the first text baseline even when the record has internal padding or several lines.
            Text(
                stringResource(R.string.timeline_marker),
                Modifier.alignByBaseline().clearAndSetSemantics {},
                style = MaterialTheme.typography.titleSmall,
            )
            Column(Modifier.weight(1f).alignByBaseline()) { content() }
        }
    }
}

@Composable
private fun TimelineTime(
    start: Instant,
    end: Instant?,
    zone: ZoneId,
) {
    val locale = LocalConfiguration.current.locales[0]
    val clocks = HistoricalRange(if (end == null) null else start, end ?: start, zone).clocks(locale)
    val color = MaterialTheme.colorScheme.onPrimaryContainer
    val style = MaterialTheme.typography.bodySmall
    if (end == null) {
        Text(stringResource(R.string.day_started_at, clocks), color = color, style = style)
    } else {
        val elapsed = durationValue(Duration.between(start, end))
        val spoken = stringResource(R.string.day_event_duration, clocks, elapsed.spoken)
        // This row merges the pause label, time and optional comment into one reading.
        Box(Modifier.spokenText(spoken)) {
            Text(stringResource(R.string.day_event_duration, clocks, elapsed.visible), color = color, style = style)
        }
    }
}
