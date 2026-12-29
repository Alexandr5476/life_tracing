package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryItem
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.StatisticsFieldId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WeekPlanQuery
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.domain.materializedDefaults
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigInteger
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class HistoryActivityReplacementTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = "history-replacement-" + UUID.randomUUID()
    private val zone = ZoneId.of("Europe/Moscow")
    private val day = LocalDate.parse("2026-09-15")
    private val period = StatisticsPeriod.AllTime
    private val origin =
        day
            .atTime(10, 0)
            .atZone(zone)
            .toInstant()
            .plusMillis(327)
    private lateinit var db: LifeTracingDatabase
    private lateinit var store: LifeTracingRepositories

    @Before
    fun open() {
        db = LifeTracingDatabase.builder(context, file).allowMainThreadQueries().build()
        store = LifeTracingRepositories(db)
    }

    private fun reopen() {
        db.close()
        open()
        db.openHelper.readableDatabase.assertCurrentIntegrity()
    }

    @After
    fun close() {
        db.close()
        context.deleteDatabase(file)
    }

    private fun at(seconds: Long) = origin.plusSeconds(seconds)

    private fun source(
        name: String,
        mode: TimeTrackingMode = TimeTrackingMode.STOPWATCH,
        amount: Long = 0,
    ) = store.authoring.createActivityTemplate(
        ActivityTemplateDraft(
            name,
            "Template comment",
            mode,
            Duration.ofMinutes(10).takeIf { mode == TimeTrackingMode.TIMER },
            fields =
                listOf(
                    ActivityFieldDraft(
                        DraftIdentity.New("amount"),
                        0,
                        "Pages",
                        CustomFieldType.NUMBER,
                        defaultNumberScaled = amount,
                    ),
                    ActivityFieldDraft(
                        DraftIdentity.New("note"),
                        1,
                        "Note",
                        CustomFieldType.TEXT,
                        defaultText = "Reading",
                    ),
                    ActivityFieldDraft(
                        DraftIdentity.New("place"),
                        2,
                        "Place",
                        CustomFieldType.CATEGORY,
                        defaultCategoryOption = DraftIdentity.New("b"),
                        categoryOptions =
                            listOf(
                                ActivityCategoryOptionDraft(DraftIdentity.New("a"), 0, "Same"),
                                ActivityCategoryOptionDraft(DraftIdentity.New("b"), 1, "Same"),
                            ),
                    ),
                ),
        ),
        createdAt = at(-10),
    )

    private fun item(id: ActivityExecutionId) = requireNotNull(store.activityCommands.getHistory(id))

    private fun change(
        before: ActivityHistoryItem,
        source: ActivityTemplate,
    ): ActivityHistoryCorrection {
        val selected = store.sequenceHistoryCommands.prepareReplacement(source.id.value, at(2600)).snapshot
        val execution = before.execution
        val end = requireNotNull(execution.completedAt)
        return ActivityHistoryCorrection(
            execution.updatedAt,
            execution.startedAt?.let { ActivityHistoryTimeCorrection.Timed(it, end) }
                ?: ActivityHistoryTimeCorrection.NoLive(end),
            execution.originalZoneId,
            selected.materializedDefaults(),
            before.snapshot.shortComment,
            selected,
        )
    }

    @Test
    fun pausedOneOffMovesToTimedSeriesWithoutReplayingTimerOrChangingAnotherExecution() {
        val target = source("Чтение", TimeTrackingMode.TIMER)
        val oneOff =
            ActivityEntrySource.OneOff(
                ActivitySnapshotDraft("Потеря времени", "Execution", TimeTrackingMode.STOPWATCH, null),
            )
        val live = store.activityCommands.startLive(oneOff, origin, origin, zone)
        store.live.pauseActiveActivity(ActivityExecutionPauseId("pause"), at(300))
        store.live.resumeActiveActivity(at(600))
        store.live.completeActiveActivity(at(2400))
        db.activityExecutionDao().recordEndZone(live.id.value, at(2400).toEpochMilli(), "Asia/Yekaterinburg")
        val before = item(live.id)
        val command = change(before, target)
        val field = requireNotNull(command.replacement).fields.first()
        val values = command.values.filterNot { it.snapshotFieldId == field.id } + NumberExecutionValue(field.id, 7000)
        assertEquals(before, item(live.id))
        assertEquals(1L, store.statistics.global(period).oneOffActivityExecutionCount)
        val saved = store.activityCommands.correctHistory(live.id, command.copy(values = values), at(2601))
        reopen()
        val after = item(live.id)
        assertEquals(saved, after)
        assertEquals("Чтение", after.snapshot.name)
        assertEquals("Execution", after.snapshot.shortComment)
        assertEquals(target, store.authoring.getActivityTemplate(target.id))
        assertEquals(
            before.execution.copy(
                snapshotId = after.snapshot.id,
                statisticsSeriesId = target.statisticsSeriesId,
                values = after.execution.values,
                updatedAt = at(2601),
            ),
            after.execution,
        )
        val detail = requireNotNull(store.history.getActivityDetail(live.id))
        assertEquals(ZoneId.of("Asia/Yekaterinburg"), detail.root.endZoneId)
        assertEquals(Duration.ofMinutes(35), detail.root.activeDuration)
        val global = store.statistics.global(period)
        assertEquals(1L, global.topLevelExecutionCount)
        assertEquals(0L, global.oneOffActivityExecutionCount)
        assertEquals(Duration.ofMinutes(35), global.totalTrackedDuration)
        val number =
            store.statistics.numberFieldStatistics(
                target.statisticsSeriesId,
                StatisticsFieldId.Activity(target.fields.first().id),
                period,
            )
        assertEquals(BigInteger.valueOf(7000), number.values.totalScaled)
        assertNull(store.live.getActiveRuntime())
        assertThrows(ConcurrentModificationException::class.java) {
            store.activityCommands.correctHistory(live.id, command, at(2700))
        }
        assertEquals(after, store.activityCommands.correctHistory(live.id, change(after, target), at(2701)))
    }

    @Test
    fun fulfilledGroupedMemberRetainsFrozenPlanAndMembershipAcrossReplacementCommentAndReopen() {
        val original = source("Same", amount = 9000)
        val target = source("Same")
        val other =
            store.activityCommands.addManualTimed(
                ActivityEntrySource.Template(original.id),
                at(0),
                at(20),
                at(21),
                zone,
            )
        val plan = store.plans.createActivityPlanFromTemplate(original.id, PlanTarget.FloatingDay(day), at(35))
        val fact = store.activityCommands.addManualTimedFromPlan(plan.actionIdentity(), at(40), at(60), at(65), zone)
        val group = store.preview.group("", listOf(fact.id, other.id), day, original.id)
        val planBefore = store.plans.getPlan(plan.id)
        val groupBefore = store.preview.groupDetails(group)
        val otherBefore = item(other.id)
        val global = store.statistics.global(period)
        val before = item(fact.id)
        val change = change(before, target)
        store.activityCommands.updateCompletedPlanDetails(fact.id, change, at(2700))
        reopen()
        val after = item(fact.id)
        assertEquals(target.id, after.snapshot.sourceTemplateId)
        assertEquals(
            0L,
            after.execution.values
                .filterIsInstance<NumberExecutionValue>()
                .single()
                .scaledValue,
        )
        val detail = requireNotNull(store.history.getActivityDetail(fact.id))
        val option = detail.fields.last().actualValue as ActivityHistoryActualValue.Category
        assertEquals(
            detail.fields
                .last()
                .categoryOptions
                .last()
                .id,
            option.optionId,
        )
        assertEquals(planBefore, store.plans.getPlan(plan.id))
        assertEquals(
            original.name,
            store.planReads
                .getWeek(WeekPlanQuery(day.minusDays(1), day, at(2800), zone))
                .selectedDayPlans
                .single()
                .title,
        )
        val roots = store.daily.getDaily(DailyQuery(day, at(2800), 8, zone)).completedHistory
        val member = roots.filterIsInstance<CompletedActivityHistoryRoot>().single { it.executionId == fact.id }
        assertEquals(group.value, member.group?.id)
        assertEquals(global, store.statistics.global(period))
        assertEquals(2L, store.statistics.activitySeries(original.statisticsSeriesId, period).executionCount)
        assertEquals(1L, store.statistics.activitySeries(target.statisticsSeriesId, period).executionCount)
        assertEquals(groupBefore, store.preview.groupDetails(group))
        assertEquals(otherBefore, item(other.id))
        val comment =
            change.copy(
                expectedUpdatedAt = after.execution.updatedAt,
                values = after.execution.values,
                shortComment = "Revised",
                replacement = null,
            )
        store.activityCommands.updateCompletedPlanDetails(fact.id, comment, at(2900))
        reopen()
        assertEquals("Revised", item(fact.id).snapshot.shortComment)
        assertEquals(planBefore, store.plans.getPlan(plan.id))
        val latest = item(fact.id)
        store.activityCommands.softDeleteHistory(fact.id, latest.execution.updatedAt, at(3000))
        assertEquals(planBefore, store.plans.getPlan(plan.id))
    }

    @Test
    fun untimedAndZeroAreIncompatibleAndOldFieldGrantsAreDetachedOnlyOnCommit() {
        val instant = TimeTrackingMode.NO_LIVE_TRACKING
        val first = source("Untimed", instant)
        val target = source("Target", instant)
        val timed = source("Timed")
        val fact = store.activityCommands.addManualNoLive(ActivityEntrySource.Template(first.id), at(50), at(55), zone)
        val zero =
            store.activityCommands.addManualTimed(
                ActivityEntrySource.Template(timed.id),
                at(60),
                at(60),
                at(65),
                zone,
            )
        val draft = first.toAuthoringDraft()
        val upgrade =
            draft.copy(
                fields =
                    draft.fields + ActivityFieldDraft(DraftIdentity.New("new"), 3, "New", CustomFieldType.TEXT),
            )
        store.authoring.saveActivityTemplate(first.id, first.revision, upgrade, at(100))
        val before = item(fact.id)
        assertEquals(4, before.snapshot.fields.size)
        assertThrows(IllegalArgumentException::class.java) {
            store.activityCommands.correctHistory(fact.id, change(before, timed), at(2700))
        }
        assertThrows(IllegalArgumentException::class.java) {
            store.activityCommands.correctHistory(zero.id, change(item(zero.id), target), at(2700))
        }
        val proposal = change(before, target)
        val facts = db.openHelper.readableDatabase.historicalPlanFacts()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_choice BEFORE INSERT ON activity_execution_field_values BEGIN SELECT RAISE(ABORT,'rejected'); END",
        )
        assertThrows(SQLiteConstraintException::class.java) {
            store.activityCommands.correctHistory(fact.id, proposal, at(2800))
        }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_choice")
        assertEquals(facts, db.openHelper.readableDatabase.historicalPlanFacts())
        store.activityCommands.correctHistory(fact.id, proposal, at(2900))
        reopen()
        assertEquals(3, item(fact.id).snapshot.fields.size)
        assertEquals(target.id, item(fact.id).snapshot.sourceTemplateId)
        assertEquals(0L, store.statistics.activitySeries(first.statisticsSeriesId, period).executionCount)
        assertNull(item(fact.id).execution.activeDuration)
        assertNull(item(fact.id).execution.startedAt)
        assertEquals(fact.completedAt, item(fact.id).execution.completedAt)
        assertEquals(Duration.ZERO, item(zero.id).execution.activeDuration)
        assertTrue(db.historyFieldDao().grants(listOf(fact.id.value)).isEmpty())
    }

    @Test
    fun staleTemplateCannotChangeAnExecutionOrAllocateSnapshots() {
        val from = source("A")
        val to = source("B")
        val saved =
            store.activityCommands.addManualTimed(
                ActivityEntrySource.Template(from.id),
                origin,
                at(10),
                at(15),
                zone,
            )
        val proposal = change(item(saved.id), to)
        store.authoring.saveActivityTemplate(
            to.id,
            to.revision,
            to.toAuthoringDraft().copy(shortComment = "Updated"),
            at(2700),
        )
        val facts = db.openHelper.readableDatabase.historicalPlanFacts()
        assertThrows(ConcurrentModificationException::class.java) {
            store.activityCommands.correctHistory(saved.id, proposal, at(2800))
        }
        assertEquals(facts, db.openHelper.readableDatabase.historicalPlanFacts())
    }
}
