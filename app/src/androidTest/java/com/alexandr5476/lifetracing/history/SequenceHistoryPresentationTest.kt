@file:Suppress("LongMethod", "MagicNumber", "TooManyFunctions", "LargeClass", "MaxLineLength")

@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.alexandr5476.lifetracing.history

import android.content.res.Configuration
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPause
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatus
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCategoryOption
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.NoLiveTimeAccounting
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryActualValue
import com.alexandr5476.lifetracing.domain.SequenceHistoryChildActivity
import com.alexandr5476.lifetracing.domain.SequenceHistoryChildMutationFacts
import com.alexandr5476.lifetracing.domain.SequenceHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceHistoryDraftOperation
import com.alexandr5476.lifetracing.domain.SequenceHistoryField
import com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrence
import com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrenceActivity
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalMode
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFieldId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotSettings
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimelineSpan
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.onFocusTargetAttachmentChanged
import com.alexandr5476.lifetracing.ui.durationLabel
import com.alexandr5476.lifetracing.ui.exactHistoricalTimestamp
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.stepOutcome
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class SequenceHistoryPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val keyboard = KeyboardInputFixture(compose)

    @Test
    fun tenThousandStepsKeepBoundedCompositionAndKeyboardEditsTargetOnlyTheChosenOccurrence() {
        val detail = detail(List(10_000) { occurrence(it) }).copy(intervals = emptyList())
        var writes = 0
        val edit = mutableStateOf(SequenceTimelineEdit())
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides TimelineActions({ _, value -> edit.value = value }, { writes++ }),
                ) { SequenceDetail(detail, edit = edit.value) }
            }
        }
        val list = compose.onNodeWithTag("sequence-history-detail-list")
        val rowMatcher =
            SemanticsMatcher("step on timeline") {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("history-occurrence-") == true
            }
        val expected = mutableMapOf<SequenceOccurrenceId, String>()
        compose.onNodeWithTag("history-occurrence-o9999").assertDoesNotExist()
        keyboard.enter(list)
        for (index in listOf(0, 5_000, 9_999, 0)) {
            list.performScrollToKey("occurrence:o$index")
            val composed = compose.onAllNodes(rowMatcher).fetchSemanticsNodes()
            assertTrue("Expected a bounded viewport, got ${composed.size} steps", composed.size in 1..50)
            val target = compose.onNodeWithTag("history-occurrence-o$index").assertIsDisplayed()
            target.performSemanticsAction(SemanticsActions.RequestFocus)
            keyboard.awaitFocus(target)
            keyboard.sendKey(target, KeyEvent.KEYCODE_ENTER)
            val id = SequenceOccurrenceId("o$index")
            val input = compose.onNodeWithTag("timeline-comment").revealInViewport()
            input.assert(hasText(expected[id] ?: "Frozen child"))
            val next = "Comment $index-${expected.size}"
            input.performTextReplacement(next)
            compose.onNodeWithTag("timeline-apply").performClick()
            expected[id] = next
            compose.runOnIdle {
                assertEquals(SequenceTimelineEdit(stepComments = expected), edit.value)
                assertEquals(0, writes)
            }
        }
    }

    @Test
    fun skippedStepKeepsConfiguredMainValueSeparateFromFactsAndDoesNotInventTime() {
        val skipped = occurrence(0, RuntimeOccurrenceStatus.SKIPPED)
        val field = activityField().copy(actualValue = ActivityHistoryActualValue.Missing)
        val step = skipped.copy(activity = skipped.activity.copy(mainValue = field))
        val data = detail(listOf(step)).copy(intervals = emptyList())
        compose.setContent { TestTheme { SequenceDetail(data) } }
        val status = compose.activity.getString(R.string.history_occurrence_skipped)
        val row = compose.onNodeWithTag("history-occurrence-o0").assertIsDisplayed()
        row.assertTextContains(status, substring = true)
        row.performClick()
        compose.onNodeWithTag("timeline-start").assertDoesNotExist()
        compose.onNodeWithTag("timeline-end").assertDoesNotExist()
        compose.onNodeWithTag("timeline-field-${field.id.value}").assertDoesNotExist()
        val value = compose.activity.getString(R.string.history_field_value, field.name, "2")
        val configured = compose.activity.getString(R.string.history_configured_value, value)
        compose.onNodeWithText(configured).revealInViewport().assertIsDisplayed()
        compose.onNodeWithText(value).assertDoesNotExist()
    }

    @Test
    fun longTitleDoesNotPushTimelineOutOfTheViewport() {
        val density = Density(2f, 2f)
        val name = "Прогулка по набережной между мостом и центральным парком ".repeat(4).trim()
        val base = detail()
        val load = HistoryDetailLoad.Content(base.copy(root = base.root.copy(title = name), intervals = emptyList()))
        val state = SequenceHistoryMutationState(load = load)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides density) {
                TestTheme {
                    Box(Modifier.size(320.dp, 520.dp)) {
                        SequenceHistoryDetailSurface(state, {}, {}, load, {}, true, true) {}
                    }
                }
            }
        }
        compose.onNodeWithTag("history-heading").assertIsDisplayed().assertTextContains(name)
        val list = compose.onNodeWithTag("sequence-history-detail-list").assertIsDisplayed()
        list.performScrollToKey("occurrence:o0")
        val row = compose.onNodeWithTag("history-occurrence-o0").assertIsDisplayed().fetchSemanticsNode()
        val readableTargetHeight = with(density) { 48.dp.toPx() }
        assertTrue(
            "Title leaves only ${row.boundsInRoot.height}px of the target",
            row.boundsInRoot.height >= readableTargetHeight,
        )
    }

    @Test
    fun compactRowsOpenSeparateDraftsAndOnlySequenceSaveWrites() {
        val first = occurrence(0)
        val second = occurrence(1).copy(enteredAt = end, completedAt = end.plusSeconds(30))
        val detail = detail(listOf(second, first)).copy(intervals = emptyList())
        val draft = mutableStateOf(SequenceTimelineEdit())
        var submitted: SequenceTimelineEdit? = null
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides
                        TimelineActions(
                            { _, edit -> draft.value = edit },
                            { submitted = draft.value },
                        ),
                ) { SequenceDetail(detail, edit = draft.value) }
            }
        }
        val earlier = compose.onNodeWithTag("history-occurrence-o0")
        val later = compose.onNodeWithTag("history-occurrence-o1")
        assertTrue(earlier.fetchSemanticsNode().positionInRoot.y < later.fetchSemanticsNode().positionInRoot.y)
        earlier.performClick()
        compose.onNodeWithTag("timeline-comment").performTextReplacement("First only")
        val number = compose.onNodeWithTag("timeline-field-frozen-child-field")
        val message = compose.activity.getString(R.string.field_invalid_number)
        number.revealInViewport().performTextReplacement("-")
        compose.onNodeWithTag("timeline-apply").performClick()
        number.assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, message))
        compose.onNodeWithText(message, useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(SequenceTimelineEdit(), draft.value) }
        number.revealInViewport().performTextReplacement("12")
        compose.onNodeWithText(message, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("timeline-apply").performClick()
        later.performClick()
        compose.onNodeWithTag("timeline-comment").assert(hasText("Frozen child"))
        compose.onNodeWithTag("timeline-end").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.wheel_minute)).assertExists()
        androidx.test.espresso.Espresso
            .pressBack()
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.runOnIdle { assertEquals(null, submitted) }
        compose.onNodeWithTag("timeline-save").performClick()
        compose.runOnIdle {
            assertEquals(mapOf(first.occurrenceId to "First only"), submitted!!.stepComments)
            assertEquals(
                listOf(NumberExecutionValue(activityField().id, 12_000)),
                submitted!!.stepValues[first.occurrenceId],
            )
            assertTrue(submitted!!.stepTimes.isEmpty())
        }
    }

    @Test
    fun restoringATemporarilyClearedStepUsesTheActualOptionEvenWithDuplicateLabels() {
        val choices =
            listOf(
                "a",
                "b",
            ).map { ActivityHistoryCategoryOption(ActivitySnapshotCategoryOptionId(it), "Same") }
        val selected = choices.last()
        val field =
            activityField().copy(
                type = CustomFieldType.CATEGORY,
                displayPrecision = null,
                isMainValue = false,
                configuredValue = ActivityHistoryConfiguredValue.Missing,
                actualValue = ActivityHistoryActualValue.Category(selected.id, selected.label),
                categoryOptions = choices,
            )
        val step = occurrence(0).let { it.copy(child = it.child!!.copy(fields = listOf(field))) }
        val source = detail(listOf(step)).copy(intervals = emptyList())
        val draft = mutableStateOf(SequenceTimelineEdit())
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides TimelineActions({ _, edit -> draft.value = edit }, {}),
                ) {
                    SequenceDetail(source, edit = draft.value)
                }
            }
        }
        compose.onNodeWithTag("history-occurrence-o0").revealInViewport().performClick()
        compose.onNodeWithTag("timeline-comment").performTextReplacement("  ${step.activity.shortComment.orEmpty()}  ")
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.runOnIdle { assertEquals(SequenceTimelineEdit(), draft.value) }
        compose.onNodeWithTag("history-occurrence-o0").revealInViewport().performClick()
        compose.onNodeWithTag("timeline-comment").performTextReplacement("Only comment")
        repeat(2) {
            compose.onNodeWithTag("timeline-field-${field.id.value}-missing").revealInViewport().performClick()
        }
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.runOnIdle {
            assertEquals(SequenceTimelineEdit(stepComments = mapOf(step.occurrenceId to "Only comment")), draft.value)
        }
    }

    @Test
    fun restoringASequenceFieldRecoversItsExactNumberAfterRecreation() {
        val field =
            SequenceHistoryField(
                SequenceSnapshotFieldId("precise"),
                "Distance",
                CustomFieldType.NUMBER,
                "km",
                0,
                false,
                SequenceHistoryConfiguredValue.Missing,
                SequenceHistoryActualValue.Number(7_123),
                emptyList(),
            )
        val source = detail().copy(intervals = emptyList(), fields = listOf(field))
        val draft = mutableStateOf(SequenceTimelineEdit())
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides TimelineActions({ _, edit -> draft.value = edit }, {}),
                ) {
                    SequenceDetail(source, edit = draft.value)
                }
            }
        }
        compose.onNodeWithTag("timeline-root-comment").assertExists()
        val tag = "timeline-root-field-${field.id.value}"
        compose.onNodeWithTag(tag).revealInViewport().assertTextContains("7")
        compose.onNodeWithTag("$tag-missing").revealInViewport().performClick()
        compose.runOnIdle { assertEquals(emptyList<Any>(), draft.value.rootValues) }
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("$tag-missing").revealInViewport().performClick()
        compose.onNodeWithTag(tag).revealInViewport().assertTextContains("7")
        compose.runOnIdle { assertEquals(SequenceTimelineEdit(), draft.value) }
    }

    @Test
    fun changingTheStepBackToItsVisibleSecondClearsTheEditAndRestoresHiddenPrecision() {
        val step = occurrence(0)
        val detail = detail(listOf(step)).copy(intervals = emptyList())
        val draft = mutableStateOf(SequenceTimelineEdit())
        var writes = 0
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides
                        TimelineActions({ _, edit -> draft.value = edit }, { writes++ }, { writes++ }),
                ) { SequenceDetail(detail, edit = draft.value) }
            }
        }

        fun changeStart(instant: Instant) {
            val text =
                instant
                    .toHistoricalLocalDateTime(
                        requireNotNull(step.child).originalZoneId,
                    ).text
                    .substringBefore('.')
            compose.onNodeWithTag("timeline-start").performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(it(AnnotatedString(text)))
            }
        }
        val stepRow = compose.onNodeWithTag("history-occurrence-o0")
        stepRow.revealInViewport().performClick()
        changeStart(end.plusSeconds(1))
        compose.onNodeWithTag("timeline-apply").performClick()
        val reversed = compose.activity.getString(R.string.manual_history_reversed_interval)
        compose.onNodeWithText(reversed).revealInViewport().assertIsDisplayed()
        compose.runOnIdle { assertEquals(SequenceTimelineEdit(), draft.value) }
        changeStart(start.plusSeconds(10))
        compose.onNodeWithText(reversed).assertDoesNotExist()
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.onNodeWithTag("timeline-save").assertIsEnabled()
        compose.onNodeWithTag("history-delete-sequence").assertDoesNotExist()
        stepRow.revealInViewport().performClick()
        changeStart(start)
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.runOnIdle {
            assertEquals(SequenceTimelineEdit(), draft.value)
            assertEquals(0, writes)
        }
        compose.onNodeWithTag("timeline-save").assertDoesNotExist()
        compose.onNodeWithTag("timeline-discard").assertDoesNotExist()
        compose.onNodeWithTag("history-delete-sequence").assertIsEnabled()
    }

    @Test
    fun invalidSequenceInputKeepsDiscardAvailableAndManualUndoRestoresDelete() {
        val field =
            SequenceHistoryField(
                SequenceSnapshotFieldId("precise"),
                "Distance",
                CustomFieldType.NUMBER,
                "km",
                0,
                false,
                SequenceHistoryConfiguredValue.Missing,
                SequenceHistoryActualValue.Number(7_123),
                emptyList(),
            )
        val detail = detail().copy(intervals = emptyList(), fields = listOf(field))
        val draft = mutableStateOf(SequenceTimelineEdit())
        var writes = 0
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides
                        TimelineActions({ _, edit -> draft.value = edit }, { writes++ }, { writes++ }),
                ) { SequenceDetail(detail, edit = draft.value) }
            }
        }
        val comment = compose.onNodeWithTag("timeline-root-comment")
        val input = compose.onNodeWithTag("timeline-root-field-precise")
        val delete = compose.onNodeWithTag("history-delete-sequence")
        val discard = compose.onNodeWithTag("timeline-discard")
        val save = compose.onNodeWithTag("timeline-save")
        delete.assertIsEnabled()
        comment.revealInViewport().performTextReplacement("  ${detail.root.shortComment.orEmpty()}  ")
        delete.assertIsEnabled()
        save.assertDoesNotExist()
        comment.revealInViewport().performTextReplacement("Edited")
        input.revealInViewport().performTextReplacement("12")
        save.assertIsEnabled()
        delete.assertDoesNotExist()
        input.performTextReplacement("7")
        comment.revealInViewport().performTextReplacement(detail.root.shortComment.orEmpty())
        delete.assertIsEnabled()
        discard.assertDoesNotExist()
        input.revealInViewport().performTextReplacement("12.3.4")
        save.assertIsNotEnabled()
        delete.assertDoesNotExist()
        discard.assertIsEnabled().performClick()
        save.assertDoesNotExist()
        input.revealInViewport().assertTextContains("7")
        delete.assertIsEnabled()
        comment.revealInViewport().performTextReplacement("Discard with Back")
        save.assertIsEnabled()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        delete.assertIsEnabled()
        comment.revealInViewport().assertTextContains(detail.root.shortComment.orEmpty())
        compose.runOnIdle {
            assertEquals(SequenceTimelineEdit(), draft.value)
            assertEquals(0, writes)
        }
    }

    @Test
    fun fieldOnlyEditDoesNotSubmitTimingEvenAtSharedMillisecondBoundary() {
        val boundary = end.plusMillis(327)
        val first =
            occurrence(
                0,
            ).let { it.copy(completedAt = boundary, child = it.child!!.copy(completedAt = boundary)) }
        val second =
            occurrence(1).let {
                it.copy(
                    enteredAt = boundary,
                    completedAt = boundary.plusSeconds(30),
                    repeatIteration = 2,
                    child = it.child!!.copy(startedAt = boundary, completedAt = boundary.plusSeconds(30)),
                )
            }
        val detail = detail(listOf(first, second)).copy(intervals = emptyList())
        val draft = mutableStateOf(SequenceTimelineEdit())
        var submitted: SequenceTimelineEdit? = null
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides
                        TimelineActions(
                            { _, edit -> draft.value = edit },
                            { submitted = draft.value },
                        ),
                ) { SequenceDetail(detail, edit = draft.value) }
            }
        }
        compose.onNodeWithTag("history-occurrence-o1").revealInViewport().performClick()
        compose.onNodeWithTag("timeline-field-frozen-child-field").revealInViewport().performTextReplacement("12")
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.runOnIdle {
            assertEquals(
                SequenceTimelineEdit(
                    stepValues =
                        mapOf(
                            second.occurrenceId to listOf(NumberExecutionValue(activityField().id, 12_000)),
                        ),
                ),
                draft.value,
            )
        }
        compose.onNodeWithTag("timeline-save").performClick()
        compose.runOnIdle { assertEquals(draft.value, submitted) }
    }

    @Test
    fun deletingARepeatedStepIdentifiesTheOccurrenceUntilTheChoiceIsAppliedOrCancelled() {
        val current = adjacentSteps(start.plusSeconds(1_800))
        val staged = mutableListOf<SequenceTimelineEdit>()
        val actions =
            TimelineActions({ _, _ -> error("unexpected edit") }, { error("unexpected save") }, stage = { _, edit ->
                staged +=
                    edit
            })
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(LocalTimelineActions provides actions) { SequenceDetail(current) }
            }
        }
        val target = current.occurrences.last()
        val repeat =
            compose.activity.getString(
                R.string.history_repeat_iteration,
                requireNotNull(target.repeatIteration),
            )
        val inDialog = hasAnyAncestor(isDialog())

        fun selectRemoval() {
            compose
                .onNodeWithTag(
                    "sequence-history-detail-list",
                ).performScrollToKey("occurrence:${target.occurrenceId.value}")
            compose.onNodeWithTag("history-occurrence-${target.occurrenceId.value}").revealInViewport().performClick()
            compose.onNode(hasText(repeat) and inDialog).assertIsDisplayed()
            compose
                .onNodeWithTag(
                    "sequence-history-delete-child-${target.occurrenceId.value}",
                ).revealInViewport()
                .performClick()
            compose.onNode(hasText(target.activity.title) and inDialog).assertIsDisplayed()
            compose.onNode(hasText(repeat) and inDialog).assertIsDisplayed()
            compose.onNodeWithTag("history-step-pause").revealInViewport().performClick()
            compose.onNode(hasText(repeat) and inDialog).assertIsDisplayed()
            val span = Duration.between(requireNotNull(target.enteredAt), requireNotNull(target.completedAt))
            val resources = compose.activity.resources
            val label = R.string.history_step_pause_preview
            compose
                .onNode(hasText(resources.getString(label, resources.durationLabel(span))) and inDialog)
                .assertContentDescriptionEquals(resources.getString(label, resources.spokenDuration(span)))
        }

        selectRemoval()
        compose.onNodeWithTag("sequence-history-overlap-cancel").performClick()
        compose.runOnIdle { assertTrue(staged.isEmpty()) }
        selectRemoval()
        compose.onNodeWithTag("sequence-history-confirm-structural").performClick()
        compose.runOnIdle {
            val removed = staged.single().operations.single() as SequenceHistoryDraftOperation.Remove
            assertEquals(target.occurrenceId, removed.command.occurrenceId)
            assertEquals(target.enteredAt, removed.pauses.single().startedAt)
            assertEquals(target.completedAt, removed.pauses.single().endedAt)
        }
    }

    @Test
    fun earlyEndIsVisibleEvenWithCompletedStatusAndSameName() {
        val base = adjacentSteps(start.plusSeconds(1_800))
        val current =
            base.copy(
                root = base.root.copy(status = SequenceExecutionStatus.ENDED_EARLY),
                occurrences =
                    listOf(
                        base.occurrences.first(),
                        base.occurrences.last().copy(
                            completionReason = OccurrenceCompletionReason.SEQUENCE_ENDED_EARLY,
                        ),
                    ),
            )
        compose.setContent { TestTheme { SequenceDetail(current) } }
        compose.onNodeWithTag("sequence-history-detail-list").performScrollToKey("occurrence:o1")
        val reason = compose.activity.getString(R.string.sequence_history_reason_early)
        val target =
            hasAnyAncestor(
                androidx.compose.ui.test
                    .hasTestTag("history-occurrence-o1"),
            )
        compose.onNode(hasText(reason, substring = true) and target, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aDismissedStepCannotReintroduceCancelledTimeOrCloseTheNextFieldEditor() {
        val boundary = start.plusSeconds(1_800)
        val current = adjacentSteps(boundary)
        val draft = mutableStateOf(SequenceTimelineEdit())
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides TimelineActions({ _, edit -> draft.value = edit }, {}),
                ) { SequenceDetail(current, edit = draft.value) }
            }
        }
        val (first, second) = current.occurrences

        fun open(step: SequenceHistoryOccurrence) {
            compose
                .onNodeWithTag(
                    "sequence-history-detail-list",
                ).performScrollToKey("occurrence:${step.occurrenceId.value}")
            compose.onNodeWithTag("history-occurrence-${step.occurrenceId.value}").performClick()
        }

        open(second)
        val early = boundary.minusSeconds(1).toHistoricalLocalDateTime(requireNotNull(second.child).originalZoneId)
        compose.onNodeWithTag("timeline-start").performSemanticsAction(SemanticsActions.SetText) {
            assertTrue(
                it(
                    androidx.compose.ui.text
                        .AnnotatedString(early.text),
                ),
            )
        }
        val changed = Duration.between(boundary.minusSeconds(1), requireNotNull(second.completedAt))
        val label =
            compose.activity.getString(
                R.string.history_active_duration,
                compose.activity.resources.durationLabel(changed),
            )
        compose.onNode(hasText(label) and hasAnyAncestor(isDialog())).revealInViewport().assertIsDisplayed()
        compose.runOnIdle { assertEquals(SequenceTimelineEdit(), draft.value) }
        val oldApply =
            compose
                .onNodeWithTag(
                    "timeline-apply",
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.onNodeWithText(compose.activity.getString(R.string.launcher_cancel)).performClick()
        compose.onNodeWithTag("timeline-apply").assertDoesNotExist()
        open(first)
        compose.onNodeWithTag("timeline-field-frozen-child-field").revealInViewport().performTextReplacement("0")
        compose.runOnIdle { oldApply() }
        compose.runOnIdle { assertEquals(SequenceTimelineEdit(), draft.value) }
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.runOnIdle {
            assertEquals(
                SequenceTimelineEdit(
                    stepValues = mapOf(first.occurrenceId to listOf(NumberExecutionValue(activityField().id, 0))),
                ),
                draft.value,
            )
        }
    }

    @Test
    fun restoredFieldEditorCannotReplayAnEarlierRevisionOfTheSharedBoundary() {
        // Adjacent steps still display the same second after a correction in a different session.
        val boundary = start.plusSeconds(1_800)
        val firstRead = adjacentSteps(boundary)
        val latest = adjacentSteps(boundary.plusMillis(400)).copy(updatedAt = firstRead.updatedAt.plusSeconds(1))
        verifyRestoredFieldEdit(firstRead, SequenceTimelineEdit(), latest)
    }

    @Test
    fun restoredFieldEditorCannotRecoverOneEndpointFromALostParentDraft() {
        val boundary = start.plusSeconds(1_800)
        val canonical = adjacentSteps(boundary)
        val (first, second) = canonical.occurrences
        val proposed = boundary.minusMillis(123)
        val parent =
            SequenceTimelineEdit(
                stepTimes =
                    mapOf(
                        first.occurrenceId to TimelineSpan(start, proposed),
                        second.occurrenceId to TimelineSpan(proposed, end),
                    ),
            )
        verifyRestoredFieldEdit(canonical, parent, canonical)
    }

    private fun verifyRestoredFieldEdit(
        firstRead: SequenceHistoryDetail,
        parent: SequenceTimelineEdit,
        latest: SequenceHistoryDetail,
    ) {
        val restoration = StateRestorationTester(compose)
        var read = firstRead
        var retained = parent
        var submitted: SequenceTimelineEdit? = null
        restoration.setContent {
            // A retained route survives rotation. A new process reads Room and has no in-memory parent draft.
            val current = remember { read }
            val draft = remember { mutableStateOf(retained) }
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides
                        TimelineActions(
                            { _, edit -> draft.value = edit },
                            { submitted = draft.value },
                        ),
                ) { SequenceDetail(current, edit = draft.value) }
            }
        }
        val target = latest.occurrences.last().occurrenceId

        fun openStep() {
            compose.onNodeWithTag("sequence-history-detail-list").performScrollToKey("occurrence:${target.value}")
            compose.onNodeWithTag("history-occurrence-${target.value}").performClick()
        }

        openStep()
        compose.onNodeWithTag("timeline-apply").assertIsDisplayed()
        compose.runOnIdle {
            read = latest
            retained = SequenceTimelineEdit()
        }
        restoration.emulateSavedInstanceStateRestore()
        if (compose.onAllNodesWithTag("timeline-apply").fetchSemanticsNodes().isEmpty()) openStep()
        compose.onNodeWithTag("timeline-field-frozen-child-field").revealInViewport().performTextReplacement("12")
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.onNodeWithTag("timeline-save").performClick()
        compose.runOnIdle {
            assertEquals(
                SequenceTimelineEdit(
                    stepValues = mapOf(target to listOf(NumberExecutionValue(activityField().id, 12_000))),
                ),
                submitted,
            )
        }
    }

    private fun adjacentSteps(boundary: Instant): SequenceHistoryDetail {
        fun timed(
            index: Int,
            from: Instant,
            to: Instant,
        ): SequenceHistoryOccurrence {
            val original = occurrence(index)
            return original.copy(
                enteredAt = from,
                completedAt = to,
                repeatIteration = index + 1,
                child =
                    requireNotNull(original.child).copy(
                        startedAt = from,
                        completedAt = to,
                        activeDuration = Duration.between(from, to),
                    ),
                childMutationFacts =
                    requireNotNull(
                        original.childMutationFacts,
                    ).copy(startedAt = from, completedAt = to),
            )
        }

        val steps = listOf(timed(0, start, boundary), timed(1, boundary, end))
        val original = detail(steps)
        val wall = Duration.between(start, end)
        return original.copy(
            root = original.root.copy(wallDuration = wall, activeDuration = wall, pauseDuration = Duration.ZERO),
            intervals =
                steps.map { step ->
                    SequenceInterval(
                        SequenceIntervalId("active-${step.runtimePosition}"),
                        SequenceIntervalKind.ACTIVE_STEP,
                        requireNotNull(step.enteredAt),
                        step.completedAt,
                        step.occurrenceId,
                    )
                },
        )
    }

    @Test
    fun editedPausePreviewsTheSameActiveDurationsInSummaryAndStep() {
        val original = occurrence(0)
        val finish = start.plusSeconds(120)
        val before = start.plusSeconds(30)
        val after = before.plusSeconds(20)
        val child = requireNotNull(original.child)
        val active = Duration.ofSeconds(100)
        val step =
            original.copy(
                completedAt = finish,
                child = child.copy(completedAt = finish, activeDuration = active),
                childMutationFacts =
                    SequenceHistoryChildMutationFacts(
                        child.executionId,
                        start,
                        finish,
                        listOf(ActivityExecutionPause(ActivityExecutionPauseId("p"), before, after)),
                    ),
            )
        val pause =
            SequenceInterval(SequenceIntervalId("pause"), SequenceIntervalKind.EXPLICIT_PAUSE, before, after, null)
        val source = detail(listOf(step))
        val history =
            source.copy(
                root =
                    source.root.copy(
                        completedAt = finish,
                        activeDuration = active,
                        pauseDuration = Duration.ofSeconds(20),
                        wallDuration = Duration.ofSeconds(120),
                    ),
                intervals =
                    listOf(
                        SequenceInterval(
                            SequenceIntervalId("a"),
                            SequenceIntervalKind.ACTIVE_STEP,
                            start,
                            before,
                            step.occurrenceId,
                        ),
                        pause,
                        SequenceInterval(
                            SequenceIntervalId("b"),
                            SequenceIntervalKind.ACTIVE_STEP,
                            after,
                            finish,
                            step.occurrenceId,
                        ),
                    ),
            )
        val edit = SequenceTimelineEdit(intervalTimes = mapOf(pause.id to TimelineSpan(before, after.plusSeconds(20))))
        compose.setContent { TestTheme { SequenceDetail(history, edit = edit) } }
        val minute = compose.activity.getString(R.string.record_minutes, 1)
        val seconds = compose.activity.getString(R.string.record_seconds, 20)
        compose.onNodeWithTag("history-occurrence-o0").assertTextContains("$minute $seconds")
        val duration = "$minute $seconds"
        compose.onNodeWithText(compose.activity.getString(R.string.history_completed)).assertDoesNotExist()
        val clock =
            java.time.format.DateTimeFormatter
                .ofPattern("HH:mm:ss", Locale.ROOT)
        for (at in listOf(start, finish)) {
            val moment = clock.format(at.atZone(history.originalZoneId))
            compose.onNodeWithText(moment, substring = true).assertHasNoClickAction()
        }
        val resources = compose.activity.resources
        val metrics =
            listOf(
                resources.getString(R.string.history_active_duration, duration),
                resources.getString(R.string.history_pause_duration, resources.durationLabel(Duration.ofSeconds(40))),
                resources.getString(R.string.history_wall_duration, resources.durationLabel(Duration.ofMinutes(2))),
            )
        for (metric in metrics) compose.onNodeWithText(metric).assertExists()
        compose.onNodeWithTag("history-occurrence-o0").performClick()
        for (metric in metrics) {
            compose.onNode(hasText(metric) and hasAnyAncestor(isDialog())).revealInViewport().assertIsDisplayed()
        }
    }

    @Test
    fun alreadyRecordedPauseCommentCanChangeAndClearWithoutLocalTimeEdits() {
        val pause =
            SequenceInterval(
                SequenceIntervalId("recorded"),
                SequenceIntervalKind.EXPLICIT_PAUSE,
                start.plusSeconds(50),
                end,
                null,
                "Before",
            )
        val history = detail().copy(intervals = listOf(pause))
        val draft = mutableStateOf(SequenceTimelineEdit())
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides
                        TimelineActions({ _, edit -> draft.value = edit }, { error("Draft") }),
                ) { SequenceDetail(history, edit = draft.value) }
            }
        }
        val row = compose.onNodeWithTag("history-interval-recorded")
        for (note in listOf("Phone call", "", "Before")) {
            row.revealInViewport().performClick()
            val label = compose.activity.getString(R.string.history_short_comment)
            compose
                .onNode(hasSetTextAction() and hasText(label) and hasAnyAncestor(isDialog()))
                .revealInViewport()
                .performTextReplacement(note)
            compose.onNodeWithTag("timeline-apply").performClick()
            compose.waitForIdle()
            if (note.isNotEmpty()) row.assertTextContains(note, substring = true)
            assertTrue(draft.value.intervalTimes.isEmpty())
            assertTrue(draft.value.addedPauses.isEmpty())
        }
        assertEquals(SequenceTimelineEdit(), draft.value)
    }

    @Test
    fun explicitPauseIsStagedInItsChosenGapAndSavedOnce() {
        val detail = detail().copy(intervals = emptyList())
        var writes = 0
        val draft = mutableStateOf(SequenceTimelineEdit())
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides TimelineActions({ _, edit -> draft.value = edit }, { writes++ }),
                ) { SequenceDetail(detail, edit = draft.value) }
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.timeline_add_pause)).performClick()

        fun choose(
            tag: String,
            value: String,
        ) {
            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(
                    it(
                        androidx.compose.ui.text
                            .AnnotatedString(value),
                    ),
                )
            }
        }
        choose("timeline-end", "2026-10-25T04:05")
        choose("timeline-start", "2026-03-29T02:15")
        compose.onNodeWithTag("timeline-apply").performClick()
        val gap = compose.activity.getString(R.string.manual_history_nonexistent_time)
        compose.onNodeWithText(gap, useUnmergedTree = true).revealInViewport().assertIsDisplayed()
        compose
            .onNodeWithText(
                compose.activity.getString(R.string.manual_history_invalid_datetime),
            ).assertDoesNotExist()
        compose.onNodeWithTag("timeline-start").assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, gap))
        choose("timeline-start", "2026-10-25T04:05")
        compose.onNodeWithTag("timeline-apply").performClick()
        val reversed = compose.activity.getString(R.string.timeline_invalid_pause)
        compose.onNodeWithText(reversed).revealInViewport().assertIsDisplayed()
        compose.runOnIdle { assertEquals(SequenceTimelineEdit(), draft.value) }
        choose("timeline-start", "2026-10-25T04:00")
        compose.onNodeWithText(reversed).assertDoesNotExist()
        compose.onNodeWithTag("timeline-apply").performClick()
        val pause = compose.runOnIdle { draft.value.addedPauses.single() }
        assertEquals(Instant.parse("2026-10-25T03:00:00Z"), pause.startedAt)
        assertEquals(Duration.ofMinutes(5), Duration.between(pause.startedAt, pause.endedAt))
        assertEquals(SequenceIntervalKind.EXPLICIT_PAUSE, pause.kind)
        assertEquals(0, writes)
        compose.onNodeWithTag("history-interval-${pause.id.value}").assertExists()
        compose.onNodeWithTag("timeline-save").performClick()
        compose.runOnIdle { assertEquals(1, writes) }
    }

    @Test
    fun unavailableCanonicalReadKeepsBackAndStatusReachable() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val controller =
            SequenceHistoryMutationController(
                scope,
                SequenceExecutionId("root"),
                { null },
                { _, _, _ -> },
                { _, _, _ -> },
                { _, _, _ -> },
            )
        try {
            compose.setContent {
                TestTheme {
                    SequenceHistoryDetailRoute(
                        SequenceHistoryMutationRouteSession(controller.executionId, controller),
                        {},
                        {},
                    )
                }
            }
            compose.waitUntil { controller.state.value.load is HistoryDetailLoad.Unavailable }
            compose.onNodeWithText(compose.activity.getString(R.string.history_unavailable)).assertExists()
            compose.onNodeWithTag("history-heading").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun loadingFailureRetryAndReplacementContentReadOncePerRequestedLoad() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val gate = CompletableDeferred<Unit>()
        var reads = 0
        val controller =
            SequenceHistoryMutationController(scope, SequenceExecutionId("root"), {
                reads++
                if (reads == 1) {
                    gate.await()
                    error("read failure")
                }
                detail()
            }, { _, _, _ -> }, { _, _, _ -> }, { _, _, _ -> })
        try {
            compose.setContent {
                TestTheme {
                    SequenceHistoryDetailRoute(
                        SequenceHistoryMutationRouteSession(controller.executionId, controller),
                        {},
                        {},
                    )
                }
            }
            compose.onNodeWithText(compose.activity.getString(R.string.history_detail_loading)).assertExists()
            compose.runOnIdle { gate.complete(Unit) }
            compose.waitUntil { controller.state.value.load is HistoryDetailLoad.Failure }
            compose.onNodeWithTag("history-retry").performClick()
            compose.waitUntil { controller.state.value.load is HistoryDetailLoad.Content }
            compose
                .onNodeWithText(
                    compose.activity.getString(R.string.sequence_history_execution_id, "root"),
                ).assertDoesNotExist()
            compose.runOnIdle { assertEquals(2, reads) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun replacementNativeAttachmentObserverReceivesCurrentStateWithoutReattachment() {
        val observer = mutableStateOf(0)
        val showing = mutableStateOf(true)
        val events = listOf(mutableListOf<Boolean>(), mutableListOf<Boolean>())
        compose.setContent {
            val current = observer.value
            if (showing.value) {
                Box(Modifier.fillMaxSize().onFocusTargetAttachmentChanged { events[current] += it })
            }
        }
        compose.runOnIdle {
            assertEquals(listOf(true), events[0])
            assertTrue(events[1].isEmpty())
            observer.value = 1
        }
        compose.runOnIdle {
            assertEquals("Updating the callback must not detach the native node", listOf(true), events[0])
            assertEquals(listOf(true), events[1])
            showing.value = false
        }
        compose.runOnIdle { assertEquals(listOf(true, false), events[1]) }
    }

    @Composable
    private fun TestTheme(content: @Composable () -> Unit) {
        val focus = remember { HistoryFocus() }
        CompositionLocalProvider(LocalHistoryFocus provides focus) {
            LifeTracingAccessibleTargets { LifeTracingTheme(content = content) }
        }
    }

    @Test
    fun closeGapReviewExposesMovedIntervalOwnersAndExactEndpointsInBothLanguages() {
        val base = closeGapIntervalDetail()
        val destinationZone = ZoneId.of("Asia/Yekaterinburg")
        val selected =
            base.copy(
                occurrences = base.occurrences.map { it.copy(child = it.child?.copy(endZoneId = destinationZone)) },
            )
        val target = selected.occurrences.first()
        val unperformed = selected.occurrences.drop(2)
        val locale = mutableStateOf(Locale.US)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var writes = 0
        val controller =
            SequenceHistoryMutationController(
                scope,
                selected.root.executionId,
                { selected },
                { _, _, _ -> writes++ },
                { _, _, _ -> writes++ },
                { _, _, _ -> writes++ },
            )
        val session = SequenceHistoryMutationRouteSession(selected.root.executionId, controller)
        try {
            compose.setContent {
                val configuration = Configuration(LocalConfiguration.current).apply { setLocale(locale.value) }
                val context = LocalContext.current.createConfigurationContext(configuration)
                CompositionLocalProvider(LocalConfiguration provides configuration, LocalContext provides context) {
                    TestTheme { SequenceHistoryDetailRoute(session, {}, {}) }
                }
            }
            compose.waitUntil { controller.state.value.load is HistoryDetailLoad.Content }
            compose
                .onNodeWithTag(
                    "sequence-history-detail-list",
                ).performScrollToKey("occurrence:${target.occurrenceId.value}")
            compose.onNodeWithTag("history-occurrence-${target.occurrenceId.value}").performClick()
            compose
                .onNodeWithTag("sequence-history-remove-occurrence-${target.occurrenceId.value}")
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.OnClick)
            compose
                .onNodeWithTag("sequence-structural-target")
                .assert(hasText("Asia/Tokyo", substring = true) and hasText("Asia/Yekaterinburg", substring = true))
            compose.onNodeWithTag("sequence-history-close-gap").performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("sequence-structural-placements-list").performScrollToKey("choice:ownerless")
            compose
                .onNodeWithTag("sequence-history-ownerless-ownerless-translated")
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.OnClick)

            val proposal = requireNotNull(controller.state.value.structuralProposal)
            val command = requireNotNull(proposal.command)
            val performed = selected.occurrences[1]
            assertEquals(SequenceHistoryStructuralRemovalMode.CLOSE_GAP, command.mode)
            assertEquals(performed.occurrenceId, command.occurrenceTimings.single().occurrenceId)
            assertEquals(performed.child?.executionId, command.childTimings.single().executionId)
            assertTrue(
                proposal.changes.none { change ->
                    change is SequenceHistoryPreviewChange.Timestamp &&
                        unperformed.any { owner ->
                            val key = timestampTargetKey(change.target)
                            key.startsWith("occurrence-${owner.occurrenceId.value}-") ||
                                key.startsWith("child-${owner.occurrenceId.value}-")
                        }
                },
            )
            val list = compose.onNodeWithTag("sequence-structural-review-list")
            val confirm = compose.onNodeWithTag("sequence-history-confirm-structural")
            val retainedConfirm = requireNotNull(confirm.fetchSemanticsNode().config[SemanticsActions.OnClick].action)

            val russian = Locale.forLanguageTag("ru")
            for (language in listOf(Locale.US, russian)) {
                compose.runOnIdle { locale.value = language }
                val configuration = Configuration(compose.activity.resources.configuration)
                configuration.setLocale(language)
                val context = compose.activity.createConfigurationContext(configuration)
                val key = "timestamp:child-${performed.occurrenceId.value}-completed"
                list.performScrollToKey(key)
                val ended = requireNotNull(performed.child?.completedAt)
                val summary =
                    compose
                        .onNodeWithTag("sequence-structural-change-$key")
                        .fetchSemanticsNode()
                        .config[SemanticsProperties.Text]
                        .joinToString()
                assertEquals(summary, 1, summary.split(destinationZone.id).size - 1)
                assertFalse(summary, Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}T""").containsMatchIn(summary))
                val shifted = HistoricalRange(ended, ended.minusSeconds(60), destinationZone)
                assertTrue(summary, summary.contains(shifted.change(language)))
                for (interval in selected.intervals.drop(1)) {
                    val owner = selected.occurrences.firstOrNull { it.occurrenceId == interval.occurrenceId }
                    val ownerText =
                        if (owner == null) {
                            context.getString(R.string.sequence_history_ownerless)
                        } else {
                            val ownerId =
                                context.getString(
                                    R.string.history_occurrence,
                                    owner.runtimePosition + 1,
                                    owner.activity.title,
                                )
                            buildList {
                                add(ownerId)
                                owner.repeatIteration?.let {
                                    add(
                                        context.getString(R.string.history_repeat_iteration, it),
                                    )
                                }
                                stepOutcome(owner.status, owner.completionReason)?.let { add(context.getString(it)) }
                            }.joinToString(" · ")
                        }
                    val kind = context.getString(intervalKindResource(interval.kind))
                    val endpoints = listOf("started" to interval.startedAt, "ended" to requireNotNull(interval.endedAt))
                    for ((endpoint, before) in endpoints) {
                        val key = "timestamp:interval-${interval.id.value}-$endpoint"
                        list.performScrollToKey(key)
                        val row = compose.onNodeWithTag("sequence-structural-change-$key")
                        val label =
                            context.getString(
                                if (endpoint == "started") {
                                    R.string.sequence_history_interval_started
                                } else {
                                    R.string.sequence_history_interval_ended
                                },
                                selected.intervals.indexOf(interval) + 1,
                            )
                        val expected =
                            context.getString(
                                R.string.history_change,
                                "$label · $kind · $ownerText",
                                HistoricalRange(before, before.minusSeconds(60), zone).change(language),
                            )
                        row.assertIsDisplayed().assert(hasText(expected))
                        val spoken =
                            context.getString(
                                R.string.sequence_timing_before_after,
                                "$label · $kind · $ownerText",
                                exactHistoricalTimestamp(before, zone, language),
                                exactHistoricalTimestamp(before.minusSeconds(60), zone, language),
                            )
                        row.assert(hasContentDescription(spoken))
                        assertFalse(
                            row
                                .fetchSemanticsNode()
                                .config[SemanticsProperties.Text]
                                .toString()
                                .contains(spoken),
                        )
                    }
                }
            }
            compose.onNodeWithTag("sequence-structural-cancel").performSemanticsAction(SemanticsActions.OnClick)
            compose.runOnIdle {
                retainedConfirm()
                assertEquals(null, controller.state.value.structuralProposal)
                assertEquals(0, writes)
            }
        } finally {
            scope.cancel()
        }
    }

    private fun closeGapIntervalDetail(): SequenceHistoryDetail {
        fun timed(
            index: Int,
            startSeconds: Long,
            endSeconds: Long,
        ): SequenceHistoryOccurrence {
            val base = occurrence(index)
            val entered = start.plusSeconds(startSeconds)
            val completed = start.plusSeconds(endSeconds)
            return base.copy(
                enteredAt = entered,
                completedAt = completed,
                child =
                    requireNotNull(base.child).copy(
                        startedAt = entered,
                        completedAt = completed,
                        activeDuration = Duration.between(entered, completed),
                    ),
                childMutationFacts =
                    requireNotNull(base.childMutationFacts).copy(startedAt = entered, completedAt = completed),
            )
        }
        val target = timed(0, 10, 70)
        val performed = timed(1, 1_600, 1_660)
        val notStarted = occurrence(2, RuntimeOccurrenceStatus.NOT_STARTED)
        val skipped = occurrence(3, RuntimeOccurrenceStatus.SKIPPED)
        return detail(listOf(target, performed, notStarted, skipped)).copy(
            intervals =
                listOf(
                    SequenceInterval(
                        SequenceIntervalId("target"),
                        SequenceIntervalKind.ACTIVE_STEP,
                        requireNotNull(target.enteredAt),
                        target.completedAt,
                        target.occurrenceId,
                    ),
                    SequenceInterval(
                        SequenceIntervalId("active"),
                        SequenceIntervalKind.ACTIVE_STEP,
                        requireNotNull(performed.enteredAt),
                        performed.completedAt,
                        performed.occurrenceId,
                    ),
                    SequenceInterval(
                        SequenceIntervalId("not-started-countdown"),
                        SequenceIntervalKind.TRANSITION_COUNTDOWN,
                        start.plusSeconds(1_800),
                        start.plusSeconds(1_810),
                        notStarted.occurrenceId,
                    ),
                    SequenceInterval(
                        SequenceIntervalId("skipped-countdown"),
                        SequenceIntervalKind.TRANSITION_COUNTDOWN,
                        start.plusSeconds(1_820),
                        start.plusSeconds(1_830),
                        skipped.occurrenceId,
                    ),
                    SequenceInterval(
                        SequenceIntervalId("ownerless"),
                        SequenceIntervalKind.EXPLICIT_PAUSE,
                        start.plusSeconds(1_900),
                        start.plusSeconds(1_910),
                        null,
                    ),
                ),
        )
    }

    private fun activityField() =
        ActivityHistoryField(
            ActivitySnapshotFieldId("frozen-child-field"),
            "Same field",
            CustomFieldType.NUMBER,
            null,
            0,
            true,
            ActivityHistoryConfiguredValue.Number(2_000),
            ActivityHistoryActualValue.Number(7_000),
            emptyList(),
        )

    private fun occurrence(
        index: Int,
        status: RuntimeOccurrenceStatus = RuntimeOccurrenceStatus.COMPLETED,
    ): SequenceHistoryOccurrence {
        val id = SequenceOccurrenceId("o$index")
        val performed = status == RuntimeOccurrenceStatus.COMPLETED
        val childId = ActivityExecutionId("child-o$index")
        return SequenceHistoryOccurrence(
            id,
            index,
            ActivitySnapshotId("same-snapshot"),
            SequenceSnapshotNodeId("frozen-step"),
            SequenceSnapshotNodeId("frozen-repeat"),
            1,
            false,
            false,
            status,
            if (performed) start else null,
            if (performed) end else null,
            null,
            SequenceHistoryOccurrenceActivity(
                ActivitySnapshotId("same-snapshot"),
                "Same activity",
                "Frozen child",
                TimeTrackingMode.STOPWATCH,
                null,
                ActivityTemplateSettings(),
                null,
            ),
            if (performed) {
                SequenceHistoryChildActivity(
                    childId,
                    ActivityExecutionStatus.COMPLETED,
                    start,
                    end,
                    Duration.ofSeconds(30),
                    listOf(activityField()),
                    ZoneId.of("Asia/Tokyo"),
                    540,
                )
            } else {
                null
            },
            if (performed) SequenceHistoryChildMutationFacts(childId, start, end, emptyList()) else null,
        )
    }

    private fun detail(occurrences: List<SequenceHistoryOccurrence> = listOf(occurrence(0))) =
        SequenceHistoryDetail(
            CompletedSequenceHistoryRoot(
                SequenceExecutionId("root"),
                SequenceSnapshotId("frozen-root"),
                LocalDate.parse("2026-10-25"),
                end,
                start,
                SequenceExecutionStatus.COMPLETED,
                Duration.ofSeconds(30),
                Duration.ofMinutes(59).plusSeconds(30),
                Duration.ofHours(1),
                PlanEntryId("plan"),
                "Frozen root",
                "Frozen comment",
                zone,
                120,
            ),
            end,
            zone,
            SequenceSnapshotSettings(
                true,
                Duration.ZERO,
                Duration.ZERO,
                true,
                true,
                false,
                true,
                true,
                NoLiveTimeAccounting.ACTIVE,
            ),
            emptyList(),
            occurrences,
            SequenceIntervalKind.entries.mapIndexed {
                index,
                kind,
                ->
                SequenceInterval(SequenceIntervalId("i$index"), kind, start, end, null)
            },
        )

    private companion object {
        val zone: ZoneId = ZoneId.of("Europe/Berlin")
        val start: Instant = Instant.parse("2026-10-25T00:30:12.123Z")
        val end: Instant = Instant.parse("2026-10-25T01:30:12.124Z")
    }
}
