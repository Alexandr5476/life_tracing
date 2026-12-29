package com.alexandr5476.lifetracing.data.persistence

import androidx.test.core.app.ApplicationProvider
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.PlanSourceState
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WeekPlanQuery
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ActivityIdentityTest {
    private lateinit var database: LifeTracingDatabase
    private lateinit var store: LifeTracingRepositories
    private val day = LocalDate.parse("2026-12-21")
    private val zone = ZoneOffset.UTC
    private val start = day.atStartOfDay(zone).toInstant()

    @Before
    fun setUp() {
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext())
                .allowMainThreadQueries()
                .build()
        store = LifeTracingRepositories(database)
    }

    @After
    fun close() = database.close()

    @Test
    fun renamedCyrillicSourceIsFindableInAllPickersByLiteralCaseInsensitiveSubstring() {
        val name = "Ходьба ? [1]*_%"
        val old =
            store.authoring.createActivityTemplate(
                ActivityTemplateDraft("Идёт", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = start,
            )
        val same =
            store.authoring.createActivityTemplate(
                ActivityTemplateDraft("Ходьба а 122", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = start,
            )
        val saved =
            store.authoring.saveActivityTemplate(
                old.id,
                old.revision,
                old.toAuthoringDraft().copy(name = name),
                at(1),
            )
        val expected = listOf(saved.id.value)
        for (query in listOf("ходьба ?", "оДьБа ?", "[1]*_%", "?", "*", "[")) {
            assertEquals(query, expected, store.library.search(query).map { it.id.value })
            assertEquals(
                query,
                expected,
                store.preview.groupActivities
                    .choices(CatalogRequest(CatalogLocation(query)))
                    .items
                    .map { it.id.value },
            )
            assertEquals(
                query,
                expected,
                store.library
                    .choices(
                        CatalogRequest(CatalogLocation(query), LibraryKindFilter.ALL, 10),
                    ).items
                    .map {
                        it.id.value
                    },
            )
        }
        assertEquals(
            setOf(old.id.value, same.id.value),
            store.library
                .search("хОдЬбА")
                .map { it.id.value }
                .toSet(),
        )
        assertTrue(store.library.search("идёт").isEmpty())
    }

    @Test
    fun renameUsesSourceIdentityAcrossPlansActiveHistoryGroupsAndStatisticsWithoutRewritingSnapshots() {
        val draft = ActivityTemplateDraft("Идёт", "Frozen", TimeTrackingMode.STOPWATCH, null)
        val template = store.authoring.createActivityTemplate(draft, createdAt = start)
        val independent = store.authoring.createActivityTemplate(draft, createdAt = start)
        val source = ActivityEntrySource.Template(template.id)
        val first = store.activityCommands.addManualTimed(source, at(10), at(20), at(20), zone)
        val second = store.activityCommands.addManualTimed(source, at(30), at(40), at(40), zone)
        val group = store.preview.group("", listOf(second.id, first.id), day, template.id)
        val other =
            store.activityCommands.addManualTimed(
                ActivityEntrySource.Template(independent.id),
                at(50),
                at(60),
                at(60),
                zone,
            )
        val plan = store.plans.createActivityPlanFromTemplate(template.id, PlanTarget.FloatingDay(day), at(70))
        val active = store.library.startActivityFromTemplate(template.id, at(80), at(80), zone)
        val original = database.activitySnapshotDao().getAggregate(first.snapshotId.value)
        val updated =
            store.authoring.saveActivityTemplate(
                template.id,
                template.revision,
                template.toAuthoringDraft().copy(name = "Ходьба"),
                at(90),
            )
        val fresh = LifeTracingRepositories(database)
        assertEquals(
            "Ходьба",
            fresh.history
                .getActivityDetail(first.id)
                ?.root
                ?.title,
        )
        assertEquals(
            "Ходьба",
            fresh.preview
                .groupDetails(group)
                ?.snapshot
                ?.name,
        )
        assertEquals(
            "Идёт",
            fresh.history
                .getActivityDetail(other.id)
                ?.root
                ?.title,
        )
        val live = fresh.live.getActiveRuntime() as ActiveActivityRuntime
        assertEquals("Ходьба", live.snapshot.name)
        assertEquals(active, live.execution)
        val calendar =
            fresh.planReads
                .getWeek(WeekPlanQuery(day, day, at(100), zone))
                .selectedDayPlans
                .single()
        assertEquals("Ходьба", calendar.title)
        assertEquals(PlanSourceState.CURRENT, calendar.sourceState)
        assertEquals(
            "Ходьба",
            fresh.daily
                .getDaily(DailyQuery(day, at(100), 8, zone))
                .dayPlans
                .single()
                .snapshot.title,
        )
        assertEquals(plan, fresh.plans.getPlan(plan.id))
        assertEquals(template.statisticsSeriesId, updated.statisticsSeriesId)
        assertEquals(template.revision, updated.revision)
        assertEquals(
            "Ходьба",
            fresh.statistics
                .seriesCatalog()
                .single { it.id == template.statisticsSeriesId }
                .displayName,
        )
        assertEquals(
            template.id.value,
            fresh.library
                .search("Ходьба")
                .single()
                .id.value,
        )
        assertTrue(fresh.library.search("Идёт").none { it.id.value == template.id.value })
        assertEquals(original, database.activitySnapshotDao().getAggregate(first.snapshotId.value))
        assertEquals(first, fresh.activityCommands.getHistory(first.id)?.execution)
        fresh.library.archiveActivityTemplate(template.id, at(110))
        assertEquals(
            "Ходьба",
            fresh.history
                .getActivityDetail(first.id)
                ?.root
                ?.title,
        )
    }

    @Test
    fun unchangedAndCorrectedCommandsReturnTheSameSourceTitleAsReopeningHistory() {
        val template =
            store.authoring.createActivityTemplate(
                ActivityTemplateDraft("Walking", "Original", TimeTrackingMode.STOPWATCH, null),
                createdAt = start,
            )
        val fact =
            store.activityCommands.addManualTimed(
                ActivityEntrySource.Template(template.id),
                at(10),
                at(20),
                at(20),
                zone,
            )
        store.authoring.saveActivityTemplate(
            template.id,
            template.revision,
            template.toAuthoringDraft().copy(name = "Walk"),
            at(30),
        )
        val unchanged =
            ActivityHistoryCorrection(
                fact.updatedAt,
                ActivityHistoryTimeCorrection.Timed(at(10), at(20)),
                zone,
                emptyList(),
                "Original",
            )
        val same = store.activityCommands.correctHistory(fact.id, unchanged, at(40))
        assertEquals(store.activityCommands.getHistory(fact.id), same)
        val changed = store.activityCommands.correctHistory(fact.id, unchanged.copy(shortComment = "New"), at(50))
        assertEquals("Walk", changed.snapshot.name)
        assertEquals(store.activityCommands.getHistory(fact.id), changed)
        val raw = database.activitySnapshotDao().getAggregate(changed.snapshot.id.value)
        assertEquals("Walking", raw?.snapshot?.name)
    }

    private fun at(seconds: Long): Instant = start.plusSeconds(seconds)
}
