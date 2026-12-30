package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivityExecutionFactory
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryQuery
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.HistoryDateRange
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.SequenceExecution
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryActualValue
import com.alexandr5476.lifetracing.domain.SequenceHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFactory
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFieldId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.cursor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.Executor

@RunWith(AndroidJUnit4::class)
class HistoryReadRepositoryTest {
    private lateinit var database: LifeTracingDatabase
    private lateinit var repository: HistoryReadRepository
    private val observedSql = Collections.synchronizedList(mutableListOf<String>())
    private var fileDatabaseName: String? = null

    @Before
    fun setUp() {
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext<Context>())
                .setQueryCallback({ sql, _ -> observedSql += sql }, Executor { it.run() })
                .allowMainThreadQueries()
                .build()
        repository = HistoryReadRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
        fileDatabaseName?.let(ApplicationProvider.getApplicationContext<Context>()::deleteDatabase)
    }

    @Test
    fun originalAttributionRoundTripsThroughCanonicalHistoryAndDailyWithoutChangingFacts() {
        val name = "history-original-attribution.db"
        reopenFileDatabase(name)
        val fixtures = LiveRuntimeTestFixtures(database)
        fixtures.seedSeries()
        fixtures.activity("timed", "STOPWATCH")
        fixtures.activity("no-live", "NO_LIVE_TRACKING")
        fixtures.sequence("sequence", listOf("timed"))
        val zone = ZoneId.of("Europe/Berlin")
        val first = Instant.parse("2026-10-25T00:30:00Z")
        val second = Instant.parse("2026-10-25T01:30:00Z")
        val previousDayStart = Instant.parse("2026-10-24T21:30:00Z")
        val factory = ActivityExecutionFactory { ActivityExecutionId("timed-history") }
        val timed =
            factory.createManualTimed(
                requireNotNull(database.activitySnapshotDao().getAggregate("timed")).toDomain(),
                previousDayStart,
                second,
                second.plusSeconds(1),
                zone,
            )
        database.activityExecutionDao().insertAggregate(timed.toEntityAggregate())
        val noLiveSnapshot = requireNotNull(database.activitySnapshotDao().getAggregate("no-live")).toDomain()
        val noLive =
            listOf(first, second).mapIndexed { index, at ->
                ActivityExecutionFactory { ActivityExecutionId("no-live-$index") }
                    .createManualNoLiveHistory(noLiveSnapshot, at, at.plusSeconds(1), zone)
                    .also { database.activityExecutionDao().insertAggregate(it.toEntityAggregate()) }
            }
        // A valid legacy row has no stored offset, but always has its original zone.
        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_executions SET original_utc_offset_minutes = NULL WHERE id = 'no-live-1'",
        )
        val live = LiveSessionRepository.create(database)
        val completed =
            live.startSequenceFromSnapshot(
                SequenceSnapshotId("sequence"),
                previousDayStart,
                previousDayStart,
                zone,
            )
        live.completeCurrentSequenceStep(requireNotNull(completed.execution.currentOccurrenceId), first)
        val early = live.startSequenceFromSnapshot(SequenceSnapshotId("sequence"), second, second, zone)
        live.endSequenceEarly(second.plusSeconds(60))
        val activities =
            (listOf(timed.id) + noLive.map { it.id }).associateWith {
                requireNotNull(database.activityExecutionDao().getAggregate(it.value))
            }
        val sequences =
            listOf(completed.execution.id, early.execution.id).associateWith {
                requireNotNull(database.sequenceExecutionDao().getHistoryAggregate(it.value))
            }
        val children =
            sequences.keys.associateWith {
                database.activityExecutionDao().getSequenceChildAggregates(
                    it.value,
                )
            }
        val activitySnapshot = database.activitySnapshotDao().getAggregate("timed")
        val sequenceSnapshot = database.sequenceSnapshotDao().getAggregate("sequence")
        val statistics =
            StatisticsRepository(
                database,
            ) { StatisticsSeriesId("unused") }.overview(StatisticsPeriod.AllTime)
        val all = repository.getCompletedRoots(query("2026-10-24", "2026-10-25", 20))
        assertEquals(5, all.size)
        assertEquals(
            listOf(120, null),
            all
                .filterIsInstance<CompletedActivityHistoryRoot>()
                .filter { it.startedAt == null }
                .sortedBy { it.completedAt }
                .map { it.originalUtcOffsetMinutes },
        )
        for (deviceZone in listOf("America/Los_Angeles", "Pacific/Kiritimati")) {
            reopenFileDatabase(name, deleteFirst = false)
            val currentZone = ZoneId.of(deviceZone)
            assertEquals(all, repository.getCompletedRoots(query("2026-10-24", "2026-10-25", 20)))
            for (root in all) {
                assertEquals(zone, root.originalZoneId)
                when (root) {
                    is CompletedActivityHistoryRoot -> {
                        val detail = requireNotNull(repository.getActivityDetail(root.executionId))
                        assertEquals(root, detail.root)
                        assertEquals(root.originalZoneId, detail.originalZoneId)
                    }
                    is CompletedSequenceHistoryRoot -> {
                        val detail = requireNotNull(repository.getSequenceDetail(root.executionId))
                        assertEquals(root, detail.root)
                        assertEquals(root.originalZoneId, detail.originalZoneId)
                    }
                }
            }
            val daily = DailyReadRepository(database, CurrentZoneIdProvider { currentZone })
            for (date in listOf("2026-10-24", "2026-10-25")) {
                val selected = LocalDate.parse(date)
                val expected = all.filter { it.primaryLocalDate == selected }
                assertEquals(expected, repository.getCompletedRoots(query(date, date, 20)))
                assertEquals(
                    expected,
                    daily.getDaily(DailyQuery(selected, second.plusSeconds(120), 20)).completedHistory,
                )
            }
            val page = repository.getCompletedRoots(query("2026-10-24", "2026-10-25", 2))
            val remainder =
                repository.getCompletedRoots(
                    query("2026-10-24", "2026-10-25", 20).copy(continuation = page.last().cursor()),
                )
            assertEquals(all, page + remainder)
            activities.forEach { (id, facts) ->
                assertEquals(facts, database.activityExecutionDao().getAggregate(id.value))
            }
            sequences.forEach { (id, facts) ->
                assertEquals(facts, database.sequenceExecutionDao().getHistoryAggregate(id.value))
            }
            children.forEach { (id, facts) ->
                assertEquals(facts, database.activityExecutionDao().getSequenceChildAggregates(id.value))
            }
            assertEquals(activitySnapshot, database.activitySnapshotDao().getAggregate("timed"))
            assertEquals(sequenceSnapshot, database.sequenceSnapshotDao().getAggregate("sequence"))
            assertEquals(
                statistics,
                StatisticsRepository(database) {
                    StatisticsSeriesId("unused")
                }.overview(StatisticsPeriod.AllTime),
            )
            assertEquals(7L, count("activity_executions") + count("sequence_executions"))
            assertNull(database.activeSessionDao().get())
        }
        assertEquals(Duration.ofHours(4), timed.activeDuration)
        assertEquals(LocalDate.parse("2026-10-24"), timed.primaryLocalDate)
    }

    @Test
    fun childOriginalZoneAndFrozenOccurrenceProvenanceSurviveReloadAndTombstone() {
        val name = "history-child-zone.db"
        reopenFileDatabase(name)
        val execution = insertSequenceDisplayFixture()
        val before = requireNotNull(repository.getSequenceDetail(execution.id))
        val occurrence = before.occurrences.single()
        val child = requireNotNull(occurrence.child)
        assertEquals(ZoneOffset.ofHours(3), before.root.originalZoneId)
        assertEquals(ZoneOffset.UTC, child.originalZoneId)
        reopenFileDatabase(name, deleteFirst = false)
        assertEquals(before, repository.getSequenceDetail(execution.id))
        SequenceHistoryCommandRepository(database).deleteChildHistory(
            execution.id,
            com.alexandr5476.lifetracing.domain.SequenceChildHistoryDeletionCommand(
                before.updatedAt,
                occurrence.occurrenceId,
                child.executionId,
            ),
            before.updatedAt.plusMillis(1),
        )
        val deletedRow = database.activityExecutionDao().getById(child.executionId.value)
        reopenFileDatabase(name, deleteFirst = false)
        val tombstone = requireNotNull(repository.getSequenceDetail(execution.id)).occurrences.single()
        assertNull(tombstone.child)
        assertEquals(com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus.DELETED_EXECUTION, tombstone.status)
        assertEquals(child.executionId, tombstone.childMutationFacts?.executionId)
        assertEquals(occurrence.activitySnapshotId, tombstone.activitySnapshotId)
        assertEquals(occurrence.sourceSequenceSnapshotNodeId, tombstone.sourceSequenceSnapshotNodeId)
        assertEquals(occurrence.repeatSourceSnapshotNodeId, tombstone.repeatSourceSnapshotNodeId)
        assertEquals(occurrence.repeatIteration, tombstone.repeatIteration)
        assertEquals(occurrence.isRuntimeAdded, tombstone.isRuntimeAdded)
        assertEquals(deletedRow, database.activityExecutionDao().getById(child.executionId.value))
    }

    @Test
    fun corruptedSequenceAttributionFailsInBothCanonicalReaders() {
        val fixtures = LiveRuntimeTestFixtures(database)
        fixtures.seedSeries()
        fixtures.activity("timed", "STOPWATCH")
        fixtures.sequence("sequence", listOf("timed"))
        val live = LiveSessionRepository.create(database)
        val started = live.startSequenceFromSnapshot(SequenceSnapshotId("sequence"), at(0), at(0), ZoneOffset.UTC)
        live.completeCurrentSequenceStep(requireNotNull(started.execution.currentOccurrenceId), at(100))
        for ((zone, offset) in listOf("invalid/zone" to 0, "UTC" to 60)) {
            database.openHelper.writableDatabase.execSQL(
                "UPDATE sequence_executions SET original_zone_id = ?, original_utc_offset_minutes = ? WHERE id = ?",
                arrayOf(zone, offset, started.execution.id.value),
            )
            val failure =
                if (zone ==
                    "UTC"
                ) {
                    IllegalArgumentException::class.java
                } else {
                    java.time.DateTimeException::class.java
                }
            assertThrows(failure) { repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 10)) }
            assertThrows(failure) { repository.getSequenceDetail(started.execution.id) }
        }
    }

    @Test
    fun corruptedOriginalAttributionFailsInBothCanonicalReaders() {
        insertActivitySnapshot("activity-snapshot", "Frozen Activity", null)
        val execution = insertActivity("bad-zone", at(100))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_executions SET original_zone_id = 'invalid/zone' WHERE id = 'bad-zone'",
        )
        assertThrows(java.time.DateTimeException::class.java) {
            repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 10))
        }
        assertThrows(java.time.DateTimeException::class.java) { repository.getActivityDetail(execution.id) }
        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_executions SET original_zone_id = 'UTC', original_utc_offset_minutes = 60 WHERE id = 'bad-zone'",
        )
        assertThrows(IllegalArgumentException::class.java) {
            repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 10))
        }
        assertThrows(IllegalArgumentException::class.java) { repository.getActivityDetail(execution.id) }
    }

    @Test
    fun boundedRootsUsePersistedDateIncludeTerminalRootsAndExcludeNonRoots() {
        insertActivitySnapshot("activity-snapshot", "Frozen Activity", "Frozen note")
        insertTimedActivitySnapshot("timed-snapshot")
        insertSequenceSnapshot("sequence-snapshot", "Frozen Sequence", "Sequence note")
        insertActivity("activity-old", at(100))
        insertActivity("activity-new", at(300))
        val deleted = insertActivity("activity-deleted", at(400))
        database.activityExecutionDao().softDeleteCompletedStandalone(
            deleted.id.value,
            deleted.updatedAt.toEpochMilli(),
            deleted.updatedAt.plusMillis(1).toEpochMilli(),
        )
        insertRunningActivity("activity-running", at(500))
        insertSequence("sequence-completed", at(250), SequenceExecutionStatus.COMPLETED)
        insertSequence("sequence-early", at(200), SequenceExecutionStatus.ENDED_EARLY)
        insertSequence("sequence-running", at(500), SequenceExecutionStatus.RUNNING)
        insertSequenceChild("activity-child", "sequence-running", "child-occurrence", at(550))
        insertActivity("other-persisted-date", at(6 * 60 * 60), ZoneOffset.ofHours(-7))
        val snapshotsBefore = count("activity_snapshots") to count("sequence_snapshots")
        val executionBefore = database.activityExecutionDao().getById("activity-new")
        val activeSessionBefore = database.activeSessionDao().get()

        val roots = repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 10))

        assertEquals(
            listOf("activity-new", "sequence-completed", "sequence-early", "activity-old"),
            roots.map {
                when (it) {
                    is CompletedActivityHistoryRoot -> it.executionId.value
                    is CompletedSequenceHistoryRoot -> it.executionId.value
                }
            },
        )
        assertEquals("Frozen Activity", (roots.first() as CompletedActivityHistoryRoot).title)
        assertEquals("Frozen Sequence", (roots[1] as CompletedSequenceHistoryRoot).title)
        assertEquals(
            listOf("activity-new", "sequence-completed"),
            repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 2)).map {
                when (it) {
                    is CompletedActivityHistoryRoot -> it.executionId.value
                    is CompletedSequenceHistoryRoot -> it.executionId.value
                }
            },
        )
        assertTrue(
            repository.getCompletedRoots(query("2026-08-19", "2026-08-19", 10)).any {
                it is CompletedActivityHistoryRoot && it.executionId.value == "other-persisted-date"
            },
        )
        assertEquals(snapshotsBefore, count("activity_snapshots") to count("sequence_snapshots"))
        assertEquals(executionBefore, database.activityExecutionDao().getById("activity-new"))
        assertEquals(activeSessionBefore, database.activeSessionDao().get())
    }

    @Test
    fun latestDateDiscoveryUsesBoundedEligibleRootIndexes() {
        insertActivitySnapshot("activity-snapshot", "Frozen Activity", "Frozen note")
        insertSequenceSnapshot("sequence-snapshot", "Frozen Sequence", "Sequence note")
        val now = Instant.parse("2026-08-20T12:00:00Z")
        insertSequence("running-sequence", at(100), SequenceExecutionStatus.RUNNING)
        repeat(1_000) { index ->
            insertSequenceChild(
                "child-$index",
                "running-sequence",
                "occurrence-$index",
                at(200L + index),
                index,
            )
        }
        repeat(1_000) { index ->
            insertSequence(
                "future-running-sequence-$index",
                now.plusSeconds(86_400L + index),
                SequenceExecutionStatus.RUNNING,
            )
        }
        observedSql.clear()

        assertNull(repository.getLatestCompletedPrimaryLocalDate(now, ZoneOffset.ofHours(-12)))
        val queries = synchronized(observedSql) { observedSql.toList() }
        assertTrue(queries.any { it.contains("activity_executions_history_latest_root") })
        assertTrue(queries.any { it.contains("sequence_executions_status_primary_date") })
        assertTrue(
            explain(
                "SELECT primary_local_date FROM activity_executions " +
                    "INDEXED BY activity_executions_history_latest_root " +
                    "WHERE context_type = 'STANDALONE' AND status = 'COMPLETED' AND deleted_at_ms IS NULL " +
                    "ORDER BY primary_local_date DESC LIMIT 1",
            ).any {
                it.contains("activity_executions_history_latest_root") &&
                    it.contains("context_type=? AND status=? AND deleted_at_ms=?")
            },
        )
        assertTrue(
            explain(
                "SELECT primary_local_date FROM sequence_executions " +
                    "INDEXED BY sequence_executions_status_primary_date " +
                    "WHERE status = 'COMPLETED' AND deleted_at_ms IS NULL ORDER BY primary_local_date DESC LIMIT 1",
            ).any {
                it.contains("sequence_executions_status_primary_date") && it.contains("status=? AND deleted_at_ms=?")
            },
        )
    }

    @Test
    fun latestDateDiscoveryRetainsAReachableOriginalZoneDate() {
        insertActivitySnapshot("activity-snapshot", "Frozen Activity", "Frozen note")
        val now = Instant.parse("2026-08-20T12:00:00Z")
        val persisted = Instant.parse("2026-08-20T06:00:00Z")
        insertActivity("future-primary-date", persisted, ZoneOffset.ofHours(18))

        assertEquals(
            LocalDate.parse("2026-08-21"),
            repository.getLatestCompletedPrimaryLocalDate(now, ZoneOffset.ofHours(-12)),
        )
    }

    @Test
    fun activityDetailUsesFrozenLabelsAndKeepsSnapshotConfigurationAndNoLiveMissingDuration() {
        database.statisticsSeriesDao().insert(StatisticsSeriesEntity("series", "ACTIVITY", "Source", 0, null))
        database.activityTemplateDao().insertAggregate(
            ActivityTemplateAggregateEntity(
                ActivityTemplateEntity(
                    "template",
                    "Source",
                    null,
                    "NO_LIVE_TRACKING",
                    null,
                    "series",
                    1,
                    0,
                    0,
                    null,
                    null,
                ),
                ActivityTemplateSettingsEntity("template"),
                listOf(
                    ActivityTemplateFieldEntity(
                        "number-source",
                        "template",
                        0,
                        "Creation number",
                        "NUMBER",
                        null,
                        0,
                        7,
                        null,
                        null,
                        true,
                        0,
                        0,
                        null,
                    ),
                    ActivityTemplateFieldEntity(
                        "category-source",
                        "template",
                        1,
                        "Creation category",
                        "CATEGORY",
                        null,
                        null,
                        null,
                        "option-source",
                        null,
                        false,
                        0,
                        0,
                        null,
                    ),
                    ActivityTemplateFieldEntity(
                        "text-source",
                        "template",
                        2,
                        "Creation text",
                        "TEXT",
                        null,
                        null,
                        null,
                        null,
                        "configured",
                        false,
                        0,
                        0,
                        null,
                    ),
                ),
                listOf(ActivityTemplateCategoryOptionEntity("option-source", "category-source", 0, "Creation option")),
                userState = ActivityTemplateUserStateEntity("template", null, 123),
            ),
        )
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(
                    "detail-snapshot",
                    "Frozen Activity",
                    "Frozen note",
                    "NO_LIVE_TRACKING",
                    null,
                    "template",
                    1,
                    "series",
                    false,
                    1,
                ),
                ActivitySnapshotSettingsEntity("detail-snapshot"),
                listOf(
                    ActivitySnapshotFieldEntity(
                        "number-snapshot",
                        "detail-snapshot",
                        "number-source",
                        0,
                        "Creation number",
                        null,
                        "NUMBER",
                        null,
                        0,
                        7,
                        null,
                        null,
                        true,
                    ),
                    ActivitySnapshotFieldEntity(
                        "category-snapshot",
                        "detail-snapshot",
                        "category-source",
                        1,
                        "Creation category",
                        null,
                        "CATEGORY",
                        null,
                        null,
                        null,
                        "option-snapshot",
                        null,
                        false,
                    ),
                    ActivitySnapshotFieldEntity(
                        "text-snapshot",
                        "detail-snapshot",
                        "text-source",
                        2,
                        "Creation text",
                        "Local text",
                        "TEXT",
                        null,
                        null,
                        null,
                        null,
                        "configured",
                        false,
                    ),
                ),
                listOf(
                    ActivitySnapshotCategoryOptionEntity(
                        "option-snapshot",
                        "category-snapshot",
                        "option-source",
                        0,
                        "Creation option",
                        null,
                    ),
                    ActivitySnapshotCategoryOptionEntity(
                        "local-option",
                        "category-snapshot",
                        null,
                        1,
                        "Creation local option",
                        "Local option",
                    ),
                ),
            ),
        )
        val detailExecution = insertActivity("detail", at(600), snapshotId = "detail-snapshot")
        database.activityExecutionDao().upsertValue(
            ActivityExecutionFieldValueEntity(detailExecution.id.value, "number-snapshot", 0, null, null),
        )
        database.activityExecutionDao().upsertValue(
            ActivityExecutionFieldValueEntity(
                detailExecution.id.value,
                "category-snapshot",
                null,
                "option-snapshot",
                null,
            ),
        )
        database.activityTemplateDao().updateFieldDisplayName("number-source", "Current number", 2)
        database.activityTemplateDao().updateOptionDisplayLabel("option-source", "Current option")
        val snapshotCountBefore = count("activity_snapshots")
        val executionBefore = database.activityExecutionDao().getById("detail")
        observedSql.clear()

        val detail = requireNotNull(repository.getActivityDetail(ActivityExecutionId("detail")))

        assertEquals("Source", detail.root.title)
        assertEquals("Frozen Activity", database.activitySnapshotDao().getById("detail-snapshot")?.name)
        assertNull(detail.root.activeDuration)
        assertEquals(detailExecution.updatedAt, detail.updatedAt)
        assertEquals(ZoneOffset.UTC, detail.originalZoneId)
        assertEquals("Creation number", detail.fields[0].name)
        assertTrue(detail.fields[0].isMainValue)
        assertFalse(detail.fields[1].isMainValue)
        assertEquals(ActivityHistoryActualValue.Number(0), detail.fields[0].actualValue)
        assertEquals("Creation option", (detail.fields[1].actualValue as ActivityHistoryActualValue.Category).label)
        assertEquals(ActivityHistoryActualValue.Text("configured"), detail.fields[2].actualValue)
        assertEquals("Local text", detail.fields[2].name)
        val localOption = detail.fields[1].categoryOptions.single { it.id.value == "local-option" }
        assertEquals("Local option", localOption.label)
        assertFalse(
            synchronized(observedSql) { observedSql.map(String::lowercase) }.any {
                it.startsWith("insert") || it.startsWith("update") || it.startsWith("delete")
            },
        )
        database.activityTemplateDao().archiveOption("option-source")
        database.activityTemplateDao().archiveField("number-source", 3)
        database.activityTemplateDao().archive("template", 4)

        val archived = requireNotNull(repository.getActivityDetail(ActivityExecutionId("detail")))
        assertEquals("Source", archived.root.title)
        assertEquals("Creation number", archived.fields[0].name)
        assertEquals("Creation option", (archived.fields[1].actualValue as ActivityHistoryActualValue.Category).label)
        assertEquals("Local text", archived.fields[2].name)
        assertEquals(
            "Local option",
            archived.fields[1]
                .categoryOptions
                .single { it.id.value == "local-option" }
                .label,
        )
        assertEquals(CustomFieldType.NUMBER, archived.fields[0].type)
        assertEquals(ActivityHistoryConfiguredValue.Number(7), archived.fields[0].configuredValue)
        assertEquals(ActivityHistoryActualValue.Number(0), archived.fields[0].actualValue)
        assertEquals(
            "option-snapshot",
            (archived.fields[1].actualValue as ActivityHistoryActualValue.Category).optionId.value,
        )
        assertEquals(123L, database.activityTemplateDao().getUserState("template")?.lastUsedAtMs)
        assertEquals(1L, database.activityTemplateDao().getById("template")?.revision)
        assertEquals(snapshotCountBefore, count("activity_snapshots"))
        assertEquals(executionBefore, database.activityExecutionDao().getById("detail"))
    }

    @Test
    fun sourceOptionArchiveDoesNotChangeFrozenActivityLabels() {
        val execution = insertSourceDisplayFixture()
        database.activityTemplateDao().updateOptionDisplayLabel("display-option-source", "Current option")

        val current = requireNotNull(repository.getActivityDetail(execution.id))
        assertEquals("Creation option", categoryActual(current).label)

        database.activityTemplateDao().archiveOption("display-option-source")
        val unavailable = requireNotNull(repository.getActivityDetail(execution.id))
        assertEquals("Creation option", categoryActual(unavailable).label)
        assertFrozenDisplayFixtureFacts(unavailable)
        assertEquals("Local field", unavailable.fields[2].name)
        assertEquals(
            "Local option",
            unavailable.fields[1]
                .categoryOptions
                .single {
                    it.id.value ==
                        "display-local-option"
                }.label,
        )
    }

    @Test
    fun sourceFieldArchiveDoesNotChangeFrozenActivityLabels() {
        val execution = insertSourceDisplayFixture()
        database.activityTemplateDao().updateFieldDisplayName("display-number-source", "Current number", 2)
        database.activityTemplateDao().updateOptionDisplayLabel("display-option-source", "Current option")

        database.activityTemplateDao().archiveField("display-number-source", 3)
        val numberUnavailable = requireNotNull(repository.getActivityDetail(execution.id))
        assertEquals("Creation number", numberUnavailable.fields[0].name)
        assertEquals("Creation option", categoryActual(numberUnavailable).label)

        database.activityTemplateDao().archiveField("display-category-source", 4)
        val categoryUnavailable = requireNotNull(repository.getActivityDetail(execution.id))
        assertEquals("Creation category", categoryUnavailable.fields[1].name)
        assertEquals("Creation option", categoryActual(categoryUnavailable).label)
        assertFrozenDisplayFixtureFacts(categoryUnavailable)
        assertEquals("Local field", categoryUnavailable.fields[2].name)
        assertEquals(
            "Local option",
            categoryUnavailable.fields[1]
                .categoryOptions
                .single { it.id.value == "display-local-option" }
                .label,
        )
    }

    @Test
    fun sequenceDetailUsesFrozenLabelsForSequenceAndChildActivityHistory() {
        val sequence = insertSequenceDisplayFixture()
        database.sequenceTemplateDao().updateFieldDisplayName("sequence-number-source", "Current sequence number", 12)
        database.sequenceTemplateDao().updateOptionDisplayLabel("sequence-option-source", "Current sequence option")
        database.activityTemplateDao().updateFieldDisplayName("display-number-source", "Current child number", 12)
        database.activityTemplateDao().updateOptionDisplayLabel("display-option-source", "Current child option")
        observedSql.clear()

        val detail = requireNotNull(repository.getSequenceDetail(sequence.id))

        assertEquals(sequence.updatedAt, detail.updatedAt)
        assertEquals(ZoneOffset.ofHours(3), detail.originalZoneId)
        assertEquals(detail.originalZoneId, detail.root.originalZoneId)
        assertEquals(180, detail.root.originalUtcOffsetMinutes)
        val occurrence = detail.occurrences.single()
        val child = requireNotNull(occurrence.child)
        assertEquals(ZoneOffset.UTC, child.originalZoneId)
        assertEquals(0, child.originalUtcOffsetMinutes)
        assertEquals("sequence-display-child", child.executionId.value)
        assertEquals("display-snapshot", occurrence.activitySnapshotId.value)
        assertEquals("sequence-display-node", occurrence.sourceSequenceSnapshotNodeId?.value)
        assertFalse(occurrence.isRuntimeAdded)
        assertEquals("Creation sequence number", detail.fields[0].name)
        assertEquals(
            SequenceHistoryConfiguredValue.Number(7),
            detail.fields[0].configuredValue,
        )
        assertEquals(
            SequenceHistoryActualValue.Number(0),
            detail.fields[0].actualValue,
        )
        assertEquals(
            "Creation sequence option",
            (detail.fields[1].actualValue as SequenceHistoryActualValue.Category).label,
        )
        val localSequenceOption = detail.fields[1].categoryOptions.single { it.id.value == "sequence-local-option" }
        assertEquals(
            "Local sequence option",
            localSequenceOption.label,
        )
        assertEquals("Local sequence text", detail.fields[2].name)
        assertEquals(
            "Creation number",
            requireNotNull(
                detail.occurrences
                    .single()
                    .activity.mainValue,
            ).name,
        )
        assertEquals(
            "Creation number",
            detail.occurrences
                .single()
                .child
                ?.fields
                ?.first()
                ?.name,
        )
        assertEquals(
            "Creation option",
            (
                detail.occurrences
                    .single()
                    .child!!
                    .fields[1]
                    .actualValue as ActivityHistoryActualValue.Category
            ).label,
        )
        assertFalse(
            synchronized(observedSql) { observedSql.map(String::lowercase) }.any {
                "activity_template_fields" in it ||
                    "activity_template_category_options" in it ||
                    "sequence_template_fields" in it ||
                    "sequence_template_category_options" in it
            },
        )
    }

    @Test
    fun equalTimestampsUseTheSqlAndMergedIdentityOrder() {
        insertActivitySnapshot("activity-snapshot", "Frozen Activity", null)
        insertSequenceSnapshot("sequence-snapshot", "Frozen Sequence", null)
        val sameInstant = at(100)
        listOf("activity-c", "activity-a", "activity-b").forEach { insertActivity(it, sameInstant) }
        listOf("sequence-c", "sequence-a", "sequence-b").forEach {
            insertSequence(it, sameInstant, SequenceExecutionStatus.COMPLETED)
        }

        assertEquals(
            listOf("activity-a", "activity-b"),
            rootIds(repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 2))),
        )
        assertEquals(
            listOf("activity-a", "activity-b", "activity-c", "sequence-a"),
            rootIds(repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 4))),
        )
    }

    @Test
    fun continuationExhaustsSameDayMixedTiesWithoutSkipsOrDuplicates() {
        insertActivitySnapshot("activity-snapshot", "Frozen Activity", null)
        insertSequenceSnapshot("sequence-snapshot", "Frozen Sequence", null)
        val sameInstant = at(100)
        repeat(101) { insertActivity("activity-%03d".format(it), sameInstant) }
        listOf("sequence-a", "sequence-b").forEach {
            insertSequence(it, sameInstant, SequenceExecutionStatus.COMPLETED)
        }

        val range = HistoryDateRange(LocalDate.parse("2026-08-20"), LocalDate.parse("2026-08-20"))
        var cursor = null as com.alexandr5476.lifetracing.domain.CompletedHistoryCursor?
        val seen = mutableListOf<CompletedHistoryRoot>()
        do {
            val page = repository.getCompletedRoots(CompletedHistoryQuery(range, 100, cursor))
            seen += page
            cursor = page.lastOrNull()?.cursor()
        } while (seen.size % 100 == 0 && cursor != null)

        assertEquals(
            (0..100).map { "activity-%03d".format(it) } + listOf("sequence-a", "sequence-b"),
            rootIds(seen),
        )
        assertEquals(103, rootIds(seen).distinct().size)
    }

    @Test
    fun rootListUsesBoundedBatchedQueriesWithoutDetailHydrationOrWrites() {
        insertActivitySnapshot("activity-snapshot", "Frozen Activity", null)
        insertSequenceSnapshot("sequence-snapshot", "Frozen Sequence", null)
        repeat(3) { insertActivity("activity-$it", at((100 + it).toLong())) }
        repeat(3) { insertSequence("sequence-$it", at((200 + it).toLong()), SequenceExecutionStatus.COMPLETED) }

        observedSql.clear()
        repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 4))
        val queries = synchronized(observedSql) { observedSql.map(String::lowercase) }

        assertEquals(1, queries.count { "from activity_executions" in it && "limit" in it })
        val (fieldQueries, historyQueries) = queries.partition { "activity_execution_field_values" in it }
        assertEquals(1, fieldQueries.size)
        assertTrue(" in (" in fieldQueries.single())
        val rootQueries = historyQueries.filter { "from activity_executions" in it || "from sequence_executions" in it }
        assertEquals(2, rootQueries.size)
        assertTrue(rootQueries.all { "original_zone_id" in it && "original_utc_offset_minutes" in it })
        assertEquals(1, queries.count { "from sequence_executions" in it && "limit" in it })
        assertEquals(1, queries.count { "from activity_snapshots" in it && " in (" in it })
        assertEquals(1, queries.count { "from sequence_snapshots" in it && " in (" in it })
        assertFalse(
            queries.any {
                "sequence_occurrences" in it ||
                    "sequence_intervals" in it ||
                    "activity_template_fields" in it
            },
        )
        assertFalse(queries.any { it.startsWith("insert") || it.startsWith("update") || it.startsWith("delete") })
    }

    @Test
    fun detailUsesOnlyItsExecutionAndSnapshotGraphAndDoesNotWrite() {
        val execution = insertSourceDisplayFixture()
        observedSql.clear()
        repository.getActivityDetail(execution.id)
        val queries = synchronized(observedSql) { observedSql.map(String::lowercase) }

        assertFalse(queries.any { "activity_template_fields" in it || "activity_template_category_options" in it })
        assertFalse(queries.any { it.startsWith("insert") || it.startsWith("update") || it.startsWith("delete") })
    }

    @Test
    fun canonicalCorrectionReloadsWithStableExecutionAndReplacementSnapshot() {
        reopenFileDatabase("history-correction-reload.db")
        insertNoLiveTemplate("source")
        val commands = commands("correction")
        val original =
            commands.addManualNoLive(
                ActivityEntrySource.Template(ActivityTemplateId("source")),
                at(100),
                at(101),
                ZoneOffset.UTC,
            )
        val corrected =
            commands.correctHistory(
                original.id,
                ActivityHistoryCorrection(
                    original.updatedAt,
                    ActivityHistoryTimeCorrection.NoLive(requireNotNull(original.completedAt)),
                    ZoneOffset.UTC,
                    original.values,
                    "Corrected comment",
                ),
                at(102),
            )
        val replacementSnapshot = corrected.snapshot.id

        reopenFileDatabase("history-correction-reload.db", deleteFirst = false)
        val root =
            repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 10)).single()
                as CompletedActivityHistoryRoot

        assertEquals(original.id, root.executionId)
        assertEquals(replacementSnapshot, root.snapshotId)
        assertEquals("Corrected comment", root.shortComment)
        val detail = requireNotNull(repository.getActivityDetail(original.id))
        assertEquals(replacementSnapshot, detail.root.snapshotId)
        assertEquals("Corrected comment", detail.root.shortComment)
        assertEquals("source", detail.root.title)
        assertEquals(TimeTrackingMode.NO_LIVE_TRACKING, detail.root.timeTrackingMode)
        assertNull(detail.root.activeDuration)
    }

    @Test
    fun canonicalPlanFulfillmentSurvivesHistoryDeleteAndReload() {
        reopenFileDatabase("history-plan-delete-reload.db")
        insertNoLiveTemplate("source")
        val plans = plans("plan")
        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("source"),
                PlanTarget.FloatingDay(LocalDate.parse("2026-08-20")),
                at(10),
            )
        val commands = commands("delete")
        val execution =
            commands.addManualNoLive(
                ActivityEntrySource.Plan(plan.id),
                at(100),
                at(101),
                ZoneOffset.UTC,
            )
        val fulfilled = requireNotNull(plans.getPlan(plan.id))
        assertEquals(PlanEntryStatus.FULFILLED, fulfilled.status)
        assertEquals(execution.id, fulfilled.fulfilledActivityExecutionId)

        commands.softDeleteHistory(execution.id, execution.updatedAt, at(102))
        reopenFileDatabase("history-plan-delete-reload.db", deleteFirst = false)
        val reloadedPlan = requireNotNull(plans("reloaded").getPlan(plan.id))
        val executionBeforeRead = database.activityExecutionDao().getById(execution.id.value)
        val snapshotsBeforeRead = count("activity_snapshots")
        val activeSessionBeforeRead = database.activeSessionDao().get()
        val roots = repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 10))

        assertFalse(
            roots
                .filterIsInstance<CompletedActivityHistoryRoot>()
                .any { it.executionId == execution.id },
        )
        assertEquals(fulfilled, reloadedPlan)
        assertEquals(PlanEntryStatus.FULFILLED, reloadedPlan.status)
        assertEquals(execution.id, reloadedPlan.fulfilledActivityExecutionId)
        assertEquals(executionBeforeRead, database.activityExecutionDao().getById(execution.id.value))
        assertEquals(snapshotsBeforeRead, count("activity_snapshots"))
        assertEquals(activeSessionBeforeRead, database.activeSessionDao().get())
    }

    @Test
    fun softDeletedStandaloneSurvivesReloadButItsDetailIsUnavailable() {
        reopenFileDatabase("history-standalone-delete-reload.db")
        insertNoLiveTemplate("source")
        val commands = commands("delete")
        val execution =
            commands.addManualNoLive(
                ActivityEntrySource.Template(ActivityTemplateId("source")),
                at(100),
                at(101),
                ZoneOffset.UTC,
            )
        commands.softDeleteHistory(execution.id, execution.updatedAt, at(102))

        reopenFileDatabase("history-standalone-delete-reload.db", deleteFirst = false)
        val persisted = requireNotNull(database.activityExecutionDao().getAggregate(execution.id.value)).toDomain()
        assertEquals(at(102), persisted.deletedAt)
        assertNull(repository.getActivityDetail(execution.id))
        assertTrue(repository.getCompletedRoots(query("2026-08-20", "2026-08-20", 10)).isEmpty())
        assertTrue(
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getDaily(DailyQuery(LocalDate.parse("2026-08-20"), at(103), 10))
                .completedHistory
                .isEmpty(),
        )
        assertEquals(
            0L,
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("source-series"), StatisticsPeriod.AllTime)
                .executionCount,
        )
    }

    @Test
    fun originalZonePrimaryDateAheadOfDeviceDateRemainsQueryableAfterReload() {
        reopenFileDatabase("history-original-zone-date-reload.db")
        insertNoLiveTemplate("source")
        val commands = commands("zone")
        val completedAt = Instant.parse("2026-09-16T10:00:00Z")
        val execution =
            commands.addManualNoLive(
                ActivityEntrySource.Template(ActivityTemplateId("source")),
                completedAt,
                Instant.parse("2026-09-18T00:00:00Z"),
                ZoneId.of("Pacific/Kiritimati"),
            )

        reopenFileDatabase("history-original-zone-date-reload.db", deleteFirst = false)
        assertEquals(LocalDate.parse("2026-09-17"), execution.primaryLocalDate)
        assertEquals(
            listOf(execution.id.value),
            repository
                .getCompletedRoots(query("2026-09-17", "2026-09-17", 10))
                .filterIsInstance<CompletedActivityHistoryRoot>()
                .map { it.executionId.value },
        )
    }

    @Test
    fun durableStandaloneHistoryRemainsReachableAfterWallClockRollback() {
        reopenFileDatabase("history-wall-clock-rollback-activity.db")
        insertNoLiveTemplate("source")
        val completedAt = Instant.parse("2026-09-17T12:00:00Z")
        val execution =
            commands("rollback").addManualNoLive(
                ActivityEntrySource.Template(ActivityTemplateId("source")),
                completedAt,
                completedAt.plusSeconds(1),
                ZoneOffset.UTC,
            )

        reopenFileDatabase("history-wall-clock-rollback-activity.db", deleteFirst = false)
        val rolledBackNow = Instant.parse("2026-09-14T00:00:00Z")
        assertTrue(execution.primaryLocalDate > rolledBackNow.atZone(ZoneOffset.MAX).toLocalDate())
        assertEquals(
            execution.primaryLocalDate,
            repository.getLatestCompletedPrimaryLocalDate(rolledBackNow, ZoneOffset.UTC),
        )
        val roots =
            repository
                .getCompletedRoots(
                    query(
                        execution.primaryLocalDate.minusDays(27).toString(),
                        execution.primaryLocalDate.toString(),
                        100,
                    ),
                ).filterIsInstance<CompletedActivityHistoryRoot>()
        assertEquals(listOf(execution.id.value), roots.map { it.executionId.value })
        assertEquals(execution.primaryLocalDate, roots.single().primaryLocalDate)
    }

    @Test
    fun durableTerminalSequenceRemainsLatestAfterWallClockRollbackAndZoneChange() {
        reopenFileDatabase("history-wall-clock-rollback-sequence.db")
        insertSequenceSnapshot("sequence-snapshot", "Frozen Sequence", null)
        val terminalAt = Instant.parse("2026-09-17T12:00:00Z")
        insertSequence("rolled-sequence", terminalAt, SequenceExecutionStatus.COMPLETED)

        reopenFileDatabase("history-wall-clock-rollback-sequence.db", deleteFirst = false)
        val persistedDate = terminalAt.minusMillis(1).atZone(ZoneOffset.UTC).toLocalDate()
        val rolledBackNow = Instant.parse("2026-09-14T00:00:00Z")
        assertEquals(
            persistedDate,
            repository.getLatestCompletedPrimaryLocalDate(rolledBackNow, ZoneOffset.ofHours(-12)),
        )
        assertEquals(
            persistedDate,
            repository.getLatestCompletedPrimaryLocalDate(rolledBackNow, ZoneOffset.ofHours(14)),
        )
        val roots =
            repository
                .getCompletedRoots(
                    query(
                        persistedDate.toString(),
                        persistedDate.toString(),
                        10,
                    ),
                ).filterIsInstance<CompletedSequenceHistoryRoot>()
        assertEquals(listOf("rolled-sequence"), roots.map { it.executionId.value })
        assertEquals(persistedDate, roots.single().primaryLocalDate)
    }

    private fun rootIds(roots: List<com.alexandr5476.lifetracing.domain.CompletedHistoryRoot>) =
        roots.map {
            when (it) {
                is CompletedActivityHistoryRoot -> it.executionId.value
                is CompletedSequenceHistoryRoot -> it.executionId.value
            }
        }

    private fun reopenFileDatabase(
        name: String,
        deleteFirst: Boolean = true,
    ) {
        database.close()
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (deleteFirst) context.deleteDatabase(name)
        database = LifeTracingDatabase.builder(context, name).allowMainThreadQueries().build()
        repository = HistoryReadRepository(database)
        fileDatabaseName = name
    }

    private fun insertNoLiveTemplate(id: String) {
        database.statisticsSeriesDao().insert(StatisticsSeriesEntity("$id-series", "ACTIVITY", id, 0, null))
        database.activityTemplateDao().insertAggregate(
            ActivityTemplateAggregateEntity(
                ActivityTemplateEntity(id, id, null, "NO_LIVE_TRACKING", null, "$id-series", 1, 0, 0, null, null),
                ActivityTemplateSettingsEntity(id),
                userState = ActivityTemplateUserStateEntity(id, null, 0),
            ),
        )
    }

    private fun commands(prefix: String): ActivityCommandRepository {
        var next = 0

        fun id(kind: String) = "$prefix-$kind-${next++}"
        return ActivityCommandRepository(
            database,
            LiveSessionRepository(
                database,
                { ActivityExecutionId(id("live")) },
                {
                    com.alexandr5476.lifetracing.domain
                        .ActivityExecutionPauseId(id("pause"))
                },
                { SequenceExecutionId(id("sequence")) },
                { SequenceOccurrenceId(id("occurrence")) },
                { SequenceIntervalId(id("interval")) },
            ),
            ActivitySnapshotFactory(
                { ActivitySnapshotId(id("snapshot")) },
                { ActivitySnapshotFieldId(id("field")) },
                { ActivitySnapshotCategoryOptionId(id("option")) },
            ),
            { ActivityExecutionId(id("execution")) },
        )
    }

    private fun plans(prefix: String): PlanRepository {
        var next = 0

        fun id(kind: String) = "$prefix-$kind-${next++}"
        return PlanRepository(
            database,
            { PlanEntryId(id("entry")) },
            ActivitySnapshotFactory(
                { ActivitySnapshotId(id("activity-snapshot")) },
                { ActivitySnapshotFieldId(id("activity-field")) },
                { ActivitySnapshotCategoryOptionId(id("activity-option")) },
            ),
            SequenceSnapshotFactory(
                { SequenceSnapshotId(id("sequence-snapshot")) },
                { SequenceSnapshotFieldId(id("sequence-field")) },
                { SequenceSnapshotCategoryOptionId(id("sequence-option")) },
                { SequenceSnapshotNodeId(id("sequence-node")) },
            ),
            com.alexandr5476.lifetracing.domain
                .CurrentZoneIdProvider { ZoneOffset.UTC },
        )
    }

    private fun insertSourceDisplayFixture(): ActivityExecution {
        database.statisticsSeriesDao().insert(StatisticsSeriesEntity("display-series", "ACTIVITY", "Display", 0, null))
        database.activityTemplateDao().insertAggregate(
            ActivityTemplateAggregateEntity(
                ActivityTemplateEntity(
                    "display-template",
                    "Display",
                    null,
                    "NO_LIVE_TRACKING",
                    null,
                    "display-series",
                    1,
                    0,
                    0,
                    null,
                    null,
                ),
                ActivityTemplateSettingsEntity("display-template"),
                listOf(
                    ActivityTemplateFieldEntity(
                        "display-number-source",
                        "display-template",
                        0,
                        "Creation number",
                        "NUMBER",
                        "km",
                        1,
                        7,
                        null,
                        null,
                        false,
                        0,
                        0,
                        null,
                    ),
                    ActivityTemplateFieldEntity(
                        "display-category-source",
                        "display-template",
                        1,
                        "Creation category",
                        "CATEGORY",
                        null,
                        null,
                        null,
                        "display-option-source",
                        null,
                        false,
                        0,
                        0,
                        null,
                    ),
                    ActivityTemplateFieldEntity(
                        "display-text-source",
                        "display-template",
                        2,
                        "Creation text",
                        "TEXT",
                        null,
                        null,
                        null,
                        null,
                        "configured",
                        false,
                        0,
                        0,
                        null,
                    ),
                ),
                listOf(
                    ActivityTemplateCategoryOptionEntity(
                        "display-option-source",
                        "display-category-source",
                        0,
                        "Creation option",
                    ),
                ),
            ),
        )
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(
                    "display-snapshot",
                    "Frozen Activity",
                    "Frozen note",
                    "NO_LIVE_TRACKING",
                    null,
                    "display-template",
                    1,
                    "display-series",
                    false,
                    1,
                ),
                ActivitySnapshotSettingsEntity("display-snapshot"),
                listOf(
                    ActivitySnapshotFieldEntity(
                        "display-number-snapshot",
                        "display-snapshot",
                        "display-number-source",
                        0,
                        "Creation number",
                        null,
                        "NUMBER",
                        "km",
                        1,
                        7,
                        null,
                        null,
                        true,
                    ),
                    ActivitySnapshotFieldEntity(
                        "display-category-snapshot",
                        "display-snapshot",
                        "display-category-source",
                        1,
                        "Creation category",
                        null,
                        "CATEGORY",
                        null,
                        null,
                        null,
                        "display-option-snapshot",
                        null,
                        false,
                    ),
                    ActivitySnapshotFieldEntity(
                        "display-local-field-snapshot",
                        "display-snapshot",
                        "display-text-source",
                        2,
                        "Creation text",
                        "Local field",
                        "TEXT",
                        null,
                        null,
                        null,
                        null,
                        "configured",
                        false,
                    ),
                ),
                listOf(
                    ActivitySnapshotCategoryOptionEntity(
                        "display-option-snapshot",
                        "display-category-snapshot",
                        "display-option-source",
                        0,
                        "Creation option",
                        null,
                    ),
                    ActivitySnapshotCategoryOptionEntity(
                        "display-local-option",
                        "display-category-snapshot",
                        null,
                        1,
                        "Creation local option",
                        "Local option",
                    ),
                ),
            ),
        )
        val execution = insertActivity("display-execution", at(700), snapshotId = "display-snapshot")
        database.activityExecutionDao().upsertValue(
            ActivityExecutionFieldValueEntity(execution.id.value, "display-number-snapshot", 0, null, null),
        )
        database.activityExecutionDao().upsertValue(
            ActivityExecutionFieldValueEntity(
                execution.id.value,
                "display-category-snapshot",
                null,
                "display-option-snapshot",
                null,
            ),
        )
        return execution
    }

    private fun insertSequenceDisplayFixture(): SequenceExecution {
        insertSourceDisplayFixture()
        database.statisticsSeriesDao().insert(
            StatisticsSeriesEntity("sequence-display-series", "SEQUENCE", "Sequence", 0, null),
        )
        database.sequenceTemplateDao().insertAggregate(
            SequenceTemplateAggregateEntity(
                SequenceTemplateEntity(
                    "sequence-display-template",
                    "Sequence",
                    null,
                    "sequence-display-series",
                    1,
                    0,
                    0,
                    null,
                    null,
                ),
                SequenceTemplateSettingsEntity("sequence-display-template"),
                SequenceTemplateUserStateEntity("sequence-display-template", null, null),
                listOf(
                    SequenceTemplateFieldEntity(
                        "sequence-number-source",
                        "sequence-display-template",
                        0,
                        "Creation sequence number",
                        "NUMBER",
                        null,
                        0,
                        7,
                        null,
                        null,
                        true,
                        0,
                        0,
                        null,
                    ),
                    SequenceTemplateFieldEntity(
                        "sequence-category-source",
                        "sequence-display-template",
                        1,
                        "Creation sequence category",
                        "CATEGORY",
                        null,
                        null,
                        null,
                        "sequence-option-source",
                        null,
                        false,
                        0,
                        0,
                        null,
                    ),
                    SequenceTemplateFieldEntity(
                        "sequence-text-source",
                        "sequence-display-template",
                        2,
                        "Creation sequence text",
                        "TEXT",
                        null,
                        null,
                        null,
                        null,
                        "configured",
                        false,
                        0,
                        0,
                        null,
                    ),
                ),
                listOf(
                    SequenceTemplateCategoryOptionEntity(
                        "sequence-option-source",
                        "sequence-category-source",
                        0,
                        "Creation sequence option",
                    ),
                ),
            ),
        )
        database.sequenceSnapshotDao().insertAggregate(
            SequenceSnapshotAggregateEntity(
                SequenceSnapshotEntity(
                    "sequence-display-snapshot",
                    "Frozen Sequence",
                    null,
                    "sequence-display-template",
                    1,
                    "sequence-display-series",
                    0,
                ),
                SequenceSnapshotSettingsEntity(
                    "sequence-display-snapshot",
                    false,
                    0,
                    0,
                    true,
                    true,
                    false,
                    false,
                    false,
                    "ACTIVE",
                ),
                listOf(
                    SequenceSnapshotFieldEntity(
                        "sequence-number-snapshot",
                        "sequence-display-snapshot",
                        "sequence-number-source",
                        0,
                        "Creation sequence number",
                        null,
                        "NUMBER",
                        null,
                        0,
                        7,
                        null,
                        null,
                        true,
                    ),
                    SequenceSnapshotFieldEntity(
                        "sequence-category-snapshot",
                        "sequence-display-snapshot",
                        "sequence-category-source",
                        1,
                        "Creation sequence category",
                        null,
                        "CATEGORY",
                        null,
                        null,
                        null,
                        "sequence-option-snapshot",
                        null,
                        false,
                    ),
                    SequenceSnapshotFieldEntity(
                        "sequence-text-snapshot",
                        "sequence-display-snapshot",
                        "sequence-text-source",
                        2,
                        "Creation sequence text",
                        "Local sequence text",
                        "TEXT",
                        null,
                        null,
                        null,
                        null,
                        "configured",
                        false,
                    ),
                ),
                listOf(
                    SequenceSnapshotCategoryOptionEntity(
                        "sequence-option-snapshot",
                        "sequence-category-snapshot",
                        "sequence-option-source",
                        0,
                        "Creation sequence option",
                        null,
                    ),
                    SequenceSnapshotCategoryOptionEntity(
                        "sequence-local-option",
                        "sequence-category-snapshot",
                        null,
                        1,
                        "Creation local sequence option",
                        "Local sequence option",
                    ),
                ),
                listOf(
                    SequenceSnapshotNodeEntity(
                        "sequence-display-node",
                        "sequence-display-snapshot",
                        "STEP",
                        null,
                        0,
                        "display-snapshot",
                        null,
                    ),
                ),
            ),
        )
        val startedAt = at(800)
        val endedAt = at(810)
        val occurrenceId = SequenceOccurrenceId("sequence-display-occurrence")
        val execution =
            SequenceExecution(
                SequenceExecutionId("sequence-display-execution"),
                SequenceSnapshotId("sequence-display-snapshot"),
                com.alexandr5476.lifetracing.domain
                    .StatisticsSeriesId("sequence-display-series"),
                SequenceExecutionStatus.COMPLETED,
                startedAt,
                endedAt,
                Duration.ofMillis(10),
                Duration.ZERO,
                Duration.ofMillis(10),
                ZoneOffset.ofHours(3),
                180,
                startedAt.atZone(ZoneOffset.ofHours(3)).toLocalDate(),
                null,
                startedAt,
                endedAt.plusMillis(1),
                listOf(
                    com.alexandr5476.lifetracing.domain.RuntimeOccurrence(
                        occurrenceId,
                        SequenceSnapshotNodeId("sequence-display-node"),
                        ActivitySnapshotId("display-snapshot"),
                        0,
                        null,
                        null,
                        com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus.COMPLETED,
                        startedAt,
                        endedAt,
                        com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason.MANUAL_FINISH,
                        false,
                        false,
                    ),
                ),
                listOf(
                    com.alexandr5476.lifetracing.domain.SequenceInterval(
                        SequenceIntervalId("sequence-display-interval"),
                        com.alexandr5476.lifetracing.domain.SequenceIntervalKind.ACTIVE_STEP,
                        startedAt,
                        endedAt,
                        occurrenceId,
                    ),
                ),
                listOf(
                    com.alexandr5476.lifetracing.domain.NumberSequenceExecutionValue(
                        SequenceSnapshotFieldId("sequence-number-snapshot"),
                        0,
                    ),
                    com.alexandr5476.lifetracing.domain.CategorySequenceExecutionValue(
                        SequenceSnapshotFieldId("sequence-category-snapshot"),
                        SequenceSnapshotCategoryOptionId("sequence-option-snapshot"),
                    ),
                ),
            )
        database.sequenceExecutionDao().insertAggregate(execution.toEntityAggregate())
        val childExecution =
            ActivityExecutionFactory { ActivityExecutionId("sequence-display-child") }
                .completeSequenceChildNoLive(
                    requireNotNull(database.activitySnapshotDao().getAggregate("display-snapshot")).toDomain(),
                    execution.id,
                    occurrenceId,
                    endedAt,
                    ZoneOffset.UTC,
                )
        database.activityExecutionDao().insertAggregate(childExecution.toEntityAggregate())
        database.activityExecutionDao().upsertValue(
            ActivityExecutionFieldValueEntity(
                childExecution.id.value,
                "display-category-snapshot",
                null,
                "display-option-snapshot",
                null,
            ),
        )
        return execution
    }

    private fun categoryActual(
        detail: com.alexandr5476.lifetracing.domain.ActivityHistoryDetail,
    ): ActivityHistoryActualValue.Category = detail.fields[1].actualValue as ActivityHistoryActualValue.Category

    private fun assertFrozenDisplayFixtureFacts(detail: com.alexandr5476.lifetracing.domain.ActivityHistoryDetail) {
        assertEquals(CustomFieldType.NUMBER, detail.fields[0].type)
        assertEquals("km", detail.fields[0].unit)
        assertEquals(1, detail.fields[0].displayPrecision)
        assertEquals(ActivityHistoryConfiguredValue.Number(7), detail.fields[0].configuredValue)
        assertEquals(ActivityHistoryActualValue.Number(0), detail.fields[0].actualValue)
        assertEquals("display-option-snapshot", categoryActual(detail).optionId.value)
    }

    private fun query(
        start: String,
        end: String,
        limit: Int,
    ) = CompletedHistoryQuery(HistoryDateRange(LocalDate.parse(start), LocalDate.parse(end)), limit)

    private fun insertActivitySnapshot(
        id: String,
        name: String,
        shortComment: String?,
    ) {
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(id, name, shortComment, "NO_LIVE_TRACKING", null, null, null, null, false, 0),
                ActivitySnapshotSettingsEntity(id),
            ),
        )
    }

    private fun insertTimedActivitySnapshot(id: String) {
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(id, id, null, "STOPWATCH", null, null, null, null, false, 0),
                ActivitySnapshotSettingsEntity(id),
            ),
        )
    }

    private fun insertSequenceSnapshot(
        id: String,
        name: String,
        shortComment: String?,
    ) {
        database.sequenceSnapshotDao().insertAggregate(
            SequenceSnapshotAggregateEntity(
                SequenceSnapshotEntity(id, name, shortComment, null, null, null, 0),
                SequenceSnapshotSettingsEntity(id, false, 0, 0, true, true, false, false, false, "ACTIVE"),
            ),
        )
    }

    private fun insertActivity(
        id: String,
        completedAt: Instant,
        zoneId: ZoneOffset = ZoneOffset.UTC,
        snapshotId: String = "activity-snapshot",
    ): ActivityExecution {
        val snapshot = requireNotNull(database.activitySnapshotDao().getAggregate(snapshotId)).toDomain()
        val execution =
            ActivityExecutionFactory { ActivityExecutionId(id) }
                .createManualNoLiveHistory(snapshot, completedAt, completedAt.plusMillis(1), zoneId)
        database.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
        return execution
    }

    private fun insertRunningActivity(
        id: String,
        startedAt: Instant,
    ) {
        val snapshot = requireNotNull(database.activitySnapshotDao().getAggregate("timed-snapshot")).toDomain()
        val execution =
            ActivityExecutionFactory { ActivityExecutionId(id) }
                .startTimed(snapshot, startedAt, startedAt, ZoneOffset.UTC)
        database.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
    }

    private fun insertSequence(
        id: String,
        at: Instant,
        status: SequenceExecutionStatus,
    ) {
        val startedAt = at.minusMillis(1)
        val terminal = status == SequenceExecutionStatus.COMPLETED || status == SequenceExecutionStatus.ENDED_EARLY
        val execution =
            SequenceExecution(
                SequenceExecutionId(id),
                SequenceSnapshotId("sequence-snapshot"),
                null,
                status,
                startedAt,
                if (terminal) at else null,
                if (terminal) Duration.ZERO else null,
                if (terminal) Duration.ofMillis(1) else null,
                if (terminal) Duration.ofMillis(1) else null,
                ZoneOffset.UTC,
                0,
                startedAt.atZone(ZoneOffset.UTC).toLocalDate(),
                null,
                startedAt,
                at,
            )
        database.sequenceExecutionDao().insertAggregate(execution.toEntityAggregate())
    }

    private fun insertSequenceChild(
        id: String,
        sequenceId: String,
        occurrenceId: String,
        completedAt: Instant,
        runtimePosition: Int = 0,
    ) {
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO sequence_occurrences (id, sequence_execution_id, source_sequence_snapshot_node_id, activity_snapshot_id, runtime_position, repeat_source_snapshot_node_id, repeat_iteration, status, entered_at_ms, completed_at_ms, completion_reason, is_runtime_added, is_deleted_from_history) VALUES (?, ?, NULL, 'activity-snapshot', ?, NULL, NULL, 'COMPLETED', ?, ?, NULL, 1, 0)",
            arrayOf<Any?>(
                occurrenceId,
                sequenceId,
                runtimePosition,
                completedAt.minusMillis(1).toEpochMilli(),
                completedAt.toEpochMilli(),
            ),
        )
        val snapshot = requireNotNull(database.activitySnapshotDao().getAggregate("activity-snapshot")).toDomain()
        val execution =
            ActivityExecutionFactory { ActivityExecutionId(id) }
                .completeSequenceChildNoLive(
                    snapshot,
                    SequenceExecutionId(sequenceId),
                    com.alexandr5476.lifetracing.domain
                        .SequenceOccurrenceId(occurrenceId),
                    completedAt,
                    ZoneOffset.UTC,
                )
        database.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
    }

    private fun at(offsetMillis: Long): Instant = Instant.parse("2026-08-20T00:00:00Z").plusMillis(offsetMillis)

    private fun count(table: String): Long =
        database.openHelper.writableDatabase.query("SELECT COUNT(*) FROM $table").use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }

    private fun explain(sql: String): List<String> =
        database.openHelper.writableDatabase.query("EXPLAIN QUERY PLAN $sql").use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(3))
            }
        }
}
