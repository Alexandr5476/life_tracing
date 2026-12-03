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

internal const val PREVIEW_GROUPS_VERSION = 13

@Entity(tableName = "history_groups")
internal data class HistoryGroupEntity(
    @PrimaryKey val id: String,
    val name: String,
)

@Entity(
    tableName = "history_group_members",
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
    @PrimaryKey @ColumnInfo(name = "execution_id") val executionId: String,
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
        """SELECT marker FROM (
        SELECT a.id AS id, a.completed_at_ms AS ended, 0 AS kind, COALESCE(m.group_id,'') AS marker
        FROM activity_executions a LEFT JOIN history_group_members m ON m.execution_id = a.id
        WHERE a.context_type='STANDALONE' AND a.status='COMPLETED' AND a.deleted_at_ms IS NULL
        AND a.primary_local_date=:day
        UNION ALL SELECT id, ended_at_ms, 1, '' FROM sequence_executions
        WHERE status IN ('COMPLETED','ENDED_EARLY') AND primary_local_date=:day
        ) ORDER BY ended DESC, kind ASC, id ASC""",
    )
    fun groupOrder(day: String): List<String>

    @Query(
        "SELECT COUNT(*) FROM history_group_members m JOIN activity_executions a ON a.id=m.execution_id " +
            "WHERE m.group_id=:id AND a.deleted_at_ms IS NULL",
    )
    fun groupSize(id: String): Int

    @Query("DELETE FROM history_groups WHERE id=:id")
    fun removeGroup(id: String)

    @Query(
        """SELECT m.execution_id AS executionId, g.id AS groupId, g.name, totals.firstMs, totals.lastMs
        FROM history_group_members m JOIN history_groups g ON g.id=m.group_id
        JOIN (SELECT gm.group_id, MIN(COALESCE(a.started_at_ms,a.completed_at_ms)) AS firstMs, MAX(a.completed_at_ms) AS lastMs
        FROM history_group_members gm JOIN activity_executions a ON a.id=gm.execution_id
        WHERE a.primary_local_date=:day AND a.deleted_at_ms IS NULL GROUP BY gm.group_id) totals ON totals.group_id=g.id
        WHERE m.execution_id IN (:ids)""",
    )
    fun groups(
        day: String,
        ids: List<String>,
    ): List<GroupDisplayRow>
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
    object : Migration(LIVE_DETAILS_VERSION, PREVIEW_GROUPS_VERSION) {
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
