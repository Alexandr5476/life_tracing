package com.alexandr5476.lifetracing.domain

import java.time.Duration
import java.time.Instant

private const val OFFSET_SECONDS = 60

/** The same execution, in the same zone. Only annotations and its starting point are editable while live. */
data class LiveActivityTimingEdit(
    val startedAt: Instant,
    val pauseComments: Map<ActivityExecutionPauseId, String?>,
)

/** Preserve the order presented to the user, including touching and zero-length pauses. */
fun measuredActivityDuration(
    start: Instant,
    end: Instant,
    pauses: List<ActivityExecutionPause>,
): Duration {
    var cursor = start
    for (pause in pauses) {
        require(pause.startedAt >= cursor) { "Pause overlaps its predecessor or precedes the activity" }
        cursor = requireNotNull(pause.endedAt)
        require(cursor >= pause.startedAt && cursor <= end) { "Pause is reversed or outside the activity" }
    }
    return ActivityExecutionDurationCalculator.calculate(start, end, pauses)
}

/** The last pause and completion share one endpoint if the activity finished while paused. */
fun ActivityExecution.withRecordedPauses(correction: ActivityHistoryCorrection): ActivityExecution {
    val edited = correction.pauses
    if (edited == null || (edited.isEmpty() && pauses.isEmpty())) return this
    require(edited.map { it.id } == pauses.map { it.id })
    require(edited.distinctBy { it.id }.size == edited.size)
    val time = requireNotNull(correction.time as? ActivityHistoryTimeCorrection.Timed)
    val points =
        edited.map { pause ->
            pause.copy(
                startedAt = Instant.ofEpochMilli(pause.startedAt.toEpochMilli()),
                endedAt = Instant.ofEpochMilli(requireNotNull(pause.endedAt).toEpochMilli()),
            )
        }
    if (pauses.last().endedAt == completedAt) require(points.last().endedAt == time.completedAt)
    val duration = measuredActivityDuration(time.startedAt, time.completedAt, points)
    return copy(pauses = points, activeDuration = duration)
}

fun ActivityExecution.editLiveTiming(
    timing: LiveActivityTimingEdit,
    snapshot: ActivityConfigSnapshot,
    now: Instant,
): ActivityExecution {
    require(context == ActivityExecutionContext.STANDALONE && completedAt == null && deletedAt == null)
    require(timing.pauseComments.keys.all(pauses.map { it.id }.toSet()::contains))
    val start = Instant.ofEpochMilli(timing.startedAt.toEpochMilli())
    require(start <= now && (pauses.firstOrNull()?.startedAt ?: now) >= start)
    if (snapshot.timeTrackingMode == TimeTrackingMode.TIMER &&
        snapshot.settings.timerZeroBehavior == TimerZeroBehavior.FINISH &&
        start != startedAt
    ) {
        // Starting earlier must never silently discard a later, actually recorded pause.
        var due = start.plus(requireNotNull(snapshot.timerTarget))
        for (pause in pauses) {
            require(due > pause.startedAt) { "The edited timer would end before a recorded pause" }
            pause.endedAt?.let { due = due.plus(Duration.between(pause.startedAt, it)) }
        }
    }
    val local = start.atZone(originalZoneId)
    return copy(
        startedAt = start,
        originalUtcOffsetMinutes =
            if (start == startedAt) originalUtcOffsetMinutes else local.offset.totalSeconds / OFFSET_SECONDS,
        primaryLocalDate = if (start == startedAt) primaryLocalDate else local.toLocalDate(),
        pauses = pauses.map { it.copy(comment = timing.pauseComments.getOrDefault(it.id, it.comment)) },
    )
}
