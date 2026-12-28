package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionValueOverride
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanSchedule
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFactory
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFieldId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.StalePlanActionException
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.actionIdentity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class PlanEntryDatabaseTest {
    private lateinit var database: LifeTracingDatabase
    private lateinit var live: LiveSessionRepository

    @Before
    fun setUp() {
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext<Context>())
                .allowMainThreadQueries()
                .build()
        LiveRuntimeTestFixtures(database).apply {
            seedSeries()
            activity("stopwatch", "STOPWATCH")
            activity("timer", "TIMER", 60_000)
            activity("no-live", "NO_LIVE_TRACKING")
            sequence("sequence", listOf("stopwatch"))
            sequence("sequence-other", listOf("timer"))
        }
        live = liveRepository()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun validTargetsRoundTripAndInvalidRowShapesAreRejected() {
        val rows =
            listOf(
                plan("day", activity = "stopwatch", plannedDay = "2026-08-20"),
                plan("exact", activity = "stopwatch", scheduledMs = 1_000, creationZone = "UTC"),
                plan("week", activity = "stopwatch", precision = "WEEK", week = "2026-08-17"),
                plan("month", activity = "stopwatch", precision = "MONTH", month = "2026-08"),
                plan("sequence-plan", sequence = "sequence", plannedDay = "2026-08-20"),
            )
        rows.forEach(database.planEntryDao()::insert)

        assertEquals(
            PlanTarget.FloatingDay(LocalDate.parse("2026-08-20")),
            database
                .planEntryDao()
                .getById("day")!!
                .toDomain()
                .target,
        )
        assertEquals(
            Instant.ofEpochMilli(1_000),
            (
                database
                    .planEntryDao()
                    .getById("exact")!!
                    .toDomain()
                    .target as PlanTarget.ExactDay
            ).scheduledAt,
        )
        assertEquals(5, rows.count { database.planEntryDao().getById(it.id) != null })

        listOf(
            plan("bad-kind", activity = "stopwatch").copy(trackableKind = "UNKNOWN"),
            plan("bad-target", activity = "stopwatch", plannedDay = "2026-08-20").copy(plannedMonth = "2026-08"),
            plan("bad-status", activity = "stopwatch").copy(status = "CANCELLED"),
            plan("bad-revision", activity = "stopwatch").copy(sourceActivityTemplateId = null, sourceRevision = 0),
            plan("bad-snapshots", activity = "stopwatch").copy(sequencePlanSnapshotId = "sequence"),
        ).forEach { invalid ->
            assertThrows(SQLiteConstraintException::class.java) { database.planEntryDao().insert(invalid) }
        }
    }

    @Test
    fun snapshotAndExecutionForeignKeysUseFrozenDeleteActions() {
        database.planEntryDao().insert(plan("plan", activity = "stopwatch"))
        assertThrows(SQLiteConstraintException::class.java) {
            database.openHelper.writableDatabase.execSQL("DELETE FROM activity_snapshots WHERE id = 'stopwatch'")
        }

        val started = live.startActivityFromPlan(PlanEntryId("plan"), instant(0), instant(0), ZoneId.of("UTC"))
        database.openHelper.writableDatabase.execSQL("DELETE FROM plan_entries WHERE id = 'plan'")
        assertNull(database.activityExecutionDao().getById(started.id.value)?.planEntryId)

        database.planEntryDao().insert(plan("fulfilled", activity = "no-live"))
        val completed = live.completeNoLiveActivityFromPlan(PlanEntryId("fulfilled"), instant(10), ZoneId.of("UTC"))
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM activity_executions WHERE id = '${completed.id.value}'",
        )
        val retained = database.planEntryDao().getById("fulfilled")!!.toDomain()
        assertEquals(PlanEntryStatus.FULFILLED, retained.status)
        assertNull(retained.fulfilledActivityExecutionId)
    }

    @Test
    fun activityPlanStartLocksMutationsAndCompletionFulfillsAtomically() {
        database.planEntryDao().insert(plan("plan", activity = "stopwatch"))
        val execution = live.startActivityFromPlan(PlanEntryId("plan"), instant(0), instant(0), ZoneId.of("UTC"))
        val plans = planRepository(ZoneId.of("UTC"))

        assertTrue(plans.isEngaged(PlanEntryId("plan")))
        assertThrows(IllegalArgumentException::class.java) { plans.cancelPlan(PlanEntryId("plan"), instant(1)) }
        assertThrows(IllegalArgumentException::class.java) {
            plans.reschedulePlanEntry(
                PlanEntryId("plan"),
                PlanTarget.FloatingDay(LocalDate.parse("2026-08-21")),
                instant(1),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            live.startActivityFromPlan(PlanEntryId("plan"), instant(1), instant(1), ZoneId.of("UTC"))
        }

        live.completeActiveActivity(instant(30))
        val plan = plans.getPlan(PlanEntryId("plan"))!!
        assertEquals(PlanEntryStatus.FULFILLED, plan.status)
        assertEquals(execution.id, plan.fulfilledActivityExecutionId)
        assertEquals(instant(30), plan.fulfilledAt)
        assertFalse(plans.isEngaged(PlanEntryId("plan")))
    }

    @Test
    fun timerLateReconciliationUsesLogicalDeadlineAndOrdinaryExecutionDoesNotMatchPlan() {
        database.planEntryDao().insert(plan("timer-plan", activity = "timer"))
        live.startActivityFromPlan(PlanEntryId("timer-plan"), instant(0), instant(0), ZoneId.of("UTC"))
        live.reconcileActiveSession(instant(600))
        assertEquals(
            instant(60),
            database
                .planEntryDao()
                .getById("timer-plan")!!
                .toDomain()
                .fulfilledAt,
        )

        database.planEntryDao().insert(plan("ordinary-plan", activity = "stopwatch"))
        val ordinary =
            live.startStandaloneTimedActivityFromSnapshot(
                ActivitySnapshotId("stopwatch"),
                instant(700),
                instant(700),
                ZoneId.of("UTC"),
            )
        live.completeActiveActivity(instant(710))
        assertNull(database.activityExecutionDao().getById(ordinary.id.value)?.planEntryId)
        assertEquals("PLANNED", database.planEntryDao().getById("ordinary-plan")?.status)
    }

    @Test
    fun noLiveAndSequenceFulfillmentUseOnlyRootExplicitLinkage() {
        database.planEntryDao().insert(plan("quick", activity = "no-live"))
        val quick = live.completeNoLiveActivityFromPlan(PlanEntryId("quick"), instant(5), ZoneId.of("UTC"))
        assertEquals("FULFILLED", database.planEntryDao().getById("quick")?.status)
        assertEquals("quick", database.activityExecutionDao().getById(quick.id.value)?.planEntryId)

        database.planEntryDao().insert(plan("sequence-plan", sequence = "sequence"))
        val started =
            live.startSequenceFromPlan(
                PlanEntryId("sequence-plan"),
                instant(10),
                instant(10),
                ZoneId.of("UTC"),
            )
        assertEquals("sequence-plan", database.sequenceExecutionDao().getById(started.execution.id.value)?.planEntryId)
        val child =
            database.activityExecutionDao().getAggregateByOccurrence(
                started.execution.currentOccurrenceId!!.value,
            )
        assertNull(child?.execution?.planEntryId)
        live.completeCurrentSequenceStep(started.execution.currentOccurrenceId!!, instant(20))
        assertEquals("FULFILLED", database.planEntryDao().getById("sequence-plan")?.status)
        assertEquals(
            started.execution.id.value,
            database.planEntryDao().getById("sequence-plan")?.fulfilledSequenceExecutionId,
        )
    }

    @Test
    fun planLinkedEarlyEndFulfillsAtomicallyAndCannotStartAgain() {
        database.planEntryDao().insert(plan("early-plan", sequence = "sequence"))
        val plans = planRepository(ZoneId.of("UTC"))
        val started =
            live.startSequenceFromPlan(
                PlanEntryId("early-plan"),
                instant(0),
                instant(0),
                ZoneId.of("UTC"),
            )

        val ended = live.endSequenceEarly(instant(10))
        val plan = requireNotNull(plans.getPlan(PlanEntryId("early-plan")))

        assertEquals(SequenceExecutionStatus.ENDED_EARLY, ended.execution.status)
        assertEquals(PlanEntryStatus.FULFILLED, plan.status)
        assertEquals(started.execution.id, plan.fulfilledSequenceExecutionId)
        assertNull(plan.fulfilledActivityExecutionId)
        assertEquals(ended.execution.endedAt, plan.fulfilledAt)
        assertNull(plan.cancelledAt)
        assertNull(database.activeSessionDao().get())
        assertFalse(plans.isEngaged(plan.id))
        assertThrows(IllegalArgumentException::class.java) {
            live.startSequenceFromPlan(
                PlanEntryId("early-plan"),
                instant(20),
                instant(20),
                ZoneId.of("UTC"),
            )
        }
    }

    @Test
    fun sequencePlanReadRejectsNonterminalFulfillmentAndTimestampMismatch() {
        val plans = planRepository(ZoneId.of("UTC"))
        database.planEntryDao().insert(plan("running-fulfilled", sequence = "sequence"))
        val running =
            live.startSequenceFromPlan(
                PlanEntryId("running-fulfilled"),
                instant(0),
                instant(0),
                ZoneId.of("UTC"),
            )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE plan_entries SET status = 'FULFILLED', fulfilled_sequence_execution_id = ?, " +
                "fulfilled_at_ms = 1000 WHERE id = 'running-fulfilled'",
            arrayOf(running.execution.id.value),
        )
        assertThrows(IllegalArgumentException::class.java) {
            plans.getPlan(PlanEntryId("running-fulfilled"))
        }

        database.openHelper.writableDatabase.execSQL(
            "UPDATE plan_entries SET status = 'PLANNED', fulfilled_sequence_execution_id = NULL, " +
                "fulfilled_at_ms = NULL WHERE id = 'running-fulfilled'",
        )
        live.endSequenceEarly(instant(10))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE plan_entries SET fulfilled_at_ms = 11000 WHERE id = 'running-fulfilled'",
        )
        assertThrows(IllegalArgumentException::class.java) {
            plans.getPlan(PlanEntryId("running-fulfilled"))
        }
    }

    @Test
    fun failedPlanFulfillmentRollsBackEarlyEndChildTimelineCachesAndSession() {
        database.planEntryDao().insert(plan("early-rollback", sequence = "sequence"))
        val started =
            live.startSequenceFromPlan(
                PlanEntryId("early-rollback"),
                instant(0),
                instant(0),
                ZoneId.of("UTC"),
            )
        val occurrenceId = started.execution.currentOccurrenceId!!.value
        val executionBefore = database.sequenceExecutionDao().getAggregate(started.execution.id.value)
        val childBefore = database.activityExecutionDao().getAggregateByOccurrence(occurrenceId)
        val sessionBefore = database.activeSessionDao().get()
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_early_fulfillment BEFORE UPDATE ON plan_entries " +
                "WHEN OLD.id = 'early-rollback' AND NEW.status = 'FULFILLED' " +
                "BEGIN SELECT RAISE(ABORT, 'induced fulfillment failure'); END",
        )

        assertThrows(RuntimeException::class.java) { live.endSequenceEarly(instant(10)) }

        assertEquals(executionBefore, database.sequenceExecutionDao().getAggregate(started.execution.id.value))
        assertEquals(childBefore, database.activityExecutionDao().getAggregateByOccurrence(occurrenceId))
        assertEquals(sessionBefore, database.activeSessionDao().get())
        val failedPlan = requireNotNull(database.planEntryDao().getById("early-rollback"))
        assertEquals("PLANNED", failedPlan.status)
        assertNull(failedPlan.fulfilledSequenceExecutionId)
        assertNull(failedPlan.fulfilledAtMs)
    }

    @Test
    fun calendarMergesFloatingAndExactWithDstSafeExclusiveWindows() {
        val zone = ZoneId.of("America/New_York")
        val springDay = LocalDate.parse("2026-03-08")
        val lower = springDay.atStartOfDay(zone).toInstant()
        val upper = springDay.plusDays(1).atStartOfDay(zone).toInstant()
        assertEquals(
            23,
            java.time.Duration
                .between(lower, upper)
                .toHours(),
        )
        database.planEntryDao().insert(plan("floating", activity = "stopwatch", plannedDay = springDay.toString()))
        database.planEntryDao().insert(plan("lower", activity = "stopwatch", scheduledMs = lower.toEpochMilli()))
        database.planEntryDao().insert(plan("upper", activity = "stopwatch", scheduledMs = upper.toEpochMilli()))

        val projected = planRepository(zone).getDayPlans(springDay, springDay)
        assertEquals(setOf("floating", "lower"), projected.map { it.plan.id.value }.toSet())

        val fall = LocalDate.parse("2026-11-01")
        assertEquals(
            25,
            java.time.Duration
                .between(
                    fall.atStartOfDay(zone).toInstant(),
                    fall.plusDays(1).atStartOfDay(zone).toInstant(),
                ).toHours(),
        )
    }

    @Test
    fun requiredPlanIndexesExist() {
        val names =
            database.openHelper.readableDatabase.query("PRAGMA index_list(`plan_entries`)").use { cursor ->
                buildSet {
                    val index = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) add(cursor.getString(index))
                }
            }
        assertTrue(
            names.containsAll(
                setOf(
                    "plan_entries_status_planned_day",
                    "plan_entries_status_planned_week_start",
                    "plan_entries_status_planned_month",
                    "plan_entries_status_scheduled_instant",
                    "plan_entries_activity_snapshot_id",
                    "plan_entries_sequence_plan_snapshot_id",
                    "plan_entries_fulfilled_activity_execution_id",
                    "plan_entries_fulfilled_sequence_execution_id",
                ),
            ),
        )
    }

    @Test
    fun templatePlanCreationUpdateAndIdCollisionsAreTransactional() {
        seedTemplates()
        var activitySnapshot = 0
        var sequenceSnapshot = 0
        val repository =
            PlanRepository(
                database,
                { PlanEntryId("generated-plan") },
                ActivitySnapshotFactory(
                    { ActivitySnapshotId("activity-plan-snapshot-${++activitySnapshot}") },
                    { ActivitySnapshotFieldId("activity-plan-field") },
                    { ActivitySnapshotCategoryOptionId("activity-plan-option") },
                ),
                SequenceSnapshotFactory(
                    { SequenceSnapshotId("sequence-plan-snapshot-${++sequenceSnapshot}") },
                    { SequenceSnapshotFieldId("sequence-plan-field") },
                    { SequenceSnapshotCategoryOptionId("sequence-plan-option") },
                    { SequenceSnapshotNodeId("sequence-plan-node") },
                ),
                CurrentZoneIdProvider { ZoneId.of("UTC") },
            )
        val activity =
            repository.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanTarget.FloatingDay(LocalDate.parse("2026-08-20")),
                instant(1),
            )
        assertEquals("activity-plan-snapshot-1", activity.activitySnapshotId?.value)
        assertEquals(
            "activity-template",
            database.activitySnapshotDao().getById("activity-plan-snapshot-1")?.sourceTemplateId,
        )

        val currentTemplate = database.activityTemplateDao().getById("activity-template")!!
        database.activityTemplateDao().updateTemplate(
            currentTemplate.copy(name = "Updated", revision = 2, updatedAtMs = 2_000),
        )
        val updated = repository.updatePlanFromTemplate(activity.id, instant(2))
        assertEquals(2L, updated.sourceRevision)
        assertEquals("activity-plan-snapshot-2", updated.activitySnapshotId?.value)
        assertNull(database.activitySnapshotDao().getById("activity-plan-snapshot-1"))

        val sequence =
            PlanRepository(
                database,
                { PlanEntryId("sequence-generated-plan") },
                ActivitySnapshotFactory(
                    { ActivitySnapshotId("unused") },
                    { ActivitySnapshotFieldId("unused") },
                    { ActivitySnapshotCategoryOptionId("unused") },
                ),
                SequenceSnapshotFactory(
                    { SequenceSnapshotId("sequence-created") },
                    { SequenceSnapshotFieldId("sequence-field") },
                    { SequenceSnapshotCategoryOptionId("sequence-option") },
                    { SequenceSnapshotNodeId("sequence-node") },
                ),
                CurrentZoneIdProvider { ZoneId.of("UTC") },
            ).createSequencePlanFromTemplate(
                SequenceTemplateId("sequence-template"),
                PlanTarget.FloatingDay(LocalDate.parse("2026-08-20")),
                instant(3),
            )
        assertEquals("sequence-created", sequence.sequenceSnapshotId?.value)

        val beforeSnapshots = count("activity_snapshots")
        assertThrows(Exception::class.java) {
            repository.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanTarget.FloatingDay(LocalDate.parse("2026-08-21")),
                instant(4),
            )
        }
        assertEquals(beforeSnapshots, count("activity_snapshots"))
        assertEquals(1, count("plan_entries", "id = 'generated-plan'"))
    }

    @Test
    fun failedFulfillmentRollsBackActivityAndSequenceRuntime() {
        database.planEntryDao().insert(plan("activity-plan", activity = "stopwatch"))
        val activity =
            live.startActivityFromPlan(
                PlanEntryId("activity-plan"),
                instant(0),
                instant(0),
                ZoneId.of("UTC"),
            )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE plan_entries SET status = 'CANCELLED', cancelled_at_ms = 1, updated_at_ms = 1 WHERE id = 'activity-plan'",
        )

        assertThrows(IllegalStateException::class.java) { live.completeActiveActivity(instant(30)) }
        assertEquals("RUNNING", database.activityExecutionDao().getById(activity.id.value)?.status)
        assertEquals(
            "ACTIVITY",
            database
                .activeSessionDao()
                .get()
                ?.kind
                ?.name,
        )

        database.openHelper.writableDatabase.execSQL(
            "UPDATE plan_entries SET status = 'PLANNED', cancelled_at_ms = NULL, updated_at_ms = 1 WHERE id = 'activity-plan'",
        )
        live.completeActiveActivity(instant(30))
        database.planEntryDao().insert(plan("sequence-plan-rollback", sequence = "sequence"))
        val sequence =
            live.startSequenceFromPlan(
                PlanEntryId("sequence-plan-rollback"),
                instant(40),
                instant(40),
                ZoneId.of("UTC"),
            )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE plan_entries SET status = 'CANCELLED', cancelled_at_ms = 41000, updated_at_ms = 41000 " +
                "WHERE id = 'sequence-plan-rollback'",
        )

        assertThrows(IllegalStateException::class.java) {
            live.completeCurrentSequenceStep(sequence.execution.currentOccurrenceId!!, instant(50))
        }
        assertEquals("RUNNING", database.sequenceExecutionDao().getById(sequence.execution.id.value)?.status)
        assertEquals(
            "SEQUENCE",
            database
                .activeSessionDao()
                .get()
                ?.kind
                ?.name,
        )
    }

    @Test
    fun semanticPlanLinkCorruptionIsRejectedOnNormalReads() {
        database.planEntryDao().insert(plan("wrong-activity", activity = "timer"))
        val activity =
            live.startStandaloneTimedActivityFromSnapshot(
                ActivitySnapshotId("stopwatch"),
                instant(0),
                instant(0),
                ZoneId.of("UTC"),
            )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_executions SET plan_entry_id = 'wrong-activity' WHERE id = '${activity.id.value}'",
        )
        assertThrows(IllegalArgumentException::class.java) {
            database.activityExecutionDao().getAggregate(activity.id.value)
        }

        database.openHelper.writableDatabase.execSQL("DELETE FROM active_session")
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM activity_executions WHERE id = '${activity.id.value}'",
        )
        database.planEntryDao().insert(plan("wrong-sequence", sequence = "sequence-other"))
        val sequence =
            live.startSequenceFromSnapshot(
                SequenceSnapshotId("sequence"),
                instant(10),
                instant(10),
                ZoneId.of("UTC"),
            )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE sequence_executions SET plan_entry_id = 'wrong-sequence' WHERE id = '${sequence.execution.id.value}'",
        )
        assertThrows(IllegalArgumentException::class.java) {
            database.sequenceExecutionDao().getAggregate(sequence.execution.id.value)
        }

        database.openHelper.writableDatabase.execSQL("DELETE FROM active_session")
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM activity_executions WHERE sequence_execution_id = '${sequence.execution.id.value}'",
        )
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM sequence_executions WHERE id = '${sequence.execution.id.value}'",
        )
        database.planEntryDao().insert(plan("quick-a", activity = "no-live"))
        database.planEntryDao().insert(plan("quick-b", activity = "no-live"))
        live.completeNoLiveActivityFromPlan(PlanEntryId("quick-a"), instant(20), ZoneId.of("UTC"))
        val other = live.completeNoLiveActivityFromPlan(PlanEntryId("quick-b"), instant(21), ZoneId.of("UTC"))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE plan_entries SET fulfilled_activity_execution_id = '${other.id.value}' WHERE id = 'quick-a'",
        )
        assertThrows(IllegalArgumentException::class.java) {
            planRepository(ZoneId.of("UTC")).getPlan(PlanEntryId("quick-a"))
        }
    }

    @Test
    fun sourceLifecycleSoftDeleteAndSnapshotCollisionPreserveFrozenPlans() {
        seedTemplates()
        var snapshot = 0
        var planId = 0
        val plans =
            PlanRepository(
                database,
                { PlanEntryId("source-plan-${++planId}") },
                ActivitySnapshotFactory(
                    { ActivitySnapshotId("source-snapshot-${++snapshot}") },
                    { ActivitySnapshotFieldId("source-field") },
                    { ActivitySnapshotCategoryOptionId("source-option") },
                ),
                SequenceSnapshotFactory(
                    { SequenceSnapshotId("unused-sequence") },
                    { SequenceSnapshotFieldId("unused-field") },
                    { SequenceSnapshotCategoryOptionId("unused-option") },
                    { SequenceSnapshotNodeId("unused-node") },
                ),
                CurrentZoneIdProvider { ZoneId.of("UTC") },
            )
        val archivedPlan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanTarget.FloatingDay(LocalDate.parse("2026-08-20")),
                instant(1),
            )
        val purgedPlan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanTarget.FloatingDay(LocalDate.parse("2026-08-21")),
                instant(2),
            )
        val snapshotsBefore = count("activity_snapshots")
        val collisionRepository =
            PlanRepository(
                database,
                { PlanEntryId("snapshot-collision-plan") },
                ActivitySnapshotFactory(
                    { ActivitySnapshotId("stopwatch") },
                    { ActivitySnapshotFieldId("collision-field") },
                    { ActivitySnapshotCategoryOptionId("collision-option") },
                ),
                SequenceSnapshotFactory(
                    { SequenceSnapshotId("unused") },
                    { SequenceSnapshotFieldId("unused") },
                    { SequenceSnapshotCategoryOptionId("unused") },
                    { SequenceSnapshotNodeId("unused") },
                ),
                CurrentZoneIdProvider { ZoneId.of("UTC") },
            )
        assertThrows(Exception::class.java) {
            collisionRepository.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanTarget.FloatingDay(LocalDate.parse("2026-08-22")),
                instant(3),
            )
        }
        assertEquals(snapshotsBefore, count("activity_snapshots"))
        assertNull(database.planEntryDao().getById("snapshot-collision-plan"))
        database.activityTemplateDao().archive("activity-template", 3_000)
        assertThrows(IllegalArgumentException::class.java) {
            plans.updatePlanFromTemplate(archivedPlan.id, instant(4))
        }

        val execution = live.startActivityFromPlan(archivedPlan.id, instant(5), instant(5), ZoneId.of("UTC"))
        assertThrows(IllegalArgumentException::class.java) {
            plans.updatePlanFromTemplate(archivedPlan.id, instant(6))
        }
        live.completeActiveActivity(instant(7))
        assertEquals(1, database.activityExecutionDao().softDelete(execution.id.value, 8_000))
        assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(archivedPlan.id)?.status)

        database.openHelper.writableDatabase.execSQL("DELETE FROM activity_templates WHERE id = 'activity-template'")
        val retained = plans.getPlan(purgedPlan.id)!!
        assertNull(retained.sourceActivityTemplateId)
        assertEquals(1L, retained.sourceRevision)
        live.startActivityFromPlan(purgedPlan.id, instant(9), instant(9), ZoneId.of("UTC"))
        live.completeActiveActivity(instant(10))
        assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(purgedPlan.id)?.status)
    }

    @Test
    fun engagementAndCompletionSurviveDatabaseReopen() {
        database.close()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "plan-process-death.db"
        context.deleteDatabase(name)
        database =
            LifeTracingDatabase
                .builder(context, name)
                .allowMainThreadQueries()
                .build()
        LiveRuntimeTestFixtures(database).apply {
            seedSeries()
            activity("stopwatch", "STOPWATCH")
        }
        database.planEntryDao().insert(plan("persisted-plan", activity = "stopwatch"))
        live = liveRepository()
        val prepared =
            PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
                .getFocusedAction(PlanEntryId("persisted-plan"))
        val execution =
            live.startActivityFromPlan(
                prepared.identity,
                instant(0),
                instant(0),
                ZoneId.of("UTC"),
            )
        database.close()

        database =
            LifeTracingDatabase
                .builder(context, name)
                .allowMainThreadQueries()
                .build()
        live = liveRepository()
        val plans = planRepository(ZoneId.of("UTC"))
        assertEquals(PlanEntryStatus.PLANNED, plans.getPlan(PlanEntryId("persisted-plan"))?.status)
        assertTrue(plans.isEngaged(PlanEntryId("persisted-plan")))
        assertThrows(IllegalArgumentException::class.java) {
            plans.cancelPlan(PlanEntryId("persisted-plan"), instant(1))
        }
        val recovered = live.getActiveRuntime() as ActiveActivityRuntime
        assertEquals(execution.id, recovered.execution.id)
        assertEquals(PlanEntryId("persisted-plan"), recovered.execution.planEntryId)
        assertEquals(prepared.identity.activitySnapshotId, recovered.snapshot.id)
        assertEquals(live.getActiveSession(), recovered.session)
        live.completeActiveActivity(instant(2))
        assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(PlanEntryId("persisted-plan"))?.status)
        database.close()
        context.deleteDatabase(name)
        database =
            LifeTracingDatabase
                .inMemoryBuilder(context)
                .allowMainThreadQueries()
                .build()
    }

    @Test
    fun exactPlanIdentityRejectsRescheduleCancelAndSnapshotReplacementWithoutRuntimeWrites() {
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        var snapshot = 0
        val plans =
            planRepository(ZoneId.of("UTC")) {
                ActivitySnapshotId("stale-update-${++snapshot}")
            }
        database.planEntryDao().insert(plan("rescheduled", activity = "stopwatch"))
        val rescheduledAction = reads.getFocusedAction(PlanEntryId("rescheduled")).identity
        val rescheduled =
            plans.reschedulePlanEntry(
                rescheduledAction,
                PlanSchedule.FloatingDay(LocalDate.parse("2026-08-21")),
                instant(1),
            )
        assertThrows(StalePlanActionException::class.java) {
            live.startActivityFromPlan(rescheduledAction, instant(2), instant(2), ZoneId.of("UTC"))
        }

        database.planEntryDao().insert(plan("cancelled", activity = "no-live"))
        val cancelledAction = reads.getFocusedAction(PlanEntryId("cancelled")).identity
        val cancelled = plans.cancelPlan(cancelledAction, instant(1))
        assertThrows(StalePlanActionException::class.java) {
            live.completeNoLiveActivityFromPlan(cancelledAction, instant(2), ZoneId.of("UTC"))
        }

        seedTemplates()
        val sourcePlan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanSchedule.FloatingDay(LocalDate.parse("2026-08-22")),
                instant(1),
            )
        val sourceAction = reads.getFocusedAction(sourcePlan.id).identity
        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_templates SET name = 'Activity v2', revision = 2, updated_at_ms = 2000 " +
                "WHERE id = 'activity-template'",
        )
        val replaced = plans.updatePlanFromTemplate(sourceAction, instant(3))
        assertThrows(StalePlanActionException::class.java) {
            live.startActivityFromPlan(sourceAction, instant(4), instant(4), ZoneId.of("UTC"))
        }

        assertEquals(rescheduled, plans.getPlan(rescheduled.id))
        assertEquals(cancelled, plans.getPlan(cancelled.id))
        assertEquals(replaced, plans.getPlan(replaced.id))
        assertEquals(2L, replaced.sourceRevision)
        assertEquals(0, count("activity_executions", "plan_entry_id IS NOT NULL"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("activity-template")?.lastUsedAtMs)
    }

    @Test
    fun exactNoLiveCompletionCoexistsWithUnrelatedLiveSessionAndDuplicateIsStale() {
        val unrelated =
            live.startStandaloneTimedActivityFromSnapshot(
                ActivitySnapshotId("stopwatch"),
                instant(1),
                instant(1),
                ZoneId.of("UTC"),
            )
        val sessionBefore = live.getActiveSession()
        database.planEntryDao().insert(plan("quick-exact", activity = "no-live"))
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        val action = reads.getFocusedAction(PlanEntryId("quick-exact")).identity

        val completed = live.completeNoLiveActivityFromPlan(action, instant(2), ZoneId.of("UTC"))

        assertEquals(sessionBefore, live.getActiveSession())
        assertEquals(unrelated, database.activityExecutionDao().getAggregate(unrelated.id.value)?.toDomain())
        assertEquals(PlanEntryId("quick-exact"), completed.planEntryId)
        assertNull(completed.startedAt)
        assertNull(completed.activeDuration)
        assertEquals(PlanEntryStatus.FULFILLED, reads.getFocusedAction(PlanEntryId("quick-exact")).identity.status)
        assertThrows(StalePlanActionException::class.java) {
            live.completeNoLiveActivityFromPlan(action, instant(3), ZoneId.of("UTC"))
        }
        assertEquals(1, count("activity_executions", "plan_entry_id = 'quick-exact'"))
    }

    @Test
    fun exactSequenceStartLinksOnlyTheRootAndLeavesPlanPlannedEngaged() {
        database.planEntryDao().insert(plan("sequence-exact", sequence = "sequence"))
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        val action = reads.getFocusedAction(PlanEntryId("sequence-exact")).identity

        val state = live.startSequenceFromPlan(action, instant(1), instant(1), ZoneId.of("UTC"))
        val focused = reads.getFocusedAction(PlanEntryId("sequence-exact"))

        assertEquals(PlanEntryId("sequence-exact"), state.execution.planEntryId)
        assertTrue(state.children.values.all { it.planEntryId == null })
        assertEquals(PlanEntryStatus.PLANNED, focused.identity.status)
        assertTrue(focused.engaged)
    }

    @Test
    fun exactTimedActivityStartUsesFrozenSnapshotAndAdvancesSourceRecentOnlyOnSuccess() {
        seedTemplates()
        val plans = planRepository(ZoneId.of("UTC"))
        val plan =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanSchedule.FloatingDay(LocalDate.parse("2026-08-20")),
                instant(1),
            )
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        val prepared = reads.getFocusedAction(plan.id)

        val execution = live.startActivityFromPlan(prepared.identity, instant(2), instant(2), ZoneId.of("UTC"))
        val focused = reads.getFocusedAction(plan.id)

        assertEquals(prepared.identity.activitySnapshotId, execution.snapshotId)
        assertEquals(plan.id, execution.planEntryId)
        assertEquals(PlanEntryStatus.PLANNED, focused.identity.status)
        assertTrue(focused.engaged)
        assertEquals(2_000L, longValue("activity_template_user_state", "last_used_at_ms"))
    }

    @Test
    fun exactSourceChangeArchiveAndDeleteKeepPreparedFrozenPlansExecutable() {
        seedTemplates()
        var planIndex = 0
        var snapshotIndex = 0
        val plans =
            planRepository(
                ZoneId.of("UTC"),
                nextPlanEntryId = { PlanEntryId("diverged-${++planIndex}") },
                nextActivitySnapshotId = { ActivitySnapshotId("diverged-snapshot-${++snapshotIndex}") },
            )
        val created =
            (1L..3L).map { day ->
                plans.createActivityPlanFromTemplate(
                    ActivityTemplateId("activity-template"),
                    PlanSchedule.FloatingDay(LocalDate.of(2026, 8, 19).plusDays(day)),
                    instant(day),
                )
            }
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        val prepared = created.map { reads.getFocusedAction(it.id) }
        val snapshotIds = created.map { it.activitySnapshotId }

        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_templates SET name = 'Mutable v2', revision = 2, updated_at_ms = 4000 " +
                "WHERE id = 'activity-template'",
        )
        assertEquals(prepared[0].identity, reads.getFocusedAction(created[0].id).identity)
        val changed = live.startActivityFromPlan(prepared[0].identity, instant(4), instant(4), ZoneId.of("UTC"))
        assertEquals(snapshotIds[0], changed.snapshotId)
        assertEquals("Mutable v2", (live.getActiveRuntime() as ActiveActivityRuntime).snapshot.name)
        assertEquals(4_000L, database.activityTemplateDao().getUserState("activity-template")?.lastUsedAtMs)
        live.completeActiveActivity(instant(5))

        database.activityTemplateDao().archive("activity-template", 6_000)
        assertEquals(prepared[1].identity, reads.getFocusedAction(created[1].id).identity)
        val archived = live.startActivityFromPlan(prepared[1].identity, instant(7), instant(7), ZoneId.of("UTC"))
        assertEquals(snapshotIds[1], archived.snapshotId)
        assertEquals("Mutable v2", (live.getActiveRuntime() as ActiveActivityRuntime).snapshot.name)
        assertEquals(7_000L, database.activityTemplateDao().getUserState("activity-template")?.lastUsedAtMs)
        live.completeActiveActivity(instant(8))

        database.openHelper.writableDatabase.execSQL("DELETE FROM activity_templates WHERE id = 'activity-template'")
        assertEquals(prepared[2].identity, reads.getFocusedAction(created[2].id).identity)
        val deleted = live.startActivityFromPlan(prepared[2].identity, instant(9), instant(9), ZoneId.of("UTC"))
        assertEquals(snapshotIds[2], deleted.snapshotId)
        assertEquals("Activity", (live.getActiveRuntime() as ActiveActivityRuntime).snapshot.name)
        assertEquals(0, count("activity_template_user_state", "activity_template_id = 'activity-template'"))
        assertEquals(snapshotIds, created.map { plans.getPlan(it.id)?.activitySnapshotId })
        assertEquals(listOf(1L, 1L, 1L), created.map { plans.getPlan(it.id)?.sourceRevision })
    }

    @Test
    fun exactActivityRecentAndNoLiveFulfillmentFailuresRollbackEveryWrite() {
        seedTemplates()
        var planIndex = 0
        var snapshotIndex = 0
        val plans =
            planRepository(
                ZoneId.of("UTC"),
                nextPlanEntryId = { PlanEntryId("rollback-${++planIndex}") },
                nextActivitySnapshotId = { ActivitySnapshotId("rollback-snapshot-${++snapshotIndex}") },
            )
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        val timed =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanSchedule.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(1),
            )
        val timedBefore = plans.getPlan(timed.id)
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_plan_activity_recent BEFORE UPDATE ON activity_template_user_state " +
                "WHEN OLD.activity_template_id = 'activity-template' " +
                "BEGIN SELECT RAISE(ABORT, 'forced Plan Activity Recent failure'); END",
        )

        assertThrows(Exception::class.java) {
            live.startActivityFromPlan(
                reads.getFocusedAction(timed.id).identity,
                instant(2),
                instant(2),
                ZoneId.of("UTC"),
            )
        }
        assertEquals(0, count("activity_executions", "plan_entry_id = '${timed.id.value}'"))
        assertNull(database.activeSessionDao().get())
        assertEquals(timedBefore, plans.getPlan(timed.id))
        assertNull(database.activityTemplateDao().getUserState("activity-template")?.lastUsedAtMs)
        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_plan_activity_recent")

        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_templates SET time_tracking_mode = 'NO_LIVE_TRACKING', revision = 2, " +
                "updated_at_ms = 3000 WHERE id = 'activity-template'",
        )
        val quick =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanSchedule.FloatingDay(LocalDate.of(2026, 8, 21)),
                instant(3),
            )
        val quickBefore = plans.getPlan(quick.id)
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_plan_quick_fulfillment BEFORE UPDATE OF status ON plan_entries " +
                "WHEN OLD.id = '${quick.id.value}' AND NEW.status = 'FULFILLED' " +
                "BEGIN SELECT RAISE(ABORT, 'forced Plan fulfillment failure'); END",
        )

        assertThrows(Exception::class.java) {
            live.completeNoLiveActivityFromPlan(
                reads.getFocusedAction(quick.id).identity,
                instant(4),
                ZoneId.of("UTC"),
            )
        }
        assertEquals(0, count("activity_executions", "plan_entry_id = '${quick.id.value}'"))
        assertEquals(quickBefore, plans.getPlan(quick.id))
        assertNull(database.activityTemplateDao().getUserState("activity-template")?.lastUsedAtMs)
        assertNull(database.activeSessionDao().get())
    }

    @Test
    fun exactSequenceSessionFailureRollsBackRootChildrenOccurrencesIntervalsAndRecent() {
        seedTemplates()
        database.openHelper.writableDatabase.execSQL(
            "UPDATE sequence_snapshots SET source_template_id = 'sequence-template', source_revision = 1 " +
                "WHERE id = 'sequence'",
        )
        database.planEntryDao().insert(
            plan(
                "sequence-rollback",
                sequence = "sequence",
                sourceSequence = "sequence-template",
                sourceRevision = 1,
            ),
        )
        val plans = planRepository(ZoneId.of("UTC"))
        val before = plans.getPlan(PlanEntryId("sequence-rollback"))
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_plan_sequence_session BEFORE INSERT ON active_session " +
                "WHEN NEW.sequence_execution_id IS NOT NULL " +
                "BEGIN SELECT RAISE(ABORT, 'forced Plan Sequence session failure'); END",
        )

        assertThrows(Exception::class.java) {
            live.startSequenceFromPlan(
                reads.getFocusedAction(PlanEntryId("sequence-rollback")).identity,
                instant(2),
                instant(2),
                ZoneId.of("UTC"),
            )
        }

        assertEquals(0, count("sequence_executions", "plan_entry_id = 'sequence-rollback'"))
        assertEquals(0, count("activity_executions", "sequence_execution_id IS NOT NULL"))
        assertEquals(0, count("sequence_occurrences"))
        assertEquals(0, count("sequence_intervals"))
        assertNull(database.activeSessionDao().get())
        assertEquals(before, plans.getPlan(PlanEntryId("sequence-rollback")))
        assertNull(database.sequenceTemplateDao().getUserState("sequence-template")?.lastUsedAtMs)
    }

    @Test
    fun sourceBackedNoLivePreservesUnrelatedRuntimeAndSequenceRecentNeverMovesBackward() {
        seedTemplates()
        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_templates SET time_tracking_mode = 'NO_LIVE_TRACKING', updated_at_ms = 1000 " +
                "WHERE id = 'activity-template'",
        )
        var snapshotIndex = 0
        val plans =
            planRepository(ZoneId.of("UTC")) {
                ActivitySnapshotId("successful-quick-${++snapshotIndex}")
            }
        val quick =
            plans.createActivityPlanFromTemplate(
                ActivityTemplateId("activity-template"),
                PlanSchedule.FloatingDay(LocalDate.of(2026, 8, 20)),
                instant(1),
            )
        val unrelated =
            live.startStandaloneTimedActivityFromSnapshot(
                ActivitySnapshotId("stopwatch"),
                instant(2),
                instant(2),
                ZoneId.of("UTC"),
            )
        val sessionBefore = live.getActiveSession()
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        live.completeNoLiveActivityFromPlan(reads.getFocusedAction(quick.id).identity, instant(3), ZoneId.of("UTC"))
        assertEquals(sessionBefore, live.getActiveSession())
        assertEquals(unrelated, database.activityExecutionDao().getAggregate(unrelated.id.value)?.toDomain())
        assertEquals(3_000L, database.activityTemplateDao().getUserState("activity-template")?.lastUsedAtMs)
        assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(quick.id)?.status)
        live.completeActiveActivity(instant(4))

        database.openHelper.writableDatabase.execSQL(
            "UPDATE sequence_snapshots SET source_template_id = 'sequence-template', source_revision = 1 " +
                "WHERE id = 'sequence'",
        )
        database.planEntryDao().insert(
            plan(
                "sequence-recent-new",
                sequence = "sequence",
                sourceSequence = "sequence-template",
                sourceRevision = 1,
            ),
        )
        database.planEntryDao().insert(
            plan(
                "sequence-recent-old",
                sequence = "sequence",
                sourceSequence = "sequence-template",
                sourceRevision = 1,
            ),
        )
        live.startSequenceFromPlan(
            reads.getFocusedAction(PlanEntryId("sequence-recent-new")).identity,
            instant(12),
            instant(12),
            ZoneId.of("UTC"),
        )
        assertEquals(12_000L, database.sequenceTemplateDao().getUserState("sequence-template")?.lastUsedAtMs)
        live.endSequenceEarly(instant(13))
        live.startSequenceFromPlan(
            reads.getFocusedAction(PlanEntryId("sequence-recent-old")).identity,
            instant(5),
            instant(5),
            ZoneId.of("UTC"),
        )
        assertEquals(12_000L, database.sequenceTemplateDao().getUserState("sequence-template")?.lastUsedAtMs)
    }

    @Test
    fun exactMonthActivitySequenceAndNoLiveCommandsRejectWithoutMutation() {
        seedTemplates()
        val monthPlans =
            listOf(
                plan("month-timed", activity = "stopwatch", precision = "MONTH", month = "2026-08"),
                plan("month-quick", activity = "no-live", precision = "MONTH", month = "2026-08"),
                plan("month-sequence", sequence = "sequence", precision = "MONTH", month = "2026-08"),
            )
        monthPlans.forEach(database.planEntryDao()::insert)
        val identities =
            monthPlans.map {
                requireNotNull(database.planEntryDao().getById(it.id))
                    .toDomain()
                    .actionIdentity()
            }

        assertThrows(IllegalArgumentException::class.java) {
            live.startActivityFromPlan(identities[0], instant(1), instant(1), ZoneId.of("UTC"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            live.completeNoLiveActivityFromPlan(identities[1], instant(1), ZoneId.of("UTC"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            live.startSequenceFromPlan(identities[2], instant(1), instant(1), ZoneId.of("UTC"))
        }

        assertEquals(monthPlans, monthPlans.map { database.planEntryDao().getById(it.id) })
        assertEquals(0, count("activity_executions"))
        assertEquals(0, count("sequence_executions"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("activity-template")?.lastUsedAtMs)
        assertNull(database.sequenceTemplateDao().getUserState("sequence-template")?.lastUsedAtMs)
    }

    @Test
    fun exactLiveStartsRejectFinalSlotConflictWithoutChangingUnrelatedRuntime() {
        seedTemplates()
        database.openHelper.writableDatabase.execSQL(
            "UPDATE activity_snapshots SET source_template_id = 'activity-template', source_revision = 1 " +
                "WHERE id = 'timer'",
        )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE sequence_snapshots SET source_template_id = 'sequence-template', source_revision = 1 " +
                "WHERE id = 'sequence'",
        )
        database.planEntryDao().insert(
            plan(
                "blocked-activity",
                activity = "timer",
                sourceActivity = "activity-template",
                sourceRevision = 1,
            ),
        )
        database.planEntryDao().insert(
            plan(
                "blocked-sequence",
                sequence = "sequence",
                sourceSequence = "sequence-template",
                sourceRevision = 1,
            ),
        )
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        val activityAction = reads.getFocusedAction(PlanEntryId("blocked-activity")).identity
        val sequenceAction = reads.getFocusedAction(PlanEntryId("blocked-sequence")).identity
        val unrelated =
            live.startStandaloneTimedActivityFromSnapshot(
                ActivitySnapshotId("stopwatch"),
                instant(1),
                instant(1),
                ZoneId.of("UTC"),
            )
        val session = live.getActiveSession()

        assertThrows(com.alexandr5476.lifetracing.domain.LiveSessionConflictException::class.java) {
            live.startActivityFromPlan(
                activityAction,
                instant(2),
                instant(2),
                ZoneId.of("UTC"),
            )
        }
        assertThrows(com.alexandr5476.lifetracing.domain.LiveSessionConflictException::class.java) {
            live.startSequenceFromPlan(
                sequenceAction,
                instant(2),
                instant(2),
                ZoneId.of("UTC"),
            )
        }

        assertEquals(session, live.getActiveSession())
        assertEquals(unrelated, database.activityExecutionDao().getAggregate(unrelated.id.value)?.toDomain())
        assertEquals(0, count("activity_executions", "plan_entry_id IS NOT NULL"))
        assertEquals(0, count("sequence_executions", "plan_entry_id IS NOT NULL"))
        assertNull(database.activityTemplateDao().getUserState("activity-template")?.lastUsedAtMs)
        assertNull(database.sequenceTemplateDao().getUserState("sequence-template")?.lastUsedAtMs)
    }

    @Test
    fun exactNoLiveValuesUseOnlyFrozenFieldAndOptionIdentities() {
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(
                    "no-live-values",
                    "Values",
                    null,
                    "NO_LIVE_TRACKING",
                    null,
                    null,
                    null,
                    "activity-series",
                    false,
                    0,
                ),
                ActivitySnapshotSettingsEntity("no-live-values"),
                fields =
                    listOf(
                        snapshotField("zero", 0, "NUMBER", number = 0),
                        snapshotField("absent", 1, "NUMBER"),
                        snapshotField("explicit-missing", 2, "NUMBER", number = 5),
                        snapshotField("category", 3, "CATEGORY", option = "category-option"),
                        snapshotField("text", 4, "TEXT", text = "default text"),
                    ),
                options =
                    listOf(
                        ActivitySnapshotCategoryOptionEntity(
                            "category-option",
                            "category",
                            null,
                            0,
                            "Frozen option",
                            null,
                        ),
                    ),
            ),
        )
        database.planEntryDao().insert(plan("values-plan", activity = "no-live-values"))
        val reads = PlanReadRepository(database, CurrentZoneIdProvider { ZoneId.of("UTC") }, live)
        val action = reads.getFocusedAction(PlanEntryId("values-plan")).identity

        assertThrows(IllegalArgumentException::class.java) {
            live.completeNoLiveActivityFromPlan(
                action,
                instant(1),
                ZoneId.of("UTC"),
                valueOverrides =
                    listOf(
                        ActivityExecutionValueOverride(ActivitySnapshotFieldId("wrong-field"), null),
                    ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            live.completeNoLiveActivityFromPlan(
                action,
                instant(1),
                ZoneId.of("UTC"),
                valueOverrides =
                    listOf(
                        ActivityExecutionValueOverride(
                            ActivitySnapshotFieldId("category"),
                            CategoryExecutionValue(
                                ActivitySnapshotFieldId("category"),
                                ActivitySnapshotCategoryOptionId("wrong-option"),
                            ),
                        ),
                    ),
            )
        }
        assertEquals(0, count("activity_executions", "plan_entry_id = 'values-plan'"))

        val execution =
            live.completeNoLiveActivityFromPlan(
                action,
                instant(2),
                ZoneId.of("UTC"),
                valueOverrides =
                    listOf(
                        ActivityExecutionValueOverride(ActivitySnapshotFieldId("explicit-missing"), null),
                    ),
            )

        assertEquals(
            setOf(
                NumberExecutionValue(ActivitySnapshotFieldId("zero"), 0),
                CategoryExecutionValue(
                    ActivitySnapshotFieldId("category"),
                    ActivitySnapshotCategoryOptionId("category-option"),
                ),
                TextExecutionValue(ActivitySnapshotFieldId("text"), "default text"),
            ),
            execution.values.toSet(),
        )
        assertEquals(ActivitySnapshotId("no-live-values"), execution.snapshotId)
        assertEquals(PlanEntryStatus.FULFILLED, reads.getFocusedAction(PlanEntryId("values-plan")).identity.status)
    }

    private fun liveRepository(): LiveSessionRepository {
        var activity = 0
        var sequence = 0
        var occurrence = 0
        var interval = 0
        return LiveSessionRepository(
            database,
            { ActivityExecutionId("activity-${++activity}") },
            { ActivityExecutionPauseId("pause") },
            { SequenceExecutionId("sequence-${++sequence}") },
            { SequenceOccurrenceId("occurrence-${++occurrence}") },
            { SequenceIntervalId("interval-${++interval}") },
        )
    }

    private fun planRepository(
        zone: ZoneId,
        nextPlanEntryId: () -> PlanEntryId = { PlanEntryId("generated") },
        nextActivitySnapshotId: () -> ActivitySnapshotId = { ActivitySnapshotId("generated-activity") },
    ) = PlanRepository(
        database,
        nextPlanEntryId,
        ActivitySnapshotFactory(
            nextActivitySnapshotId,
            { ActivitySnapshotFieldId("generated-field") },
            { ActivitySnapshotCategoryOptionId("generated-option") },
        ),
        SequenceSnapshotFactory(
            { SequenceSnapshotId("generated-sequence") },
            { SequenceSnapshotFieldId("generated-sequence-field") },
            { SequenceSnapshotCategoryOptionId("generated-sequence-option") },
            { SequenceSnapshotNodeId("generated-node") },
        ),
        CurrentZoneIdProvider { zone },
    )

    private fun seedTemplates() {
        database.activityTemplateDao().insertAggregate(
            ActivityTemplateAggregateEntity(
                ActivityTemplateEntity(
                    "activity-template",
                    "Activity",
                    null,
                    "STOPWATCH",
                    null,
                    "activity-series",
                    1,
                    0,
                    0,
                    null,
                    null,
                ),
                ActivityTemplateSettingsEntity("activity-template"),
                userState = ActivityTemplateUserStateEntity("activity-template", null, null),
            ),
        )
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(
                    "sequence-template-step-snapshot",
                    "Sequence step",
                    null,
                    "STOPWATCH",
                    null,
                    "activity-template",
                    1,
                    "activity-series",
                    false,
                    0,
                ),
                ActivitySnapshotSettingsEntity("sequence-template-step-snapshot"),
            ),
        )
        database.sequenceTemplateDao().insertAggregate(
            SequenceTemplateAggregateEntity(
                SequenceTemplateEntity(
                    "sequence-template",
                    "Sequence",
                    null,
                    "sequence-series",
                    1,
                    0,
                    0,
                    null,
                    null,
                    "ACTIVE",
                ),
                SequenceTemplateSettingsEntity("sequence-template"),
                SequenceTemplateUserStateEntity("sequence-template", null, null),
                nodes =
                    listOf(
                        SequenceNodeEntity(
                            "sequence-template-step",
                            "sequence-template",
                            "STEP",
                            null,
                            0,
                            "sequence-template-step-snapshot",
                            null,
                        ),
                    ),
            ),
        )
    }

    private fun count(
        table: String,
        where: String = "1",
    ) = database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table` WHERE $where").use {
        check(it.moveToFirst())
        it.getInt(0)
    }

    private fun longValue(
        table: String,
        column: String,
    ) = database.openHelper.readableDatabase.query("SELECT `$column` FROM `$table`").use {
        check(it.moveToFirst())
        it.getLong(0)
    }

    private fun snapshotField(
        id: String,
        position: Int,
        type: String,
        number: Long? = null,
        option: String? = null,
        text: String? = null,
    ) = ActivitySnapshotFieldEntity(
        id,
        "no-live-values",
        null,
        position,
        id,
        null,
        type,
        null,
        if (type == "NUMBER") 0 else null,
        number,
        option,
        text,
        false,
    )

    private fun plan(
        id: String,
        activity: String? = null,
        sequence: String? = null,
        precision: String = "DAY",
        plannedDay: String? = if (precision == "DAY") "2026-08-20" else null,
        week: String? = null,
        month: String? = null,
        scheduledMs: Long? = null,
        creationZone: String? = null,
        sourceActivity: String? = null,
        sourceSequence: String? = null,
        sourceRevision: Long? = null,
    ) = PlanEntryEntity(
        id,
        if (activity != null) "ACTIVITY" else "SEQUENCE",
        sourceActivity,
        sourceSequence,
        sourceRevision,
        activity,
        sequence,
        precision,
        if (scheduledMs == null) plannedDay else null,
        week,
        month,
        scheduledMs,
        creationZone,
        "PLANNED",
        null,
        null,
        0,
        0,
        null,
        null,
    )

    private fun instant(seconds: Long) = Instant.ofEpochSecond(seconds)
}
