package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivityEntryFieldReference
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityEntryValue
import com.alexandr5476.lifetracing.domain.ActivityEntryValueOverride
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatistics
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryItem
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class PreviewRepositoryTest {
    private val db =
        LifeTracingDatabase
            .inMemoryBuilder(
                ApplicationProvider.getApplicationContext<Context>(),
            ).allowMainThreadQueries()
            .build()
    private val repo = PreviewRepository(db)
    private val activities = ActivityCommandRepository.create(db)
    private val live = LiveSessionRepository.create(db)
    private val zone = ZoneOffset.UTC
    private val day = at(0).atZone(zone).toLocalDate()

    private fun at(seconds: Long) = Instant.ofEpochSecond(seconds)

    private fun reconcile(seconds: Long) = repo.reconcileMeasurement(at(seconds), "Потеря времени", zone)

    private fun toggle(
        value: Boolean,
        seconds: Long,
    ) = repo.setMeasurement(value, at(seconds), "Потеря времени", zone)

    private fun source(name: String) =
        ActivityEntrySource.OneOff(ActivitySnapshotDraft(name, null, TimeTrackingMode.STOPWATCH, null))

    private fun manual(
        name: String,
        start: Long,
        end: Long,
    ) = activities.addManualTimed(source(name), at(start), at(end), at(end), zone).id

    private fun daily(limit: Int = 50) =
        DailyReadRepository(
            db,
            CurrentZoneIdProvider {
                zone
            },
        ).getDaily(DailyQuery(day, at(80000), limit, zone)).completedHistory

    private fun correctGroup(
        item: ActivityHistoryItem,
        note: String,
        values: List<ActivityExecutionFieldValue>,
    ) {
        val fact = item.execution
        activities.correctHistory(
            fact.id,
            ActivityHistoryCorrection(
                fact.updatedAt,
                ActivityHistoryTimeCorrection.Timed(requireNotNull(fact.startedAt), requireNotNull(fact.completedAt)),
                fact.originalZoneId,
                values,
                note,
            ),
            fact.updatedAt.plusMillis(1),
        )
    }

    @After fun close() = db.close()

    @Test fun graceIncludesIdleMinuteAndManualFinishRestartsGrace() {
        assertFalse(repo.measurementEnabled())
        toggle(true, 10)
        reconcile(69)
        assertNull(live.getActiveRuntime())
        reconcile(70)
        val loss = live.getActiveRuntime() as ActiveActivityRuntime
        assertEquals(at(10), loss.execution.startedAt)
        assertEquals("Потеря времени", loss.snapshot.name)
        reconcile(71)
        assertEquals(loss.execution.id, (live.getActiveRuntime() as ActiveActivityRuntime).execution.id)
        live.completeActiveActivity(at(90))
        reconcile(149)
        assertNull(live.getActiveRuntime())
        reconcile(150)
        toggle(false, 160)
        assertNull(live.getActiveRuntime())
        assertFalse(repo.measurementEnabled())
        assertEquals(listOf(at(160), at(90)), daily().map { it.completedAt })
    }

    @Test fun recoveryAfterFiveHoursStopsAtLogicalDeadlineOnce() {
        toggle(true, 0)
        reconcile(25000)
        reconcile(26000)
        val fact = daily().single() as CompletedActivityHistoryRoot
        assertEquals(at(0), fact.startedAt)
        assertEquals(at(18000), fact.completedAt)
        assertNull(repo.measurementDeadline())
        assertFalse(repo.measurementEnabled())
    }

    @Test fun ordinaryPausedActivityAndReplacementNeverGetStoppedAsAutomatic() {
        toggle(true, 0)
        activities.startLive(source("A"), at(30), at(30), zone)
        live.pauseActiveActivity(ActivityExecutionPauseId("p"), at(40))
        reconcile(19000)
        assertEquals("A", (live.getActiveRuntime() as ActiveActivityRuntime).snapshot.name)
        toggle(false, 19001)
        assertNotNull(live.getActiveRuntime())
        live.completeActiveActivity(at(19010))
        toggle(true, 19020)
        reconcile(19081)
        val current = (live.getActiveRuntime() as ActiveActivityRuntime).execution
        activities.replaceLive(current, source("B"), at(19085))
        toggle(false, 19090)
        assertEquals("B", (live.getActiveRuntime() as ActiveActivityRuntime).snapshot.name)
    }

    @Test fun groupsRequireAdjacentUnownedFactsAndSummarizeFullSpanOnPartialPage() {
        val a = manual("A", 100, 130)
        val b = manual("B", 150, 190)
        val c = manual("C", 220, 230)
        assertThrows(IllegalArgumentException::class.java) { repo.group("skip", listOf(c, a), day) }
        repo.group("Trip", listOf(c, b), day)
        val root = daily(1).single() as CompletedActivityHistoryRoot
        assertEquals(at(150), root.group?.start)
        assertEquals(at(230), root.group?.end)
        assertEquals("Trip", root.group?.name)
        assertThrows(IllegalArgumentException::class.java) { repo.group("overlap", listOf(b, a), day) }
        assertEquals(3, daily().size)
        assertNull((daily().last() as CompletedActivityHistoryRoot).group)
        manual("Intervening", 200, 210)
        assertTrue(daily().filterIsInstance<CompletedActivityHistoryRoot>().all { it.group == null })
    }

    @Test fun nestedRangesCanBeCreatedInEitherDirectionAndCannotCrossOrExceedThreeLevels() {
        val ids = (1L..8L).map { manual("Leaf $it", it * 10, it * 10 + 1) }.reversed()
        val outer = repo.group("Outer", ids.subList(0, 6), day)
        val inner = repo.group("Inner", ids.subList(1, 3), day)
        val middle = repo.group("Middle", ids.subList(1, 5), day)
        assertEquals(
            listOf(outer.value, middle.value, inner.value),
            (daily()[1] as CompletedActivityHistoryRoot).groupPath.map { it.id },
        )
        assertThrows(IllegalArgumentException::class.java) { repo.group("Crossing", ids.subList(2, 6), day) }
        assertThrows(IllegalArgumentException::class.java) { repo.group("Fourth level", ids, day) }
        assertThrows(IllegalArgumentException::class.java) { repo.group("Duplicate", ids.subList(1, 3), day) }
        assertEquals(8, daily().size)
        assertEquals(
            3,
            repo.groupActivities
                .choices(CatalogRequest())
                .items.size,
        )
    }

    @Test fun groupUsesTheActualLastEndpointZoneAndReturnsItsOwnCommentEvenOnPartialPages() {
        val first =
            activities.addManualTimed(
                source("First"),
                at(10),
                at(20),
                at(20),
                java.time.ZoneId.of("Europe/Moscow"),
            )
        val last =
            activities.addManualTimed(
                source("Last"),
                at(30),
                at(40),
                at(40),
                java.time.ZoneId.of("Asia/Yekaterinburg"),
            )
        val groupId = repo.group("Journey", listOf(last.id, first.id), day)
        val item = requireNotNull(repo.groupDetails(groupId))
        correctGroup(item, "Take a break", emptyList())
        val header = requireNotNull((daily(1).single() as CompletedActivityHistoryRoot).group)
        assertEquals("Take a break", header.shortComment)
        assertEquals(first.originalZoneId, header.zoneId)
        assertEquals(last.originalZoneId, header.endZoneId)
        assertEquals(header.endZoneId, requireNotNull(repo.groupDetails(groupId)).execution.endZoneId)
    }

    @Test fun removingLatestMemberChangesGroupEndZoneAsWellAsItsInstant() {
        val first = manual("First", 10, 20)
        val middleZone = java.time.ZoneId.of("Asia/Yekaterinburg")
        val middle = activities.addManualTimed(source("Middle"), at(30), at(40), at(40), middleZone)
        val last =
            activities.addManualTimed(
                source("Last"),
                at(50),
                at(60),
                at(60),
                java.time.ZoneId.of("Europe/Moscow"),
            )
        val group = repo.group("Journey", listOf(last.id, middle.id, first), day)
        activities.softDeleteHistory(last.id, last.updatedAt, at(70))
        val updated = requireNotNull(repo.groupDetails(group))
        assertEquals(middle.completedAt, updated.execution.completedAt)
        assertEquals(middleZone, updated.execution.endZoneId)
        val header = requireNotNull((daily(1).single() as CompletedActivityHistoryRoot).group)
        assertEquals(middleZone, header.endZoneId)
        assertEquals(2, header.memberCount)
    }

    @Test fun correctingOnlyTheCommentPreservesUnknownOffsetAndGroupBounds() {
        val first = activities.addManualTimed(source("First"), at(10), at(20), at(20), zone)
        db.openHelper.writableDatabase.execSQL(
            "UPDATE activity_executions SET original_utc_offset_minutes = NULL WHERE id = ?",
            arrayOf(first.id.value),
        )
        val second = manual("Second", 30, 40)
        val group = repo.group("Journey", listOf(second, first.id), day)
        val before = requireNotNull(repo.groupDetails(group)).execution
        activities.correctHistory(
            first.id,
            ActivityHistoryCorrection(
                first.updatedAt,
                ActivityHistoryTimeCorrection.Timed(at(10), at(20)),
                zone,
                emptyList(),
                "Comment",
            ),
            at(50),
        )
        assertNull(requireNotNull(activities.getHistory(first.id)).execution.originalUtcOffsetMinutes)
        assertEquals(before, requireNotNull(repo.groupDetails(group)).execution)
    }

    @Test fun historyChoiceKeepsQuickInputAndSnapshotsAndDistinguishesAnAbsentFactFromZero() {
        val amount =
            ActivityFieldDraft(
                DraftIdentity.New("amount"),
                0,
                "Amount",
                CustomFieldType.NUMBER,
                displayPrecision = 0,
                isMainValue = true,
                defaultNumberScaled = 0,
            )
        val park = ActivityCategoryOptionDraft(DraftIdentity.New("park"), 0, "Park")
        val route =
            ActivityFieldDraft(
                DraftIdentity.New("route"),
                1,
                "Route",
                CustomFieldType.CATEGORY,
                defaultCategoryOption = park.identity,
                categoryOptions = listOf(park),
            )
        val author = TemplateAuthoringRepository(db, TemplateAuthoringIds.random())
        val input =
            ActivityTemplateDraft("Walk", null, TimeTrackingMode.STOPWATCH, null, fields = listOf(amount, route))
        val template = author.createActivityTemplate(input, createdAt = at(1))
        val source = ActivityEntrySource.Template(template.id)
        val record = activities.addManualTimed(source, at(10), at(20), at(21), zone)
        val routeField = template.fields.last()
        val missing =
            ActivityEntryValueOverride(ActivityEntryFieldReference.Template(routeField.id), ActivityEntryValue.Missing)
        activities.addManualTimed(source, at(30), at(40), at(41), zone, listOf(missing))
        val roots = daily().filterIsInstance<CompletedActivityHistoryRoot>()
        assertEquals(2, roots.size)
        assertTrue(roots.all { it.highlight?.actual == ActivityHistoryActualValue.Number(0) })
        val before = template.toAuthoringDraft()
        val selected = before.copy(historyField = before.fields.last().identity)
        val updated = author.saveActivityTemplate(template.id, template.revision, selected, at(50))
        assertEquals(template.copy(historyFieldId = routeField.id), updated)
        assertEquals(updated, author.getActivityTemplate(template.id))
        assertThrows(ConcurrentModificationException::class.java) {
            author.saveActivityTemplate(template.id, template.revision, before, at(51))
        }
        val after = daily().filterIsInstance<CompletedActivityHistoryRoot>()
        assertNull(after.first().highlight)
        val actual = requireNotNull(after.last().highlight)
        assertEquals("Route", actual.name)
        assertEquals("Park", (actual.actual as ActivityHistoryActualValue.Category).label)
        assertEquals(roots, after.map { it.copy(highlight = roots.first().highlight) })
        assertEquals(record, activities.getHistory(record.id)?.execution)
        assertEquals(actual, HistoryReadRepository(db).getActivityDetail(record.id)?.root?.highlight)
    }

    @Test fun oneOffGroupReopensWithFieldsAndCountsItsSpanOnlyInSeries() {
        val ids = listOf(manual("Second", 30, 40), manual("First", 10, 20))
        val note = ActivityFieldDraft(DraftIdentity.New("note"), 0, "Place", CustomFieldType.TEXT)
        val input = ActivityTemplateDraft("Trip", null, TimeTrackingMode.NO_LIVE_TRACKING, null, fields = listOf(note))
        val draft = repo.groupActivities.prepare(input)
        val field = draft.snapshot.fields.single()
        val submission =
            draft.copy(
                saveToLibrary = false,
                values = listOf(TextExecutionValue(field.id, "Park")),
                comment = "Family",
            )
        val id = repo.group(submission, ids, day)
        val opened = requireNotNull(PreviewRepository(db).groupDetails(id))
        assertNull(opened.snapshot.sourceTemplateId)
        assertEquals("Family", opened.snapshot.shortComment)
        assertEquals("Park", (opened.execution.values.single() as TextExecutionValue).value)
        assertEquals(Duration.ofSeconds(30), opened.execution.activeDuration)
        assertEquals("Trip", (daily(1).single() as CompletedActivityHistoryRoot).group?.name)
        val available = repo.groupActivities.choices(CatalogRequest())
        assertTrue(available.items.isEmpty())
        assertNull(live.getActiveRuntime())
        val bucket = ActivityExecutionStatistics.ONE_OFF_BUCKET_ID.value
        val totals = db.statisticsDao().global(null, null, bucket)
        assertEquals(3L, totals.executionCount)
        assertEquals(20_000L, totals.totalTrackedMs)
        val series = requireNotNull(db.statisticsDao().oneOffAggregate(bucket, null, null))
        assertEquals(3L, series.executionCount)
        assertEquals(50_000L, series.totalDurationMs)
    }

    @Test fun groupDraftCommitsActualsWithoutStartingOrLeakingCancelledTemplates() {
        val ids = listOf(manual("Second", 30, 40), manual("First", 10, 20))
        val draft =
            repo.groupActivities.prepare(
                ActivityTemplateDraft(
                    "Check",
                    "Default",
                    TimeTrackingMode.NO_LIVE_TRACKING,
                    null,
                    fields =
                        listOf(
                            ActivityFieldDraft(
                                DraftIdentity.New("pages"),
                                0,
                                "Pages",
                                CustomFieldType.NUMBER,
                                displayPrecision = 0,
                                defaultNumberScaled = 1000,
                            ),
                        ),
                ),
            )
        assertTrue(
            repo.groupActivities
                .choices(CatalogRequest())
                .items
                .isEmpty(),
        )
        val value =
            com.alexandr5476.lifetracing.domain
                .NumberExecutionValue(
                    draft.snapshot.fields
                        .single()
                        .id,
                    0,
                )
        val submitted = draft.copy(values = listOf(value), comment = "Actual")
        val id = repo.group(submitted, ids, day)
        val saved = requireNotNull(repo.groupDetails(id))
        assertEquals("Actual", saved.snapshot.shortComment)
        assertEquals(Duration.ofSeconds(30), saved.execution.activeDuration)
        assertEquals(
            listOf(
                value.copy(
                    snapshotFieldId =
                        saved.snapshot.fields
                            .single()
                            .id,
                ),
            ),
            saved.execution.values,
        )
        assertEquals(null, db.activeSessionDao().get())
        assertThrows(IllegalArgumentException::class.java) { repo.group(submitted, ids, day) }
        assertEquals(
            1,
            repo.groupActivities
                .choices(CatalogRequest())
                .items.size,
        )
        val original = repo.groupActivities.prepare(requireNotNull(saved.snapshot.sourceTemplateId))
        assertEquals("Default", original.comment)
        assertEquals(
            1000L,
            original.snapshot.fields
                .single()
                .defaultNumberScaled,
        )
    }

    @Test fun reassignmentOfTheGroupItselfKeepsDerivedTimeEvenForAnUntimedTemplate() {
        val ids = listOf(manual("Last", 30, 40), manual("First", 10, 20))
        val group = repo.group("Journey", ids, day)
        val before = requireNotNull(repo.groupDetails(group))
        val members = ids.map(activities::getHistory)
        val walk =
            TemplateAuthoringRepository(db, TemplateAuthoringIds.random()).createActivityTemplate(
                ActivityTemplateDraft("Walk", "Template", TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = at(1),
            )
        val selected = repo.groupActivities.prepare(walk.id)
        val command =
            ActivityHistoryCorrection(
                before.execution.updatedAt,
                ActivityHistoryTimeCorrection.Timed(at(10), at(40)),
                zone,
                selected.values,
                "Together",
                replacement = selected.snapshot,
            )
        val now = before.execution.updatedAt.plusSeconds(1)
        assertThrows(IllegalArgumentException::class.java) {
            activities.correctHistory(
                group,
                command.copy(time = ActivityHistoryTimeCorrection.Timed(at(11), at(40))),
                now,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            activities.softDeleteHistory(group, before.execution.updatedAt, now)
        }
        assertEquals(before, repo.groupDetails(group))
        activities.correctHistory(group, command, now)
        val result = requireNotNull(repo.groupDetails(group))
        assertEquals(group, result.execution.id)
        assertEquals(walk.id, result.snapshot.sourceTemplateId)
        assertEquals(walk.statisticsSeriesId, result.execution.statisticsSeriesId)
        assertEquals("Together", result.snapshot.shortComment)
        assertEquals(TimeTrackingMode.STOPWATCH, result.snapshot.timeTrackingMode)
        assertTrue(result.snapshot.locallyModified)
        assertEquals(members, ids.map(activities::getHistory))
        val roots = daily().filterIsInstance<CompletedActivityHistoryRoot>()
        assertEquals(ids, roots.map { it.executionId })
        val header = requireNotNull(roots.map { it.group }.distinct().single())
        assertEquals(group.value, header.id)
        assertEquals("Walk", header.name)
        assertEquals(at(10), header.start)
        assertEquals(at(40), header.end)
        val stats = db.statisticsDao()
        val single = stats.activitySeriesAggregates(walk.statisticsSeriesId.value, null, null).single()
        assertEquals(30_000L, single.totalDurationMs)
        val global = stats.global(null, null, ActivityExecutionStatistics.ONE_OFF_BUCKET_ID.value)
        assertEquals(20_000L, global.totalTrackedMs)
        assertEquals(3L, global.executionCount)
        assertNull(live.getActiveRuntime())
    }

    @Test fun groupAndMemberShareSeriesWithEditableFrozenValuesAndSingleGlobalTime() {
        val authoring = TemplateAuthoringRepository(db, TemplateAuthoringIds.random())
        val template =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Reading",
                    "Inherited",
                    TimeTrackingMode.STOPWATCH,
                    null,
                    fields =
                        listOf(
                            ActivityFieldDraft(
                                DraftIdentity.New("note"),
                                0,
                                "Book",
                                CustomFieldType.TEXT,
                                defaultText = "First",
                            ),
                        ),
                ),
                createdAt = at(1),
            )
        val source = ActivityEntrySource.Template(template.id)
        val first = activities.addManualTimed(source, at(10), at(20), at(20), zone)
        val second = activities.addManualTimed(source, at(30), at(40), at(40), zone)
        val id = repo.group("", listOf(second.id, first.id), day, template.id)
        val item = requireNotNull(repo.groupDetails(id))
        assertEquals(template.id, item.snapshot.sourceTemplateId)
        assertEquals("Inherited", item.snapshot.shortComment)
        assertEquals("First", (item.execution.values.single() as TextExecutionValue).value)
        correctGroup(
            item,
            "Together",
            listOf(
                TextExecutionValue(
                    item.snapshot.fields
                        .single()
                        .id,
                    "Second",
                ),
            ),
        )
        val saved = requireNotNull(repo.groupDetails(id))
        assertEquals("Together", saved.snapshot.shortComment)
        assertEquals("Second", (saved.execution.values.single() as TextExecutionValue).value)
        assertEquals("Inherited", requireNotNull(activities.getHistory(first.id)).snapshot.shortComment)
        val aggregate =
            db
                .statisticsDao()
                .activitySeriesAggregates(
                    template.statisticsSeriesId.value,
                    null,
                    null,
                ).single()
        assertEquals(3L, aggregate.executionCount)
        assertEquals(50_000L, aggregate.totalDurationMs)
        val global = db.statisticsDao().global(null, null, ActivityExecutionStatistics.ONE_OFF_BUCKET_ID.value)
        assertEquals(3L, global.executionCount)
        assertEquals(20_000L, global.totalTrackedMs)

        activities.correctHistory(
            first.id,
            ActivityHistoryCorrection(
                first.updatedAt,
                ActivityHistoryTimeCorrection.Timed(at(5), at(20)),
                zone,
                first.values,
                "Inherited",
            ),
            at(50),
        )
        assertEquals(at(5), requireNotNull(repo.groupDetails(id)).execution.startedAt)
        assertEquals(
            60_000L,
            db
                .statisticsDao()
                .activitySeriesAggregates(
                    template.statisticsSeriesId.value,
                    null,
                    null,
                ).single()
                .totalDurationMs,
        )
        val intervening = manual("Break", 21, 25)
        assertEquals(
            2L,
            db
                .statisticsDao()
                .activitySeriesAggregates(
                    template.statisticsSeriesId.value,
                    null,
                    null,
                ).single()
                .executionCount,
        )
        activities.softDeleteHistory(intervening, at(25), at(60))
        assertEquals(
            3L,
            db
                .statisticsDao()
                .activitySeriesAggregates(
                    template.statisticsSeriesId.value,
                    null,
                    null,
                ).single()
                .executionCount,
        )
    }
}
