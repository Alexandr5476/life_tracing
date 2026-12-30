package com.alexandr5476.lifetracing.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class HistoryDateRange(
    val startDate: LocalDate,
    val endDate: LocalDate,
) {
    init {
        require(startDate <= endDate) { "History date range must be ordered" }
    }
}

data class CompletedHistoryQuery(
    val dateRange: HistoryDateRange,
    val limit: Int,
    val continuation: CompletedHistoryCursor? = null,
) {
    init {
        require(limit > 0) { "History result limit must be positive" }
    }
}

enum class CompletedHistoryRootKind { ACTIVITY, SEQUENCE }

/** Stable position in the canonical completed-History order. */
data class CompletedHistoryCursor(
    val primaryLocalDate: LocalDate,
    val completedAt: Instant,
    val kind: CompletedHistoryRootKind,
    val executionId: String,
)

sealed interface CompletedHistoryRoot {
    val title: String
    val shortComment: String?
    val startedAt: Instant?
    val activeDuration: Duration?
    val primaryLocalDate: LocalDate
    val completedAt: Instant
    val originalZoneId: ZoneId
    val originalUtcOffsetMinutes: Int?
    val endZoneId: ZoneId?
}

fun CompletedHistoryRoot.cursor(): CompletedHistoryCursor =
    when (this) {
        is CompletedActivityHistoryRoot ->
            CompletedHistoryCursor(primaryLocalDate, completedAt, CompletedHistoryRootKind.ACTIVITY, executionId.value)
        is CompletedSequenceHistoryRoot ->
            CompletedHistoryCursor(primaryLocalDate, completedAt, CompletedHistoryRootKind.SEQUENCE, executionId.value)
    }

/** A recorded value for a compact history row, never a configured default. */
data class HistoryHighlight(
    val name: String,
    val actual: ActivityHistoryActualValue,
    val unit: String? = null,
    val displayPrecision: Int? = null,
)

fun ActivityConfigSnapshot.historyFieldId(preferences: Map<ActivityTemplateId, ActivityTemplateFieldId>) =
    sourceTemplateId?.let(preferences::get).let { selected ->
        fields.firstOrNull { if (selected == null) it.isMainValue else it.sourceFieldId == selected }?.id
    }

data class CompletedActivityGroup(
    val id: String,
    val name: String,
    val start: Instant,
    val end: Instant,
    val memberCount: Int,
    val zoneId: ZoneId? = null,
    val endZoneId: ZoneId? = null,
    val shortComment: String? = null,
    val highlight: HistoryHighlight? = null,
)

data class CompletedActivityHistoryRoot(
    val executionId: ActivityExecutionId,
    val snapshotId: ActivitySnapshotId,
    override val primaryLocalDate: LocalDate,
    override val completedAt: Instant,
    override val startedAt: Instant?,
    override val activeDuration: Duration?,
    val planEntryId: PlanEntryId?,
    override val title: String,
    override val shortComment: String?,
    val timeTrackingMode: TimeTrackingMode,
    val timerTarget: Duration?,
    override val originalZoneId: ZoneId,
    override val originalUtcOffsetMinutes: Int?,
    val group: CompletedActivityGroup? = null,
    val nestedGroups: List<CompletedActivityGroup> = emptyList(),
    override val endZoneId: ZoneId? = null,
    val highlight: HistoryHighlight? = null,
) : CompletedHistoryRoot {
    val groupPath: List<CompletedActivityGroup> get() = listOfNotNull(group) + nestedGroups
}

data class CompletedSequenceHistoryRoot(
    val executionId: SequenceExecutionId,
    val snapshotId: SequenceSnapshotId,
    override val primaryLocalDate: LocalDate,
    override val completedAt: Instant,
    override val startedAt: Instant,
    val status: SequenceExecutionStatus,
    override val activeDuration: Duration,
    val pauseDuration: Duration,
    val wallDuration: Duration,
    val planEntryId: PlanEntryId?,
    override val title: String,
    override val shortComment: String?,
    override val originalZoneId: ZoneId,
    override val originalUtcOffsetMinutes: Int?,
    override val endZoneId: ZoneId? = null,
) : CompletedHistoryRoot

data class ActivityHistoryDetail(
    val root: CompletedActivityHistoryRoot,
    val updatedAt: Instant,
    val originalZoneId: ZoneId,
    val settings: ActivityTemplateSettings,
    val fields: List<ActivityHistoryField>,
    val pauses: List<ActivityExecutionPause> = emptyList(),
    val sourceTemplateId: ActivityTemplateId? = null,
    val isGroup: Boolean = false,
) {
    // A member remains an ordinary record. Only the group itself derives its interval from other facts.
    val canEditTime: Boolean get() = !isGroup && root.planEntryId == null

    fun canReplaceWith(mode: TimeTrackingMode): Boolean = isGroup || root.timeTrackingMode.canReplaceInHistory(mode)
}

data class ActivityHistoryField(
    val id: ActivitySnapshotFieldId,
    val name: String,
    val type: CustomFieldType,
    val unit: String?,
    val displayPrecision: Int?,
    val isMainValue: Boolean,
    val configuredValue: ActivityHistoryConfiguredValue,
    val actualValue: ActivityHistoryActualValue,
    val categoryOptions: List<ActivityHistoryCategoryOption>,
)

data class ActivityHistoryCategoryOption(
    val id: ActivitySnapshotCategoryOptionId,
    val label: String,
)

sealed interface ActivityHistoryConfiguredValue {
    data object Missing : ActivityHistoryConfiguredValue

    data class Number(
        val scaledValue: Long,
    ) : ActivityHistoryConfiguredValue

    data class Category(
        val optionId: ActivitySnapshotCategoryOptionId,
    ) : ActivityHistoryConfiguredValue

    data class Text(
        val value: String,
    ) : ActivityHistoryConfiguredValue
}

sealed interface ActivityHistoryActualValue {
    data object Missing : ActivityHistoryActualValue

    data class Number(
        val scaledValue: Long,
    ) : ActivityHistoryActualValue

    data class Category(
        val optionId: ActivitySnapshotCategoryOptionId,
        val label: String,
    ) : ActivityHistoryActualValue

    data class Text(
        val value: String,
    ) : ActivityHistoryActualValue
}
