@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceState
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.LiveClock
import com.alexandr5476.lifetracing.domain.LiveClockKind
import com.alexandr5476.lifetracing.domain.RuntimeOccurrence
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.mainClock
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.ui.DurationMetric
import com.alexandr5476.lifetracing.ui.components.ItemHeading
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.durationText
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.spacing
import com.alexandr5476.lifetracing.ui.timerLabel
import java.time.Duration

@Composable
internal fun sequenceStateDescription(state: ActiveSequenceState): String =
    stringResource(
        when (state) {
            ActiveSequenceState.RUNNING_CURRENT -> R.string.daily_sequence_running_current
            ActiveSequenceState.PAUSED_CURRENT -> R.string.daily_sequence_paused_current
            ActiveSequenceState.WAITING_NEXT -> R.string.daily_waiting
            ActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN -> R.string.daily_sequence_running_transition
            ActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN -> R.string.daily_sequence_paused_transition
        },
    )

@Composable
internal fun WallTime(total: Duration) {
    val description = stringResource(R.string.daily_sequence_total, spokenDuration(total))
    FlowRow(
        Modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Text(stringResource(R.string.day_wall_time), style = MaterialTheme.typography.labelMedium)
        Text(durationText(total), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun PauseStatus(elapsed: Duration?) {
    val style = MaterialTheme.typography.titleSmall
    if (elapsed == null) {
        Text(stringResource(R.string.daily_paused), style = style)
    } else {
        DurationMetric(R.string.live_pause_clock, elapsed, style)
    }
}

/** The status label can share its accessible name with a containing, clickable session card. */
@Composable
internal fun SequenceStatus(
    runtime: ActiveSequenceRuntime,
    state: ActiveSequenceState,
    displayTime: DisplayTime,
    modifier: Modifier = Modifier,
    upcoming: @Composable () -> Unit,
) {
    val baseline = displayTime.forRuntime(runtime)
    val tick = displayTime.now
    if (state == ActiveSequenceState.PAUSED_CURRENT || state == ActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN) {
        PauseStatus(baseline?.currentPauseElapsed(tick))
    }
    when (state) {
        ActiveSequenceState.WAITING_NEXT -> {
            Text(stringResource(R.string.daily_waiting), modifier, style = MaterialTheme.typography.labelLarge)
            upcoming()
        }
        ActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN,
        ActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN,
        -> {
            Text(
                stringResource(R.string.daily_transition_countdown),
                modifier,
                style = MaterialTheme.typography.labelLarge,
            )
            upcoming()
            TransitionTime(baseline?.mainClock(tick))
        }
        else -> Unit
    }
}

@Composable
private fun TransitionTime(clock: LiveClock?) {
    val remaining = clock?.takeIf { it.kind == LiveClockKind.TRANSITION }?.value
    val unavailable = stringResource(R.string.daily_timing_unavailable)
    val description =
        stringResource(
            R.string.daily_countdown_remaining,
            remaining?.let { spokenDuration(it) } ?: unavailable,
        )
    Text(
        remaining?.let { durationText(it) } ?: unavailable,
        Modifier.semantics { contentDescription = description },
        style = MaterialTheme.typography.displaySmall,
    )
}

@Composable
internal fun CurrentStep(
    runtime: ActiveSequenceRuntime,
    occurrence: RuntimeOccurrence,
    activity: ActivityConfigSnapshot,
    clock: LiveClock?,
    mainValue: String? = activity.mainValueText(),
) {
    val identity =
        stringResource(R.string.daily_current_occurrence, occurrence.runtimePosition.toLong() + 1, activity.name)
    Column(Modifier.fillMaxWidth()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            Text(
                stringResource(R.string.day_current_step),
                Modifier.describedByParent(),
                style = MaterialTheme.typography.labelMedium,
            )
            occurrence.repeatIteration?.let {
                Text(
                    stringResource(R.string.history_repeat_iteration, it),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            StepStart(runtime, occurrence)
        }
        ItemHeading(activity.name, Modifier.semantics { contentDescription = identity })
        MainReadout(activity, clock, mainValue)
    }
}

@Composable
internal fun MainReadout(
    activity: ActivityConfigSnapshot,
    clock: LiveClock?,
    currentStepValue: String? = null,
) {
    val unavailable = stringResource(R.string.daily_timing_unavailable)
    val seconds = clock?.showSeconds != false
    val (value, spoken) =
        when (activity.timeTrackingMode) {
            TimeTrackingMode.STOPWATCH -> {
                val elapsed = clock?.takeIf { it.kind == LiveClockKind.ELAPSED }?.value
                val description = elapsed?.let { spokenDuration(it, seconds) } ?: unavailable
                (elapsed?.let { durationText(it, seconds) } ?: unavailable) to
                    stringResource(R.string.daily_stopwatch_elapsed, description)
            }
            TimeTrackingMode.TIMER ->
                timerLabel(clock, false) to stringResource(R.string.daily_timer_value, timerLabel(clock, true))
            TimeTrackingMode.NO_LIVE_TRACKING -> unmeasuredValue(currentStepValue)
        }
    val large = clock != null && (clock.kind == LiveClockKind.ELAPSED || !clock.value.isZero)
    Text(
        value,
        Modifier.fillMaxWidth().semantics { contentDescription = spoken },
        style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleMedium,
    )
}

private fun ActivityConfigSnapshot.mainValueText(): String? =
    fields.singleOrNull { it.isMainValue }?.let { field ->
        field.defaultNumberScaled?.let {
            listOfNotNull(formatLauncherNumber(it, field.displayPrecision), field.unit).joinToString(" ")
        }
    }

@Composable
private fun unmeasuredValue(value: String?): Pair<String, String> =
    (value ?: stringResource(R.string.daily_no_live_current_step)) to
        stringResource(R.string.daily_no_live_value, value ?: stringResource(R.string.daily_no_main_value))
