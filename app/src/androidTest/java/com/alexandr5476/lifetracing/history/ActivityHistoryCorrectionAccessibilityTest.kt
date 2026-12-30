@file:Suppress("LongMethod", "MagicNumber", "TooManyFunctions")

package com.alexandr5476.lifetracing.history

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPause
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCategoryOption
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.PrimaryWorkflowAppearance
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance
import com.alexandr5476.lifetracing.ui.assertTextFullyVisible
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.durationLabel
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.setCalendarValue
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class ActivityHistoryCorrectionAccessibilityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val keyboard = KeyboardInputFixture(compose)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controllers = mutableListOf<ActivityHistoryMutationController>()

    @After
    fun close() {
        controllers.forEach { it.close() }
        scope.cancel()
    }

    @Test
    fun openingMeasuredHistoryKeepsKeyboardFocusAtTheHeadingBeforeReplacementAndAfterDiscard() {
        val read = CompletableDeferred<ActivityHistoryDetail>()
        val editor =
            ActivityHistoryMutationController(
                scope,
                detail().root.executionId,
                { read.await() },
                { _, _, _ -> error("No edit command") },
                { _, _, _ -> error("No delete command") },
                replacements = HistoryReplacementSource({ error("No catalog read") }) { error("No change") },
            )
        controllers += editor
        show(editor)
        keyboard.enter()
        val heading = compose.onNodeWithTag("history-heading")
        keyboard.awaitFocus(heading)
        read.complete(detail())
        compose.waitUntil(5_000) { editor.state.value.draft != null }
        compose.onNodeWithTag("history-replace").assertIsEnabled()
        keyboard.awaitFocus(heading)
        heading.performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithTag("history-replace").assertIsFocused()
        input("history-correction-comment", "Not saved")
        val cancel = compose.onNodeWithTag("history-correction-cancel")
        cancel.performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard.awaitFocus(cancel)
        cancel.performKeyInput { pressKey(Key.Enter) }
        keyboard.awaitFocus(heading)
        compose.onNodeWithTag("history-delete").assertIsEnabled()
        assertFalse(editor.state.value.unsavedChanges)
    }

    @Test
    fun closingPauseUsesCompletionAndEditingBothNotesCanBeDiscarded() {
        val item = detail()
        val start = requireNotNull(item.root.startedAt)
        val first = ActivityExecutionPause(ActivityExecutionPauseId("a"), start.plusSeconds(10), start.plusSeconds(20))
        val last = ActivityExecutionPause(ActivityExecutionPauseId("b"), start.plusSeconds(60), item.root.completedAt)
        val original =
            item.copy(
                root = item.root.copy(activeDuration = Duration.ofSeconds(50)),
                pauses = listOf(first, last),
            )
        val editor = controller(original, correct = { error("No writes while editing") })
        show(editor)
        compose.waitUntil(5_000) { editor.state.value.draft != null }
        compose.onNodeWithTag("history-pause-b-end").assertDoesNotExist()
        input("history-pause-a-start", "2026-01-15 11:00:15")
        input("history-pause-a-comment", "Coffee")
        input("history-pause-b-comment", "Telephone")
        click("history-correction-cancel")
        assertFalse(editor.state.value.unsavedChanges)
        compose.onNodeWithText("Coffee").assertDoesNotExist()
        compose.onNodeWithText("Telephone").assertDoesNotExist()
    }

    @Test
    fun onlyRealEditsOfferSaveAndDiscardIncludingInvalidInput() {
        val editor = controller(correct = { error("No writes while editing") })
        show(editor)
        compose.waitUntil(5_000) { editor.state.value.draft != null }
        val save = compose.onNodeWithTag("history-correction-save")
        val discard = compose.onNodeWithTag("history-correction-cancel")
        save.assertDoesNotExist()
        discard.assertDoesNotExist()
        compose.onNodeWithTag("history-delete").assertIsEnabled()
        input("history-correction-comment", "Changed")
        compose.onNodeWithTag("history-delete").assertDoesNotExist()
        compose.runOnIdle { editor.dispatch(ActivityHistoryMutationAction.RequestDelete) }
        assertFalse(editor.state.value.deleteConfirmation)
        save.assertIsEnabled()
        discard.assertIsEnabled()
        input("history-correction-comment", detail().root.shortComment.orEmpty())
        save.assertDoesNotExist()
        discard.assertDoesNotExist()
        input("history-correction-field-number", "invalid")
        click("history-correction-save")
        val message = compose.activity.getString(R.string.field_invalid_number)
        compose.onNodeWithText(message, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("history-correction-field-number").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.Error, message),
        )
        discard.assertIsEnabled()
        click("history-correction-cancel")
        save.assertDoesNotExist()
        discard.assertDoesNotExist()
        assertEquals(0L, editor.state.value.refreshGeneration)
    }

    @Test
    fun setTextReturnsFalseForUnavailableCorrectionAndTrueForRepeatedCurrentEditsInBothTrees() {
        val gate = CompletableDeferred<Unit>()
        val writes = AtomicInteger()
        val controller =
            controller(correct = {
                writes.incrementAndGet()
                gate.await()
            })
        val visible = mutableStateOf(true)
        val attached = mutableStateOf(true)
        var owns = true
        compose.setContent {
            LifeTracingTheme {
                if (attached.value) {
                    ActivityHistoryDetailRoute(
                        ActivityHistoryMutationRouteSession(controller.executionId, controller),
                        {},
                        {},
                        {},
                        visible.value,
                        { owns },
                    )
                }
            }
        }
        compose.onNodeWithTag("history-correction-comment").assertExists()
        val tags =
            listOf(
                "history-correction-started",
                "history-correction-completed",
                "history-correction-comment",
                "history-correction-field-number",
                "history-correction-field-text",
            )
        for (tag in tags) {
            val timestamp = tag.endsWith("-started") || tag.endsWith("-completed")

            fun value(
                text: String,
                hour: Int,
            ) = AnnotatedString(if (timestamp) "2026-01-15 $hour:00" else text)
            for (unmerged in listOf(false, true)) {
                val node = compose.onNodeWithTag(tag, useUnmergedTree = unmerged).revealInViewport()
                val input = node.fetchSemanticsNode().config[SemanticsActions.SetText].action!!
                compose.runOnIdle {
                    assertTrue(input(value("1", 10)))
                    assertTrue(input(value("12", 11)))
                }
                val stale = node.fetchSemanticsNode().config[SemanticsActions.SetText].action!!
                compose.runOnIdle {
                    controller.dispatch(ActivityHistoryMutationAction.EditComment("$tag-$unmerged-newer"))
                    assertFalse(stale(value("stale", 13)))
                }
                val outgoing = node.fetchSemanticsNode().config[SemanticsActions.SetText].action!!
                compose.runOnIdle {
                    owns = false
                    assertFalse(outgoing(value("hidden", 14)))
                    owns = true
                    assertFalse(outgoing(value("returned", 15)))
                }
                node.performSemanticsAction(SemanticsActions.SetText) { assertTrue(it(value("current", 12))) }
            }
        }
        compose.runOnIdle { visible.value = false }
        for (tag in tags) {
            for (unmerged in listOf(false, true)) {
                compose
                    .onNodeWithTag(tag, useUnmergedTree = unmerged)
                    .assertIsNotEnabled()
                    .performSemanticsAction(SemanticsActions.SetText) { assertFalse(it(AnnotatedString("disabled"))) }
            }
        }
        compose.runOnIdle { visible.value = true }
        input("history-correction-started", "2026-01-15 11:00")
        input("history-correction-completed", "2026-01-15 12:00")
        input("history-correction-field-number", "0")
        click("history-correction-save")
        compose.waitUntil(5_000) { controller.state.value.isMutating }
        for (tag in tags) {
            for (unmerged in listOf(false, true)) {
                compose
                    .onNodeWithTag(tag, useUnmergedTree = unmerged)
                    .assertIsNotEnabled()
                    .performSemanticsAction(SemanticsActions.SetText) { assertFalse(it(AnnotatedString("pending"))) }
            }
        }
        val retained =
            compose
                .onNodeWithTag(
                    tags.first(),
                ).fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        compose.runOnIdle { attached.value = false }
        compose.runOnIdle {
            assertFalse(retained(AnnotatedString("disposed")))
            assertEquals(1, writes.get())
        }
        gate.complete(Unit)
    }

    @Test
    fun nativeInputsKeepDuplicateFieldAndOptionIdentityAndMissingZeroEmptyDistinct() {
        val controller = controller()
        show(controller)
        keyboard.enter()
        compose.onNodeWithTag("history-correction-comment").assertExists()
        val heading = compose.onNodeWithTag("history-heading")
        keyboard.awaitFocus(heading)
        heading.performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithTag("history-correction-started").assertIsFocused()
        compose.onNodeWithTag("history-correction-started").performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithTag("history-correction-completed").assertIsFocused()
        compose.onNodeWithTag("history-correction-completed").performKeyInput {
            keyDown(Key.ShiftLeft)
            pressKey(Key.Tab)
            keyUp(Key.ShiftLeft)
        }
        compose.onNodeWithTag("history-correction-started").assertIsFocused()
        compose.onNodeWithTag("history-correction-field-number").revealInViewport().assertIsDisplayed()
        compose
            .onNodeWithText(
                compose.activity.getString(R.string.history_configured_value, "12.6 kg"),
            ).assertDoesNotExist()
        input("history-correction-field-number", "bad")
        click("history-correction-save")
        assertEquals(ActivitySnapshotFieldId("number"), controller.state.value.issueFieldId)
        compose.onNodeWithTag("history-correction-field-number").assert(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Error),
        )
        input("history-correction-field-number", "0")
        click("history-correction-field-number-missing")
        assertTrue(
            controller.state.value.draft!!
                .values
                .getValue(ActivitySnapshotFieldId("number"))
                .missing,
        )
        click("history-correction-field-number-missing")
        val missingText = compose.onNodeWithTag("history-correction-field-text-missing")
        missingText.assertDoesNotExist()
        input("history-correction-field-text", "Undo me")
        input("history-correction-field-text", "")
        click("history-correction-field-text-missing")
        assertTrue(
            controller.state.value.draft!!
                .values
                .getValue(ActivitySnapshotFieldId("text"))
                .missing,
        )
        click("history-correction-field-text-missing")
        click("history-correction-option-second")
        compose.onNodeWithTag("history-correction-option-second").assertIsSelected()
        compose.onNodeWithTag("history-correction-option-first").assertIsNotSelected()
        assertEquals(
            "0",
            controller.state.value.draft!!
                .values
                .getValue(ActivitySnapshotFieldId("number"))
                .numberText,
        )
        assertFalse(
            controller.state.value.draft!!
                .values
                .getValue(ActivitySnapshotFieldId("text"))
                .missing,
        )
        val input = compose.onNodeWithTag("history-correction-field-text")
        input.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard.awaitFocus(input)
        compose.runOnIdle { controller.dispatch(ActivityHistoryMutationAction.ProceedOverlap) }
        input.assertIsFocused()
        click("history-correction-cancel")
        assertEquals(
            detail().root.shortComment.orEmpty(),
            controller.state.value.draft
                ?.shortComment,
        )
        compose.onNodeWithTag("history-correction-save").assertDoesNotExist()
        compose.onNodeWithTag("history-delete").revealInViewport().assertIsEnabled()
    }

    @Test
    fun editedBoundariesPreviewActiveTimeWithoutWritingOrLosingPauses() {
        val base = detail()
        val start = requireNotNull(base.root.startedAt)
        val pause =
            ActivityExecutionPause(
                ActivityExecutionPauseId("pause"),
                start.plusSeconds(600),
                start.plusSeconds(900),
                "Rest",
            )
        val source = base.copy(root = base.root.copy(activeDuration = Duration.ofMinutes(55)), pauses = listOf(pause))
        val writes = AtomicInteger()
        val controller = controller(source, correct = { writes.incrementAndGet() })
        show(controller)

        fun duration(minutes: Int) {
            val value = compose.activity.getString(R.string.record_minutes, minutes)
            val metric = compose.activity.getString(R.string.history_active_duration, value)
            val resources = compose.activity.resources
            val full = resources.spokenDuration(Duration.ofMinutes(minutes.toLong()))
            compose
                .onNodeWithText(metric)
                .revealInViewport()
                .assertIsDisplayed()
                .assertContentDescriptionEquals(compose.activity.getString(R.string.history_active_duration, full))
            val wall = resources.durationLabel(Duration.ofMinutes(minutes + 5L))
            val paused = resources.durationLabel(Duration.ofMinutes(5))
            compose
                .onNodeWithText(
                    resources.getString(R.string.history_wall_duration, wall),
                ).revealInViewport()
                .assertIsDisplayed()
            compose
                .onNodeWithText(
                    resources.getString(R.string.history_pause_duration, paused),
                ).revealInViewport()
                .assertIsDisplayed()
            compose.onNodeWithText("Rest", substring = true).revealInViewport().assertIsDisplayed()
        }
        duration(55)
        input("history-correction-started", "2026-01-15 11:05")
        duration(50)
        input("history-correction-completed", "2026-01-15 11:58")
        duration(48)
        click("history-correction-cancel")
        assertEquals(0, writes.get())
        assertEquals(source, (controller.state.value.load as HistoryDetailLoad.Content).value)
    }

    @Test
    fun originalOverlapOffsetsRemainSelectedUntilEachEndpointIsEdited() {
        val original =
            detail().let {
                it.copy(
                    root =
                        it.root.copy(
                            startedAt = Instant.parse("2026-10-25T00:10:00.123Z"),
                            completedAt = Instant.parse("2026-10-25T01:40:00.456Z"),
                            primaryLocalDate = LocalDate.parse("2026-10-25"),
                            activeDuration = Duration.ofMinutes(90).plusMillis(333),
                        ),
                    updatedAt = NOW.minusSeconds(1),
                )
            }
        val controller = controller(original)
        show(controller)
        compose.onNodeWithTag("history-correction-comment").assertExists()
        compose.onNodeWithTag("history-correction-started-offset-0").revealInViewport().assertIsSelected()
        compose.onNodeWithTag("history-correction-completed-offset-1").revealInViewport().assertIsSelected()
        input("history-correction-started", "2026-10-25 02:20:00.123")
        assertNull(
            controller.state.value.draft!!
                .startedOffset,
        )
        assertEquals(
            java.time.ZoneOffset.ofHours(1),
            controller.state.value.draft!!
                .completedOffset,
        )
        click("history-correction-save")
        assertEquals(ActivityHistoryMutationIssue.AMBIGUOUS_LOCAL_TIME, controller.state.value.issue)
        click("history-correction-started-offset-1")
        input("history-correction-completed", "2026-03-29 02:30")
        click("history-correction-save")
        assertEquals(ActivityHistoryMutationIssue.NONEXISTENT_LOCAL_TIME, controller.state.value.issue)
        assertEquals(RecordBoundary.COMPLETED, controller.state.value.issueEndpoint)
        input("history-correction-completed", "2026-12-02 12:00")
        click("history-correction-save")
        assertEquals(ActivityHistoryMutationIssue.FUTURE_COMPLETION, controller.state.value.issue)
        compose
            .onNodeWithTag("history-correction-completed")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        input("history-correction-completed", "2026-10-25 01:00")
        click("history-correction-save")
        assertEquals(ActivityHistoryMutationIssue.REVERSED_INTERVAL, controller.state.value.issue)
        compose
            .onNodeWithTag("history-correction-started")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        val previous = controller.state.value
        compose.onNodeWithTag("history-correction-started").setCalendarValue("2026-02-30 10:00", accepted = false)
        assertSame(previous, controller.state.value)
        assertEquals(0L, controller.state.value.refreshGeneration)
    }

    @Test
    fun combinedAppearanceKeepsCorrectionErrorAndFrozenOriginalOffsetsReachable() {
        val zone = ZoneId.of("America/New_York")
        val before = detail()
        val original =
            before.copy(
                originalZoneId = zone,
                root =
                    before.root.copy(
                        title = "Long recorded activity name from the immutable snapshot",
                        primaryLocalDate = LocalDate.parse("2024-11-03"),
                        startedAt = Instant.parse("2024-11-03T05:30:00Z"),
                        completedAt = Instant.parse("2024-11-03T06:30:00Z"),
                        originalZoneId = zone,
                        originalUtcOffsetMinutes = -240,
                    ),
            )
        val controller = controller(original, correct = { error("Only rejected correction input should reach Save") })
        val session = ActivityHistoryMutationRouteSession(original.root.executionId, controller)
        val appearance = mutableStateOf(PrimaryWorkflowAppearance.EnglishMinimum)
        compose.setContent { appearance.value.Content { ActivityHistoryDetailRoute(session, {}, {}, {}) } }
        compose.onNodeWithTag("history-correction-comment").assertExists()
        compose.onNodeWithTag("history-correction-started-offset-0").revealInViewport().assertIsSelected()
        compose.onNodeWithTag("history-correction-completed-offset-1").revealInViewport().assertIsSelected()
        input("history-correction-started", "2024-03-10 02:30")
        click("history-correction-save")
        val invalid = controller.state.value
        assertEquals(ActivityHistoryMutationIssue.NONEXISTENT_LOCAL_TIME, invalid.issue)
        for (mode in PrimaryWorkflowAppearance.entries) {
            compose.runOnIdle { appearance.value = mode }
            val resources = mode.resourcesContext(compose.activity)
            compose.onNodeWithText(resources.getString(R.string.record_time_zone, zone.id)).assertTextFullyVisible()
            val gap = resources.getString(R.string.manual_history_nonexistent_time)
            compose.onNodeWithTag("history-correction-started").revealInViewport().assert(
                SemanticsMatcher.expectValue(SemanticsProperties.Error, gap),
            )
            compose.onNodeWithText(gap, useUnmergedTree = true).assertTextFullyVisible()
            compose.onNodeWithTag("history-correction-completed-offset-1").revealInViewport().assertIsSelected()
            compose.onNodeWithTag("history-correction-save").revealInViewport().assertIsEnabled()
            compose.onNodeWithTag("history-correction-cancel").revealInViewport().assertIsEnabled()
        }
        compose.runOnIdle { assertSame(invalid, controller.state.value) }
        click("history-correction-cancel")
        assertEquals(
            original.root.startedAt
                ?.atZone(zone)
                ?.toLocalDateTime(),
            java.time.LocalDateTime.parse(
                controller.state.value.draft!!
                    .startedText,
            ),
        )
    }

    @Test
    fun hiddenDisposedAndReplacedRoutesRevokeRetainedNativeInputAndSaveActions() {
        val first = controller()
        val second =
            controller(detail().let { it.copy(root = it.root.copy(executionId = ActivityExecutionId("second"))) })
        val selected = mutableStateOf(first)
        val visible = mutableStateOf(true)
        compose.setContent {
            LifeTracingTheme {
                val current = selected.value
                ActivityHistoryDetailRoute(ActivityHistoryMutationRouteSession(current.executionId, current), {
                }, {}, {}, visible.value, { visible.value })
            }
        }
        compose.onNodeWithTag("history-correction-comment").assertExists()
        input("history-correction-comment", "Edited")
        val edit =
            compose
                .onNodeWithTag(
                    "history-correction-comment",
                ).fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        val save =
            compose
                .onNodeWithTag(
                    "history-correction-save",
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.runOnIdle { visible.value = false }
        compose.onNodeWithTag("history-correction-comment").assertIsNotEnabled()
        compose.runOnIdle {
            edit(AnnotatedString("obsolete"))
            save()
            selected.value = second
            visible.value = true
        }
        compose.onNodeWithTag("history-correction-comment").assertExists()
        val draft = second.state.value.draft
        compose.runOnIdle {
            edit(AnnotatedString("wrong target"))
            save()
        }
        assertSame(draft, second.state.value.draft)
        assertEquals(0L, second.state.value.refreshGeneration)
    }

    @Test
    fun overlapCancelRevokesApprovalAndDuplicateProceedRunsOnlyOneWriter() {
        val writes = AtomicInteger()
        val controller = controller(overlap = true, correct = { writes.incrementAndGet() })
        show(controller)
        compose.onNodeWithTag("history-correction-comment").assertExists()
        input("history-correction-comment", "Edited")
        click("history-correction-save")
        compose.waitUntil(5_000) { controller.state.value.overlapWarning }
        val oldProceed =
            compose
                .onNodeWithTag(
                    "history-overlap-proceed",
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        click("history-overlap-cancel")
        assertEquals(0, writes.get())
        input("history-correction-completed", "2026-01-15 12:30")
        click("history-correction-save")
        compose.waitUntil(5_000) { controller.state.value.overlapWarning }
        compose.runOnIdle { oldProceed() }
        assertEquals(0, writes.get())
        val proceed =
            compose
                .onNodeWithTag(
                    "history-overlap-proceed",
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.runOnIdle {
            proceed()
            proceed()
        }
        compose.waitUntil(5_000) { controller.state.value.refreshGeneration == 1L }
        assertEquals(1, writes.get())
    }

    @Test
    fun committedReadFailureExposesReadOnlyRetryAndPendingBackKeepsTheSession() {
        val writes = AtomicInteger()
        val reads = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val controller =
            controller(read = {
                if (reads.incrementAndGet() ==
                    2
                ) {
                    error("reload")
                } else {
                    detail()
                }
            }, correct = {
                gate.await()
                writes.incrementAndGet()
            })
        var backs = 0
        compose.setContent {
            LifeTracingTheme {
                ActivityHistoryDetailRoute(
                    ActivityHistoryMutationRouteSession(controller.executionId, controller),
                    { backs++ },
                    {},
                    {},
                )
            }
        }
        compose.onNodeWithTag("history-correction-comment").assertExists()
        input("history-correction-comment", "Edited")
        click("history-correction-save")
        compose.waitUntil(5_000) { controller.state.value.isMutating }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(0, backs)
        gate.complete(Unit)
        compose.waitUntil(5_000) { controller.state.value.load is HistoryDetailLoad.Failure }
        val saved = compose.activity.getString(R.string.history_changes_saved)
        compose.onNodeWithText(compose.activity.getString(R.string.history_correction_reload_failure, saved)).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        )
        compose.onNodeWithText(compose.activity.getString(R.string.history_read_failure)).assertDoesNotExist()
        click("history-retry")
        compose.waitUntil(5_000) { controller.state.value.load is HistoryDetailLoad.Content }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).assertDoesNotExist()
        assertEquals(1, writes.get())
        assertEquals(3, reads.get())
        assertEquals(1L, controller.state.value.refreshGeneration)
    }

    @Test
    fun staleDeletedTargetRequiresCanonicalRecoveryAndHasNoCorrectionControls() {
        var stale = false
        val controller =
            controller(read = { if (stale) null else detail() }, correct = {
                stale = true
                throw ConcurrentModificationException()
            })
        show(controller)
        compose.onNodeWithTag("history-correction-comment").assertExists()
        input("history-correction-comment", "Edited")
        click("history-correction-save")
        compose.waitUntil(5_000) { controller.state.value.load is HistoryDetailLoad.Unavailable }
        assertNull(controller.state.value.draft)
        assertEquals(ActivityHistoryMutationIssue.STALE, controller.state.value.issue)
        compose.onNodeWithTag("history-correct").assertDoesNotExist()
        compose.onNodeWithTag("history-correction-save").assertDoesNotExist()
    }

    @Test
    fun localizedScaledNoLiveEditorKeepsNativeTargetsReachableWithoutStartOrWrites() {
        val language = mutableStateOf("en")
        val scale = mutableStateOf(0)
        val controller =
            controller(
                detail().let {
                    it.copy(
                        root =
                            it.root.copy(
                                startedAt = null,
                                activeDuration = null,
                                timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING,
                            ),
                    )
                },
            )
        compose.setContent {
            val configuration =
                Configuration(
                    LocalConfiguration.current,
                ).apply { setLocale(Locale.forLanguageTag(language.value)) }
            val density = LocalDensity.current
            val font = if (scale.value == 0) 1f else 2f
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalContext provides LocalContext.current.createConfigurationContext(configuration),
                LocalDensity provides Density(density.density, font),
            ) {
                LifeTracingAppearance(
                    AppearancePreferences(
                        interfaceScalePercent =
                            if (scale.value ==
                                0
                            ) {
                                90
                            } else {
                                120
                            },
                        textScalePercent = if (scale.value == 0) 90 else 130,
                    ),
                ) {
                    ActivityHistoryDetailRoute(
                        ActivityHistoryMutationRouteSession(controller.executionId, controller),
                        {},
                        {},
                        {},
                    )
                }
            }
        }
        compose.onNodeWithTag("history-correction-comment").assertExists()
        input("history-correction-comment", "Edited")
        keyboard.enter()
        for (locale in listOf("en", "ru")) {
            for (size in 0..1) {
                compose.runOnIdle {
                    language.value = locale
                    scale.value = size
                }
                compose.onNodeWithTag("history-correction-started").assertDoesNotExist()
                for (tag in listOf(
                    "history-correction-completed",
                    "history-correction-comment",
                    "history-correction-field-number",
                    "history-correction-option-second",
                    "history-correction-save",
                    "history-correction-cancel",
                )) {
                    val target = compose.onNodeWithTag(tag).revealInViewport().assertIsDisplayed()
                    val bounds = target.fetchSemanticsNode().touchBoundsInRoot
                    assertTrue("$locale size=$size $tag $bounds", bounds.height >= 48 * compose.density.density - 1)
                    target.performSemanticsAction(SemanticsActions.RequestFocus)
                    keyboard.awaitFocus(target)
                }
            }
        }
        assertEquals(0L, controller.state.value.refreshGeneration)
    }

    @Test
    fun resumedRouteReenablesControlsAndRevokesCallbacksCapturedBeforePause() {
        class RouteOwner : androidx.lifecycle.LifecycleOwner {
            val registry = androidx.lifecycle.LifecycleRegistry(this)
            override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
        }
        val owner =
            compose.runOnIdle {
                RouteOwner().also {
                    it.registry.currentState =
                        androidx.lifecycle.Lifecycle.State.RESUMED
                }
            }
        val writes = AtomicInteger()
        val controller = controller(correct = { writes.incrementAndGet() })
        val session = ActivityHistoryMutationRouteSession(controller.executionId, controller)
        compose.setContent {
            CompositionLocalProvider(androidx.lifecycle.compose.LocalLifecycleOwner provides owner) {
                LifeTracingTheme { ActivityHistoryDetailRoute(session, {}, {}, {}) }
            }
        }
        compose.onNodeWithTag("history-correction-comment").assertExists()
        input("history-correction-comment", "Edited")
        val save =
            compose
                .onNodeWithTag(
                    "history-correction-save",
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.runOnIdle {
            owner.registry.currentState = androidx.lifecycle.Lifecycle.State.STARTED
            save()
        }
        compose.onNodeWithTag("history-correction-save").assertIsNotEnabled()
        compose.runOnIdle { owner.registry.currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        compose.runOnIdle { save() }
        assertEquals(0, writes.get())
        click("history-correction-save")
        compose.waitUntil(5_000) { controller.state.value.refreshGeneration == 1L }
        assertEquals(1, writes.get())
    }

    @Test
    fun restoringMissingCategoryRequiresAnOwnedChoiceAndAssociatesItsNativeError() {
        val initial =
            detail().let { detail ->
                detail.copy(
                    fields =
                        detail.fields.map {
                            if (it.type ==
                                CustomFieldType.CATEGORY
                            ) {
                                it.copy(actualValue = ActivityHistoryActualValue.Missing)
                            } else {
                                it
                            }
                        },
                )
            }
        val writes = mutableListOf<ActivityHistoryCorrection>()
        val controller = controller(initial, correct = { writes += it })
        show(controller)
        compose.onNodeWithTag("history-correction-comment").assertExists()
        compose.onNodeWithTag("history-correction-option-first").revealInViewport().assertExists()
        compose.onNodeWithTag("history-correction-field-category-missing").assertDoesNotExist()
        // Exercise a legacy request to restore a category with no retained option. The UI no longer offers it.
        compose.runOnIdle {
            controller.dispatch(ActivityHistoryMutationAction.SetMissing(ActivitySnapshotFieldId("category"), false))
        }
        click("history-correction-save")
        assertEquals(ActivityHistoryMutationIssue.INVALID_CATEGORY, controller.state.value.issue)
        assertEquals(ActivitySnapshotFieldId("category"), controller.state.value.issueFieldId)
        val message = compose.activity.getString(R.string.manual_history_invalid_category)
        compose.onNodeWithText(message, useUnmergedTree = true).assertIsDisplayed()
        compose
            .onNodeWithTag(
                "history-correction-field-category-group",
            ).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        assertTrue(writes.isEmpty())
        click("history-correction-option-second")
        compose.onNodeWithTag("history-correction-option-second").assertIsSelected()
        click("history-correction-save")
        compose.waitUntil(5_000) { controller.state.value.refreshGeneration == 1L }
        val actual =
            writes
                .single()
                .values
                .filterIsInstance<com.alexandr5476.lifetracing.domain.CategoryExecutionValue>()
                .single()
        assertEquals(ActivitySnapshotFieldId("category"), actual.snapshotFieldId)
        assertEquals(ActivitySnapshotCategoryOptionId("second"), actual.optionId)
    }

    @Test
    fun pendingSessionFirstCompositionRestoresNativeBackFocusAfterCanonicalReload() {
        val release = CompletableDeferred<Unit>()
        val writes = AtomicInteger()
        val controller =
            controller(correct = {
                release.await()
                writes.incrementAndGet()
            })
        compose.waitUntil(5_000) { controller.state.value.load is HistoryDetailLoad.Content }
        val showRoute = mutableStateOf(false)
        val session = ActivityHistoryMutationRouteSession(controller.executionId, controller)
        compose.setContent {
            LifeTracingTheme {
                if (showRoute.value) {
                    ActivityHistoryDetailRoute(session, {}, {}, {})
                } else {
                    LifeTracingSecondaryButton(onClick = {}) { Text("Keyboard setup") }
                }
            }
        }
        // Admit keyboard mode before the route first appears with every action disabled.
        keyboard.enter()
        compose.runOnIdle {
            controller.dispatch(ActivityHistoryMutationAction.BeginCorrection)
            controller.dispatch(ActivityHistoryMutationAction.Save)
            showRoute.value = true
        }
        assertTrue(controller.state.value.isMutating)
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue(controller.state.value.isMutating)
        release.complete(Unit)
        compose.waitUntil(5_000) {
            controller.state.value.refreshGeneration == 1L && controller.state.value.load is HistoryDetailLoad.Content
        }
        keyboard.awaitFocus(compose.onNodeWithTag("history-heading"))
        compose.onNodeWithTag("history-correction-started").assertExists()
        assertEquals(1, writes.get())
    }

    private fun controller(
        initial: ActivityHistoryDetail = detail(),
        read: suspend () -> ActivityHistoryDetail? = { initial },
        overlap: Boolean = false,
        correct: suspend (ActivityHistoryCorrection) -> Unit = {},
    ) = ActivityHistoryMutationController(scope, initial.root.executionId, {
        read()
    }, { _, proposal, _ ->
        correct(
            proposal,
        )
    }, { _, _, _ -> error("No deletion") }, { NOW }, { _, _, _ -> overlap }).also {
        controllers +=
            it
    }

    private fun show(controller: ActivityHistoryMutationController) {
        val session = ActivityHistoryMutationRouteSession(controller.executionId, controller)
        compose.setContent { LifeTracingTheme { ActivityHistoryDetailRoute(session, {}, {}, {}) } }
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).revealInViewport().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun input(
        tag: String,
        value: String,
    ) {
        compose.onNodeWithTag(tag).revealInViewport().performSemanticsAction(SemanticsActions.SetText) {
            assertTrue(it(AnnotatedString(value)))
        }
        compose.waitForIdle()
    }

    private fun detail(): ActivityHistoryDetail {
        val zone = ZoneId.of("Europe/Berlin")
        val first = ActivitySnapshotCategoryOptionId("first")
        val second = ActivitySnapshotCategoryOptionId("second")
        return ActivityHistoryDetail(
            CompletedActivityHistoryRoot(
                ActivityExecutionId("exact"),
                ActivitySnapshotId("frozen"),
                LocalDate.parse("2026-01-15"),
                Instant.parse("2026-01-15T11:00:00Z"),
                Instant.parse("2026-01-15T10:00:00Z"),
                Duration.ofHours(1),
                null,
                "Duplicate",
                "Original",
                TimeTrackingMode.STOPWATCH,
                null,
                zone,
                null,
            ),
            Instant.parse("2026-01-16T00:00:00Z"),
            zone,
            ActivityTemplateSettings(),
            listOf(
                ActivityHistoryField(
                    ActivitySnapshotFieldId("number"),
                    "Duplicate",
                    CustomFieldType.NUMBER,
                    "kg",
                    1,
                    false,
                    ActivityHistoryConfiguredValue.Number(12555),
                    ActivityHistoryActualValue.Number(0),
                    emptyList(),
                ),
                ActivityHistoryField(
                    ActivitySnapshotFieldId("category"),
                    "Duplicate",
                    CustomFieldType.CATEGORY,
                    null,
                    null,
                    false,
                    ActivityHistoryConfiguredValue.Category(first),
                    ActivityHistoryActualValue.Category(first, "Same"),
                    listOf(ActivityHistoryCategoryOption(first, "Same"), ActivityHistoryCategoryOption(second, "Same")),
                ),
                ActivityHistoryField(
                    ActivitySnapshotFieldId("text"),
                    "Duplicate",
                    CustomFieldType.TEXT,
                    null,
                    null,
                    false,
                    ActivityHistoryConfiguredValue.Text("Configured"),
                    ActivityHistoryActualValue.Missing,
                    emptyList(),
                ),
            ),
        )
    }

    private companion object {
        val NOW = Instant.parse("2026-12-01T00:00:00Z")
    }
}
