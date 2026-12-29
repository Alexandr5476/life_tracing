package com.alexandr5476.lifetracing.data.persistence

import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.LiveControl
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.availableControls
import com.alexandr5476.lifetracing.domain.previousCompletedStep
import java.time.Instant
import java.time.ZoneId

data class LiveControlResult(
    val executed: Boolean,
    val latestDeadline: RuntimeDeadlineFeedback?,
)

internal fun lossStopwatch(title: String) =
    ActivityEntrySource.OneOff(ActivitySnapshotDraft(title, null, TimeTrackingMode.STOPWATCH, null))

/** Uses the runtime graph's transaction and Timer observer, including when the UI is absent. */
class LiveControlCommands internal constructor(
    private val live: LiveSessionRepository,
    private val activities: ActivityCommandRepository,
    private val measurement: PreviewRepository,
) {
    /** Null means that the original target was already obsolete. A due boundary wins a race with a tap. */
    fun perform(
        expected: RuntimeDisplayIdentity,
        action: LiveControl,
        at: Instant,
        lossTitle: String,
        zone: ZoneId,
    ): LiveControlResult? =
        live.transactionWithTimerStarts {
            val before = live.getActiveRuntimeLocked() ?: return@transactionWithTimerStarts null
            if (!expected.accepts(before, action)) return@transactionWithTimerStarts null

            if (boundaryReached(before, at)) {
                val result = live.reconcileActiveSession(at)
                measurement.reconcileMeasurement(at, lossTitle, zone)
                val latest = result.appliedEvents.maxByOrNull { it.deadline.at }
                val after = live.getActiveRuntimeLocked()
                if (latest != null || !expected.accepts(after, action)) {
                    return@transactionWithTimerStarts LiveControlResult(false, latest)
                }
            }

            when (before) {
                is ActiveActivityRuntime -> live.completeActiveActivity(at)
                is ActiveSequenceRuntime -> applyStep(before, action, at)
            }
            if (action == LiveControl.SWITCH) {
                check(live.getActiveSessionLocked() == null)
                activities.startLive(lossStopwatch(lossTitle), at, at, zone)
            }
            LiveControlResult(true, null)
        }

    private fun RuntimeDisplayIdentity.accepts(
        runtime: ActiveRuntime?,
        action: LiveControl,
    ) = runtime != null && matches(runtime) && action in runtime.availableControls()

    private fun boundaryReached(
        runtime: ActiveRuntime,
        at: Instant,
    ): Boolean =
        NextRuntimeDeadlineResolver.resolve(runtime)?.at?.let { it <= at } == true ||
            measurement.measurementDeadline()?.at?.let { it <= at } == true

    private fun applyStep(
        runtime: ActiveSequenceRuntime,
        action: LiveControl,
        at: Instant,
    ) {
        val root = runtime.execution
        if (action == LiveControl.PREVIOUS_STEP) {
            live.returnToPrevious(
                root.id,
                requireNotNull(root.previousCompletedStep()).id,
                root.currentOccurrenceId,
                root.updatedAt,
                at,
            )
        } else {
            live.completeCurrentSequenceStep(root.id, requireNotNull(root.currentOccurrenceId), at = at)
        }
    }
}
