package com.alexandr5476.lifetracing.runtime

import android.content.Context
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.LiveClock
import com.alexandr5476.lifetracing.domain.LiveClockKind
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.WallMonotonicAnchor
import com.alexandr5476.lifetracing.domain.mainClock
import com.alexandr5476.lifetracing.domain.nextRemainingOccurrence
import com.alexandr5476.lifetracing.ui.durationLabel
import com.alexandr5476.lifetracing.ui.timerReading
import java.time.Instant

internal data class LiveNotification(
    val title: String,
    val detail: String,
    val chronometerAt: Instant?,
    val countDown: Boolean,
)

internal fun ActiveSequenceRuntime.notificationStep() =
    execution.currentOccurrenceId?.let { id -> execution.occurrences.single { it.id == id } }
        ?: nextRemainingOccurrence(execution)

internal fun Context.liveNotification(
    runtime: ActiveRuntime,
    observedAt: Instant,
): LiveNotification {
    val baseline = RuntimeDisplayBaseline.capture(runtime, WallMonotonicAnchor(observedAt, 0), 0)
    val clock = baseline.mainClock(0)
    val title =
        when (runtime) {
            is ActiveActivityRuntime -> runtime.snapshot.name
            is ActiveSequenceRuntime -> runtime.snapshot.name
        }
    val detail =
        buildList {
            when (runtime.session.state) {
                ActiveSessionState.PAUSED -> add(getString(R.string.daily_pause))
                ActiveSessionState.WAITING_NEXT -> add(getString(R.string.daily_waiting))
                ActiveSessionState.RUNNING -> Unit
            }
            if (runtime is ActiveSequenceRuntime) {
                val step = runtime.notificationStep()
                if (step != null) {
                    add(runtime.activitySnapshots.getValue(step.activitySnapshotId).name)
                    step.repeatIteration?.let { add(getString(R.string.history_repeat_iteration, it)) }
                }
            }
            clock?.let { add(clockText(it)) }
        }
    return LiveNotification(title, detail.joinToString(" · "), clock?.originAt(observedAt), clock?.countsDown == true)
}

private fun Context.clockText(clock: LiveClock): String =
    if (clock.running) {
        getString(
            when (clock.kind) {
                LiveClockKind.ELAPSED -> R.string.history_stopwatch
                LiveClockKind.REMAINING -> R.string.runtime_remaining
                LiveClockKind.OVERTIME -> R.string.runtime_overtime
                LiveClockKind.TRANSITION -> R.string.daily_transition_countdown
            },
        )
    } else {
        val duration = resources.durationLabel(clock.value, clock.showSeconds)
        when (clock.kind) {
            LiveClockKind.ELAPSED -> duration
            LiveClockKind.REMAINING, LiveClockKind.OVERTIME -> resources.timerReading(clock, duration)
            LiveClockKind.TRANSITION -> getString(R.string.expanded_sequence_transition_remaining, duration)
        }
    }
