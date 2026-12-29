@file:Suppress("LongParameterList", "MaxLineLength", "TooManyFunctions")

package com.alexandr5476.lifetracing.data.persistence

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

internal data class PlanSnapshotSummaryRow(
    val id: String,
    val name: String,
    @androidx.room.ColumnInfo(name = "short_comment") val shortComment: String?,
    @androidx.room.ColumnInfo(name = "source_template_id") val sourceTemplateId: String?,
    @androidx.room.ColumnInfo(name = "source_revision") val sourceRevision: Long?,
)

internal data class PlanActivitySnapshotSummaryRow(
    val id: String,
    val name: String,
    @androidx.room.ColumnInfo(name = "short_comment") val shortComment: String?,
    @androidx.room.ColumnInfo(name = "source_template_id") val sourceTemplateId: String?,
    @androidx.room.ColumnInfo(name = "source_revision") val sourceRevision: Long?,
    @androidx.room.ColumnInfo(name = "time_tracking_mode") val timeTrackingMode: String,
    @androidx.room.ColumnInfo(name = "timer_target_ms") val timerTargetMs: Long?,
)

internal data class PlanSourceMetadataRow(
    val id: String,
    val revision: Long,
    @androidx.room.ColumnInfo(name = "deleted_at_ms") val deletedAtMs: Long?,
)

internal data class PlanActivityExecutionLinkRow(
    val id: String,
    @androidx.room.ColumnInfo(name = "snapshot_id") val snapshotId: String,
    @androidx.room.ColumnInfo(name = "plan_entry_id") val planEntryId: String?,
    @androidx.room.ColumnInfo(name = "context_type") val contextType: String,
    val status: String,
    @androidx.room.ColumnInfo(name = "completed_at_ms") val completedAtMs: Long?,
    val reassigned: Boolean = false,
)

internal data class PlanSequenceExecutionLinkRow(
    val id: String,
    @androidx.room.ColumnInfo(name = "snapshot_id") val snapshotId: String,
    @androidx.room.ColumnInfo(name = "plan_entry_id") val planEntryId: String?,
    val status: String,
    @androidx.room.ColumnInfo(name = "ended_at_ms") val endedAtMs: Long?,
)

@Dao
internal abstract class PlanEntryDao {
    @Query("SELECT * FROM plan_entries WHERE id = :id")
    abstract fun getById(id: String): PlanEntryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract fun insert(plan: PlanEntryEntity)

