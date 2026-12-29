@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.live

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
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
        if (detail != null) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f),
            ) {
                Text(
                    detail,
                    modifier = Modifier.padding(horizontal = MaterialTheme.spacing.small),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun startLabel(
    time: Instant,
    zone: ZoneId,
    @StringRes label: Int = R.string.day_started_at,
): String = stringResource(label, listClock(LocalConfiguration.current.locales[0]).format(time.atZone(zone)))

private fun ActiveSequenceRuntime.needsTotal(): Boolean {
    val current = execution.occurrences.firstOrNull { it.id == execution.currentOccurrenceId } ?: return true
    return activitySnapshots[current.activitySnapshotId]?.timeTrackingMode != TimeTrackingMode.STOPWATCH ||
        current.enteredAt != execution.startedAt ||
        execution.intervals.any { it.kind != SequenceIntervalKind.ACTIVE_STEP }
}

/** Keep secondary timestamps together, after the clock and controls on both live surfaces. */
@Composable
internal fun SequenceTimes(
    runtime: ActiveSequenceRuntime,
    displayTime: DisplayTime,
) {
    val execution = runtime.execution
    val zone = execution.originalZoneId
    val start = startLabel(execution.startedAt, zone)
    val step =
        remember(execution) {
            execution.occurrences.firstOrNull { it.id == execution.currentOccurrenceId }?.enteredAt
        }
    val showTotal = remember(runtime) { runtime.needsTotal() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large)) {
        Text(start, style = MaterialTheme.typography.labelMedium)
        if (step != null && startLabel(step, zone) != start) {
            Text(startLabel(step, zone, R.string.day_step_started_at), style = MaterialTheme.typography.labelMedium)
        }
        if (showTotal) displayTime.forRuntime(runtime)?.wallElapsed(displayTime.now)?.let { WallTime(it) }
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
