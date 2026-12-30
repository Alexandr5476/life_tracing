package com.alexandr5476.lifetracing

import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.alexandr5476.lifetracing.daily.DailyAction
import com.alexandr5476.lifetracing.daily.DailyLoadState
import com.alexandr5476.lifetracing.data.persistence.ActivityCommandRepository
import com.alexandr5476.lifetracing.data.persistence.DailyReadRepository
import com.alexandr5476.lifetracing.data.persistence.HistoryReadRepository
import com.alexandr5476.lifetracing.data.persistence.LibraryRepository
import com.alexandr5476.lifetracing.data.persistence.LiveSessionRepository
import com.alexandr5476.lifetracing.data.persistence.PlanReadRepository
import com.alexandr5476.lifetracing.data.persistence.PlanRepository
import com.alexandr5476.lifetracing.data.persistence.SequenceHistoryCommandRepository
import com.alexandr5476.lifetracing.data.persistence.StatisticsRepository
import com.alexandr5476.lifetracing.data.persistence.TemplateAuthoringRepository
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryQuery
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.FocusedPlanAction
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.HistoryDateRange
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.PlanActivityRowMetadata
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanSchedule
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateSettings
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TagId
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import com.alexandr5476.lifetracing.editor.SequenceDropDestination
import com.alexandr5476.lifetracing.editor.SequenceEditorInputKey
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorLoad
import com.alexandr5476.lifetracing.editor.inputIsInvalid
import com.alexandr5476.lifetracing.editor.inputText
import com.alexandr5476.lifetracing.editor.readyDraft
import com.alexandr5476.lifetracing.history.ActivityHistoryMutationAction
import com.alexandr5476.lifetracing.history.ActivityHistoryMutationController
import com.alexandr5476.lifetracing.history.ActivityHistoryMutationIssue
import com.alexandr5476.lifetracing.history.HistoryAction
import com.alexandr5476.lifetracing.history.HistoryController
import com.alexandr5476.lifetracing.history.HistoryDetailLoad
import com.alexandr5476.lifetracing.history.HistoryRootsLoad
import com.alexandr5476.lifetracing.history.ManualActivityEntryAction
import com.alexandr5476.lifetracing.history.ManualActivityEntryController
import com.alexandr5476.lifetracing.history.ManualEntryCommand
import com.alexandr5476.lifetracing.history.ManualEntryLoad
import com.alexandr5476.lifetracing.history.SequenceHistoryMutationController
import com.alexandr5476.lifetracing.launcher.LauncherCommandState
import com.alexandr5476.lifetracing.launcher.PreflightHandle
import com.alexandr5476.lifetracing.launcher.PreflightScheduler
import com.alexandr5476.lifetracing.launcher.StartActivityRouteSession
import com.alexandr5476.lifetracing.library.LibraryLoad
import com.alexandr5476.lifetracing.plan.PlanExecutionController
import com.alexandr5476.lifetracing.runtime.RuntimeDeadlineIntentCodec
import com.alexandr5476.lifetracing.runtime.inDisposableRuntime
import com.alexandr5476.lifetracing.ui.onLazyNode
import com.alexandr5476.lifetracing.ui.planControl
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.showHistoryDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

class MainActivityRouteSessionTest {
    private val composeTestRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules = composeTestRule.inDisposableRuntime()

