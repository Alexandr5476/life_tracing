package com.alexandr5476.lifetracing.domain

import java.time.Instant

/** The selected configuration owns the facts, while the original clock and real pauses survive. */
fun replaceLiveActivity(
    current: ActivityExecution,
    snapshot: ActivityConfigSnapshot,
    at: Instant,
): ActivityExecution {
    require(
        current.context == ActivityExecutionContext.STANDALONE && current.status != ActivityExecutionStatus.COMPLETED,
    )
    val start = requireNotNull(current.startedAt)
    val factory = ActivityExecutionFactory { current.id }
    if (snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
        return factory
            .completeNoLiveNow(snapshot, start, current.originalZoneId, createdAt = current.createdAt)
            .copy(updatedAt = at)
    }
    val timed =
        factory
            .startTimed(snapshot, start, current.createdAt, current.originalZoneId)
            .copy(pauses = current.pauses, status = current.status, updatedAt = at)
    return if (snapshot.timeTrackingMode == TimeTrackingMode.TIMER &&
        snapshot.settings.timerZeroBehavior == TimerZeroBehavior.FINISH
    ) {
        timed.finishAtDeadline(requireNotNull(snapshot.timerTarget), at)
    } else {
        timed
    }
}

private fun ActivityExecution.finishAtDeadline(
    target: java.time.Duration,
    at: Instant,
): ActivityExecution {
    var deadline = requireNotNull(startedAt).plus(target)
    val used = mutableListOf<ActivityExecutionPause>()
    for (pause in pauses.sortedBy { it.startedAt }) {
        if (pause.startedAt >= deadline) break
        val end = pause.endedAt ?: return this
        used += pause
        deadline = deadline.plus(java.time.Duration.between(pause.startedAt, end))
    }
    return if (deadline <= at) {
        copy(
            status = ActivityExecutionStatus.COMPLETED,
            completedAt = deadline,
            activeDuration = target,
            pauses = used,
        )
    } else {
        this
    }
}
