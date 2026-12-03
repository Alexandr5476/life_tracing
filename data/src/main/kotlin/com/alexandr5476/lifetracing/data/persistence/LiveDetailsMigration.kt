package com.alexandr5476.lifetracing.data.persistence

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal const val LIVE_DETAILS_VERSION = 12
internal val MIGRATION_11_12 =
    object : Migration(SEQUENCE_COMMENT_VERSION, LIVE_DETAILS_VERSION) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE activity_execution_pauses ADD COLUMN comment TEXT")
            db.execSQL("ALTER TABLE sequence_intervals ADD COLUMN comment TEXT")
            db.execSQL("ALTER TABLE sequence_occurrences ADD COLUMN allow_overtime INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE sequence_occurrences ADD COLUMN pending_values TEXT")
        }
    }
