package com.alexandr5476.lifetracing.data.persistence

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal const val SEQUENCE_COMMENT_VERSION = 11

// An absent row inherits the frozen comment. An empty text explicitly clears it.
// The execution owns all overrides, including repeated occurrences of the same template.
@Entity(
    tableName = "sequence_history_comments",
    primaryKeys = ["execution_id", "target"],
    foreignKeys = [
        ForeignKey(
            entity = SequenceExecutionEntity::class,
            parentColumns = ["id"],
            childColumns = ["execution_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
internal data class SequenceHistoryComment(
    @ColumnInfo(name = "execution_id") val executionId: String,
    val target: String,
    val text: String,
)

internal const val ROOT_COMMENT = "root"

internal fun stepCommentKey(id: String) = "step:" + id

internal val MIGRATION_10_11 =
    object : Migration(HISTORY_DISCOVERY_INDEX_SCHEMA_VERSION, SEQUENCE_COMMENT_VERSION) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS sequence_history_comments (" +
                    "execution_id TEXT NOT NULL, target TEXT NOT NULL, text TEXT NOT NULL, " +
                    "PRIMARY KEY(execution_id, target), " +
                    "FOREIGN KEY(execution_id) REFERENCES sequence_executions(id) ON DELETE CASCADE)",
            )
        }
    }
