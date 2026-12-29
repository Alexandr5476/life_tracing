package com.alexandr5476.lifetracing.data.persistence

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal const val HISTORY_REPLACEMENT_VERSION = 17

internal val MIGRATION_16_17 =
    object : Migration(HISTORY_FIELDS_VERSION, HISTORY_REPLACEMENT_VERSION) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE plan_activity_replacements (
                    execution_id TEXT NOT NULL PRIMARY KEY, plan_id TEXT NOT NULL, snapshot_id TEXT NOT NULL,
                    FOREIGN KEY(execution_id) REFERENCES activity_executions(id) ON DELETE CASCADE,
                    FOREIGN KEY(plan_id) REFERENCES plan_entries(id) ON DELETE RESTRICT,
                    FOREIGN KEY(snapshot_id) REFERENCES activity_snapshots(id) ON DELETE RESTRICT)""",
            )
            db.execSQL("CREATE INDEX replacement_plan ON plan_activity_replacements(plan_id)")
            db.execSQL("CREATE INDEX replacement_snapshot ON plan_activity_replacements(snapshot_id)")
        }
    }

/** Exact authorization for a performed Activity to differ from a fulfilled Plan's frozen snapshot. */
@Entity(
    tableName = "plan_activity_replacements",
    primaryKeys = ["execution_id"],
    foreignKeys = [
        ForeignKey(
            entity = ActivityExecutionEntity::class,
            parentColumns = ["id"],
            childColumns = ["execution_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PlanEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["plan_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = ActivitySnapshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["snapshot_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["plan_id"], name = "replacement_plan"),
        Index(value = ["snapshot_id"], name = "replacement_snapshot"),
    ],
)
internal data class PlanActivityReplacement(
    @ColumnInfo(name = "execution_id") val execution: String,
    @ColumnInfo(name = "plan_id") val plan: String,
    @ColumnInfo(name = "snapshot_id") val snapshot: String,
)
