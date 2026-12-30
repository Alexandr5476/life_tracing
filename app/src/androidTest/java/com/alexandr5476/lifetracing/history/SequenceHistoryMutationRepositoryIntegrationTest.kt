package com.alexandr5476.lifetracing.history

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.MainActivity
import com.alexandr5476.lifetracing.R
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
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CompletedHistoryQuery
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.HistoryDateRange
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanSchedule
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalMode
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrection
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.StatisticsFieldId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.showHistoryDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
class SequenceHistoryMutationRepositoryIntegrationTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    private val berlin = ZoneId.of("Europe/Berlin")

    // The ending boundary uses the device zone at completion, independently of the start zone.
    private fun sequenceEndingInBerlinOverlap(
        context: Context,
        suffix: String,
        start: Instant,
        startZone: ZoneId,
    ): com.alexandr5476.lifetracing.domain.SequenceExecutionId {
        val previous = TimeZone.getDefault()
        return try {
            TimeZone.setDefault(TimeZone.getTimeZone(berlin.id))
            completedSequence(context, suffix, start, listOf(600L), zoneId = startZone)
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun overlapChoicesIdentifyEachBoundaryAndDoNotRoundAnUntouchedStep() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val id =
            sequenceEndingInBerlinOverlap(
                context,
                "offset-dialog-${System.nanoTime()}",
                Instant.parse("2025-10-26T00:20:00.327Z"),
                berlin,
            )
        val history = HistoryReadRepository.create(context)
        val before = requireNotNull(history.getSequenceDetail(id))
        val recorded = requireNotNull(before.occurrences.single().child)
        assertEquals(berlin, recorded.originalZoneId)
        assertEquals(berlin, recorded.endZoneId)
        openSequence(id)
        scrollToHistoryOccurrence(
            before.occurrences
                .single()
                .occurrenceId.value,
        )

        fun choice(
            endpoint: Int,
            utc: String,
        ) = composeTestRule
            .onNode(
                hasContentDescription(context.getString(endpoint), substring = true) and
                    hasContentDescription(utc, substring = true),
            ).revealInViewport()
            .assertIsDisplayed()
        val start = R.string.history_correction_started
        val end = R.string.history_correction_completed
        choice(start, "UTC+02:00").assertIsSelected()
        choice(end, "UTC+01:00").assertIsNotSelected().performSemanticsAction(SemanticsActions.OnClick)
        choice(end, "UTC+01:00").assertIsSelected()
        choice(start, "UTC+02:00").assertIsSelected()
        choice(end, "UTC+02:00").performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.onNodeWithTag("timeline-apply").performClick()
        assertEquals(SequenceTimelineEdit(), activeController().state.value.timelineEdit)
        assertEquals(before, history.getSequenceDetail(id))
    }

    @Test
    fun selectedFallBackOccurrencePersistsAndReloadsAsTheSameInstant() =
        runBlocking {
            val context = composeTestRule.activity
            clearActiveSession(context)
            val suffix = System.nanoTime().toString()
            val startZone = ZoneId.of("Europe/Moscow")
            val execution =
                sequenceEndingInBerlinOverlap(
                    context,
                    "$suffix-dst-review",
                    Instant.parse("2025-10-26T00:20:00Z"),
                    startZone,
                )
            val history = HistoryReadRepository.create(context)
            val controller = LifeTracingRuntimeGraph.from(context).createSequenceHistoryDetailController(execution)
            val before = controller.awaitDetail()
            val target = SequenceHistoryTimestampTarget.RootEndedAt
            controller.dispatch(SequenceHistoryMutationAction.BeginTiming)
            val draft = requireNotNull(controller.state.value.timingDraft).timestamps.getValue(target)

            assertEquals(startZone, before.originalZoneId)
            assertEquals(berlin, before.root.endZoneId)
            assertEquals(Instant.parse("2025-10-26T00:30:00Z"), before.root.completedAt)
            assertEquals(ZoneOffset.ofHours(2), draft.selectedOffset)
            assertEquals(listOf(ZoneOffset.ofHours(2), ZoneOffset.ofHours(1)), draft.validOffsets)
            controller.dispatch(
                SequenceHistoryMutationAction.SelectTimestampOffset(target, ZoneOffset.ofHours(1)),
            )
            controller.dispatch(SequenceHistoryMutationAction.ReviewTiming)
            assertEquals(
                Instant.parse("2025-10-26T01:30:00Z"),
                controller.state.value.timingProposal
                    ?.correction
                    ?.endedAt,
            )
            controller.dispatch(SequenceHistoryMutationAction.ConfirmTiming)
            val after =
                try {
                    controller.awaitRefresh()
                } catch (failure: Exception) {
                    controller.close()
                    throw AssertionError("Correction did not reload: ${controller.state.value}", failure)
                }

            assertEquals(startZone, after.originalZoneId)
            assertEquals(berlin, after.root.endZoneId)
            assertEquals(Instant.parse("2025-10-26T01:30:00Z"), after.root.completedAt)
            assertEquals(after, history.getSequenceDetail(execution))
            controller.close()
        }

    @Test
    fun productionControllerPersistsAndCanonicallyReloadsEverySequenceHistoryTransition() =
        runBlocking {
            val context = composeTestRule.activity
            val suffix = System.nanoTime().toString()
            val base = Instant.now().minusSeconds(1_000)
            val live = LiveSessionRepository.create(context)
            when (live.getActiveSession()?.kind) {
                ActiveSessionKind.ACTIVITY -> live.completeActiveActivity(Instant.now())
                ActiveSessionKind.SEQUENCE -> live.endSequenceEarly(Instant.now())
                null -> Unit
            }
            val graph = LifeTracingRuntimeGraph.from(context)
            val history = HistoryReadRepository.create(context)

            val timing = completedSequence(context, "$suffix-timing", base, listOf(10))
            val timingController = graph.createSequenceHistoryDetailController(timing)
            val timingBefore = timingController.awaitDetail()
            timingController.dispatch(SequenceHistoryMutationAction.BeginTiming)
            val endTarget = SequenceHistoryTimestampTarget.RootEndedAt
            val endDraft = requireNotNull(timingController.state.value.timingDraft).timestamps.getValue(endTarget)
            val editedEnd = LocalDateTime.parse(endDraft.text).plusNanos(1_000_000)
            timingController.dispatch(
                SequenceHistoryMutationAction.EditTimestamp(
                    endTarget,
                    DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(editedEnd),
                ),
            )
            timingController.dispatch(SequenceHistoryMutationAction.ReviewTiming)
            timingController.dispatch(SequenceHistoryMutationAction.ConfirmTiming)
            val timingAfter = timingController.awaitRefresh()
            assertEquals(timingBefore.root.completedAt.plusMillis(1), timingAfter.root.completedAt)
            assertEquals(timingAfter, history.getSequenceDetail(timing))
            timingController.close()

            val deletion = completedSequence(context, "$suffix-delete", base.plusSeconds(30), listOf(10))
            val deletionController = graph.createSequenceHistoryDetailController(deletion)
            val deletionBefore = deletionController.awaitDetail()
            val deletionTarget = deletionBefore.occurrences.single().occurrenceId
            deletionController.dispatch(SequenceHistoryMutationAction.RequestChildDeletion(deletionTarget))
            deletionController.dispatch(SequenceHistoryMutationAction.ConfirmChildDeletion)
            val deletionAfter = deletionController.awaitRefresh()
            val tombstone = deletionAfter.occurrences.single()
            assertEquals(RuntimeOccurrenceStatus.DELETED_EXECUTION, tombstone.status)
            assertNull(tombstone.child)
            assertNotNull(tombstone.childMutationFacts)
            assertEquals(deletionAfter, history.getSequenceDetail(deletion))
            deletionController.dispatch(SequenceHistoryMutationAction.BeginStructuralRemoval(tombstone.occurrenceId))
            deletionController.dispatch(
                SequenceHistoryMutationAction.ChooseStructuralMode(
                    SequenceHistoryStructuralRemovalMode.LEAVE_GAP,
                ),
            )
            assertEquals(
                tombstone.childMutationFacts?.executionId,
                deletionController.state.value.structuralProposal
                    ?.command
                    ?.childExecutionId,
            )
            deletionController.dispatch(SequenceHistoryMutationAction.ConfirmStructuralRemoval)
            val deletionStructurallyRemoved = deletionController.awaitRefresh(2)
            assertTrue(deletionStructurallyRemoved.occurrences.isEmpty())
            assertEquals(deletionStructurallyRemoved, history.getSequenceDetail(deletion))
            deletionController.close()

            val leave = completedSequence(context, "$suffix-leave", base.plusSeconds(60), listOf(10))
            val leaveController = graph.createSequenceHistoryDetailController(leave)
            val leaveTarget =
                leaveController
                    .awaitDetail()
                    .occurrences
                    .single()
                    .occurrenceId
            leaveController.dispatch(SequenceHistoryMutationAction.BeginStructuralRemoval(leaveTarget))
            leaveController.dispatch(
                SequenceHistoryMutationAction.ChooseStructuralMode(
                    SequenceHistoryStructuralRemovalMode.LEAVE_GAP,
                ),
            )
            leaveController.dispatch(SequenceHistoryMutationAction.ConfirmStructuralRemoval)
            val leaveAfter = leaveController.awaitRefresh()
            assertTrue(leaveAfter.occurrences.isEmpty())
            assertEquals(leaveAfter, history.getSequenceDetail(leave))
            leaveController.close()

            val close = completedSequence(context, "$suffix-close", base.plusSeconds(90), listOf(10, 10))
            val closeController = graph.createSequenceHistoryDetailController(close)
            val closeBefore = closeController.awaitDetail()
            val removed = closeBefore.occurrences.first()
            val retained = closeBefore.occurrences.last()
            val removedSpan =
                requireNotNull(removed.completedAt).toEpochMilli() - requireNotNull(removed.enteredAt).toEpochMilli()
            closeController.dispatch(SequenceHistoryMutationAction.BeginStructuralRemoval(removed.occurrenceId))
            closeController.dispatch(
                SequenceHistoryMutationAction.ChooseStructuralMode(
                    SequenceHistoryStructuralRemovalMode.CLOSE_GAP,
                ),
            )
            requireNotNull(closeController.state.value.structuralProposal)
                .ownerlessPlacements.keys
                .forEach {
                    closeController.dispatch(
                        SequenceHistoryMutationAction.PlaceOwnerlessInterval(
                            it,
                            OwnerlessIntervalPlacement.TRANSLATED,
                        ),
                    )
                }
            closeController.dispatch(SequenceHistoryMutationAction.ConfirmStructuralRemoval)
            val closeAfter = closeController.awaitRefresh()
            assertEquals(listOf(retained.occurrenceId), closeAfter.occurrences.map { it.occurrenceId })
            assertEquals(closeBefore.root.completedAt.minusMillis(removedSpan), closeAfter.root.completedAt)
            assertEquals(
                requireNotNull(retained.enteredAt).minusMillis(removedSpan),
                closeAfter.occurrences.single().enteredAt,
            )
            assertEquals(closeAfter, history.getSequenceDetail(close))
            closeController.close()
        }

    @Test
    fun productionRouteStagesPauseAndCloseGapAndCommitsAtParentSave() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val suffix = System.nanoTime().toString()
        val base = Instant.now().minusSeconds(1_000)
        val history = HistoryReadRepository.create(context)
        val timing = completedSequence(context, "$suffix-route-timing", base, listOf(10))
        val deletion = completedSequence(context, "$suffix-route-delete", base.plusSeconds(30), listOf(10))
        val close = completedSequence(context, "$suffix-route-close", base.plusSeconds(60), listOf(10, 10))

        openSequence(timing)
        val timingBefore = requireNotNull(history.getSequenceDetail(timing))
        val timingStep = timingBefore.occurrences.single()
        stageStep(timingStep, end = timingBefore.root.completedAt.plusSeconds(1))
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            history.getSequenceDetail(timing)?.root?.completedAt == timingBefore.root.completedAt.plusSeconds(1)
        }
        backToHistory()

        openSequence(deletion)
        val deletionBefore = requireNotNull(history.getSequenceDetail(deletion))
        val deletionTarget = deletionBefore.occurrences.single().occurrenceId
        scrollToHistoryOccurrence(deletionTarget.value)
        composeTestRule
            .onNodeWithTag("sequence-history-delete-child-${deletionTarget.value}")
            .revealInViewport()
            .performClick()
        composeTestRule.onNodeWithTag("history-step-pause").performClick()
        composeTestRule.onNodeWithTag("sequence-history-confirm-structural").performClick()
        composeTestRule.waitUntil {
            activeController()
                .state.value.draftDetail
                ?.occurrences
                ?.isEmpty() == true
        }
        assertEquals(deletionBefore, history.getSequenceDetail(deletion))
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) { history.getSequenceDetail(deletion)?.occurrences?.isEmpty() == true }
        val converted = requireNotNull(history.getSequenceDetail(deletion))
        assertEquals(deletionBefore.root.wallDuration, converted.root.pauseDuration)
        assertTrue(
            converted.intervals.any {
                it.kind ==
                    com.alexandr5476.lifetracing.domain.SequenceIntervalKind.EXPLICIT_PAUSE
            },
        )
        backToHistory()

        openSequence(close)
        val closeBefore = requireNotNull(history.getSequenceDetail(close))
        val removed = closeBefore.occurrences.first()
        val retained = closeBefore.occurrences.last()
        val removedSpan =
            requireNotNull(removed.completedAt).toEpochMilli() - requireNotNull(removed.enteredAt).toEpochMilli()
        scrollToHistoryOccurrence(removed.occurrenceId.value)
        composeTestRule
            .onNodeWithTag("sequence-history-delete-child-${removed.occurrenceId.value}", useUnmergedTree = true)
            .revealInViewport()
            .performClick()
        composeTestRule.onNodeWithTag("sequence-history-close-gap").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("sequence-history-confirm-structural").assertIsDisplayed().performClick()
        composeTestRule.waitUntil { activeController().state.value.draftDetail != null }
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            history.getSequenceDetail(close)?.root?.completedAt == closeBefore.root.completedAt.minusMillis(removedSpan)
        }
        val closeAfter = requireNotNull(history.getSequenceDetail(close))
        assertEquals(listOf(retained.occurrenceId), closeAfter.occurrences.map { it.occurrenceId })
        assertEquals(
            requireNotNull(retained.enteredAt).minusMillis(removedSpan),
            closeAfter.occurrences.single().enteredAt,
        )
    }

    @Test
    fun wholeSequenceDeletionShowsTitleAndChildCountBeforeReturningToHistory() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val execution =
            completedSequence(context, System.nanoTime().toString(), Instant.now().minusSeconds(100), listOf(4, 6))
        val history = HistoryReadRepository.create(context)
        val original = requireNotNull(history.getSequenceDetail(execution))
        openSequence(execution)
        composeTestRule.onNodeWithTag("history-delete-sequence").revealInViewport().performClick()
        composeTestRule
            .onNode(
                hasText(original.root.title) and hasAnyAncestor(isDialog()),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        composeTestRule
            .onNodeWithText(
                context.resources.getQuantityString(R.plurals.history_delete_sequence_count, 2, 2),
            ).assertIsDisplayed()
        val confirm = composeTestRule.onNodeWithTag("history-delete-sequence-confirm")
        composeTestRule.onNodeWithTag("history-delete-sequence").assertIsNotEnabled()
        val decision = confirm.fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertTrue(decision.label.orEmpty().contains(original.root.title))
        val retired = requireNotNull(decision.action)
        composeTestRule.onNodeWithTag("history-delete-sequence-cancel").performClick()
        composeTestRule.runOnIdle { retired() }
        assertEquals(original, history.getSequenceDetail(execution))
        composeTestRule.onNodeWithTag("history-delete-sequence").revealInViewport().performClick()
        composeTestRule.runOnIdle { retired() }
        assertEquals(original, history.getSequenceDetail(execution))
        confirm.performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession ==
                null
        }
        assertNull(history.getSequenceDetail(execution))
    }

    @Test
    fun cancelStepChangeAfterEditingRootDoesNotFreezeTheOriginalCommentOutOfReach() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val suffix = System.nanoTime().toString()
        val execution = completedSequence(context, suffix, Instant.now().minusSeconds(100), listOf(10))
        val history = HistoryReadRepository.create(context)
        val original = requireNotNull(history.getSequenceDetail(execution))
        val occurrence = original.occurrences.single()
        val target = occurrence.occurrenceId.value
        openSequence(execution)
        val root = composeTestRule.onNodeWithTag("timeline-root-comment")
        root.revealInViewport().performTextReplacement("Uncommitted")
        val before = activeController().state.value.timelineEdit
        scrollToHistoryOccurrence(target)
        val action = composeTestRule.onNodeWithTag("sequence-history-delete-child-$target")
        val entry = action.revealInViewport().fetchSemanticsNode()
        val retained = requireNotNull(entry.config[SemanticsActions.OnClick].action)
        val note = composeTestRule.onNodeWithTag("timeline-comment")
        note.revealInViewport().performTextReplacement("Still editing")
        composeTestRule.runOnIdle { retained() }
        note.revealInViewport().assertTextContains("Still editing")
        action.assertDoesNotExist()
        note.performTextReplacement(occurrence.activity.shortComment.orEmpty())
        action.revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag("history-step-replace").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("history-step-replace").performClick()
        composeTestRule.onNodeWithTag("sequence-history-overlap-cancel").performClick()
        composeTestRule.onNodeWithTag("sequence-history-detail-list").performScrollToKey("sequence:root")
        root.revealInViewport().performTextReplacement(original.root.shortComment.orEmpty())
        assertEquals("Uncommitted", before.rootComment)
        assertEquals(SequenceTimelineEdit(), activeController().state.value.timelineEdit)
        composeTestRule.onNodeWithTag("timeline-save").assertDoesNotExist()
        composeTestRule.onNodeWithTag("history-delete-sequence").assertIsDisplayed()
        assertEquals(original, history.getSequenceDetail(execution))
    }

    @Test
    fun replacingFromLibraryCanBeDiscardedThenSavedWithoutLosingStepTimes() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val suffix = System.nanoTime().toString()
        val execution = completedSequence(context, suffix, Instant.now().minusSeconds(100), listOf(10))
        val title = "Replacement $suffix"
        val template =
            TemplateAuthoringRepository.create(context).createActivityTemplate(
                ActivityTemplateDraft(title, "replacement note", TimeTrackingMode.STOPWATCH, null),
                createdAt = Instant.now(),
            )
        val history = HistoryReadRepository.create(context)
        val original = requireNotNull(history.getSequenceDetail(execution))
        val step = original.occurrences.single()
        openSequence(execution)

        fun stageReplacement() {
            scrollToHistoryOccurrence(step.occurrenceId.value)
            composeTestRule
                .onNodeWithTag(
                    "sequence-history-delete-child-${step.occurrenceId.value}",
                ).revealInViewport()
                .assertTextContains(context.getString(R.string.history_replace), substring = true, ignoreCase = true)
                .assertTextContains(context.getString(R.string.history_delete), substring = true, ignoreCase = true)
                .performClick()
            composeTestRule.onNodeWithTag("history-step-replace").performClick()
            composeTestRule.onNodeWithTag("history-replacement-search").performTextReplacement(title)
            val choice = "history-replacement-choice-${template.id.value}"
            composeTestRule.waitUntil(
                5_000,
            ) { composeTestRule.onAllNodesWithTag(choice).fetchSemanticsNodes().isNotEmpty() }
            composeTestRule.onNodeWithTag(choice).performClick()
            val replacement = hasText(title) and hasAnyAncestor(isDialog())
            composeTestRule.waitUntil(5_000) {
                composeTestRule
                    .onAllNodes(
                        hasTestTag("sequence-history-confirm-structural") and isEnabled(),
                    ).fetchSemanticsNodes()
                    .isNotEmpty()
            }
            composeTestRule.onNode(replacement).revealInViewport().assertIsDisplayed()
            composeTestRule
                .onNode(hasText("replacement note") and hasAnyAncestor(isDialog()))
                .revealInViewport()
                .assertIsDisplayed()
            composeTestRule.onNodeWithTag("sequence-history-confirm-structural").performClick()
            composeTestRule.waitUntil(5_000) {
                activeController()
                    .state.value.draftDetail
                    ?.occurrences
                    ?.singleOrNull()
                    ?.activity
                    ?.title == title
            }
            assertEquals(original, history.getSequenceDetail(execution))
        }
        stageReplacement()
        composeTestRule.onNodeWithText(context.getString(R.string.timeline_discard)).performClick()
        assertNull(activeController().state.value.draftDetail)
        stageReplacement()
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            history
                .getSequenceDetail(execution)
                ?.occurrences
                ?.single()
                ?.activity
                ?.title ==
                title
        }
        val after = requireNotNull(history.getSequenceDetail(execution)).occurrences.single()
        assertEquals(step.occurrenceId, after.occurrenceId)
        assertEquals(step.enteredAt, after.enteredAt)
        assertEquals(step.completedAt, after.completedAt)
        assertEquals("replacement note", after.activity.shortComment)
    }

    @Test
    fun productionControllerCloseGapPersistsMovedNoLiveChildWithoutTimedFacts() =
        runBlocking {
            val context = composeTestRule.activity
            clearActiveSession(context)
            val execution =
                completedSequence(
                    context,
                    "${System.nanoTime()}-no-live",
                    Instant.now().minusSeconds(1_000),
                    listOf(10, 10),
                    timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING,
                    nodeCount = 3,
                    endEarly = true,
                )
            val graph = LifeTracingRuntimeGraph.from(context)
            val history = HistoryReadRepository.create(context)
            val controller = graph.createSequenceHistoryDetailController(execution)
            val before = controller.awaitDetail()
            assertEquals(SequenceExecutionStatus.ENDED_EARLY, before.root.status)
            val removed = before.occurrences.first()
            val retained = before.occurrences[1]
            val retainedChild = requireNotNull(retained.child)
            assertNull(retainedChild.startedAt)
            assertNull(retainedChild.activeDuration)

            controller.dispatch(SequenceHistoryMutationAction.BeginStructuralRemoval(removed.occurrenceId))
            controller.dispatch(
                SequenceHistoryMutationAction.ChooseStructuralMode(SequenceHistoryStructuralRemovalMode.CLOSE_GAP),
            )
            requireNotNull(controller.state.value.structuralProposal).ownerlessPlacements.keys.forEach { id ->
                controller.dispatch(
                    SequenceHistoryMutationAction.PlaceOwnerlessInterval(id, OwnerlessIntervalPlacement.TRANSLATED),
                )
            }
            val proposal = requireNotNull(controller.state.value.structuralProposal)
            val moved =
                requireNotNull(proposal.command)
                    .childTimings
                    .single { it.executionId == retainedChild.executionId }
            assertTrue(moved.time is ActivityHistoryTimeCorrection.NoLive)
            assertTrue(moved.pauses.isEmpty())
            assertEquals(
                retained.occurrenceId,
                proposal.command.occurrenceTimings
                    .single { it.occurrenceId == retained.occurrenceId }
                    .occurrenceId,
            )

            controller.dispatch(SequenceHistoryMutationAction.ConfirmStructuralRemoval)
            val after = controller.awaitRefresh()
            val reloaded = requireNotNull(history.getSequenceDetail(execution))
            val movedOccurrence = after.occurrences.single { it.occurrenceId == retained.occurrenceId }
            val movedChild = requireNotNull(movedOccurrence.child)
            assertEquals(after, reloaded)
            assertEquals(retained.occurrenceId, movedOccurrence.occurrenceId)
            assertEquals(retainedChild.executionId, movedChild.executionId)
            assertNull(movedChild.startedAt)
            assertNull(movedChild.activeDuration)
            controller.close()
        }

    @Test
    fun productionRouteRejectsOverlappingDraftAndDateMoveRefreshesCanonicalProjections() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val suffix = System.nanoTime().toString()
        val history = HistoryReadRepository.create(context)
        val statistics = StatisticsRepository.create(context)
        val overlap = completedSequence(context, "$suffix-overlap", Instant.now().minusSeconds(800), listOf(10, 10))
        val utcDate = LocalDate.now(ZoneOffset.UTC).minusDays(1)
        val midnight = utcDate.atStartOfDay(ZoneOffset.UTC).toInstant()
        val moved = completedSequence(context, "$suffix-date", midnight.plusSeconds(30), listOf(20, 20))
        val currentDayBefore = statistics.global(StatisticsPeriod.Day(utcDate)).topLevelExecutionCount
        val previousDayBefore = statistics.global(StatisticsPeriod.Day(utcDate.minusDays(1))).topLevelExecutionCount

        openSequence(overlap)
        val overlapBefore = requireNotNull(history.getSequenceDetail(overlap))
        val later = overlapBefore.occurrences.last()
        val earlierStart = requireNotNull(later.enteredAt).minusSeconds(5)
        stageStep(later, start = earlierStart)
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil {
            activeController().state.value.issue ==
                SequenceHistoryMutationIssue.TIMELINE_OVERLAP
        }
        assertEquals(overlapBefore, history.getSequenceDetail(overlap))
        assertSameConflictBeforeStructuralChange(later)
        assertEquals(overlapBefore, history.getSequenceDetail(overlap))
        stageStep(
            later,
            start = requireNotNull(later.enteredAt),
            end = requireNotNull(later.completedAt).plusSeconds(1),
        )
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil { history.getSequenceDetail(overlap)?.updatedAt != overlapBefore.updatedAt }
        backToHistory()

        openSequence(moved)
        val movedBefore = requireNotNull(history.getSequenceDetail(moved))
        assertEquals(utcDate, movedBefore.root.primaryLocalDate)
        stageStep(movedBefore.occurrences.first(), start = midnight.minusSeconds(30))
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            history.getSequenceDetail(moved)?.root?.primaryLocalDate == utcDate.minusDays(1)
        }
        val movedAfter = requireNotNull(history.getSequenceDetail(moved))
        assertEquals(utcDate.minusDays(1), movedAfter.root.primaryLocalDate)
        assertTrue(historyRoots(context, utcDate).none { it.executionId == moved })
        assertTrue(historyRoots(context, utcDate.minusDays(1)).any { it.executionId == moved })
        assertTrue(
            DailyReadRepository
                .create(context)
                .getDaily(DailyQuery(utcDate.minusDays(1), Instant.now(), 100))
                .completedHistory
                .filterIsInstance<CompletedSequenceHistoryRoot>()
                .any { it.executionId == moved },
        )
        assertEquals(
            currentDayBefore - 1,
            statistics.global(StatisticsPeriod.Day(utcDate)).topLevelExecutionCount,
        )
        assertEquals(
            previousDayBefore + 1,
            statistics.global(StatisticsPeriod.Day(utcDate.minusDays(1))).topLevelExecutionCount,
        )
    }

    private fun assertSameConflictBeforeStructuralChange(
        step: com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrence,
    ) {
        val controller = activeController()
        val conflict = requireNotNull(controller.state.value.conflict)
        val edit = controller.state.value.timelineEdit
        scrollToHistoryOccurrence(step.occurrenceId.value)
        composeTestRule
            .onNodeWithTag("sequence-history-delete-child-${step.occurrenceId.value}", useUnmergedTree = true)
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) { !controller.state.value.isMutating }
        val state = controller.state.value
        assertEquals(SequenceHistoryMutationIssue.TIMELINE_OVERLAP, state.issue)
        assertEquals(conflict, state.conflict)
        assertEquals(edit, state.timelineEdit)
        assertNull(state.draftDetail)
        composeTestRule.onNodeWithTag("sequence-history-overlap-cancel").assertDoesNotExist()
        composeTestRule.onNodeWithTag("timeline-save").assertIsDisplayed()
    }

    @Test
    fun productionRouteStructuralOverlapWarnsCancelsWithoutWritesAndCommitsCloseGapWithUnionDuration() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val history = HistoryReadRepository.create(context)
        val execution =
            completedSequence(
                context,
                "${System.nanoTime()}-structural-overlap",
                Instant.now().minusSeconds(1_000),
                listOf(10, 10, 10),
            )

        openSequence(execution)
        val original = requireNotNull(history.getSequenceDetail(execution))
        val second = original.occurrences[1]
        val third = original.occurrences[2]
        val overlappingStart = requireNotNull(second.enteredAt).plusSeconds(5)
        val thirdInterval = original.intervals.single { it.occurrenceId == third.occurrenceId }
        // This fixture predates disjoint step editing. Its union semantics remain reviewable during structural removal.
        val controller = activeController()
        val scope = composeTestRule.activity
        val child = requireNotNull(third.child)
        val overlapping =
            SequenceHistoryTimingCorrection(
                original.updatedAt,
                occurrenceTimings =
                    listOf(
                        com.alexandr5476.lifetracing.domain.SequenceOccurrenceTimingCorrection(
                            third.occurrenceId,
                            overlappingStart,
                            third.completedAt,
                        ),
                    ),
                childTimings =
                    listOf(
                        com.alexandr5476.lifetracing.domain.SequenceChildTimingCorrection(
                            child.executionId,
                            com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection.Timed(
                                overlappingStart,
                                requireNotNull(third.completedAt),
                            ),
                        ),
                    ),
                finalIntervals =
                    original.intervals.map {
                        if (it.id ==
                            thirdInterval.id
                        ) {
                            it.copy(startedAt = overlappingStart)
                        } else {
                            it
                        }
                    },
            )
        SequenceHistoryCommandRepository.create(scope).correctTiming(execution, overlapping, Instant.now())
        composeTestRule.runOnIdle { controller.dispatch(SequenceHistoryMutationAction.Retry) }
        composeTestRule.waitUntil {
            (controller.state.value.load as? HistoryDetailLoad.Content)?.value?.updatedAt !=
                null &&
                (controller.state.value.load as? HistoryDetailLoad.Content)?.value?.updatedAt != original.updatedAt
        }
        val beforeStructural = requireNotNull(history.getSequenceDetail(execution))
        val target = beforeStructural.occurrences.first()
        scrollToHistoryOccurrence(target.occurrenceId.value)
        composeTestRule
            .onNodeWithTag("sequence-history-delete-child-${target.occurrenceId.value}", useUnmergedTree = true)
            .revealInViewport()
            .performClick()
        composeTestRule.onNodeWithTag("sequence-history-close-gap").assertIsDisplayed().performClick()
        assertStructuralOverlapWarning()
        composeTestRule.onNodeWithTag("sequence-history-overlap-cancel").assertIsDisplayed().performClick()
        assertEquals(beforeStructural.updatedAt, history.getSequenceDetail(execution)?.updatedAt)

        scrollToHistoryOccurrence(target.occurrenceId.value)
        composeTestRule
            .onNodeWithTag("sequence-history-delete-child-${target.occurrenceId.value}", useUnmergedTree = true)
            .revealInViewport()
            .performClick()
        composeTestRule.onNodeWithTag("sequence-history-close-gap").assertIsDisplayed().performClick()
        assertStructuralOverlapWarning()
        composeTestRule.onNodeWithTag("sequence-history-overlap-proceed").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("sequence-history-confirm-structural").assertIsDisplayed().performClick()
        composeTestRule.waitUntil { activeController().state.value.draftDetail != null }
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) { history.getSequenceDetail(execution)?.occurrences?.size == 2 }
        val after = requireNotNull(history.getSequenceDetail(execution))
        assertEquals(java.time.Duration.ofSeconds(20), after.root.activeDuration)
        assertEquals(after, HistoryReadRepository.create(context).getSequenceDetail(execution))
    }

    @Test
    fun onlySecondRepeatedValueChangesAcrossRecreationAndSaveAtAnAmbiguousMillisecondBoundary() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val fixture = createMeasuredRepeat(context)
        val id = fixture.id
        val activity = fixture.activity
        val boundary = fixture.boundary

        fun read() = fixture.read()
        val before = read()
        val target = before.occurrences.single { it.repeatIteration == 2 }
        val child = requireNotNull(target.child)
        val field = child.fields.single()
        assertEquals(boundary, before.occurrences.first().completedAt)
        assertEquals(boundary, target.enteredAt)
        assertEquals(java.time.Duration.ofSeconds(9), child.activeDuration)
        val stats = StatisticsRepository.create(context)

        fun values() =
            stats.numberFieldStatistics(
                activity.statisticsSeriesId,
                StatisticsFieldId.Activity(activity.fields.single().id),
                StatisticsPeriod.AllTime,
            )
        assertEquals(BigInteger.valueOf(4_000), values().values.totalScaled)

        openSequence(id)
        scrollToHistoryOccurrence(target.occurrenceId.value)
        val input = "timeline-field-" + field.id.value
        composeTestRule.onNodeWithTag(input).revealInViewport().performTextReplacement("0")
        composeTestRule.activityRule.scenario.recreate()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(input).fetchSemanticsNodes().size == 1
        }
        composeTestRule.onNodeWithTag(input).revealInViewport().assertTextContains("0")
        composeTestRule.onNodeWithTag("sequence-history-delete-child-${target.occurrenceId.value}").assertDoesNotExist()
        assertEquals(SequenceTimelineEdit(), activeController().state.value.timelineEdit)
        assertEquals(before, read())
        composeTestRule.onNodeWithTag("timeline-apply").performClick()
        val expected =
            SequenceTimelineEdit(
                stepValues =
                    mapOf(
                        target.occurrenceId to listOf(NumberExecutionValue(field.id, 0)),
                    ),
            )
        assertEquals(expected, activeController().state.value.timelineEdit)
        composeTestRule.activityRule.scenario.recreate()
        // A visible Compose tree is not enough if the retired step window still owns native input.
        val restoredHost = composeTestRule.activity
        composeTestRule.waitUntil(5_000) {
            composeTestRule.runOnIdle { restoredHost.hasWindowFocus() } &&
                composeTestRule.onAllNodesWithTag("timeline-save").fetchSemanticsNodes().size == 1
        }
        assertEquals(expected, activeController().state.value.timelineEdit)
        assertEquals(before, read())
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            val state = activeController().state.value
            state.issue != null || (!state.isMutating && state.timelineEdit == SequenceTimelineEdit())
        }
        assertNull(activeController().state.value.issue)
        backToHistory()
        val after = read()
        val changed = child.copy(fields = listOf(field.copy(actualValue = ActivityHistoryActualValue.Number(0))))
        val occurrences = before.occurrences.map { if (it == target) it.copy(child = changed) else it }
        assertEquals(before.copy(updatedAt = after.updatedAt, occurrences = occurrences), after)
        fixture.assertPlanUnchanged()
        val numbers = values()
        assertEquals(2L, numbers.recordedCount)
        assertEquals(BigInteger.valueOf(2_000), numbers.values.totalScaled)
        openSequence(id)
        scrollToHistoryOccurrence(target.occurrenceId.value)
        composeTestRule.onNodeWithTag(input).revealInViewport().assertTextContains("0")
    }

    @Test
    fun productionRouteKeepsFulfilledPlanIdentityAndSynchronizesCorrectedEnd() {
        val context = composeTestRule.activity
        clearActiveSession(context)
        val suffix = System.nanoTime().toString()
        val startedAt = Instant.now().minusSeconds(300)
        val authoring = TemplateAuthoringRepository.create(context)
        val activity =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Plan history step $suffix", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = startedAt.minusSeconds(3),
            )
        val sequence =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Plan history sequence $suffix",
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("plan-$suffix"),
                                    0,
                                    StepActivityDraft.FromTemplate(activity.id),
                                ),
                            ),
                        ),
                ),
                createdAt = startedAt.minusSeconds(2),
            )
        val plans = PlanRepository.create(context)
        val plan =
            plans.createSequencePlanFromTemplate(
                sequence.id,
                PlanSchedule.FloatingDay(startedAt.atZone(ZoneOffset.UTC).toLocalDate()),
                startedAt.minusSeconds(1),
            )
        val live = LiveSessionRepository.create(context)
        val running =
            live.startSequenceFromPlan(
                PlanReadRepository.create(context).getFocusedAction(plan.id).identity,
                startedAt,
                startedAt,
                ZoneOffset.UTC,
            )
        val completed =
            live.completeCurrentSequenceStep(
                requireNotNull(running.execution.currentOccurrenceId),
                startedAt.plusSeconds(20),
            )
        val executionId = completed.execution.id
        val beforePlan = requireNotNull(plans.getPlan(plan.id))
        val before = requireNotNull(HistoryReadRepository.create(context).getSequenceDetail(executionId))

        openSequence(executionId)
        stageStep(before.occurrences.last(), end = before.root.completedAt.plusSeconds(1))
        composeTestRule.onNodeWithTag("timeline-save").revealInViewport().performClick()
        composeTestRule.waitUntil(
            5_000,
        ) { plans.getPlan(plan.id)?.fulfilledAt == before.root.completedAt.plusSeconds(1) }

        val afterPlan = requireNotNull(plans.getPlan(plan.id))
        val afterExecution = requireNotNull(HistoryReadRepository.create(context).getSequenceDetail(executionId))
        assertEquals(plan.id, afterPlan.id)
        assertEquals(PlanEntryStatus.FULFILLED, afterPlan.status)
        assertEquals(beforePlan.fulfilledSequenceExecutionId, afterPlan.fulfilledSequenceExecutionId)
        assertEquals(executionId, afterPlan.fulfilledSequenceExecutionId)
        assertEquals(afterExecution.root.completedAt, afterPlan.fulfilledAt)
    }

    private fun clearActiveSession(context: Context) {
        val live = LiveSessionRepository.create(context)
        when (live.getActiveSession()?.kind) {
            ActiveSessionKind.ACTIVITY -> live.completeActiveActivity(Instant.now())
            ActiveSessionKind.SEQUENCE -> live.endSequenceEarly(Instant.now())
            null -> Unit
        }
    }

    private fun openSequence(id: com.alexandr5476.lifetracing.domain.SequenceExecutionId) {
        val activity = composeTestRule.activity
        val root = requireNotNull(HistoryReadRepository.create(activity).getSequenceDetail(id)).root
        composeTestRule.showHistoryDate(LifeTracingRuntimeGraph.from(activity).dailyController, root.primaryLocalDate)
        composeTestRule.onNodeWithTag("daily-history-sequence-" + id.value).revealInViewport().performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession
                ?.executionId == id &&
                composeTestRule.onAllNodesWithTag("sequence-history-detail-list").fetchSemanticsNodes().size == 1
        }
    }

    private fun scrollToHistoryOccurrence(occurrenceId: String) {
        val tag = "history-occurrence-$occurrenceId"
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag("sequence-history-detail-list").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("sequence-history-detail-list").performScrollToKey("occurrence:$occurrenceId")
        composeTestRule.onNodeWithTag(tag).revealInViewport().performClick()
    }

    private fun backToHistory() {
        val session = requireNotNull(composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession)
        // A durable write can be visible before the detail reload finishes; Back is consumed until then.
        composeTestRule.waitUntil(5_000) {
            val state = session.controller.state.value
            !state.isMutating &&
                state.load is HistoryDetailLoad.Content &&
                state.timingDraft == null &&
                state.childDeletionProposal == null &&
                state.structuralTarget == null
        }
        assertNull(session.controller.state.value.issue)
        androidx.test.espresso.Espresso
            .pressBack()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession == null
        }
    }

    private fun activeController() =
        requireNotNull(composeTestRule.activity.sequenceHistoryMutationRouteSessions.activeSession).controller

    private fun stageStep(
        step: com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrence,
        start: Instant = requireNotNull(step.enteredAt),
        end: Instant = requireNotNull(step.completedAt),
    ) {
        scrollToHistoryOccurrence(step.occurrenceId.value)
        val rootZone = (activeController().state.value.load as HistoryDetailLoad.Content).value.originalZoneId
        val startZone = step.child?.originalZoneId ?: rootZone

        fun pick(
            tag: String,
            instant: Instant,
            zone: ZoneId,
        ) {
            val text = DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(instant.atZone(zone))
            composeTestRule
                .onNodeWithTag(
                    tag,
                ).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetText) {
                    assertTrue(
                        it(
                            androidx.compose.ui.text
                                .AnnotatedString(text),
                        ),
                    )
                }
        }
        pick("timeline-start", start, startZone)
        pick("timeline-end", end, step.child?.endZoneId ?: startZone)
        composeTestRule.onNodeWithTag("timeline-apply").performClick()
    }

    private fun assertStructuralOverlapWarning() {
        composeTestRule
            .onNodeWithTag("sequence-structural-overlap-warning", useUnmergedTree = true)
            .revealInViewport()
            .assertIsDisplayed()
            .assertTextEquals(composeTestRule.activity.getString(R.string.history_step_overlap))
    }

    private fun historyRoots(
        context: Context,
        date: LocalDate,
    ): List<CompletedSequenceHistoryRoot> =
        HistoryReadRepository
            .create(context)
            .getCompletedRoots(CompletedHistoryQuery(HistoryDateRange(date, date), 100))
            .filterIsInstance<CompletedSequenceHistoryRoot>()

    private fun completedSequence(
        context: Context,
        suffix: String,
        startedAt: Instant,
        stepSeconds: List<Long>,
        timeTrackingMode: TimeTrackingMode = TimeTrackingMode.STOPWATCH,
        nodeCount: Int = stepSeconds.size,
        endEarly: Boolean = false,
        zoneId: ZoneId = ZoneOffset.UTC,
    ): com.alexandr5476.lifetracing.domain.SequenceExecutionId {
        val authoring = TemplateAuthoringRepository.create(context)
        val activity =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("History step $suffix", null, timeTrackingMode, null),
                createdAt = startedAt.minusSeconds(2),
            )
        val sequence =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "History sequence $suffix",
                    null,
                    nodes =
                        (0 until nodeCount).map { position ->
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("$suffix-$position"),
                                    position,
                                    StepActivityDraft.FromTemplate(activity.id),
                                ),
                            )
                        },
                ),
                createdAt = startedAt.minusSeconds(1),
            )
        val live = LiveSessionRepository.create(context)
        var runtime =
            LibraryRepository
                .create(context)
                .startSequenceFromTemplate(
                    sequence.id,
                    startedAt,
                    startedAt,
                    zoneId,
                    sequence.revision,
                )
        var at = startedAt
        stepSeconds.forEach { seconds ->
            at = at.plusSeconds(seconds)
            runtime = live.completeCurrentSequenceStep(requireNotNull(runtime.execution.currentOccurrenceId), at)
        }
        if (endEarly) live.endSequenceEarly(at)
        return runtime.execution.id
    }

    private suspend fun SequenceHistoryMutationController.awaitDetail(): SequenceHistoryDetail =
        withTimeout(5_000) {
            (state.first { it.load is HistoryDetailLoad.Content }.load as HistoryDetailLoad.Content).value
        }

    private suspend fun SequenceHistoryMutationController.awaitRefresh(generation: Long = 1): SequenceHistoryDetail =
        withTimeout(5_000) {
            val refreshed = state.first { it.refreshGeneration == generation && it.load is HistoryDetailLoad.Content }
            (refreshed.load as HistoryDetailLoad.Content).value
        }
}
