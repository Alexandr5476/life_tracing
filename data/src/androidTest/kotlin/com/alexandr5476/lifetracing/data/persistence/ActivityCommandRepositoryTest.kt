package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityEntryFieldReference
import com.alexandr5476.lifetracing.domain.ActivityEntryOptionReference
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityEntryValue
import com.alexandr5476.lifetracing.domain.ActivityEntryValueOverride
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivityExecutionDurationCalculator
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPause
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatistics
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatus
import com.alexandr5476.lifetracing.domain.ActivityExecutionTransitions
import com.alexandr5476.lifetracing.domain.ActivityExecutionValueOverride
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoricalSnapshotPolicy
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryQuery
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.ExpiredFinishTimerStartException
import com.alexandr5476.lifetracing.domain.HistoryDateRange
import com.alexandr5476.lifetracing.domain.LiveActivityTimingEdit
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanHistoricalOverlapException
import com.alexandr5476.lifetracing.domain.PlanSchedule
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFactory
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFieldId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.StaleLauncherTargetException
import com.alexandr5476.lifetracing.domain.StalePlanActionException
import com.alexandr5476.lifetracing.domain.StatisticsCategoryOptionId
import com.alexandr5476.lifetracing.domain.StatisticsFieldId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.domain.toOneOffDraft
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigInteger
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Collections
import java.util.ConcurrentModificationException
import java.util.concurrent.Executor

@RunWith(AndroidJUnit4::class)
class ActivityCommandRepositoryTest {
    private lateinit var database: LifeTracingDatabase
    private val observedSql = Collections.synchronizedList(mutableListOf<String>())

    @Before
    fun setUp() {
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext<Context>())
                .setQueryCallback({ sql, _ -> observedSql += sql }, Executor { it.run() })
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun manualCreationCommitsDefinitionAndActualValuesTogetherOrNeither() {
        val writer = repository("manual")
        val option = ActivityCategoryOptionDraft(DraftIdentity.New("park"), 0, "Park")
        val route =
            ActivityFieldDraft(
                DraftIdentity.New("route"),
                0,
                "Route",
                CustomFieldType.CATEGORY,
                categoryOptions = listOf(option),
            )
        val definition =
            ActivityTemplateDraft(
                "Walk",
                "Default",
                TimeTrackingMode.TIMER,
                Duration.ofSeconds(1),
                fields = listOf(route),
            )
        val source = ActivityEntrySource.OneOff(definition.toOneOffDraft())

        fun write(
            save: Boolean,
            selected: String,
        ): ActivityExecution {
            val category = ActivityEntryValue.Category(ActivityEntryOptionReference.OneOff(selected))
            val input = ActivityEntryValueOverride(ActivityEntryFieldReference.OneOff("route"), category)
            return writer.addManualTimed(
                source,
                instant(17),
                instant(83),
                instant(105),
                ZoneOffset.UTC,
                listOf(input),
                comment = "With friends",
                saveAsTemplate = definition.takeIf { save },
            )
        }
        assertThrows(IllegalArgumentException::class.java) { write(true, "unknown") }
        assertEquals(0, count("activity_templates"))
        assertEquals(0, count("activity_executions"))
        assertEquals(0, count("activity_snapshots"))
        for (save in listOf(false, true)) {
            val result = write(save, "park")
            val item = requireNotNull(repository("read").getHistory(result.id))
            assertEquals("With friends", item.snapshot.shortComment)
            assertEquals(instant(17), item.execution.startedAt)
            assertEquals(instant(83), item.execution.completedAt)
            assertEquals(Duration.ofSeconds(66), item.execution.activeDuration)
            assertEquals(save, item.snapshot.sourceTemplateId != null)
            val actual = item.execution.values.single() as CategoryExecutionValue
            val frozen = item.snapshot.fields.single()
            assertEquals(frozen.id, actual.snapshotFieldId)
            assertEquals(frozen.categoryOptions.single().id, actual.optionId)
            assertEquals(if (save) 1 else 0, count("activity_templates"))
            assertNull(liveRepository("review").getActiveRuntime())
        }
        assertEquals(2, count("activity_executions"))
        val mark = definition.copy(timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING, timerTarget = null)
        val saved =
            writer.addManualNoLive(
                ActivityEntrySource.OneOff(mark.toOneOffDraft()),
                instant(117),
                instant(130),
                ZoneOffset.UTC,
                comment = "",
            )
        assertNull(saved.startedAt)
        assertNull(saved.activeDuration)
        assertNull(requireNotNull(writer.getHistory(saved.id)).snapshot.shortComment)
        assertEquals(1, count("activity_templates"))
    }

    @Test
    fun launcherCommentOnlyOverridesThisPerformanceIncludingExplicitClear() {
        template("note", TimeTrackingMode.STOPWATCH, shortComment = "Default")
        val source = ActivityEntrySource.Template(ActivityTemplateId("note"))
        val writer = repository("note")
        val history = HistoryReadRepository(database)
        val first =
            writer.addManualTimed(
                source,
                instant(1),
                instant(2),
                instant(3),
                ZoneOffset.UTC,
                comment = "Before launch",
            )
        val blank = writer.addManualTimed(source, instant(4), instant(5), instant(6), ZoneOffset.UTC, comment = "")
        val next = writer.startLive(source, instant(7), instant(8), ZoneOffset.UTC)
        assertEquals("Before launch", history.getActivityDetail(first.id)?.root?.shortComment)
        assertNull(requireNotNull(history.getActivityDetail(blank.id)).root.shortComment)
        assertEquals(
            "Default",
            requireNotNull(database.activitySnapshotDao().getById(next.snapshotId.value)).shortComment,
        )
    }