    @Query(
        "SELECT * FROM plan_entries WHERE status = 'PLANNED' AND precision = 'DAY' AND scheduled_instant_ms IS NULL AND planned_day BETWEEN :startDate AND :endDate ORDER BY planned_day, created_at_ms, id",
    )
    abstract fun getFloatingDays(
        startDate: String,
        endDate: String,
    ): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status = 'PLANNED' AND scheduled_instant_ms >= :startMs AND scheduled_instant_ms < :endMs ORDER BY scheduled_instant_ms, created_at_ms, id",
    )
    abstract fun getExactDays(
        startMs: Long,
        endMs: Long,
    ): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status IN ('PLANNED', 'FULFILLED') AND precision = 'DAY' " +
            "AND scheduled_instant_ms IS NULL AND planned_day = :date ORDER BY created_at_ms, id",
    )
    abstract fun getDailyFloatingDay(date: String): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status IN ('PLANNED', 'FULFILLED') AND precision = 'DAY' " +
            "AND scheduled_instant_ms >= :startMs AND scheduled_instant_ms < :endMs " +
            "ORDER BY scheduled_instant_ms, created_at_ms, id",
    )
    abstract fun getDailyExactDay(
        startMs: Long,
        endMs: Long,
    ): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status IN ('PLANNED', 'FULFILLED') AND precision = 'DAY' " +
            "AND scheduled_instant_ms IS NULL AND planned_day BETWEEN :startDate AND :endDate " +
            "ORDER BY planned_day, created_at_ms, id",
    )
    abstract fun getSupportedFloatingDays(
        startDate: String,
        endDate: String,
    ): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status IN ('PLANNED', 'FULFILLED') AND precision = 'DAY' " +
            "AND scheduled_instant_ms >= :startMs AND scheduled_instant_ms < :endMs " +
            "ORDER BY scheduled_instant_ms, created_at_ms, id",
    )
    abstract fun getSupportedExactDays(
        startMs: Long,
        endMs: Long,
    ): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status IN ('PLANNED', 'FULFILLED') AND precision = 'WEEK' " +
            "AND planned_week_start = :weekStart ORDER BY created_at_ms, id",
    )
    abstract fun getDailyWeek(weekStart: String): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status = 'PLANNED' AND precision = 'WEEK' AND planned_week_start = :weekStart ORDER BY created_at_ms, id",
    )
    abstract fun getWeek(weekStart: String): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status = 'PLANNED' AND precision = 'MONTH' AND planned_month = :month ORDER BY created_at_ms, id",
    )
    abstract fun getMonth(month: String): List<PlanEntryEntity>

    @Query("SELECT * FROM plan_entries WHERE status = 'CANCELLED' ORDER BY cancelled_at_ms DESC, id")
    abstract fun getCancelled(): List<PlanEntryEntity>

    @Query(
        "SELECT * FROM plan_entries WHERE status = 'CANCELLED' AND precision IN ('DAY', 'WEEK') " +
            "ORDER BY cancelled_at_ms DESC, id LIMIT :limit OFFSET :offset",
    )
    abstract fun getCancelledSupportedPage(
        limit: Int,
        offset: Int,
    ): List<PlanEntryEntity>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM activity_executions WHERE plan_entry_id = :id AND context_type = 'STANDALONE' AND status IN ('RUNNING', 'PAUSED') LIMIT 1)",
    )
    abstract fun hasLiveActivity(id: String): Boolean

    @Query(
        "SELECT EXISTS(SELECT 1 FROM sequence_executions WHERE plan_entry_id = :id AND status IN ('RUNNING', 'PAUSED') LIMIT 1)",
    )
    abstract fun hasLiveSequence(id: String): Boolean

    @Query(
        "SELECT id, snapshot_id, plan_entry_id, context_type, status, completed_at_ms, 0 AS reassigned " +
            "FROM activity_executions " +
            "WHERE plan_entry_id IN (:planIds) AND context_type = 'STANDALONE' AND status IN ('RUNNING', 'PAUSED')",
    )
    abstract fun liveActivityLinks(planIds: List<String>): List<PlanActivityExecutionLinkRow>

    @Query(
        "SELECT id, snapshot_id, plan_entry_id, status, ended_at_ms FROM sequence_executions " +
            "WHERE plan_entry_id IN (:planIds) AND status IN ('RUNNING', 'PAUSED')",
    )
    abstract fun liveSequenceLinks(planIds: List<String>): List<PlanSequenceExecutionLinkRow>

    @Query(
        """SELECT e.id, e.snapshot_id, e.plan_entry_id, e.context_type, e.status, e.completed_at_ms,
            EXISTS(SELECT 1 FROM plan_activity_replacements r WHERE r.execution_id = e.id
                AND r.plan_id = e.plan_entry_id AND r.snapshot_id = e.snapshot_id) AS reassigned
            FROM activity_executions e WHERE e.id IN (:ids)""",
    )
    abstract fun activityExecutionLinks(ids: List<String>): List<PlanActivityExecutionLinkRow>

    @Query(
        "SELECT id, snapshot_id, plan_entry_id, status, ended_at_ms FROM sequence_executions WHERE id IN (:ids)",
    )
    abstract fun sequenceExecutionLinks(ids: List<String>): List<PlanSequenceExecutionLinkRow>

    @Query(
        "UPDATE plan_entries SET status = 'CANCELLED', cancelled_at_ms = :atMs, fulfilled_at_ms = NULL, " +
            "updated_at_ms = :atMs WHERE id = :id AND status = 'PLANNED' AND updated_at_ms = :expectedUpdatedAtMs",
    )
    abstract fun cancel(
        id: String,
        expectedUpdatedAtMs: Long,
        atMs: Long,
    ): Int

    @Query(
        "UPDATE plan_entries SET status = 'PLANNED', cancelled_at_ms = NULL, fulfilled_at_ms = NULL, " +
            "updated_at_ms = :atMs WHERE id = :id AND status = 'CANCELLED' AND updated_at_ms = :expectedUpdatedAtMs",
    )
    abstract fun restore(
        id: String,
        expectedUpdatedAtMs: Long,
        atMs: Long,
    ): Int

    @Query(
        "UPDATE plan_entries SET precision = :precision, planned_day = :plannedDay, " +
            "planned_week_start = :plannedWeekStart, planned_month = :plannedMonth, " +
            "scheduled_instant_ms = :scheduledInstantMs, creation_zone_id = :creationZoneId, updated_at_ms = :atMs " +
            "WHERE id = :id AND status = 'PLANNED' AND updated_at_ms = :expectedUpdatedAtMs",
    )
    abstract fun reschedule(
        id: String,
        expectedUpdatedAtMs: Long,
        precision: String,
        plannedDay: String?,
        plannedWeekStart: String?,
        plannedMonth: String?,
        scheduledInstantMs: Long?,
        creationZoneId: String?,
        atMs: Long,
    ): Int

    @Query(
        "UPDATE plan_entries SET activity_snapshot_id = :snapshotId, source_revision = :sourceRevision, " +
            "updated_at_ms = :atMs WHERE id = :id AND status = 'PLANNED' " +
            "AND activity_snapshot_id = :expectedSnapshotId AND updated_at_ms = :expectedUpdatedAtMs",
    )
    abstract fun replaceActivitySnapshot(
        id: String,
        expectedSnapshotId: String,
        expectedUpdatedAtMs: Long,
        snapshotId: String,
        sourceRevision: Long,
        atMs: Long,
    ): Int

    @Query(
        "UPDATE plan_entries SET sequence_plan_snapshot_id = :snapshotId, source_revision = :sourceRevision, " +
            "updated_at_ms = :atMs WHERE id = :id AND status = 'PLANNED' " +
            "AND sequence_plan_snapshot_id = :expectedSnapshotId AND updated_at_ms = :expectedUpdatedAtMs",
    )
    abstract fun replaceSequenceSnapshot(
        id: String,
        expectedSnapshotId: String,
        expectedUpdatedAtMs: Long,
        snapshotId: String,
        sourceRevision: Long,
        atMs: Long,
    ): Int

    @Query(
        "UPDATE plan_entries SET status = 'FULFILLED', fulfilled_activity_execution_id = :executionId, fulfilled_sequence_execution_id = NULL, fulfilled_at_ms = :atMs, cancelled_at_ms = NULL, updated_at_ms = :atMs WHERE id = :id AND status = 'PLANNED' AND trackable_kind = 'ACTIVITY' AND activity_snapshot_id = :snapshotId",
    )
    abstract fun fulfillActivity(
        id: String,
        snapshotId: String,
        executionId: String,
        atMs: Long,
    ): Int

    @Query(
        "UPDATE plan_entries SET status = 'FULFILLED', fulfilled_activity_execution_id = :executionId, " +
            "fulfilled_sequence_execution_id = NULL, fulfilled_at_ms = :completedAtMs, cancelled_at_ms = NULL, " +
            "updated_at_ms = :commandAtMs WHERE id = :id AND status = 'PLANNED' " +
            "AND trackable_kind = 'ACTIVITY' AND activity_snapshot_id = :snapshotId " +
            "AND updated_at_ms = :expectedUpdatedAtMs",
    )
    abstract fun fulfillHistoricalActivity(
        id: String,
        snapshotId: String,
        executionId: String,
        expectedUpdatedAtMs: Long,
        completedAtMs: Long,
        commandAtMs: Long,
    ): Int

    @Query(
        "UPDATE plan_entries SET status = 'FULFILLED', fulfilled_sequence_execution_id = :executionId, fulfilled_activity_execution_id = NULL, fulfilled_at_ms = :atMs, cancelled_at_ms = NULL, updated_at_ms = MAX(updated_at_ms, :commandAtMs) WHERE id = :id AND status = 'PLANNED' AND trackable_kind = 'SEQUENCE' AND sequence_plan_snapshot_id = :snapshotId",
    )
    abstract fun fulfillSequence(
        id: String,
        snapshotId: String,
        executionId: String,
        atMs: Long,
        commandAtMs: Long = atMs,
    ): Int

    @Query(
        "UPDATE plan_entries SET fulfilled_at_ms = :fulfilledAtMs, updated_at_ms = :updatedAtMs " +
            "WHERE id = :id AND trackable_kind = 'SEQUENCE' AND status = 'FULFILLED' " +
            "AND sequence_plan_snapshot_id = :snapshotId AND fulfilled_sequence_execution_id = :executionId " +
            "AND fulfilled_at_ms = :expectedFulfilledAtMs AND updated_at_ms = :expectedUpdatedAtMs",
    )
    abstract fun correctFulfilledSequenceHistory(
        id: String,
        snapshotId: String,
        executionId: String,
        expectedFulfilledAtMs: Long,
        expectedUpdatedAtMs: Long,
        fulfilledAtMs: Long,
        updatedAtMs: Long,
    ): Int

    @Query("SELECT EXISTS(SELECT 1 FROM plan_entries WHERE activity_snapshot_id = :id LIMIT 1)")
    abstract fun hasActivityPlanReference(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM plan_entries WHERE sequence_plan_snapshot_id = :id LIMIT 1)")
    abstract fun hasSequencePlanReference(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM sequence_nodes WHERE activity_snapshot_id = :id LIMIT 1)")
    abstract fun hasSequenceNodeReference(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM sequence_snapshot_nodes WHERE activity_snapshot_id = :id LIMIT 1)")
    abstract fun hasSequenceSnapshotNodeReference(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM activity_executions WHERE snapshot_id = :id LIMIT 1)")
    abstract fun hasActivityExecutionReference(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM sequence_occurrences WHERE activity_snapshot_id = :id LIMIT 1)")
    abstract fun hasSequenceOccurrenceReference(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM sequence_executions WHERE snapshot_id = :id LIMIT 1)")
    abstract fun hasSequenceExecutionReference(id: String): Boolean

    @Query(
        "SELECT snapshots.id, snapshots.name, snapshots.short_comment, snapshots.source_template_id, " +
            "snapshots.source_revision, snapshots.time_tracking_mode, snapshots.timer_target_ms " +
            "FROM (" + DISPLAY_ACTIVITY_SNAPSHOTS + ") AS snapshots " +
            "INNER JOIN activity_snapshot_settings AS settings " +
            "ON settings.snapshot_id = snapshots.id WHERE snapshots.id IN (:ids)",
    )
    abstract fun activitySummaries(ids: List<String>): List<PlanActivitySnapshotSummaryRow>

    @Query(
        "SELECT snapshots.id, snapshots.name, snapshots.short_comment, snapshots.source_template_id, " +
            "snapshots.source_revision FROM sequence_snapshots AS snapshots " +
            "INNER JOIN sequence_snapshot_settings AS settings ON settings.sequence_snapshot_id = snapshots.id " +
            "WHERE snapshots.id IN (:ids)",
    )
    abstract fun sequenceSummaries(ids: List<String>): List<PlanSnapshotSummaryRow>

    @Query("SELECT id, revision, deleted_at_ms FROM activity_templates WHERE id IN (:ids)")
    abstract fun activitySources(ids: List<String>): List<PlanSourceMetadataRow>

    @Query("SELECT id, revision, deleted_at_ms FROM sequence_templates WHERE id IN (:ids)")
    abstract fun sequenceSources(ids: List<String>): List<PlanSourceMetadataRow>

    @Query(
        "UPDATE activity_template_user_state SET last_used_at_ms = " +
            "CASE WHEN last_used_at_ms IS NULL OR last_used_at_ms < :atMs THEN :atMs ELSE last_used_at_ms END " +
            "WHERE activity_template_id = :id",
    )
    abstract fun touchActivitySource(
        id: String,
        atMs: Long,
    ): Int

    @Query(
        "UPDATE sequence_template_user_state SET last_used_at_ms = " +
            "CASE WHEN last_used_at_ms IS NULL OR last_used_at_ms < :atMs THEN :atMs ELSE last_used_at_ms END " +
            "WHERE sequence_template_id = :id",
    )
    abstract fun touchSequenceSource(
        id: String,
        atMs: Long,
    ): Int
}
