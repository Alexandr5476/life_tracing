package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatistics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class HistoryGroupMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LifeTracingDatabase::class.java)

    @Test fun preview13FoldersBecomeLibraryPerformancesAndKeepMembersAndMeasurement() {
        val name = "group-migration-" + UUID.randomUUID()
        val context = ApplicationProvider.getApplicationContext<Context>()
        try {
            LifeTracingMigrationTestDatabaseFactory.createVersion10(helper, name).close()
            val migrations = arrayOf(MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13)
            helper.runMigrationsAndValidate(name, 13, false, *migrations).use { db ->
                db.execSQL("INSERT INTO continuous_measurement(id,idleSince) VALUES (1,90000)")
                db.execSQL("INSERT INTO history_groups VALUES ('old-folder','Walk to work')")
                db.execSQL(
                    "INSERT INTO activity_snapshots(id,name,time_tracking_mode,created_at_ms) " +
                        "VALUES ('s','Leaf','STOPWATCH',0)",
                )
                db.execSQL("INSERT INTO activity_snapshot_settings VALUES ('s',1,0,'FINISH',1,1,0,0)")
                for (i in 1..2) {
                    db.execSQL(
                        """INSERT INTO activity_executions(id,snapshot_id,context_type,statistics_series_id,status,started_at_ms,
                            completed_at_ms,active_duration_ms,original_zone_id,original_utc_offset_minutes,primary_local_date,
                            completion_reason,created_at_ms,updated_at_ms)
                            VALUES (?,'s','STANDALONE',?,'COMPLETED',?,?,2000,'UTC',0,'1970-01-01','MANUAL_HISTORY_ENTRY',30000,30000)""",
                        arrayOf(
                            "leaf$i",
                            ActivityExecutionStatistics.ONE_OFF_BUCKET_ID.value,
                            i * 10000,
                            i * 10000 + 2000,
                        ),
                    )
                    db.execSQL("INSERT INTO history_group_members VALUES (?,'old-folder')", arrayOf("leaf$i"))
                }
            }
            val db = LifeTracingDatabase.builder(context, name).allowMainThreadQueries().build()
            try {
                val repo = PreviewRepository(db)
                val group = requireNotNull(repo.groupDetails(ActivityExecutionId("old-folder")))
                assertEquals("Walk to work", group.snapshot.name)
                assertNotNull(group.snapshot.sourceTemplateId)
                assertEquals(Instant.ofEpochMilli(10000), group.execution.startedAt)
                assertEquals(Instant.ofEpochMilli(22000), group.execution.completedAt)
                assertEquals(
                    listOf("leaf1", "leaf2"),
                    db
                        .previewDao()
                        .groups(listOf("leaf1", "leaf2"))
                        .map { it.executionId }
                        .sorted(),
                )
                assertEquals(90000L, db.previewDao().continuous()?.idleSince)
                assertEquals(
                    4000L,
                    db
                        .statisticsDao()
                        .global(
                            null,
                            null,
                            ActivityExecutionStatistics.ONE_OFF_BUCKET_ID.value,
                        ).totalTrackedMs,
                )
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun v14ReopenRemovesUnusedHooksAndRepairsPopulatedGroups() {
        val name = "group-hooks-" + UUID.randomUUID()
        val context = ApplicationProvider.getApplicationContext<Context>()

        fun open() = LifeTracingDatabase.builder(context, name).allowMainThreadQueries().build()

        fun hookCount(db: LifeTracingDatabase) =
            db.openHelper.readableDatabase
                .query(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type='trigger' AND name GLOB 'refresh_groups_*'",
                ).use {
                    it.moveToFirst()
                    it.getInt(0)
                }
        var db = open()
        try {
            assertEquals(0, hookCount(db))
            installHistoryGroupTriggers(db.openHelper.writableDatabase)
            assertEquals(6, hookCount(db))
            db.close()
            db = open()
            assertEquals(0, hookCount(db))
            val zone = java.time.ZoneOffset.UTC
            val source =
                com.alexandr5476.lifetracing.domain.ActivityEntrySource.OneOff(
                    com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft(
                        "Leaf",
                        null,
                        com.alexandr5476.lifetracing.domain.TimeTrackingMode.STOPWATCH,
                        null,
                    ),
                )
            val commands = ActivityCommandRepository.create(db)
            val leaves =
                (1L..2L).map { offset ->
                    val at = Instant.ofEpochSecond(offset * 10)
                    commands.addManualTimed(source, at, at.plusSeconds(2), at.plusSeconds(2), zone).id
                }
            val group = PreviewRepository(db).group("Folder", leaves.reversed(), java.time.LocalDate.ofEpochDay(0))
            assertEquals(6, hookCount(db))
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER refresh_groups_activity_executions_UPDATE")
            db.close()
            db = open()
            assertEquals(6, hookCount(db))
            db.openHelper.writableDatabase.execSQL(
                "UPDATE activity_executions SET started_at_ms=9000,active_duration_ms=3000 WHERE id=?",
                arrayOf(leaves.first().value),
            )
            assertEquals(
                Instant.ofEpochSecond(9),
                requireNotNull(PreviewRepository(db).groupDetails(group)).execution.startedAt,
            )
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
