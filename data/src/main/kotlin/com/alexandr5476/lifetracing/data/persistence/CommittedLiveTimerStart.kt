package com.alexandr5476.lifetracing.data.persistence

import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionId

/** Evidence emitted once per successful outer live write that creates a Timer execution. */
data class CommittedLiveTimerStart(
    val activityExecutionId: ActivityExecutionId,
    val sequenceExecutionId: SequenceExecutionId? = null,
)
