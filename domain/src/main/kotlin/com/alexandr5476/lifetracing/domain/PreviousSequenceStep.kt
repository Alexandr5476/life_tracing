package com.alexandr5476.lifetracing.domain

import java.time.Instant

fun SequenceExecution.previousCompletedStep(): RuntimeOccurrence? =
    occurrences.filter { it.status == RuntimeOccurrenceStatus.COMPLETED }.maxByOrNull { it.runtimePosition }

/** Rebuild only the open end of the timeline, preserving real pauses on either side of the mistaken advance. */
fun SequenceRuntimeState.returnToPreviousStep(
    activity: ActivityConfigSnapshot,
    completedChild: ActivityExecution,
    at: Instant,
    newIntervalId: () -> SequenceIntervalId,
    newPauseId: () -> ActivityExecutionPauseId,
): SequenceRuntimeState {
    val root = execution
    require(root.status == SequenceExecutionStatus.RUNNING || root.status == SequenceExecutionStatus.PAUSED)
    val previous = requireNotNull(root.previousCompletedStep())
    require(completedChild.sequenceOccurrenceId == previous.id)
    val boundary = requireNotNull(previous.completedAt)
    val pauses =
        root.intervals
            .filter { it.kind == SequenceIntervalKind.EXPLICIT_PAUSE && it.startedAt >= boundary }
            .sortedBy { it.startedAt }
    val child =
        if (activity.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
            null
        } else {
            completedChild.copy(
                status =
                    if (root.status == SequenceExecutionStatus.PAUSED) {
                        ActivityExecutionStatus.PAUSED
                    } else {
                        ActivityExecutionStatus.RUNNING
                    },
                completedAt = null,
                endZoneId = null,
                activeDuration = null,
                updatedAt = at,
                pauses =
                    completedChild.pauses +
                        pauses.map { ActivityExecutionPause(newPauseId(), it.startedAt, it.endedAt, it.comment) },
            )
        }
    val restored =
        previous.copy(
            status = RuntimeOccurrenceStatus.CURRENT,
            completedAt = null,
            completionReason = null,
            allowOvertime = child?.pastTimerTarget(activity, at) == true,
            pendingValues = if (child == null) completedChild.values else null,
        )
    return SequenceRuntimeState(
        root.copy(
            currentOccurrenceId = previous.id,
            updatedAt = at,
            occurrences = root.restoreQueue(restored),
            intervals = root.restoreIntervals(previous, boundary, pauses, newIntervalId),
        ),
        child?.let { mapOf(previous.id to it) }.orEmpty(),
    )
}

private fun ActivityExecution.pastTimerTarget(
    activity: ActivityConfigSnapshot,
    at: Instant,
): Boolean {
    val target = activity.timerTarget ?: return false
    val until = pauses.singleOrNull { it.endedAt == null }?.startedAt ?: at
    val completedPauses = pauses.filter { it.endedAt != null }
    return ActivityExecutionDurationCalculator.calculate(requireNotNull(startedAt), until, completedPauses) >= target
}

private fun SequenceExecution.restoreQueue(previous: RuntimeOccurrence): List<RuntimeOccurrence> {
    val frontier =
        occurrences.singleOrNull { it.id == currentOccurrenceId }?.runtimePosition ?: previous.runtimePosition
    return occurrences.map {
        val skipped =
            it.status == RuntimeOccurrenceStatus.SKIPPED &&
                it.runtimePosition > previous.runtimePosition &&
                it.runtimePosition < frontier
        when {
            it.id == previous.id -> previous
            it.id == currentOccurrenceId || skipped ->
                it.copy(
                    status = RuntimeOccurrenceStatus.NOT_STARTED,
                    enteredAt = null,
                    completedAt = null,
                    completionReason = null,
                    allowOvertime = false,
                    pendingValues = null,
                )
            else -> it
        }
    }
}

private fun SequenceExecution.restoreIntervals(
    previous: RuntimeOccurrence,
    boundary: Instant,
    pauses: List<SequenceInterval>,
    newIntervalId: () -> SequenceIntervalId,
): List<SequenceInterval> {
    val segment =
        intervals
            .filter {
                it.occurrenceId == previous.id &&
                    it.endedAt == boundary &&
                    it.kind in setOf(SequenceIntervalKind.ACTIVE_STEP, SequenceIntervalKind.STEP_PAUSE)
            }.maxBy { it.startedAt }
    val earlier = occurrences.filter { it.runtimePosition <= previous.runtimePosition }.mapTo(hashSetOf()) { it.id }
    val prefix =
        intervals.filter {
            it.id != segment.id &&
                it.endedAt != null &&
                it.endedAt <= boundary &&
                (it.startedAt < boundary || it.occurrenceId in earlier)
        }
    val result = prefix.toMutableList()
    var ongoing: SequenceInterval? = segment.copy(endedAt = null)
    for (pause in pauses) {
        ongoing?.let { result += it.copy(endedAt = pause.startedAt) }
        result += pause
        ongoing = pause.endedAt?.let { SequenceInterval(newIntervalId(), segment.kind, it, null, previous.id) }
    }
    ongoing?.let(result::add)
    return result
}
