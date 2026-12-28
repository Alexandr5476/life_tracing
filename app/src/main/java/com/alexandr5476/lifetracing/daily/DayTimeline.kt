@file:Suppress("FunctionNaming", "TooManyFunctions")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.RuntimeOccurrence
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.history.occurrenceStatusResource
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.RecordedResult
import com.alexandr5476.lifetracing.ui.durationText
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

internal fun DailyActive.Sequence.showSeparateWallClock(): Boolean {
    val step = current ?: return true
    return step.activity.timeTrackingMode != TimeTrackingMode.STOPWATCH ||
        step.occurrence.enteredAt != runtime.execution.startedAt ||
        runtime.execution.intervals.any { it.kind != SequenceIntervalKind.ACTIVE_STEP }
}

private const val RECENT_COUNT = 3

@Composable
internal fun ActivityPauseTimeline(
    runtime: ActiveActivityRuntime,
    openDuration: Duration?,
) {
    val pauses = remember(runtime.execution.pauses) { runtime.execution.pauses.sortedBy { it.startedAt } }
    pauses.forEach { pause ->
        TimelineRow(current = pause.endedAt == null) {
            PauseItem(pause.startedAt, pause.endedAt, runtime.execution.originalZoneId, openDuration, pause.comment)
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
                it.kind == SequenceIntervalKind.EXPLICIT_PAUSE ||
                    it.kind == SequenceIntervalKind.IMPLICIT_IDLE ||
                    (it.kind == SequenceIntervalKind.TRANSITION_COUNTDOWN && it.endedAt != null)
            }.forEach { add(DayTimelineEvent.Interval(it)) }
    }.sortedBy { it.start }

@Composable
internal fun SequenceDayTimeline(
    active: DailyActive.Sequence,
    openPauseDuration: Duration?,
    currentContent: @Composable () -> Unit,
) {
    val runtime = active.runtime
    val events = remember(runtime.execution) { runtime.execution.dayTimeline() }
    val zone = runtime.execution.originalZoneId
    val current = active.current?.occurrence
    if (current != null) {
        TimelineRow(current = true) {
            Text(stringResource(R.string.day_current_step), style = MaterialTheme.typography.labelMedium)
            currentContent()
            current.enteredAt?.takeIf { it != runtime.execution.startedAt }?.let { TimelineTime(it, null, zone) }
        }
    }
    UpcomingStep(active)
    val earlier =
        remember(events, current?.id) {
            events.filterNot { it is DayTimelineEvent.Step && it.occurrence.id == current?.id }.asReversed()
        }
    var all by rememberSaveable(runtime.execution.id.value) { mutableStateOf(false) }
    for (event in if (all) earlier else earlier.take(RECENT_COUNT)) {
        when (event) {
            is DayTimelineEvent.Interval -> IntervalItem(event.interval, zone, openPauseDuration)
            is DayTimelineEvent.Step -> {
                val step = event.occurrence
                val activity = runtime.activitySnapshots.getValue(step.activitySnapshotId)
                val summary =
                    buildList {
                        step.repeatIteration?.let { add(stringResource(R.string.history_repeat_iteration, it)) }
                        if (step.status != RuntimeOccurrenceStatus.COMPLETED) {
                            add(stringResource(occurrenceStatusResource(step.status)))
                        }
                    }
                TimelineRow(false) {
                    CompletedContent(
                        RecordedResult(
                            activity.name,
                            runtime.stepComments[step.id] ?: activity.shortComment,
                            active.completedSteps[step.id],
                            summary.joinToString(" · "),
                        ),
                    )
                }
            }
        }
    }
    if (earlier.size > RECENT_COUNT) {
        TextButton(onClick = { all = !all }) {
            Text(
                if (all) {
                    stringResource(R.string.day_collapse_earlier)
                } else {
                    stringResource(
                        R.string.day_show_earlier,
                        earlier.size - RECENT_COUNT,
                    )
                },
            )
        }
    }
}

@Composable
private fun IntervalItem(
    interval: SequenceInterval,
    zone: ZoneId,
    openDuration: Duration?,
) {
    TimelineRow(current = interval.endedAt == null) {
        if (interval.kind == SequenceIntervalKind.EXPLICIT_PAUSE) {
            PauseItem(interval.startedAt, interval.endedAt, zone, openDuration, interval.comment)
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
    openDuration: Duration?,
    comment: String?,
) {
    val title =
        if (end == null && openDuration != null) {
            stringResource(R.string.live_pause_clock, durationText(openDuration))
        } else {
            stringResource(if (end == null) R.string.daily_paused else R.string.day_pause)
        }
    Text(title, style = MaterialTheme.typography.labelLarge)
    TimelineTime(start, end, zone)
    comment?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
internal fun UpcomingStep(active: DailyActive.Sequence) {
    val name = active.next?.activity?.name ?: return
    val description = stringResource(R.string.day_upcoming_step, name)
    TimelineRow(current = false) {
        Text(
            name,
            modifier = Modifier.semantics { contentDescription = description },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun TimelineRow(
    current: Boolean,
    content: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
        },
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(if (current) 10.dp else 6.dp)
                .background(
                    if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    CircleShape,
                ),
        )
        val colors = MaterialTheme.colorScheme
        val secondary =
            remember(colors.onPrimaryContainer, colors.primaryContainer) {
                timelineSecondaryColor(colors.onPrimaryContainer, colors.primaryContainer)
            }
        val textColor = if (current) LocalContentColor.current else secondary
        CompositionLocalProvider(LocalContentColor provides textColor) {
            Column(Modifier.weight(1f)) { content() }
        }
    }
}

private const val SECONDARY_ALPHA = 0.8f
private const val MINIMUM_TEXT_CONTRAST = 4.5f
private const val LUMINANCE_OFFSET = 0.05f

internal fun timelineSecondaryColor(
    foreground: Color,
    background: Color,
): Color {
    val muted = foreground.copy(alpha = SECONDARY_ALPHA)
    val text = muted.compositeOver(background).luminance()
    val surface = background.luminance()
    val ratio = (maxOf(text, surface) + LUMINANCE_OFFSET) / (minOf(text, surface) + LUMINANCE_OFFSET)
    return if (ratio >= MINIMUM_TEXT_CONTRAST) muted else foreground
}

@Composable
private fun TimelineTime(
    start: Instant,
    end: Instant?,
    zone: ZoneId,
) {
    val locale = LocalConfiguration.current.locales[0]
    val text =
        if (end == null) {
            stringResource(R.string.day_started_at, HistoricalRange(null, start, zone).clocks(locale))
        } else {
            stringResource(
                R.string.day_event_duration,
                HistoricalRange(start, end, zone).clocks(locale),
                durationText(Duration.between(start, end)),
            )
        }
    Text(text, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall)
}
