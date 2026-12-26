package com.alexandr5476.lifetracing.data.persistence

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal const val HISTORY_ENDPOINT_VERSION = 15

internal val MIGRATION_14_15 =
    object : Migration(PREVIEW_GROUPS_VERSION, HISTORY_ENDPOINT_VERSION) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE activity_executions ADD COLUMN end_zone_id TEXT")
            db.execSQL("ALTER TABLE sequence_executions ADD COLUMN end_zone_id TEXT")
            db.execSQL("ALTER TABLE sequence_executions ADD COLUMN deleted_at_ms INTEGER")
            db.execSQL("DROP INDEX sequence_executions_status_primary_date")
            db.execSQL(
                "CREATE INDEX sequence_executions_status_primary_date " +
                    "ON sequence_executions(status, deleted_at_ms, primary_local_date)",
            )
            db.execSQL("ALTER TABLE sequence_occurrences ADD COLUMN is_history_replacement INTEGER NOT NULL DEFAULT 0")
        }
    }
