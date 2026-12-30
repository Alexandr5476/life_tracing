package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryDiscoveryIndexMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val names = listOf("history-index-v10-migration", "history-index-v10-fresh")

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LifeTracingDatabase::class.java)

    @Before
    fun cleanBefore() = names.forEach(context::deleteDatabase)

    @After
    fun cleanAfter() = names.forEach(context::deleteDatabase)

    @Test
    fun existingRecordsSurviveAddingExecutionComments() {
        LifeTracingMigrationTestDatabaseFactory.createVersion9(helper, names[0]).apply {
            seedRoots()
            close()
        }
        helper.runMigrationsAndValidate(names[0], 10, true, MIGRATION_9_10).close()
        helper.runMigrationsAndValidate(names[0], 11, true, MIGRATION_10_11).use { db ->
            assertEquals(
                "2026-09-18",
                db.text("SELECT primary_local_date FROM sequence_executions WHERE id = 'sequence'"),
            )
            db.execSQL("INSERT INTO sequence_history_comments VALUES ('sequence', 'root', 'comment')")
            assertEquals(
                "comment",
                db.text("SELECT text FROM sequence_history_comments WHERE execution_id = 'sequence'"),
            )
        }
        helper.runMigrationsAndValidate(names[0], LIVE_DETAILS_VERSION, true, MIGRATION_11_12).use { db ->
            assertEquals(
                "comment",
                db.text("SELECT text FROM sequence_history_comments WHERE execution_id = 'sequence'"),
            )
            assertEquals(
                "2026-09-17",
                db.text("SELECT primary_local_date FROM activity_executions WHERE id = 'activity'"),
            )
            db.execSQL(
                "INSERT INTO activity_execution_pauses (id, activity_execution_id, started_at_ms, ended_at_ms, comment) VALUES ('p', 'activity', 120, 140, 'break')",
            )
            assertEquals("break", db.text("SELECT comment FROM activity_execution_pauses WHERE id = 'p'"))
        }
        helper
            .runMigrationsAndValidate(
                names[0],
                HISTORY_REPLACEMENT_VERSION,
                true,
                MIGRATION_12_13,
                MIGRATION_13_14,
                MIGRATION_14_15,
                MIGRATION_15_16,
                MIGRATION_16_17,
            ).use { db ->
                assertEquals(
                    "1",
                    db.text("SELECT COUNT(*) FROM activity_executions WHERE id='activity' AND end_zone_id IS NULL"),
                )
                assertEquals(
                    "1",
                    db.text(
                        "SELECT COUNT(*) FROM sequence_executions WHERE id='sequence' AND end_zone_id IS NULL AND deleted_at_ms IS NULL",
                    ),
                )
                assertEquals("break", db.text("SELECT comment FROM activity_execution_pauses WHERE id='p'"))
                assertEquals("0", db.text("SELECT COUNT(*) FROM continuous_measurement"))
                assertEquals("0", db.text("SELECT COUNT(*) FROM history_group_members"))
                db.execSQL(
                    "INSERT INTO activity_templates VALUES " +
                        "('owner', 'Read', NULL, 'STOPWATCH', NULL, 'activity-series', 9, 10, 20, NULL, NULL)",
                )
                db.execSQL("INSERT INTO activity_template_settings (activity_template_id) VALUES ('owner')")
                db.execSQL("INSERT INTO activity_template_user_state VALUES ('owner', 1, 20)")
            }
        helper.runMigrationsAndValidate(names[0], HISTORY_DISPLAY_VERSION, true, MIGRATION_17_18).use { db ->
            assertEquals(
                "1",
                db.text(
                    "SELECT COUNT(*) FROM activity_template_user_state WHERE activity_template_id='owner' " +
                        "AND pinned_rank=1 AND last_used_at_ms=20 AND history_field_id IS NULL",
                ),
            )
            assertEquals("break", db.text("SELECT comment FROM activity_execution_pauses WHERE id='p'"))
            assertEquals("1", db.text("SELECT COUNT(*) FROM sequence_executions WHERE id='sequence'"))
        }
    }

    @Test
    fun v9ToV10RetainsRootsAndAddsLatestDiscoveryIndexes() {
        LifeTracingMigrationTestDatabaseFactory.createVersion9(helper, names[0]).apply {
            seedRoots()
            close()
        }

        helper.runMigrationsAndValidate(names[0], 10, true, MIGRATION_9_10).use { migrated ->
            assertEquals(
                "2026-09-17",
                migrated.text("SELECT primary_local_date FROM activity_executions WHERE id = 'activity'"),
            )
            assertEquals(
                "2026-09-18",
                migrated.text("SELECT primary_local_date FROM sequence_executions WHERE id = 'sequence'"),
            )
            assertEquals(
                listOf("context_type", "status", "deleted_at_ms", "primary_local_date"),
                migrated.indexColumns("activity_executions_history_latest_root"),
            )
            assertEquals(
                listOf("status", "primary_local_date"),
                migrated.indexColumns("sequence_executions_status_primary_date"),
            )
        }
    }

    @Test
    fun freshAndMigratedDatabasesShareVisibleHistoryDiscoveryIndexes() {
        val fresh = LifeTracingDatabase.builder(context, names[1]).allowMainThreadQueries().build()
        val freshShape = fresh.openHelper.readableDatabase.latestDiscoveryIndexShape()
        fresh.close()

        LifeTracingMigrationTestDatabaseFactory.createVersion9(helper, names[0]).close()
        val migrated =
            helper
                .runMigrationsAndValidate(
                    names[0],
                    HISTORY_DISPLAY_VERSION,
                    true,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                ).use { it.latestDiscoveryIndexShape() }
        assertEquals(freshShape, migrated)
    }

    private fun SupportSQLiteDatabase.seedRoots() {
        execSQL("INSERT INTO statistics_series VALUES ('activity-series', 'ACTIVITY', 'Activity', 0, NULL)")
        execSQL("INSERT INTO statistics_series VALUES ('sequence-series', 'SEQUENCE', 'Sequence', 0, NULL)")
        execSQL(
            "INSERT INTO activity_snapshots VALUES " +
                "('activity-snapshot', 'Activity', NULL, 'STOPWATCH', NULL, NULL, NULL, 'activity-series', 0, 0)",
        )
        execSQL(
            "INSERT INTO sequence_snapshots VALUES " +
                "('sequence-snapshot', 'Sequence', NULL, NULL, NULL, 'sequence-series', 0)",
        )
        execSQL(
            "INSERT INTO activity_executions VALUES " +
                "('activity', 'activity-snapshot', 'STANDALONE', NULL, NULL, NULL, 'activity-series', " +
                "'COMPLETED', 100, 200, 100, 'UTC', 0, '2026-09-17', NULL, NULL, 100, 200)",
        )
        execSQL(
            "INSERT INTO sequence_executions VALUES " +
                "('sequence', 'sequence-snapshot', NULL, 'sequence-series', 'COMPLETED', 100, 200, " +
                "100, 0, 100, 'UTC', 0, '2026-09-18', NULL, 100, 200)",
        )
    }

    private fun SupportSQLiteDatabase.latestDiscoveryIndexShape() =
        listOf(
            indexColumns("activity_executions_history_latest_root"),
            indexColumns("sequence_executions_status_primary_date"),
        )

    private fun SupportSQLiteDatabase.indexColumns(name: String): List<String> =
        query("PRAGMA index_info(`$name`)").use { cursor ->
            val columnName = cursor.getColumnIndexOrThrow("name")
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(columnName))
            }
        }

    private fun SupportSQLiteDatabase.text(sql: String): String =
        query(sql).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getString(0)
        }
}
