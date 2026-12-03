package com.alexandr5476.lifetracing.domain

import java.time.Duration
import java.time.Instant

internal object LiveRuntimePolicyFixtures {
    fun engine(): SequenceRuntimeEngine {
        var execution = 0
        var occurrence = 0
        var child = 0
        var pause = 0
        var interval = 0
        return SequenceRuntimeEngine(
            SequenceExecutionFactory(
                { SequenceExecutionId("execution-${++execution}") },
                RuntimeOccurrenceMaterializer { SequenceOccurrenceId("occurrence-${++occurrence}") },
            ),
            ActivityExecutionFactory { ActivityExecutionId("child-${++child}") },
            { ActivityExecutionPauseId("pause-${++pause}") },
            { SequenceIntervalId("interval-${++interval}") },
            { SequenceOccurrenceId("occurrence-${++occurrence}") },
        )
    }

    fun activity(
        id: String,
        mode: TimeTrackingMode,
        timerSeconds: Long? = null,
        zeroBehavior: TimerZeroBehavior = TimerZeroBehavior.FINISH,
    ) = ActivityConfigSnapshot(
        ActivitySnapshotId(id),
        id,
        null,
        mode,
        timerSeconds?.let(Duration::ofSeconds),
        null,
        null,
        null,
        false,
        instant(0),
        ActivityTemplateSettings(timerZeroBehavior = zeroBehavior),
    )

    fun sequence(
        activityIds: List<ActivitySnapshotId>,
        autoAdvance: Boolean,
        countdownSeconds: Long = 0,
        noLiveAccounting: NoLiveTimeAccounting = NoLiveTimeAccounting.ACTIVE,
    ) = SequenceConfigSnapshot(
        SequenceSnapshotId("sequence"),
        "Sequence",
        null,
        null,
        null,
        null,
        instant(0),
        SequenceSnapshotSettings(
            autoAdvance,
            Duration.ofSeconds(99),
            Duration.ofSeconds(countdownSeconds),
            true,
            true,
            false,
            true,
            true,
            noLiveAccounting,
        ),
        nodes =
            activityIds.mapIndexed { index, id ->
                SequenceSnapshotActivityStep(SequenceSnapshotNodeId("step-$index"), index, id)
            },
    )

    fun instant(seconds: Long): Instant = Instant.ofEpochSecond(seconds)
}
