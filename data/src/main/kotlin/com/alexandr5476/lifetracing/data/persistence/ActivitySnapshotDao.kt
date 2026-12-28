package com.alexandr5476.lifetracing.data.persistence

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/** Read projection only. All writes and lineage checks retain the stored snapshot label. */
internal const val DISPLAY_ACTIVITY_SNAPSHOTS =
    "SELECT s.id, COALESCE(t.name, s.name) AS name, s.short_comment, s.time_tracking_mode, " +
        "s.timer_target_ms, s.source_template_id, s.source_revision, s.statistics_series_id, " +
        "s.locally_modified, s.created_at_ms FROM activity_snapshots AS s " +
        "LEFT JOIN activity_templates AS t ON t.id = s.source_template_id"

internal data class ActivitySnapshotAggregateEntity(
    val snapshot: ActivitySnapshotEntity,
    val settings: ActivitySnapshotSettingsEntity,
    val fields: List<ActivitySnapshotFieldEntity> = emptyList(),
    val options: List<ActivitySnapshotCategoryOptionEntity> = emptyList(),
)

internal data class ActivitySnapshotSummaryEntity(
    val id: String,
    val name: String,
    @androidx.room.ColumnInfo(name = "short_comment") val shortComment: String?,
    @androidx.room.ColumnInfo(name = "time_tracking_mode") val timeTrackingMode: String,
    @androidx.room.ColumnInfo(name = "timer_target_ms") val timerTargetMs: Long?,
)

@Dao
@Suppress("TooManyFunctions") // Aggregate persistence stays in one focused transactional DAO.
internal abstract class ActivitySnapshotDao {
    @Query("SELECT * FROM activity_snapshots WHERE id = :id")
    abstract fun getById(id: String): ActivitySnapshotEntity?

    @Query(
        "SELECT id, name, short_comment, time_tracking_mode, timer_target_ms " +
            "FROM (" + DISPLAY_ACTIVITY_SNAPSHOTS + ") WHERE id IN (:ids)",
    )
    abstract fun getSummaries(ids: List<String>): List<ActivitySnapshotSummaryEntity>

    // The step editor must retain local configuration for “save as new” and “update source”.
    @Query(DISPLAY_ACTIVITY_SNAPSHOTS + " AND s.locally_modified = 0 WHERE s.id IN (:ids)")
    protected abstract fun getAuthoringSnapshots(ids: List<String>): List<ActivitySnapshotEntity>

    @Query(DISPLAY_ACTIVITY_SNAPSHOTS + " WHERE s.id IN (:ids)")
    protected abstract fun getLabeledSnapshots(ids: List<String>): List<ActivitySnapshotEntity>

    @Query("SELECT * FROM activity_snapshots WHERE id IN (:ids)")
    protected abstract fun getByIds(ids: List<String>): List<ActivitySnapshotEntity>

    @Query("SELECT * FROM activity_snapshot_settings WHERE snapshot_id = :snapshotId")
    abstract fun getSettings(snapshotId: String): ActivitySnapshotSettingsEntity?

    @Query("SELECT * FROM activity_snapshot_settings WHERE snapshot_id IN (:ids)")
    protected abstract fun getSettingsByIds(ids: List<String>): List<ActivitySnapshotSettingsEntity>

    @Query("SELECT * FROM activity_snapshot_fields WHERE snapshot_id = :snapshotId ORDER BY position, id")
    abstract fun getFields(snapshotId: String): List<ActivitySnapshotFieldEntity>

    @Query("SELECT * FROM activity_snapshot_fields WHERE snapshot_id IN (:ids) ORDER BY snapshot_id, position, id")
    protected abstract fun getFieldsByIds(ids: List<String>): List<ActivitySnapshotFieldEntity>

    @Query(
        "SELECT options.* FROM activity_snapshot_category_options AS options " +
            "INNER JOIN activity_snapshot_fields AS fields ON fields.id = options.snapshot_field_id " +
            "WHERE fields.snapshot_id = :snapshotId ORDER BY fields.position, options.position, options.id",
    )
    abstract fun getOptions(snapshotId: String): List<ActivitySnapshotCategoryOptionEntity>

    @Query(
        "SELECT options.* FROM activity_snapshot_category_options AS options " +
            "INNER JOIN activity_snapshot_fields AS fields ON fields.id = options.snapshot_field_id " +
            "WHERE fields.snapshot_id IN (:ids) " +
            "ORDER BY fields.snapshot_id, fields.position, options.position, options.id",
    )
    protected abstract fun getOptionsByIds(ids: List<String>): List<ActivitySnapshotCategoryOptionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract fun insertSnapshot(snapshot: ActivitySnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract fun insertSettings(settings: ActivitySnapshotSettingsEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract fun insertFields(fields: List<ActivitySnapshotFieldEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract fun insertOptions(options: List<ActivitySnapshotCategoryOptionEntity>)

    @Query("DELETE FROM activity_snapshots WHERE id = :id")
    abstract fun hardDelete(id: String): Int

    @Transaction
    open fun insertAggregate(aggregate: ActivitySnapshotAggregateEntity) {
        insertSnapshot(aggregate.snapshot)
        insertSettings(aggregate.settings)
        if (aggregate.fields.isNotEmpty()) insertFields(aggregate.fields)
        if (aggregate.options.isNotEmpty()) insertOptions(aggregate.options)
    }

    @Transaction
    open fun getAggregate(id: String): ActivitySnapshotAggregateEntity? {
        val snapshot = getById(id) ?: return null
        val settings = checkNotNull(getSettings(id)) { "Snapshot $id is missing settings" }
        return ActivitySnapshotAggregateEntity(snapshot, settings, getFields(id), getOptions(id))
    }

    @Transaction
    open fun getAggregates(ids: List<String>): List<ActivitySnapshotAggregateEntity> =
        if (ids.isEmpty()) emptyList() else hydrate(ids, getByIds(ids))

    @Transaction
    open fun authoringAggregates(ids: List<String>): List<ActivitySnapshotAggregateEntity> =
        if (ids.isEmpty()) emptyList() else hydrate(ids, getAuthoringSnapshots(ids))

    @Transaction
    open fun displayAggregate(id: String): ActivitySnapshotAggregateEntity? =
        displayAggregates(listOf(id)).singleOrNull()

    @Transaction
    open fun displayAggregates(ids: List<String>): List<ActivitySnapshotAggregateEntity> =
        if (ids.isEmpty()) emptyList() else hydrate(ids, getLabeledSnapshots(ids))

    private fun hydrate(
        ids: List<String>,
        rows: List<ActivitySnapshotEntity>,
    ): List<ActivitySnapshotAggregateEntity> {
        val settings = getSettingsByIds(ids).associateBy(ActivitySnapshotSettingsEntity::snapshotId)
        val fields = getFieldsByIds(ids).groupBy(ActivitySnapshotFieldEntity::snapshotId)
        val fieldOwners = fields.flatMap { (snapshotId, rows) -> rows.map { it.id to snapshotId } }.toMap()
        val options = getOptionsByIds(ids).groupBy { fieldOwners[it.snapshotFieldId] }
        return rows.map { snapshot ->
            ActivitySnapshotAggregateEntity(
                snapshot,
                checkNotNull(settings[snapshot.id]) { "Snapshot ${snapshot.id} is missing settings" },
                fields[snapshot.id].orEmpty(),
                options[snapshot.id].orEmpty(),
            )
        }
    }
}