    @Test
    fun replacePausedPlanKeepsClockAndNotesButUsesNewDefaultsAndSeries() {
        template("first", TimeTrackingMode.STOPWATCH)
        template("second", TimeTrackingMode.STOPWATCH, fields = true, shortComment = "replacement")
        val writer = repository("replace")
        val live = liveRepository("commands")
        val plans = planRepository()
        val day = instant(1000).atZone(ZoneOffset.UTC).toLocalDate()
        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("first"),
                PlanTarget.FloatingDay(day),
                instant(900),
            )
        val first = writer.startLiveFromPlan(plan.actionIdentity(), instant(1000), instant(1000), ZoneOffset.UTC)
        live.pauseActiveActivity(ActivityExecutionPauseId("first-pause"), instant(1100))
        val paused = (live.getActiveRuntime() as ActiveActivityRuntime).execution
        writer.updateLiveDetails(paused, "original note", emptyList(), instant(1120), "phone call")
        val current = (live.getActiveRuntime() as ActiveActivityRuntime).execution
        val source = ActivityEntrySource.Template(ActivityTemplateId("second"))
        assertThrows(ConcurrentModificationException::class.java) { writer.replaceLive(paused, source, instant(1150)) }
        val changed = writer.replaceLive(current, source, instant(1200))
        assertEquals(first.id, changed.id)
        assertEquals(first.startedAt, changed.startedAt)
        assertEquals(current.pauses, changed.pauses)
        assertNull(changed.planEntryId)
        assertEquals(PlanEntryStatus.PLANNED, plans.getPlan(plan.id)?.status)
        assertEquals("second-series", changed.statisticsSeriesId?.value)
        assertTrue(changed.values.any { it is NumberExecutionValue && it.scaledValue == 5L })
        live.resumeActiveActivity(instant(1300))
        live.pauseActiveActivity(ActivityExecutionPauseId("second-pause"), instant(1400))
        val second = (live.getActiveRuntime() as ActiveActivityRuntime).execution
        writer.updateLiveDetails(second, "replacement", second.values, instant(1450), "second note")
        live.completeActiveActivity(instant(1500))
        val detail = requireNotNull(HistoryReadRepository(database).getActivityDetail(first.id))
        assertEquals("replacement", detail.root.shortComment)
        assertEquals(listOf("phone call", "second note"), detail.pauses.map { it.comment })
        assertEquals(200_000L, detail.root.activeDuration?.toMillis())
        assertEquals(1, count("activity_executions"))
    }

    @Test
    fun activeAndFinishedPauseEditsUseTheSameIdsAndExactTimesAfterReload() {
        template("walk", TimeTrackingMode.STOPWATCH, fields = true)
        val writer = repository("walk")
        val live = liveRepository("operations")
        val source = ActivityEntrySource.Template(ActivityTemplateId("walk"))
        val started = writer.startLive(source, instant(100), instant(100), ZoneOffset.UTC)
        val first = ActivityExecutionPauseId("first")
        val last = ActivityExecutionPauseId("last")
        val time = instant(200).plusMillis(327)
        live.pauseActiveActivity(first, time)
        live.resumeActiveActivity(instant(220).plusMillis(727))
        live.pauseActiveActivity(last, instant(300))
        val current = (live.getActiveRuntime() as ActiveActivityRuntime).execution
        val timing = LiveActivityTimingEdit(instant(80), mapOf(first to "Tea", last to "Train"))
        writer.updateLiveDetails(current, null, current.values, instant(320), timing = timing)
        val reloaded = (liveRepository("reopen").getActiveRuntime() as ActiveActivityRuntime).execution
        assertEquals(started.id, reloaded.id)
        assertEquals(instant(80), reloaded.startedAt)
        assertEquals(time, reloaded.pauses.first().startedAt)
        assertEquals(listOf("Tea", "Train"), reloaded.pauses.map { it.comment })
        assertEquals(current.snapshotId, reloaded.snapshotId)
        assertEquals(current.values, reloaded.values)
        assertThrows(ConcurrentModificationException::class.java) {
            writer.updateLiveDetails(current, null, emptyList(), instant(321), timing = timing)
        }
        val before = live.getActiveRuntime() as ActiveActivityRuntime
        writer.updateLiveDetails(reloaded, "Library", reloaded.values, instant(323), timing = timing)
        val changedNote = live.getActiveRuntime() as ActiveActivityRuntime
        assertNotEquals(current.snapshotId, changedNote.snapshot.id)
        assertEquals(reloaded.pauses, changedNote.execution.pauses)
        assertEquals(before.bySource(), changedNote.bySource())
        live.completeActiveActivity(instant(340))
        val item = requireNotNull(writer.getHistory(started.id))
        val previous = item.execution
        assertEquals(instant(340), previous.pauses.last().endedAt)
        val revised =
            listOf(
                previous.pauses.first().copy(comment = null, startedAt = instant(201).plusMillis(327)),
                previous.pauses.last().copy(comment = "Stop", endedAt = instant(345)),
            )
        val edit =
            ActivityHistoryCorrection(
                previous.updatedAt,
                ActivityHistoryTimeCorrection.Timed(instant(80), instant(345)),
                ZoneOffset.UTC,
                previous.values,
                item.snapshot.shortComment,
                pauses = revised,
            )
        val invalid = edit.copy(pauses = listOf(revised.first().copy(endedAt = instant(301)), revised.last()))
        assertThrows(IllegalArgumentException::class.java) {
            writer.correctHistory(started.id, invalid, instant(350))
        }
        assertEquals(item, writer.getHistory(started.id))
        writer.correctHistory(started.id, edit, instant(360))
        val result = requireNotNull(HistoryReadRepository(database).getActivityDetail(started.id))
        assertEquals(revised, result.pauses)
        assertEquals(Duration.ofMillis(200_600), result.root.activeDuration)
        assertEquals("Library", result.root.shortComment)
        val next = requireNotNull(writer.getHistory(started.id))
        val notes = revised.map { it.copy(comment = "Coffee") }
        val changed = edit.copy(expectedUpdatedAt = next.execution.updatedAt, pauses = notes)
        writer.correctHistory(started.id, changed, instant(370))
        val after = requireNotNull(repository("again").getHistory(started.id))
        assertEquals(next.copy(execution = next.execution.copy(pauses = notes, updatedAt = instant(370))), after)
        assertEquals(1, count("activity_executions"))
    }

    private fun ActiveActivityRuntime.bySource(): Map<ActivityTemplateFieldId, Any> =
        execution.values.associate { value ->
            val field = snapshot.fields.single { it.id == value.snapshotFieldId }
            val actual: Any =
                when (value) {
                    is NumberExecutionValue -> value.scaledValue
                    is TextExecutionValue -> value.value
                    is CategoryExecutionValue -> {
                        val selected = field.categoryOptions.single { it.id == value.optionId }
                        requireNotNull(selected.sourceOptionId)
                    }
                }
            requireNotNull(field.sourceFieldId) to actual
        }

    @Test
    fun editingLiveStartRearmsTimerAndCommitsAnElapsedDeadlineExactlyOnce() {
        template("timer", TimeTrackingMode.TIMER, targetMs = 100_000)
        val writer = repository("timer")
        val live = liveRepository("commands")
        val source = ActivityEntrySource.Template(ActivityTemplateId("timer"))
        val started = writer.startLive(source, instant(100), instant(100), ZoneOffset.UTC)
        val early = LiveActivityTimingEdit(instant(90), emptyMap())
        assertNull(writer.updateLiveDetails(started, null, emptyList(), instant(120), timing = early))
        val active = live.getActiveRuntime() as ActiveActivityRuntime
        assertEquals(instant(190), NextRuntimeDeadlineResolver.resolve(active)?.at)
        val elapsed = early.copy(startedAt = instant(5).plusMillis(773))
        val event = writer.updateLiveDetails(active.execution, "done", emptyList(), instant(130), timing = elapsed)
        assertEquals(instant(105).plusMillis(773), event?.deadline?.at)
        assertNull(live.getActiveRuntime())
        assertTrue(live.reconcileActiveSession(instant(200)).appliedEvents.isEmpty())
        val stored = requireNotNull(repository("again").getHistory(started.id))
        assertEquals(event?.deadline?.at, stored.execution.completedAt)
        assertEquals(Duration.ofSeconds(100), stored.execution.activeDuration)
        assertEquals("done", stored.snapshot.shortComment)
        assertEquals(1, count("activity_executions"))
    }

    @Test
    fun replacementAppliesPastTimerDeadlineAndInstantaneousNoLiveAtOriginalStart() {
        template("work", TimeTrackingMode.STOPWATCH)
        template("alarm", TimeTrackingMode.TIMER, targetMs = 100_000)
        template("flag", TimeTrackingMode.NO_LIVE_TRACKING)
        val writer = repository("replace")
        val live = liveRepository("commands")

        fun run(
            name: String,
            at: Long,
        ): ActivityExecution {
            val old =
                writer.startLive(
                    ActivityEntrySource.Template(ActivityTemplateId("work")),
                    instant(at),
                    instant(at),
                    ZoneOffset.UTC,
                )
            return writer.replaceLive(old, ActivityEntrySource.Template(ActivityTemplateId(name)), instant(at + 200))
        }
        assertEquals(instant(1100), run("alarm", 1000).completedAt)
        assertNull(live.getActiveRuntime())
        val flag = run("flag", 2000)
        assertEquals(instant(2000), flag.completedAt)
        assertNull(flag.startedAt)
        assertNull(flag.activeDuration)
        assertNull(live.getActiveRuntime())
    }

    @Test
    fun editingActivePlanPreservesItsSnapshotAndCarriesActualValuesThroughPauseAndCompletion() {
        template("live-edit", TimeTrackingMode.STOPWATCH, fields = true, shortComment = "template")
        val writer = repository("edit")
        val plans = planRepository()
        val date = instant(1_000).atZone(ZoneOffset.UTC).toLocalDate()
        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("live-edit"),
                PlanTarget.FloatingDay(date),
                instant(900),
            )
        val execution = writer.startLiveFromPlan(plan.actionIdentity(), instant(1_000), instant(1_000), ZoneOffset.UTC)
        val live = liveRepository("test")
        val original = live.getActiveRuntime() as ActiveActivityRuntime
        val text = original.snapshot.fields.single { it.type == CustomFieldType.TEXT }
        writer.updateLiveDetails(
            original.execution,
            "during",
            listOf(TextExecutionValue(text.id, "actual")),
            instant(1_100),
        )
        val changed = live.getActiveRuntime() as ActiveActivityRuntime
        assertEquals("during", changed.snapshot.shortComment)
        assertEquals("actual", (changed.execution.values.single() as TextExecutionValue).value)
        assertEquals(execution.startedAt, changed.execution.startedAt)
        assertEquals(
            true,
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getDaily(DailyQuery(date, instant(1_105), 10))
                .dayPlans
                .single()
                .engaged,
        )
        assertThrows(ConcurrentModificationException::class.java) {
            writer.updateLiveDetails(original.execution, "stale", emptyList(), instant(1_115))
        }
        live.pauseActiveActivity(ActivityExecutionPauseId("pause-edit"), instant(1_200))
        val paused = live.getActiveRuntime() as ActiveActivityRuntime
        writer.updateLiveDetails(paused.execution, "paused", emptyList(), instant(1_250))
        assertEquals(paused.execution.pauses, (live.getActiveRuntime() as ActiveActivityRuntime).execution.pauses)
        live.completeActiveActivity(instant(1_300))
        val history = requireNotNull(writer.getHistory(execution.id))
        assertEquals("paused", history.snapshot.shortComment)
        val completed = requireNotNull(history.execution.completedAt)
        val correction =
            ActivityHistoryCorrection(
                expectedUpdatedAt = history.execution.updatedAt,
                time = ActivityHistoryTimeCorrection.Timed(requireNotNull(execution.startedAt), completed),
                eventZoneId = ZoneOffset.UTC,
                shortComment = "afterwards",
                values =
                    listOf(
                        TextExecutionValue(
                            history.snapshot.fields
                                .single { it.type == CustomFieldType.TEXT }
                                .id,
                            "edited",
                        ),
                    ),
            )
        assertThrows(IllegalArgumentException::class.java) {
            writer.updateCompletedPlanDetails(
                execution.id,
                correction.copy(time = ActivityHistoryTimeCorrection.NoLive(completed)),
                instant(1_400),
            )
        }
        writer.updateCompletedPlanDetails(execution.id, correction, instant(1_400))
        val edited = requireNotNull(writer.getHistory(execution.id))
        assertEquals("afterwards", edited.snapshot.shortComment)
        assertEquals("edited", (edited.execution.values.single() as TextExecutionValue).value)
        assertEquals(completed, edited.execution.completedAt)
        assertEquals(completed, requireNotNull(plans.getPlan(plan.id)).fulfilledAt)
        assertTrue(history.execution.values.isEmpty())
        assertEquals(PlanEntryStatus.FULFILLED, requireNotNull(plans.getPlan(plan.id)).status)
        assertEquals(
            "template",
            requireNotNull(
                database.activitySnapshotDao().getAggregate(plan.activitySnapshotId!!.value),
            ).toDomain().shortComment,
        )
    }

    @Test
    fun selectedPlanCompletionRespectsCreationBoundary() {
        template("chronology", TimeTrackingMode.STOPWATCH)
        val plans = planRepository()
        val writer = repository("chronology")
        val early =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("chronology"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(1_000),
            )
        val before = count("activity_executions")
        assertThrows(IllegalArgumentException::class.java) {
            writer.addManualTimedFromPlan(
                early.actionIdentity(),
                instant(100),
                instant(999),
                instant(1_200),
                ZoneOffset.UTC,
            )
        }
        assertEquals(before, count("activity_executions"))
        assertEquals(PlanEntryStatus.PLANNED, requireNotNull(plans.getPlan(early.id)).status)
        assertNull(database.activityTemplateDao().getUserState("chronology")?.lastUsedAtMs)
        val equal =
            writer.addManualTimedFromPlan(
                early.actionIdentity(),
                instant(100),
                instant(1_000),
                instant(1_200),
                ZoneOffset.UTC,
            )
        assertEquals(instant(1_000), requireNotNull(plans.getPlan(early.id)).fulfilledAt)
        assertEquals(instant(1_000), equal.completedAt)
        val later =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("chronology"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 21)),
                instant(1_000),
            )
        val after =
            writer.addManualTimedFromPlan(
                later.actionIdentity(),
                instant(1_001),
                instant(1_100),
                instant(1_200),
                ZoneOffset.UTC,
            )
        assertEquals(instant(1_100), requireNotNull(plans.getPlan(later.id)).fulfilledAt)
        assertEquals(instant(1_100), after.completedAt)
    }

    @Test
    fun selectedNoLivePlanRejectsCompletionBeforeCreationWithoutResidue() {
        template("chronology-no-live", TimeTrackingMode.NO_LIVE_TRACKING)
        val plan =
            planRepository().createActivityPlanFromTemplate(
                ActivityTemplateId("chronology-no-live"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(1_000),
            )
        val before = count("activity_executions")
        assertThrows(IllegalArgumentException::class.java) {
            repository("chronology-no-live").addManualNoLiveFromPlan(
                plan.actionIdentity(),
                instant(999),
                instant(1_200),
                ZoneOffset.UTC,
            )
        }
        assertEquals(before, count("activity_executions"))
        assertEquals(PlanEntryStatus.PLANNED, requireNotNull(planRepository().getPlan(plan.id)).status)
        assertNull(database.activityTemplateDao().getUserState("chronology-no-live")?.lastUsedAtMs)
    }

    @Test
    fun startOptionsHistoryRechecksOverlapAtWriteBoundary() {
        template("race-existing", TimeTrackingMode.STOPWATCH)
        template("race-target", TimeTrackingMode.STOPWATCH)
        val writer = repository("race")
        val target = ActivityEntrySource.Template(ActivityTemplateId("race-target"))
        assertFalse(writer.overlapsCompletedHistory(instant(100), instant(200)))
        writer.addManualTimed(
            ActivityEntrySource.Template(ActivityTemplateId("race-existing")),
            instant(150),
            instant(180),
            instant(300),
            ZoneOffset.UTC,
        )
        val before = count("activity_executions")
        val beforeSnapshots = count("activity_snapshots")
        assertThrows(PlanHistoricalOverlapException::class.java) {
            writer.addManualTimed(
                target,
                instant(100),
                instant(200),
                instant(400),
                ZoneOffset.UTC,
                overlapApproved = false,
            )
        }
        assertEquals(before, count("activity_executions"))
        assertEquals(beforeSnapshots, count("activity_snapshots"))
        assertNull(database.activityTemplateDao().getUserState("race-target")?.lastUsedAtMs)
        val committed =
            writer.addManualTimed(
                target,
                instant(100),
                instant(200),
                instant(400),
                ZoneOffset.UTC,
                overlapApproved = true,
            )
        assertEquals(before + 1, count("activity_executions"))
        assertEquals(committed.id, requireNotNull(writer.getHistory(committed.id)).execution.id)
    }

    @Test
    fun canonicalPlanReadersRejectFulfillmentTimestampMismatch() {
        template("timestamp-link", TimeTrackingMode.STOPWATCH)
        val plans = planRepository()
        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("timestamp-link"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(1_000),
            )
        val writer = repository("timestamp-link")
        val execution =
            writer.addManualTimedFromPlan(
                plan.actionIdentity(),
                instant(1_000),
                instant(1_100),
                instant(1_200),
                ZoneOffset.UTC,
            )
        assertEquals(execution.id, requireNotNull(plans.getPlan(plan.id)).fulfilledActivityExecutionId)
        assertEquals(
            plan.id,
            PlanReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getFocusedAction(plan.id)
                .identity.planEntryId,
        )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE plan_entries SET fulfilled_at_ms = 1150000 WHERE id = ?",
            arrayOf(plan.id.value),
        )
        assertThrows(IllegalArgumentException::class.java) { plans.getPlan(plan.id) }
        assertThrows(IllegalArgumentException::class.java) {
            PlanReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC }).getFocusedAction(plan.id)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getDaily(DailyQuery(LocalDate.of(2026, 8, 20), instant(1_200), 10))
        }
    }

    @Test
    fun selectedPlanFailedValueWriteDoesNotFulfillOrLeaveExecution() {
        template("invalid-value-plan", TimeTrackingMode.STOPWATCH, fields = true)
        val plan =
            planRepository().createActivityPlanFromTemplate(
                ActivityTemplateId("invalid-value-plan"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(100),
            )
        val foreignField = ActivitySnapshotFieldId("foreign-snapshot-field")
        val before = count("activity_executions")
        assertThrows(IllegalArgumentException::class.java) {
            repository("invalid-value-plan").addManualTimedFromPlan(
                plan.actionIdentity(),
                instant(100),
                instant(200),
                instant(1_200),
                ZoneOffset.UTC,
                listOf(ActivityExecutionValueOverride(foreignField, NumberExecutionValue(foreignField, 0))),
            )
        }
        assertEquals(before, count("activity_executions"))
        assertEquals(PlanEntryStatus.PLANNED, requireNotNull(planRepository().getPlan(plan.id)).status)
        assertNull(database.activityTemplateDao().getUserState("invalid-value-plan")?.lastUsedAtMs)
    }

    @Test
    fun selectedPlanHistoricalWriterRequiresApprovalForCurrentDatabaseOverlap() {
        template("overlap-existing", TimeTrackingMode.STOPWATCH)
        template("overlap-plan", TimeTrackingMode.STOPWATCH)
        val writer = repository("overlap")
        writer.addManualTimed(
            ActivityEntrySource.Template(ActivityTemplateId("overlap-existing")),
            instant(100),
            instant(200),
            instant(500),
            ZoneOffset.UTC,
        )
        val plan =
            planRepository().createActivityPlanFromTemplate(
                ActivityTemplateId("overlap-plan"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(100),
            )
        val before = count("activity_executions")
        assertThrows(PlanHistoricalOverlapException::class.java) {
            writer.addManualTimedFromPlan(
                plan.actionIdentity(),
                instant(150),
                instant(250),
                instant(1_200),
                ZoneOffset.UTC,
            )
        }
        assertEquals(before, count("activity_executions"))
        assertEquals(PlanEntryStatus.PLANNED, requireNotNull(planRepository().getPlan(plan.id)).status)
        assertNull(database.activityTemplateDao().getUserState("overlap-plan")?.lastUsedAtMs)
        val accepted =
            writer.addManualTimedFromPlan(
                plan.actionIdentity(),
                instant(150),
                instant(250),
                instant(1_200),
                ZoneOffset.UTC,
                overlapApproved = true,
            )
        assertEquals(plan.id, accepted.planEntryId)
        assertEquals(PlanEntryStatus.FULFILLED, requireNotNull(planRepository().getPlan(plan.id)).status)
    }

    @Test
    fun selectedPlanHistoricalCompletionKeepsEventAndMutationTimesDistinct() {
        template("selected-plan", TimeTrackingMode.STOPWATCH)
        val plan =
            planRepository().createActivityPlanFromTemplate(
                ActivityTemplateId("selected-plan"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(100),
            )
        val execution =
            repository("selected-plan").addManualTimedFromPlan(
                plan.actionIdentity(),
                instant(100),
                instant(200),
                instant(1_200),
                ZoneOffset.UTC,
            )
        val fulfilled = requireNotNull(database.planEntryDao().getById(plan.id.value)).toDomain()
        assertEquals(plan.id, execution.planEntryId)
        assertEquals(plan.activitySnapshotId, execution.snapshotId)
        assertEquals(execution.id, fulfilled.fulfilledActivityExecutionId)
        assertEquals(instant(200), fulfilled.fulfilledAt)
        assertEquals(instant(1_200), fulfilled.updatedAt)
        assertEquals(plan.target, fulfilled.target)
        assertEquals(1_200_000L, database.activityTemplateDao().getUserState("selected-plan")?.lastUsedAtMs)
    }

    @Test
    fun selectedPlanManualWriterRejectsRescheduledIdentityWithoutResidue() {
        template("stale-plan", TimeTrackingMode.STOPWATCH)
        val plans = planRepository()
        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("stale-plan"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(1_000),
            )
        val expected = plan.actionIdentity()
        plans.reschedulePlanEntry(
            expected,
            PlanSchedule.FloatingDay(LocalDate.of(2026, 8, 21)),
            instant(1_100),
        )
        val before = count("activity_executions")
        assertThrows(StalePlanActionException::class.java) {
            repository("stale-plan").addManualTimedFromPlan(
                expected,
                instant(100),
                instant(200),
                instant(1_200),
                ZoneOffset.UTC,
            )
        }
        assertEquals(before, count("activity_executions"))
        assertEquals(
            PlanEntryStatus.PLANNED,
            requireNotNull(database.planEntryDao().getById(plan.id.value)).toDomain().status,
        )
        assertNull(database.activityTemplateDao().getUserState("stale-plan")?.lastUsedAtMs)
    }

    @Test
    fun selectedPlanManualWriterRejectsSnapshotReplacementAndCancellationWithoutResidue() {
        template("changed-plan", TimeTrackingMode.STOPWATCH)
        val plans = planRepository()
        val changed =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("changed-plan"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(1_000),
            )
        val cancelled =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("changed-plan"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 21)),
                instant(1_000),
            )
        val changedIdentity = changed.actionIdentity()
        val cancelledIdentity = cancelled.actionIdentity()
        plans.updatePlanFromTemplate(changedIdentity, instant(1_100))
        plans.cancelPlan(cancelledIdentity, instant(1_100))
        val before = count("activity_executions")
        val writer = repository("changed-plan")
        for (identity in listOf(changedIdentity, cancelledIdentity)) {
            assertThrows(StalePlanActionException::class.java) {
                writer.addManualTimedFromPlan(
                    identity,
                    instant(100),
                    instant(200),
                    instant(1_200),
                    ZoneOffset.UTC,
                )
            }
        }
        assertEquals(before, count("activity_executions"))
        assertNull(database.activityTemplateDao().getUserState("changed-plan")?.lastUsedAtMs)
        assertEquals(PlanEntryStatus.PLANNED, requireNotNull(plans.getPlan(changed.id)).status)
        assertEquals(PlanEntryStatus.CANCELLED, requireNotNull(plans.getPlan(cancelled.id)).status)
    }

    @Test
    fun archivedPlanSourceDoesNotInvalidateFrozenTimeEntry() {
        template("plan-archived", TimeTrackingMode.STOPWATCH)
        val plan =
            planRepository().createActivityPlanFromTemplate(
                ActivityTemplateId("plan-archived"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(100),
            )
        val identity = plan.actionIdentity()
        database.activityTemplateDao().archive("plan-archived", 1_100_000)
        val execution =
            repository("plan-archived").addManualTimedFromPlan(
                identity,
                instant(100),
                instant(200),
                instant(1_200),
                ZoneOffset.UTC,
            )
        assertEquals(plan.activitySnapshotId, execution.snapshotId)
        assertEquals(plan.id, execution.planEntryId)
        assertEquals(1_200_000L, database.activityTemplateDao().getUserState("plan-archived")?.lastUsedAtMs)
    }

    @Test
    fun selectedPlanBackdatedLiveUsesFrozenSnapshotAndNormalCompletionFulfillsIt() {
        template("plan-live", TimeTrackingMode.STOPWATCH)
        val plan =
            planRepository().createActivityPlanFromTemplate(
                ActivityTemplateId("plan-live"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(1_000),
            )
        val execution =
            repository("plan-live").startLiveFromPlan(
                plan.actionIdentity(),
                instant(100),
                instant(1_200),
                ZoneOffset.UTC,
            )
        val live = liveRepository("reload-live")
        assertEquals(instant(100), execution.startedAt)
        assertEquals(plan.id, execution.planEntryId)
        assertEquals(plan.activitySnapshotId, execution.snapshotId)
        assertEquals(execution.id, live.getActiveSession()?.activityExecutionId)
        assertTrue(
            PlanReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getFocusedAction(plan.id)
                .engaged,
        )
        assertEquals(
            PlanEntryStatus.PLANNED,
            requireNotNull(database.planEntryDao().getById(plan.id.value)).toDomain().status,
        )
        val daily =
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getDaily(DailyQuery(execution.primaryLocalDate, instant(1_200), 10))
        assertEquals(execution.id, (daily.active as DailyActive.Activity).runtime.execution.id)
        live.completeActiveActivity(instant(1_300))
        val fulfilled = requireNotNull(database.planEntryDao().getById(plan.id.value)).toDomain()
        assertEquals(PlanEntryStatus.FULFILLED, fulfilled.status)
        assertEquals(execution.id, fulfilled.fulfilledActivityExecutionId)
        assertEquals(instant(1_300), fulfilled.fulfilledAt)
    }

    @Test
    fun selectedPlanFinishDeadlineRejectsAtAndAfterBoundaryWithoutResidue() {
        template("plan-finish", TimeTrackingMode.TIMER, 600_000, "FINISH")
        template("plan-overtime", TimeTrackingMode.TIMER, 600_000, "OVERTIME")
        val plans = planRepository()
        val finish =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("plan-finish"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(100),
            )
        val overtime =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("plan-overtime"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 21)),
                instant(100),
            )
        val starts = mutableListOf<CommittedLiveTimerStart>()
        val writer = repository("plan-timers", onTimerStarted = starts::add)
        val before = count("activity_executions")
        for (commandAt in listOf(instant(1_600), instant(1_601))) {
            assertThrows(ExpiredFinishTimerStartException::class.java) {
                writer.startLiveFromPlan(finish.actionIdentity(), instant(1_000), commandAt, ZoneOffset.UTC)
            }
            assertEquals(before, count("activity_executions"))
            assertNull(liveRepository("inspect-timer").getActiveSession())
            assertNull(database.activityTemplateDao().getUserState("plan-finish")?.lastUsedAtMs)
        }
        assertTrue(starts.isEmpty())
        val nonExpired =
            writer.startLiveFromPlan(
                finish.actionIdentity(),
                instant(1_000),
                instant(1_599),
                ZoneOffset.UTC,
            )
        val live = liveRepository("timer-deadline")
        assertEquals(
            instant(1_600),
            NextRuntimeDeadlineResolver.resolve(requireNotNull(live.getActiveRuntime()))?.at,
        )
        assertEquals(finish.id, nonExpired.planEntryId)
        live.completeActiveActivity(instant(1_599))
        val execution =
            writer.startLiveFromPlan(
                overtime.actionIdentity(),
                instant(100),
                instant(1_700),
                ZoneOffset.UTC,
            )
        assertEquals(instant(100), execution.startedAt)
        assertEquals(overtime.id, execution.planEntryId)
        val historyPlan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("plan-finish"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 22)),
                instant(100),
            )
        val history =
            writer.addManualTimedFromPlan(
                historyPlan.actionIdentity(),
                instant(100),
                instant(940),
                instant(1_700),
                ZoneOffset.UTC,
            )
        assertEquals(Duration.ofSeconds(840), history.activeDuration)
        assertEquals(execution.id, live.getActiveSession()?.activityExecutionId)
        assertEquals(listOf(nonExpired.id, execution.id), starts.map { it.activityExecutionId })
    }

    @Test
    fun firstStandaloneTimerEvidenceWaitsForTheOuterLibraryMetadataCommit() {
        template("timer", TimeTrackingMode.TIMER, 600_000)
        val starts = mutableListOf<CommittedLiveTimerStart>()
        val writer =
            repository("outer-commit", onTimerStarted = {
                starts.add(it)
                assertFalse(database.inTransaction())
                error("Advisory observer failure after committing")
            })
        val source = ActivityEntrySource.Template(ActivityTemplateId("timer"))
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_timer_recent BEFORE UPDATE ON activity_template_user_state " +
                "BEGIN SELECT RAISE(ABORT, 'induced Recent failure'); END",
        )
        assertThrows(RuntimeException::class.java) {
            writer.startLive(source, instant(0), instant(10), ZoneOffset.UTC)
        }
        assertTrue(starts.isEmpty())
        assertEquals(0, count("activity_executions"))
        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_timer_recent")

        val accepted = writer.startLive(source, instant(0), instant(10), ZoneOffset.UTC)
        val live = liveRepository("outer-commit-reader")
        val active = requireNotNull(live.getActiveRuntime())
        assertEquals(listOf(CommittedLiveTimerStart(accepted.id)), starts)
        assertEquals(accepted.id, active.session.activityExecutionId)
        assertEquals(instant(0), accepted.startedAt)
        assertEquals(instant(600), NextRuntimeDeadlineResolver.resolve(active)?.at)
    }

    @Test
    fun selectedPlanHistoricalNoLiveDoesNotReplaceUnrelatedActiveSession() {
        template("plan-no-live", TimeTrackingMode.NO_LIVE_TRACKING)
        template("unrelated-live", TimeTrackingMode.STOPWATCH)
        val plan =
            planRepository().createActivityPlanFromTemplate(
                ActivityTemplateId("plan-no-live"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(100),
            )
        val writer = repository("plan-no-live")
        val unrelated =
            writer.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("unrelated-live")),
                instant(1_100),
                instant(1_200),
                ZoneOffset.UTC,
            )
        val sessionBefore = liveRepository("inspect-no-live").getActiveSession()
        val completed =
            writer.addManualNoLiveFromPlan(
                plan.actionIdentity(),
                instant(200),
                instant(1_300),
                ZoneOffset.UTC,
            )
        assertNull(completed.startedAt)
        assertNull(completed.activeDuration)
        assertEquals(plan.id, completed.planEntryId)
        assertEquals(instant(200), completed.completedAt)
        assertEquals(sessionBefore, liveRepository("inspect-no-live").getActiveSession())
        assertEquals(unrelated.id, sessionBefore?.activityExecutionId)
        val fulfilled = requireNotNull(database.planEntryDao().getById(plan.id.value)).toDomain()
        assertEquals(completed.id, fulfilled.fulfilledActivityExecutionId)
        assertEquals(instant(200), fulfilled.fulfilledAt)
        assertEquals(instant(1_300), fulfilled.updatedAt)
        val series =
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(requireNotNull(completed.statisticsSeriesId), StatisticsPeriod.AllTime)
        assertEquals(1L, series.executionCount)
        assertEquals(0L, series.durations.sampleCount)
        val detail = requireNotNull(HistoryReadRepository(database).getActivityDetail(completed.id))
        assertNull(detail.root.activeDuration)
        assertEquals(completed.id, detail.root.executionId)
    }

    @Test
    fun backdatedTemplateStartUsesCanonicalLiveSlotRecentAndRollsBackSecondSnapshot() {
        template("stopwatch", TimeTrackingMode.STOPWATCH)
        val repository = repository("backdated")
        val execution =
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("stopwatch")),
                instant(0),
                instant(1_200),
                ZoneId.of("Europe/Moscow"),
            )

        assertEquals(ActivityExecutionStatus.RUNNING, execution.status)
        assertEquals(instant(0), execution.startedAt)
        assertEquals(instant(1_200), execution.createdAt)
        assertEquals("1970-01-01", execution.primaryLocalDate.toString())
        assertEquals(execution.id, database.activeSessionDao().get()?.activityExecutionId)
        assertEquals(1_200_000L, database.activityTemplateDao().getUserState("stopwatch")?.lastUsedAtMs)
        val reloadedRuntime = liveRepository("reload-backdated").getActiveRuntime() as ActiveActivityRuntime
        assertEquals(instant(0), reloadedRuntime.execution.startedAt)
        assertEquals(execution.id, reloadedRuntime.execution.id)
        val daily =
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneId.of("Europe/Moscow") })
                .getDaily(DailyQuery(execution.primaryLocalDate, instant(1_200), 10))
        assertEquals(instant(0), (daily.active as DailyActive.Activity).runtime.execution.startedAt)

        val snapshotCount = count("activity_snapshots")
        assertThrows(IllegalArgumentException::class.java) {
            repository.startLive(
                ActivityEntrySource.OneOff(oneOff(TimeTrackingMode.STOPWATCH)),
                instant(1),
                instant(2),
                ZoneOffset.UTC,
            )
        }
        assertEquals(snapshotCount, count("activity_snapshots"))
        assertEquals(1, count("activity_executions"))
    }

    @Test
    fun recentUsesCommandTimeAndCannotRewindForDirectOrPlanTemplateUse() {
        template("manual-recent", TimeTrackingMode.STOPWATCH)
        template("monotonic-recent", TimeTrackingMode.STOPWATCH)
        template("plan-recent", TimeTrackingMode.STOPWATCH)
        template("plan-rewind", TimeTrackingMode.STOPWATCH)
        database.libraryDao().touchActivity("manual-recent", 2_000_000)
        database.libraryDao().touchActivity("monotonic-recent", 5_000_000)
        database.libraryDao().touchActivity("plan-recent", 2_000_000)
        database.libraryDao().touchActivity("plan-rewind", 5_000_000)
        val repository = repository("recent")
        val plans = planRepository()

        repository.addManualTimed(
            ActivityEntrySource.Template(ActivityTemplateId("manual-recent")),
            instant(100),
            instant(200),
            instant(3_000),
            ZoneOffset.UTC,
        )
        assertEquals(3_000_000L, database.activityTemplateDao().getUserState("manual-recent")?.lastUsedAtMs)

        repository.addManualTimed(
            ActivityEntrySource.Template(ActivityTemplateId("monotonic-recent")),
            instant(100),
            instant(200),
            instant(4_000),
            ZoneOffset.UTC,
        )
        assertEquals(5_000_000L, database.activityTemplateDao().getUserState("monotonic-recent")?.lastUsedAtMs)

        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("plan-recent"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(50),
            )
        repository.addManualTimed(
            ActivityEntrySource.Plan(plan.id),
            instant(100),
            instant(200),
            instant(3_000),
            ZoneOffset.UTC,
        )
        assertEquals(3_000_000L, database.activityTemplateDao().getUserState("plan-recent")?.lastUsedAtMs)

        val rewindPlan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("plan-rewind"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 21)),
                instant(50),
            )
        repository.addManualTimed(
            ActivityEntrySource.Plan(rewindPlan.id),
            instant(100),
            instant(200),
            instant(4_000),
            ZoneOffset.UTC,
        )
        assertEquals(5_000_000L, database.activityTemplateDao().getUserState("plan-rewind")?.lastUsedAtMs)
    }

    @Test
    fun expiredFinishIsSurfacedWithoutResidueWhileOvertimeRemainsLive() {
        template("finish", TimeTrackingMode.TIMER, 600_000, "FINISH")
        template("overtime", TimeTrackingMode.TIMER, 600_000, "OVERTIME")
        val repository = repository("timer")

        assertThrows(ExpiredFinishTimerStartException::class.java) {
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("finish")),
                instant(0),
                instant(900),
                ZoneOffset.UTC,
            )
        }
        assertEquals(0, count("activity_snapshots"))
        assertEquals(0, count("activity_executions"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("finish")?.lastUsedAtMs)

        val overtime =
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("overtime")),
                instant(0),
                instant(900),
                ZoneOffset.UTC,
            )
        assertEquals(ActivityExecutionStatus.RUNNING, overtime.status)
        assertEquals(ActivityExecutionStatus.RUNNING, repository.getHistory(overtime.id)?.execution?.status)
    }

    @Test
    fun finishDeadlineExactlyAtCommandIsRejectedWithoutDurableResidue() {
        template("finish-exact", TimeTrackingMode.TIMER, 600_000, "FINISH")
        val repository = repository("finish-exact")

        assertThrows(ExpiredFinishTimerStartException::class.java) {
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("finish-exact")),
                instant(0),
                instant(600),
                ZoneOffset.UTC,
            )
        }
        assertEquals(0, count("activity_snapshots"))
        assertEquals(0, count("activity_executions"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("finish-exact")?.lastUsedAtMs)
    }

    @Test
    fun finishDeadlineAfterCommandAllowsBackdatedLiveStart() {
        template("finish-valid", TimeTrackingMode.TIMER, 600_000, "FINISH")
        val repository = repository("finish-valid")

        val execution =
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("finish-valid")),
                instant(0),
                instant(599),
                ZoneOffset.UTC,
            )
        assertEquals(instant(0), execution.startedAt)
        assertEquals(ActivityExecutionStatus.RUNNING, execution.status)
        assertEquals(execution.id, database.activeSessionDao().get()?.activityExecutionId)
        assertEquals(
            instant(599).toEpochMilli(),
            database.activityTemplateDao().getUserState("finish-valid")?.lastUsedAtMs,
        )
    }

    @Test
    fun backdatedFinishReconcilesAtPersistedStartPlusTargetRatherThanCommandPlusTarget() {
        template("finish-runtime", TimeTrackingMode.TIMER, 600_000, "FINISH")
        val repository = repository("finish-runtime")
        val startedAt = instant(0)
        val commandAt = instant(300)
        val historicalDeadline = instant(600)
        val commandAnchoredDeadline = instant(900)
        val execution =
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("finish-runtime")),
                startedAt,
                commandAt,
                ZoneOffset.UTC,
            )

        val reloaded = liveRepository("finish-runtime-reload")
        val runtime = reloaded.getActiveRuntime() as ActiveActivityRuntime
        assertEquals(startedAt, runtime.execution.startedAt)
        assertEquals(historicalDeadline, NextRuntimeDeadlineResolver.resolve(runtime)?.at)
        assertEquals(execution.id, reloaded.getActiveSession()?.activityExecutionId)
        assertEquals(
            emptyList<com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback>(),
            reloaded.reconcileActiveSession(historicalDeadline.minusMillis(1)).appliedEvents,
        )
        val reached = reloaded.reconcileActiveSession(historicalDeadline)
        assertEquals(
            historicalDeadline,
            reached.appliedEvents
                .single()
                .deadline.at,
        )
        assertNull(reloaded.getActiveSession())
        assertEquals(historicalDeadline, repository.getHistory(execution.id)?.execution?.completedAt)
        assertTrue(historicalDeadline < commandAnchoredDeadline)
    }

    @Test
    fun manualHistoryPreservesDefaultsMissingZeroOverlapNoLiveAndStatistics() {
        template("timer", TimeTrackingMode.TIMER, 600_000, fields = true)
        template("live", TimeTrackingMode.STOPWATCH)
        template("no-live", TimeTrackingMode.NO_LIVE_TRACKING, fields = true)
        val repository = repository("manual")
        val timer =
            repository.addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("timer")),
                instant(0),
                instant(840),
                instant(900),
                ZoneId.of("Europe/Berlin"),
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(
                            com.alexandr5476.lifetracing.domain
                                .ActivityTemplateFieldId("timer-number"),
                        ),
                        ActivityEntryValue.Number(0),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(
                            com.alexandr5476.lifetracing.domain
                                .ActivityTemplateFieldId("timer-text"),
                        ),
                        ActivityEntryValue.Missing,
                    ),
                ),
            )

        assertEquals(Duration.ofMinutes(14), timer.activeDuration)
        assertEquals(Duration.ofMinutes(10), repository.getHistory(timer.id)?.snapshot?.timerTarget)
        assertNull(database.activeSessionDao().get())
        assertTrue(timer.values.any { it is NumberExecutionValue && it.scaledValue == 0L })
        assertFalse(timer.values.any { it is TextExecutionValue })
        assertTrue(repository.overlapsCompletedHistory(instant(840), instant(850)))
        assertFalse(repository.overlapsCompletedHistory(instant(841), instant(850)))
        assertEquals(
            Duration.ofMinutes(14),
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("timer-series"), StatisticsPeriod.AllTime)
                .durations.total,
        )

        val active =
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("live")),
                instant(1_000),
                instant(1_000),
                ZoneOffset.UTC,
            )
        val noLive =
            repository.addManualNoLive(
                ActivityEntrySource.Template(ActivityTemplateId("no-live")),
                instant(500),
                instant(1_000),
                ZoneId.of("America/New_York"),
            )
        assertNull(noLive.startedAt)
        assertNull(noLive.activeDuration)
        assertEquals(active.id, database.activeSessionDao().get()?.activityExecutionId)
        assertEquals(1_000_000L, database.activityTemplateDao().getUserState("no-live")?.lastUsedAtMs)
    }

    @Test
    fun manualTimedExpectedRevisionIsAtomicAndMatchedRevisionIsFrozen() {
        template("reviewed", TimeTrackingMode.STOPWATCH, fields = true)
        template("unrelated-live", TimeTrackingMode.STOPWATCH)
        val repository = repository("manual-revision")
        val unrelated =
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("unrelated-live")),
                instant(1_000),
                instant(1_000),
                ZoneOffset.UTC,
            )
        val current = requireNotNull(database.activityTemplateDao().getById("reviewed"))
        database.activityTemplateDao().updateTemplate(
            current.copy(name = "changed", revision = 2, updatedAtMs = 2_000),
        )
        val snapshots = count("activity_snapshots")
        val executions = count("activity_executions")
        val values = count("activity_execution_field_values")
        val statistics =
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("reviewed-series"), StatisticsPeriod.AllTime)

        assertThrows(StaleLauncherTargetException::class.java) {
            repository.addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("reviewed")),
                instant(100),
                instant(200),
                instant(3_000),
                ZoneOffset.UTC,
                expectedTemplateRevision = 1,
            )
        }

        assertEquals(snapshots, count("activity_snapshots"))
        assertEquals(executions, count("activity_executions"))
        assertEquals(values, count("activity_execution_field_values"))
        assertNull(database.activityTemplateDao().getUserState("reviewed")?.lastUsedAtMs)
        assertEquals(2L, database.activityTemplateDao().getById("reviewed")?.revision)
        assertEquals(
            statistics,
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("reviewed-series"), StatisticsPeriod.AllTime),
        )
        assertEquals(unrelated.id, database.activeSessionDao().get()?.activityExecutionId)

        val matched =
            repository.addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("reviewed")),
                instant(100),
                instant(200),
                instant(3_001),
                ZoneOffset.UTC,
                expectedTemplateRevision = 2,
            )
        assertEquals(2L, repository.getHistory(matched.id)?.snapshot?.sourceRevision)
        assertEquals(unrelated.id, database.activeSessionDao().get()?.activityExecutionId)
    }

    @Test
    fun liveTemplateMissingOrArchivedAfterReviewIsStaleWithoutResidue() {
        template("archived-live", TimeTrackingMode.STOPWATCH, fields = true)
        database.activityTemplateDao().archive("archived-live", 2_000)
        val repository = repository("stale-live")
        listOf("archived-live", "missing-live").forEach { id ->
            assertThrows(StaleLauncherTargetException::class.java) {
                repository.startLive(
                    ActivityEntrySource.Template(ActivityTemplateId(id)),
                    instant(100),
                    instant(3_000),
                    ZoneOffset.UTC,
                    expectedTemplateRevision = 1,
                )
            }
        }
        assertEquals(0, count("activity_snapshots"))
        assertEquals(0, count("activity_executions"))
        assertEquals(0, count("activity_execution_field_values"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("archived-live")?.lastUsedAtMs)
    }

    @Test
    fun manualNoLiveMissingArchivedAndStaleSourcesLeaveNoResidue() {
        template("reviewed-no-live", TimeTrackingMode.NO_LIVE_TRACKING, fields = true)
        template("archived-manual", TimeTrackingMode.NO_LIVE_TRACKING)
        val repository = repository("manual-no-live-revision")
        val reviewed = requireNotNull(database.activityTemplateDao().getById("reviewed-no-live"))
        database.activityTemplateDao().updateTemplate(
            reviewed.copy(name = "changed", revision = 2, updatedAtMs = 2_000),
        )
        database.activityTemplateDao().archive("archived-manual", 2_000)
        val snapshots = count("activity_snapshots")
        val executions = count("activity_executions")
        val values = count("activity_execution_field_values")

        listOf("reviewed-no-live", "archived-manual", "missing-manual").forEach { id ->
            assertThrows(StaleLauncherTargetException::class.java) {
                repository.addManualNoLive(
                    ActivityEntrySource.Template(ActivityTemplateId(id)),
                    instant(200),
                    instant(3_000),
                    ZoneOffset.UTC,
                    expectedTemplateRevision = 1,
                )
            }
        }

        assertEquals(snapshots, count("activity_snapshots"))
        assertEquals(executions, count("activity_executions"))
        assertEquals(values, count("activity_execution_field_values"))
        assertNull(database.activityTemplateDao().getUserState("reviewed-no-live")?.lastUsedAtMs)
        assertNull(database.activityTemplateDao().getUserState("archived-manual")?.lastUsedAtMs)
        assertNull(database.activeSessionDao().get())
    }

    @Test
    fun manualTemplateCreationReloadsThroughCanonicalHistoryDailyStatisticsRecentAndPlanIsolation() {
        template("projected", TimeTrackingMode.STOPWATCH, fields = true)
        val plans = planRepository()
        val matchingPlan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("projected"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 21)),
                Instant.parse("2026-08-19T00:00:00Z"),
            )
        val templateBefore = requireNotNull(database.activityTemplateDao().getById("projected"))
        val repository = repository("manual-projection")
        val zone = ZoneId.of("Europe/Moscow")
        val start = Instant.parse("2026-08-20T20:50:00Z")
        val end = Instant.parse("2026-08-20T21:30:00Z")
        val commandAt = Instant.parse("2026-08-22T00:00:00Z")

        val execution =
            repository.addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("projected")),
                start,
                end,
                commandAt,
                zone,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("projected-number")),
                        ActivityEntryValue.Number(0),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("projected-category")),
                        ActivityEntryValue.Category(
                            ActivityEntryOptionReference.Template(CategoryOptionId("projected-option-b")),
                        ),
                    ),
                ),
                expectedTemplateRevision = 1,
            )

        assertEquals(ActivityExecutionStatus.COMPLETED, execution.status)
        assertEquals(
            com.alexandr5476.lifetracing.domain.ActivityCompletionReason.MANUAL_HISTORY_ENTRY,
            execution.completionReason,
        )
        assertEquals(zone, execution.originalZoneId)
        assertEquals(LocalDate.of(2026, 8, 20), execution.primaryLocalDate)
        assertNull(execution.planEntryId)
        val history = HistoryReadRepository(database)
        val detail = requireNotNull(history.getActivityDetail(execution.id))
        assertEquals(Duration.ofMinutes(40), detail.root.activeDuration)
        val frozen = requireNotNull(repository.getHistory(execution.id)).snapshot
        assertEquals(1, frozen.fields.count { it.sourceFieldId == ActivityTemplateFieldId("projected-number") })
        assertTrue(
            frozen.fields
                .flatMap { it.categoryOptions }
                .any { it.sourceOptionId == CategoryOptionId("projected-option-b") },
        )
        assertEquals(
            listOf(execution.id),
            history
                .getCompletedRoots(
                    CompletedHistoryQuery(
                        HistoryDateRange(execution.primaryLocalDate, execution.primaryLocalDate),
                        10,
                    ),
                ).map { (it as com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot).executionId },
        )
        val daily =
            DailyReadRepository(database, CurrentZoneIdProvider { zone })
                .getDaily(DailyQuery(execution.primaryLocalDate, commandAt, 10))
        assertTrue(
            daily.completedHistory.any {
                it is com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot &&
                    it.executionId == execution.id
            },
        )
        assertEquals(
            1,
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("projected-series"), StatisticsPeriod.AllTime)
                .executionCount,
        )
        assertEquals(
            Duration.ofMinutes(40),
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("projected-series"), StatisticsPeriod.AllTime)
                .durations.total,
        )
        assertEquals(commandAt.toEpochMilli(), database.activityTemplateDao().getUserState("projected")?.lastUsedAtMs)
        val templateAfter = requireNotNull(database.activityTemplateDao().getById("projected"))
        assertEquals(templateBefore.revision, templateAfter.revision)
        assertEquals(templateBefore.statisticsSeriesId, templateAfter.statisticsSeriesId)
        assertEquals(matchingPlan, plans.getPlan(matchingPlan.id))
    }

    @Test
    fun manualNoLiveReloadsThroughHistoryDailyAndStatisticsWithoutFabricatedDuration() {
        template("projected-no-live", TimeTrackingMode.NO_LIVE_TRACKING, fields = true)
        val repository = repository("manual-no-live-projection")
        val zone = ZoneId.of("Europe/Moscow")
        val completedAt = Instant.parse("2026-08-21T12:00:00Z")
        val commandAt = Instant.parse("2026-08-22T00:00:00Z")
        val execution =
            repository.addManualNoLive(
                ActivityEntrySource.Template(ActivityTemplateId("projected-no-live")),
                completedAt,
                commandAt,
                zone,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("projected-no-live-number")),
                        ActivityEntryValue.Number(0),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("projected-no-live-category")),
                        ActivityEntryValue.Category(
                            ActivityEntryOptionReference.Template(CategoryOptionId("projected-no-live-option-b")),
                        ),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("projected-no-live-text")),
                        ActivityEntryValue.Text(""),
                    ),
                ),
                expectedTemplateRevision = 1,
            )

        assertNull(execution.startedAt)
        assertNull(execution.activeDuration)
        val history = HistoryReadRepository(database)
        val detail = requireNotNull(history.getActivityDetail(execution.id))
        assertNull(detail.root.activeDuration)
        assertEquals(ActivityHistoryActualValue.Number(0), detail.fields[0].actualValue)
        assertEquals("B", (detail.fields[2].actualValue as ActivityHistoryActualValue.Category).label)
        assertEquals(ActivityHistoryActualValue.Text(""), detail.fields[1].actualValue)
        assertEquals(
            listOf(execution.id),
            history
                .getCompletedRoots(
                    CompletedHistoryQuery(
                        HistoryDateRange(execution.primaryLocalDate, execution.primaryLocalDate),
                        10,
                    ),
                ).map { (it as com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot).executionId },
        )
        assertTrue(
            DailyReadRepository(database, CurrentZoneIdProvider { zone })
                .getDaily(DailyQuery(execution.primaryLocalDate, commandAt, 10))
                .completedHistory
                .any {
                    it is com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot &&
                        it.executionId == execution.id
                },
        )
        val statistics = StatisticsRepository(database) { StatisticsSeriesId("unused") }
        val series = statistics.activitySeries(StatisticsSeriesId("projected-no-live-series"), StatisticsPeriod.AllTime)
        assertEquals(1L, series.executionCount)
        assertEquals(0L, series.durations.sampleCount)
        assertEquals(Duration.ZERO, series.durations.total)
        val number =
            statistics.numberFieldStatistics(
                StatisticsSeriesId("projected-no-live-series"),
                StatisticsFieldId.Activity(ActivityTemplateFieldId("projected-no-live-number")),
                StatisticsPeriod.AllTime,
            )
        assertEquals(1L, number.recordedCount)
        assertEquals(BigInteger.ZERO, number.values.totalScaled)
        val category =
            statistics.categoryFieldStatistics(
                StatisticsSeriesId("projected-no-live-series"),
                StatisticsFieldId.Activity(ActivityTemplateFieldId("projected-no-live-category")),
                StatisticsPeriod.AllTime,
            )
        val selectedCategory =
            category.values.single {
                it.id == StatisticsCategoryOptionId.ActivitySource(CategoryOptionId("projected-no-live-option-b"))
            }
        assertEquals("B", selectedCategory.displayLabel)
        assertEquals(1L, selectedCategory.count)
        assertEquals(
            StatisticsCategoryOptionId.ActivitySource(CategoryOptionId("projected-no-live-option-b")),
            selectedCategory.id,
        )
    }

    @Test
    fun manualHistoryLeavesNoActivityRunningSequenceAndPausedSequenceRuntimeExactlyUnchanged() {
        template("matrix-manual", TimeTrackingMode.NO_LIVE_TRACKING)
        val fixtures = LiveRuntimeTestFixtures(database)
        fixtures.seedSeries()
        fixtures.activity("matrix-stopwatch", "STOPWATCH")
        fixtures.sequence("matrix-sequence", listOf("matrix-stopwatch"))
        val live = liveRepository("matrix")
        val repository = repository("matrix-manual")

        fun writeAndAssertUnchanged(commandAtSeconds: Long) {
            val session = live.getActiveSession()
            val runtime = live.getActiveRuntime()
            repository.addManualNoLive(
                ActivityEntrySource.Template(ActivityTemplateId("matrix-manual")),
                instant(10),
                instant(commandAtSeconds),
                ZoneOffset.UTC,
                expectedTemplateRevision = 1,
            )
            assertEquals(session, live.getActiveSession())
            assertEquals(runtime, live.getActiveRuntime())
        }

        writeAndAssertUnchanged(20)

        live.startStandaloneTimedActivityFromSnapshot(
            ActivitySnapshotId("matrix-stopwatch"),
            instant(100),
            instant(100),
            ZoneOffset.UTC,
        )
        writeAndAssertUnchanged(120)
        live.completeActiveActivity(instant(200))

        val sequence =
            live.startSequenceFromSnapshot(
                SequenceSnapshotId("matrix-sequence"),
                instant(300),
                instant(300),
                ZoneOffset.UTC,
            )
        writeAndAssertUnchanged(320)

        live.pauseActiveSequence(sequence.execution.id, instant(330))
        writeAndAssertUnchanged(340)
    }

    @Test
    fun crossMidnightOverlapAndNoLivePlanUseHistoricalEventFacts() {
        template("cross", TimeTrackingMode.STOPWATCH)
        template("cross-no-live", TimeTrackingMode.NO_LIVE_TRACKING, fields = true)
        val repository = repository("cross")
        val zone = ZoneId.of("Europe/Moscow")
        val start = Instant.parse("2026-08-20T20:50:00Z")
        val end = Instant.parse("2026-08-20T21:30:00Z")
        val timed =
            repository.addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("cross")),
                start,
                end,
                Instant.parse("2026-08-22T00:00:00Z"),
                zone,
            )
        assertEquals(Duration.ofMinutes(40), timed.activeDuration)
        assertEquals(LocalDate.of(2026, 8, 20), timed.primaryLocalDate)
        assertTrue(repository.overlapsCompletedHistory(start.plusSeconds(60), end.minusSeconds(60)))
        assertFalse(repository.overlapsCompletedHistory(end.plusSeconds(1), end.plusSeconds(2)))

        val plans = planRepository()
        val noLivePlan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("cross-no-live"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 21)),
                Instant.parse("2026-08-19T00:00:00Z"),
            )
        val noLive =
            repository.addManualNoLive(
                ActivityEntrySource.Plan(noLivePlan.id),
                Instant.parse("2026-08-21T12:00:00Z"),
                Instant.parse("2026-08-22T00:00:00Z"),
                zone,
            )
        assertNull(noLive.startedAt)
        assertNull(noLive.activeDuration)
        assertEquals(LocalDate.of(2026, 8, 21), noLive.primaryLocalDate)
        assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(noLivePlan.id)?.status)
        assertEquals(
            Instant.parse("2026-08-22T00:00:00Z").toEpochMilli(),
            database.activityTemplateDao().getUserState("cross-no-live")?.lastUsedAtMs,
        )

        repository.softDeleteHistory(timed.id, timed.updatedAt, Instant.parse("2026-08-23T00:00:00Z"))
        assertFalse(repository.overlapsCompletedHistory(start, end))

        val live =
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("cross")),
                Instant.parse("2026-08-23T01:00:00Z"),
                Instant.parse("2026-08-23T01:01:00Z"),
                zone,
            )
        assertThrows(IllegalArgumentException::class.java) {
            repository.softDeleteHistory(live.id, live.updatedAt, Instant.parse("2026-08-23T02:00:00Z"))
        }

        LiveRuntimeTestFixtures(database).apply {
            seedSeries()
            activity("stopwatch", "STOPWATCH")
            sequence("sequence", listOf("stopwatch"))
            sequenceExecution()
        }
        val childSnapshot = requireNotNull(database.activitySnapshotDao().getAggregate("stopwatch")).toDomain()
        val child =
            ActivityExecutionTransitions.complete(
                com.alexandr5476.lifetracing.domain
                    .ActivityExecutionFactory {
                        ActivityExecutionId("completed-sequence-child")
                    }.startSequenceChildTimed(
                        childSnapshot,
                        SequenceExecutionId("sequence-execution"),
                        SequenceOccurrenceId("sequence-execution-occurrence"),
                        start,
                        start,
                        zone,
                    ),
                end,
            )
        database.activityExecutionDao().insertAggregate(child.toEntityAggregate())
        assertFalse(repository.overlapsCompletedHistory(start, end))
        assertThrows(IllegalArgumentException::class.java) {
            repository.softDeleteHistory(child.id, child.updatedAt, Instant.parse("2026-08-23T03:00:00Z"))
        }
    }

    @Test
    fun completedStandaloneOverlapExcludesTheEditedExecutionButFindsAnotherActivity() {
        template("overlap", TimeTrackingMode.STOPWATCH)
        val repository = repository("overlap")
        val first =
            repository.addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("overlap")),
                instant(100),
                instant(200),
                instant(300),
                ZoneOffset.UTC,
            )
        assertFalse(repository.overlapsCompletedHistory(instant(100), instant(200), first.id))
        repository.addManualTimed(
            ActivityEntrySource.Template(ActivityTemplateId("overlap")),
            instant(150),
            instant(250),
            instant(301),
            ZoneOffset.UTC,
        )
        assertTrue(repository.overlapsCompletedHistory(instant(100), instant(200), first.id))
    }

    @Test
    fun oneOffLiveTimedAndNoLiveRemainSourceLessAndUseSystemBucket() {
        val repository = repository("one-off")
        val manual =
            repository.addManualTimed(
                ActivityEntrySource.OneOff(oneOff(TimeTrackingMode.STOPWATCH)),
                instant(0),
                instant(60),
                instant(120),
                ZoneOffset.UTC,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.OneOff("number"),
                        ActivityEntryValue.Number(0),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.OneOff("category"),
                        ActivityEntryValue.Category(ActivityEntryOptionReference.OneOff("option-b")),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.OneOff("text"),
                        ActivityEntryValue.Missing,
                    ),
                ),
            )
        val manualItem = requireNotNull(repository.getHistory(manual.id))
        assertEquals(ActivityExecutionStatistics.ONE_OFF_BUCKET_ID, manual.statisticsSeriesId)
        assertNull(manualItem.snapshot.sourceTemplateId)
        assertNull(manualItem.snapshot.sourceRevision)
        assertNull(manualItem.snapshot.statisticsSeriesId)
        assertEquals("One-off note", manualItem.snapshot.shortComment)
        assertTrue(manualItem.snapshot.fields.all { it.sourceFieldId == null })
        assertTrue(
            manualItem.snapshot.fields
                .flatMap { it.categoryOptions }
                .all { it.sourceOptionId == null },
        )
        assertTrue(manual.values.any { it is NumberExecutionValue && it.scaledValue == 0L })
        assertTrue(manual.values.any { it is CategoryExecutionValue })
        assertFalse(manual.values.any { it is TextExecutionValue })

        val noLive =
            repository.addManualNoLive(
                ActivityEntrySource.OneOff(oneOff(TimeTrackingMode.NO_LIVE_TRACKING)),
                instant(180),
                instant(240),
                ZoneOffset.UTC,
            )
        assertNull(noLive.startedAt)
        assertNull(noLive.activeDuration)
        assertEquals(ActivityExecutionStatistics.ONE_OFF_BUCKET_ID, noLive.statisticsSeriesId)

        val live =
            repository.startLive(
                ActivityEntrySource.OneOff(oneOff(TimeTrackingMode.STOPWATCH)),
                instant(300),
                instant(360),
                ZoneOffset.UTC,
            )
        assertEquals(ActivityExecutionStatus.RUNNING, live.status)
        assertEquals(live.id, database.activeSessionDao().get()?.activityExecutionId)
        assertEquals(0, count("activity_templates"))
        assertEquals(0, count("activity_template_user_state"))
        assertEquals(0, count("activity_template_tags"))
        assertEquals(0, count("folders"))
        assertEquals(0, count("tags"))
    }

    @Test
    fun currentOneOffTimerReloadsAuthoredTargetAndCanonicalDeadline() {
        val repository = repository("one-off-timer")
        // The required one-off bucket already exists in statistics_series for this database.
        val statisticsSeriesCount = count("statistics_series")
        val at = instant(100)
        val execution =
            repository.startLive(
                ActivityEntrySource.OneOff(oneOff(TimeTrackingMode.TIMER).copy(fields = emptyList())),
                at,
                at,
                ZoneOffset.UTC,
            )
        val runtime = liveRepository("one-off-timer-reload").getActiveRuntime() as ActiveActivityRuntime
        val snapshot = requireNotNull(repository.getHistory(execution.id)).snapshot
        assertEquals(Duration.ofMinutes(10), snapshot.timerTarget)
        assertEquals(TimeTrackingMode.TIMER, snapshot.timeTrackingMode)
        assertEquals(at.plus(Duration.ofMinutes(10)), NextRuntimeDeadlineResolver.resolve(runtime)?.at)
        assertEquals(execution.id, database.activeSessionDao().get()?.activityExecutionId)
        val daily =
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getDaily(DailyQuery(execution.primaryLocalDate, at, 10))
        assertEquals(execution.id, (daily.active as DailyActive.Activity).runtime.execution.id)
        liveRepository("one-off-timer-finish").completeActiveActivity(at.plusSeconds(30))
        val global = StatisticsRepository(database) { StatisticsSeriesId("unused") }.global(StatisticsPeriod.AllTime)
        assertEquals(1L, global.oneOffActivityExecutionCount)
        assertEquals(Duration.ofSeconds(30), global.oneOffActivityTrackedDuration)
        assertEquals(0, count("activity_templates"))
        assertEquals(statisticsSeriesCount, count("statistics_series"))
    }

    @Test
    fun currentOneOffNoLiveCompletesBesideLiveSessionWithoutManualReasonOrLibraryWrites() {
        val repository = repository("current-one-off")
        // The required one-off bucket already exists in statistics_series for this database.
        val statisticsSeriesCount = count("statistics_series")
        val live =
            repository.startLive(
                ActivityEntrySource.OneOff(oneOff(TimeTrackingMode.STOPWATCH).copy(fields = emptyList())),
                instant(100),
                instant(100),
                ZoneOffset.UTC,
            )
        val activeBefore = database.activeSessionDao().get()
        val completed =
            repository.completeOneOffNoLiveNow(
                oneOff(TimeTrackingMode.NO_LIVE_TRACKING),
                instant(120),
                ZoneOffset.UTC,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.OneOff("number"),
                        ActivityEntryValue.Number(0),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.OneOff("category"),
                        ActivityEntryValue.Category(ActivityEntryOptionReference.OneOff("option-b")),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.OneOff("text"),
                        ActivityEntryValue.Missing,
                    ),
                ),
            )
        assertEquals(activeBefore, database.activeSessionDao().get())
        assertEquals(live.id, database.activeSessionDao().get()?.activityExecutionId)
        assertEquals(ActivityExecutionStatus.COMPLETED, completed.status)
        assertNull(completed.startedAt)
        assertNull(completed.activeDuration)
        assertNull(completed.completionReason)
        assertEquals(ActivityExecutionStatistics.ONE_OFF_BUCKET_ID, completed.statisticsSeriesId)
        val reloaded = requireNotNull(repository.getHistory(completed.id))
        assertNull(reloaded.snapshot.sourceTemplateId)
        assertNull(reloaded.snapshot.sourceRevision)
        assertNull(reloaded.snapshot.statisticsSeriesId)
        assertTrue(reloaded.snapshot.fields.all { it.sourceFieldId == null })
        assertTrue(
            reloaded.snapshot.fields
                .flatMap { it.categoryOptions }
                .all { it.sourceOptionId == null },
        )
        assertTrue(reloaded.execution.values.any { it is NumberExecutionValue && it.scaledValue == 0L })
        assertTrue(reloaded.execution.values.any { it is CategoryExecutionValue })
        assertFalse(reloaded.execution.values.any { it is TextExecutionValue })
        val history = HistoryReadRepository(database)
        assertTrue(
            history
                .getCompletedRoots(
                    CompletedHistoryQuery(
                        HistoryDateRange(completed.primaryLocalDate, completed.primaryLocalDate),
                        10,
                    ),
                ).any { it is CompletedActivityHistoryRoot && it.executionId == completed.id },
        )
        val daily =
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getDaily(DailyQuery(completed.primaryLocalDate, instant(120), 10))
        assertTrue(daily.completedHistory.any { it is CompletedActivityHistoryRoot && it.executionId == completed.id })
        val global = StatisticsRepository(database) { StatisticsSeriesId("unused") }.global(StatisticsPeriod.AllTime)
        assertEquals(1L, global.oneOffActivityExecutionCount)
        assertEquals(Duration.ZERO, global.oneOffActivityTrackedDuration)
        assertEquals(0, count("activity_templates"))
        assertEquals(0, count("activity_template_user_state"))
        assertEquals(statisticsSeriesCount, count("statistics_series"))
    }

    @Test
    fun currentOneOffNoLivePreservesPausedSequenceRuntime() {
        val fixtures = LiveRuntimeTestFixtures(database)
        fixtures.seedSeries()
        fixtures.activity("one-off-child-stopwatch", "STOPWATCH")
        fixtures.sequence("one-off-parent", listOf("one-off-child-stopwatch"))
        val live = liveRepository("one-off-sequence")
        val sequence =
            live.startSequenceFromSnapshot(
                SequenceSnapshotId("one-off-parent"),
                instant(100),
                instant(100),
                ZoneOffset.UTC,
            )
        live.pauseActiveSequence(sequence.execution.id, instant(110))
        val sessionBefore = live.getActiveSession()
        val runtimeBefore = live.getActiveRuntime()

        val completed =
            repository("beside-paused-sequence").completeOneOffNoLiveNow(
                oneOff(TimeTrackingMode.NO_LIVE_TRACKING).copy(fields = emptyList()),
                instant(120),
                ZoneOffset.UTC,
            )
        assertNull(completed.completionReason)
        assertEquals(sessionBefore, live.getActiveSession())
        assertEquals(runtimeBefore, live.getActiveRuntime())
    }

    @Test
    fun currentOneOffNoLiveInvalidOptionRollsBackSnapshotAndValues() {
        val repository = repository("invalid-current-one-off")
        assertThrows(IllegalArgumentException::class.java) {
            repository.completeOneOffNoLiveNow(
                oneOff(TimeTrackingMode.NO_LIVE_TRACKING),
                instant(120),
                ZoneOffset.UTC,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.OneOff("number"),
                        ActivityEntryValue.Category(ActivityEntryOptionReference.OneOff("option-b")),
                    ),
                ),
            )
        }
        assertEquals(0, count("activity_snapshots"))
        assertEquals(0, count("activity_snapshot_fields"))
        assertEquals(0, count("activity_snapshot_category_options"))
        assertEquals(0, count("activity_executions"))
        assertEquals(0, count("activity_execution_field_values"))
        assertNull(database.activeSessionDao().get())
    }

    @Test
    fun planUsesFrozenSnapshotNoAutoMatchAndHistoryDeleteStaysExplicit() {
        template("planned", TimeTrackingMode.STOPWATCH, fields = true, shortComment = "old")
        val plans = planRepository()
        val explicit =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("planned"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(0),
            )
        val unmatched =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("planned"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 21)),
                instant(1),
            )
        val repository = repository("plan")
        repository.addManualTimed(
            ActivityEntrySource.Template(ActivityTemplateId("planned")),
            instant(10),
            instant(20),
            instant(30),
            ZoneOffset.UTC,
        )
        assertEquals(PlanEntryStatus.PLANNED, plans.getPlan(unmatched.id)?.status)

        val template = requireNotNull(database.activityTemplateDao().getById("planned"))
        database.activityTemplateDao().updateTemplate(
            template.copy(name = "changed", revision = 2, updatedAtMs = 2_000),
        )
        database.activityTemplateDao().archive("planned", 2_001)
        val planSnapshot =
            requireNotNull(
                database.activitySnapshotDao().getAggregate(requireNotNull(explicit.activitySnapshotId).value),
            ).toDomain()
        val execution =
            repository.addManualTimed(
                ActivityEntrySource.Plan(explicit.id),
                instant(100),
                instant(200),
                instant(300),
                ZoneOffset.UTC,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Snapshot(planSnapshot.fields.first().id),
                        ActivityEntryValue.Number(0),
                    ),
                ),
            )
        assertEquals(planSnapshot.id, execution.snapshotId)
        assertEquals("planned", planSnapshot.name)
        assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(explicit.id)?.status)

        val planBeforeDelete = requireNotNull(plans.getPlan(explicit.id))
        val planRowBeforeDelete = requireNotNull(database.planEntryDao().getById(explicit.id.value))
        val userStateBeforeDelete = database.activityTemplateDao().getUserState("planned")
        val snapshotBeforeDelete = execution.snapshotId
        val valuesBeforeDelete = database.activityExecutionDao().getValues(execution.id.value)
        observedSql.clear()
        val deleted = repository.softDeleteHistory(execution.id, execution.updatedAt, instant(500))
        val deleteSql = synchronized(observedSql) { observedSql.map(String::lowercase) }
        assertFalse(deleteSql.any { it.startsWith("update plan_entries") })
        assertEquals(instant(500), deleted.deletedAt)
        assertEquals(execution.id, deleted.id)
        assertEquals(snapshotBeforeDelete, deleted.snapshotId)
        assertEquals(valuesBeforeDelete, database.activityExecutionDao().getValues(execution.id.value))
        assertEquals(explicit.id, deleted.planEntryId)
        assertEquals(planBeforeDelete, plans.getPlan(explicit.id))
        assertEquals(planRowBeforeDelete, database.planEntryDao().getById(explicit.id.value))
        assertEquals(userStateBeforeDelete, database.activityTemplateDao().getUserState("planned"))
        assertThrows(ConcurrentModificationException::class.java) {
            repository.softDeleteHistory(execution.id, deleted.updatedAt, instant(501))
        }
        assertTrue(
            HistoryReadRepository(database)
                .getCompletedRoots(
                    CompletedHistoryQuery(
                        HistoryDateRange(deleted.primaryLocalDate, deleted.primaryLocalDate),
                        10,
                    ),
                ).none { it is CompletedActivityHistoryRoot && it.executionId == execution.id },
        )
        assertTrue(
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
                .getDaily(DailyQuery(deleted.primaryLocalDate, instant(501), 10))
                .completedHistory
                .none { it is CompletedActivityHistoryRoot && it.executionId == execution.id },
        )
        assertEquals(
            1,
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("planned-series"), StatisticsPeriod.AllTime)
                .executionCount,
        )
        assertFalse(repository.overlapsCompletedHistory(instant(100), instant(200), execution.id))
    }

    @Test
    fun planLinkedExactNoOpCorrectionIsRejectedWithoutResidue() {
        assertPlanLinkedCorrectionRejected { execution, snapshot ->
            ActivityHistoryCorrection(
                execution.updatedAt,
                ActivityHistoryTimeCorrection.Timed(
                    requireNotNull(execution.startedAt),
                    requireNotNull(execution.completedAt),
                ),
                execution.originalZoneId,
                execution.values,
                snapshot.shortComment,
            )
        }
    }

    @Test
    fun planLinkedShortCommentCorrectionIsRejectedWithoutResidue() {
        assertPlanLinkedCorrectionRejected { execution, _ ->
            ActivityHistoryCorrection(
                execution.updatedAt,
                ActivityHistoryTimeCorrection.Timed(
                    requireNotNull(execution.startedAt),
                    requireNotNull(execution.completedAt),
                ),
                execution.originalZoneId,
                execution.values,
                "forbidden replacement",
            )
        }
    }

    @Test
    fun planLinkedTimeAndValueCorrectionIsRejectedWithoutResidue() {
        assertPlanLinkedCorrectionRejected { execution, snapshot ->
            ActivityHistoryCorrection(
                execution.updatedAt,
                ActivityHistoryTimeCorrection.Timed(instant(9), instant(21)),
                execution.originalZoneId,
                execution.values.map { value ->
                    if (value is NumberExecutionValue) value.copy(scaledValue = 0) else value
                },
                snapshot.shortComment,
            )
        }
    }

    @Test
    fun daoRejectsPlanLinkedAndArbitrarySnapshotCorrections() {
        template("plan-boundary", TimeTrackingMode.STOPWATCH)
        val plans = planRepository()
        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("plan-boundary"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(0),
            )
        val repository = repository("plan-boundary")
        val execution =
            repository.addManualTimed(
                ActivityEntrySource.Plan(plan.id),
                instant(10),
                instant(20),
                instant(30),
                ZoneOffset.UTC,
            )
        val frozen =
            requireNotNull(database.activitySnapshotDao().getAggregate(requireNotNull(plan.activitySnapshotId).value))
                .toDomain()
        val arbitrary =
            frozen.copy(
                id = ActivitySnapshotId("plan-boundary-arbitrary"),
                name = "materially different",
                createdAt = instant(40),
            )
        database.activitySnapshotDao().insertAggregate(arbitrary.toEntityAggregate())
        val executionBefore = requireNotNull(database.activityExecutionDao().getAggregate(execution.id.value))
        val planBefore = requireNotNull(database.planEntryDao().getById(plan.id.value))

        assertThrows(IllegalArgumentException::class.java) {
            database.activityExecutionDao().correctCompletedStandalone(
                execution.updatedAt.toEpochMilli(),
                frozen.id.value,
                executionBefore.copy(
                    execution =
                        executionBefore.execution.copy(
                            updatedAtMs = instant(40).toEpochMilli(),
                        ),
                ),
            )
        }
        assertEquals(executionBefore, database.activityExecutionDao().getAggregate(execution.id.value))
        assertEquals(planBefore, database.planEntryDao().getById(plan.id.value))

        val standalone =
            repository.addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("plan-boundary")),
                instant(50),
                instant(60),
                instant(70),
                ZoneOffset.UTC,
            )
        val standaloneBefore = requireNotNull(database.activityExecutionDao().getAggregate(standalone.id.value))
        assertThrows(IllegalArgumentException::class.java) {
            database.activityExecutionDao().correctCompletedStandalone(
                standalone.updatedAt.toEpochMilli(),
                standalone.snapshotId.value,
                standaloneBefore.copy(
                    execution =
                        standaloneBefore.execution.copy(
                            snapshotId = arbitrary.id.value,
                            updatedAtMs = instant(80).toEpochMilli(),
                        ),
                ),
            )
        }
        assertEquals(standaloneBefore, database.activityExecutionDao().getAggregate(standalone.id.value))
    }

    @Test
    fun commentOnlyCorrectionSurvivesRoomReorderingTiedFieldAndOptionPositions() {
        template("room-order", TimeTrackingMode.STOPWATCH, fields = true, tiedSchemaPositions = true)
        val execution =
            repository("room-order-entry").addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("room-order")),
                instant(10),
                instant(20),
                instant(30),
                ZoneOffset.UTC,
            )
        val oldSnapshotId = execution.snapshotId
        val oldSnapshot = requireNotNull(database.activitySnapshotDao().getAggregate(oldSnapshotId.value)).toDomain()
        val fieldIds =
            listOf(
                ActivitySnapshotFieldId("room-order-new-z-category"),
                ActivitySnapshotFieldId("room-order-new-a-number"),
                ActivitySnapshotFieldId("room-order-new-text"),
            ).iterator()
        val optionIds =
            listOf(
                ActivitySnapshotCategoryOptionId("room-order-new-z-option-a"),
                ActivitySnapshotCategoryOptionId("room-order-new-a-option-b"),
            ).iterator()
        val corrected =
            repository(
                "room-order-correction",
                nextSnapshotId = { ActivitySnapshotId("room-order-new-snapshot") },
                nextFieldId = { fieldIds.next() },
                nextOptionId = { optionIds.next() },
            ).correctHistory(
                execution.id,
                ActivityHistoryCorrection(
                    execution.updatedAt,
                    ActivityHistoryTimeCorrection.Timed(instant(10), instant(20)),
                    ZoneOffset.UTC,
                    execution.values,
                    "new comment",
                ),
                instant(40),
            )
        val reloadedReplacement =
            requireNotNull(database.activitySnapshotDao().getAggregate(corrected.snapshot.id.value)).toDomain()

        assertEquals(
            listOf("room-order-category", "room-order-number"),
            oldSnapshot.fields.filter { it.position == 0 }.map { it.sourceFieldId?.value },
        )
        assertEquals(
            listOf("room-order-number", "room-order-category"),
            reloadedReplacement.fields.filter { it.position == 0 }.map { it.sourceFieldId?.value },
        )
        assertEquals(
            listOf("room-order-option-a", "room-order-option-b"),
            oldSnapshot.fields
                .single { it.type == CustomFieldType.CATEGORY }
                .categoryOptions
                .map { it.sourceOptionId?.value },
        )
        assertEquals(
            listOf("room-order-option-b", "room-order-option-a"),
            reloadedReplacement.fields
                .single { it.type == CustomFieldType.CATEGORY }
                .categoryOptions
                .map { it.sourceOptionId?.value },
        )
        assertTrue(
            ActivityHistoricalSnapshotPolicy.isCommentOnlyReplacement(oldSnapshot, reloadedReplacement),
        )
        assertEquals(
            corrected.snapshot.id.value,
            database.activityExecutionDao().getById(execution.id.value)?.snapshotId,
        )
    }

    @Test
    fun valueTimeAndNoLiveCorrectionsReplaceOnlyRequestedHistoricalFacts() {
        template("correction", TimeTrackingMode.STOPWATCH, fields = true, shortComment = "original")
        template("correction-no-live", TimeTrackingMode.NO_LIVE_TRACKING, fields = true)
        val repository = repository("correction")
        val original =
            repository.addManualTimed(
                ActivityEntrySource.Template(ActivityTemplateId("correction")),
                Instant.parse("2026-08-20T10:00:00Z"),
                Instant.parse("2026-08-20T10:14:00Z"),
                Instant.parse("2026-08-20T12:00:00Z"),
                ZoneOffset.UTC,
            )
        val item = requireNotNull(repository.getHistory(original.id))
        val templateBefore = requireNotNull(database.activityTemplateDao().getAggregate("correction")).toDomain()
        val number = item.snapshot.fields.single { it.sourceFieldId == ActivityTemplateFieldId("correction-number") }
        val category =
            item.snapshot.fields.single {
                it.sourceFieldId ==
                    ActivityTemplateFieldId(
                        "correction-category",
                    )
            }
        val optionB = category.categoryOptions.single { it.sourceOptionId == CategoryOptionId("correction-option-b") }
        val correctedValues =
            listOf(
                NumberExecutionValue(number.id, 0),
                CategoryExecutionValue(category.id, optionB.id),
            )
        val corrected =
            repository.correctHistory(
                original.id,
                ActivityHistoryCorrection(
                    original.updatedAt,
                    ActivityHistoryTimeCorrection.Timed(
                        Instant.parse("2026-08-21T04:10:00Z"),
                        Instant.parse("2026-08-21T04:30:00Z"),
                    ),
                    ZoneId.of("America/New_York"),
                    correctedValues,
                    "corrected comment",
                ),
                Instant.parse("2026-08-22T00:00:00Z"),
            )
        assertNotEquals(item.snapshot.id, corrected.snapshot.id)
        assertEquals(Duration.ofMinutes(20), corrected.execution.activeDuration)
        assertEquals(LocalDate.of(2026, 8, 21), corrected.execution.primaryLocalDate)
        assertEquals(-240, corrected.execution.originalUtcOffsetMinutes)
        assertTrue(ActivityHistoricalSnapshotPolicy.isCommentOnlyReplacement(item.snapshot, corrected.snapshot))
        assertTrue(corrected.execution.values.any { it is NumberExecutionValue && it.scaledValue == 0L })
        val correctedCategory =
            corrected.execution.values.single { it is CategoryExecutionValue }
                as CategoryExecutionValue
        assertEquals(
            CategoryOptionId("correction-option-b"),
            corrected.snapshot.fields
                .flatMap { it.categoryOptions }
                .single { it.id == correctedCategory.optionId }
                .sourceOptionId,
        )
        assertEquals(2, database.activityExecutionDao().getValues(original.id.value).size)
        assertFalse(corrected.execution.values.any { it is TextExecutionValue })
        val history = HistoryReadRepository(database)
        val correctedDetail = requireNotNull(history.getActivityDetail(original.id))
        assertEquals(original.id, correctedDetail.root.executionId)
        assertEquals("corrected comment", correctedDetail.root.shortComment)
        assertEquals(ActivityHistoryActualValue.Number(0), correctedDetail.fields[0].actualValue)
        assertTrue(
            history
                .getCompletedRoots(
                    CompletedHistoryQuery(HistoryDateRange(LocalDate.of(2026, 8, 20), LocalDate.of(2026, 8, 20)), 10),
                ).none { it is CompletedActivityHistoryRoot && it.executionId == original.id },
        )
        assertTrue(
            history
                .getCompletedRoots(
                    CompletedHistoryQuery(HistoryDateRange(LocalDate.of(2026, 8, 21), LocalDate.of(2026, 8, 21)), 10),
                ).any { it is CompletedActivityHistoryRoot && it.executionId == original.id },
        )
        val daily = DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC })
        assertTrue(
            daily
                .getDaily(DailyQuery(LocalDate.of(2026, 8, 20), instant(400), 10))
                .completedHistory
                .none { it is CompletedActivityHistoryRoot && it.executionId == original.id },
        )
        assertTrue(
            daily
                .getDaily(DailyQuery(LocalDate.of(2026, 8, 21), instant(400), 10))
                .completedHistory
                .any { it is CompletedActivityHistoryRoot && it.executionId == original.id },
        )
        assertEquals(
            Duration.ofMinutes(20),
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("correction-series"), StatisticsPeriod.AllTime)
                .durations.total,
        )
        assertEquals(
            1L,
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("correction-series"), StatisticsPeriod.AllTime)
                .executionCount,
        )
        assertEquals(
            templateBefore,
            requireNotNull(database.activityTemplateDao().getAggregate("correction")).toDomain(),
        )
        assertEquals(
            BigInteger.ZERO,
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .numberFieldStatistics(
                    StatisticsSeriesId("correction-series"),
                    StatisticsFieldId.Activity(ActivityTemplateFieldId("correction-number")),
                    StatisticsPeriod.AllTime,
                ).values.totalScaled,
        )
        assertEquals(
            "B",
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .categoryFieldStatistics(
                    StatisticsSeriesId("correction-series"),
                    StatisticsFieldId.Activity(ActivityTemplateFieldId("correction-category")),
                    StatisticsPeriod.AllTime,
                ).values
                .single { it.count == 1L }
                .displayLabel,
        )

        val beforeRejected = requireNotNull(repository.getHistory(original.id))
        assertThrows(IllegalArgumentException::class.java) {
            repository.correctHistory(
                original.id,
                ActivityHistoryCorrection(
                    corrected.execution.updatedAt,
                    ActivityHistoryTimeCorrection.Timed(
                        Instant.parse("2026-08-22T00:00:00Z"),
                        Instant.parse("2026-08-24T00:00:00Z"),
                    ),
                    ZoneOffset.UTC,
                    corrected.execution.values,
                    "original",
                ),
                Instant.parse("2026-08-23T00:00:00Z"),
            )
        }
        assertEquals(beforeRejected, repository.getHistory(original.id))

        val noLive =
            repository.addManualNoLive(
                ActivityEntrySource.Template(ActivityTemplateId("correction-no-live")),
                Instant.parse("2026-08-20T00:00:00Z"),
                Instant.parse("2026-08-20T01:00:00Z"),
                ZoneOffset.UTC,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("correction-no-live-number")),
                        ActivityEntryValue.Number(0),
                    ),
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("correction-no-live-text")),
                        ActivityEntryValue.Missing,
                    ),
                ),
            )
        val noLiveCorrected =
            repository.correctHistory(
                noLive.id,
                ActivityHistoryCorrection(
                    noLive.updatedAt,
                    ActivityHistoryTimeCorrection.NoLive(Instant.parse("2026-08-21T12:00:00Z")),
                    ZoneId.of("Europe/Moscow"),
                    noLive.values,
                    null,
                ),
                Instant.parse("2026-08-22T00:00:00Z"),
            )
        assertNull(noLiveCorrected.execution.startedAt)
        assertNull(noLiveCorrected.execution.activeDuration)
        assertEquals(LocalDate.of(2026, 8, 21), noLiveCorrected.execution.primaryLocalDate)
        assertTrue(noLiveCorrected.execution.values.any { it is NumberExecutionValue && it.scaledValue == 0L })
        assertFalse(noLiveCorrected.execution.values.any { it is TextExecutionValue })
        assertNull(requireNotNull(history.getActivityDetail(noLive.id)).root.activeDuration)
        assertTrue(
            history
                .getCompletedRoots(
                    CompletedHistoryQuery(
                        HistoryDateRange(LocalDate.of(2026, 8, 20), LocalDate.of(2026, 8, 20)),
                        10,
                    ),
                ).none { it is CompletedActivityHistoryRoot && it.executionId == noLive.id },
        )
        assertTrue(
            daily
                .getDaily(DailyQuery(LocalDate.of(2026, 8, 21), instant(400), 10))
                .completedHistory
                .any { it is CompletedActivityHistoryRoot && it.executionId == noLive.id },
        )
        val noLiveSeries =
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("correction-no-live-series"), StatisticsPeriod.AllTime)
        assertEquals(1L, noLiveSeries.executionCount)
        assertEquals(0L, noLiveSeries.durations.sampleCount)

        val live =
            repository.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("correction")),
                Instant.parse("2026-08-23T10:00:00Z"),
                Instant.parse("2026-08-23T10:00:01Z"),
                ZoneOffset.UTC,
            )
        val activeBeforeDelete = database.activeSessionDao().get()
        val liveBeforeDelete = database.activityExecutionDao().getAggregate(live.id.value)
        val correctedBeforeDelete = requireNotNull(repository.getHistory(original.id))
        val valuesBeforeDelete = database.activityExecutionDao().getValues(original.id.value)
        val deleted =
            repository.softDeleteHistory(
                original.id,
                corrected.execution.updatedAt,
                Instant.parse("2026-08-24T00:00:00Z"),
            )
        val durableDeleted = requireNotNull(repository.getHistory(original.id))
        assertEquals(original.id, durableDeleted.execution.id)
        assertEquals(correctedBeforeDelete.snapshot.id, durableDeleted.snapshot.id)
        assertEquals(valuesBeforeDelete, database.activityExecutionDao().getValues(original.id.value))
        assertEquals(Instant.parse("2026-08-24T00:00:00Z"), deleted.deletedAt)
        assertEquals(activeBeforeDelete, database.activeSessionDao().get())
        assertEquals(liveBeforeDelete, database.activityExecutionDao().getAggregate(live.id.value))
        assertNull(history.getActivityDetail(original.id))
        assertTrue(
            daily
                .getDaily(DailyQuery(LocalDate.of(2026, 8, 21), instant(500), 10))
                .completedHistory
                .none { it is CompletedActivityHistoryRoot && it.executionId == original.id },
        )
        val afterDeleteSeries =
            StatisticsRepository(database) { StatisticsSeriesId("unused") }
                .activitySeries(StatisticsSeriesId("correction-series"), StatisticsPeriod.AllTime)
        assertEquals(0L, afterDeleteSeries.executionCount)
        assertEquals(Duration.ZERO, afterDeleteSeries.durations.total)
        val statisticsAfterDelete = StatisticsRepository(database) { StatisticsSeriesId("unused") }
        assertEquals(
            0L,
            statisticsAfterDelete
                .numberFieldStatistics(
                    StatisticsSeriesId("correction-series"),
                    StatisticsFieldId.Activity(ActivityTemplateFieldId("correction-number")),
                    StatisticsPeriod.AllTime,
                ).recordedCount,
        )
        assertEquals(
            0L,
            statisticsAfterDelete
                .categoryFieldStatistics(
                    StatisticsSeriesId("correction-series"),
                    StatisticsFieldId.Activity(ActivityTemplateFieldId("correction-category")),
                    StatisticsPeriod.AllTime,
                ).recordedCount,
        )
        assertThrows(ConcurrentModificationException::class.java) {
            repository.softDeleteHistory(original.id, deleted.updatedAt, Instant.parse("2026-08-24T00:00:01Z"))
        }
    }

    @Test
    fun pauseCorrectionPrunesUnsharedSnapshotAndLargeHistoryDoesNotChangeWorkingSet() {
        template("history", TimeTrackingMode.STOPWATCH)
        val repository = repository("history")
        val snapshot =
            ActivitySnapshotFactory(
                { ActivitySnapshotId("history-snapshot") },
                { ActivitySnapshotFieldId("unused-field") },
                { ActivitySnapshotCategoryOptionId("unused-option") },
            ).fromTemplate(
                requireNotNull(database.activityTemplateDao().getAggregate("history")).toDomain(),
                instant(0),
            )
        database.activitySnapshotDao().insertAggregate(snapshot.toEntityAggregate())
        val pause = ActivityExecutionPause(ActivityExecutionPauseId("pause"), instant(20), instant(25))
        val base =
            com.alexandr5476.lifetracing.domain
                .ActivityExecutionFactory { ActivityExecutionId("paused-history") }
                .createManualTimed(snapshot, instant(10), instant(40), instant(50), ZoneOffset.UTC)
        val paused =
            base.copy(
                pauses = listOf(pause),
                activeDuration = ActivityExecutionDurationCalculator.calculate(instant(10), instant(40), listOf(pause)),
            )
        database.activityExecutionDao().insertAggregate(paused.toEntityAggregate())
        val bulkSnapshot =
            ActivitySnapshotFactory(
                { ActivitySnapshotId("bulk-snapshot") },
                { ActivitySnapshotFieldId("bulk-unused-field") },
                { ActivitySnapshotCategoryOptionId("bulk-unused-option") },
            ).fromTemplate(
                requireNotNull(database.activityTemplateDao().getAggregate("history")).toDomain(),
                instant(0),
            )
        database.activitySnapshotDao().insertAggregate(bulkSnapshot.toEntityAggregate())
        insertLargeHistory(bulkSnapshot.id.value, "history-series", 2_000)

        val corrected =
            repository.correctHistory(
                paused.id,
                ActivityHistoryCorrection(
                    paused.updatedAt,
                    ActivityHistoryTimeCorrection.Timed(instant(5), instant(45)),
                    ZoneOffset.UTC,
                    emptyList(),
                    "changed",
                ),
                instant(60),
            )
        assertEquals(Duration.ofSeconds(35), corrected.execution.activeDuration)
        assertNull(database.activitySnapshotDao().getById("history-snapshot"))
        assertEquals(2_001, count("activity_executions"))

        val before = repository.getHistory(paused.id)
        assertThrows(IllegalArgumentException::class.java) {
            repository.correctHistory(
                paused.id,
                ActivityHistoryCorrection(
                    corrected.execution.updatedAt,
                    ActivityHistoryTimeCorrection.Timed(instant(21), instant(45)),
                    ZoneOffset.UTC,
                    emptyList(),
                    "changed",
                ),
                instant(70),
            )
        }
        assertEquals(before, repository.getHistory(paused.id))
    }

    @Test
    fun idCollisionsRollBackOneOffExecutionAndCommentReplacement() {
        LiveRuntimeTestFixtures(database).apply {
            seedSeries()
            activity("collision", "STOPWATCH")
        }
        val snapshotCollision = repository("snapshot-collision", nextSnapshotId = { ActivitySnapshotId("collision") })
        val snapshotRows = count("activity_snapshots")
        assertThrows(Exception::class.java) {
            snapshotCollision.addManualTimed(
                ActivityEntrySource.OneOff(oneOff(TimeTrackingMode.STOPWATCH)),
                instant(0),
                instant(1),
                instant(2),
                ZoneOffset.UTC,
            )
        }
        assertEquals(snapshotRows, count("activity_snapshots"))

        template("collision-template", TimeTrackingMode.STOPWATCH)
        val executionCollision =
            repository("execution-collision", nextExecutionId = { ActivityExecutionId("same-execution") })
        executionCollision.addManualTimed(
            ActivityEntrySource.Template(ActivityTemplateId("collision-template")),
            instant(10),
            instant(20),
            instant(30),
            ZoneOffset.UTC,
        )
        val snapshotsBefore = count("activity_snapshots")
        assertThrows(Exception::class.java) {
            executionCollision.addManualTimed(
                ActivityEntrySource.OneOff(oneOff(TimeTrackingMode.STOPWATCH)),
                instant(40),
                instant(50),
                instant(60),
                ZoneOffset.UTC,
            )
        }
        assertEquals(snapshotsBefore, count("activity_snapshots"))

        val existing = requireNotNull(executionCollision.getHistory(ActivityExecutionId("same-execution")))
        val replacementCollision = repository("replacement", nextSnapshotId = { existing.snapshot.id })
        assertThrows(Exception::class.java) {
            replacementCollision.correctHistory(
                existing.execution.id,
                ActivityHistoryCorrection(
                    existing.execution.updatedAt,
                    ActivityHistoryTimeCorrection.Timed(
                        requireNotNull(existing.execution.startedAt),
                        requireNotNull(existing.execution.completedAt),
                    ),
                    ZoneOffset.UTC,
                    existing.execution.values,
                    "new comment",
                ),
                instant(70),
            )
        }
        assertEquals(existing, executionCollision.getHistory(existing.execution.id))
        assertEquals(snapshotsBefore, count("activity_snapshots"))
    }

    private fun assertPlanLinkedCorrectionRejected(
        correctionFor: (ActivityExecution, ActivityConfigSnapshot) -> ActivityHistoryCorrection,
    ) {
        template("forbidden-plan", TimeTrackingMode.STOPWATCH, fields = true, shortComment = "original")
        val plans = planRepository()
        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("forbidden-plan"),
                PlanTarget.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(0),
            )
        val repository = repository("forbidden-plan")
        val execution =
            repository.addManualTimed(
                ActivityEntrySource.Plan(plan.id),
                instant(10),
                instant(20),
                instant(30),
                ZoneOffset.UTC,
            )
        val snapshot =
            requireNotNull(database.activitySnapshotDao().getAggregate(execution.snapshotId.value)).toDomain()
        val executionBefore = requireNotNull(database.activityExecutionDao().getAggregate(execution.id.value))
        val snapshotBefore = requireNotNull(database.activitySnapshotDao().getAggregate(snapshot.id.value))
        val snapshotCountBefore = count("activity_snapshots")
        val planBefore = requireNotNull(plans.getPlan(plan.id))
        val planRowBefore = requireNotNull(database.planEntryDao().getById(plan.id.value))
        val userStateBefore = database.activityTemplateDao().getUserState("forbidden-plan")
        val statistics = StatisticsRepository(database) { StatisticsSeriesId("unused") }
        val globalBefore = statistics.global(StatisticsPeriod.AllTime)
        val seriesBefore =
            statistics.activitySeries(requireNotNull(execution.statisticsSeriesId), StatisticsPeriod.AllTime)

        observedSql.clear()
        val correction = correctionFor(execution, snapshot)
        val failure =
            assertThrows(IllegalArgumentException::class.java) {
                repository.correctHistory(execution.id, correction, instant(40))
            }
        assertEquals("Plan-linked Activity history cannot be corrected", failure.message)
        assertThrows(ConcurrentModificationException::class.java) {
            repository.correctHistory(
                execution.id,
                correction.copy(expectedUpdatedAt = execution.updatedAt.minusMillis(1)),
                instant(40),
            )
        }
        val correctionSql = synchronized(observedSql) { observedSql.map(String::lowercase) }

        assertEquals(executionBefore, database.activityExecutionDao().getAggregate(execution.id.value))
        assertEquals(snapshotBefore, database.activitySnapshotDao().getAggregate(snapshot.id.value))
        assertEquals(snapshotCountBefore, count("activity_snapshots"))
        assertEquals(planBefore, plans.getPlan(plan.id))
        assertEquals(planRowBefore, database.planEntryDao().getById(plan.id.value))
        assertEquals(userStateBefore, database.activityTemplateDao().getUserState("forbidden-plan"))
        assertEquals(globalBefore, statistics.global(StatisticsPeriod.AllTime))
        assertEquals(
            seriesBefore,
            statistics.activitySeries(requireNotNull(execution.statisticsSeriesId), StatisticsPeriod.AllTime),
        )
        assertFalse(correctionSql.any { it.startsWith("update plan_entries") })
        assertEquals(execution, requireNotNull(repository.getHistory(execution.id)).execution)
    }

    private fun repository(
        prefix: String,
        nextSnapshotId: (() -> ActivitySnapshotId)? = null,
        nextFieldId: (() -> ActivitySnapshotFieldId)? = null,
        nextOptionId: (() -> ActivitySnapshotCategoryOptionId)? = null,
        nextExecutionId: (() -> ActivityExecutionId)? = null,
        onTimerStarted: ((CommittedLiveTimerStart) -> Unit)? = null,
    ): ActivityCommandRepository {
        var id = 0

        fun next(kind: String) = "$prefix-$kind-${id++}"
        val live =
            LiveSessionRepository(
                database,
                { ActivityExecutionId(next("live-execution")) },
                { ActivityExecutionPauseId(next("pause")) },
                { SequenceExecutionId(next("sequence")) },
                { SequenceOccurrenceId(next("occurrence")) },
                { SequenceIntervalId(next("interval")) },
                onTimerStarted = onTimerStarted,
            )
        return ActivityCommandRepository(
            database,
            live,
            ActivitySnapshotFactory(
                nextSnapshotId ?: { ActivitySnapshotId(next("snapshot")) },
                nextFieldId ?: { ActivitySnapshotFieldId(next("field")) },
                nextOptionId ?: { ActivitySnapshotCategoryOptionId(next("option")) },
            ),
            nextExecutionId ?: { ActivityExecutionId(next("manual-execution")) },
        )
    }

    private fun liveRepository(prefix: String): LiveSessionRepository {
        var id = 0

        fun next(kind: String) = "$prefix-$kind-${id++}"
        return LiveSessionRepository(
            database,
            { ActivityExecutionId(next("activity")) },
            { ActivityExecutionPauseId(next("pause")) },
            { SequenceExecutionId(next("sequence")) },
            { SequenceOccurrenceId(next("occurrence")) },
            { SequenceIntervalId(next("interval")) },
        )
    }

    private fun planRepository(): PlanRepository {
        var id = 0

        fun next(kind: String) = "plan-$kind-${id++}"
        return PlanRepository(
            database,
            { PlanEntryId(next("entry")) },
            ActivitySnapshotFactory(
                { ActivitySnapshotId(next("activity-snapshot")) },
                { ActivitySnapshotFieldId(next("activity-field")) },
                { ActivitySnapshotCategoryOptionId(next("activity-option")) },
            ),
            SequenceSnapshotFactory(
                { SequenceSnapshotId(next("sequence-snapshot")) },
                { SequenceSnapshotFieldId(next("sequence-field")) },
                { SequenceSnapshotCategoryOptionId(next("sequence-option")) },
                { SequenceSnapshotNodeId(next("sequence-node")) },
            ),
            CurrentZoneIdProvider { ZoneOffset.UTC },
        )
    }

    private fun template(
        id: String,
        mode: TimeTrackingMode,
        targetMs: Long? = null,
        zeroBehavior: String = "FINISH",
        fields: Boolean = false,
        shortComment: String? = null,
        tiedSchemaPositions: Boolean = false,
    ) {
        val seriesId = "$id-series"
        database.statisticsSeriesDao().insert(StatisticsSeriesEntity(seriesId, "ACTIVITY", id, 0, null))
        val fieldRows =
            if (fields) {
                listOf(
                    ActivityTemplateFieldEntity(
                        "$id-number",
                        id,
                        0,
                        "Number",
                        "NUMBER",
                        null,
                        0,
                        5,
                        null,
                        null,
                        true,
                        0,
                        0,
                        null,
                    ),
                    ActivityTemplateFieldEntity(
                        "$id-text",
                        id,
                        1,
                        "Text",
                        "TEXT",
                        null,
                        null,
                        null,
                        null,
                        "default",
                        false,
                        0,
                        0,
                        null,
                    ),
                    ActivityTemplateFieldEntity(
                        "$id-category",
                        id,
                        if (tiedSchemaPositions) 0 else 2,
                        "Category",
                        "CATEGORY",
                        null,
                        null,
                        null,
                        "$id-option-a",
                        null,
                        false,
                        0,
                        0,
                        null,
                    ),
                )
            } else {
                emptyList()
            }
        val optionRows =
            if (fields) {
                listOf(
                    ActivityTemplateCategoryOptionEntity("$id-option-a", "$id-category", 0, "A"),
                    ActivityTemplateCategoryOptionEntity(
                        "$id-option-b",
                        "$id-category",
                        if (tiedSchemaPositions) 0 else 1,
                        "B",
                    ),
                )
            } else {
                emptyList()
            }
        database.activityTemplateDao().insertAggregate(
            ActivityTemplateAggregateEntity(
                ActivityTemplateEntity(id, id, shortComment, mode.name, targetMs, seriesId, 1, 0, 0, null, null),
                ActivityTemplateSettingsEntity(id, timerZeroBehavior = zeroBehavior),
                fieldRows,
                optionRows,
                userState = ActivityTemplateUserStateEntity(id, null, null),
            ),
        )
    }

    private fun oneOff(mode: TimeTrackingMode) =
        ActivitySnapshotDraft(
            "One-off",
            "One-off note",
            mode,
            if (mode == TimeTrackingMode.TIMER) Duration.ofMinutes(10) else null,
            fields =
                listOf(
                    ActivitySnapshotFieldDraft(
                        DraftIdentity.New("number"),
                        null,
                        0,
                        "Number",
                        type = CustomFieldType.NUMBER,
                        defaultNumberScaled = 5,
                    ),
                    ActivitySnapshotFieldDraft(
                        DraftIdentity.New("category"),
                        null,
                        1,
                        "Category",
                        type = CustomFieldType.CATEGORY,
                        defaultCategoryOption = DraftIdentity.New("option-a"),
                        categoryOptions =
                            listOf(
                                ActivitySnapshotCategoryOptionDraft(
                                    DraftIdentity.New("option-a"),
                                    null,
                                    0,
                                    "A",
                                ),
                                ActivitySnapshotCategoryOptionDraft(
                                    DraftIdentity.New("option-b"),
                                    null,
                                    1,
                                    "B",
                                ),
                            ),
                    ),
                    ActivitySnapshotFieldDraft(
                        DraftIdentity.New("text"),
                        null,
                        2,
                        "Text",
                        type = CustomFieldType.TEXT,
                        defaultText = "default",
                    ),
                ),
        )

    private fun insertLargeHistory(
        snapshotId: String,
        seriesId: String,
        size: Int,
    ) {
        database.runInTransaction {
            repeat(size) { index ->
                val start = 100_000L + index * 2L
                database.openHelper.writableDatabase.execSQL(
                    "INSERT INTO activity_executions " +
                        "(id, snapshot_id, context_type, sequence_execution_id, " +
                        "sequence_occurrence_id, plan_entry_id, " +
                        "statistics_series_id, status, started_at_ms, completed_at_ms, active_duration_ms, " +
                        "original_zone_id, original_utc_offset_minutes, primary_local_date, completion_reason, " +
                        "deleted_at_ms, created_at_ms, updated_at_ms) " +
                        "VALUES (?, ?, 'STANDALONE', NULL, NULL, NULL, ?, " +
                        "'COMPLETED', ?, ?, 1, 'UTC', 0, '1970-01-01', 'MANUAL_HISTORY_ENTRY', NULL, ?, ?)",
                    arrayOf<Any?>("bulk-$index", snapshotId, seriesId, start, start + 1, start + 1, start + 1),
                )
            }
        }
    }

    private fun count(table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table`").use {
            check(it.moveToFirst())
            it.getInt(0)
        }

    private fun instant(seconds: Long): Instant = Instant.ofEpochSecond(seconds)
}
