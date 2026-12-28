package com.alexandr5476.lifetracing.data.persistence

import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.HistoricalFieldChoiceRequired
import com.alexandr5476.lifetracing.domain.HistoricalFieldDecision
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.StatisticsFieldId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HistoricalFieldsTest {
    private lateinit var db: LifeTracingDatabase
    private lateinit var store: LifeTracingRepositories
    private val day = LocalDate.parse("2026-09-15")
    private val zone = ZoneOffset.UTC

    private fun at(seconds: Long) = day.atStartOfDay(zone).toInstant().plusSeconds(seconds)

    private val period = StatisticsPeriod.AllTime

    @Before
    fun setUp() {
        db =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext())
                .allowMainThreadQueries()
                .build()
        store = LifeTracingRepositories(db)
    }

    @After
    fun close() = db.close()

    private fun create(mode: TimeTrackingMode = TimeTrackingMode.STOPWATCH) =
        store.authoring.createActivityTemplate(ActivityTemplateDraft("Walk", "Original", mode, null), createdAt = at(0))

    private fun fields() =
        listOf(
            ActivityFieldDraft(DraftIdentity.New("amount"), 0, "Distance", CustomFieldType.NUMBER, "m", 0, 0),
            ActivityFieldDraft(
                DraftIdentity.New("place"),
                1,
                "Place",
                CustomFieldType.CATEGORY,
                defaultCategoryOption = DraftIdentity.New("garden"),
                categoryOptions =
                    listOf(
                        ActivityCategoryOptionDraft(DraftIdentity.New("road"), 0, "Road"),
                        ActivityCategoryOptionDraft(DraftIdentity.New("garden"), 1, "Garden"),
                    ),
            ),
            ActivityFieldDraft(DraftIdentity.New("note"), 2, "Note", CustomFieldType.TEXT, defaultText = "Morning"),
            ActivityFieldDraft(DraftIdentity.New("blank"), 3, "Empty", CustomFieldType.NUMBER),
            ActivityFieldDraft(DraftIdentity.New("mood"), 4, "Mood", CustomFieldType.TEXT, defaultText = "Fine"),
        )

    private val choices = mapOf("amount" to true, "place" to true, "note" to false, "mood" to true)

    private fun ActivityTemplate.save(
        draft: ActivityTemplateDraft,
        time: Long = 500,
    ) = store.authoring.saveActivityTemplate(id, revision, draft, at(time))

    private fun ActivityTemplate.review(draft: ActivityTemplateDraft) =
        assertThrows(HistoricalFieldChoiceRequired::class.java) { save(draft) }.review

    @Test
    fun explicitChoicesApplyOnceToMemberGroupAndPlanFactButNeverToActiveUnlinkedOrOriginalSnapshots() {
        val template = create()
        val other = create()
        val source = ActivityEntrySource.Template(template.id)
        val first = store.activityCommands.addManualTimed(source, at(10), at(20), at(21), zone)
        val second = store.activityCommands.addManualTimed(source, at(30), at(40), at(41), zone)
        val group = store.preview.group("", listOf(second.id, first.id), day, template.id)
        val independent =
            store.activityCommands.addManualTimed(
                ActivityEntrySource.Template(other.id),
                at(50),
                at(60),
                at(61),
                zone,
            )
        val plan = store.plans.createActivityPlanFromTemplate(template.id, PlanTarget.FloatingDay(day), at(70))
        val fulfilled =
            store.activityCommands.addManualTimedFromPlan(
                plan.actionIdentity(),
                at(80),
                at(90),
                at(95),
                zone,
            )
        val before = store.plans.getPlan(plan.id)
        val active = store.library.startActivityFromTemplate(template.id, at(100), at(100), zone)
        val original = db.activitySnapshotDao().getAggregate(first.snapshotId.value)
        val draft = template.toAuthoringDraft().copy(fields = fields())
        val review = template.review(draft)
        assertEquals(4, review.executionCount)
        assertEquals(4, review.defaults.size)
        assertEquals(template, store.authoring.getActivityTemplate(template.id))
        assertTrue(db.historyFieldDao().grants(listOf(first.id.value)).isEmpty())
        val submitted = draft.copy(historyDecision = HistoricalFieldDecision(review, choices))
        val saved = template.save(submitted)
        assertThrows(IllegalArgumentException::class.java) { template.save(submitted) }
        val fresh = LifeTracingRepositories(db)
        assertEquals(before, fresh.plans.getPlan(plan.id))
        assertEquals(original, db.activitySnapshotDao().getAggregate(first.snapshotId.value))
        val live = fresh.live.getActiveRuntime() as ActiveActivityRuntime
        assertEquals(active, live.execution)
        assertTrue(live.snapshot.fields.isEmpty())
        assertTrue(
            fresh.history
                .getActivityDetail(independent.id)!!
                .fields
                .isEmpty(),
        )
        val facts = listOf(first.id, second.id, group, fulfilled.id)
        val grants = db.historyFieldDao().grants(facts.map { it.value })
        assertEquals(4, grants.size)
        assertEquals(1, grants.map { it.snapshotId }.distinct().size)
        for (fact in facts) {
            val detail = requireNotNull(fresh.history.getActivityDetail(fact))
            val actual = detail.fields.associate { it.name to it.actualValue }
            assertEquals(ActivityHistoryActualValue.Number(0), actual.getValue("Distance"))
            assertEquals(ActivityHistoryActualValue.Missing, actual.getValue("Empty"))
            assertEquals(ActivityHistoryActualValue.Missing, actual.getValue("Note"))
            assertEquals(ActivityHistoryActualValue.Text("Fine"), actual.getValue("Mood"))
            assertEquals("Garden", (actual.getValue("Place") as ActivityHistoryActualValue.Category).label)
            val item = requireNotNull(fresh.activityCommands.getHistory(fact))
            assertTrue(
                item.snapshot.fields.all {
                    it.defaultText == null && it.defaultNumberScaled == null && it.defaultCategoryOptionId == null
                },
            )
        }
        val series = template.statisticsSeriesId
        val amount = StatisticsFieldId.Activity(saved.fields.single { it.name == "Distance" }.id)
        val place = saved.fields.single { it.name == "Place" }
        val numbers = fresh.statistics.numberFieldStatistics(series, amount, period)
        assertEquals(4L, numbers.recordedCount)
        assertEquals(0L, numbers.values.maximumScaled)
        val categories = fresh.statistics.categoryFieldStatistics(series, StatisticsFieldId.Activity(place.id), period)
        val selected = categories.values.single { it.count != 0L }
        assertEquals(4L, selected.count)
        assertEquals(place.defaultCategoryOptionId?.value, selected.id.value)
        assertEquals(
            40L,
            fresh.statistics
                .global(period)
                .totalTrackedDuration.seconds,
        )
        assertEquals(5L, fresh.statistics.global(period).topLevelExecutionCount)
        val next = saved.toAuthoringDraft()
        saved.save(
            next.copy(
                fields =
                    next.fields.map {
                        if (it.name == "Distance") it.copy(defaultNumberScaled = 8000) else it
                    },
            ),
            600,
        )
        assertEquals(numbers, fresh.statistics.numberFieldStatistics(series, amount, period))
        val previous = requireNotNull(fresh.activityCommands.getHistory(fulfilled.id))
        val note = previous.snapshot.fields.single { it.nameAtCreation == "Note" }
        val edited = previous.execution.values + TextExecutionValue(note.id, "After")
        fresh.activityCommands.updateCompletedPlanDetails(
            fulfilled.id,
            ActivityHistoryCorrection(
                previous.execution.updatedAt,
                ActivityHistoryTimeCorrection.Timed(at(80), at(90)),
                zone,
                edited,
                "New comment",
            ),
            at(700),
        )
        val after = requireNotNull(fresh.activityCommands.getHistory(fulfilled.id))
        assertEquals("New comment", after.snapshot.shortComment)
        assertTrue(after.execution.values.contains(TextExecutionValue(note.id, "After")))
        assertEquals(5, after.snapshot.fields.size)
        assertEquals(before, fresh.plans.getPlan(plan.id))
        assertEquals(fulfilled.planEntryId, after.execution.planEntryId)
        assertEquals(numbers, fresh.statistics.numberFieldStatistics(series, amount, period))
    }

    @Test
    fun noLiveMissingChoiceCanBeFilledLaterAndCommentReplacesOnlyOriginalSchema() {
        val template = create(TimeTrackingMode.NO_LIVE_TRACKING)
        val fact =
            store.activityCommands.addManualNoLive(
                ActivityEntrySource.Template(template.id),
                at(10),
                at(20),
                zone,
            )
        val draft = template.toAuthoringDraft().copy(fields = fields())
        val review = template.review(draft)
        val submitted = draft.copy(historyDecision = HistoricalFieldDecision(review, choices.mapValues { false }))
        val saved = template.save(submitted)
        val amount = StatisticsFieldId.Activity(saved.fields.single { it.name == "Distance" }.id)

        fun readStats() = store.statistics.numberFieldStatistics(saved.statisticsSeriesId, amount, period)
        assertEquals(1L, readStats().missingCount)
        val old = requireNotNull(store.activityCommands.getHistory(fact.id))
        val fieldId =
            old.snapshot.fields
                .single { it.nameAtCreation == "Distance" }
                .id
        val value = NumberExecutionValue(fieldId, 0)
        store.activityCommands.correctHistory(
            fact.id,
            ActivityHistoryCorrection(
                old.execution.updatedAt,
                ActivityHistoryTimeCorrection.NoLive(at(10)),
                zone,
                listOf(value),
                "Details",
            ),
            at(550),
        )
        val item = requireNotNull(store.activityCommands.getHistory(fact.id))
        assertEquals(listOf(value), item.execution.values)
        assertEquals("Details", item.snapshot.shortComment)
        assertNull(item.execution.activeDuration)
        assertEquals(0L, readStats().missingCount)
        assertEquals(1L, readStats().recordedCount)
        assertTrue(
            db
                .activitySnapshotDao()
                .getAggregate(item.snapshot.id.value)!!
                .fields
                .isEmpty(),
        )
        val next = saved.toAuthoringDraft()
        val extra = ActivityFieldDraft(DraftIdentity.New("new"), 5, "More", CustomFieldType.TEXT)
        saved.save(next.copy(fields = next.fields + extra), 600)
        val updated = requireNotNull(store.activityCommands.getHistory(fact.id))
        assertEquals(6, updated.snapshot.fields.size)
        assertEquals(listOf(value), updated.execution.values)
    }

    @Test
    fun multiYearHistorySharesOneImmutableFieldSetWithoutRefreshingSnapshotPerRecord() {
        val template = create()
        val fact =
            store.activityCommands.addManualTimed(
                ActivityEntrySource.Template(template.id),
                at(10),
                at(20),
                at(21),
                zone,
            )
        val connection = db.openHelper.writableDatabase
        val count = 3650
        connection.execSQL(
            """WITH RECURSIVE days(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM days WHERE n < 3649)
               INSERT INTO activity_executions(id, snapshot_id, context_type, statistics_series_id,
               status, started_at_ms, completed_at_ms, active_duration_ms, original_zone_id,
               original_utc_offset_minutes, primary_local_date, completion_reason, created_at_ms, updated_at_ms)
               SELECT 'older-' || n, snapshot_id, context_type, statistics_series_id, status,
               started_at_ms-n*86400000, completed_at_ms-n*86400000, active_duration_ms, original_zone_id,
               original_utc_offset_minutes, date(primary_local_date, '-' || n || ' days'), completion_reason,
               created_at_ms, updated_at_ms FROM activity_executions, days WHERE id = ?""",
            arrayOf(fact.id.value),
        )
        val draft = template.toAuthoringDraft().copy(fields = fields().take(1))
        val review = template.review(draft)
        assertEquals(count, review.executionCount)
        val saved =
            template.save(
                draft.copy(historyDecision = HistoricalFieldDecision(review, mapOf("amount" to true))),
            )
        val field = StatisticsFieldId.Activity(saved.fields.single().id)
        val stats = store.statistics.numberFieldStatistics(saved.statisticsSeriesId, field, period)
        assertEquals(count.toLong(), stats.recordedCount)
        assertEquals(0L, stats.missingCount)
        connection.query("SELECT COUNT(*), COUNT(DISTINCT snapshot_id) FROM activity_history_field_sets").use {
            assertTrue(it.moveToFirst())
            assertEquals(count, it.getInt(0))
            assertEquals(1, it.getInt(1))
        }
        connection.query("SELECT COUNT(*) FROM activity_snapshots").use {
            assertTrue(it.moveToFirst())
            assertEquals(2, it.getInt(0))
        }
    }

    @Test
    fun changedScopeRequiresAnotherChoiceAndDatabaseFailureRollsBackTheWholeSave() {
        val template = create()
        val source = ActivityEntrySource.Template(template.id)
        val first = store.activityCommands.addManualTimed(source, at(10), at(20), at(21), zone)
        val draft = template.toAuthoringDraft().copy(fields = fields(), name = "New name")
        val originalReview = template.review(draft)
        val other = store.activityCommands.addManualTimed(source, at(30), at(40), at(41), zone)
        val stale = draft.copy(historyDecision = HistoricalFieldDecision(originalReview, choices))
        val next = template.review(stale)
        assertEquals(2, next.executionCount)
        assertNotEquals(originalReview.historyVersion, next.historyVersion)
        val final = draft.copy(historyDecision = HistoricalFieldDecision(next, choices))
        val connection = db.openHelper.writableDatabase
        connection.execSQL(
            """CREATE TRIGGER reject_default BEFORE INSERT ON activity_execution_field_values
            WHEN NEW.category_option_id IS NOT NULL BEGIN SELECT RAISE(ABORT, 'stop'); END""",
        )
        assertThrows(SQLiteConstraintException::class.java) { template.save(final) }
        assertEquals(template, store.authoring.getActivityTemplate(template.id))
        assertTrue(db.historyFieldDao().grants(listOf(first.id.value, other.id.value)).isEmpty())
        assertEquals(first, store.activityCommands.getHistory(first.id)!!.execution)
        assertEquals(other, store.activityCommands.getHistory(other.id)!!.execution)
        connection.execSQL("DROP TRIGGER reject_default")
        val saved = template.save(final)
        assertEquals("New name", saved.name)
        assertEquals(
            3,
            store.activityCommands
                .getHistory(first.id)!!
                .execution.values.size,
        )
    }
}