    private fun deviceBack() =
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }

    private fun openManualEntry() {
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.day_add_record))
            .revealInViewport()
            .performClick()
    }

    private fun findManualTemplate(name: String) {
        val rule = composeTestRule
        rule.waitUntil(5_000) { rule.activity.manualActivityEntryRouteSessions.activeSession != null }
        val controller = requireNotNull(rule.activity.manualActivityEntryRouteSessions.activeSession).controller
        while (true) {
            rule.waitUntil(5_000) {
                controller.state.value.catalog is com.alexandr5476.lifetracing.history.ManualEntryLoad.Content
            }
            if (rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()) return
            val page = controller.state.value.catalogPageNumber
            check(controller.state.value.canLoadMore) { "Template $name missing from catalog after page $page" }
            rule.onNodeWithTag("manual-history-load-more").revealInViewport().performClick()
            rule.waitUntil(5_000) { controller.state.value.catalogPageNumber > page }
        }
    }

    private fun openLibraryCreation(resource: Int) {
        composeTestRule
            .onNodeWithContentDescription(
                composeTestRule.activity.getString(R.string.library_create),
            ).revealInViewport()
            .performClick()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(resource)).performClick()
    }

    private fun refreshToday() {
        composeTestRule.runOnUiThread {
            LifeTracingRuntimeGraph
                .from(
                    composeTestRule.activity,
                ).dailyController
                .dispatch(com.alexandr5476.lifetracing.daily.DailyAction.Today)
        }
    }

    @Test
    fun sequenceHistorySessionAndCommittedRefreshGateSurviveActivityRecreation() =
        sequenceHistoryRecreation(childDeletion = false)

    @Test
    fun sequenceChildDeletionSessionAndCommittedRefreshGateSurviveActivityRecreation() =
        sequenceHistoryRecreation(childDeletion = true)

    @Test
    fun sequenceStructuralSessionAndCommittedRefreshGateSurviveActivityRecreation() =
        sequenceHistoryRecreation(childDeletion = false, structural = true)

    private fun sequenceHistoryRecreation(
        childDeletion: Boolean,
        structural: Boolean = false,
    ) {
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val at =
            Instant.parse(
                when {
                    structural -> "2026-01-13T12:00:00Z"
                    childDeletion -> "2026-01-14T12:00:00Z"
                    else -> "2026-01-15T12:00:00Z"
                },
            )
        val activity =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("History step ${System.nanoTime()}", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = at,
            )
        val sequence =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "History route ${System.nanoTime()}",
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("step"),
                                    0,
                                    StepActivityDraft.FromTemplate(activity.id),
                                ),
                            ),
                        ),
                ),
                createdAt = at.plusMillis(1),
            )
        val startedAt = at.plusMillis(2)
        val started =
            LibraryRepository.create(composeTestRule.activity).startSequenceFromTemplate(
                sequence.id,
                startedAt,
                startedAt,
                ZoneOffset.UTC,
                sequence.revision,
            )
        live.endSequenceEarly(started.execution.id, at.plusSeconds(60))
        val history = HistoryReadRepository.create(composeTestRule.activity)
        val canonical = requireNotNull(history.getSequenceDetail(started.execution.id))
        val commands = SequenceHistoryCommandRepository.create(composeTestRule.activity)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val writes = AtomicInteger()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val controller =
            SequenceHistoryMutationController(
                scope,
                started.execution.id,
                { id -> withContext(Dispatchers.IO) { history.getSequenceDetail(id) } },
                { id, correction, time ->
                    entered.complete(Unit)
                    release.await()
                    withContext(Dispatchers.IO) {
                        writes.incrementAndGet()
                        commands.correctTiming(id, correction, time)
                    }
                },
                { id, command, time ->
                    entered.complete(Unit)
                    release.await()
                    withContext(Dispatchers.IO) {
                        writes.incrementAndGet()
                        commands.deleteChildHistory(id, command, time)
                    }
                },
                { id, command, time ->
                    entered.complete(Unit)
                    release.await()
                    withContext(Dispatchers.IO) {
                        writes.incrementAndGet()
                        commands.removeOccurrenceHistory(id, command, time)
                    }
                },
            )
        try {
            composeTestRule.runOnUiThread {
                composeTestRule.activity.sequenceHistoryMutationRouteSessions.acquire(
                    started.execution.id,
                ) { controller }
            }
            val daily = LifeTracingRuntimeGraph.from(composeTestRule.activity).dailyController
            val tag = "daily-history-sequence-${started.execution.id.value}"
            composeTestRule.showHistoryDate(daily, canonical.root.primaryLocalDate)
            composeTestRule
                .onLazyNode(
                    androidx.compose.ui.test
                        .hasTestTag(tag),
                ).performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.load is HistoryDetailLoad.Content
            }
            if (structural) {
                val occurrence = canonical.occurrences.single()
                composeTestRule
                    .onNodeWithTag(
                        "sequence-history-detail-list",
                    ).performScrollToKey("occurrence:${occurrence.occurrenceId.value}")
                composeTestRule.onNodeWithTag("history-occurrence-${occurrence.occurrenceId.value}").performClick()
                composeTestRule
                    .onNodeWithTag(
                        "sequence-history-remove-occurrence-${occurrence.occurrenceId.value}",
                    ).revealInViewport()
                    .performClick()
                composeTestRule.onNodeWithTag("sequence-history-leave-gap").assertIsDisplayed().performClick()
                composeTestRule.onNodeWithTag("sequence-history-confirm-structural").assertIsDisplayed().performClick()
            } else if (childDeletion) {
                val occurrence = canonical.occurrences.single()
                composeTestRule
                    .onNodeWithTag(
                        "sequence-history-detail-list",
                    ).performScrollToKey("occurrence:${occurrence.occurrenceId.value}")
                composeTestRule.onNodeWithTag("history-occurrence-${occurrence.occurrenceId.value}").performClick()
                composeTestRule
                    .onNodeWithTag(
                        "sequence-history-delete-child-${occurrence.occurrenceId.value}",
                    ).revealInViewport()
                    .performClick()
                composeTestRule.onNodeWithTag("sequence-history-confirm-delete-child").revealInViewport().performClick()
            } else {
                val occurrence = canonical.occurrences.single()
                composeTestRule.onNodeWithTag("history-occurrence-${occurrence.occurrenceId.value}").performClick()
                composeTestRule.onNodeWithTag("timeline-comment").performTextReplacement("Recorded on the route")
                composeTestRule.onNodeWithTag("timeline-apply").performClick()
                composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
            }
            composeTestRule.waitUntil(5_000) { entered.isCompleted }
            val session = requireNotNull(composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession)
            recreateActivity()
            assertSame(session, composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession)
            deviceBack()
            assertSame(session, composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession)
            release.complete(Unit)
            composeTestRule.waitUntil(5_000) {
                controller.state.value.refreshGeneration == 1L &&
                    !controller.state.value.isMutating
            }
            composeTestRule.waitForIdle()
            var duplicateDeliveries = 0
            composeTestRule.runOnUiThread { session.deliverRefresh(1) { duplicateDeliveries++ } }
            assertEquals(0, duplicateDeliveries)
            recreateActivity()
            assertSame(session, composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession)
            composeTestRule.runOnUiThread { session.deliverRefresh(1) { duplicateDeliveries++ } }
            assertEquals(0, duplicateDeliveries)
            assertEquals(1, writes.get())
            if (structural) {
                assertEquals(
                    com.alexandr5476.lifetracing.history.SequenceHistoryCommittedMutation.STRUCTURAL,
                    controller.state.value.committedMutation,
                )
                assertTrue(history.getSequenceDetail(started.execution.id)!!.occurrences.isEmpty())
            } else if (childDeletion) {
                assertEquals(
                    com.alexandr5476.lifetracing.history.SequenceHistoryCommittedMutation.CHILD_DELETION,
                    controller.state.value.committedMutation,
                )
                val tombstone = history.getSequenceDetail(started.execution.id)!!.occurrences.single()
                assertEquals(canonical.occurrences.single().occurrenceId, tombstone.occurrenceId)
                assertEquals(
                    canonical.occurrences
                        .single()
                        .childMutationFacts!!
                        .executionId,
                    tombstone.childMutationFacts!!.executionId,
                )
                assertEquals(
                    com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus.DELETED_EXECUTION,
                    tombstone.status,
                )
            }
            deviceBack()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession ==
                    null
            }
            composeTestRule.showHistoryDate(daily, canonical.root.primaryLocalDate)
            composeTestRule
                .onLazyNode(
                    androidx.compose.ui.test
                        .hasTestTag(tag),
                ).performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.load is HistoryDetailLoad.Content
            }
            if (structural) {
                assertTrue(history.getSequenceDetail(started.execution.id)!!.occurrences.isEmpty())
                composeTestRule
                    .onNodeWithTag(
                        "sequence-history-remove-occurrence-${canonical.occurrences.single().occurrenceId.value}",
                    ).assertDoesNotExist()
            } else if (childDeletion) {
                val occurrence = canonical.occurrences.single()
                composeTestRule
                    .onNodeWithTag(
                        "sequence-history-detail-list",
                    ).performScrollToKey("occurrence:${occurrence.occurrenceId.value}")
                composeTestRule.onNodeWithTag("history-occurrence-${occurrence.occurrenceId.value}").performClick()
                composeTestRule
                    .onNodeWithTag(
                        "sequence-deleted-${occurrence.occurrenceId.value}",
                    ).revealInViewport()
                    .assertIsDisplayed()
                // A tombstone can still be removed from the timeline, but has no child to delete or replace.
                composeTestRule
                    .onNodeWithTag(
                        "sequence-history-delete-child-${occurrence.occurrenceId.value}",
                    ).revealInViewport()
                    .performClick()
                composeTestRule.onNodeWithTag("sequence-history-confirm-delete-child").assertDoesNotExist()
                composeTestRule.onNodeWithTag("history-step-replace").assertDoesNotExist()
                composeTestRule.onNodeWithTag("history-step-pause").revealInViewport().assertIsEnabled()
                composeTestRule.onNodeWithTag("sequence-history-overlap-cancel").performClick()
                assertEquals(1, writes.get())
                assertNull(requireNotNull(history.getSequenceDetail(started.execution.id)).occurrences.single().child)
            }
            assertTrue(composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession !== session)
            composeTestRule.onNodeWithTag("sequence-history-detail-list").performScrollToKey("sequence:add-pause")
            composeTestRule
                .onNodeWithText(
                    composeTestRule.activity.getString(R.string.timeline_add_pause),
                ).assertIsEnabled()
        } finally {
            runBlocking { requireNotNull(scope.coroutineContext[kotlinx.coroutines.Job]).cancelAndJoin() }
        }
    }

    @Test
    fun realRepositoryStaleHistoryCorrectionReloadsCanonicalWithoutPartialReplacement() {
        val now = Instant.now()
        val template =
            TemplateAuthoringRepository
                .create(composeTestRule.activity)
                .createActivityTemplate(
                    ActivityTemplateDraft(
                        "Stale history ${System.nanoTime()}",
                        "original",
                        TimeTrackingMode.STOPWATCH,
                        null,
                    ),
                    createdAt = now.minusSeconds(600),
                )
        val commands = ActivityCommandRepository.create(composeTestRule.activity)
        val execution =
            commands.addManualTimed(
                com.alexandr5476.lifetracing.domain.ActivityEntrySource
                    .Template(template.id),
                now.minusSeconds(300),
                now.minusSeconds(240),
                now.minusSeconds(180),
                ZoneOffset.UTC,
                expectedTemplateRevision = template.revision,
            )
        val history = HistoryReadRepository.create(composeTestRule.activity)
        val controller =
            ActivityHistoryMutationController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                execution.id,
                { id -> withContext(Dispatchers.IO) { history.getActivityDetail(id) } },
                { id, correction, at ->
                    withContext(Dispatchers.IO) { commands.correctHistory(id, correction, at) }
                },
                { _, _, _ -> error("delete is unused") },
                { now },
            )
        composeTestRule.waitUntil(5_000) { controller.state.value.load is HistoryDetailLoad.Content }
        controller.dispatch(ActivityHistoryMutationAction.BeginCorrection)
        controller.dispatch(ActivityHistoryMutationAction.EditComment("stale draft"))

        val original = requireNotNull(commands.getHistory(execution.id))
        val external =
            commands.correctHistory(
                execution.id,
                com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection(
                    execution.updatedAt,
                    com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection.Timed(
                        requireNotNull(execution.startedAt),
                        requireNotNull(execution.completedAt),
                    ),
                    ZoneOffset.UTC,
                    execution.values,
                    "external",
                ),
                now.minusSeconds(60),
            )
        val snapshotsAfterExternal = tableCount("activity_snapshots")
        controller.dispatch(ActivityHistoryMutationAction.Save)
        composeTestRule.waitUntil(5_000) {
            controller.state.value.issue == ActivityHistoryMutationIssue.STALE &&
                (controller.state.value.load as? HistoryDetailLoad.Content)?.value?.updatedAt ==
                external.execution.updatedAt
        }

        assertNull(controller.state.value.draft)
        assertEquals(snapshotsAfterExternal, tableCount("activity_snapshots"))
        assertEquals("external", requireNotNull(history.getActivityDetail(execution.id)).root.shortComment)
        assertNotEquals(original.snapshot.id, external.snapshot.id)
        controller.close()
    }

    @Test
    fun correctedNoLiveActivityRefreshesHistoryDiscoveryIntoItsNewOriginalDate() {
        val deviceZone = ZoneOffset.UTC
        val originalZone = ZoneOffset.ofHours(14)
        val commandNow = Instant.parse("2099-09-17T20:00:00Z")
        val oldDate = LocalDate.parse("2099-09-17")
        val newDate = oldDate.plusDays(1)
        val initialCompletedAt = oldDate.atTime(9, 0).toInstant(originalZone)
        val correctedCompletedAt = newDate.atTime(9, 0).toInstant(originalZone)
        val commands = ActivityCommandRepository.create(composeTestRule.activity)
        val history = HistoryReadRepository.create(composeTestRule.activity)
        val suffix = System.nanoTime().toString()
        val template =
            TemplateAuthoringRepository
                .create(composeTestRule.activity)
                .createActivityTemplate(
                    ActivityTemplateDraft("Moved history $suffix", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                    createdAt = commandNow.minusSeconds(1),
                )
        val execution =
            commands.addManualNoLive(
                com.alexandr5476.lifetracing.domain.ActivityEntrySource
                    .Template(template.id),
                initialCompletedAt,
                commandNow.minusSeconds(1),
                originalZone,
                expectedTemplateRevision = template.revision,
            )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val controller =
            HistoryController(
                scope,
                { query -> withContext(Dispatchers.IO) { history.getCompletedRoots(query) } },
                { commandNow },
                { deviceZone },
                {
                    withContext(Dispatchers.IO) {
                        history.getLatestCompletedPrimaryLocalDate(commandNow, deviceZone)
                    }
                },
            )

        try {
            controller.onRouteEntered()
            composeTestRule.waitUntil(5_000) { controller.state.value.load is HistoryRootsLoad.Content }
            assertEquals(oldDate, controller.state.value.window.endDate)
            assertEquals(1, controller.rootsWith(execution.id.value).size)

            val before = requireNotNull(commands.getHistory(execution.id))
            commands.correctHistory(
                execution.id,
                ActivityHistoryCorrection(
                    before.execution.updatedAt,
                    ActivityHistoryTimeCorrection.NoLive(correctedCompletedAt),
                    originalZone,
                    before.execution.values,
                    before.snapshot.shortComment,
                ),
                commandNow,
            )
            controller.dispatch(HistoryAction.Refresh)
            composeTestRule.waitUntil(5_000) {
                controller.state.value.window.endDate == newDate &&
                    controller.state.value.load is HistoryRootsLoad.Content
            }

            val refreshed = controller.rootsWith(execution.id.value)
            assertEquals(listOf(execution.id.value), refreshed.map { it.executionId.value })
            assertEquals(newDate, refreshed.single().primaryLocalDate)
            assertEquals(
                0,
                history
                    .getCompletedRoots(CompletedHistoryQuery(HistoryDateRange(oldDate, oldDate), 100))
                    .filterIsInstance<CompletedActivityHistoryRoot>()
                    .count { it.executionId == execution.id },
            )
        } finally {
            controller.close()
            scope.cancel()
            commands.getHistory(execution.id)?.execution?.let { current ->
                if (current.deletedAt == null) {
                    commands.softDeleteHistory(execution.id, current.updatedAt, commandNow.plusSeconds(1))
                }
            }
        }
    }

    @Test
    fun productionManualHistoryBackBeforeCommitCreatesNothing() {
        val suffix = System.nanoTime().toString()
        val name = "Manual cancelled $suffix"
        val template =
            TemplateAuthoringRepository
                .create(composeTestRule.activity)
                .createActivityTemplate(
                    ActivityTemplateDraft(name, null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                    createdAt = Instant.now(),
                )

        openManualEntry()
        findManualTemplate(name)
        composeTestRule.onNodeWithText(name).revealInViewport().performSemanticsAction(SemanticsActions.OnClick)
        deviceBack()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.manualActivityEntryRouteSessions.activeSession == null
        }

        assertEquals(0, durableCount("activity_snapshots", template.id.value))
        assertEquals(0, durableCount("activity_executions", template.id.value))
        val today = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
        assertTrue(
            HistoryReadRepository
                .create(composeTestRule.activity)
                .getCompletedRoots(
                    CompletedHistoryQuery(HistoryDateRange(today.minusDays(1), today.plusDays(1)), 100),
                ).none { it is CompletedActivityHistoryRoot && it.title == name },
        )
    }

    @Test
    @Suppress("LongMethod")
    fun overlapCancelThroughControllerAndRealRepositoryLeavesNoResidueThenProceedWritesOnce() {
        val suffix = System.nanoTime().toString()
        val name = "Manual overlap $suffix"
        val zone = ZoneId.systemDefault()
        val date = LocalDate.now(zone).minusDays(2)
        val startLocal = date.atTime(10, 0)
        val endLocal = date.atTime(11, 0)
        val start = startLocal.toInstant(zone.rules.getValidOffsets(startLocal).single())
        val end = endLocal.toInstant(zone.rules.getValidOffsets(endLocal).single())
        val commandAt = Instant.now()
        val template =
            TemplateAuthoringRepository
                .create(composeTestRule.activity)
                .createActivityTemplate(
                    ActivityTemplateDraft(
                        name,
                        null,
                        TimeTrackingMode.STOPWATCH,
                        null,
                        fields =
                            listOf(
                                ActivityFieldDraft(
                                    DraftIdentity.New("number"),
                                    0,
                                    "Number",
                                    CustomFieldType.NUMBER,
                                    displayPrecision = 0,
                                    defaultNumberScaled = 0,
                                ),
                            ),
                    ),
                    createdAt = commandAt.minusSeconds(1),
                )
        val repository = ActivityCommandRepository.create(composeTestRule.activity)
        repository.addManualTimed(
            com.alexandr5476.lifetracing.domain.ActivityEntrySource
                .Template(template.id),
            start,
            end,
            commandAt,
            zone,
            expectedTemplateRevision = template.revision,
        )
        val planRepository = PlanRepository.create(composeTestRule.activity)
        val plan =
            planRepository.createActivityPlanFromTemplate(
                template.id,
                PlanSchedule.FloatingDay(date),
                commandAt.plusMillis(1),
            )
        val library = LibraryRepository.create(composeTestRule.activity)
        val statistics = StatisticsRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val before =
            listOf(
                tableCount("activity_snapshots"),
                tableCount("activity_executions"),
                tableCount("activity_execution_field_values"),
            )
        val recentBefore = library.getRecent(1_000)
        val planBefore = planRepository.getPlan(plan.id)
        val statisticsBefore =
            statistics.activitySeries(requireNotNull(template.statisticsSeriesId), StatisticsPeriod.AllTime)
        val activeBefore = live.getActiveRuntime()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val controller =
            ManualActivityEntryController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                { CatalogPage(emptyList()) },
                { id -> withContext(Dispatchers.IO) { authoring.getActivityTemplate(id) } },
                { from, to -> withContext(Dispatchers.IO) { repository.overlapsCompletedHistory(from, to) } },
                { proposal ->
                    withContext(Dispatchers.IO) {
                        repository.addManualTimed(
                            proposal.source,
                            requireNotNull(proposal.startedAt),
                            proposal.completedAt,
                            proposal.commandAt,
                            proposal.zoneId,
                            proposal.values,
                            proposal.expectedTemplateRevision,
                        )
                    }
                },
                { error("No-live writer is not used") },
                { commandAt.plusSeconds(1) },
                { zone },
            )
        controller.dispatch(ManualActivityEntryAction.Select(template.id))
        composeTestRule.waitUntil(5_000) { controller.state.value.selected is ManualEntryLoad.Content }
        val formatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
        controller.dispatch(ManualActivityEntryAction.EditStarted(formatter.format(startLocal)))
        controller.dispatch(ManualActivityEntryAction.EditCompleted(formatter.format(endLocal)))
        controller.dispatch(ManualActivityEntryAction.Save)
        composeTestRule.waitUntil(5_000) { controller.state.value.command is ManualEntryCommand.Overlap }
        controller.dispatch(ManualActivityEntryAction.CancelOverlap)

        assertEquals(
            before,
            listOf(
                tableCount("activity_snapshots"),
                tableCount("activity_executions"),
                tableCount("activity_execution_field_values"),
            ),
        )
        assertEquals(recentBefore, library.getRecent(1_000))
        assertEquals(planBefore, planRepository.getPlan(plan.id))
        assertEquals(
            statisticsBefore,
            statistics.activitySeries(requireNotNull(template.statisticsSeriesId), StatisticsPeriod.AllTime),
        )
        assertEquals(activeBefore, live.getActiveRuntime())

        controller.dispatch(ManualActivityEntryAction.Save)
        composeTestRule.waitUntil(5_000) { controller.state.value.command is ManualEntryCommand.Overlap }
        controller.dispatch(ManualActivityEntryAction.ProceedOverlap)
        composeTestRule.waitUntil(5_000) { controller.state.value.command is ManualEntryCommand.Committed }
        assertEquals(before[1] + 1, tableCount("activity_executions"))
        assertEquals(before[2] + 1, tableCount("activity_execution_field_values"))
        controller.close()
    }

    @Test
    fun productionManualHistoryDraftSurvivesRecreationAndCommitsExactlyOnceToCanonicalHistory() {
        val suffix = System.nanoTime().toString()
        val name = "Manual recreated $suffix"
        TemplateAuthoringRepository
            .create(composeTestRule.activity)
            .createActivityTemplate(
                ActivityTemplateDraft(name, null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = Instant.now(),
            )

        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        composeTestRule.onNodeWithTag("library-search").assertIsDisplayed()
        val library = composeTestRule.activity.libraryControllerOwner.get { error("Missing Library") }

        fun recent() = (library.state.value.browse as? LibraryLoad.Content)?.value?.recent

        composeTestRule.waitUntil(5_000) { recent() != null }
        assertTrue(requireNotNull(recent()).none { it.name == name })
        composeTestRule.onNodeWithTag("primary-tab-day").performClick()

        openManualEntry()
        findManualTemplate(name)
        composeTestRule.onNodeWithText(name).revealInViewport().performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.manualActivityEntryRouteSessions.activeSession
                ?.controller
                ?.state
                ?.value
                ?.selected is com.alexandr5476.lifetracing.history.ManualEntryLoad.Content
        }
        val session = requireNotNull(composeTestRule.activity.manualActivityEntryRouteSessions.activeSession)

        recreateActivity()
        assertSame(session, composeTestRule.activity.manualActivityEntryRouteSessions.activeSession)
        composeTestRule.onNodeWithTag("manual-history-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag("primary-tab-day").fetchSemanticsNodes().isNotEmpty() &&
                composeTestRule.activity.manualActivityEntryRouteSessions.activeSession == null
        }

        val zone = ZoneId.systemDefault()
        val today = Instant.now().atZone(zone).toLocalDate()
        val roots =
            HistoryReadRepository
                .create(composeTestRule.activity)
                .getCompletedRoots(
                    CompletedHistoryQuery(HistoryDateRange(today.minusDays(1), today.plusDays(1)), 100),
                )
        val matching = roots.filterIsInstance<CompletedActivityHistoryRoot>().count { it.title == name }
        assertEquals(1, matching)
        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        composeTestRule.onNodeWithTag("library-search").assertIsDisplayed()
        composeTestRule.waitUntil(5_000) { recent() != null }
        assertTrue("Recorded Activity must appear in Recent", requireNotNull(recent()).any { it.name == name })
    }

    @Test
    fun manualHistoryCommitHeldAcrossRecreationIgnoresDuplicateSaveProceedAndBack() {
        val suffix = System.nanoTime().toString()
        val name = "Manual in flight $suffix"
        val now = Instant.now()
        val template =
            TemplateAuthoringRepository
                .create(composeTestRule.activity)
                .createActivityTemplate(
                    ActivityTemplateDraft(name, null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                    createdAt = now.minusSeconds(1),
                )
        val repository = ActivityCommandRepository.create(composeTestRule.activity)
        val enteredWriter = CompletableDeferred<Unit>()
        val releaseWriter = CompletableDeferred<Unit>()
        val controller =
            ManualActivityEntryController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                {
                    CatalogPage(
                        listOf(
                            TemplateChoice(
                                LibraryTemplateId.Activity(template.id),
                                template.name,
                                null,
                                PlanActivityRowMetadata(template.timeTrackingMode, template.timerTarget),
                            ),
                        ),
                    )
                },
                { id -> template.takeIf { it.id == id } },
                { _, _ -> false },
                { error("Timed writer is not used") },
                { proposal ->
                    withContext(Dispatchers.IO) {
                        enteredWriter.complete(Unit)
                        releaseWriter.await()
                        repository.addManualNoLive(
                            proposal.source,
                            proposal.completedAt,
                            proposal.commandAt,
                            proposal.zoneId,
                            proposal.values,
                            proposal.expectedTemplateRevision,
                        )
                    }
                },
                { now },
                { ZoneId.of("Europe/Berlin") },
            )
        composeTestRule.runOnUiThread {
            composeTestRule.activity.manualActivityEntryRouteSessions.acquire { controller }
        }

        openManualEntry()
        findManualTemplate(name)
        composeTestRule.onNodeWithText(name).revealInViewport().performSemanticsAction(SemanticsActions.OnClick)
        controller.dispatch(ManualActivityEntryAction.EditCompleted("2025-10-26 02:30"))
        controller.dispatch(ManualActivityEntryAction.Save)
        composeTestRule.waitUntil(5_000) {
            controller.state.value.command is ManualEntryCommand.Invalid &&
                controller.state.value.completedAmbiguity != null
        }
        controller.dispatch(ManualActivityEntryAction.SelectCompletedOffset(ZoneOffset.ofHours(1)))
        val reviewedDraft = controller.state.value
        val draftSession = requireNotNull(composeTestRule.activity.manualActivityEntryRouteSessions.activeSession)
        recreateActivity()
        assertSame(draftSession, composeTestRule.activity.manualActivityEntryRouteSessions.activeSession)
        assertEquals(reviewedDraft.completedText, controller.state.value.completedText)
        assertEquals(
            reviewedDraft.completedAmbiguity?.selectedOffset,
            controller.state.value.completedAmbiguity
                ?.selectedOffset,
        )
        composeTestRule.onNodeWithTag("manual-history-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            enteredWriter.isCompleted && controller.state.value.command is ManualEntryCommand.Committing
        }

        controller.dispatch(ManualActivityEntryAction.Save)
        controller.dispatch(ManualActivityEntryAction.ProceedOverlap)
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        val retained = requireNotNull(composeTestRule.activity.manualActivityEntryRouteSessions.activeSession)
        recreateActivity()
        assertSame(retained, composeTestRule.activity.manualActivityEntryRouteSessions.activeSession)
        assertTrue(controller.state.value.command is ManualEntryCommand.Committing)
        val committedDraft = controller.state.value.completedText
        controller.dispatch(ManualActivityEntryAction.EditCompleted("2025-10-26 03:30"))
        assertEquals(committedDraft, controller.state.value.completedText)
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }

        releaseWriter.complete(Unit)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.manualActivityEntryRouteSessions.activeSession == null &&
                composeTestRule
                    .onAllNodesWithTag("primary-tab-day")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
        }

        val eventDate = LocalDate.of(2025, 10, 26)
        val matching =
            HistoryReadRepository
                .create(composeTestRule.activity)
                .getCompletedRoots(CompletedHistoryQuery(HistoryDateRange(eventDate, eventDate), 100))
                .filterIsInstance<CompletedActivityHistoryRoot>()
                .count { it.title == name }
        assertEquals(1, matching)
        assertEquals(1, durableCount("activity_executions", template.id.value))
    }

    @Test
    fun restoredHistoryDetailWithoutRetainedSessionOpensCleanEditorFromCanonicalFacts() {
        val suffix = System.nanoTime().toString()
        val name = "Recreated history $suffix"
        val now = Instant.now()
        val template =
            TemplateAuthoringRepository
                .create(composeTestRule.activity)
                .createActivityTemplate(
                    ActivityTemplateDraft(name, null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                    createdAt = now,
                )
        LibraryRepository
            .create(composeTestRule.activity)
            .completeNoLiveActivityFromTemplate(template.id, now, now, ZoneId.systemDefault())

        refreshToday()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(name).revealInViewport().performClick()
        composeTestRule.onNodeWithText(name).assertIsDisplayed()
        val released = requireNotNull(composeTestRule.activity.activityHistoryMutationRouteSessions.activeSession)
        val history = HistoryReadRepository.create(composeTestRule.activity)
        val before = requireNotNull(history.getActivityDetail(released.executionId))
        composeTestRule.onNodeWithTag("history-correction-comment").revealInViewport().performTextReplacement("unsaved")
        assertEquals(
            "unsaved",
            released.controller.state.value.draft
                ?.shortComment,
        )
        composeTestRule.runOnUiThread {
            composeTestRule.activity.activityHistoryMutationRouteSessions.release(released)
        }

        recreateActivity()

        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(name).assertIsDisplayed()
        val restored = requireNotNull(composeTestRule.activity.activityHistoryMutationRouteSessions.activeSession)
        assertNotSame(released, restored)
        val fresh = restored.controller.state.value
        assertTrue(fresh.directEditor)
        val clean = requireNotNull(fresh.draft)
        assertEquals(before.root.executionId, clean.executionId)
        assertEquals(before.updatedAt, clean.expectedUpdatedAt)
        assertEquals(before.root.shortComment.orEmpty(), clean.shortComment)
        assertFalse(clean.shortCommentWasEdited)
        assertNull(clean.startedText)
        assertEquals(before, history.getActivityDetail(released.executionId))
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.onNodeWithTag("primary-tab-day").assertIsSelected()
        composeTestRule.onNodeWithTag("primary-tab-library").assertIsDisplayed()
    }

    @Test
    @Suppress("LongMethod")
    fun historyMutationWritesAndRouteEffectsRemainExactlyOnceAcrossRecreation() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val commands = ActivityCommandRepository.create(composeTestRule.activity)
        val history = HistoryReadRepository.create(composeTestRule.activity)
        val correctionTemplate =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Correct retained $suffix", "before", TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = now.minusSeconds(10),
            )
        val deleteTemplate =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Delete retained $suffix", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = now.minusSeconds(9),
            )
        val correctionExecution =
            commands.addManualNoLive(
                com.alexandr5476.lifetracing.domain.ActivityEntrySource
                    .Template(correctionTemplate.id),
                now.minusSeconds(5),
                now.minusSeconds(4),
                ZoneId.systemDefault(),
            )
        val deleteExecution =
            commands.addManualNoLive(
                com.alexandr5476.lifetracing.domain.ActivityEntrySource
                    .Template(deleteTemplate.id),
                now.minusSeconds(3),
                now.minusSeconds(2),
                ZoneId.systemDefault(),
            )

        val correctionEntered = CompletableDeferred<Unit>()
        val correctionRelease = CompletableDeferred<Unit>()
        val correctionWrites = AtomicInteger()
        val correctionController =
            ActivityHistoryMutationController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                correctionExecution.id,
                { withContext(Dispatchers.IO) { history.getActivityDetail(it) } },
                { id, correction, at ->
                    withContext(Dispatchers.IO) {
                        correctionWrites.incrementAndGet()
                        correctionEntered.complete(Unit)
                        correctionRelease.await()
                        commands.correctHistory(id, correction, at)
                    }
                },
                { _, _, _ -> error("delete unused") },
                Instant::now,
            )
        composeTestRule.runOnUiThread {
            composeTestRule.activity.activityHistoryMutationRouteSessions.acquire(correctionExecution.id) {
                correctionController
            }
        }
        refreshToday()
        val correctionTag = "daily-history-activity-${correctionExecution.id.value}"
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(correctionTag, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule
            .onNodeWithTag(correctionTag, useUnmergedTree = true)
            .revealInViewport()
            .performClick()
        composeTestRule.onNodeWithTag("history-correction-save").assertDoesNotExist()
        composeTestRule.onNodeWithTag("history-correction-comment").performTextReplacement("after")
        val correctionSession =
            requireNotNull(composeTestRule.activity.activityHistoryMutationRouteSessions.activeSession)
        recreateActivity()
        assertSame(correctionSession, composeTestRule.activity.activityHistoryMutationRouteSessions.activeSession)
        composeTestRule.onNodeWithTag("history-correction-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) { correctionEntered.isCompleted }
        correctionController.dispatch(ActivityHistoryMutationAction.Save)
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        recreateActivity()
        assertSame(correctionSession, composeTestRule.activity.activityHistoryMutationRouteSessions.activeSession)
        correctionRelease.complete(Unit)
        composeTestRule.waitUntil(5_000) {
            correctionController.state.value.refreshGeneration == 1L &&
                !correctionController.state.value.isMutating &&
                history.getActivityDetail(correctionExecution.id)?.root?.shortComment == "after"
        }
        assertEquals(1, correctionWrites.get())
        deviceBack()
        composeTestRule.showHistoryDate(
            LifeTracingRuntimeGraph.from(composeTestRule.activity).dailyController,
            requireNotNull(history.getActivityDetail(deleteExecution.id)).root.primaryLocalDate,
        )
        val deleteTag = "daily-history-activity-${deleteExecution.id.value}"
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(deleteTag, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        val deleteEntered = CompletableDeferred<Unit>()
        val deleteRelease = CompletableDeferred<Unit>()
        val deleteWrites = AtomicInteger()
        val deleteController =
            ActivityHistoryMutationController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                deleteExecution.id,
                { withContext(Dispatchers.IO) { history.getActivityDetail(it) } },
                { _, _, _ -> error("correction unused") },
                { id, expected, at ->
                    withContext(Dispatchers.IO) {
                        deleteWrites.incrementAndGet()
                        deleteEntered.complete(Unit)
                        deleteRelease.await()
                        commands.softDeleteHistory(id, expected, at)
                    }
                },
                Instant::now,
            )
        composeTestRule.runOnUiThread {
            composeTestRule.activity.activityHistoryMutationRouteSessions.acquire(
                deleteExecution.id,
            ) { deleteController }
        }
        composeTestRule
            .onNodeWithTag(deleteTag, useUnmergedTree = true)
            .revealInViewport()
            .performClick()
        composeTestRule.onNodeWithTag("history-delete").revealInViewport().performClick()
        composeTestRule
            .onNodeWithText(
                composeTestRule.activity.getString(R.string.manual_history_cancel),
            ).performClick()
        assertEquals(0, deleteWrites.get())
        composeTestRule.onNodeWithTag("history-delete").revealInViewport().performClick()
        composeTestRule.onNodeWithTag("history-delete-confirm").performClick()
        composeTestRule.waitUntil(5_000) { deleteEntered.isCompleted }
        deleteController.dispatch(ActivityHistoryMutationAction.ConfirmDelete)
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        val deleteSession = requireNotNull(composeTestRule.activity.activityHistoryMutationRouteSessions.activeSession)
        recreateActivity()
        assertSame(deleteSession, composeTestRule.activity.activityHistoryMutationRouteSessions.activeSession)
        deleteRelease.complete(Unit)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.activityHistoryMutationRouteSessions.activeSession == null
        }
        assertEquals(1, deleteWrites.get())
        assertEquals(1L, deleteController.state.value.refreshGeneration)
        assertTrue(requireNotNull(commands.getHistory(deleteExecution.id)).execution.deletedAt != null)
    }

    @Test
    @Suppress("LongMethod") // One production route is exercised across recreation, exit, refresh, and all transients.
    fun productionPlanAffordanceUsesOneDestinationBackAndFreshTransientRouteState() {
        val weekControl = "plan-displayed-week-action"

        val chooseLabel = composeTestRule.activity.getString(R.string.plan_choose_template)
        val closeLabel = composeTestRule.activity.getString(R.string.plan_close)
        val rescheduleLabel = composeTestRule.activity.getString(R.string.plan_reschedule)
        val cancelledLabel = composeTestRule.activity.getString(R.string.plan_cancelled)

        composeTestRule.onNodeWithTag("primary-tab-plan").assertIsDisplayed().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(weekControl).fetchSemanticsNodes().size == 1
        }
        val controller =
            composeTestRule.activity.planControllerOwner.get {
                error("Plan route must initialize the retained controller")
            }
        val selected =
            if (controller.state.value.selectedDate.dayOfWeek == java.time.DayOfWeek.SUNDAY) {
                controller.state.value.selectedDate
                    .minusDays(1)
            } else {
                controller.state.value.selectedDate
                    .plusDays(1)
            }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodes(hasTestTag("plan-day-$selected")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNode(hasTestTag("plan-day-$selected")).performClick()
        composeTestRule.waitUntil(5_000) { controller.state.value.selectedDate == selected }
        recreateActivity()
        assertSame(
            controller,
            composeTestRule.activity.planControllerOwner.get { error("Plan controller must survive recreation") },
        )
        assertEquals(selected, controller.state.value.selectedDate)
        composeTestRule.onNodeWithTag("plan-add").revealInViewport().performClick()
        composeTestRule.onNodeWithText(chooseLabel).assertIsDisplayed()
        composeTestRule.onNodeWithText(closeLabel).performClick()
        composeTestRule.onNodeWithText(chooseLabel).assertDoesNotExist()

        // No dialog is present: this exercises the production route Back callback itself.
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.onNodeWithTag("primary-tab-library").assertIsDisplayed()
        composeTestRule.onNodeWithTag("plan-add").assertDoesNotExist()

        val suffix = System.nanoTime().toString()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val template =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Plan route refresh $suffix", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = Instant.now(),
            )
        val plan =
            PlanRepository
                .create(composeTestRule.activity)
                .createActivityPlanFromTemplate(template.id, PlanSchedule.FloatingDay(selected), Instant.now())

        composeTestRule.onNodeWithTag("primary-tab-plan").assertIsDisplayed().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(template.name).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(selected, controller.state.value.selectedDate)

        composeTestRule.onNodeWithTag("plan-add").revealInViewport().performClick()
        composeTestRule.onNodeWithText(chooseLabel).assertIsDisplayed()
        val catalogContext = requireNotNull(controller.state.value.catalog).context
        composeTestRule.runOnUiThread {
            controller.onRouteExited()
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.onNodeWithTag("primary-tab-plan").performClick()
        composeTestRule.runOnUiThread {
            controller.dispatch(
                com.alexandr5476.lifetracing.plan.PlanAction
                    .SearchCatalog("obsolete", catalogContext),
            )
            controller.dispatch(
                com.alexandr5476.lifetracing.plan.PlanAction
                    .DismissCatalog(catalogContext),
            )
        }
        assertNull(controller.state.value.catalog)
        assertNull(controller.state.value.form)
        composeTestRule.onNodeWithText(chooseLabel).assertDoesNotExist()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(template.name).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule
            .planControl("plan-reschedule-${plan.id.value}")
            .revealInViewport()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitUntil(5_000) {
            controller.state.value.form
                ?.identity
                ?.planEntryId == plan.id
        }
        assertEquals(
            plan.id,
            controller.state.value.form
                ?.identity
                ?.planEntryId,
        )
        composeTestRule.onNodeWithTag("plan-schedule-form").assertIsDisplayed()
        composeTestRule.onAllNodesWithText(rescheduleLabel).assertCountEquals(2)
        composeTestRule.runOnUiThread {
            controller.onRouteExited()
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.onNodeWithTag("primary-tab-plan").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag("plan-details-" + plan.id.value).fetchSemanticsNodes().size == 1
        }
        composeTestRule.planControl("plan-reschedule-" + plan.id.value).assertExists()

        assertNull(controller.state.value.form)
        composeTestRule.onNodeWithTag("plan-schedule-form").assertDoesNotExist()

        composeTestRule
            .onNodeWithText(cancelledLabel)
            .revealInViewport()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitUntil(5_000) { controller.state.value.cancelledOpen }
        assertTrue(controller.state.value.cancelledOpen)
        composeTestRule.onNodeWithText(closeLabel).assertIsDisplayed()
        composeTestRule.runOnUiThread {
            controller.onRouteExited()
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.onNodeWithTag("primary-tab-plan").performClick()

        composeTestRule.onNodeWithText(chooseLabel).assertDoesNotExist()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag("plan-details-" + plan.id.value).fetchSemanticsNodes().size == 1
        }
        composeTestRule.planControl("plan-reschedule-" + plan.id.value).assertExists()
        composeTestRule.onAllNodesWithText(cancelledLabel).assertCountEquals(1)
        assertFalse(controller.state.value.cancelledOpen)
        composeTestRule.onAllNodesWithTag(weekControl).assertCountEquals(1)
        assertEquals(selected, controller.state.value.selectedDate)
    }

    @Test
    fun dailyNoLivePlanUsesProductionRouteAndPreservesAnUnrelatedLiveSession() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val library = LibraryRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val plans = PlanRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val unrelated =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Unrelated live $suffix", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = now,
            )
        val planned =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Daily no-live plan $suffix",
                    null,
                    TimeTrackingMode.NO_LIVE_TRACKING,
                    null,
                    fields =
                        listOf(
                            ActivityFieldDraft(
                                DraftIdentity.New("zero"),
                                0,
                                "Zero $suffix",
                                CustomFieldType.NUMBER,
                                displayPrecision = 0,
                                defaultNumberScaled = 0,
                            ),
                            ActivityFieldDraft(
                                DraftIdentity.New("missing"),
                                1,
                                "Missing $suffix",
                                CustomFieldType.NUMBER,
                                displayPrecision = 3,
                            ),
                            ActivityFieldDraft(
                                DraftIdentity.New("main"),
                                2,
                                "Main $suffix",
                                CustomFieldType.NUMBER,
                                displayPrecision = 3,
                                defaultNumberScaled = 12_345,
                                isMainValue = true,
                            ),
                            ActivityFieldDraft(
                                DraftIdentity.New("category"),
                                3,
                                "Category $suffix",
                                CustomFieldType.CATEGORY,
                                defaultCategoryOption = DraftIdentity.New("hard"),
                                categoryOptions =
                                    listOf(
                                        ActivityCategoryOptionDraft(DraftIdentity.New("easy"), 0, "Easy $suffix"),
                                        ActivityCategoryOptionDraft(DraftIdentity.New("hard"), 1, "Hard $suffix"),
                                    ),
                            ),
                            ActivityFieldDraft(
                                DraftIdentity.New("text"),
                                4,
                                "Text $suffix",
                                CustomFieldType.TEXT,
                                defaultText = "Default $suffix",
                            ),
                        ),
                ),
                createdAt = now.plusMillis(1),
            )
        val plan =
            plans.createActivityPlanFromTemplate(
                planned.id,
                PlanSchedule.FloatingDay(today),
                now.plusMillis(2),
            )
        val frozen =
            (
                PlanReadRepository.create(composeTestRule.activity).getFocusedAction(plan.id).snapshot as
                    FocusedPlanAction.Snapshot.Activity
            ).value
        val zero = frozen.fields.single { it.nameAtCreation.startsWith("Zero ") }
        val missing = frozen.fields.single { it.nameAtCreation.startsWith("Missing ") }
        val main = frozen.fields.single { it.nameAtCreation.startsWith("Main ") }
        val category = frozen.fields.single { it.nameAtCreation.startsWith("Category ") }
        val text = frozen.fields.single { it.nameAtCreation.startsWith("Text ") }
        val easy = category.categoryOptions.single { it.labelAtCreation.startsWith("Easy ") }
        val unrelatedExecution = library.startActivityFromTemplate(unrelated.id, now, now.plusMillis(3), zone)
        composeTestRule.runOnUiThread {
            LifeTracingRuntimeGraph
                .from(composeTestRule.activity)
                .dailyController
                .dispatch(com.alexandr5476.lifetracing.daily.DailyAction.Today)
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(planned.name).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule
            .onNodeWithTag("daily-plan-action-${plan.id.value}")
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession
                ?.quickDraft != null
        }
        val retained =
            requireNotNull(
                composeTestRule.activity.planExecutionRouteSessions.activeSession,
            )
        val draft = requireNotNull(retained.quickDraft)
        assertEquals(4, draft.values.values.count { it != null })
        assertEquals("0", draft.numberTexts[zero.id])
        assertNull(draft.values[missing.id])
        assertEquals("12.345", draft.numberTexts[main.id])
        assertEquals(category.defaultCategoryOptionId, (draft.values[category.id] as CategoryExecutionValue).optionId)
        assertEquals("Default $suffix", (draft.values[text.id] as TextExecutionValue).value)

        composeTestRule.onNodeWithTag("plan-value-${missing.id.value}").performTextReplacement("invalid")
        composeTestRule.onNodeWithTag("plan-execution-submit").revealInViewport().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("plan-value-${missing.id.value}").performTextReplacement("7.5")
        composeTestRule.onNodeWithTag("plan-missing-${main.id.value}").revealInViewport().performClick()
        composeTestRule.onNodeWithTag("plan-value-${category.id.value}").revealInViewport().performClick()
        val easyLabel =
            composeTestRule.activity.getString(
                R.string.field_value,
                category.nameAtCreation,
                easy.labelAtCreation,
            )
        composeTestRule
            .onNode(hasContentDescription(easyLabel) and hasClickAction())
            .assertIsNotSelected()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(
            easy.id,
            (requireNotNull(retained.quickDraft).values[category.id] as CategoryExecutionValue).optionId,
        )
        composeTestRule
            .onNodeWithTag("plan-value-${text.id.value}")
            .revealInViewport()
            .performTextReplacement("Edited $suffix")
        composeTestRule.onNodeWithTag("plan-execution-submit").revealInViewport().assertIsEnabled()

        recreateActivity()
        assertSame(retained, composeTestRule.activity.planExecutionRouteSessions.activeSession)
        val recreatedDraft = requireNotNull(retained.quickDraft)
        assertEquals("7.5", recreatedDraft.numberTexts[missing.id])
        assertNull(recreatedDraft.values[main.id])
        assertEquals(easy.id, (recreatedDraft.values[category.id] as CategoryExecutionValue).optionId)
        assertEquals("Edited $suffix", (recreatedDraft.values[text.id] as TextExecutionValue).value)

        composeTestRule.onNodeWithTag("plan-execution-submit").revealInViewport().performClick()
        composeTestRule.runOnUiThread {
            retained.controller.launch(recreatedDraft.overrides(frozen.fields))
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null
        }

        assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(plan.id)?.status)
        val persisted = executionValues(plan.id.value).associateBy(PersistedExecutionValue::fieldId)
        assertEquals(4, persisted.size)
        assertEquals(0L, persisted.getValue(zero.id.value).numberScaled)
        assertEquals(7_500L, persisted.getValue(missing.id.value).numberScaled)
        assertTrue(main.id.value !in persisted)
        assertEquals(easy.id.value, persisted.getValue(category.id.value).categoryOptionId)
        assertEquals("Edited $suffix", persisted.getValue(text.id.value).textValue)
        assertEquals(1, planExecutionCount(plan.id.value))
        assertEquals(unrelatedExecution.id, live.getActiveSession()?.activityExecutionId)
        assertEquals(
            1,
            daily().completedHistory.count {
                it is CompletedActivityHistoryRoot && it.title == planned.name
            },
        )
        clearLiveSession(live)
    }

    @Test
    fun productionBackWaitsForBlockedPlanCommitBeforeDeliveringAndReleasing() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val plans = PlanRepository.create(composeTestRule.activity)
        val reads = PlanReadRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val template =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Blocked Plan commit $suffix", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = now,
            )
        val plan =
            plans.createActivityPlanFromTemplate(template.id, PlanSchedule.FloatingDay(today), now.plusMillis(1))
        val identity = reads.getFocusedAction(plan.id).identity
        val entered = CompletableDeferred<Unit>()
        val releaseCommit = CompletableDeferred<Unit>()
        val graph = LifeTracingRuntimeGraph.from(composeTestRule.activity)
        val controller =
            PlanExecutionController(
                CoroutineScope(graph.scope.coroutineContext + Dispatchers.Main.immediate),
                identity,
                { id -> withContext(Dispatchers.IO) { reads.getFocusedAction(id) } },
                { false },
                { command ->
                    entered.complete(Unit)
                    releaseCommit.await()
                    withContext(Dispatchers.IO) { executePlanCommand(command, live) }
                },
                {},
                WallClock(Instant::now),
                { zone },
                object : PreflightScheduler {
                    override fun schedule(
                        duration: Duration,
                        onBoundary: () -> Unit,
                    ): PreflightHandle = error("No-live completion has no preflight")
                },
                graph.coordinator.mutationGate,
            )
        val retained =
            requireNotNull(
                composeTestRule.activity.planExecutionRouteSessions.acquire(
                    identity,
                    com.alexandr5476.lifetracing.plan.PlanExecutionOrigin.DAILY,
                ) { controller },
            )

        openDailyPlan(plan.id, template.name)
        composeTestRule.onNodeWithTag("plan-execution-submit").performClick()
        composeTestRule.waitUntil(5_000) {
            entered.isCompleted &&
                retained.controller.state.value.command is
                    com.alexandr5476.lifetracing.plan.PlanExecutionCommandState.Committing
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitForIdle()
        assertSame(retained, composeTestRule.activity.planExecutionRouteSessions.activeSession)
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.plan_execution_committing))
            .assertIsDisplayed()
        assertEquals(0, planExecutionCount(plan.id.value))

        releaseCommit.complete(Unit)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null
        }
        assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(plan.id)?.status)
        assertEquals(1, planExecutionCount(plan.id.value))
    }

    @Test
    fun timedPlanPreflightBackCreatesNoRuntimeAndRetainsTheSameSessionAcrossRecreation() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val today = now.atZone(ZoneId.systemDefault()).toLocalDate()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val plans = PlanRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val template =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Timed plan preflight $suffix",
                    null,
                    TimeTrackingMode.STOPWATCH,
                    null,
                    ActivityTemplateSettings(startCountdown = Duration.ofDays(1)),
                ),
                createdAt = now,
            )
        val plan =
            plans.createActivityPlanFromTemplate(
                template.id,
                PlanSchedule.FloatingDay(today),
                now.plusMillis(1),
            )
        composeTestRule.runOnUiThread {
            LifeTracingRuntimeGraph
                .from(composeTestRule.activity)
                .dailyController
                .dispatch(com.alexandr5476.lifetracing.daily.DailyAction.Today)
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(template.name).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule
            .onNodeWithTag("daily-plan-action-${plan.id.value}")
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession
                ?.controller
                ?.state
                ?.value
                ?.prepared is com.alexandr5476.lifetracing.plan.PlanExecutionLoad.Content
        }
        composeTestRule.onNodeWithTag("plan-execution-submit").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession
                ?.controller
                ?.state
                ?.value
                ?.command is com.alexandr5476.lifetracing.plan.PlanExecutionCommandState.Preflight
        }
        val retained = requireNotNull(composeTestRule.activity.planExecutionRouteSessions.activeSession)
        recreateActivity()
        assertSame(retained, composeTestRule.activity.planExecutionRouteSessions.activeSession)

        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null
        }

        assertNull(live.getActiveSession())
        assertEquals(PlanEntryStatus.PLANNED, plans.getPlan(plan.id)?.status)
        assertTrue(
            daily().completedHistory.none {
                it is CompletedActivityHistoryRoot && it.title == template.name
            },
        )
    }

    @Test
    fun nonZeroTimedPlanCompletesThroughProductionPreflightOnce() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val plans = PlanRepository.create(composeTestRule.activity)
        val library = LibraryRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val template =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Timed production preflight $suffix",
                    null,
                    TimeTrackingMode.STOPWATCH,
                    null,
                    ActivityTemplateSettings(startCountdown = Duration.ofSeconds(1)),
                ),
                createdAt = now,
            )
        val plan =
            plans.createActivityPlanFromTemplate(
                template.id,
                PlanSchedule.FloatingDay(today),
                now.plusMillis(1),
            )

        openDailyPlan(plan.id, template.name)
        launchPlanWithBlockedCommit {
            assertNull(live.getActiveSession())
            assertEquals(0, planExecutionCount(plan.id.value))
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null
        }
        val active =
            requireNotNull(
                live.getActiveRuntime(),
            ) as com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
        assertEquals(plan.id, active.execution.planEntryId)
        assertEquals(plan.activitySnapshotId, active.snapshot.id)
        assertEquals(1, planExecutionCount(plan.id.value))
        assertEquals(PlanEntryStatus.PLANNED, plans.getPlan(plan.id)?.status)
        assertTrue(PlanReadRepository.create(composeTestRule.activity).getFocusedAction(plan.id).engaged)
        assertTrue(library.getRecent(100).any { it.id == LibraryTemplateId.Activity(template.id) })
        clearLiveSession(live)
    }

    @Test
    @Suppress("LongMethod")
    fun planOriginDeliversLiveToDailyAndNoLiveBackToRefreshedPlan() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val plans = PlanRepository.create(composeTestRule.activity)
        val reads = PlanReadRepository.create(composeTestRule.activity)
        val library = LibraryRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val timed =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Plan origin timed $suffix",
                    null,
                    TimeTrackingMode.TIMER,
                    Duration.ofMinutes(5),
                ),
                createdAt = now,
            )
        val noLive =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Plan origin no-live $suffix", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = now.plusMillis(1),
            )
        val timedPlan =
            plans.createActivityPlanFromTemplate(timed.id, PlanSchedule.FloatingDay(today), now.plusMillis(2))
        val noLivePlan =
            plans.createActivityPlanFromTemplate(noLive.id, PlanSchedule.FloatingDay(today), now.plusMillis(3))
        val expectedTimedIdentity = reads.getFocusedAction(timedPlan.id).identity

        composeTestRule.onNodeWithTag("primary-tab-plan").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(timed.name).fetchSemanticsNodes().isNotEmpty()
        }
        val timedAction = composeTestRule.onNodeWithTag("plan-plan-action-${timedPlan.id.value}")
        timedAction.revealInViewport()
        composeTestRule.waitForIdle()
        timedAction.performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession != null
        }
        assertEquals(
            expectedTimedIdentity,
            composeTestRule.activity.planExecutionRouteSessions.activeSession
                ?.expectedIdentity,
        )
        composeTestRule.onNodeWithTag("plan-execution-submit").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null
        }

        composeTestRule.onNodeWithTag("primary-tab-day").assertIsDisplayed()
        val active =
            requireNotNull(
                live.getActiveRuntime(),
            ) as com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
        assertEquals(timedPlan.id, active.execution.planEntryId)
        assertEquals(timedPlan.activitySnapshotId, active.snapshot.id)
        assertEquals(PlanEntryStatus.PLANNED, plans.getPlan(timedPlan.id)?.status)
        assertTrue(reads.getFocusedAction(timedPlan.id).engaged)
        assertTrue(library.getRecent(100).any { it.id == LibraryTemplateId.Activity(timed.id) })
        val app = composeTestRule.activity.applicationContext
        val finish =
            hasText(composeTestRule.activity.getString(R.string.daily_finish)) and hasClickAction() and isEnabled()
        composeTestRule.waitUntil(5_000) {
            RuntimeDeadlineIntentCodec.existingPendingIntent(app) != null &&
                composeTestRule.onAllNodes(finish).fetchSemanticsNodes().size == 1
        }
        composeTestRule.onNode(finish).assertIsDisplayed().performClick()
        composeTestRule.waitUntil(5_000) {
            live.getActiveSession() == null &&
                plans.getPlan(timedPlan.id)?.status == PlanEntryStatus.FULFILLED &&
                RuntimeDeadlineIntentCodec.existingPendingIntent(app) == null
        }
        assertEquals(1, planExecutionCount(timedPlan.id.value))

        composeTestRule.onNodeWithTag("primary-tab-plan").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(noLive.name).fetchSemanticsNodes().isNotEmpty()
        }
        val noLiveAction = composeTestRule.onNodeWithTag("plan-plan-action-${noLivePlan.id.value}")
        noLiveAction.revealInViewport()
        composeTestRule.waitForIdle()
        noLiveAction.performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession
                ?.quickDraft != null
        }
        composeTestRule.onNodeWithTag("plan-execution-submit").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null &&
                plans.getPlan(noLivePlan.id)?.status == PlanEntryStatus.FULFILLED
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodes(hasTestTag("plan-plan-action-${noLivePlan.id.value}"))
                .fetchSemanticsNodes()
                .isEmpty()
        }

        // The returned Plan retains the scroll used to reach the no-live action. Model completion
        // and removal of that row do not put the week selector back in the viewport.
        composeTestRule.onNodeWithTag("plan-displayed-week-action").revealInViewport()
        composeTestRule.onNodeWithTag("plan-displayed-week-action").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("plan-displayed-week-action").assertCountEquals(1)
        composeTestRule.onNodeWithTag("plan-plan-action-${noLivePlan.id.value}").assertDoesNotExist()
        assertNull(live.getActiveSession())
        assertEquals(1, planExecutionCount(noLivePlan.id.value))
    }

    @Test
    fun lateLiveConflictPreservesTheCurrentRuntimeUntilTheUserConfirmsThePlanStart() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val library = LibraryRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val plans = PlanRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val planned =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Late conflict plan $suffix",
                    null,
                    TimeTrackingMode.STOPWATCH,
                    null,
                    ActivityTemplateSettings(startCountdown = Duration.ofSeconds(1)),
                ),
                createdAt = now,
            )
        val unrelated =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Late conflict active $suffix", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = now.plusMillis(1),
            )
        val plan =
            plans.createActivityPlanFromTemplate(planned.id, PlanSchedule.FloatingDay(today), now.plusMillis(2))

        // Daily retains its selected day across Activity instances and midnight.
        val dailyController = LifeTracingRuntimeGraph.from(composeTestRule.activity).dailyController
        composeTestRule.runOnUiThread {
            dailyController.dispatch(DailyAction.Today)
            dailyController.dispatch(DailyAction.PreviousDay)
        }
        assertEquals(today.minusDays(1), dailyController.state.value.selectedDate)
        openDailyPlan(plan.id, planned.name)
        assertEquals(today, dailyController.state.value.selectedDate)
        val unrelatedExecution =
            launchPlanWithBlockedCommit {
                assertNull(live.getActiveSession())
                assertEquals(0, planExecutionCount(plan.id.value))
                val unrelatedStartedAt = Instant.now()
                library.startActivityFromTemplate(unrelated.id, unrelatedStartedAt, unrelatedStartedAt, zone)
            }
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithText(
                    composeTestRule.activity.getString(R.string.launcher_switch_current),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }

        assertEquals(0, planExecutionCount(plan.id.value))
        assertEquals(PlanEntryStatus.PLANNED, plans.getPlan(plan.id)?.status)
        assertEquals(unrelatedExecution.id, live.getActiveSession()?.activityExecutionId)
        assertFalse(library.getRecent(100).any { it.id == LibraryTemplateId.Activity(planned.id) })
        composeTestRule.onNodeWithText(unrelated.name).assertIsDisplayed()
        composeTestRule.onNodeWithTag("primary-tab-library").assertIsDisplayed()
        composeTestRule.onNodeWithTag("live-switch-confirm").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null
        }
        val startedPlan = live.getActiveRuntime() as com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
        assertEquals(plan.id, startedPlan.execution.planEntryId)
        assertEquals(1, planExecutionCount(plan.id.value))
        clearLiveSession(live)
    }

    @Test
    @Suppress("LongMethod")
    fun productionRouteRejectsStalePlanButKeepsFrozenSourceDivergenceExecutable() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val plans = PlanRepository.create(composeTestRule.activity)
        val reads = PlanReadRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val staleTemplate =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Stale production plan $suffix", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = now,
            )
        val stalePlan =
            plans.createActivityPlanFromTemplate(
                staleTemplate.id,
                PlanSchedule.FloatingDay(today),
                now.plusMillis(1),
            )
        val staleIdentity = reads.getFocusedAction(stalePlan.id).identity

        openDailyPlan(stalePlan.id, staleTemplate.name)
        val moved =
            plans.reschedulePlanEntry(
                staleIdentity,
                PlanSchedule.ExactDay(today.atTime(23, 59), zone),
                Instant.now().plusSeconds(1),
            )
        composeTestRule.onNodeWithTag("plan-execution-submit").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithText(
                    composeTestRule.activity.getString(R.string.plan_execution_stale),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertEquals(0, planExecutionCount(stalePlan.id.value))
        assertEquals(moved.actionIdentity(), plans.getPlan(stalePlan.id)?.actionIdentity())
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.plan_execution_reload))
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null &&
                composeTestRule
                    .onAllNodes(hasTestTag("daily-plan-action-${stalePlan.id.value}"))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
        }

        val sourceAt = Instant.now()
        val sourceTemplate =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Frozen source plan $suffix", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = sourceAt,
            )
        val sourcePlan =
            plans.createActivityPlanFromTemplate(
                sourceTemplate.id,
                PlanSchedule.FloatingDay(today),
                sourceAt.plusMillis(1),
            )
        val original = reads.getFocusedAction(sourcePlan.id)
        val originalSnapshot = (original.snapshot as FocusedPlanAction.Snapshot.Activity).value
        openDailyPlan(sourcePlan.id, sourceTemplate.name)
        authoring.saveActivityTemplate(
            sourceTemplate.id,
            sourceTemplate.revision,
            sourceTemplate.toAuthoringDraft().copy(name = "Changed source $suffix"),
            Instant.now(),
        )
        composeTestRule.onNodeWithTag("plan-execution-submit").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null
        }

        val active =
            requireNotNull(
                live.getActiveRuntime(),
            ) as com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
        assertEquals(sourcePlan.id, active.execution.planEntryId)
        val renamed = originalSnapshot.copy(name = "Changed source $suffix")
        assertEquals(renamed, active.snapshot)
        val retained = (reads.getFocusedAction(sourcePlan.id).snapshot as FocusedPlanAction.Snapshot.Activity).value
        assertEquals(renamed, retained)
        assertEquals(1, planExecutionCount(sourcePlan.id.value))
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(renamed.name).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(renamed.name).assertIsDisplayed()
        clearLiveSession(live)
    }

    @Test
    fun sequencePlanStartUsesProductionRouteAndReturnsToUsableDailyRuntime() {
        val suffix = System.nanoTime().toString()
        val now = Instant.now()
        val today = now.atZone(ZoneId.systemDefault()).toLocalDate()
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        val plans = PlanRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val activity =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Planned sequence step $suffix", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = now,
            )
        val sequence =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Planned sequence $suffix",
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("step"),
                                    0,
                                    StepActivityDraft.FromTemplate(activity.id),
                                ),
                            ),
                        ),
                ),
                createdAt = now.plusMillis(1),
            )
        val plan =
            plans.createSequencePlanFromTemplate(
                sequence.id,
                PlanSchedule.FloatingDay(today),
                now.plusMillis(2),
            )
        composeTestRule.runOnUiThread {
            LifeTracingRuntimeGraph
                .from(composeTestRule.activity)
                .dailyController
                .dispatch(com.alexandr5476.lifetracing.daily.DailyAction.Today)
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(sequence.name).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule
            .onNodeWithTag("daily-plan-action-${plan.id.value}")
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession
                ?.controller
                ?.state
                ?.value
                ?.prepared is com.alexandr5476.lifetracing.plan.PlanExecutionLoad.Content
        }
        composeTestRule.onNodeWithTag("plan-execution-submit").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.planExecutionRouteSessions.activeSession == null
        }

        val active = requireNotNull(daily().active) as DailyActive.Sequence
        assertEquals(plan.id, active.runtime.execution.planEntryId)
        assertEquals(PlanEntryStatus.PLANNED, plans.getPlan(plan.id)?.status)
        assertTrue(
            DailyReadRepository
                .create(composeTestRule.activity)
                .getDaily(
                    com.alexandr5476.lifetracing.domain
                        .DailyQuery(today, Instant.now(), 100),
                ).dayPlans
                .single { it.plan.id == plan.id }
                .engaged,
        )
        clearLiveSession(live)
    }

    @Test
    fun productionExpandedSequenceSystemBackReleasesExactSessionAndAllowsTheNextExecution() {
        val suffix = System.nanoTime().toString()
        val name = "Expanded route $suffix"
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val createdAt = Instant.now()
        val activity =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Expanded step $suffix", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = createdAt,
            )
        val sequence =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    name,
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("step"),
                                    0,
                                    StepActivityDraft.FromTemplate(activity.id),
                                ),
                            ),
                        ),
                ),
                createdAt = createdAt.plusMillis(1),
            )
        val started =
            LibraryRepository.create(composeTestRule.activity).startSequenceFromTemplate(
                sequence.id,
                createdAt.plusMillis(2),
                createdAt.plusMillis(2),
                ZoneId.systemDefault(),
                sequence.revision,
            )

        recreateActivity()
        expandSequence(started.execution.id)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession != null
        }
        composeTestRule
            .onNodeWithTag("expanded-heading")
            .assertIsDisplayed()
        val firstSession = requireNotNull(composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession)
        assertEquals(started.execution.id, firstSession.executionId)

        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession == null
        }
        composeTestRule.onNodeWithTag("primary-tab-day").assertIsDisplayed()
        expandSequence(started.execution.id)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession != null
        }
        composeTestRule
            .onNodeWithTag("expanded-heading")
            .assertIsDisplayed()
        val retained = requireNotNull(composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession)
        assertNotSame(firstSession, retained)
        assertEquals(started.execution.id, retained.executionId)

        recreateActivity()
        composeTestRule.waitForIdle()
        assertSame(retained, composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession)
        assertEquals(started.execution.id, retained.controller.executionId)

        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession == null
        }
        live.endSequenceEarly(started.execution.id, Instant.now())
        val secondStartedAt = Instant.now()
        val second =
            LibraryRepository.create(composeTestRule.activity).startSequenceFromTemplate(
                sequence.id,
                secondStartedAt,
                secondStartedAt,
                ZoneId.systemDefault(),
                sequence.revision,
            )
        assertNotEquals(started.execution.id, second.execution.id)
        composeTestRule.runOnUiThread {
            LifeTracingRuntimeGraph.from(composeTestRule.activity).dailyController.dispatch(DailyAction.Retry)
        }
        composeTestRule.waitUntil(5_000) {
            val controller =
                LifeTracingRuntimeGraph
                    .from(composeTestRule.activity)
                    .dailyController
            val active =
                (controller.state.value.load as? DailyLoadState.Content)
                    ?.daily
                    ?.active
            val activeExecutionId =
                (active as? DailyActive.Sequence)
                    ?.runtime
                    ?.execution
                    ?.id
            activeExecutionId == second.execution.id
        }
        expandSequence(second.execution.id)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession
                ?.executionId == second.execution.id
        }
        assertEquals(
            second.execution.id,
            requireNotNull(
                composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession,
            ).controller.executionId,
        )

        live.endSequenceEarly(second.execution.id, Instant.now())
        recreateActivity()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.expandedLiveSequenceRouteSessions.activeSession ==
                null
        }
        composeTestRule.onNodeWithTag("primary-tab-day").assertIsDisplayed()
    }

    @Test
    fun pristineProductionNewSequenceDoneCreatesOnceAndReturnsToLibrary() {
        val library = LibraryRepository.create(composeTestRule.activity)
        val before = library.search("", LibraryKindFilter.SEQUENCES).map { it.id }.toSet()
        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("library-search")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        val retainedLibrary =
            composeTestRule.activity.libraryControllerOwner.get {
                error(
                    "Library must be initialized",
                )
            }
        composeTestRule.waitUntil(5_000) { retainedLibrary.state.value.browse is LibraryLoad.Content }
        val beforeRefresh = retainedLibrary.state.value.browseRequestId
        openLibraryCreation(R.string.library_new_sequence)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession
                ?.controller
                ?.state
                ?.value
                ?.load is SequenceTemplateEditorLoad.Ready
        }
        val editor =
            requireNotNull(
                composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession,
            ).controller
        val done =
            composeTestRule.onLazyNode(
                hasTestTag("sequence-editor-save"),
            )
        val retained = done.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        composeTestRule.runOnUiThread {
            retained()
            retained()
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession == null
        }
        composeTestRule.runOnUiThread {
            retained()
            editor.save()
        }
        composeTestRule.waitForIdle()
        val added = library.search("", LibraryKindFilter.SEQUENCES).filter { it.id !in before }
        assertEquals(1, added.size)
        val id = (added.single().id as LibraryTemplateId.Sequence).id
        val canonical =
            requireNotNull(
                TemplateAuthoringRepository.create(composeTestRule.activity).getSequenceTemplateAuthoringState(id),
            )
        assertEquals(id, canonical.sequence.id)
        assertEquals(1L, canonical.sequence.revision)
        assertTrue(canonical.sequence.nodes.isEmpty())
        assertEquals("", canonical.sequence.name)
        assertTrue(
            canonical.sequence.statisticsSeriesId.value
                .isNotBlank(),
        )
        composeTestRule.waitUntil(5_000) {
            (retainedLibrary.state.value.browse as? LibraryLoad.Content)
                ?.value
                ?.contents
                ?.sequences
                ?.any { it.id == LibraryTemplateId.Sequence(id) } == true
        }
        assertEquals(beforeRefresh + 1, retainedLibrary.state.value.browseRequestId)
        composeTestRule
            .onNodeWithTag("library-search")
            .revealInViewport()
            .assertIsDisplayed()
    }

    @Test
    fun productionSequenceEditorRetainsInvalidTextAcrossRecreationThenDiscardsOrCommitsCleanly() {
        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        openLibraryCreation(R.string.library_new_sequence)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession != null
        }
        val first = requireNotNull(composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession)
        composeTestRule.waitUntil(5_000) {
            first.controller.state.value.load is SequenceTemplateEditorLoad.Ready
        }
        composeTestRule.runOnUiThread {
            first.controller.updateNumberInput(SequenceEditorInputKey.SEQUENCE_START_COUNTDOWN, "bad", 0, 0) {}
        }

        recreateActivity()
        composeTestRule.waitForIdle()

        assertSame(first, composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession)
        assertEquals(
            "bad",
            first.controller.state.value
                .inputText(SequenceEditorInputKey.SEQUENCE_START_COUNTDOWN, "0"),
        )
        assertTrue(
            first.controller.state.value
                .inputIsInvalid(SequenceEditorInputKey.SEQUENCE_START_COUNTDOWN),
        )
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule
            .onNodeWithText(
                composeTestRule.activity.getString(R.string.editor_discard_title),
            ).assertIsDisplayed()
        composeTestRule
            .onNodeWithText(
                composeTestRule.activity.getString(R.string.editor_discard),
            ).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession == null
        }

        val name = "Sequence editor ${System.nanoTime()}"
        openLibraryCreation(R.string.library_new_sequence)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession != null
        }
        val second = requireNotNull(composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession)
        composeTestRule.waitUntil(5_000) {
            second.controller.state.value.load is SequenceTemplateEditorLoad.Ready
        }
        val firstStep = DraftIdentity.New("first")
        val secondStep = DraftIdentity.New("second")
        composeTestRule.runOnUiThread {
            second.controller.updateDraft {
                it.copy(
                    name = name,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    firstStep,
                                    0,
                                    StepActivityDraft.Local(
                                        ActivitySnapshotDraft("First", null, TimeTrackingMode.STOPWATCH, null),
                                    ),
                                ),
                            ),
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    secondStep,
                                    1,
                                    StepActivityDraft.Local(
                                        ActivitySnapshotDraft("Second", null, TimeTrackingMode.STOPWATCH, null),
                                    ),
                                ),
                            ),
                        ),
                )
            }
            second.controller.enterManipulation(firstStep)
            second.controller.moveManipulation(secondStep, SequenceDropDestination(position = 0))
            second.controller.moveManipulation(firstStep, SequenceDropDestination(position = 0))
            second.controller.undoManipulation()
            second.controller.selectManipulation(secondStep)
        }
        val manipulationDraft =
            second.controller.state.value
                .readyDraft()
        recreateActivity()
        composeTestRule.waitForIdle()
        assertSame(second, composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession)
        assertEquals(
            manipulationDraft,
            second.controller.state.value
                .readyDraft(),
        )
        assertEquals(
            secondStep,
            second.controller.state.value.manipulation
                ?.selected,
        )
        assertTrue(
            second.controller.state.value.manipulation
                ?.canUndo == true,
        )
        assertTrue(
            second.controller.state.value.manipulation
                ?.canRedo == true,
        )
        val library = composeTestRule.activity.libraryControllerOwner.get { error("Library must already exist") }
        composeTestRule.waitUntil(5_000) { library.state.value.browse is LibraryLoad.Content }
        val beforeApply = library.state.value.browseRequestId
        composeTestRule
            .onLazyNode(hasText(composeTestRule.activity.getString(R.string.sequence_editor_apply)))
            .performClick()
        composeTestRule.waitUntil(5_000) { second.controller.state.value.appliedGeneration == 1L }
        composeTestRule.waitForIdle()
        assertEquals(beforeApply + 1, library.state.value.browseRequestId)
        recreateActivity()
        composeTestRule.waitForIdle()
        assertSame(second, composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession)
        assertEquals(beforeApply + 1, library.state.value.browseRequestId)
        composeTestRule.runOnUiThread {
            second.controller.updateDraft { it.copy(shortComment = "Second explicit Apply") }
            val currentStep =
                second.controller.state.value
                    .readyDraft()!!
                    .nodes
                    .first()
            second.controller.enterManipulation(currentStep.identity)
        }
        composeTestRule
            .onLazyNode(hasText(composeTestRule.activity.getString(R.string.sequence_editor_apply)))
            .performClick()
        composeTestRule.waitUntil(5_000) { second.controller.state.value.appliedGeneration == 2L }
        composeTestRule.waitForIdle()
        assertEquals(beforeApply + 2, library.state.value.browseRequestId)
        recreateActivity()
        composeTestRule.waitForIdle()
        assertSame(second, composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession)
        assertEquals(beforeApply + 2, library.state.value.browseRequestId)
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession == null
        }
        composeTestRule.waitForIdle()
        assertEquals(beforeApply + 2, library.state.value.browseRequestId)
        composeTestRule
            .onNode(
                hasText(composeTestRule.activity.getString(R.string.library_search_hint)) and hasSetTextAction(),
            ).performTextInput(name)
        val sequenceRow = hasText(name) and hasClickAction() and hasSetTextAction().not()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodes(sequenceRow).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNode(sequenceRow).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession != null
        }
        val existing = requireNotNull(composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession)
        composeTestRule.waitUntil(5_000) {
            existing.controller.state.value.load is SequenceTemplateEditorLoad.Ready
        }
        composeTestRule.runOnUiThread { existing.controller.updateDraft { it.copy(shortComment = "retained") } }
        recreateActivity()
        composeTestRule.waitForIdle()
        assertSame(existing, composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession)
        assertEquals(
            "retained",
            existing.controller.state.value
                .readyDraft()
                ?.shortComment,
        )
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule
            .onNodeWithText(
                composeTestRule.activity.getString(R.string.editor_discard),
            ).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession == null
        }
        composeTestRule.onNode(sequenceRow).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession
                ?.controller
                ?.state
                ?.value
                ?.load is SequenceTemplateEditorLoad.Ready
        }
        val beforeDone = library.state.value.browseRequestId
        val done =
            composeTestRule.onLazyNode(
                hasTestTag("sequence-editor-save"),
            )
        val retainedDone = done.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        done.performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceTemplateEditorRouteSessions.activeSession == null
        }
        composeTestRule.runOnUiThread { retainedDone() }
        composeTestRule.waitForIdle()
        assertEquals(beforeDone + 1, library.state.value.browseRequestId)
    }

    @Test
    fun productionLauncherSessionSurvivesActivityRecreationAndIsReleasedOnlyWhenPopped() {
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.daily_start_activity)).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession != null
        }
        val first = requireNotNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
        val pending = LibraryTemplateId.Activity(ActivityTemplateId("pending"))
        composeTestRule.runOnUiThread { first.interaction.select(pending) }

        recreateActivity()
        composeTestRule.waitForIdle()

        assertSame(first, composeTestRule.activity.startActivityRouteSessions.activeSession)
        assertEquals(pending, first.interaction.pendingSelectionId)
        composeTestRule.onNodeWithTag("launcher-search").assertExists()
        val launcherHost = composeTestRule.activity
        composeTestRule.runOnUiThread {
            launcherHost.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession == null
        }
        assertNull(composeTestRule.activity.startActivityRouteSessions.activeSession)

        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.daily_start_activity)).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession != null
        }
        val next: StartActivityRouteSession =
            requireNotNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
        assertNotSame(first, next)
        assertNull(next.interaction.pendingSelectionId)
        assertNull(next.interaction.quickEditor)
        assertEquals(0, next.interaction.browsePath.size)

        composeTestRule.onNodeWithTag("launcher-search").assertExists()
        deviceBack()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession == null
        }
    }

    @Test
    fun productionDirtyEditorSessionSurvivesActivityRecreationAndReleasesOnlyAfterRoutePop() {
        val name = "Dirty editor ${System.nanoTime()}"
        composeTestRule
            .onNodeWithTag("primary-tab-library")
            .performClick()
        openLibraryCreation(R.string.library_new_activity)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.activityTemplateEditorRouteSessions.activeSession != null
        }
        val session = requireNotNull(composeTestRule.activity.activityTemplateEditorRouteSessions.activeSession)
        val controller = session.controller
        composeTestRule
            .onNode(hasText(composeTestRule.activity.getString(R.string.activity_editor_name)) and hasSetTextAction())
            .performTextInput(name)
        // Capture the accepted text without waiting for a Compose frame before the recreation.
        val submitted = controller.state.value

        recreateActivity()
        composeTestRule.waitForIdle()

        assertSame(session, composeTestRule.activity.activityTemplateEditorRouteSessions.activeSession)
        assertSame(
            controller,
            requireNotNull(composeTestRule.activity.activityTemplateEditorRouteSessions.activeSession).controller,
        )
        val retainedState = controller.state.value
        val retainedDraft = retainedState.readyDraft()
        assertEquals("The edit must reach the controller before recreation", name, submitted.readyDraft()?.name)
        assertTrue(submitted.dirty)
        assertEquals("The new window must not clear an accepted edit", name, retainedDraft?.name)
        assertTrue(retainedState.dirty)
        composeTestRule.onNode(hasText(name) and hasSetTextAction()).assertIsDisplayed()
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        assertSame(session, composeTestRule.activity.activityTemplateEditorRouteSessions.activeSession)
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.editor_discard))
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.activityTemplateEditorRouteSessions.activeSession == null
        }
    }

    @Test
    fun productionLibraryControllerAndProjectionSurviveActivityRecreation() {
        val name = "Retained library ${System.nanoTime()}"
        TemplateAuthoringRepository.create(composeTestRule.activity).createActivityTemplate(
            ActivityTemplateDraft(name, null, TimeTrackingMode.STOPWATCH, null),
            createdAt = Instant.now(),
        )
        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
        }
        val controller =
            composeTestRule.activity.libraryControllerOwner.get {
                error("Library route must initialize the retained controller")
            }
        val projection = controller.state.value
        composeTestRule.waitUntil(5_000) {
            controller.state.value.browse is LibraryLoad.Content &&
                controller.state.value.organization is LibraryLoad.Content
        }
        composeTestRule.waitForIdle()
        val publicationStarted = CompletableDeferred<Unit>()
        val releasePublication = CompletableDeferred<Unit>()
        controller.deferNextSearchPublicationForTest {
            publicationStarted.complete(Unit)
            releasePublication.await()
        }
        composeTestRule
            .onNode(hasText(composeTestRule.activity.getString(R.string.library_search_hint)) and hasSetTextAction())
            .performTextInput(name)
        composeTestRule.waitUntil(5_000) { publicationStarted.isCompleted }

        try {
            recreateActivity()

            val recreated =
                composeTestRule.activity.libraryControllerOwner.get {
                    error("Activity recreation must reuse the retained controller")
                }
            assertSame(controller, recreated)
            composeTestRule.runOnUiThread { releasePublication.complete(Unit) }
            composeTestRule.waitUntil(5_000) {
                (recreated.state.value.search as? LibraryLoad.Content)
                    ?.value
                    ?.any { it.name == name } == true
            }
            composeTestRule.waitForIdle()
            assertEquals(projection.browse, recreated.state.value.browse)
            assertEquals(2, composeTestRule.onAllNodesWithText(name).fetchSemanticsNodes().size)
        } finally {
            releasePublication.complete(Unit)
        }
    }

    @Test
    fun committedActivityCatalogChangeRefreshesTheRetainedLibraryAcrossTheRecreationBoundary() {
        val oldName = "Catalog before commit ${System.nanoTime()}"
        val newName = "Catalog after commit ${System.nanoTime()}"
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val created =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(oldName, null, TimeTrackingMode.STOPWATCH, null),
                createdAt = Instant.now(),
            )
        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(oldName).fetchSemanticsNodes().isNotEmpty()
        }
        val controller =
            composeTestRule.activity.libraryControllerOwner.get {
                error("Library route must initialize the retained controller")
            }
        authoring.saveActivityTemplate(
            created.id,
            created.revision,
            created.toAuthoringDraft().copy(name = newName),
            Instant.now(),
        )
        composeTestRule.runOnUiThread {
            composeTestRule.activity.libraryControllerOwner.refreshIfInitialized()
        }

        recreateActivity()

        assertSame(
            controller,
            composeTestRule.activity.libraryControllerOwner.get {
                error("Activity recreation must retain the catalog controller")
            },
        )
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(newName).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(oldName).assertDoesNotExist()
    }

    @Test
    fun productionLibraryEntersAndPopsOnTheExistingDailyStack() {
        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        composeTestRule
            .onNodeWithTag("library-search")
            .assertIsDisplayed()

        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }

        composeTestRule.onNodeWithTag("library-search").assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(
                composeTestRule.activity.getString(R.string.daily_previous_day),
            ).assertIsDisplayed()
    }

    @Test
    fun libraryPlayRevealsTheSingleActiveExecutionOnTodayAndSurvivesRecreation() {
        val fixture = returnFixture(countdown = Duration.ZERO, withMainValue = false)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        try {
            composeTestRule
                .onNodeWithContentDescription(
                    composeTestRule.activity.getString(R.string.daily_previous_day),
                ).performClick()
            enterFilteredFolderSearch(fixture)
            val play = composeTestRule.onNodeWithTag("library-quick-start").revealInViewport()
            val retained = requireNotNull(play.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            composeTestRule.runOnUiThread {
                retained()
                retained()
            }
            composeTestRule.waitUntil(5_000) {
                live.getActiveSession() != null &&
                    composeTestRule.activity.startActivityRouteSessions.activeSession == null
            }
            val id = requireNotNull(live.getActiveSession()?.activityExecutionId)

            fun verify() {
                composeTestRule.onNodeWithTag("library-search").assertDoesNotExist()
                composeTestRule
                    .onNodeWithContentDescription(
                        composeTestRule.activity.getString(R.string.daily_return_today),
                    ).assertDoesNotExist()
                composeTestRule.waitUntil(5_000) {
                    composeTestRule.onAllNodesWithText(fixture.activity.name).fetchSemanticsNodes().isNotEmpty()
                }
                composeTestRule.onNodeWithText(fixture.activity.name).assertIsDisplayed()
                assertEquals(id, live.getActiveSession()?.activityExecutionId)
                assertEquals(1, durableCount("activity_executions", fixture.activity.id.value))
            }
            verify()
            composeTestRule.activityRule.scenario.recreate()
            composeTestRule.runOnUiThread { retained() }
            verify()
        } finally {
            clearLiveSession(live)
        }
    }

    @Test
    fun replacingActiveActivityHasOneChoiceAndKeepsTheSameExecutionAndStart() {
        val fixture = returnFixture(countdown = Duration.ofSeconds(30), withMainValue = false)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val now = Instant.now()
        val existing =
            fixture.authoring.createActivityTemplate(
                ActivityTemplateDraft("Original ${System.nanoTime()}", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = now,
            )
        val running = fixture.library.startActivityFromTemplate(existing.id, now, now, ZoneId.systemDefault())
        try {
            refreshToday()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithText(existing.name).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithText(existing.name).revealInViewport().performClick()
            composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.live_replace)).performClick()
            composeTestRule.onNodeWithTag("launcher-search").performTextReplacement(fixture.query)
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithText(fixture.activity.name).fetchSemanticsNodes().isNotEmpty() &&
                    composeTestRule.activity.startActivityRouteSessions.activeSession
                        ?.controller
                        ?.state
                        ?.value
                        ?.search is com.alexandr5476.lifetracing.launcher.LauncherLoad.Content
            }
            val select = composeTestRule.activity.getString(R.string.launcher_select_template, fixture.activity.name)
            val options = composeTestRule.activity.getString(R.string.launcher_options_for, fixture.activity.name)
            composeTestRule.onNodeWithText("${fixture.query} sequence").assertDoesNotExist()
            composeTestRule.onNodeWithContentDescription(options).assertDoesNotExist()
            composeTestRule.onAllNodesWithContentDescription(select).assertCountEquals(1)
            composeTestRule.onNodeWithContentDescription(select).revealInViewport().performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.activity.startActivityRouteSessions.activeSession == null &&
                    composeTestRule.onAllNodesWithText(fixture.activity.name).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithText(fixture.activity.name).assertIsDisplayed()
            val updated = live.getActiveRuntime() as com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
            assertEquals(running.id, updated.execution.id)
            assertEquals(running.startedAt, updated.execution.startedAt)
            assertEquals(fixture.activity.name, updated.snapshot.name)
            assertEquals(1, durableCount("activity_executions", fixture.activity.id.value))
            assertEquals(0, durableCount("activity_executions", existing.id.value))
        } finally {
            clearLiveSession(live)
        }
    }

    @Test
    fun librarySequenceOptionsKeepOneInstantAndShowTheReconciledStepOnToday() {
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val suffix = System.nanoTime().toString()
        val sequence =
            TemplateAuthoringRepository.create(composeTestRule.activity).createSequenceTemplate(
                SequenceTemplateDraft(
                    "Workout $suffix",
                    null,
                    settings = SequenceTemplateSettings(autoAdvance = true),
                    nodes =
                        listOf("Timer $suffix", "Stopwatch $suffix").mapIndexed { index, name ->
                            val timer = index == 0
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("step$index"),
                                    index,
                                    StepActivityDraft.Local(
                                        ActivitySnapshotDraft(
                                            name,
                                            null,
                                            if (timer) TimeTrackingMode.TIMER else TimeTrackingMode.STOPWATCH,
                                            if (timer) Duration.ofMinutes(5) else null,
                                        ),
                                        false,
                                    ),
                                ),
                            )
                        },
                ),
                createdAt = Instant.now().minusSeconds(600),
            )
        try {
            composeTestRule.onNodeWithTag("primary-tab-library").performClick()
            composeTestRule.onNodeWithTag("library-search").performTextInput(sequence.name)
            val label = composeTestRule.activity.getString(R.string.launcher_sequence_options_for, sequence.name)
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithContentDescription(label).revealInViewport().performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag("launcher-elapsed").fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag("launcher-options-end").assertDoesNotExist()
            val elapsed = composeTestRule.onNodeWithTag("launcher-elapsed")
            elapsed.performTextReplacement("7")
            val session = requireNotNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
            val draft = requireNotNull(session.controller.state.value.sequenceOptions)
            val startedAt = requireNotNull(draft.resolve(Instant.now(), ZoneId.systemDefault()).instant)
            assertEquals(0, durableCount("sequence_executions", sequence.id.value))
            recreateActivity()
            assertEquals(draft, session.controller.state.value.sequenceOptions)
            elapsed.assertTextContains("7")
            val save = composeTestRule.onNodeWithTag("launcher-options-save").revealInViewport()
            val submit = requireNotNull(save.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            composeTestRule.runOnUiThread {
                submit()
                submit()
            }
            composeTestRule.waitUntil(5_000) {
                live.getActiveSession()?.sequenceExecutionId != null &&
                    composeTestRule.activity.startActivityRouteSessions.activeSession == null
            }
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithText("Stopwatch $suffix").fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithText("Stopwatch $suffix").assertIsDisplayed()
            composeTestRule.onNodeWithTag("library-search").assertDoesNotExist()
            val active = (daily().active as DailyActive.Sequence).runtime
            assertEquals(startedAt.toEpochMilli(), active.execution.startedAt.toEpochMilli())
            assertEquals(startedAt.plusSeconds(300).toEpochMilli(), active.currentChild?.startedAt?.toEpochMilli())
            composeTestRule.runOnUiThread { submit() }
            assertEquals(1, durableCount("sequence_executions", sequence.id.value))
            assertEquals(active.execution.id, live.getActiveSession()?.sequenceExecutionId)
        } finally {
            clearLiveSession(live)
        }
    }

    @Test
    fun libraryConflictCanReturnToDayWithoutChangingEitherExecution() {
        val fixture = returnFixture(countdown = Duration.ZERO, withMainValue = false)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        val now = Instant.now()
        val existing =
            fixture.authoring.createActivityTemplate(
                ActivityTemplateDraft("Current ${System.nanoTime()}", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = now,
            )
        val running = fixture.library.startActivityFromTemplate(existing.id, now, now, ZoneId.systemDefault())
        try {
            enterFilteredFolderSearch(fixture)
            composeTestRule.onNodeWithTag("library-quick-start").revealInViewport().performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag("live-switch-confirm").fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithText(existing.name).assertIsDisplayed()
            composeTestRule.onNodeWithTag("primary-tab-day").performClick()
            composeTestRule.waitUntil(
                5_000,
            ) { composeTestRule.activity.startActivityRouteSessions.activeSession == null }
            assertEquals(running.id, live.getActiveSession()?.activityExecutionId)
            assertEquals(0, durableCount("activity_executions", fixture.activity.id.value))
        } finally {
            clearLiveSession(live)
        }
    }

    @Test
    @Suppress("LongMethod") // One production navigation round trip is the behavior under test.
    fun libraryOriginCancelKeepsRetainedBrowseStateAndCreatesNoDurableResidueOrRefresh() {
        val fixture = returnFixture(countdown = Duration.ofDays(1), withMainValue = false)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        enterFilteredFolderSearch(fixture)

        composeTestRule
            .onNodeWithTag("library-quick-start")
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession
                ?.controller
                ?.state
                ?.value
                ?.command is LauncherCommandState.Preflight
        }
        val session = requireNotNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
        val externalName = "${fixture.query} external cancel"
        fixture.authoring.createActivityTemplate(
            ActivityTemplateDraft(externalName, null, TimeTrackingMode.STOPWATCH, null),
            createdAt = Instant.now(),
        )

        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession == null
        }

        assertNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
        assertEquals(LauncherCommandState.Idle, session.controller.state.value.command)
        assertRetainedFilteredFolderState(fixture)
        composeTestRule.onNodeWithText(externalName).assertDoesNotExist()
        val freshLibrary = LibraryRepository.create(composeTestRule.activity)
        assertTrue(freshLibrary.search(externalName, LibraryKindFilter.ACTIVITIES).single().name == externalName)
        assertNull(freshLibrary.getRecent(100).firstOrNull { it.id == fixture.targetId })
        assertNull(live.getActiveSession())
        assertEquals(0, durableCount("activity_snapshots", fixture.activity.id.value))
        assertEquals(0, durableCount("activity_executions", fixture.activity.id.value))
        assertTrue(
            daily().completedHistory.none {
                it is CompletedActivityHistoryRoot && it.title == fixture.activity.name
            },
        )
    }

    @Test
    fun cancellingLibraryOptionsPreservesTheCatalogAndCreatesNoHistory() {
        val fixture = returnFixture(countdown = Duration.ZERO, withMainValue = false)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        enterFilteredFolderSearch(fixture)
        val choose = composeTestRule.activity.getString(R.string.launcher_options_for, fixture.activity.name)
        composeTestRule.onNodeWithContentDescription(choose).revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag("launcher-options-save").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.launcher_cancel))
            .revealInViewport()
            .performClick()
        composeTestRule.waitForIdle()
        assertNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
        assertRetainedFilteredFolderState(fixture)
        assertNull(live.getActiveSession())
        assertEquals(0, durableCount("activity_executions", fixture.activity.id.value))
        assertEquals(0, durableCount("activity_snapshots", fixture.activity.id.value))
    }

    @Test
    fun cancelFromAnOldEntryCannotDismissANewLibraryLaunch() {
        val fixture = returnFixture(countdown = Duration.ZERO, withMainValue = true)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        enterFilteredFolderSearch(fixture)

        fun openQuick() {
            composeTestRule.onNodeWithTag("library-quick-start").revealInViewport().performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.activity.startActivityRouteSessions.activeSession
                    ?.interaction
                    ?.quickEditor != null
            }
        }
        openQuick()
        val label = composeTestRule.activity.getString(R.string.launcher_cancel)
        val cancel = composeTestRule.onNodeWithText(label).revealInViewport()
        val stale = requireNotNull(cancel.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        cancel.performClick()
        assertRetainedFilteredFolderState(fixture)
        openQuick()
        val current = requireNotNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
        composeTestRule.runOnUiThread { stale() }
        composeTestRule.waitForIdle()
        assertSame(current, composeTestRule.activity.startActivityRouteSessions.activeSession)
        composeTestRule.onNodeWithText(label).revealInViewport().assertIsDisplayed()
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        assertRetainedFilteredFolderState(fixture)
        assertNull(live.getActiveSession())
        assertEquals(0, durableCount("activity_executions", fixture.activity.id.value))
    }

    @Test
    fun cancellingTheMainValueFromLibraryReturnsDirectlyToTheFilteredFolder() {
        val fixture = returnFixture(countdown = Duration.ZERO, withMainValue = true)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        enterFilteredFolderSearch(fixture)
        composeTestRule.onNodeWithTag("library-quick-start").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession
                ?.interaction
                ?.quickEditor != null
        }
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.launcher_cancel))
            .revealInViewport()
            .performClick()
        composeTestRule.waitForIdle()
        assertNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
        assertRetainedFilteredFolderState(fixture)
        assertNull(live.getActiveSession())
        assertEquals(0, durableCount("activity_executions", fixture.activity.id.value))
        assertEquals(0, durableCount("activity_snapshots", fixture.activity.id.value))
    }

    @Test
    @Suppress("LongMethod") // Assertions cover the complete production commit/return boundary.
    fun libraryNoLiveMarkConfirmsHistoryAndRefreshesTheRetainedFilteredFolder() {
        val fixture = returnFixture(countdown = Duration.ZERO, withMainValue = true)
        val live = LiveSessionRepository.create(composeTestRule.activity)
        assertNull(live.getActiveSession())
        composeTestRule
            .onNodeWithContentDescription(composeTestRule.activity.getString(R.string.daily_previous_day))
            .performClick()
        composeTestRule
            .onNodeWithContentDescription(composeTestRule.activity.getString(R.string.daily_return_today))
            .assertIsDisplayed()
        enterFilteredFolderSearch(fixture)
        val beforeTemplate = requireNotNull(fixture.authoring.getActivityTemplate(fixture.activity.id))
        val beforeTrackable =
            fixture.library
                .getFolderContents(fixture.folderId)
                .activities
                .single { it.id == fixture.targetId }

        composeTestRule
            .onNodeWithTag("library-quick-start")
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession
                ?.interaction
                ?.quickEditor != null
        }
        val session = requireNotNull(composeTestRule.activity.startActivityRouteSessions.activeSession)
        assertNull(session.interaction.pendingSelectionId)
        assertEquals(0, durableCount("activity_snapshots", fixture.activity.id.value))
        assertEquals(0, durableCount("activity_executions", fixture.activity.id.value))
        assertNull(fixture.library.getRecent(100).firstOrNull { it.id == fixture.targetId })

        val externalName = "${fixture.query} canonical refresh"
        fixture.authoring.createActivityTemplate(
            ActivityTemplateDraft(externalName, null, TimeTrackingMode.STOPWATCH, null),
            createdAt = Instant.now(),
        )
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.launcher_complete))
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.startActivityRouteSessions.activeSession == null
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(externalName).fetchSemanticsNodes().isNotEmpty()
        }

        assertRetainedFilteredFolderState(fixture)
        composeTestRule.onNodeWithText(externalName).assertIsDisplayed()
        val freshLibrary = LibraryRepository.create(composeTestRule.activity)
        val afterTrackable = freshLibrary.search(fixture.activity.name, LibraryKindFilter.ACTIVITIES).single()
        val afterTemplate =
            requireNotNull(
                TemplateAuthoringRepository.create(composeTestRule.activity).getActivityTemplate(fixture.activity.id),
            )
        assertEquals(beforeTemplate.revision, afterTemplate.revision)
        assertEquals(beforeTemplate.statisticsSeriesId, afterTemplate.statisticsSeriesId)
        assertEquals(beforeTrackable.folderId, afterTrackable.folderId)
        assertEquals(beforeTrackable.tagIds, afterTrackable.tagIds)
        assertEquals(beforeTrackable.pinnedRank, afterTrackable.pinnedRank)
        assertTrue(requireNotNull(afterTrackable.lastUsedAt) >= fixture.createdAt)
        assertEquals(1, durableCount("activity_snapshots", fixture.activity.id.value))
        assertEquals(1, durableCount("activity_executions", fixture.activity.id.value))
        assertEquals(
            1,
            daily().completedHistory.count {
                it is CompletedActivityHistoryRoot && it.title == fixture.activity.name
            },
        )
        assertNull(live.getActiveSession())

        deviceBack()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(folderPath(fixture)).fetchSemanticsNodes().isEmpty()
        }
        deviceBack()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(fixture.activity.name).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule
            .onNodeWithContentDescription(composeTestRule.activity.getString(R.string.daily_return_today))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(fixture.activity.name).revealInViewport().assertIsDisplayed()
    }

    @Test
    fun productionEditorReturnRefreshesTheRetainedFilteredSearchFromCanonicalStorage() {
        val prefix = "S2C2-${System.nanoTime()}"
        val query = "$prefix match"
        val activityName = "$query activity"
        val sequenceName = "$query sequence"
        val renamed = "$prefix renamed"
        val newMatchingName = "$query new"
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val createdAt = Instant.now().minusSeconds(10)
        val activity =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(activityName, null, TimeTrackingMode.STOPWATCH, null),
                createdAt = createdAt,
            )
        authoring.createSequenceTemplate(
            SequenceTemplateDraft(sequenceName, null),
            createdAt = createdAt.plusMillis(1),
        )

        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(activityName).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule
            .onNode(hasText(composeTestRule.activity.getString(R.string.library_search_hint)) and hasSetTextAction())
            .performTextInput(query)
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.library_filter_activities))
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(activityName).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(sequenceName).assertDoesNotExist()

        composeTestRule.onNodeWithText(activityName).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodes(hasText(activityName) and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNode(hasText(activityName) and hasSetTextAction()).performTextReplacement(renamed)
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.activity_editor_done))
            .revealInViewport()
            .performClick()

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithText(composeTestRule.activity.getString(R.string.library_search_empty))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText(query).assertIsDisplayed()
        composeTestRule.onNodeWithText(activityName).assertDoesNotExist()
        composeTestRule.onNodeWithText(sequenceName).assertDoesNotExist()
        assertEquals(renamed, authoring.getActivityTemplate(activity.id)?.name)

        openLibraryCreation(R.string.library_new_activity)
        composeTestRule
            .onNode(hasText(composeTestRule.activity.getString(R.string.activity_editor_name)) and hasSetTextAction())
            .performTextInput(newMatchingName)
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.creation_save))
            .revealInViewport()
            .performClick()

        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(newMatchingName).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(newMatchingName).assertIsDisplayed()
        composeTestRule.onNodeWithText(sequenceName).assertDoesNotExist()
    }

    private fun returnFixture(
        countdown: Duration,
        withMainValue: Boolean,
    ): ReturnFixture {
        val suffix = System.nanoTime().toString()
        val query = "S5C2-$suffix"
        val createdAt = Instant.now().minusSeconds(2)
        val authoring = TemplateAuthoringRepository.create(composeTestRule.activity)
        val library = LibraryRepository.create(composeTestRule.activity)
        val folderId = FolderId("folder-$suffix")
        val folderName = "S5C2 folder $suffix"
        library.createFolder(folderId, folderName, null, createdAt)
        val fields =
            if (withMainValue) {
                listOf(
                    ActivityFieldDraft(
                        DraftIdentity.New("main"),
                        0,
                        "S5C2 value $suffix",
                        CustomFieldType.NUMBER,
                        displayPrecision = 0,
                        defaultNumberScaled = 3,
                        isMainValue = true,
                    ),
                )
            } else {
                emptyList()
            }
        val activity =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "$query activity",
                    null,
                    if (withMainValue) TimeTrackingMode.NO_LIVE_TRACKING else TimeTrackingMode.STOPWATCH,
                    null,
                    settings = ActivityTemplateSettings(startCountdown = countdown),
                    fields = fields,
                ),
                createdAt = createdAt.plusMillis(1),
            )
        val sequence =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft("$query sequence", null),
                createdAt = createdAt.plusMillis(2),
            )
        val targetId = LibraryTemplateId.Activity(activity.id)
        library.moveActivityTemplateToFolder(activity.id, folderId, createdAt.plusMillis(3))
        library.moveSequenceTemplateToFolder(sequence.id, folderId, createdAt.plusMillis(3))
        library.createTagAndAssign(TagId("tag-$suffix"), "S5C2 tag $suffix", targetId, createdAt.plusMillis(4))
        library.pin(targetId)
        return ReturnFixture(query, createdAt, folderId, folderName, activity, targetId, authoring, library)
    }

    private fun enterFilteredFolderSearch(fixture: ReturnFixture) {
        composeTestRule.onNodeWithTag("primary-tab-library").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithText(fixture.folderName)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule
            .onNodeWithText(fixture.folderName)
            .revealInViewport()
            .performClick()
        composeTestRule
            .onNode(hasText(composeTestRule.activity.getString(R.string.library_search_hint)) and hasSetTextAction())
            .performTextInput(fixture.query)
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.library_filter_activities))
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(fixture.activity.name).fetchSemanticsNodes().isNotEmpty() &&
                composeTestRule.onAllNodesWithText("${fixture.query} sequence").fetchSemanticsNodes().isEmpty()
        }
        assertRetainedFilteredFolderState(fixture)
    }

    private fun folderPath(fixture: ReturnFixture): String {
        val root = composeTestRule.activity.getString(R.string.library_root)
        return "$root / ${fixture.folderName}"
    }

    private fun assertRetainedFilteredFolderState(fixture: ReturnFixture) {
        composeTestRule.onNodeWithText(fixture.query).assertIsDisplayed()
        composeTestRule
            .onNodeWithText(folderPath(fixture))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(fixture.activity.name).assertIsDisplayed()
        composeTestRule.onNodeWithText("${fixture.query} sequence").assertDoesNotExist()
    }

    private fun expandSequence(expectedExecutionId: SequenceExecutionId) {
        val expandSequence = hasTestTag("daily-expand-sequence") and hasClickAction() and isEnabled()
        val controller = LifeTracingRuntimeGraph.from(composeTestRule.activity).dailyController
        composeTestRule.waitUntil(5_000) {
            val load = controller.state.value.load as? DailyLoadState.Content
            val active = load?.daily?.active as? DailyActive.Sequence
            active?.runtime?.execution?.id == expectedExecutionId &&
                !controller.state.value.commandInFlight &&
                composeTestRule.onAllNodes(expandSequence, useUnmergedTree = true).fetchSemanticsNodes().size == 1
        }
        composeTestRule
            .onNode(expandSequence, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
    }

    private fun recreateActivity() {
        val previous = composeTestRule.activity
        val coordinator = LifeTracingRuntimeGraph.from(previous).coordinator
        val semanticGeneration = coordinator.semanticGeneration.value
        composeTestRule.activityRule.scenario.recreate()
        try {
            composeTestRule.waitUntil(5_000) {
                runCatching {
                    composeTestRule.activity !== previous &&
                        coordinator.semanticGeneration.value > semanticGeneration
                }.getOrDefault(false)
            }
        } catch (failure: androidx.compose.ui.test.ComposeTimeoutException) {
            val current = composeTestRule.activity
            throw AssertionError(
                "Recreation/foreground publication: newActivity=${current !== previous}, " +
                    "previousDestroyed=${previous.isDestroyed}, " +
                    "sameCoordinator=${LifeTracingRuntimeGraph.from(current).coordinator === coordinator}, " +
                    "semanticGeneration=$semanticGeneration -> ${coordinator.semanticGeneration.value}",
                failure,
            )
        }
        composeTestRule.waitForIdle()
    }

    // Keep the real countdown and production writer, but hold the final write until the fixture is ready.
    private fun <T> launchPlanWithBlockedCommit(beforeCommit: () -> T): T {
        val turn =
            LifeTracingRuntimeGraph
                .from(composeTestRule.activity)
                .coordinator.mutationGate
                .admit()
        try {
            composeTestRule.onNodeWithTag("plan-execution-submit").performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.activity.planExecutionRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.command is com.alexandr5476.lifetracing.plan.PlanExecutionCommandState.Committing
            }
            return beforeCommit()
        } finally {
            runBlocking { turn.run {} }
        }
    }

    private fun openDailyPlan(
        planId: PlanEntryId,
        title: String,
    ) {
        composeTestRule.runOnUiThread {
            LifeTracingRuntimeGraph
                .from(composeTestRule.activity)
                .dailyController
                .dispatch(com.alexandr5476.lifetracing.daily.DailyAction.Today)
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule
            .onNodeWithTag("daily-plan-action-${planId.value}")
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) {
            val session = composeTestRule.activity.planExecutionRouteSessions.activeSession
            session?.expectedIdentity?.planEntryId == planId &&
                session.controller.state.value.prepared is com.alexandr5476.lifetracing.plan.PlanExecutionLoad.Content
        }
    }

    private fun daily() =
        Instant.now().let { now ->
            DailyReadRepository.create(composeTestRule.activity).getDaily(
                DailyQuery(now.atZone(ZoneId.systemDefault()).toLocalDate(), now, 100),
            )
        }

    private fun HistoryController.rootsWith(executionId: String): List<CompletedActivityHistoryRoot> =
        ((state.value.load as? HistoryRootsLoad.Content)?.roots.orEmpty())
            .filterIsInstance<CompletedActivityHistoryRoot>()
            .filter { it.executionId.value == executionId }

    private fun openRecords(): SQLiteDatabase {
        val app = composeTestRule.activity.applicationContext
        val path = app.getDatabasePath("lifetracing.db").path
        return SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
    }

    private fun durableCount(
        table: String,
        sourceTemplateId: String,
    ): Int =
        openRecords().use { db ->
            val query =
                if (table == "activity_snapshots") {
                    "SELECT COUNT(*) FROM activity_snapshots WHERE source_template_id = ?"
                } else if (table == "sequence_executions") {
                    "SELECT COUNT(*) FROM sequence_executions e JOIN sequence_snapshots s ON s.id = e.snapshot_id " +
                        "WHERE s.source_template_id = ?"
                } else {
                    "SELECT COUNT(*) FROM activity_executions e JOIN activity_snapshots s ON s.id = e.snapshot_id " +
                        "WHERE s.source_template_id = ?"
                }
            db.rawQuery(query, arrayOf(sourceTemplateId)).use { cursor ->
                check(cursor.moveToFirst())
                cursor.getInt(0)
            }
        }

    private fun tableCount(table: String): Int {
        require(table in setOf("activity_snapshots", "activity_executions", "activity_execution_field_values"))
        return openRecords().use { db ->
            db.rawQuery("SELECT COUNT(*) FROM $table", null).use { cursor ->
                check(cursor.moveToFirst())
                cursor.getInt(0)
            }
        }
    }

    private fun executionValues(planEntryId: String): List<PersistedExecutionValue> =
        openRecords().use { db ->
            db
                .rawQuery(
                    "SELECT values_.snapshot_field_id, values_.number_scaled, values_.category_option_id, " +
                        "values_.text_value FROM activity_execution_field_values values_ " +
                        "JOIN activity_executions executions ON executions.id = values_.activity_execution_id " +
                        "WHERE executions.plan_entry_id = ?",
                    arrayOf(planEntryId),
                ).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            add(
                                PersistedExecutionValue(
                                    cursor.getString(0),
                                    cursor.getLong(1).takeUnless { cursor.isNull(1) },
                                    cursor.getString(2).takeUnless { cursor.isNull(2) },
                                    cursor.getString(3).takeUnless { cursor.isNull(3) },
                                ),
                            )
                        }
                    }
                }
        }

    private fun planExecutionCount(planEntryId: String): Int =
        openRecords().use { db ->
            db
                .rawQuery(
                    "SELECT COUNT(*) FROM activity_executions WHERE plan_entry_id = ?",
                    arrayOf(planEntryId),
                ).use { cursor ->
                    check(cursor.moveToFirst())
                    cursor.getInt(0)
                }
        }

    private fun clearLiveSession(live: LiveSessionRepository) {
        val at = Instant.now()
        when (live.getActiveSession()?.kind) {
            ActiveSessionKind.ACTIVITY -> live.completeActiveActivity(at)
            ActiveSessionKind.SEQUENCE -> live.endSequenceEarly(at)
            null -> Unit
        }
    }

    private data class ReturnFixture(
        val query: String,
        val createdAt: Instant,
        val folderId: FolderId,
        val folderName: String,
        val activity: com.alexandr5476.lifetracing.domain.ActivityTemplate,
        val targetId: LibraryTemplateId.Activity,
        val authoring: TemplateAuthoringRepository,
        val library: LibraryRepository,
    )

    private data class PersistedExecutionValue(
        val fieldId: String,
        val numberScaled: Long?,
        val categoryOptionId: String?,
        val textValue: String?,
    )
}
