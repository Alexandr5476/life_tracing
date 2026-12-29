@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeOccurrence
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.mainClock
import com.alexandr5476.lifetracing.domain.wallElapsed
import com.alexandr5476.lifetracing.ui.listClock
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun ActivityHeading(runtime: ActiveActivityRuntime) {
    val execution = runtime.execution
    LiveHeading(runtime.snapshot.name, execution.startedAt?.let { startLabel(it, execution.originalZoneId) })
}

@Composable
internal fun SequenceHeading(
    runtime: ActiveSequenceRuntime,
    style: TextStyle = MaterialTheme.typography.titleLarge,
) {
    val steps = runtime.execution.occurrences
    val completed = remember(steps) { steps.count { it.status == RuntimeOccurrenceStatus.COMPLETED } }
    LiveHeading(runtime.snapshot.name, stringResource(R.string.live_progress, completed, steps.size), style)
}

@Composable
private fun LiveHeading(
    title: String,
    detail: String?,
    style: TextStyle = MaterialTheme.typography.titleLarge,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = style)
        if (detail != null) LiveBadge(detail)
    }
}

@Composable
private fun LiveBadge(
    detail: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = LocalContentColor.current.copy(alpha = 0.09f),
        contentColor = LocalContentColor.current,
    ) {
        Text(
            detail,
            modifier = Modifier.padding(horizontal = MaterialTheme.spacing.small),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun startLabel(
    time: Instant,
    zone: ZoneId,
): String = stringResource(R.string.day_started_at, startClock(time, zone))

@Composable
private fun startClock(
    time: Instant,
    zone: ZoneId,
): String = listClock(LocalConfiguration.current.locales[0]).format(time.atZone(zone))

private fun ActiveSequenceRuntime.needsTotal(): Boolean {
    val current = execution.occurrences.firstOrNull { it.id == execution.currentOccurrenceId } ?: return true
    return activitySnapshots[current.activitySnapshotId]?.timeTrackingMode != TimeTrackingMode.STOPWATCH ||
        current.enteredAt != execution.startedAt ||
        execution.intervals.any { it.kind != SequenceIntervalKind.ACTIVE_STEP }
}

/** Whole-session facts. In expanded mode these belong with the sequence heading. */
@Composable
internal fun SequenceTimes(
    runtime: ActiveSequenceRuntime,
    displayTime: DisplayTime,
    modifier: Modifier = Modifier,
) {
    val execution = runtime.execution
    val showTotal = remember(runtime) { runtime.needsTotal() }
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        LiveBadge(startLabel(execution.startedAt, execution.originalZoneId))
        if (showTotal) displayTime.forRuntime(runtime)?.wallElapsed(displayTime.now)?.let { WallTime(it) }
    }
}

@Composable
internal fun StepStart(
    runtime: ActiveSequenceRuntime,
    step: RuntimeOccurrence,
) {
    val start = step.enteredAt ?: return
    val execution = runtime.execution
    val zone = runtime.currentChild?.originalZoneId ?: execution.originalZoneId
    val stepTime = startClock(start, zone)
    if (zone != execution.originalZoneId || stepTime != startClock(execution.startedAt, execution.originalZoneId)) {
        val description = stringResource(R.string.day_step_started_at, stepTime)
        LiveBadge(
            stringResource(R.string.day_step_since, stepTime),
            Modifier.clearAndSetSemantics { contentDescription = description },
        )
    }
}

@Composable
internal fun ActivityClock(
    runtime: ActiveActivityRuntime,
    baseline: RuntimeDisplayBaseline?,
    tick: Long,
) {
    if (runtime.session.state == ActiveSessionState.PAUSED) PauseStatus(baseline?.currentPauseElapsed(tick))
    MainReadout(runtime.snapshot, baseline?.mainClock(tick))
    if (runtime.execution.pauses.isNotEmpty() && baseline != null) {
        val wall = baseline.wallElapsed(tick)
        if (wall != baseline.activeElapsed(tick)) WallTime(wall)
    }
}
