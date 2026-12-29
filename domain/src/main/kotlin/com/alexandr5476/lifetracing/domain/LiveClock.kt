package com.alexandr5476.lifetracing.domain

import java.time.Duration
import java.time.Instant

enum class LiveClockKind { ELAPSED, REMAINING, OVERTIME, TRANSITION }

data class LiveClock(
    val kind: LiveClockKind,
    val value: Duration,
    val running: Boolean,
    val showSeconds: Boolean = true,
) {
    val countsDown: Boolean get() = kind == LiveClockKind.REMAINING || kind == LiveClockKind.TRANSITION

    fun originAt(observedAt: Instant): Instant? =
        when {
            !running -> null
            countsDown -> observedAt.plus(value)
            else -> observedAt.minus(value)
        }
}

/** Constant work per tick. Time spent waiting or on an unmeasured step isn't an activity duration. */
fun RuntimeDisplayBaseline.mainClock(now: Long): LiveClock? {
    val running = identity.sessionState == ActiveSessionState.RUNNING
    val transition = transitionCountdownRemaining(now)
    val timer = timerRemaining(now)
    return when {
        transition != null -> LiveClock(LiveClockKind.TRANSITION, transition, running && !transition.isZero)
        timer != null -> {
            val over = timerOvertime(now)
            if (timer.isZero && over != null) {
                LiveClock(LiveClockKind.OVERTIME, over, running)
            } else {
                LiveClock(LiveClockKind.REMAINING, timer, running && !timer.isZero)
            }
        }
        identity is RuntimeDisplayIdentity.Activity ->
            LiveClock(
                LiveClockKind.ELAPSED,
                activeElapsed(now),
                running,
                showStopwatchSeconds,
            )
        else ->
            currentStepStopwatchElapsed(
                now,
            )?.let { LiveClock(LiveClockKind.ELAPSED, it, running, showStopwatchSeconds) }
    }
}
