package com.alexandr5476.lifetracing.data.persistence

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal const val FLAT_HISTORY_GROUPS_VERSION = 13
internal const val PREVIEW_GROUPS_VERSION = 14

@Entity(tableName = "history_groups")
internal data class HistoryGroupEntity(
    @PrimaryKey val id: String,
    val name: String,
)

@Entity(
    tableName = "history_group_members",
    primaryKeys = ["execution_id", "group_id"],
    foreignKeys = [
        ForeignKey(
            entity = ActivityExecutionEntity::class,
            parentColumns = ["id"],
            childColumns = ["execution_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = HistoryGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["group_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("group_id")],
)
internal data class HistoryGroupMember(
    @ColumnInfo(name = "execution_id") val executionId: String,
    @ColumnInfo(name = "group_id") val groupId: String,
)

@Entity(tableName = "continuous_measurement")
internal data class ContinuousState(
    @PrimaryKey val id: Int = 1,
    val idleSince: Long?,
    val automaticId: String?,
)

internal data class GroupDisplayRow(
    val executionId: String,
    val groupId: String,
    val name: String,
    val firstMs: Long,
    val lastMs: Long,
    val memberCount: Int,
    val zoneId: String,
    val endZoneId: String?,
    val shortComment: String?,
)

@Dao
internal interface PreviewDao {
    @Query("SELECT * FROM continuous_measurement WHERE id=1")
    fun continuous(): ContinuousState?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun set(state: ContinuousState)

    @Query("DELETE FROM continuous_measurement")
    fun disable()

    @Query("UPDATE continuous_measurement SET automaticId=NULL WHERE automaticId=:id")
    fun releaseAutomatic(id: String)

    @Insert fun insert(group: HistoryGroupEntity)

    @Insert fun attach(members: List<HistoryGroupMember>)

    @Query(
        """WITH selected AS (
            SELECT execution_id,group_id FROM history_group_members WHERE execution_id IN (:ids)
        ), totals AS (
            SELECT m.group_id, COUNT(*) AS totalMembers,
                COUNT(CASE WHEN a.deleted_at_ms IS NULL THEN 1 END) AS visibleMembers
            FROM history_group_members m JOIN activity_executions a ON a.id=m.execution_id
            WHERE m.group_id IN (SELECT group_id FROM selected) GROUP BY m.group_id
        )
        SELECT m.execution_id AS executionId, g.id AS groupId, COALESCE(s.name, g.name) AS name,
            e.original_zone_id AS zoneId, e.end_zone_id AS endZoneId, s.short_comment AS shortComment, e.started_at_ms AS firstMs,
            e.completed_at_ms AS lastMs, totals.visibleMembers AS memberCount
        FROM selected m JOIN history_groups g ON g.id=m.group_id JOIN totals ON totals.group_id=g.id
        JOIN activity_executions e ON e.id=g.id
        JOIN ($DISPLAY_ACTIVITY_SNAPSHOTS) s ON s.id=e.snapshot_id
        WHERE e.deleted_at_ms IS NULL
        ORDER BY totals.totalMembers DESC, g.id""",
    )
    fun groups(ids: List<String>): List<GroupDisplayRow>

    @Query(
        """DELETE FROM history_group_members WHERE group_id IN (
            SELECT m.group_id FROM history_group_members m JOIN activity_executions g ON g.id=m.group_id
            WHERE g.deleted_at_ms IS NOT NULL AND m.execution_id IN (:ids))""",
    )
    fun detachInvalidGroups(ids: List<String>)

    @Query("SELECT EXISTS(SELECT 1 FROM history_groups)")
    fun hasGroups(): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM history_groups WHERE id=:id)")
    fun isGroup(id: String): Boolean
}

internal fun installContinuousTriggers(db: SupportSQLiteDatabase) {
    db.execSQL(
        """CREATE TRIGGER IF NOT EXISTS continuous_start AFTER INSERT ON active_session BEGIN
        UPDATE continuous_measurement SET idleSince=NULL, automaticId=NULL; END""",
    )
    db.execSQL(
        """CREATE TRIGGER IF NOT EXISTS continuous_finish AFTER DELETE ON active_session BEGIN
        UPDATE continuous_measurement SET idleSince=COALESCE(
        (SELECT completed_at_ms FROM activity_executions WHERE id=OLD.activity_execution_id),
        (SELECT ended_at_ms FROM sequence_executions WHERE id=OLD.sequence_execution_id), OLD.updated_at_ms),
        automaticId=NULL; END""",
    )
}

internal val MIGRATION_12_13 =
    object : Migration(LIVE_DETAILS_VERSION, FLAT_HISTORY_GROUPS_VERSION) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE history_groups (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)")
            db.execSQL(
                """CREATE TABLE history_group_members (execution_id TEXT NOT NULL PRIMARY KEY, group_id TEXT NOT NULL,
        FOREIGN KEY(execution_id) REFERENCES activity_executions(id) ON DELETE CASCADE,
        FOREIGN KEY(group_id) REFERENCES history_groups(id) ON DELETE CASCADE)""",
            )
            db.execSQL("CREATE INDEX index_history_group_members_group_id ON history_group_members(group_id)")
            db.execSQL(
                "CREATE TABLE continuous_measurement (id INTEGER NOT NULL PRIMARY KEY, " +
                    "idleSince INTEGER, automaticId TEXT)",
            )
            installContinuousTriggers(db)
        }
    }
