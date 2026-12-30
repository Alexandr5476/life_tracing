package com.alexandr5476.lifetracing.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

data class DailyQuery(
    val selectedDate: LocalDate,
    val now: Instant,
    val completedHistoryLimit: Int,
    val zoneId: ZoneId? = null,
) {
    init {
        require(completedHistoryLimit > 0) { "Daily completed-history limit must be positive" }
    }
}

data class DailyRead(
    val dayPlans: List<DailyPlan>,
    val weekPlans: List<DailyPlan>,
    val completedHistory: List<CompletedHistoryRoot>,
    val active: DailyActive?,
    // Nullable for legacy read adapters; canonical repositories always supply their captured context.
    val temporalContext: CalendarTemporalContext? = null,
)

data class DailyPlan(
    val plan: PlanEntry,
    val effectiveLocalDate: LocalDate,
    val exactLocalTime: LocalTime?,
    val snapshot: DailyPlanSnapshot,
    val sourceState: PlanSourceState,
    val engaged: Boolean,
    val overdue: Boolean,
    val exactUtcOffset: ZoneOffset? = null,
)

sealed interface DailyPlanSnapshot {
    val title: String
    val shortComment: String?

    data class Activity(
        val value: ActivityConfigSnapshot,
    ) : DailyPlanSnapshot {
        override val title = value.name
        override val shortComment = value.shortComment
    }

    data class Sequence(
        val value: DailySequencePlanMetadata,
    ) : DailyPlanSnapshot {
        override val title = value.name
        override val shortComment = value.shortComment
    }
}

data class DailySequencePlanMetadata(
    val id: SequenceSnapshotId,
    val name: String,
    val shortComment: String?,
    val sourceTemplateId: SequenceTemplateId?,
    val sourceRevision: Long?,
)

sealed interface DailyActive {
    val runtime: ActiveRuntime

    data class Activity(
        override val runtime: ActiveActivityRuntime,
    ) : DailyActive

    data class Sequence(
        override val runtime: ActiveSequenceRuntime,
        val state: ActiveSequenceState,
        val current: DailySequenceOccurrence?,
        val next: DailySequenceOccurrence?,
        val completedSteps: Map<SequenceOccurrenceId, RecordedTime> = emptyMap(),
        val completedHighlights: Map<SequenceOccurrenceId, HistoryHighlight> = emptyMap(),
    ) : DailyActive
}

/** An actual end is also the only recorded instant for a no-live completion. */
data class RecordedTime(
    val start: Instant?,
    val end: Instant,
    val zone: ZoneId,
    val endZone: ZoneId?,
    val duration: Duration?,
) {
    val paused: Duration?
        get() {
            if (start == null || duration == null) return null
            val difference = Duration.between(start, end) - duration
            return difference.takeIf { it > Duration.ZERO }
        }

    val offsetDelta: Duration?
        get() {
            if (start == null) return null
            val before = zone.rules.getOffset(start)
            val after = (endZone ?: zone).rules.getOffset(end)
            return Duration.ofSeconds((after.totalSeconds - before.totalSeconds).toLong()).takeUnless { it.isZero }
        }
}

typealias DailyActiveSequenceState = ActiveSequenceState

data class DailySequenceOccurrence(
    val occurrence: RuntimeOccurrence,
    val activity: ActivityConfigSnapshot,
    val effectiveSettings: EffectiveSequenceStepSettings,
)
