package com.alexandr5476.lifetracing.domain

/** Stateless commands that can be issued without an editor or a confirmation screen. */
enum class LiveControl {
    FINISH_ACTIVITY,
    COMPLETE_STEP,
    PREVIOUS_STEP,
    SWITCH,
}

val ActiveSequenceState.canCompleteStep: Boolean get() = this == ActiveSequenceState.RUNNING_CURRENT

/** Ordered by priority. An automatic transition, pause or wait cannot complete a future step. */
fun ActiveRuntime.availableControls(): List<LiveControl> =
    when (this) {
        is ActiveActivityRuntime -> listOf(LiveControl.FINISH_ACTIVITY, LiveControl.SWITCH)
        is ActiveSequenceRuntime ->
            buildList {
                val canComplete = ActiveSequenceStateResolver.resolve(this@availableControls).canCompleteStep
                if (canComplete) add(LiveControl.COMPLETE_STEP)
                if (execution.previousCompletedStep() != null) add(LiveControl.PREVIOUS_STEP)
                if (canComplete && nextRemainingOccurrence(execution) == null) add(LiveControl.SWITCH)
            }
    }
