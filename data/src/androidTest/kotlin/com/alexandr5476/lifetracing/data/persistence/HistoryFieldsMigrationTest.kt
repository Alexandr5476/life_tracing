package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.HistoricalFieldChoiceRequired
import com.alexandr5476.lifetracing.domain.HistoricalFieldDecision
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceHistoryDraftOperation
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrection
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.StatisticsFieldId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class HistoryFieldsMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LifeTracingDatabase::class.java)
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "fields-migration-" + UUID.randomUUID()
    private val origin = Instant.parse("2020-01-01T22:30:00.123Z")
    private val execution = SequenceExecutionId("sequence-execution")
    private val template = ActivityTemplateId("activity-template")
    private val series = StatisticsSeriesId("activity-series")

    @After
    fun close() {
        context.deleteDatabase(name)
    }

    private fun <T> open(block: (LifeTracingDatabase) -> T): T {
        val db = LifeTracingDatabase.builder(context, name).allowMainThreadQueries().build()
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    private fun prepare15(): Map<String, List<List<String?>>> {
        val plan =
            historicalPlanV9(
                "sequence-plan",
                PlanTarget.Week(LocalDate.of(2019, 12, 30)),
                sequence = true,
                status = PlanEntryStatus.FULFILLED,
                execution = execution.value,
                fulfilledAt = origin.plusSeconds(110),
            )
        LifeTracingMigrationTestDatabaseFactory.createVersion9(helper, name).use { db ->
            db.execSQL("PRAGMA foreign_keys = ON")
            db.seedFrozenActivityV3()
            db.seedFrozenSequenceV6()
            db.seedStandaloneV4(origin.toEpochMilli())
            db.seedTerminalV7(origin.toEpochMilli())
            db.seedHistoricalPlanV9(plan)
            db.seedHistoricalPlanV9(
                historicalPlanV9(
                    "timed-plan",
                    PlanTarget.FloatingDay(LocalDate.of(2020, 1, 1)),
                    status = PlanEntryStatus.FULFILLED,
                    execution = "timed",
                    fulfilledAt = origin.plusSeconds(60),
                ),
            )
            db.execSQL("UPDATE activity_executions SET plan_entry_id = 'timed-plan' WHERE id = 'timed'")
            db.execSQL("UPDATE sequence_executions SET plan_entry_id = 'sequence-plan' WHERE id = 'sequence-execution'")
        }
        helper
            .runMigrationsAndValidate(
                name,
                HISTORY_ENDPOINT_VERSION,
                false,
                MIGRATION_9_10,
                MIGRATION_10_11,
                MIGRATION_11_12,
                MIGRATION_12_13,
                MIGRATION_13_14,
                MIGRATION_14_15,
            ).use { source ->
                source.execSQL("UPDATE activity_executions SET end_zone_id = 'Asia/Seoul' WHERE id = 'timed'")
                source.execSQL("UPDATE activity_execution_pauses SET comment='Break' WHERE id = 'pause'")
                source.execSQL("INSERT INTO continuous_measurement(id,idleSince) VALUES (1,90000)")
                return source.historicalPlanFacts()
            }
    }

    @Test
    fun populatedPreview16UpgradesWithoutInferringAnyReplacement() {
        prepare15()
        val facts =
            helper
                .runMigrationsAndValidate(name, HISTORY_FIELDS_VERSION, false, MIGRATION_15_16)
                .use { it.historicalPlanFacts() }
        val expected = facts.withHistoryFieldPreferenceDefault() + ("plan_activity_replacements" to emptyList())
        repeat(2) {
            open { db ->
                db.openHelper.readableDatabase.assertCurrentIntegrity()
                assertEquals(expected, db.openHelper.readableDatabase.historicalPlanFacts())
                val plan = requireNotNull(LifeTracingRepositories(db).plans.getPlan(PlanEntryId("timed-plan")))
                assertEquals("timed", plan.fulfilledActivityExecutionId?.value)
            }
        }
    }

    @Test
    fun populatedPreview15OpensWithoutRewritingFactsAndHistoricalFieldsReachOnlyEditedOccurrenceAfterReopen() {
        val original = prepare15().withHistoryFieldPreferenceDefault()
        val planId = PlanEntryId("sequence-plan")
        val before =
            open { db ->
                db.openHelper.readableDatabase.assertCurrentIntegrity()
                assertEquals(
                    original + ("activity_history_field_sets" to emptyList()) +
                        ("plan_activity_replacements" to emptyList()),
                    db.openHelper.readableDatabase.historicalPlanFacts(),
                )
                val store = LifeTracingRepositories(db)
                val source = requireNotNull(store.authoring.getActivityTemplate(template))
                val old = requireNotNull(store.history.getSequenceDetail(execution))
                val previous = source.toAuthoringDraft()
                val addition =
                    ActivityFieldDraft(
                        DraftIdentity.New("effort"),
                        3,
                        "Effort",
                        CustomFieldType.NUMBER,
                        displayPrecision = 0,
                        defaultNumberScaled = 0,
                    )
                val draft = previous.copy(name = "New name", fields = previous.fields + addition)

                fun save(candidate: ActivityTemplateDraft) =
                    store.authoring.saveActivityTemplate(
                        source.id,
                        source.revision,
                        candidate,
                        origin.plusSeconds(300),
                    )
                val review = assertThrows(HistoricalFieldChoiceRequired::class.java) { save(draft) }.review
                assertEquals(6, review.executionCount)
                val saved = save(draft.copy(historyDecision = HistoricalFieldDecision(review, mapOf("effort" to true))))
                val field = StatisticsFieldId.Activity(saved.fields.single { it.name == "Effort" }.id)
                val after = requireNotNull(store.history.getSequenceDetail(execution))
                assertEquals(old.intervals, after.intervals)
                assertNotEquals(old.updatedAt, after.updatedAt)
                assertTrue(after.occurrences.all { it.activity.title == "New name" })
                assertEquals(
                    6L,
                    store.statistics.numberFieldStatistics(series, field, StatisticsPeriod.AllTime).recordedCount,
                )
                Triple(field, after, requireNotNull(store.plans.getPlan(planId)))
            }
        val (field, detail, plan) = before
        val occurrence = detail.occurrences.single { it.repeatIteration == 2 }
        open { db ->
            val store = LifeTracingRepositories(db)
            assertEquals(detail, store.history.getSequenceDetail(execution))
            val child = requireNotNull(db.activityExecutionDao().getAggregate("child-2")).toDomain()
            val id = requireNotNull(occurrence.child).fields.single { it.name == "Effort" }.id
            val values = child.values.filterNot { it.snapshotFieldId == id } + NumberExecutionValue(id, 5000)
            val edit = SequenceTimelineEdit(stepValues = mapOf(occurrence.occurrenceId to values))
            val command =
                SequenceHistoryTimingCorrection(
                    detail.updatedAt,
                    timeline =
                        SequenceTimelineEdit(
                            operations = listOf(SequenceHistoryDraftOperation.Edit(edit)),
                        ),
                )
            store.sequenceHistoryCommands.correctTiming(execution, command, origin.plusSeconds(310))
            assertThrows(ConcurrentModificationException::class.java) {
                store.sequenceHistoryCommands.correctTiming(execution, command, origin.plusSeconds(311))
            }
        }
        open { db ->
            val store = LifeTracingRepositories(db)
            val result = requireNotNull(store.history.getSequenceDetail(execution))
            assertEquals(detail.intervals, result.intervals)
            assertEquals(plan, store.plans.getPlan(planId))
            assertEquals(detail.occurrences.dropLast(1), result.occurrences.dropLast(1))
            val target = result.occurrences.single { it.occurrenceId == occurrence.occurrenceId }
            val editedField = requireNotNull(target.child).fields.single { it.name == "Effort" }
            assertEquals(ActivityHistoryActualValue.Number(5000), editedField.actualValue)
            val stats = store.statistics.numberFieldStatistics(series, field, StatisticsPeriod.AllTime)
            assertEquals(6L, stats.recordedCount)
            assertEquals(BigInteger.valueOf(5000), stats.values.totalScaled)
            val facts = db.openHelper.readableDatabase.historicalPlanFacts()
            for (table in listOf(
                "activity_snapshots",
                "sequence_snapshots",
                "sequence_occurrences",
                "sequence_intervals",
                "activity_execution_pauses",
                "plan_entries",
                "continuous_measurement",
            )) {
                if (table == "activity_snapshots") {
                    assertTrue(facts.getValue(table).containsAll(original.getValue(table)))
                } else {
                    assertEquals(table, original.getValue(table), facts.getValue(table))
                }
            }
        }
    }
}
