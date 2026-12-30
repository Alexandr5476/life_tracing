@file:Suppress("LongMethod", "MagicNumber", "TooManyFunctions")

package com.alexandr5476.lifetracing

import android.Manifest
import android.os.Build
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBack
import com.alexandr5476.lifetracing.daily.DailyAction
import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceState
import com.alexandr5476.lifetracing.domain.ActiveSequenceStateResolver
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivityCompletionReason
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoricalSnapshotPolicy
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryQuery
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.HistoryDateRange
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanSchedule
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrection
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateSettings
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.StatisticsCategoryOptionId
import com.alexandr5476.lifetracing.domain.StatisticsFieldDetail
import com.alexandr5476.lifetracing.domain.StatisticsFieldId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimelineSpan
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.cursor
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import com.alexandr5476.lifetracing.history.ActivityHistoryMutationController
import com.alexandr5476.lifetracing.history.ActivityHistoryMutationIssue
import com.alexandr5476.lifetracing.history.HistoryDetailLoad
import com.alexandr5476.lifetracing.history.HistoryRootsLoad
import com.alexandr5476.lifetracing.history.ManualActivityEntryAction
import com.alexandr5476.lifetracing.history.ManualActivityEntryController
import com.alexandr5476.lifetracing.history.ManualEntryCommand
import com.alexandr5476.lifetracing.history.ManualEntryIssue
import com.alexandr5476.lifetracing.history.ManualEntryLoad
import com.alexandr5476.lifetracing.history.SequenceHistoryMutationController
import com.alexandr5476.lifetracing.history.SequenceHistoryMutationIssue
import com.alexandr5476.lifetracing.launcher.LauncherCommandState
import com.alexandr5476.lifetracing.launcher.LauncherCommit
import com.alexandr5476.lifetracing.launcher.LauncherLoad
import com.alexandr5476.lifetracing.launcher.PreflightHandle
import com.alexandr5476.lifetracing.launcher.PreflightScheduler
import com.alexandr5476.lifetracing.launcher.StartActivityController
import com.alexandr5476.lifetracing.plan.PlanExecutionCommandState
import com.alexandr5476.lifetracing.plan.PlanExecutionController
import com.alexandr5476.lifetracing.plan.PlanExecutionOrigin
import com.alexandr5476.lifetracing.runtime.ManifestRuntimeEnvironment
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationAction
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationController
import com.alexandr5476.lifetracing.runtime.RuntimeIsolationApplication
import com.alexandr5476.lifetracing.runtime.TimerOfferFixture
import com.alexandr5476.lifetracing.runtime.TimerOpportunityStatus
import com.alexandr5476.lifetracing.settings.CapabilitySection
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.PrimaryWorkflowAppearance
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferencesRepository
import com.alexandr5476.lifetracing.ui.appearance.ThemeMode
import com.alexandr5476.lifetracing.ui.assertTextFullyVisible
import com.alexandr5476.lifetracing.ui.nativeFailureReport
import com.alexandr5476.lifetracing.ui.onLazyNode
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.showHistoryDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

/** Real NavDisplay, route owners, controllers, mutation gate and physical production repositories. */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class PrimaryExecutionJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val keyboard = KeyboardInputFixture(compose)

    @Test
    fun nativeActionRefreshBeforeDispatchReacquiresWithoutReplayingDispatchedFailure() =
        journey { f ->
            f.launch()
            val present = mutableStateOf(true)
            var clicks = 0
            var failCommand = false
            compose.runOnUiThread {
                f.host().setContent {
                    if (present.value) {
                        Button(onClick = {
                            clicks++
                            if (failCommand) {
                                present.value = false
                                throw AssertionError("Dispatched native failure")
                            }
                        }) { Text("Current native action") }
                    }
                }
            }
            val matcher = hasText("Current native action") and hasClickAction()
            assertFalse(
                tryInvokeCurrent(matcher) {
                    // Deterministically replace content between reachability and OnClick lookup.
                    compose.runOnIdle { present.value = false }
                },
            )
            assertEquals(0, clicks)
            compose.runOnIdle { present.value = true }
            assertTrue(tryInvokeCurrent(matcher))
            assertEquals(1, clicks)
            val acquisitionFailure =
                assertThrows(AssertionError::class.java) {
                    tryInvokeCurrent(matcher) { throw AssertionError("Still-current native failure") }
                }
            assertEquals("Still-current native failure", acquisitionFailure.message)
            assertEquals(1, clicks)
            compose.runOnIdle { failCommand = true }
            val failure = assertThrows(AssertionError::class.java) { tryInvokeCurrent(matcher) }
            assertEquals("Dispatched native failure", failure.message)
            assertEquals(2, clicks)
        }

    @Test
    fun historyTextEditTransfersRecoveryFocusBeforeScrollingAndDispatching() =
        journey { f ->
            f.launch()
            val value = mutableStateOf("bad")
            var inputFocused = false
            var focusedWhenEdited = false
            var saves = 0
            compose.runOnUiThread {
                f.host().setContent {
                    Column(Modifier.height(220.dp).verticalScroll(rememberScrollState())) {
                        OutlinedTextField(
                            value.value,
                            { value.value = it },
                            modifier =
                                Modifier
                                    .testTag("history-fixture-input")
                                    .onFocusChanged { inputFocused = it.isFocused }
                                    .semantics {
                                        // Like the history forms, semantic text dispatch only edits the draft.
                                        setText {
                                            focusedWhenEdited = inputFocused
                                            value.value = it.text
                                            true
                                        }
                                    },
                        )
                        Spacer(Modifier.height(440.dp))
                        Button(onClick = { saves++ }, modifier = Modifier.testTag("history-fixture-save")) {
                            Text("Save")
                        }
                    }
                }
            }
            val recovery = reachable(compose.onNodeWithTag("history-fixture-save"))
            recovery.performSemanticsAction(SemanticsActions.RequestFocus)
            keyboard.awaitFocus(recovery)

            inputHistoryText("history-fixture-input", "0")

            assertTrue("The input must own focus when its edit is dispatched", focusedWhenEdited)
            compose.onNodeWithTag("history-fixture-input").assertIsFocused().assertIsDisplayed()
            assertEquals("0", value.value)
            assertEquals(0, saves)
        }

    @Test
    fun historyNativeActionTransfersFocusBeforeScrollingAndDispatching() =
        journey { f ->
            f.launch()
            var optionFocused = false
            var saveFocused = false
            var selections = 0
            var saves = 0
            compose.runOnUiThread {
                f.host().setContent {
                    Column(Modifier.height(220.dp).verticalScroll(rememberScrollState())) {
                        Button(
                            onClick = {
                                assertTrue("The option must own focus when selected", optionFocused)
                                selections++
                            },
                            modifier =
                                Modifier
                                    .testTag("history-fixture-option")
                                    .onFocusChanged { optionFocused = it.isFocused },
                        ) { Text("Category option") }
                        Spacer(Modifier.height(440.dp))
                        Button(
                            onClick = {
                                assertTrue("Save must own focus when invoked", saveFocused)
                                saves++
                            },
                            modifier =
                                Modifier
                                    .testTag("history-fixture-save")
                                    .onFocusChanged { saveFocused = it.isFocused },
                        ) { Text("Save") }
                    }
                }
            }
            val recovery = reachable(compose.onNodeWithTag("history-fixture-save"))
            recovery.performSemanticsAction(SemanticsActions.RequestFocus)
            keyboard.awaitFocus(recovery)

            assertTrue(tryInvokeCurrent(hasTestTag("history-fixture-option"), focusBeforeScroll = true))
            compose.onNodeWithTag("history-fixture-option").assertIsFocused().assertIsDisplayed()
            assertEquals(1, selections)
            assertEquals(0, saves)

            assertTrue(tryInvokeCurrent(hasTestTag("history-fixture-save"), focusBeforeScroll = true))
            compose.onNodeWithTag("history-fixture-save").assertIsFocused().assertIsDisplayed()
            assertEquals(1, selections)
            assertEquals(1, saves)
        }

    private fun tryInvokeCurrent(
        matcher: SemanticsMatcher,
        focusBeforeScroll: Boolean = false,
        beforeDispatch: () -> Unit = {},
    ): Boolean {
        val candidates = compose.onAllNodes(matcher).fetchSemanticsNodes()
        if (candidates.isEmpty()) return false
        val candidate = candidates.single()
        var dispatched = false
        try {
            val target = compose.onNode(matcher)
            // Historical form choices need the same focus transfer as text edits before scrolling.
            // Keep semantic Save dispatch unfocused so its production recovery is still observed.
            if (focusBeforeScroll) {
                target.performSemanticsAction(SemanticsActions.RequestFocus)
                keyboard.awaitFocus(target)
            }
            val node = reachable(target)
            beforeDispatch()
            node.performSemanticsAction(SemanticsActions.OnClick) { click ->
                dispatched = true
                assertTrue("Native OnClick rejected the action", click())
            }
            return true
        } catch (failure: AssertionError) {
            // Refresh may replace content between the synchronized test API calls. Only retry
            // acquisition of a removed node; a dispatched command (even a failure) is never replayed.
            if (dispatched || compose.onAllNodes(matcher).fetchSemanticsNodes().any { it.id == candidate.id }) {
                throw failure
            }
            return false
        }
    }

    private fun inputHistoryText(
        tag: String,
        text: String,
    ) {
        val input = compose.onNodeWithTag(tag)
        // Recovery focus is asserted by each journey before editing resumes. Transfer ownership
        // before scrolling so the old focused Save cannot relocate the viewport away from this input.
        input.performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard.awaitFocus(input)
        reachable(input).assertIsFocused().performSemanticsAction(SemanticsActions.SetText) {
            assertTrue(it(AnnotatedString(text)))
        }
        compose.waitForIdle()
    }

    // Fixed Material dialog actions have no scroll ancestor; their bodies do.
    private fun reachable(node: SemanticsNodeInteraction): SemanticsNodeInteraction {
        val parent = node.fetchSemanticsNode().parent
        if (generateSequence(parent) { it.parent }.any { it.config.contains(SemanticsActions.ScrollBy) }) {
            node.revealInViewport()
        }
        return node.assertIsDisplayed()
    }

    @Test
    fun dailyHeadingAndLauncherStayBelowTheSystemStatusBar() =
        journey { f ->
            f.launch()

            fun assertSafeTop(matcher: SemanticsMatcher) {
                val node = compose.onNode(matcher).fetchSemanticsNode()
                val view = f.host().window.decorView
                val insets =
                    requireNotNull(
                        androidx.core.view.ViewCompat
                            .getRootWindowInsets(view),
                    )
                val top =
                    insets
                        .getInsets(
                            androidx.core.view.WindowInsetsCompat.Type
                                .statusBars(),
                        ).top
                assertTrue(
                    "Heading at ${node.boundsInWindow.top}, status bar ends at $top",
                    node.boundsInWindow.top >= top,
                )
            }
            assertSafeTop(hasContentDescription(f.text(R.string.daily_previous_day)))
            f.invoke(R.string.daily_start_activity)
            assertSafeTop(hasTestTag("launcher-search"))
        }

    @Test
    fun createFromLauncherStartsAndSavesTheNewActivity() =
        journey { f ->
            val name = "Launcher-created activity"
            f.launch()
            f.invoke(R.string.daily_start_activity)
            compose.onNodeWithTag("launcher-create-template").performClick()
            val nameField = hasText(f.text(R.string.activity_editor_name)) and hasSetTextAction()
            compose.onNode(nameField).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(name)) }
            f.invoke(R.string.launcher_one_off_start)
            f.awaitDailyRuntime()
            val runtime = f.store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(name, runtime.snapshot.name)
            assertNotNull(runtime.snapshot.sourceTemplateId)
        }

    @Test
    fun launcherCanStartAnUnsavedSequenceWithOneReusableStep() =
        journey { f ->
            f.launch()
            f.invoke(R.string.daily_start_activity)
            compose.onNodeWithTag("launcher-create-sequence").performClick()
            compose
                .onNodeWithTag("sequence-editor-name")
                .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("One-time routine")) }
            f.invoke(R.string.creation_save_to_library)
            compose.onLazyNode(hasText(f.text(R.string.sequence_editor_add_step)) and hasClickAction()).performClick()
            val stepName =
                hasText(f.text(R.string.sequence_editor_name)) and hasSetTextAction() and
                    hasAnyAncestor(
                        androidx.compose.ui.test
                            .isDialog(),
                    )
            compose
                .onNode(
                    stepName,
                ).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("Reusable warmup")) }
            compose.onNodeWithTag("step-editor-done").performClick()
            compose.onLazyNode(hasTestTag("sequence-editor-save")).performClick()
            f.awaitDailyRuntime()
            val runtime = f.store.live.getActiveRuntime() as ActiveSequenceRuntime
            assertNull(runtime.snapshot.sourceTemplateId)
            assertNull(runtime.execution.statisticsSeriesId)
            assertEquals("One-time routine", runtime.snapshot.name)
            assertTrue(
                f.store.library
                    .search("One-time routine")
                    .isEmpty(),
            )
            assertEquals(
                "Reusable warmup",
                f.store.library
                    .search("Reusable warmup")
                    .single()
                    .name,
            )
        }

    @Test
    fun dailyLauncherActivityPauseResumeFinishHistoryAndBackPreserveFrozenIdentityAfterReopen() =
        journey { f ->
            val template = f.activityTemplate()
            f.store.library.pin(LibraryTemplateId.Activity(template.id))
            f.launch()
            f.selectPinned(template.name)
            f.awaitDailyRuntime()
            val original = f.store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(template.id, original.snapshot.sourceTemplateId)
            assertEquals(template.revision, original.snapshot.sourceRevision)
            f.dailyLanding()

            f.invoke(R.string.daily_pause)
            f.await {
                f.store.live
                    .getActiveSession()
                    ?.state == ActiveSessionState.PAUSED
            }
            assertEquals(
                original.execution.id,
                f.store.live
                    .getActiveSession()!!
                    .activityExecutionId,
            )
            compose.onNodeWithTag("primary-tab-library").performClick()
            f.systemBack()
            f.dailyLanding()
            assertEquals(original.snapshot.id, (f.store.live.getActiveRuntime() as ActiveActivityRuntime).snapshot.id)
            f.invoke(R.string.daily_resume)
            f.await {
                f.store.live
                    .getActiveSession()
                    ?.state == ActiveSessionState.RUNNING
            }
            f.invoke(R.string.daily_finish)
            f.awaitDailyTerminal()
            f.noRuntimeActions()
            f.dailyLanding()
            f.openHistoryFact(template.name)
            f.await { compose.onAllNodes(hasText(template.name)).fetchSemanticsNodes().isNotEmpty() }
            f.systemBack()
            f.dailyLanding()
            f.noRuntimeActions()
            val saved = f.store.activity(original.execution.id)
            assertEquals(original.snapshot.id, saved.snapshotId)
            assertEquals(1, saved.pauses.size)
            f.reopen {
                assertNull(live.getActiveRuntime())
                assertEquals(saved, activity(saved.id))
                assertEquals(saved.id, history.getActivityDetail(saved.id)!!.root.executionId)
                assertEquals(listOf(saved.id.value), f.roots(this).map { it.cursor().executionId })
                assertEquals(
                    1L,
                    statistics.activitySeries(template.statisticsSeriesId, StatisticsPeriod.AllTime).executionCount,
                )
                assertEquals(1L to 0L, executionCounts())
            }
        }

    @Test
    fun launcherSequencePausedWaitingBackReentryAndNormalCompletionKeepOccurrencesAfterReopen() =
        journey { f ->
            val template = f.sequenceTemplate()
            f.store.library.pin(LibraryTemplateId.Sequence(template.id))
            f.launch()
            f.applyAppearance(PrimaryWorkflowAppearance.RussianMaximum)

            fun awaitExpanded(expectedState: ActiveSequenceState) {
                f.await {
                    val sessions = f.host().expandedLiveSequenceRouteSessions
                    val state =
                        sessions.activeSession
                            ?.controller
                            ?.state
                            ?.value
                    state != null && !state.commandInFlight && state.confirmedSequence?.state == expectedState
                }
            }

            fun expandedAction(
                id: Int,
                expectedState: ActiveSequenceState,
            ) {
                awaitExpanded(expectedState)
                compose.onLazyNode(hasText(f.text(id)) and hasClickAction()).assertIsDisplayed()
                f.invoke(id)
            }

            f.selectPinned(template.name)
            f.awaitDailyRuntime()
            val original = f.store.live.getActiveRuntime() as ActiveSequenceRuntime
            val current = requireNotNull(original.currentChild)
            val currentName = original.activitySnapshots.getValue(current.snapshotId).name
            val identity = f.text(R.string.daily_current_occurrence, 1, currentName)
            compose.onNodeWithContentDescription(identity).assertTextFullyVisible()
            f.expand()
            awaitExpanded(ActiveSequenceState.RUNNING_CURRENT)
            val stopwatch = f.text(R.string.daily_stopwatch_elapsed, "").trim()
            val timing =
                compose
                    .onLazyNode(
                        hasContentDescription(stopwatch, substring = true),
                        useUnmergedTree = true,
                    ).assertTextFullyVisible()
            val renderedTiming = timing.layoutInput.text
            assertTrue(renderedTiming.any(Char::isDigit))
            expandedAction(R.string.daily_pause, ActiveSequenceState.RUNNING_CURRENT)
            f.await {
                (f.store.live.getActiveRuntime() as? ActiveSequenceRuntime)?.let(
                    ActiveSequenceStateResolver::resolve,
                ) ==
                    ActiveSequenceState.PAUSED_CURRENT
            }
            f.systemBack()
            f.dailyLanding()
            assertEquals(
                original.execution.id,
                f.store.live
                    .getActiveSession()!!
                    .sequenceExecutionId,
            )
            f.expand()
            expandedAction(R.string.daily_resume, ActiveSequenceState.PAUSED_CURRENT)
            expandedAction(R.string.daily_complete_step, ActiveSequenceState.RUNNING_CURRENT)
            f.await {
                (f.store.live.getActiveRuntime() as? ActiveSequenceRuntime)?.let(
                    ActiveSequenceStateResolver::resolve,
                ) ==
                    ActiveSequenceState.WAITING_NEXT
            }
            val waiting = f.store.live.getActiveRuntime() as ActiveSequenceRuntime
            assertNull(waiting.execution.currentOccurrenceId)
            f.systemBack()
            f.dailyLanding()
            f.expand()
            expandedAction(R.string.daily_start_next, ActiveSequenceState.WAITING_NEXT)
            f.await {
                (f.store.live.getActiveRuntime() as? ActiveSequenceRuntime)?.let(
                    ActiveSequenceStateResolver::resolve,
                ) ==
                    ActiveSequenceState.RUNNING_CURRENT
            }
            val second = f.store.live.getActiveRuntime() as ActiveSequenceRuntime
            assertEquals(original.execution.id, second.execution.id)
            assertEquals(original.execution.snapshotId, second.execution.snapshotId)
            assertEquals(original.execution.occurrences.map { it.id }, second.execution.occurrences.map { it.id })
            expandedAction(R.string.daily_complete_step, ActiveSequenceState.RUNNING_CURRENT)
            f.awaitDailyTerminal()
            val completed = f.store.sequence(original.execution.id)
            assertEquals(SequenceExecutionStatus.COMPLETED, completed.status)
            val children = f.store.children(completed.id)
            assertEquals(2, children.size)
            for (child in children) {
                val occurrence = completed.occurrences.single { it.id == child.sequenceOccurrenceId }
                assertEquals(occurrence.activitySnapshotId, child.snapshotId)
                assertTrue(occurrence.sourceSequenceSnapshotNodeId != null)
            }
            f.openHistoryFact(template.name)
            f.systemBack()
            f.noRuntimeActions()
            f.reopen {
                assertEquals(completed, sequence(completed.id))
                assertNull(live.getActiveSession())
                assertEquals(completed.id, history.getSequenceDetail(completed.id)!!.root.executionId)
                assertEquals(2L to 1L, executionCounts())
                assertEquals(
                    1L,
                    statistics.sequenceSeries(template.statisticsSeriesId, StatisticsPeriod.AllTime).executionCount,
                )
                assertEquals(children, children(completed.id))
            }
        }

    @Test
    fun dailyPlanLiveActivityUsesNativePlanActionAndReturnsWithoutSecondStart() =
        journey { f ->
            val source = f.activityTemplate()
            val plan = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val expectedIdentity =
                f.store.planReads
                    .getFocusedAction(plan.id)
                    .identity
            f.launch()
            f.openPlan(source.name, noLive = false, origin = PlanExecutionOrigin.DAILY)
            assertEquals(
                expectedIdentity,
                f
                    .host()
                    .planExecutionRouteSessions.activeSession!!
                    .expectedIdentity,
            )
            f.invoke(R.string.plan_start_action)
            f.awaitDailyRuntime()
            val active = f.store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(plan.id, active.execution.planEntryId)
            assertEquals(plan.activitySnapshotId, active.snapshot.id)
            assertEquals(
                PlanEntryStatus.PLANNED,
                f.store.plans
                    .getPlan(plan.id)!!
                    .status,
            )
            assertTrue(
                f.store.planReads
                    .getFocusedAction(plan.id)
                    .engaged,
            )
            f.planAction(source.name, false).assertDoesNotExist()
            val engaged = f.store.durableFacts()
            f.recreate()
            f.dailyLanding()
            assertEquals(engaged, f.store.durableFacts())
            f.invoke(R.string.daily_finish)
            f.awaitDailyTerminal()
            f.reopen {
                val savedPlan = plans.getPlan(plan.id)!!
                assertEquals(PlanEntryStatus.FULFILLED, savedPlan.status)
                assertEquals(active.execution.id, savedPlan.fulfilledActivityExecutionId)
                assertEquals(plan.activitySnapshotId, activity(active.execution.id).snapshotId)
                assertEquals(active.execution.id, history.getActivityDetail(active.execution.id)!!.root.executionId)
                assertNull(live.getActiveSession())
                assertEquals(1L to 0L, executionCounts())
            }
        }

    @Test
    fun planOriginSequenceEndEarlyFulfillsTheSameFrozenPlanAndExecutionAfterReopen() =
        journey { f ->
            val source = f.sequenceTemplate()
            val plan = f.store.plans.createSequencePlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val expectedIdentity =
                f.store.planReads
                    .getFocusedAction(plan.id)
                    .identity
            val runtimeSource =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft("Journey runtime addition", null, TimeTrackingMode.STOPWATCH, null),
                    createdAt = f.seedTime,
                )
            f.launch()
            f.openPlan(source.name, noLive = false, origin = PlanExecutionOrigin.PLAN)
            assertEquals(
                expectedIdentity,
                f
                    .host()
                    .planExecutionRouteSessions.activeSession!!
                    .expectedIdentity,
            )
            f.invoke(R.string.plan_start_action)
            f.awaitDailyRuntime()
            val active = f.store.live.getActiveRuntime() as ActiveSequenceRuntime
            assertEquals(plan.id, active.execution.planEntryId)
            assertEquals(plan.sequenceSnapshotId, active.execution.snapshotId)
            assertTrue(
                f.store.planReads
                    .getFocusedAction(plan.id)
                    .engaged,
            )
            f.expand()
            f.invoke(R.string.daily_complete_step)
            f.await {
                (f.store.live.getActiveRuntime() as? ActiveSequenceRuntime)?.let(
                    ActiveSequenceStateResolver::resolve,
                ) ==
                    ActiveSequenceState.WAITING_NEXT
            }
            f.openSequenceActions()
            f.invoke(R.string.expanded_sequence_runtime_add)
            f.invoke(R.string.expanded_sequence_start_now)
            f.await {
                f
                    .host()
                    .expandedLiveSequenceRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.catalog !=
                    null
            }
            compose
                .onNode(hasContentDescription(runtimeSource.name, substring = true) and hasClickAction())
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.OnClick)
            f.await {
                (f.store.live.getActiveRuntime() as? ActiveSequenceRuntime)?.execution?.occurrences?.any {
                    it.isRuntimeAdded
                } ==
                    true
            }
            val afterAdd = f.store.live.getActiveRuntime() as ActiveSequenceRuntime
            val added = afterAdd.execution.occurrences.single { it.isRuntimeAdded }
            val addedSnapshot = afterAdd.activitySnapshots.getValue(added.activitySnapshotId)
            assertEquals(runtimeSource.id, addedSnapshot.sourceTemplateId)
            assertEquals(runtimeSource.revision, addedSnapshot.sourceRevision)
            assertEquals(added.id, afterAdd.currentChild!!.sequenceOccurrenceId)
            assertEquals(added.activitySnapshotId, afterAdd.currentChild!!.snapshotId)
            assertEquals(active.execution.snapshotId, afterAdd.execution.snapshotId)
            assertNull(added.sourceSequenceSnapshotNodeId)
            assertNull(added.repeatSourceSnapshotNodeId)
            assertNull(added.repeatIteration)
            f.openSequenceActions()
            f.invoke(R.string.expanded_sequence_end_early)
            f.invoke(R.string.expanded_sequence_cancel)
            assertEquals(
                active.execution.id,
                f.store.live
                    .getActiveSession()!!
                    .sequenceExecutionId,
            )
            f.openSequenceActions()
            f.invoke(R.string.expanded_sequence_end_early)
            f.invoke(R.string.expanded_sequence_confirm)
            f.awaitDailyTerminal()
            val saved = f.store.sequence(active.execution.id)
            assertEquals(SequenceExecutionStatus.ENDED_EARLY, saved.status)
            f.invoke(R.string.daily_plan)
            f.planAction(source.name, false).assertDoesNotExist()
            f.invoke(R.string.plan_back)
            f.openHistoryFact(source.name)
            f.systemBack()
            f.reopen {
                val savedPlan = plans.getPlan(plan.id)!!
                assertEquals(PlanEntryStatus.FULFILLED, savedPlan.status)
                assertEquals(saved.id, savedPlan.fulfilledSequenceExecutionId)
                assertEquals(saved, sequence(saved.id))
                assertEquals(2, children(saved.id).size)
                val child = children(saved.id).single { it.sequenceOccurrenceId == added.id }
                assertEquals(addedSnapshot.id, child.snapshotId)
                assertEquals(afterAdd.currentChild!!.id, child.id)
                val reopenedOccurrence = sequence(saved.id).occurrences.single { it.id == added.id }
                assertEquals(added.activitySnapshotId, reopenedOccurrence.activitySnapshotId)
                assertEquals(added.sourceSequenceSnapshotNodeId, reopenedOccurrence.sourceSequenceSnapshotNodeId)
                assertEquals(added.repeatSourceSnapshotNodeId, reopenedOccurrence.repeatSourceSnapshotNodeId)
                assertEquals(added.repeatIteration, reopenedOccurrence.repeatIteration)
                assertEquals(saved.id, history.getSequenceDetail(saved.id)!!.root.executionId)
                assertNull(live.getActiveSession())
                assertEquals(2L to 1L, executionCounts())
            }
        }

    @Test
    fun dailyNoLivePlanZeroReturnsToDailyAndRetainsFrozenFieldAfterReopen() = noLivePlan(PlanExecutionOrigin.DAILY)

    @Test
    fun planNoLivePlanZeroReturnsToPlanAndRetainsFrozenFieldAfterReopen() = noLivePlan(PlanExecutionOrigin.PLAN)

    private fun noLivePlan(origin: PlanExecutionOrigin) =
        journey { f ->
            val source =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Journey no-live",
                        null,
                        TimeTrackingMode.NO_LIVE_TRACKING,
                        null,
                        fields =
                            listOf(
                                ActivityFieldDraft(
                                    DraftIdentity.New("amount"),
                                    0,
                                    "Journey amount",
                                    CustomFieldType.NUMBER,
                                    displayPrecision = 0,
                                    defaultNumberScaled = 7_000,
                                    isMainValue = true,
                                ),
                            ),
                    ),
                    createdAt = f.seedTime,
                )
            val plan = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val expectedIdentity =
                f.store.planReads
                    .getFocusedAction(plan.id)
                    .identity
            val frozen =
                (
                    f.store.planReads
                        .getFocusedAction(plan.id)
                        .snapshot as
                        com.alexandr5476.lifetracing.domain.FocusedPlanAction.Snapshot.Activity
                ).value
            f.launch()
            f.openPlan(source.name, true, origin)
            assertEquals(
                expectedIdentity,
                f
                    .host()
                    .planExecutionRouteSessions.activeSession!!
                    .expectedIdentity,
            )
            val field = frozen.fields.single()
            val session = requireNotNull(f.host().planExecutionRouteSessions.activeSession)
            // Fixed storage scale is 1,000 even when display precision is zero.
            assertEquals(7_000L, field.defaultNumberScaled)
            assertEquals("7", session.quickDraft!!.numberTexts[field.id])
            assertTrue(session.quickDraft!!.changed.isEmpty())
            val label = f.text(R.string.field_main_value, "Journey amount")
            val input = compose.onNode(hasText(label) and hasSetTextAction())
            input.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            input.performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("0")) }
            compose.waitForIdle()
            assertEquals("0", session.quickDraft!!.numberTexts[field.id])
            assertEquals(setOf(field.id), session.quickDraft!!.changed)
            assertEquals(NumberExecutionValue(field.id, 0), session.quickDraft!!.values[field.id])
            f.invoke(R.string.plan_complete_action)
            f.await { f.host().planExecutionRouteSessions.activeSession == null }
            val savedPlan = f.store.plans.getPlan(plan.id)!!
            val completed = f.store.activity(savedPlan.fulfilledActivityExecutionId!!)
            assertNull(f.store.live.getActiveSession())
            assertEquals(listOf(NumberExecutionValue(frozen.fields.single().id, 0)), completed.values)
            assertNull(completed.activeDuration)
            f.planAction(source.name, true).assertDoesNotExist()
            if (origin == PlanExecutionOrigin.PLAN) {
                compose.onNodeWithTag("plan-displayed-week-action").assertExists()
                f.invoke(R.string.plan_back)
            }
            f.dailyLanding()
            f.openHistoryFact(source.name)
            f.systemBack()
            f.reopen {
                assertEquals(completed, activity(completed.id))
                assertEquals(plan.id, completed.planEntryId)
                assertEquals(plan.activitySnapshotId, completed.snapshotId)
                assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(plan.id)!!.status)
                assertNull(history.getActivityDetail(completed.id)!!.root.activeDuration)
                assertEquals(
                    1L,
                    statistics.activitySeries(source.statisticsSeriesId, StatisticsPeriod.AllTime).executionCount,
                )
                assertEquals(1L to 0L, executionCounts())
                assertNull(live.getActiveSession())
            }
        }

    @Test
    fun idleLauncherKeyboardAndSystemBackReturnFocusWithoutWriting() =
        journey { f ->
            f.launch()
            val before = f.store.durableFacts()
            repeat(2) { attempt ->
                f.invoke(R.string.daily_start_activity)
                compose.onNodeWithTag("launcher-search").assertIsFocused()
                if (attempt == 0) {
                    keyboard.sendKey(compose.onNodeWithTag("launcher-search"), android.view.KeyEvent.KEYCODE_BACK)
                } else {
                    f.systemBack()
                }
                f.dailyLanding()
                assertNull(f.host().startActivityRouteSessions.activeSession)
                assertEquals(before, f.store.durableFacts())
            }
        }

    @Test
    fun launcherPreflightCancellationAndRetainedRecreationNeverReplaySelection() =
        journey { f ->
            val source = f.activityTemplate(countdown = Duration.ofHours(1))
            f.store.library.pin(LibraryTemplateId.Activity(source.id))
            f.launch()
            val before = f.store.durableFacts()
            f.selectPinned(source.name)
            f.await {
                f
                    .host()
                    .startActivityRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.command is
                    LauncherCommandState.Preflight
            }
            val retained = f.host().startActivityRouteSessions.activeSession!!
            f.recreate()
            assertSame(retained, f.host().startActivityRouteSessions.activeSession)
            assertEquals(before, f.store.durableFacts())
            f.systemBack()
            f.dailyLanding()
            assertNull(f.host().startActivityRouteSessions.activeSession)
            assertEquals(before, f.store.durableFacts())
            f.invoke(R.string.daily_start_activity)
            compose.onNodeWithTag("launcher-search").assertIsFocused()
            assertEquals(
                LauncherCommandState.Idle,
                f
                    .host()
                    .startActivityRouteSessions.activeSession!!
                    .controller.state.value.command,
            )
            f.systemBack()
            f.reopen {
                assertEquals(before, durableFacts())
                assertEquals(0L to 0L, executionCounts())
            }
        }

    @Test
    fun focusedTimeEntryBackAndStaleOriginReloadNeverWriteOrRestoreObsoleteActions() =
        journey { f ->
            val source = f.activityTemplate()
            val plan = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val expectedIdentity =
                f.store.planReads
                    .getFocusedAction(plan.id)
                    .identity
            f.launch()
            val before = f.store.durableFacts()
            f.openPlan(source.name, false, PlanExecutionOrigin.PLAN)
            f.invoke(R.string.plan_time_entry_action)
            f.systemBack()
            compose.onNodeWithTag("plan-execution-heading").assertIsFocused()
            assertNull(
                f
                    .host()
                    .planExecutionRouteSessions.activeSession!!
                    .timeDraft,
            )
            f.systemBack()
            assertEquals(before, f.store.durableFacts())
            f.openPlan(source.name, false, PlanExecutionOrigin.PLAN, enterOrigin = false)
            f.store.plans.cancelPlan(expectedIdentity, Instant.now())
            val cancelled = f.store.durableFacts()
            val session = f.host().planExecutionRouteSessions.activeSession!!
            f.invoke(R.string.plan_start_action)
            f.await {
                session.controller.state.value.command ==
                    com.alexandr5476.lifetracing.plan.PlanExecutionCommandState.Stale
            }
            f.systemBack()
            f.await { f.host().planExecutionRouteSessions.activeSession == null }
            f.planAction(source.name, false).assertDoesNotExist()
            f.invoke(R.string.plan_back)
            f.dailyLanding()
            assertEquals(cancelled, f.store.durableFacts())
            f.reopen {
                assertEquals(cancelled, durableFacts())
                assertEquals(0L to 0L, executionCounts())
            }
        }

    @Test
    fun planReadRetryAndBackDuringCommitDeliverSavedCoordinationFailureOnceToDaily() =
        journey { f ->
            val source = f.activityTemplate()
            val plan = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val expectedIdentity =
                f.store.planReads
                    .getFocusedAction(plan.id)
                    .identity
            f.launch()
            val graph = LifeTracingRuntimeGraph.from(f.host())
            val reads = AtomicInteger()
            val writes = AtomicInteger()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val controller =
                PlanExecutionController(
                    f.uiScope(),
                    expectedIdentity,
                    { id ->
                        if (reads.incrementAndGet() ==
                            1
                        ) {
                            error("fixture read failure")
                        } else {
                            withContext(Dispatchers.IO) { f.store.planReads.getFocusedAction(id) }
                        }
                    },
                    { withContext(Dispatchers.IO) { f.store.live.getActiveSession() != null } },
                    { command ->
                        entered.complete(Unit)
                        release.await()
                        writes.incrementAndGet()
                        withContext(Dispatchers.IO) {
                            executePlanCommand(command, f.store.live, f.store.activityCommands)
                        }
                    },
                    { error("fixture coordination failure after durable commit") },
                    WallClock(Instant::now),
                    { ZoneId.systemDefault() },
                    noPreflight,
                    graph.coordinator.mutationGate,
                )
            val retained =
                f.host().planExecutionRouteSessions.acquire(expectedIdentity, PlanExecutionOrigin.DAILY) {
                    controller
                }!!
            try {
                f.openPlan(source.name, false, PlanExecutionOrigin.DAILY, waitForContent = false)
                f.await {
                    controller.state.value.prepared is com.alexandr5476.lifetracing.plan.PlanExecutionLoad.Failure
                }
                compose.onNodeWithText(f.text(R.string.plan_execution_load_failed)).assertExists()
                f.invoke(R.string.plan_execution_retry)
                f.invoke(R.string.plan_start_action)
                f.await { entered.isCompleted }
                f.systemBack()
                assertSame(retained, f.host().planExecutionRouteSessions.activeSession)
                f.recreate()
                assertSame(retained, f.host().planExecutionRouteSessions.activeSession)
                f.invoke(R.string.plan_back)
                assertEquals(0, writes.get())
                release.complete(Unit)
                f.awaitDailyRuntime()
                f.dailyLanding()
                assertTrue(controller.state.value.command is PlanExecutionCommandState.CommittedCoordinationFailure)
                compose.onNodeWithText(f.text(R.string.daily_command_coordinating)).assertExists()
                f.recreate()
                compose.onNodeWithText(f.text(R.string.daily_command_coordinating)).assertExists()
                assertEquals(1, writes.get())
                assertTrue(
                    f.store.planReads
                        .getFocusedAction(plan.id)
                        .engaged,
                )
                f.invoke(R.string.daily_finish)
                f.awaitDailyTerminal()
                f.reopen {
                    assertEquals(1, writes.get())
                    assertEquals(PlanEntryStatus.FULFILLED, plans.getPlan(plan.id)!!.status)
                    assertEquals(1L to 0L, executionCounts())
                }
            } finally {
                release.complete(Unit)
            }
        }

    @Test
    fun launcherBackDuringCommitDeliversSavedCoordinationFailureOnceToDaily() =
        journey { f ->
            val source = f.activityTemplate()
            f.store.library.pin(LibraryTemplateId.Activity(source.id))
            f.launch()
            val graph = LifeTracingRuntimeGraph.from(f.host())
            val writes = AtomicInteger()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val coordinationFailure = "fixture coordination failure after durable commit"
            val controller =
                StartActivityController(
                    f.uiScope(),
                    { limit -> withContext(Dispatchers.IO) { f.store.library.getRecent(limit) } },
                    { withContext(Dispatchers.IO) { f.store.library.getPinned() } },
                    { error("Search unused by pinned fixture") },
                    { error("Browse unused by pinned fixture") },
                    { id -> withContext(Dispatchers.IO) { f.store.library.getLaunchTarget(id) } },
                    { ids -> withContext(Dispatchers.IO) { f.store.library.reorderPinned(ids) } },
                    { withContext(Dispatchers.IO) { f.store.live.getActiveSession() != null } },
                    { command ->
                        entered.complete(Unit)
                        release.await()
                        writes.incrementAndGet()
                        withContext(Dispatchers.IO) {
                            executeLauncherCommand(command, f.store.activityCommands, f.store.library)
                        }
                    },
                    {
                        check(Looper.myLooper() == Looper.getMainLooper()) { "Launcher fixture must publish on Main" }
                        error(coordinationFailure)
                    },
                    WallClock(Instant::now),
                    { ZoneId.systemDefault() },
                    noPreflight,
                    mutationGate = graph.coordinator.mutationGate,
                )
            val retained = f.host().startActivityRouteSessions.acquire { controller }
            try {
                f.selectPinned(source.name)
                f.await { entered.isCompleted }
                f.systemBack()
                assertSame(retained, f.host().startActivityRouteSessions.activeSession)
                f.recreate()
                f.systemBack()
                assertSame(retained, f.host().startActivityRouteSessions.activeSession)
                assertEquals(0, writes.get())
                release.complete(Unit)
                f.awaitDailyRuntime()
                val command = controller.state.value.command as LauncherCommandState.CommittedCoordinationFailure
                assertEquals(coordinationFailure, command.message)
                compose.onNodeWithText(f.text(R.string.daily_command_coordinating)).assertExists()
                compose.onNodeWithTag("primary-tab-library").performClick()
                f.systemBack()
                f.dailyLanding()
                compose.onNodeWithText(f.text(R.string.daily_command_coordinating)).assertExists()
                assertEquals(1, writes.get())
                f.invoke(R.string.daily_finish)
                f.awaitDailyTerminal()
                f.reopen {
                    assertEquals(1, writes.get())
                    assertEquals(1L to 0L, executionCounts())
                }
            } finally {
                release.complete(Unit)
            }
        }

    @Test
    fun russianLargeFontProductionActivityJourneyKeepsActionsReachable() = scaledActivityJourney("ru", 2f, 120, 130)

    @Test
    fun englishReducedScaleProductionActivityJourneyKeepsNativeTargets() =
        scaledActivityJourney("en", 1f, 90, 90, themeMode = ThemeMode.LIGHT)

    @Test
    fun russianDarkSlateReachesPreflightCancelAndLiveTimerWithoutUnrelatedWrites() =
        journey { f ->
            val preflight = f.activityTemplate(countdown = Duration.ofHours(1))
            val timer =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Длинное название таймера для вечерней тренировки",
                        null,
                        TimeTrackingMode.TIMER,
                        Duration.ofHours(1),
                    ),
                    createdAt = f.seedTime,
                )
            f.store.library.pin(LibraryTemplateId.Activity(preflight.id))
            f.store.library.pin(LibraryTemplateId.Activity(timer.id))
            val before = f.store.durableFacts()
            f.launch()
            f.applyAppearance(PrimaryWorkflowAppearance.RussianMaximum)
            val empty = f.text(R.string.day_empty)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(empty).fetchSemanticsNodes().size == 1 }
            compose.onNodeWithText(empty).assertTextFullyVisible()
            f.selectPinned(preflight.name)
            assertRussianPreflightReachable(f)
            f.invoke(R.string.launcher_cancel)
            f.systemBack()
            f.dailyLanding()
            assertEquals(before, f.store.durableFacts())
            f.selectPinned(timer.name)
            f.awaitDailyRuntime()
            compose.onNodeWithText(timer.name).assertTextFullyVisible()
            val remaining = f.text(R.string.daily_remaining, "").trim()
            compose.onNode(hasText(remaining, substring = true)).assertTextFullyVisible()
            f.invoke(R.string.daily_pause)
            f.awaitDailyRuntime()
            val pausePrefix = f.text(R.string.live_pause_clock, "").trim()
            compose.onNode(hasText(pausePrefix, substring = true)).assertTextFullyVisible()
            f.invoke(R.string.daily_resume)
            f.awaitDailyRuntime()
            f.invoke(R.string.daily_finish)
            f.awaitDailyTerminal()
            compose.onNodeWithTag("primary-tab-settings").assertIsDisplayed()
            assertEquals(1L to 0L, f.store.executionCounts())
        }

    @Test
    fun firstStandaloneTimerOffersOnlyAfterPreflightAndSurvivesActivityRecreation() =
        timerJourney { fixture, platform, _ ->
            fixture.useProductionAppearance(90, 90)
            val cancelled = fixture.timerTemplate("Cancelled Timer", Duration.ofHours(1))
            val accepted = fixture.timerTemplate("Accepted Timer", Duration.ofSeconds(1))
            fixture.store.library.pin(LibraryTemplateId.Activity(cancelled.id))
            fixture.store.library.pin(LibraryTemplateId.Activity(accepted.id))
            fixture.launch()
            fixture.selectPinned(cancelled.name)
            fixture.await {
                val session = fixture.host().startActivityRouteSessions.activeSession
                val state = session?.controller?.state?.value
                state?.command is LauncherCommandState.Preflight
            }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            assertEquals(TimerOpportunityStatus.UNSEEN, platform.status())
            fixture.invoke(R.string.launcher_cancel)
            fixture.systemBack()
            fixture.dailyLanding()
            assertEquals(0L to 0L, fixture.store.executionCounts())
            fixture.selectPinned(accepted.name)
            fixture.awaitDailyRuntime()
            val before = fixture.store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(accepted.id, before.snapshot.sourceTemplateId)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                fixture.awaitTimerExplanation()
                compose.onAllNodes(isRoot()).assertCountEquals(1)
                var obsolete: (() -> Boolean)? = null
                val allow = compose.onNodeWithTag("timer_notification_allow")
                allow.performSemanticsAction(SemanticsActions.OnClick) { obsolete = it }
                val admission = compose.runOnIdle { platform.deferNextWindowAdmission() }
                fixture.recreate()
                keyboard.awaitWindowFocus(compose.onNodeWithTag("primary-tab-settings"))
                fixture.await { admission.observed }
                compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
                assertEquals(TimerOpportunityStatus.PENDING, platform.status())
                assertTrue(platform.restoredOffer() != null)
                compose.runOnIdle {
                    admission.release()
                    platform.controller.windowFocusReturned()
                }
                fixture.awaitTimerExplanation()
                compose.onAllNodes(isRoot()).assertCountEquals(1)
                compose.runOnIdle {
                    checkNotNull(obsolete).invoke()
                    assertNull(platform.registry.launch)
                }
                val decline = compose.onNodeWithTag("timer_notification_decline")
                keyboard.enter(decline)
                decline.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                decline.performKeyInput { pressKey(Key.Enter) }
            }
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            assertNull(platform.restoredOffer())
            assertFalse(platform.submitted())
            assertEquals(before, fixture.store.live.getActiveRuntime())
            fixture.invoke(R.string.daily_pause)
            fixture.await { fixture.activeSessionState() == ActiveSessionState.PAUSED }
            fixture.invoke(R.string.daily_resume)
            fixture.await { fixture.activeSessionState() == ActiveSessionState.RUNNING }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
        }

    @Test
    fun timerFromAPlanUsesThePermissionRegistryWithoutChangingFrozenRuntimeFacts() =
        timerJourney { fixture, platform, environment ->
            val source = fixture.timerTemplate("Planned Timer")
            val plan = fixture.planFor(source.id)
            fixture.launch()
            fixture.openPlan(source.name, noLive = false, origin = PlanExecutionOrigin.DAILY)
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            fixture.invoke(R.string.plan_start_action)
            fixture.awaitDailyRuntime()
            val before = fixture.store.live.getActiveRuntime() as ActiveActivityRuntime
            val deadline = checkNotNull(NextRuntimeDeadlineResolver.resolve(before))
            assertEquals(plan.id, before.execution.planEntryId)
            assertEquals(plan.activitySnapshotId, before.snapshot.id)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                fixture.awaitTimerExplanation()
                compose.onNodeWithTag("timer_notification_allow").performSemanticsAction(SemanticsActions.OnClick)
                fixture.await { platform.submitted() }
                compose.runOnIdle {
                    val intent = checkNotNull(platform.registry.launch).second
                    val contract = ActivityResultContracts.RequestPermission()
                    val expected = contract.createIntent(fixture.host(), Manifest.permission.POST_NOTIFICATIONS)
                    assertEquals(expected.action, intent.action)
                }
                assertEquals(before, fixture.store.live.getActiveRuntime())
                val duringPermission = checkNotNull(fixture.store.live.getActiveRuntime())
                assertEquals(deadline, NextRuntimeDeadlineResolver.resolve(duringPermission))
                val reconciled = environment.repository.reconcileActiveSession(deadline.at)
                assertEquals(listOf(deadline), reconciled.appliedEvents.map { it.deadline })
                compose.runOnIdle {
                    assertTrue(platform.registry.dismiss())
                    platform.registry.dismiss()
                }
                assertNull(fixture.store.live.getActiveRuntime())
                assertEquals(1L to 0L, fixture.store.executionCounts())
                val saved = fixture.store.activity(before.execution.id)
                assertEquals(deadline.at, saved.completedAt)
                assertEquals(before.snapshot.id, saved.snapshotId)
            }
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            assertNull(platform.restoredOffer())
        }

    @Test
    fun expandedSequenceOffersWhenTheFutureTimerActuallyStarts() =
        timerJourney { fixture, platform, _ ->
            val stopwatch = fixture.activityTemplate()
            val timer = fixture.timerTemplate("Future Timer")
            val sequence =
                fixture.store.authoring.createSequenceTemplate(
                    SequenceTemplateDraft(
                        "Sequence with a future Timer",
                        null,
                        settings = SequenceTemplateSettings(autoAdvance = false),
                        nodes =
                            listOf(stopwatch, timer).mapIndexed { index, activity ->
                                SequenceNodeDraft.Step(
                                    ActivityStepDraft(
                                        DraftIdentity.New("timer-offer-$index"),
                                        index,
                                        StepActivityDraft.FromTemplate(activity.id),
                                    ),
                                )
                            },
                    ),
                    createdAt = fixture.seedTime,
                )
            fixture.store.library.pin(LibraryTemplateId.Sequence(sequence.id))
            fixture.launch()
            fixture.applyAppearance(PrimaryWorkflowAppearance.RussianMaximum, platform.controller)
            fixture.selectPinned(sequence.name)
            fixture.awaitDailyRuntime()
            assertEquals(TimerOpportunityStatus.UNSEEN, platform.status())
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            fixture.invoke(R.string.daily_complete_step)
            fixture.await {
                val runtime = fixture.store.live.getActiveRuntime() as? ActiveSequenceRuntime
                runtime?.execution?.currentOccurrenceId == null
            }
            fixture.expand()
            fixture.await {
                val session = fixture.host().expandedLiveSequenceRouteSessions.activeSession
                val state = session?.controller?.state?.value
                state != null &&
                    !state.commandInFlight &&
                    state.confirmedSequence?.state == ActiveSequenceState.WAITING_NEXT
            }
            val startNext = fixture.text(R.string.daily_start_next)
            compose.onLazyNode(hasText(startNext) and hasClickAction()).assertIsDisplayed()
            fixture.invoke(R.string.daily_start_next)
            fixture.await { platform.status() != TimerOpportunityStatus.UNSEEN }
            val runtime = fixture.store.live.getActiveRuntime() as ActiveSequenceRuntime
            val child = checkNotNull(runtime.currentChild)
            assertEquals(runtime.execution.id, child.sequenceExecutionId)
            assertEquals(runtime.execution.currentOccurrenceId, child.sequenceOccurrenceId)
            assertEquals(timer.id, runtime.activitySnapshots.getValue(child.snapshotId).sourceTemplateId)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                fixture.awaitTimerExplanation()
                compose.onNodeWithText(fixture.text(R.string.timer_notification_title)).assertIsDisplayed()
                pressBack()
            }
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            assertNull(platform.restoredOffer())
            assertFalse(platform.submitted())
        }

    @Test
    fun coldCommittedTimerWaitsForForegroundAndRestoresFromTheInstallationMarker() =
        timerJourney { fixture, platform, environment ->
            val source = fixture.timerTemplate("Background Timer")
            val app = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
            LifeTracingRuntimeGraph.from(app)
            // The production repository is invoked below while there is no Activity to own authorization.
            val plan = fixture.planFor(source.id)
            val action = fixture.store.planReads.getFocusedAction(plan.id)
            val now = Instant.now()
            val repository = environment.repository
            val execution = repository.startActivityFromPlan(action.identity, now, now, ZoneId.systemDefault())
            assertEquals(execution.id, fixture.activeActivityId())
            val expected =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    TimerOpportunityStatus.PENDING
                } else {
                    TimerOpportunityStatus.HANDLED
                }
            assertEquals(expected, platform.status())
            runBlocking { environment.discardGraph() }
            fixture.launch(keyboardNavigation = false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                fixture.awaitTimerExplanation()
                compose.onNodeWithTag("timer_notification_decline").performSemanticsAction(SemanticsActions.OnClick)
            }
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            assertFalse(platform.submitted())
            assertEquals(execution.id, fixture.activeActivityId())
        }

    @Test
    fun pendingSettingsInteractionDefersAnOtherwiseEligibleTimerExplanation() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            val source = fixture.timerTemplate("Timer")
            val plan = fixture.planFor(source.id)
            val action = fixture.store.planReads.getFocusedAction(plan.id)
            fixture.launch()
            compose.onNodeWithTag("primary-tab-settings").performSemanticsAction(SemanticsActions.OnClick)
            val exact = compose.onNodeWithTag(CapabilitySection.EXACT_ALARMS.actionTag)
            exact.performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            val now = Instant.now()
            environment.repository.startActivityFromPlan(action.identity, now, now, ZoneId.systemDefault())
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            fixture.systemBack()
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            compose.runOnIdle { assertTrue(platform.registry.dismiss()) }
            fixture.awaitTimerExplanation()
            compose.onNodeWithTag("timer_notification_decline").performSemanticsAction(SemanticsActions.OnClick)
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            assertFalse(platform.submitted())
        }
    }

    @Test
    fun unknownInspectionAndRecreationDoNotCarryAnUnpresentedTimerIntoStopwatchUse() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            val app = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
            LifeTracingRuntimeGraph.from(app)
            val timer = fixture.timerTemplate("Restored Timer")
            val stopwatch = fixture.activityTemplate()
            fixture.store.library.pin(LibraryTemplateId.Activity(timer.id))
            val timerPlan = fixture.store.planReads.getFocusedAction(fixture.planFor(timer.id).id)
            val stopwatchPlan = fixture.store.planReads.getFocusedAction(fixture.planFor(stopwatch.id).id)
            val at = Instant.now()
            val zone = ZoneId.systemDefault()
            environment.repository.startActivityFromPlan(timerPlan.identity, at, at, zone)
            assertTrue(platform.restoredOffer() != null)
            runBlocking { environment.discardGraph() }
            platform.rationale = null
            val probe = platform.holdCurrentTimerProbe()
            try {
                fixture.launch()
                fixture.await { probe.read.isCompleted }
                probe.release.complete(Unit)
                fixture.await { probe.returned.isCompleted }
                val pane = compose.onNodeWithTag("timer_notification_explanation")
                pane.assertDoesNotExist()

                fixture.recreate()
                pane.assertDoesNotExist()
                environment.repository.completeActiveActivity(at.plusSeconds(1))
                val next = at.plusSeconds(2)
                environment.repository.startActivityFromPlan(stopwatchPlan.identity, next, next, zone)
                fixture.publishRuntime()
                compose.runOnIdle {
                    platform.rationale = false
                    platform.controller.refresh()
                }
                fixture.awaitDailyRuntime()
                pane.assertDoesNotExist()
                assertEquals(TimerOpportunityStatus.PENDING, platform.status())
                assertEquals(0, platform.registry.attempts)

                environment.repository.completeActiveActivity(at.plusSeconds(3))
                fixture.publishRuntime()
                fixture.selectPinned(timer.name)
                fixture.awaitTimerExplanation()
                compose.onNodeWithTag("timer_notification_decline").performSemanticsAction(SemanticsActions.OnClick)
                fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
                assertNull(platform.restoredOffer())
            } finally {
                probe.release.complete(Unit)
            }
        }
    }

    @Test
    fun restoredPendingAuthorizationCannotPresentAnExpiredProvisionalTimer() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            val source = fixture.timerTemplate("Timer with Settings pending")
            val action = fixture.store.planReads.getFocusedAction(fixture.planFor(source.id).id)
            fixture.launch()
            compose.onNodeWithTag("primary-tab-settings").performSemanticsAction(SemanticsActions.OnClick)
            compose
                .onNodeWithTag(CapabilitySection.EXACT_ALARMS.actionTag)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            val interaction = checkNotNull(platform.controller.pending)
            val at = Instant.now()
            environment.repository.startActivityFromPlan(action.identity, at, at, ZoneId.systemDefault())
            fixture.systemBack()
            val pane = compose.onNodeWithTag("timer_notification_explanation")
            pane.assertDoesNotExist()

            fixture.recreate()
            assertEquals(interaction, platform.controller.pending)
            environment.repository.completeActiveActivity(at.plusSeconds(1))
            fixture.publishRuntime()
            compose.runOnIdle { platform.controller.returned(interaction) }
            pane.assertDoesNotExist()
            assertNull(platform.controller.pending)
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            assertEquals(0, platform.registry.attempts)
            assertTrue(platform.restoredOffer() != null)
        }
    }

    @Test
    fun suspendedTimerProbeCannotPresentAfterRuntimePublicationOnTheSameDailyVisit() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            val source = fixture.timerTemplate("Timer at foreground")
            val action = fixture.store.planReads.getFocusedAction(fixture.planFor(source.id).id)
            val app = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
            LifeTracingRuntimeGraph.from(app)
            val at = Instant.now()
            environment.repository.startActivityFromPlan(action.identity, at, at, ZoneId.systemDefault())
            val probe = platform.holdCurrentTimerProbe()
            try {
                fixture.launch()
                fixture.await { probe.read.isCompleted }
                val journey = checkNotNull(app.timerAuthorizationAccess?.foregroundJourney)
                environment.repository.completeActiveActivity(at.plusSeconds(1))
                fixture.publishRuntime()
                probe.release.complete(Unit)
                fixture.await { probe.returned.isCompleted }
                compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
                assertEquals(journey, app.timerAuthorizationAccess?.foregroundJourney)
                assertEquals(TimerOpportunityStatus.PENDING, platform.status())
                assertEquals(0, platform.registry.attempts)
            } finally {
                probe.release.complete(Unit)
            }
        }
    }

    @Test
    fun dailyDateDepartureRetiresConfirmationAndPublishesFreshTodayOwnership() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            fixture.startTimerForOffer()
            fixture.awaitTimerExplanation()
            val app = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
            val originalJourney = checkNotNull(app.timerAuthorizationAccess?.foregroundJourney)
            val daily = LifeTracingRuntimeGraph.from(app).dailyController
            val staleAllow = compose.onNodeWithTag("timer_notification_allow").timerClick()
            val staleDecline = compose.onNodeWithTag("timer_notification_decline").timerClick()
            compose.runOnIdle {
                staleAllow()
                daily.dispatch(DailyAction.PreviousDay)
                assertNull(app.timerAuthorizationAccess?.foregroundJourney)
                staleDecline()
            }
            val pane = compose.onNodeWithTag("timer_notification_explanation")
            pane.assertDoesNotExist()
            assertEquals(ActiveSessionState.RUNNING, fixture.activeSessionState())
            environment.repository.completeActiveActivity(Instant.now())
            fixture.publishRuntime()
            compose
                .onNodeWithContentDescription(fixture.text(R.string.daily_next_day))
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("primary-tab-day").assertIsDisplayed().assertIsSelected()
            val returned = checkNotNull(app.timerAuthorizationAccess?.foregroundJourney)
            assertTrue(returned != originalJourney)
            compose.runOnIdle {
                staleAllow()
                staleDecline()
            }
            pane.assertDoesNotExist()
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            assertEquals(0, platform.registry.attempts)
        }
    }

    @Test
    fun visibleTimerExplanationSurvivesLogicalCompletionAndCanStillBeDismissed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            fixture.startTimerForOffer()
            fixture.awaitTimerExplanation()
            val before = environment.repository.getActiveRuntime() as ActiveActivityRuntime
            val deadline = checkNotNull(NextRuntimeDeadlineResolver.resolve(before))
            val explanation = compose.onNodeWithTag("timer_notification_explanation")
            explanation.assertIsDisplayed()
            val reconciled = environment.repository.reconcileActiveSession(deadline.at)
            assertEquals(listOf(deadline), reconciled.appliedEvents.map { it.deadline })
            fixture.publishRuntime()
            assertNull(environment.repository.getActiveSession())
            val completed = fixture.store.activity(before.execution.id)
            assertEquals(before.execution.startedAt, completed.startedAt)
            assertEquals(before.snapshot.id, completed.snapshotId)
            assertEquals(before.snapshot.timerTarget, completed.activeDuration)
            assertEquals(deadline.at, completed.completedAt)
            explanation.assertIsDisplayed()
            assertEquals(0, platform.registry.attempts)
            fixture.systemBack()
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            explanation.assertDoesNotExist()
            assertEquals(completed, fixture.store.activity(before.execution.id))
        }
    }

    @Test
    fun presentedExplanationReappearsAfterRecreationEvenWhenTheTimerFinishesBeforeWindowAdmission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            fixture.startTimerForOffer()
            fixture.awaitTimerExplanation()
            val oldAllow = compose.onNodeWithTag("timer_notification_allow").timerClick()
            val oldDecline = compose.onNodeWithTag("timer_notification_decline").timerClick()
            val admission = compose.runOnIdle { platform.deferNextWindowAdmission() }
            fixture.recreate()
            fixture.await { admission.observed }
            val pane = compose.onNodeWithTag("timer_notification_explanation")
            pane.assertDoesNotExist()
            val runtime = checkNotNull(environment.repository.getActiveRuntime())
            val deadline = checkNotNull(NextRuntimeDeadlineResolver.resolve(runtime))
            val reconciled = environment.repository.reconcileActiveSession(deadline.at)
            assertEquals(listOf(deadline), reconciled.appliedEvents.map { it.deadline })
            fixture.publishRuntime()
            assertNull(fixture.activeSessionState())
            assertTrue(platform.restoredOffer() != null)

            compose.runOnIdle {
                admission.release()
                platform.controller.windowFocusReturned()
                oldAllow()
                oldDecline()
            }
            fixture.awaitTimerExplanation()
            assertEquals(0, platform.registry.attempts)
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            fixture.systemBack()
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            pane.assertDoesNotExist()
        }
    }

    @Test
    fun stoppedActivityWithUnknownRationaleLeavesTheFirstTimerPending() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            platform.recordRequest()
            val source = fixture.timerTemplate("Timer while the Activity is stopped")
            val entry = fixture.store.planReads.getFocusedAction(fixture.planFor(source.id).id)
            fixture.launch()
            fixture.moveTo(Lifecycle.State.CREATED)
            val at = Instant.now()
            environment.repository.startActivityFromPlan(entry.identity, at, at, ZoneId.systemDefault())
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            platform.rationale = true
            fixture.moveTo(Lifecycle.State.RESUMED)
            fixture.awaitTimerExplanation()
            assertEquals(0, platform.registry.attempts)
            compose.onNodeWithTag("timer_notification_decline").performSemanticsAction(SemanticsActions.OnClick)
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
        }
    }

    @Test
    fun timerExplanationRevalidatesUnknownAndExternalGrantWithoutReusingRetiredActions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, _ ->
            fixture.startTimerForOffer()
            fixture.awaitTimerExplanation()
            val pane = compose.onNodeWithTag("timer_notification_explanation")
            val initialPane = pane.fetchSemanticsNode().id
            val oldAllow = compose.onNodeWithTag("timer_notification_allow").timerClick()
            val oldDecline = compose.onNodeWithTag("timer_notification_decline").timerClick()
            compose.runOnIdle { platform.controller.refresh() }
            assertEquals(initialPane, pane.fetchSemanticsNode().id)

            compose.runOnIdle {
                platform.rationale = null
                platform.controller.refresh()
                oldAllow()
                oldDecline()
            }
            pane.assertDoesNotExist()
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            compose.runOnIdle {
                platform.rationale = false
                platform.controller.refresh()
            }
            fixture.awaitTimerExplanation()
            compose.runOnIdle {
                oldAllow()
                oldDecline()
                assertEquals(0, platform.registry.attempts)
                assertNull(platform.controller.pending)
            }
            pane.assertIsDisplayed()

            compose.runOnIdle {
                platform.permission = RuntimeAuthorization.UNKNOWN
                platform.controller.refresh()
            }
            pane.assertDoesNotExist()
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            compose.runOnIdle {
                platform.permission = RuntimeAuthorization.UNAUTHORIZED
                platform.controller.refresh()
            }
            fixture.awaitTimerExplanation()

            val currentAllow = compose.onNodeWithTag("timer_notification_allow").timerClick()
            compose.runOnIdle {
                currentAllow()
                platform.permission = RuntimeAuthorization.AUTHORIZED
                platform.controller.refresh()
            }
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            pane.assertDoesNotExist()
            assertEquals(0, platform.registry.attempts)
            assertNull(platform.restoredOffer())
            assertFalse(platform.submitted())
        }
    }

    @Test
    fun visibleTimerExplanationClosesWhenOrdinaryRequestBecomesSettingsOnly() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, _ ->
            fixture.startTimerForOffer()
            fixture.awaitTimerExplanation()
            val obsolete = compose.onNodeWithTag("timer_notification_allow").timerClick()
            platform.recordRequest()
            compose.runOnIdle {
                platform.controller.refresh()
                obsolete()
                assertNull(platform.controller.pending)
            }
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            assertNull(platform.restoredOffer())
            assertEquals(0, platform.registry.attempts)
        }
    }

    @Test
    fun failedContextualLaunchKeepsRetryAndFocusLossRetiresAnAdmittedConfirmation() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, _ ->
            fixture.startTimerForOffer()
            fixture.awaitTimerExplanation()
            val allow = compose.onNodeWithTag("timer_notification_allow")
            val beforeLoss = allow.timerClick()
            compose.runOnIdle {
                beforeLoss()
                platform.controller.windowFocusLost()
            }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            compose.runOnIdle { platform.controller.windowFocusReturned() }
            fixture.awaitTimerExplanation()
            compose.runOnIdle {
                beforeLoss()
                assertEquals(0, platform.registry.attempts)
                platform.registry.rejectNext = true
            }
            allow.performSemanticsAction(SemanticsActions.OnClick)
            val message = fixture.text(R.string.settings_notification_request_failed)
            fixture.await { compose.onAllNodesWithText(message).fetchSemanticsNodes().size == 1 }
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            assertFalse(platform.submitted())
            compose.runOnIdle { assertNull(platform.controller.pending) }

            allow.performSemanticsAction(SemanticsActions.OnClick)
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(2, platform.registry.attempts)
                assertEquals(RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS, platform.controller.pending?.action)
                val intent = checkNotNull(platform.registry.launch).second
                val expected = ActivityResultContracts.RequestMultiplePermissions.ACTION_REQUEST_PERMISSIONS
                assertEquals(expected, intent.action)
            }
            assertNull(platform.restoredOffer())
            assertTrue(platform.submitted())
        }
    }

    @Test
    fun timerExplanationOwnsKeyboardAndInvalidatesPreviouslyObtainedRuntimeActions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            platform.permission = RuntimeAuthorization.UNKNOWN
            fixture.startTimerForOffer()
            val pause = compose.onNodeWithText(fixture.text(R.string.daily_pause))
            keyboard.enter(pause)
            pause.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            val obsoletePause = pause.timerClick()
            compose.runOnIdle {
                platform.permission = RuntimeAuthorization.UNAUTHORIZED
                platform.controller.refresh()
            }
            fixture.awaitTimerExplanation()
            val decline = compose.onNodeWithTag("timer_notification_decline")
            val allow = compose.onNodeWithTag("timer_notification_allow")
            keyboard.awaitFocus(decline)
            compose.runOnIdle { obsoletePause() }
            assertEquals(ActiveSessionState.RUNNING, fixture.activeSessionState())
            decline.performKeyInput { pressKey(Key.Tab) }
            allow.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            val current = checkNotNull(environment.repository.getActiveRuntime())
            val deadline = checkNotNull(NextRuntimeDeadlineResolver.resolve(current))
            val reconciled = environment.repository.reconcileActiveSession(deadline.at)
            assertEquals(listOf(deadline), reconciled.appliedEvents.map { it.deadline })
            runBlocking { LifeTracingRuntimeGraph.from(fixture.host()).coordinator.onRuntimeStateChanged() }
            assertNull(fixture.activeSessionState())
            decline.assertIsFocused().performKeyInput { pressKey(Key.Escape) }
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            keyboard.awaitFocus(compose.onNodeWithContentDescription(fixture.text(R.string.daily_previous_day)))
            compose.runOnIdle { obsoletePause() }
            assertNull(fixture.activeSessionState())
            assertNull(platform.restoredOffer())
        }
    }

    @Test
    fun heldRuntimeTapCannotCrossTimerExplanationAdmission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, _ ->
            platform.permission = RuntimeAuthorization.UNKNOWN
            fixture.startTimerForOffer()
            val pause = compose.onNodeWithText(fixture.text(R.string.daily_pause))
            pause.performTouchInput { down(center) }
            try {
                compose.runOnIdle {
                    platform.permission = RuntimeAuthorization.UNAUTHORIZED
                    platform.controller.refresh()
                }
                compose.onNodeWithTag("timer_notification_explanation").assertIsDisplayed()
            } finally {
                compose.onRoot().performTouchInput { up() }
            }
            assertEquals(ActiveSessionState.RUNNING, fixture.activeSessionState())
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())

            compose.runOnIdle {
                platform.permission = RuntimeAuthorization.UNKNOWN
                platform.controller.refresh()
            }
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            pause.performTouchInput { down(center) }
            try {
                compose.runOnIdle {
                    platform.permission = RuntimeAuthorization.UNAUTHORIZED
                    platform.controller.refresh()
                }
                fixture.awaitTimerExplanation()
                compose.onNodeWithTag("timer_notification_decline").performSemanticsAction(SemanticsActions.OnClick)
                fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
                compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            } finally {
                compose.onRoot().performTouchInput { up() }
            }
            assertEquals(ActiveSessionState.RUNNING, fixture.activeSessionState())
            pause.performSemanticsAction(SemanticsActions.OnClick)
            fixture.await { fixture.activeSessionState() == ActiveSessionState.PAUSED }
            assertNull(platform.restoredOffer())
        }
    }

    @Test
    fun unrelatedRouteAndLaterDailyVisitCannotReuseAnEarlierBackgroundTimer() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            val source = fixture.timerTemplate("Background Timer")
            fixture.store.library.pin(LibraryTemplateId.Activity(source.id))
            val plan = fixture.planFor(source.id)
            val action = fixture.store.planReads.getFocusedAction(plan.id)
            val identity = action.identity
            fixture.launch()
            fixture.openLibraryForTimerOffer()
            val at = Instant.now()
            environment.repository.startActivityFromPlan(identity, at, at, ZoneId.systemDefault())
            environment.repository.completeActiveActivity(at.plusSeconds(1))
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            val pane = compose.onNodeWithTag("timer_notification_explanation")
            pane.assertDoesNotExist()
            fixture.systemBack()
            fixture.dailyLanding()
            pane.assertDoesNotExist()
            fixture.openLibraryForTimerOffer()
            fixture.systemBack()
            fixture.dailyLanding()
            pane.assertDoesNotExist()

            fixture.selectPinned(source.name)
            fixture.awaitDailyRuntime()
            fixture.awaitTimerExplanation()
            compose.onNodeWithTag("timer_notification_decline").performSemanticsAction(SemanticsActions.OnClick)
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            assertNull(platform.restoredOffer())
        }
    }

    @Test
    fun suspendedCanonicalTimerProbeCannotAdmitAfterLeavingAndReenteringDaily() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            val source = fixture.timerTemplate("Timer Before Foreground")
            val plan = fixture.planFor(source.id)
            val action = fixture.store.planReads.getFocusedAction(plan.id)
            LifeTracingRuntimeGraph.from(ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>())
            val at = Instant.now()
            environment.repository.startActivityFromPlan(action.identity, at, at, ZoneId.systemDefault())
            val probe = platform.holdCurrentTimerProbe()
            try {
                fixture.launch()
                fixture.await { probe.read.isCompleted }
                fixture.openLibraryForTimerOffer()
                environment.repository.completeActiveActivity(at.plusSeconds(1))
                probe.release.complete(Unit)
                val pane = compose.onNodeWithTag("timer_notification_explanation")
                pane.assertDoesNotExist()
                fixture.systemBack()
                fixture.dailyLanding()
                pane.assertDoesNotExist()
                assertEquals(TimerOpportunityStatus.PENDING, platform.status())
                assertEquals(0, platform.registry.attempts)
            } finally {
                probe.release.complete(Unit)
            }
        }
    }

    @Test
    fun completedForegroundTimerLeavesAnUnansweredOfferForTheNextTimerInteraction() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            fixture.startTimerForOffer()
            fixture.awaitTimerExplanation()
            val owner = fixture.host()
            val current = checkNotNull(environment.repository.getActiveRuntime())
            val deadline = checkNotNull(NextRuntimeDeadlineResolver.resolve(current))
            fixture.moveTo(Lifecycle.State.CREATED)
            environment.repository.reconcileActiveSession(deadline.at)
            fixture.moveTo(Lifecycle.State.RESUMED)
            fixture.dailyLanding()
            assertSame(owner, fixture.host())
            compose.onNodeWithTag("timer_notification_explanation").assertDoesNotExist()
            assertEquals(TimerOpportunityStatus.PENDING, platform.status())
            assertTrue(platform.restoredOffer() != null)

            fixture.selectPinned("Contextual Timer")
            fixture.awaitDailyRuntime()
            fixture.awaitTimerExplanation()
            compose.onNodeWithTag("timer_notification_decline").performSemanticsAction(SemanticsActions.OnClick)
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
        }
    }

    @Test
    fun committedPlanTimerCanOfferAfterItFinishesBeforeDailyAndCoordinationFails() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        timerJourney { fixture, platform, environment ->
            val source = fixture.timerTemplate("Short Planned Timer", target = Duration.ofSeconds(1))
            val plan = fixture.planFor(source.id)
            val action = fixture.store.planReads.getFocusedAction(plan.id)
            val identity = action.identity
            fixture.launch()
            val graph = LifeTracingRuntimeGraph.from(fixture.host())
            val controller =
                PlanExecutionController(
                    fixture.uiScope(),
                    identity,
                    { id -> withContext(Dispatchers.IO) { fixture.store.planReads.getFocusedAction(id) } },
                    { withContext(Dispatchers.IO) { environment.repository.getActiveSession() != null } },
                    { command ->
                        withContext(Dispatchers.IO) {
                            val execution =
                                environment.repository.startActivityFromPlan(
                                    command.identity,
                                    command.at,
                                    command.at,
                                    command.zoneId,
                                )
                            val runtime = checkNotNull(environment.repository.getActiveRuntime())
                            val deadline = checkNotNull(NextRuntimeDeadlineResolver.resolve(runtime))
                            environment.repository.reconcileActiveSession(deadline.at)
                            LauncherCommit.Activity(execution.id, isLive = true)
                        }
                    },
                    { error("Fixture coordination failure after durable commit") },
                    WallClock(Instant::now),
                    { ZoneId.systemDefault() },
                    noPreflight,
                    graph.coordinator.mutationGate,
                )
            fixture.host().planExecutionRouteSessions.acquire(identity, PlanExecutionOrigin.DAILY) { controller }
            fixture.openPlan(source.name, noLive = false, origin = PlanExecutionOrigin.DAILY)
            fixture.invoke(R.string.plan_start_action)
            fixture.awaitTimerExplanation()
            assertNull(environment.repository.getActiveRuntime())
            val committedPlan = fixture.store.plans.getPlan(plan.id)
            assertEquals(PlanEntryStatus.FULFILLED, committedPlan?.status)
            assertTrue(controller.state.value.command is PlanExecutionCommandState.CommittedCoordinationFailure)
            assertEquals(0, platform.registry.attempts)
            pressBack()
            fixture.await { platform.status() == TimerOpportunityStatus.HANDLED }
            assertNull(platform.restoredOffer())
        }
    }

    private fun Fixture.openLibraryForTimerOffer() {
        invoke(R.string.daily_library)
        compose.onNodeWithTag("library-search").assertIsDisplayed()
    }

    private fun Fixture.startTimerForOffer() {
        val source = timerTemplate("Contextual Timer")
        store.library.pin(LibraryTemplateId.Activity(source.id))
        launch()
        selectPinned(source.name)
        awaitDailyRuntime()
    }

    private fun SemanticsNodeInteraction.timerClick(): () -> Boolean =
        checkNotNull(fetchSemanticsNode().config[SemanticsActions.OnClick].action)

    private fun assertRussianPreflightReachable(f: Fixture) {
        val text = f.text(R.string.launcher_preflight)
        f.await {
            val sessions = f.host().startActivityRouteSessions
            val controller = sessions.activeSession?.controller
            controller != null && controller.state.value.command is LauncherCommandState.Preflight
        }
        compose.onLazyNode(hasText(text)).assertTextFullyVisible()
        val countdown = f.text(R.string.launcher_countdown_remaining, "").trim()
        compose.onLazyNode(hasContentDescription(countdown, substring = true)).assertTextFullyVisible()
        compose.onLazyNode(hasClickAction() and hasText(f.text(R.string.launcher_cancel))).assertIsDisplayed()
    }

    @Test
    fun duplicateDailyPlanSelectionRetainsExactIdentityAndFrozenLinkageAfterReopen() =
        duplicatePlanSelection(PlanExecutionOrigin.DAILY)

    @Test
    fun duplicatePlanWeekSelectionRetainsExactIdentityAndFrozenLinkageAfterReopen() =
        duplicatePlanSelection(PlanExecutionOrigin.PLAN)

    private fun duplicatePlanSelection(origin: PlanExecutionOrigin) =
        journey { f ->
            val source = f.activityTemplate()
            val first = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val chosen = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val weekPlan =
                f.store.plans.createActivityPlanFromTemplate(
                    source.id,
                    PlanSchedule.Week(f.schedule().date.with(java.time.DayOfWeek.MONDAY)),
                    f.seedTime,
                )
            val expected =
                f.store.planReads
                    .getFocusedAction(chosen.id)
                    .identity
            f.launch()
            if (origin == PlanExecutionOrigin.PLAN) f.invoke(R.string.daily_plan)
            val prefix = f.text(R.string.plan_execution_action, source.name, f.text(R.string.plan_start_action))
            val matcher = hasContentDescription(prefix, substring = true) and hasClickAction()
            f.await { compose.onAllNodes(matcher).fetchSemanticsNodes().size == 3 }
            val descriptions =
                compose.onAllNodes(matcher).fetchSemanticsNodes().map {
                    it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].single()
                }
            assertEquals(3, descriptions.toSet().size)
            // Resolve the fixture's expected identity by its test-only tag, then select
            // through the distinct spoken target. Production never resolves by a label.
            val tag = if (origin == PlanExecutionOrigin.DAILY) "daily" else "plan"
            val name =
                compose
                    .onNode(
                        androidx.compose.ui.test
                            .hasTestTag("$tag-plan-action-${chosen.id.value}"),
                    ).fetchSemanticsNode()
                    .config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
                    .single()
            val before = f.store.durableFacts()
            compose
                .onNodeWithContentDescription(
                    name,
                ).revealInViewport()
                .performSemanticsAction(SemanticsActions.RequestFocus)
            assertEquals(before, f.store.durableFacts())
            compose.onNodeWithContentDescription(name).performSemanticsAction(SemanticsActions.OnClick)
            f.await {
                f
                    .host()
                    .planExecutionRouteSessions.activeSession
                    ?.expectedIdentity == expected
            }
            assertEquals(
                expected,
                f
                    .host()
                    .planExecutionRouteSessions.activeSession!!
                    .expectedIdentity,
            )
            assertTrue(first.id != expected.planEntryId)
            f.await {
                f
                    .host()
                    .planExecutionRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.prepared is com.alexandr5476.lifetracing.plan.PlanExecutionLoad.Content
            }
            f.invoke(R.string.plan_start_action)
            f.awaitDailyRuntime()
            val active = f.store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(chosen.id, active.execution.planEntryId)
            assertEquals(chosen.activitySnapshotId, active.snapshot.id)
            assertEquals(first, f.store.plans.getPlan(first.id))
            assertEquals(weekPlan, f.store.plans.getPlan(weekPlan.id))
            assertTrue(
                !f.store.planReads
                    .getFocusedAction(first.id)
                    .engaged,
            )
            f.invoke(R.string.daily_finish)
            f.awaitDailyTerminal()
            f.reopen {
                assertEquals(first, plans.getPlan(first.id))
                assertEquals(weekPlan, plans.getPlan(weekPlan.id))
                assertTrue(!planReads.getFocusedAction(first.id).engaged)
                assertTrue(!planReads.getFocusedAction(weekPlan.id).engaged)
                val saved = plans.getPlan(chosen.id)!!
                assertEquals(PlanEntryStatus.FULFILLED, saved.status)
                assertEquals(active.execution.id, saved.fulfilledActivityExecutionId)
                assertEquals(chosen.id, activity(active.execution.id).planEntryId)
                assertEquals(chosen.activitySnapshotId, activity(active.execution.id).snapshotId)
                assertEquals(1L to 0L, executionCounts())
            }
        }

    private fun scaledActivityJourney(
        language: String,
        font: Float,
        interfaceScale: Int,
        textScale: Int,
        themeMode: ThemeMode = ThemeMode.SYSTEM,
    ) = journey { f ->
        val template = f.activityTemplate()
        f.store.library.pin(LibraryTemplateId.Activity(template.id))
        f.launch()
        f.applyAppearance(language, font, interfaceScale, textScale, themeMode)
        f.selectPinned(template.name)
        f.awaitDailyRuntime()
        f.dailyLanding()
        for (id in listOf(R.string.daily_pause, R.string.daily_resume, R.string.daily_finish)) {
            // The preceding command can still be refreshing and replacing Daily's controls.
            f.awaitDailyRuntime()
            val node = f.action(f.text(id))
            f.await { compose.onAllNodes(hasText(f.text(id)) and hasClickAction()).fetchSemanticsNodes().size == 1 }
            node.revealInViewport()
            val bounds = node.fetchSemanticsNode().touchBoundsInRoot
            val minimum =
                48 *
                    f
                        .host()
                        .resources.displayMetrics.density
            assertTrue(bounds.width >= minimum - 1 && bounds.height >= minimum - 1)
            f.invoke(id)
        }
        f.awaitDailyTerminal()
        f.openHistoryFact(template.name)
        f.systemBack()
        f.dailyLanding()
        f.reopen {
            assertEquals(1L to 0L, executionCounts())
            assertNull(live.getActiveSession())
        }
    }

    @Test
    fun completedReplacementUsesTheCatalogAndOnlyTransfersOneFactOnSave() =
        journey { f ->
            val store = f.store
            val zone = ZoneId.systemDefault()
            val day =
                f.seedTime
                    .atZone(zone)
                    .toLocalDate()
                    .minusDays(1)
            val start = day.atTime(10, 0, 0, 327000000).atZone(zone).toInstant()
            val source =
                ActivityEntrySource.OneOff(
                    ActivitySnapshotDraft("Потеря времени", "Сохранить заметку", TimeTrackingMode.STOPWATCH, null),
                )
            val fact = store.activityCommands.startLive(source, start, start, zone)
            store.live.pauseActiveActivity(ActivityExecutionPauseId("reading-pause"), start.plusSeconds(300))
            store.live.resumeActiveActivity(start.plusSeconds(600))
            store.live.completeActiveActivity(start.plusSeconds(2400))
            val before = requireNotNull(store.activityCommands.getHistory(fact.id))
            val library = store.library
            val folder = FolderId("books")
            library.createFolder(folder, "Книги", null, f.seedTime)
            val target =
                store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Чтение",
                        "Не копировать",
                        TimeTrackingMode.STOPWATCH,
                        null,
                        fields =
                            listOf(
                                ActivityFieldDraft(
                                    DraftIdentity.New("pages"),
                                    0,
                                    "Страницы",
                                    CustomFieldType.NUMBER,
                                    displayPrecision = 0,
                                    defaultNumberScaled = 3000,
                                ),
                            ),
                    ),
                    createdAt = f.seedTime,
                )
            val mark =
                store.authoring.createActivityTemplate(
                    ActivityTemplateDraft("Отметка", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                    createdAt = f.seedTime,
                )
            library.moveActivityTemplateToFolder(target.id, folder, f.seedTime)
            library.pin(LibraryTemplateId.Activity(target.id))
            val reusable = store.authoring.getActivityTemplate(target.id)
            f.launch()
            f.selectHistoryDay(day)
            f.openDailyRecord("daily-history-activity-" + fact.id.value)

            fun tap(tag: String) =
                f.await {
                    val moveFocus = tag == "history-replace" || tag == "history-correction-cancel"
                    tryInvokeCurrent(hasTestTag(tag), focusBeforeScroll = moveFocus)
                }

            fun editing() =
                requireNotNull(f.host().activityHistoryMutationRouteSessions.activeSession).controller.state.value

            fun draft() = requireNotNull(editing().draft)
            val choice = "history-replacement-choice-${target.id.value}"
            tap("history-replace")
            tap("history-replacement-choice-${mark.id.value}")
            compose.onNodeWithText(f.text(R.string.history_replace_would_lose_time)).assertExists()
            assertNull(draft().replacement)
            tap("catalog-folder-books")
            tap(choice)
            f.await { draft().replacement != null }
            assertEquals("Сохранить заметку", draft().shortComment)
            assertEquals(
                "3",
                draft()
                    .values.values
                    .single()
                    .numberText,
            )
            val first = draft().values.keys.single()
            inputHistoryText("history-correction-field-${first.value}", "7")
            tap("history-replace")
            tap(choice)
            f.await { compose.onAllNodes(hasTestTag("history-replacement-search")).fetchSemanticsNodes().isEmpty() }
            assertEquals("7", draft().values.getValue(first).numberText)
            assertEquals(before, store.activityCommands.getHistory(fact.id))
            tap("history-correction-cancel")
            assertNull(draft().replacement)
            assertEquals(before, store.activityCommands.getHistory(fact.id))
            assertEquals(reusable, store.authoring.getActivityTemplate(target.id))
            tap("history-replace")
            compose.onNodeWithTag("history-replacement-search").performTextReplacement("чТеН")
            f.await { compose.onAllNodes(hasTestTag("catalog-folder-books")).fetchSemanticsNodes().isEmpty() }
            tap(choice)
            f.await { draft().replacement != null }
            val field = draft().values.keys.single()
            inputHistoryText("history-correction-field-${field.value}", "7")
            f.recreate()
            assertEquals("7", draft().values.getValue(field).numberText)
            tap("history-correction-save")
            f.await { editing().refreshGeneration == 1L && editing().draft != null }
            compose.onNodeWithTag("history-correction-save").assertDoesNotExist()
            assertEquals(target.id, (editing().load as HistoryDetailLoad.Content).value.sourceTemplateId)
            f.systemBack()
            f.await { f.host().activityHistoryMutationRouteSessions.activeSession == null }
            f.openDailyRecord("daily-history-activity-" + fact.id.value)
            f.await {
                f
                    .host()
                    .activityHistoryMutationRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.draft != null
            }
            assertEquals("7", draft().values.getValue(field).numberText)
            assertEquals("Сохранить заметку", draft().shortComment)
            f.systemBack()
            f.reopen(day, expectedAllTimeCount = 1L) {
                val after = requireNotNull(activityCommands.getHistory(fact.id))
                assertEquals(reusable, authoring.getActivityTemplate(target.id))
                assertEquals(before.execution.startedAt, after.execution.startedAt)
                assertEquals(before.execution.completedAt, after.execution.completedAt)
                assertEquals(before.execution.pauses, after.execution.pauses)
                assertEquals(Duration.ofMinutes(35), statistics.global(StatisticsPeriod.AllTime).totalTrackedDuration)
                assertEquals(
                    1L,
                    statistics.activitySeries(target.statisticsSeriesId, StatisticsPeriod.AllTime).executionCount,
                )
                assertEquals(
                    java.math.BigInteger.valueOf(7000),
                    statistics
                        .numberFieldStatistics(
                            target.statisticsSeriesId,
                            StatisticsFieldId.Activity(target.fields.single().id),
                            StatisticsPeriod.AllTime,
                        ).values.totalScaled,
                )
                assertNull(live.getActiveRuntime())
            }
        }

    @Test
    fun accessibleTimedCorrectionUsesExactDuplicateExecutionAndSurvivesPhysicalReopen() =
        correctionJourney(CorrectionCase.TIMED)

    @Test
    fun russianScaledNoLiveCorrectionPreservesMissingDurationAfterPhysicalReopen() =
        correctionJourney(CorrectionCase.NO_LIVE)

    @Test
    fun accessibleFirstDstCorrectionSurvivesPhysicalReopen() = correctionJourney(CorrectionCase.DST_FIRST)

    @Test
    fun accessibleSecondDstCorrectionSurvivesPhysicalReopen() = correctionJourney(CorrectionCase.DST_SECOND)

    @Test
    fun accessibleApprovedOverlapCorrectionSurvivesPhysicalReopen() = correctionJourney(CorrectionCase.OVERLAP)

    @Test
    fun accessibleCommentOnlyCorrectionReplacesSnapshotAfterPhysicalReopen() =
        correctionJourney(CorrectionCase.COMMENT_ONLY)

    @Test
    fun accessibleUnchangedCommentPreservesSnapshotAfterPhysicalReopen() = correctionJourney(CorrectionCase.UNCHANGED)

    @Test
    fun accessibleStaleCorrectionPreservesCompetingFactsAfterPhysicalReopen() = correctionJourney(CorrectionCase.STALE)

    @Test
    fun accessibleCommittedCorrectionReloadRetryNeverReplaysWriterAfterPhysicalReopen() =
        correctionJourney(CorrectionCase.RELOAD_FAILURE)

    @Test
    fun accessibleCorrectionExplicitRetryPreservesDraftAfterOrdinarySaveFailure() =
        correctionJourney(CorrectionCase.SAVE_FAILURE)

    @Test
    fun sameTextCorrectionNumberInputFromMissingParsesAndRejectsOverflowAfterPhysicalReopen() =
        correctionJourney(CorrectionCase.NUMBER_INPUT)

    private enum class CorrectionCase {
        NUMBER_INPUT,
        TIMED,
        NO_LIVE,
        DST_FIRST,
        DST_SECOND,
        OVERLAP,
        COMMENT_ONLY,
        UNCHANGED,
        STALE,
        RELOAD_FAILURE,
        SAVE_FAILURE,
    }

    private fun correctionJourney(case: CorrectionCase) {
        val previousZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        try {
            journey { f ->
                val zone = ZoneId.of("Europe/Berlin")
                val noLive = case == CorrectionCase.NO_LIVE
                val mode = if (noLive) TimeTrackingMode.NO_LIVE_TRACKING else TimeTrackingMode.STOPWATCH
                val source =
                    f.store.authoring.createActivityTemplate(
                        ActivityTemplateDraft(
                            "Duplicate correction",
                            "Original comment",
                            mode,
                            null,
                            fields =
                                listOf(
                                    ActivityFieldDraft(
                                        DraftIdentity.New("n"),
                                        0,
                                        "Duplicate",
                                        CustomFieldType.NUMBER,
                                        unit = "kg",
                                        displayPrecision = 1,
                                        defaultNumberScaled = 12555,
                                    ),
                                    ActivityFieldDraft(
                                        DraftIdentity.New("c"),
                                        1,
                                        "Duplicate",
                                        CustomFieldType.CATEGORY,
                                        categoryOptions =
                                            listOf(
                                                ActivityCategoryOptionDraft(DraftIdentity.New("a"), 0, "Same"),
                                                ActivityCategoryOptionDraft(DraftIdentity.New("b"), 1, "Same"),
                                            ),
                                        defaultCategoryOption = DraftIdentity.New("a"),
                                    ),
                                    ActivityFieldDraft(
                                        DraftIdentity.New("t"),
                                        2,
                                        "Duplicate",
                                        CustomFieldType.TEXT,
                                        defaultText = "Configured",
                                    ),
                                    ActivityFieldDraft(
                                        DraftIdentity.New("m"),
                                        3,
                                        "Duplicate",
                                        CustomFieldType.TEXT,
                                        defaultText = "Keep configured",
                                    ),
                                    ActivityFieldDraft(
                                        DraftIdentity.New("missing-number"),
                                        4,
                                        "Duplicate",
                                        CustomFieldType.NUMBER,
                                        displayPrecision = 0,
                                        defaultNumberScaled = 9000,
                                    ),
                                ) +
                                    if (case == CorrectionCase.NUMBER_INPUT) {
                                        listOf(Long.MAX_VALUE, Long.MIN_VALUE).mapIndexed { index, value ->
                                            ActivityFieldDraft(
                                                DraftIdentity.New("boundary-$index"),
                                                5 + index,
                                                "Duplicate",
                                                CustomFieldType.NUMBER,
                                                displayPrecision = 0,
                                                defaultNumberScaled = value,
                                            )
                                        }
                                    } else {
                                        emptyList()
                                    },
                        ),
                        createdAt = f.seedTime,
                    )
                val local =
                    LocalDateTime
                        .ofInstant(
                            f.seedTime,
                            zone,
                        ).minusDays(2)
                        .withHour(8)
                        .withMinute(10)
                        .withSecond(0)
                        .withNano(0)
                val originalStart = local.atZone(zone).toInstant()
                val originalEnd = originalStart.plusSeconds(1800)
                val entry =
                    if (noLive) {
                        f.store.activityCommands.addManualNoLive(
                            ActivityEntrySource.Template(source.id),
                            originalEnd,
                            f.seedTime,
                            zone,
                        )
                    } else {
                        f.store.activityCommands.addManualTimed(
                            ActivityEntrySource.Template(source.id),
                            originalStart,
                            originalEnd,
                            f.seedTime,
                            zone,
                        )
                    }
                // An indistinguishable sibling proves that route identity never comes from row content.
                val sibling =
                    if (noLive) {
                        f.store.activityCommands.addManualNoLive(
                            ActivityEntrySource.Template(source.id),
                            originalEnd,
                            f.seedTime,
                            zone,
                        )
                    } else {
                        f.store.activityCommands.addManualTimed(
                            ActivityEntrySource.Template(source.id),
                            originalStart,
                            originalEnd,
                            f.seedTime,
                            zone,
                            overlapApproved = true,
                        )
                    }
                // Command values follow schema order; canonical reads order by frozen Field ID.
                val frozenSibling = f.store.activity(sibling.id)
                assertEquals(sibling.copy(values = sibling.values.sortedBy { it.snapshotFieldId.value }), frozenSibling)
                val originalSnapshot =
                    f.store.activityCommands
                        .getHistory(entry.id)!!
                        .snapshot
                val plan = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
                val frozenPlan = f.store.planReads.getFocusedAction(plan.id)
                val sequenceSource = f.sequenceTemplate()
                val sequence =
                    f.store.library
                        .startSequenceFromTemplate(
                            sequenceSource.id,
                            f.seedTime,
                            f.seedTime,
                            zone,
                        ).execution
                f.store.live.endSequenceEarly(f.seedTime.plusMillis(1))
                val frozenSequence = f.store.sequence(sequence.id)
                val frozenChildren = f.store.children(sequence.id)
                val sequenceDetail = f.store.history.getSequenceDetail(sequence.id)
                val before = f.store.durableFacts()
                val dst = case == CorrectionCase.DST_FIRST || case == CorrectionCase.DST_SECOND
                val changedStartLocal =
                    if (dst) {
                        LocalDateTime.parse(
                            "2025-10-26T02:10:00.123",
                        )
                    } else {
                        local
                            .minusDays(1)
                            .withHour(23)
                            .withMinute(50)
                            .withNano(123000000)
                    }
                val changedEndLocal =
                    if (dst) {
                        LocalDateTime.parse(
                            "2025-10-26T02:40:00.456",
                        )
                    } else {
                        changedStartLocal.plusMinutes(40).withNano(456000000)
                    }
                val selectedOffset =
                    if (case ==
                        CorrectionCase.DST_SECOND
                    ) {
                        ZoneOffset.ofHours(1)
                    } else if (dst) {
                        ZoneOffset.ofHours(2)
                    } else {
                        null
                    }
                val changedStart =
                    changedStartLocal.toInstant(
                        selectedOffset ?: zone.rules.getValidOffsets(changedStartLocal).single(),
                    )
                val changedEnd =
                    changedEndLocal.toInstant(
                        selectedOffset ?: zone.rules.getValidOffsets(changedEndLocal).single(),
                    )
                if (case == CorrectionCase.OVERLAP) {
                    f.store.activityCommands.addManualTimed(
                        ActivityEntrySource.Template(source.id),
                        changedStart,
                        changedEnd,
                        f.seedTime,
                        zone,
                        overlapApproved = true,
                    )
                }
                val stableBefore = f.store.durableFacts()
                val russian = noLive || case == CorrectionCase.OVERLAP
                f.useProductionAppearance(if (russian) 120 else 90, if (russian) 130 else 90)
                f.launch()
                if (russian) f.applyAppearance("ru", 2f, 120, 130)
                val attempts = AtomicInteger()
                val writes = AtomicInteger()
                val reads = AtomicInteger()
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val controller =
                    ActivityHistoryMutationController(
                        f.uiScope(),
                        entry.id,
                        { id ->
                            if (reads.incrementAndGet() == 2 &&
                                case == CorrectionCase.RELOAD_FAILURE
                            ) {
                                error("canonical reload")
                            }
                            kotlinx.coroutines.withContext(
                                kotlinx.coroutines.Dispatchers.IO,
                            ) { f.store.history.getActivityDetail(id) }
                        },
                        { id, correction, at ->
                            val attempt = attempts.incrementAndGet()
                            if (case == CorrectionCase.SAVE_FAILURE && attempt == 1) error("ordinary save failure")
                            if (case == CorrectionCase.TIMED) {
                                entered.complete(Unit)
                                release.await()
                            }
                            writes.incrementAndGet()
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                f.store.activityCommands.correctHistory(id, correction, at)
                            }
                        },
                        { _, _, _ -> error("Correction journey must not delete") },
                        Instant::now,
                        { start, end, excluded ->
                            assertEquals(entry.id, excluded)
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                f.store.activityCommands.overlapsCompletedHistory(start, end, excluded)
                            }
                        },
                    )
                compose.runOnIdle { f.host().activityHistoryMutationRouteSessions.acquire(entry.id) { controller } }
                f.selectHistoryDay(entry.primaryLocalDate)
                f.openDailyRecord("daily-history-activity-" + entry.id.value)
                f.await {
                    controller.state.value.load is HistoryDetailLoad.Content
                }
                assertEquals(
                    entry.id,
                    (controller.state.value.load as HistoryDetailLoad.Content)
                        .value.root.executionId,
                )
                f.await {
                    compose
                        .onAllNodes(
                            hasTestTag("history-correction-comment"),
                        ).fetchSemanticsNodes()
                        .isNotEmpty()
                }
                inputHistoryText("history-correction-comment", "Discard this edit")
                val obsoleteInput =
                    compose
                        .onNodeWithTag(
                            "history-correction-comment",
                        ).fetchSemanticsNode()
                        .config[SemanticsActions.SetText]
                        .action!!
                val obsoleteSave =
                    reachable(
                        compose.onNodeWithTag("history-correction-save"),
                    ).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
                f.await { tryInvokeCurrent(hasTestTag("history-correction-cancel")) }
                compose.runOnIdle {
                    obsoleteInput(AnnotatedString("obsolete"))
                    obsoleteSave()
                }
                assertEquals(stableBefore, f.store.durableFacts())
                compose.onNodeWithTag("history-correction-save").assertDoesNotExist()

                fun input(
                    tag: String,
                    text: String,
                ) {
                    inputHistoryText(tag, text)
                }
                val changesFacts =
                    case !in
                        setOf(
                            CorrectionCase.COMMENT_ONLY,
                            CorrectionCase.UNCHANGED,
                            CorrectionCase.STALE,
                            CorrectionCase.NUMBER_INPUT,
                        )
                val fields = originalSnapshot.fields.sortedBy { it.position }
                if (changesFacts) {
                    if (noLive) {
                        compose
                            .onNodeWithTag(
                                "history-correction-started",
                            ).assertDoesNotExist()
                    } else {
                        input("history-correction-started", changedStartLocal.toString())
                    }
                    input("history-correction-completed", changedEndLocal.toString())
                    input("history-correction-field-${fields[0].id.value}", "bad")
                    f.await { tryInvokeCurrent(hasTestTag("history-correction-save")) }
                    assertEquals(0, writes.get())
                    keyboard.awaitFocus(compose.onNodeWithTag("history-correction-save"))
                    if (dst) {
                        val index = if (case == CorrectionCase.DST_SECOND) 1 else 0
                        f.await {
                            tryInvokeCurrent(
                                hasTestTag("history-correction-completed-offset-$index"),
                                focusBeforeScroll = true,
                            )
                        }
                        f.await { tryInvokeCurrent(hasTestTag("history-correction-save")) }
                        keyboard.awaitFocus(compose.onNodeWithTag("history-correction-save"))
                        f.await {
                            tryInvokeCurrent(
                                hasTestTag("history-correction-started-offset-$index"),
                                focusBeforeScroll = true,
                            )
                        }
                        f.await { tryInvokeCurrent(hasTestTag("history-correction-save")) }
                    }
                    assertEquals(
                        ActivityHistoryMutationIssue.INVALID_NUMBER,
                        controller.state.value.issue,
                    )
                    // Rejection publishes before the next-frame recovery focus/scroll effect.
                    keyboard.awaitFocus(compose.onNodeWithTag("history-correction-save"))
                    input("history-correction-field-${fields[0].id.value}", "0")
                    input("history-correction-field-${fields[2].id.value}", "")
                    f.await {
                        tryInvokeCurrent(
                            hasTestTag("history-correction-field-${fields[3].id.value}-missing"),
                            focusBeforeScroll = true,
                        )
                    }
                    f.await {
                        tryInvokeCurrent(
                            hasTestTag("history-correction-field-${fields[4].id.value}-missing"),
                            focusBeforeScroll = true,
                        )
                    }
                    f.await {
                        tryInvokeCurrent(
                            hasTestTag("history-correction-option-${fields[1].categoryOptions.last().id.value}"),
                            focusBeforeScroll = true,
                        )
                    }
                }
                if (case == CorrectionCase.NUMBER_INPUT) {
                    fields.takeLast(2).forEach { field ->
                        val tag = "history-correction-field-${field.id.value}"
                        f.await { tryInvokeCurrent(hasTestTag("$tag-missing"), focusBeforeScroll = true) }
                        val text =
                            controller.state.value.draft!!
                                .values
                                .getValue(field.id)
                                .numberText
                        input(tag, text)
                        assertTrue(
                            !controller.state.value.draft!!
                                .values
                                .getValue(field.id)
                                .missing,
                        )
                        f.await { tryInvokeCurrent(hasTestTag("history-correction-save")) }
                        assertEquals(ActivityHistoryMutationIssue.INVALID_NUMBER, controller.state.value.issue)
                        assertEquals(field.id, controller.state.value.issueFieldId)
                        assertEquals(0, writes.get())
                        assertEquals(stableBefore, f.store.durableFacts())
                        f.await { tryInvokeCurrent(hasTestTag("$tag-missing"), focusBeforeScroll = true) }
                    }
                    val tag = "history-correction-field-${fields[0].id.value}"
                    f.await { tryInvokeCurrent(hasTestTag("$tag-missing"), focusBeforeScroll = true) }
                    input(tag, "12.6")
                    assertTrue(
                        !controller.state.value.draft!!
                            .values
                            .getValue(fields[0].id)
                            .missing,
                    )
                }
                if (case !in setOf(CorrectionCase.UNCHANGED, CorrectionCase.NUMBER_INPUT)) {
                    input("history-correction-comment", "Corrected comment")
                }
                val competing =
                    if (case == CorrectionCase.STALE) {
                        f.store.activityCommands
                            .correctHistory(
                                entry.id,
                                ActivityHistoryCorrection(
                                    entry.updatedAt,
                                    ActivityHistoryTimeCorrection.Timed(
                                        originalStart,
                                        originalEnd,
                                    ),
                                    zone,
                                    entry.values,
                                    "Competing comment",
                                ),
                                f.seedTime.plusSeconds(1),
                            ).execution
                    } else {
                        null
                    }
                val afterCompeting = if (competing != null) f.store.durableFacts() else null
                var retainedSave = obsoleteSave
                if (case == CorrectionCase.UNCHANGED) {
                    input("history-correction-comment", "temporary change")
                    input("history-correction-comment", originalSnapshot.shortComment.orEmpty())
                    compose.onNodeWithTag("history-correction-save").assertDoesNotExist()
                    compose.onNodeWithTag("history-correction-cancel").assertDoesNotExist()
                    compose.runOnIdle { obsoleteSave() }
                    assertEquals(0, writes.get())
                    assertEquals(0, attempts.get())
                } else {
                    val save = compose.onNodeWithTag("history-correction-save")
                    save.performSemanticsAction(SemanticsActions.RequestFocus)
                    keyboard.awaitFocus(save)
                    reachable(save)
                    retainedSave = save.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
                    save.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
                    f.await {
                        controller.state.value.isMutating ||
                            controller.state.value.overlapWarning ||
                            controller.state.value.issue != null ||
                            controller.state.value.refreshGeneration > 0
                    }
                    if (case == CorrectionCase.SAVE_FAILURE) {
                        f.await {
                            controller.state.value.issue ==
                                ActivityHistoryMutationIssue.SAVE_FAILURE
                        }
                        assertEquals(0, writes.get())
                        f.await { tryInvokeCurrent(hasTestTag("history-correction-save")) }
                    }
                    if (case == CorrectionCase.TIMED) {
                        f.await { entered.isCompleted }
                        f.systemBack()
                        assertSame(
                            controller,
                            f
                                .host()
                                .activityHistoryMutationRouteSessions.activeSession!!
                                .controller,
                        )
                        f.recreate()
                        assertSame(
                            controller,
                            f
                                .host()
                                .activityHistoryMutationRouteSessions.activeSession!!
                                .controller,
                        )
                        release.complete(Unit)
                    }
                    f.await { !controller.state.value.isMutating }
                    if (controller.state.value.overlapWarning) {
                        val oldProceed =
                            compose
                                .onNodeWithTag(
                                    "history-overlap-proceed",
                                ).fetchSemanticsNode()
                                .config[SemanticsActions.OnClick]
                                .action!!
                        f.await { tryInvokeCurrent(hasTestTag("history-overlap-cancel")) }
                        assertEquals(0, writes.get())
                        input(
                            "history-correction-comment",
                            controller.state.value.draft!!
                                .shortComment,
                        )
                        f.await { tryInvokeCurrent(hasTestTag("history-correction-save")) }
                        f.await { controller.state.value.overlapWarning }
                        compose.runOnIdle { oldProceed() }
                        assertEquals(0, writes.get())
                        val proceed =
                            reachable(
                                compose.onNodeWithTag("history-overlap-proceed"),
                            ).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
                        compose.runOnIdle {
                            proceed()
                            proceed()
                        }
                    }
                    if (competing != null) {
                        f.await {
                            controller.state.value.issue ==
                                ActivityHistoryMutationIssue.STALE &&
                                controller.state.value.load is HistoryDetailLoad.Content
                        }
                        f.await {
                            val state = controller.state.value
                            val canonical = (state.load as? HistoryDetailLoad.Content)?.value
                            canonical != null && state.draft?.expectedUpdatedAt == canonical.updatedAt
                        }
                        assertEquals(afterCompeting, f.store.durableFacts())
                    } else {
                        f.await { controller.state.value.refreshGeneration == 1L }
                        if (case == CorrectionCase.RELOAD_FAILURE) {
                            f.await {
                                controller.state.value.load is HistoryDetailLoad.Failure
                            }
                            assertTrue(controller.state.value.correctionCommitted)
                            f.await { tryInvokeCurrent(hasTestTag("history-retry")) }
                        }
                        f.await {
                            controller.state.value.load is HistoryDetailLoad.Content
                        }
                    }
                    compose.runOnIdle {
                        retainedSave()
                        retainedSave()
                        obsoleteInput(AnnotatedString("obsolete"))
                    }
                    assertEquals(1, writes.get())
                    assertEquals(if (case == CorrectionCase.SAVE_FAILURE) 2 else 1, attempts.get())
                }
                val canonical = f.store.history.getActivityDetail(entry.id)!!
                assertEquals(
                    canonical,
                    (controller.state.value.load as HistoryDetailLoad.Content)
                        .value,
                )
                val saved = f.store.activity(entry.id)
                val snapshot =
                    f.store.activityCommands
                        .getHistory(entry.id)!!
                        .snapshot
                f.systemBack()
                f.await { f.host().activityHistoryMutationRouteSessions.activeSession == null }
                val correctedDay = saved.primaryLocalDate
                f.selectHistoryDay(correctedDay)
                compose.onNodeWithTag("daily-history-activity-" + entry.id.value).revealInViewport().assertIsDisplayed()
                if (case == CorrectionCase.TIMED) {
                    f.selectHistoryDay(sibling.primaryLocalDate)
                    f.await { tryInvokeCurrent(hasTestTag("daily-history-activity-" + sibling.id.value)) }
                    f.await {
                        f
                            .host()
                            .activityHistoryMutationRouteSessions.activeSession
                            ?.controller
                            ?.state
                            ?.value
                            ?.load is HistoryDetailLoad.Content
                    }
                    f.await {
                        compose
                            .onAllNodes(
                                hasTestTag("history-correction-comment"),
                            ).fetchSemanticsNodes()
                            .isNotEmpty()
                    }
                    val other =
                        f
                            .host()
                            .activityHistoryMutationRouteSessions.activeSession!!
                            .controller
                    val otherDraft = other.state.value.draft
                    compose.runOnIdle {
                        obsoleteInput(AnnotatedString("retarget"))
                        retainedSave()
                    }
                    assertSame(otherDraft, other.state.value.draft)
                    f.systemBack()
                    f.systemBack()
                }
                val expectedStart =
                    if (noLive) {
                        null
                    } else if (changesFacts) {
                        changedStart
                    } else {
                        originalStart
                    }
                val expectedEnd = if (changesFacts) changedEnd else originalEnd
                val day = (expectedStart ?: expectedEnd).atZone(zone).toLocalDate()
                f.reopen(historyDay = day, expectedAllTimeCount = if (case == CorrectionCase.OVERLAP) 4L else 3L) {
                    assertEquals(saved, activity(entry.id))
                    assertEquals(frozenSibling, activity(sibling.id))
                    assertEquals(canonical, this.history.getActivityDetail(entry.id))
                    assertEquals(snapshot, activityCommands.getHistory(entry.id)!!.snapshot)
                    assertEquals(entry.id, saved.id)
                    assertEquals(expectedStart, saved.startedAt)
                    assertEquals(expectedEnd, saved.completedAt)
                    assertEquals(day, saved.primaryLocalDate)
                    assertEquals(zone, saved.originalZoneId)
                    assertEquals(
                        (expectedStart ?: expectedEnd).atZone(zone).offset.totalSeconds / 60,
                        saved.originalUtcOffsetMinutes,
                    )
                    assertEquals(entry.statisticsSeriesId, saved.statisticsSeriesId)
                    assertEquals(source.id, snapshot.sourceTemplateId)
                    assertEquals(source.revision, snapshot.sourceRevision)
                    assertEquals(originalSnapshot.statisticsSeriesId, snapshot.statisticsSeriesId)
                    assertNull(saved.planEntryId)
                    assertEquals(entry.deletedAt, saved.deletedAt)
                    assertEquals(entry.completionReason, saved.completionReason)
                    if (case in setOf(CorrectionCase.UNCHANGED, CorrectionCase.NUMBER_INPUT)) {
                        assertEquals(originalSnapshot, snapshot)
                    } else {
                        assertTrue(originalSnapshot.id != snapshot.id)
                        assertTrue(
                            ActivityHistoricalSnapshotPolicy
                                .isCommentOnlyReplacement(
                                    originalSnapshot,
                                    snapshot,
                                ),
                        )
                    }
                    assertEquals(source, authoring.getActivityTemplate(source.id))
                    assertEquals(plan, plans.getPlan(plan.id))
                    assertEquals(frozenPlan, planReads.getFocusedAction(plan.id))
                    assertEquals(frozenSequence, sequence(sequence.id))
                    assertEquals(frozenChildren, children(sequence.id))
                    assertEquals(sequenceDetail, this.history.getSequenceDetail(sequence.id))
                    assertNull(live.getActiveSession())
                    val durableAfter = durableFacts()
                    // Comment replacement transfers identical settings to the new snapshot owner.
                    val expectedSnapshotSettings =
                        stableBefore.getValue("activity_snapshot_settings").map { row ->
                            if (row.first() == originalSnapshot.id.value) {
                                listOf(snapshot.id.value) + row.drop(1)
                            } else {
                                row
                            }
                        }
                    assertEquals(
                        expectedSnapshotSettings.sortedBy { it.first() },
                        durableAfter.getValue("activity_snapshot_settings").sortedBy { it.first() },
                    )
                    val exempt =
                        setOf(
                            "activity_executions",
                            "activity_execution_field_values",
                            "activity_execution_pauses",
                            "activity_snapshots",
                            "activity_snapshot_settings",
                            "activity_snapshot_fields",
                            "activity_snapshot_category_options",
                        )
                    assertEquals(stableBefore.filterKeys { it !in exempt }, durableAfter.filterKeys { it !in exempt })
                    if (changesFacts) {
                        assertEquals(ActivityHistoryActualValue.Number(0), canonical.fields[0].actualValue)
                        assertEquals(ActivityHistoryActualValue.Text(""), canonical.fields[2].actualValue)
                        assertEquals(ActivityHistoryActualValue.Missing, canonical.fields[3].actualValue)
                        assertEquals(ActivityHistoryActualValue.Missing, canonical.fields[4].actualValue)
                        val number =
                            this.statistics.numberFieldStatistics(
                                source.statisticsSeriesId,
                                StatisticsFieldId.Activity(
                                    source.fields
                                        .single {
                                            it.position ==
                                                0
                                        }.id,
                                ),
                                StatisticsPeriod.AllTime,
                            )
                        assertEquals(0L, number.missingCount)
                        assertEquals(0L, number.values.minimumScaled)
                        val missingNumber =
                            this.statistics.numberFieldStatistics(
                                source.statisticsSeriesId,
                                StatisticsFieldId.Activity(
                                    source.fields
                                        .single {
                                            it.position ==
                                                4
                                        }.id,
                                ),
                                StatisticsPeriod.AllTime,
                            )
                        assertEquals(1L, missingNumber.missingCount)
                        assertEquals(if (case == CorrectionCase.OVERLAP) 2L else 1L, missingNumber.recordedCount)
                        assertEquals(
                            snapshot.fields[1]
                                .categoryOptions
                                .last()
                                .id,
                            (canonical.fields[1].actualValue as ActivityHistoryActualValue.Category).optionId,
                        )
                    }
                    if (!changesFacts) {
                        val expected = if (case == CorrectionCase.NUMBER_INPUT) 12600L else 12555L
                        assertEquals(ActivityHistoryActualValue.Number(expected), canonical.fields[0].actualValue)
                    }
                    if (case == CorrectionCase.NUMBER_INPUT) {
                        assertEquals(originalSnapshot.id, saved.snapshotId)
                        assertEquals(originalSnapshot.shortComment, snapshot.shortComment)
                        val number =
                            this.statistics.numberFieldStatistics(
                                source.statisticsSeriesId,
                                StatisticsFieldId.Activity(source.fields.single { it.position == 0 }.id),
                                StatisticsPeriod.AllTime,
                            )
                        assertEquals(12555L, number.values.minimumScaled)
                        assertEquals(12600L, number.values.maximumScaled)
                        assertEquals(java.math.BigInteger.valueOf(25155), number.values.totalScaled)
                        fields.takeLast(2).forEach { field ->
                            assertEquals(
                                ActivityHistoryActualValue.Missing,
                                canonical.fields.single { it.id == field.id }.actualValue,
                            )
                        }
                    }
                    val statistics = statistics.activitySeries(source.statisticsSeriesId, StatisticsPeriod.AllTime)
                    assertEquals(2L + if (case == CorrectionCase.OVERLAP) 1L else 0L, statistics.executionCount)
                    assertEquals(if (noLive) 0L else statistics.executionCount, statistics.durations.sampleCount)
                    assertEquals(
                        if (noLive) null else Duration.between(expectedStart, expectedEnd),
                        saved.activeDuration,
                    )
                    if (competing != null) assertEquals(competing, saved)
                    if (case == CorrectionCase.UNCHANGED) assertEquals(stableBefore, durableFacts())
                }
            }
        } finally {
            TimeZone.setDefault(previousZone)
        }
    }

    @Test
    fun manualEntryKeepsTypedDateAndTimeAcrossPinnedFolderAndGlobalChoices() =
        journey { f ->
            val library = f.store.library
            val home = FolderId("at-home")
            val shelf = FolderId("reading")
            val zone = ZoneId.systemDefault()
            val day =
                f.seedTime
                    .atZone(zone)
                    .toLocalDate()
                    .minusDays(2)
            library.createFolder(home, "Дома", null, f.seedTime)
            library.createFolder(shelf, "Книги", home, f.seedTime)

            fun create(name: String) =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(name, null, TimeTrackingMode.STOPWATCH, null),
                    createdAt = f.seedTime,
                )
            val first = create("Почта")
            val second = create("Чтение")
            val journal = create("Научный журнал")
            library.pin(LibraryTemplateId.Activity(first.id))
            library.moveActivityTemplateToFolder(second.id, shelf, f.seedTime)
            library.moveActivityTemplateToFolder(journal.id, home, f.seedTime)
            f.launch()
            f.selectHistoryDay(day)
            f.invoke(R.string.day_add_record)
            f.await { f.host().manualActivityEntryRouteSessions.activeSession != null }
            val controller = requireNotNull(f.host().manualActivityEntryRouteSessions.activeSession).controller

            fun tap(tag: String) = f.await { tryInvokeCurrent(hasTestTag(tag)) }

            fun select(id: ActivityTemplateId) {
                tap("manual-history-activity-${id.value}")
                f.await {
                    (controller.state.value.selected as? ManualEntryLoad.Content)?.value?.id == id
                }
            }
            val from = day.atTime(10, 5)
            val until = day.atTime(10, 45)
            select(first.id)
            assertTrue(
                controller.state.value.completedText
                    .startsWith(day.toString()),
            )
            inputHistoryText("manual-history-started", from.toString())
            inputHistoryText("manual-history-completed", until.toString())
            val typed = controller.state.value
            tap("manual-history-source")
            tap("catalog-folder-at-home")
            tap("catalog-folder-reading")
            select(second.id)
            assertEquals(typed.startedText, controller.state.value.startedText)
            assertEquals(typed.completedText, controller.state.value.completedText)
            tap("manual-history-source")
            compose.onNodeWithTag("manual-history-search").performTextReplacement("журнал")
            f.await {
                controller.state.value.location.searching &&
                    controller.state.value.catalog is ManualEntryLoad.Content
            }
            f.recreate()
            select(journal.id)
            assertEquals(typed.startedText, controller.state.value.startedText)
            assertEquals(typed.completedText, controller.state.value.completedText)
            assertEquals(
                0L,
                f.store.statistics
                    .global(StatisticsPeriod.AllTime)
                    .topLevelExecutionCount,
            )
            tap("manual-history-save")
            f.await { f.host().manualActivityEntryRouteSessions.activeSession == null }
            f.reopen(day, expectedAllTimeCount = 1L) {
                val record = statistics.activitySeries(journal.statisticsSeriesId, StatisticsPeriod.AllTime)
                assertEquals(1L, record.executionCount)
                assertEquals(Duration.ofMinutes(40), statistics.global(StatisticsPeriod.AllTime).totalTrackedDuration)
                assertNull(daily.getActive())
            }
        }

    @Test
    fun untouchedManualNumberDefaultsAndRestorationStayExactAfterPhysicalReopen() =
        manualNumberDefaultsJourney(ManualNumberCase.UNTOUCHED)

    @Test
    fun explicitlyEditedManualNumberUsesInputPrecisionAfterPhysicalReopen() =
        manualNumberDefaultsJourney(ManualNumberCase.EDITED)

    @Test
    fun sameTextManualNumberInputFromMissingParsesAndRejectsOverflowAfterPhysicalReopen() =
        manualNumberDefaultsJourney(ManualNumberCase.FROM_MISSING)

    private enum class ManualNumberCase {
        UNTOUCHED,
        EDITED,
        FROM_MISSING,
    }

    private fun manualNumberDefaultsJourney(case: ManualNumberCase) =
        journey { f ->
            val edited = case != ManualNumberCase.UNTOUCHED
            val fromMissing = case == ManualNumberCase.FROM_MISSING
            val defaults =
                listOf(
                    12555L,
                    Long.MAX_VALUE,
                    Long.MIN_VALUE,
                    Long.MAX_VALUE - 1,
                    Long.MIN_VALUE + 1,
                    -12555L,
                    0L,
                    null,
                )
            val source =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Exact defaults",
                        null,
                        TimeTrackingMode.STOPWATCH,
                        null,
                        fields =
                            defaults.mapIndexed { index, scaled ->
                                ActivityFieldDraft(
                                    DraftIdentity.New("number-$index"),
                                    index,
                                    "Duplicate",
                                    CustomFieldType.NUMBER,
                                    displayPrecision = if (index in 1..4) 0 else 1,
                                    defaultNumberScaled = scaled,
                                )
                            },
                    ),
                    createdAt = f.seedTime,
                )
            val plan = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val fields = source.fields.sortedBy { it.position }
            val before = f.store.durableFacts()
            f.launch()
            f.invoke(R.string.day_add_record)
            f.await { f.host().manualActivityEntryRouteSessions.activeSession != null }
            val controller =
                f
                    .host()
                    .manualActivityEntryRouteSessions.activeSession!!
                    .controller
            f.await { controller.state.value.catalog is ManualEntryLoad.Content }
            f.await { tryInvokeCurrent(hasTestTag("manual-history-activity-${source.id.value}")) }
            f.await { controller.state.value.selected is ManualEntryLoad.Content }
            val local =
                LocalDateTime
                    .ofInstant(
                        f.seedTime,
                        ZoneId.systemDefault(),
                    ).minusDays(2)
                    .withHour(12)
                    .withMinute(0)
                    .withSecond(0)
                    .withNano(0)
            inputHistoryText("manual-history-started", local.minusHours(1).toString().replace('T', ' '))
            inputHistoryText("manual-history-completed", local.toString().replace('T', ' '))
            fields.take(6).forEach { field ->
                val tag = "entry-field-${field.id.value}-missing"
                f.await { tryInvokeCurrent(hasTestTag(tag), focusBeforeScroll = true) }
                f.await { tryInvokeCurrent(hasTestTag(tag), focusBeforeScroll = true) }
            }
            if (fromMissing) {
                fields.slice(1..4).forEach { field ->
                    val tag = "entry-field-${field.id.value}"
                    f.await { tryInvokeCurrent(hasTestTag("$tag-missing"), focusBeforeScroll = true) }
                    val text =
                        controller.state.value.values
                            .getValue(field.id)
                            .numberText
                    inputHistoryText("$tag-actual", text)
                    // Close the input window before scrolling the long form. Save must recover focus itself.
                    keyboard.closeKeyboard(compose.onNodeWithTag("$tag-actual").assertIsFocused())
                    assertTrue(
                        !controller.state.value.values
                            .getValue(field.id)
                            .missing,
                    )
                    f.await { tryInvokeCurrent(hasTestTag("manual-history-save")) }
                    assertEquals(
                        ManualEntryCommand.Invalid(ManualEntryIssue.INVALID_NUMBER, field.id),
                        controller.state.value.command,
                    )
                    keyboard.awaitFocus(compose.onNodeWithTag("manual-history-save"))
                    assertEquals(before, f.store.durableFacts())
                    // Leave this invalid input Missing; an explicit edit must remain edited after toggles.
                    f.await { tryInvokeCurrent(hasTestTag("$tag-missing"), focusBeforeScroll = true) }
                }
            }
            if (edited) {
                val field = fields.first()
                val tag = "entry-field-${field.id.value}"
                if (fromMissing) {
                    f.await { tryInvokeCurrent(hasTestTag("$tag-missing"), focusBeforeScroll = true) }
                } else {
                    inputHistoryText("$tag-actual", "12")
                }
                inputHistoryText("$tag-actual", "12.6")
                keyboard.closeKeyboard(compose.onNodeWithTag("$tag-actual").assertIsFocused())
                assertTrue(
                    !controller.state.value.values
                        .getValue(field.id)
                        .missing,
                )
            }
            assertEquals(before, f.store.durableFacts())
            f.await { tryInvokeCurrent(hasTestTag("manual-history-save")) }
            f.await { controller.state.value.command is ManualEntryCommand.Committed }
            val committed = (controller.state.value.command as ManualEntryCommand.Committed).execution
            f.await { f.host().manualActivityEntryRouteSessions.activeSession == null }
            val day = local.minusHours(1).toLocalDate()
            val root =
                f.store.history
                    .getCompletedRoots(CompletedHistoryQuery(HistoryDateRange(day, day), 10))
                    .single()
            assertEquals(committed.id, (root as CompletedActivityHistoryRoot).executionId)
            f.reopen(historyDay = day) {
                assertEquals(1L to 0L, executionCounts())
                assertNull(live.getActiveSession())
                assertEquals(source, authoring.getActivityTemplate(source.id))
                assertEquals(plan, plans.getPlan(plan.id))
                val execution = activity(committed.id)
                // Command values follow schema order; canonical reads order by frozen Field ID.
                assertEquals(
                    committed.copy(values = committed.values.sortedBy { it.snapshotFieldId.value }),
                    execution,
                )
                assertNull(execution.planEntryId)
                assertEquals(ActivityCompletionReason.MANUAL_HISTORY_ENTRY, execution.completionReason)
                val aggregate = activityCommands.getHistory(execution.id)!!
                assertEquals(source.id, aggregate.snapshot.sourceTemplateId)
                assertEquals(source.revision, aggregate.snapshot.sourceRevision)
                assertEquals(source.statisticsSeriesId, aggregate.snapshot.statisticsSeriesId)
                val detail = history.getActivityDetail(execution.id)!!
                val stats = statistics.seriesDetail(source.statisticsSeriesId, StatisticsPeriod.AllTime).fields
                fields.forEachIndexed { index, field ->
                    val frozen = aggregate.snapshot.fields.single { it.sourceFieldId == field.id }
                    val projected = detail.fields.single { it.id == frozen.id }
                    val expected =
                        when {
                            fromMissing && index in 1..4 -> null
                            edited && index == 0 -> 12600L
                            else -> defaults[index]
                        }
                    assertEquals(defaults[index], frozen.defaultNumberScaled)
                    assertEquals(
                        defaults[index]?.let {
                            com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
                                .Number(
                                    it,
                                )
                        }
                            ?: com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue.Missing,
                        projected.configuredValue,
                    )
                    assertEquals(
                        expected?.let { ActivityHistoryActualValue.Number(it) } ?: ActivityHistoryActualValue.Missing,
                        projected.actualValue,
                    )
                    val number =
                        (
                            stats.single {
                                it.field.id == StatisticsFieldId.Activity(field.id)
                            } as StatisticsFieldDetail.Number
                        ).statistics
                    assertEquals(if (expected == null) 1L else 0L, number.missingCount)
                    assertEquals(expected, number.values.minimumScaled)
                    assertEquals(expected, number.values.maximumScaled)
                    assertEquals(
                        expected?.let { java.math.BigInteger.valueOf(it) } ?: java.math.BigInteger.ZERO,
                        number.values.totalScaled,
                    )
                }
            }
        }

    @Test
    fun englishManualCategoryErrorTargetsOnlyInvalidDuplicateFieldAndRecoversAfterReopen() =
        manualCategoryErrorJourney("en")

    @Test
    fun russianManualCategoryErrorTargetsOnlyInvalidDuplicateFieldAndRecoversAfterReopen() =
        manualCategoryErrorJourney("ru")

    private fun manualCategoryErrorJourney(language: String) =
        journey { f ->
            val source =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Category validation",
                        null,
                        TimeTrackingMode.NO_LIVE_TRACKING,
                        null,
                        fields =
                            (0..1).map { index ->
                                val option = DraftIdentity.New("option-$index")
                                ActivityFieldDraft(
                                    DraftIdentity.New("category-$index"),
                                    index,
                                    "Duplicate",
                                    CustomFieldType.CATEGORY,
                                    defaultCategoryOption = option.takeIf { index == 0 },
                                    categoryOptions = listOf(ActivityCategoryOptionDraft(option, 0, "Duplicate")),
                                )
                            },
                    ),
                    createdAt = f.seedTime,
                )
            val fields = source.fields.sortedBy { it.position }
            val before = f.store.durableFacts()
            f.launch()
            f.applyAppearance(language, 1f, 100, 100)
            f.invoke(R.string.day_add_record)
            f.await { f.host().manualActivityEntryRouteSessions.activeSession != null }
            val controller =
                f
                    .host()
                    .manualActivityEntryRouteSessions.activeSession!!
                    .controller
            f.await { controller.state.value.catalog is ManualEntryLoad.Content }
            f.await { tryInvokeCurrent(hasTestTag("manual-history-activity-${source.id.value}")) }
            f.await { controller.state.value.selected is ManualEntryLoad.Content }
            val invalidField = fields[1]
            // Inject the former SetPresent request without an answer. Recovery still targets the second
            // of two identically named fields, through real localized UI and a physical database reopen.
            compose.runOnIdle { controller.dispatch(ManualActivityEntryAction.SetPresent(invalidField.id)) }
            f.await { tryInvokeCurrent(hasTestTag("manual-history-save")) }
            f.await {
                controller.state.value.command ==
                    ManualEntryCommand.Invalid(ManualEntryIssue.INVALID_CATEGORY, invalidField.id)
            }
            keyboard.awaitFocus(compose.onNodeWithTag("manual-history-save"))
            assertEquals(before, f.store.durableFacts())
            val errorKey = androidx.compose.ui.semantics.SemanticsProperties.Error
            for (unmerged in listOf(false, true)) {
                val errors =
                    compose
                        .onAllNodes(
                            SemanticsMatcher.keyIsDefined(errorKey),
                            useUnmergedTree = unmerged,
                        ).fetchSemanticsNodes()
                assertEquals(1, errors.size)
                assertEquals(
                    "entry-field-${invalidField.id.value}-group",
                    errors.single().config[androidx.compose.ui.semantics.SemanticsProperties.TestTag],
                )
                fields.forEach { field ->
                    val config =
                        compose
                            .onNodeWithTag(
                                "entry-field-${field.id.value}-group",
                                useUnmergedTree = unmerged,
                            ).fetchSemanticsNode()
                            .config
                    assertEquals(field.id == invalidField.id, config.contains(errorKey))
                    if (field.id ==
                        invalidField.id
                    ) {
                        assertEquals(f.text(R.string.manual_history_invalid_category), config[errorKey])
                    }
                }
            }
            val chosen = invalidField.categoryOptions.single()
            f.await {
                tryInvokeCurrent(
                    hasTestTag("entry-option-${chosen.id.value}"),
                    focusBeforeScroll = true,
                )
            }
            assertEquals(ManualEntryCommand.Idle, controller.state.value.command)
            for (unmerged in listOf(false, true)) {
                fields.forEach { field ->
                    assertFalse(
                        compose
                            .onNodeWithTag(
                                "entry-field-${field.id.value}-group",
                                useUnmergedTree = unmerged,
                            ).fetchSemanticsNode()
                            .config
                            .contains(errorKey),
                    )
                }
            }
            assertEquals(before, f.store.durableFacts())
            f.await { tryInvokeCurrent(hasTestTag("manual-history-save")) }
            f.await { controller.state.value.command is ManualEntryCommand.Committed }
            val execution = (controller.state.value.command as ManualEntryCommand.Committed).execution
            f.await { f.host().manualActivityEntryRouteSessions.activeSession == null }
            f.reopen(historyDay = execution.primaryLocalDate) {
                assertEquals(1L to 0L, executionCounts())
                // Compare every fact while accounting for canonical Field-value row ordering.
                assertEquals(
                    execution.copy(values = execution.values.sortedBy { it.snapshotFieldId.value }),
                    activity(execution.id),
                )
                assertNull(execution.planEntryId)
                assertEquals(ActivityCompletionReason.MANUAL_HISTORY_ENTRY, execution.completionReason)
                val aggregate = activityCommands.getHistory(execution.id)!!
                assertEquals(source.revision, aggregate.snapshot.sourceRevision)
                val detail = history.getActivityDetail(execution.id)!!
                val stats = statistics.seriesDetail(source.statisticsSeriesId, StatisticsPeriod.AllTime).fields
                fields.forEach { field ->
                    val frozen = aggregate.snapshot.fields.single { it.sourceFieldId == field.id }
                    val actual =
                        detail.fields
                            .single {
                                it.id == frozen.id
                            }.actualValue as ActivityHistoryActualValue.Category
                    assertEquals(
                        field.categoryOptions.single().id,
                        frozen.categoryOptions
                            .single {
                                it.id ==
                                    actual.optionId
                            }.sourceOptionId,
                    )
                    val category =
                        (
                            stats.single {
                                it.field.id == StatisticsFieldId.Activity(field.id)
                            } as StatisticsFieldDetail.Category
                        ).statistics
                    assertEquals(0L, category.missingCount)
                    assertEquals(
                        1L,
                        category.values
                            .single {
                                it.id ==
                                    StatisticsCategoryOptionId.ActivitySource(field.categoryOptions.single().id)
                            }.count,
                    )
                }
            }
        }

    @Test
    fun accessibleTimedManualEntryRetainsExactValuesAndProvenanceAfterPhysicalReopen() =
        manualEntryJourney(TimeTrackingMode.STOPWATCH)

    @Test
    fun russianScaledNoLiveManualEntryRetainsMissingDurationAfterPhysicalReopen() =
        manualEntryJourney(TimeTrackingMode.NO_LIVE_TRACKING, language = "ru", font = 2f)

    @Test
    fun accessibleTimerManualEntryKeepsTargetAndOvertimeIntervalAfterPhysicalReopen() =
        manualEntryJourney(TimeTrackingMode.TIMER)

    @Test
    fun accessibleFirstDstOccurrenceSurvivesPhysicalReopen() =
        manualEntryJourney(TimeTrackingMode.STOPWATCH, overlapOffset = 0)

    @Test
    fun accessibleSecondDstOccurrenceSurvivesPhysicalReopen() =
        manualEntryJourney(TimeTrackingMode.STOPWATCH, overlapOffset = 1)

    @Test
    fun accessibleHistoricalOverlapNeedsExplicitApprovalAndSurvivesPhysicalReopen() =
        manualEntryJourney(TimeTrackingMode.STOPWATCH, existingOverlap = true)

    @Suppress("LongParameterList")
    private fun manualEntryJourney(
        mode: TimeTrackingMode,
        language: String = "en",
        font: Float = 1f,
        overlapOffset: Int? = null,
        existingOverlap: Boolean = false,
    ) {
        val originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        try {
            journey { f ->
                val zone = ZoneId.of("Europe/Berlin")
                val optionA = DraftIdentity.New("a")
                val optionB = DraftIdentity.New("b")
                val source =
                    f.store.authoring.createActivityTemplate(
                        ActivityTemplateDraft(
                            "Duplicate manual source",
                            null,
                            mode,
                            if (mode == TimeTrackingMode.TIMER) Duration.ofMinutes(10) else null,
                            fields =
                                listOf(
                                    ActivityFieldDraft(
                                        DraftIdentity.New("number"),
                                        0,
                                        "Duplicate",
                                        CustomFieldType.NUMBER,
                                        unit = "km",
                                        displayPrecision = 2,
                                        defaultNumberScaled = 1000,
                                    ),
                                    ActivityFieldDraft(
                                        DraftIdentity.New("category"),
                                        1,
                                        "Duplicate",
                                        CustomFieldType.CATEGORY,
                                        defaultCategoryOption = optionA,
                                        categoryOptions =
                                            listOf(
                                                ActivityCategoryOptionDraft(optionA, 0, "Same"),
                                                ActivityCategoryOptionDraft(optionB, 1, "Same"),
                                            ),
                                    ),
                                    ActivityFieldDraft(
                                        DraftIdentity.New("text"),
                                        2,
                                        "Duplicate",
                                        CustomFieldType.TEXT,
                                        defaultText = "configured",
                                    ),
                                    ActivityFieldDraft(
                                        DraftIdentity.New("missing"),
                                        3,
                                        "Duplicate",
                                        CustomFieldType.TEXT,
                                        defaultText = "keep only in configuration",
                                    ),
                                ),
                        ),
                        createdAt = f.seedTime,
                    )
                val other =
                    f.store.authoring.createActivityTemplate(
                        ActivityTemplateDraft(source.name, null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                        createdAt = f.seedTime,
                    )
                val plan = f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime)
                val startLocal =
                    if (overlapOffset != null) {
                        LocalDateTime.parse("2025-10-26T02:10")
                    } else {
                        LocalDateTime
                            .ofInstant(
                                f.seedTime,
                                zone,
                            ).minusDays(2)
                            .withHour(23)
                            .withMinute(50)
                            .withSecond(0)
                            .withNano(0)
                    }
                val endLocal = startLocal.plusMinutes(if (overlapOffset != null) 30 else 40)
                val offset = overlapOffset?.let { if (it == 0) ZoneOffset.ofHours(2) else ZoneOffset.ofHours(1) }
                val start = startLocal.toInstant(offset ?: zone.rules.getValidOffsets(startLocal).single())
                val end = endLocal.toInstant(offset ?: zone.rules.getValidOffsets(endLocal).single())
                val previous =
                    if (existingOverlap) {
                        f.store.activityCommands.addManualTimed(
                            ActivityEntrySource.Template(source.id),
                            start,
                            end,
                            f.seedTime,
                            zone,
                            expectedTemplateRevision = source.revision,
                        )
                    } else {
                        null
                    }
                val before = f.store.durableFacts()
                f.useProductionAppearance(if (language == "en") 90 else 120, if (language == "en") 90 else 130)
                f.launch()
                if (language != "en") f.applyAppearance(language, font, 120, 130)
                f.invoke(R.string.day_add_record)
                f.await { f.host().manualActivityEntryRouteSessions.activeSession != null }
                val entryController =
                    f
                        .host()
                        .manualActivityEntryRouteSessions.activeSession!!
                        .controller
                f.await {
                    entryController.state.value.catalog is ManualEntryLoad.Content
                }
                compose.waitForIdle()
                val landing = compose.onNodeWithTag("manual-entry-heading")
                landing.assertIsFocused()
                // Native Tab moves away from the route landing without selecting or writing.
                landing.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Tab) }
                val search = compose.onNodeWithTag("manual-history-search")
                search.assertIsFocused()
                search.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Tab) }
                val create = compose.onNodeWithTag("manual-history-new")
                create.assertIsFocused()
                create.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Tab) }
                val section = compose.onNode(isFocused() and hasClickAction())
                section.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
                section.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Tab) }
                val firstRow =
                    (entryController.state.value.catalog as ManualEntryLoad.Content)
                        .value
                        .first()
                compose.onNodeWithTag("manual-history-activity-${firstRow.id.value}").assertIsFocused()
                assertEquals(before, f.store.durableFacts())
                f.await { tryInvokeCurrent(hasTestTag("manual-history-activity-${source.id.value}")) }
                val controller =
                    f
                        .host()
                        .manualActivityEntryRouteSessions.activeSession!!
                        .controller
                f.await {
                    controller.state.value.selected is ManualEntryLoad.Content
                }
                assertEquals(
                    source,
                    (controller.state.value.selected as ManualEntryLoad.Content)
                        .value,
                )
                f.await { tryInvokeCurrent(hasTestTag("manual-history-source")) }
                compose.onNodeWithTag("manual-history-activity-${source.id.value}").assertIsSelected()
                compose.onNodeWithTag("manual-history-activity-${other.id.value}").assertIsNotSelected()
                f.await { tryInvokeCurrent(hasTestTag("manual-history-source")) }

                fun input(
                    tag: String,
                    value: String,
                ) {
                    inputHistoryText(tag, value)
                }
                if (mode !=
                    TimeTrackingMode.NO_LIVE_TRACKING
                ) {
                    input("manual-history-started", startLocal.toString().replace('T', ' '))
                } else {
                    compose.onNodeWithTag("manual-history-started").assertDoesNotExist()
                }
                input("manual-history-completed", endLocal.toString().replace('T', ' '))
                val completionInput = reachable(compose.onNodeWithTag("manual-history-completed"))
                completionInput.performSemanticsAction(SemanticsActions.RequestFocus)
                completionInput.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Tab) }
                val comment = compose.onNodeWithTag("manual-history-comment").assertIsFocused()
                val note = "Pause by the bridge"
                comment.performTextReplacement(note)
                comment.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Tab) }
                val fields = source.fields.sortedBy { it.position }
                compose.onNodeWithTag("entry-field-${fields[0].id.value}-actual").assertIsFocused()
                assertEquals(endLocal.toString().replace('T', ' '), controller.state.value.completedText)

                fun rejectSave(expected: ManualEntryCommand.Invalid) {
                    f.await { tryInvokeCurrent(hasTestTag("manual-history-save")) }
                    f.await { controller.state.value.command == expected }
                    // Observe production recovery before scrolling away; requesting focus here
                    // would mask a broken recovery effect and race its bring-into-view scroll.
                    keyboard.awaitFocus(compose.onNodeWithTag("manual-history-save"))
                    assertEquals(before, f.store.durableFacts())
                }

                input("entry-field-${fields[0].id.value}-actual", "bad")
                if (overlapOffset != null) {
                    // Timestamp admission precedes Field validation, one endpoint at a time.
                    rejectSave(ManualEntryCommand.Invalid(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME))
                    assertEquals(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME, controller.state.value.completedIssue)
                    f.await {
                        tryInvokeCurrent(
                            hasTestTag("manual-history-completed-offset-$overlapOffset"),
                            focusBeforeScroll = true,
                        )
                    }
                    compose.onNodeWithTag("manual-history-completed-offset-$overlapOffset").assertIsSelected()
                    rejectSave(ManualEntryCommand.Invalid(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME))
                    assertEquals(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME, controller.state.value.startedIssue)
                    f.await {
                        tryInvokeCurrent(
                            hasTestTag("manual-history-started-offset-$overlapOffset"),
                            focusBeforeScroll = true,
                        )
                    }
                    compose.onNodeWithTag("manual-history-started-offset-$overlapOffset").assertIsSelected()
                }
                rejectSave(ManualEntryCommand.Invalid(ManualEntryIssue.INVALID_NUMBER, fields[0].id))
                input("entry-field-${fields[0].id.value}-actual", "0")
                input("entry-field-${fields[2].id.value}-actual", "")
                f.await {
                    tryInvokeCurrent(
                        hasTestTag("entry-field-${fields[3].id.value}-missing"),
                        focusBeforeScroll = true,
                    )
                }
                val chosen = fields[1].categoryOptions.last()
                f.await {
                    tryInvokeCurrent(
                        hasTestTag("entry-option-${chosen.id.value}"),
                        focusBeforeScroll = true,
                    )
                }
                compose.onNodeWithTag("entry-option-${chosen.id.value}").assertIsSelected()
                compose
                    .onNodeWithTag(
                        "entry-option-${fields[1].categoryOptions.first().id.value}",
                    ).assertIsNotSelected()
                assertEquals(before, f.store.durableFacts())
                if (language == "en") {
                    f.recreate()
                    assertSame(
                        controller,
                        f
                            .host()
                            .manualActivityEntryRouteSessions.activeSession!!
                            .controller,
                    )
                }
                val save = compose.onNodeWithTag("manual-history-save")
                save.performSemanticsAction(SemanticsActions.RequestFocus)
                keyboard.awaitFocus(save)
                reachable(save)
                val retainedSave = save.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
                save.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
                if (existingOverlap) {
                    f.await {
                        controller.state.value.command is ManualEntryCommand.Overlap
                    }
                    assertEquals(before, f.store.durableFacts())
                    f.await { tryInvokeCurrent(hasTestTag("manual-history-overlap-cancel")) }
                    assertEquals(before, f.store.durableFacts())
                    f.await { tryInvokeCurrent(hasTestTag("manual-history-save")) }
                    f.await { tryInvokeCurrent(hasTestTag("manual-history-overlap-proceed")) }
                }
                f.await { f.host().manualActivityEntryRouteSessions.activeSession == null }
                compose.runOnIdle {
                    retainedSave()
                    retainedSave()
                }
                f.dailyLanding()
                val day =
                    if (mode ==
                        TimeTrackingMode.NO_LIVE_TRACKING
                    ) {
                        endLocal.toLocalDate()
                    } else {
                        startLocal.toLocalDate()
                    }
                val rows = f.store.history.getCompletedRoots(CompletedHistoryQuery(HistoryDateRange(day, day), 10))
                val saved =
                    rows.filterIsInstance<CompletedActivityHistoryRoot>().single {
                        it.executionId !=
                            previous?.id
                    }
                val frozen =
                    f.store.activityCommands
                        .getHistory(saved.executionId)!!
                        .snapshot
                f.reopen(historyDay = day) {
                    assertEquals(note, activityCommands.getHistory(saved.executionId)!!.snapshot.shortComment)
                    assertEquals((if (existingOverlap) 2L else 1L) to 0L, executionCounts())
                    assertNull(live.getActiveSession())
                    assertEquals(source, authoring.getActivityTemplate(source.id))
                    assertEquals(other, authoring.getActivityTemplate(other.id))
                    assertEquals(plan, plans.getPlan(plan.id))
                    val entry = activity(saved.executionId)
                    assertEquals(ActivityCompletionReason.MANUAL_HISTORY_ENTRY, entry.completionReason)
                    assertNull(entry.planEntryId)
                    assertEquals(zone, entry.originalZoneId)
                    assertEquals(
                        zone.rules
                            .getOffset(
                                if (mode ==
                                    TimeTrackingMode.NO_LIVE_TRACKING
                                ) {
                                    end
                                } else {
                                    start
                                },
                            ).totalSeconds /
                            60,
                        entry.originalUtcOffsetMinutes,
                    )
                    assertEquals(day, entry.primaryLocalDate)
                    assertEquals(end, entry.completedAt)
                    assertEquals(if (mode == TimeTrackingMode.NO_LIVE_TRACKING) null else start, entry.startedAt)
                    assertEquals(
                        if (mode ==
                            TimeTrackingMode.NO_LIVE_TRACKING
                        ) {
                            null
                        } else {
                            Duration.between(start, end)
                        },
                        entry.activeDuration,
                    )
                    assertEquals(frozen, activityCommands.getHistory(saved.executionId)!!.snapshot)
                    assertEquals(source.id, frozen.sourceTemplateId)
                    assertEquals(source.revision, frozen.sourceRevision)
                    assertEquals(source.statisticsSeriesId, frozen.statisticsSeriesId)
                    assertEquals(source.timerTarget, frozen.timerTarget)
                    val detail = history.getActivityDetail(entry.id)!!

                    fun actual(position: Int) =
                        detail.fields
                            .single {
                                it.id ==
                                    frozen.fields.single { field -> field.sourceFieldId == fields[position].id }.id
                            }.actualValue
                    assertEquals(ActivityHistoryActualValue.Number(0), actual(0))
                    assertEquals(ActivityHistoryActualValue.Text(""), actual(2))
                    assertEquals(ActivityHistoryActualValue.Missing, actual(3))
                    val category = actual(1) as ActivityHistoryActualValue.Category
                    assertEquals(
                        chosen.id,
                        frozen.fields
                            .flatMap { it.categoryOptions }
                            .single {
                                it.id ==
                                    category.optionId
                            }.sourceOptionId,
                    )
                    val fieldStatistics =
                        statistics
                            .seriesDetail(
                                source.statisticsSeriesId,
                                StatisticsPeriod.AllTime,
                            ).fields
                    val number =
                        (
                            fieldStatistics.single { it.field.id == StatisticsFieldId.Activity(fields[0].id) }
                                as StatisticsFieldDetail.Number
                        ).statistics
                    assertEquals(0L, number.missingCount)
                    assertEquals(0L, number.values.minimumScaled)
                    assertEquals(
                        java.math.BigInteger.valueOf(if (existingOverlap) 1000 else 0),
                        number.values.totalScaled,
                    )
                    val categories =
                        (
                            fieldStatistics.single { it.field.id == StatisticsFieldId.Activity(fields[1].id) }
                                as StatisticsFieldDetail.Category
                        ).statistics
                    assertEquals(
                        1L,
                        categories.values
                            .single {
                                it.id ==
                                    StatisticsCategoryOptionId.ActivitySource(chosen.id)
                            }.count,
                    )
                    assertEquals(2, fieldStatistics.filterIsInstance<StatisticsFieldDetail.Text>().size)
                    val statistics = statistics.activitySeries(source.statisticsSeriesId, StatisticsPeriod.AllTime)
                    assertEquals(if (existingOverlap) 2L else 1L, statistics.executionCount)
                    assertEquals(
                        if (mode ==
                            TimeTrackingMode.NO_LIVE_TRACKING
                        ) {
                            0L
                        } else {
                            statistics.executionCount
                        },
                        statistics.durations.sampleCount,
                    )
                    assertEquals(
                        if (mode ==
                            TimeTrackingMode.NO_LIVE_TRACKING
                        ) {
                            Duration.ZERO
                        } else {
                            Duration.between(start, end).multipliedBy(statistics.executionCount)
                        },
                        statistics.durations.total,
                    )
                }
            }
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }

    @Test
    fun manualCatalogReplacementAndStaleReviewKeepExactSourcesWithoutEagerHydrationOrWrites() =
        journey { f ->
            repeat(51) {
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft("Same catalog name", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                    createdAt = f.seedTime,
                )
            }
            val firstPage =
                f.store.library
                    .choices(CatalogRequest(limit = 50))
                    .items
            val secondPage =
                f.store.library
                    .choices(CatalogRequest(limit = 50, after = firstPage.last()))
                    .items
            val readGate = CompletableDeferred<Unit>()
            val catalogReads = AtomicInteger()
            val sourceReads =
                java.util.concurrent
                    .ConcurrentLinkedQueue<com.alexandr5476.lifetracing.domain.ActivityTemplateId>()
            val attempts = AtomicInteger()
            f.launch()
            val controller =
                ManualActivityEntryController(
                    f.uiScope(),
                    { after ->
                        if (catalogReads.incrementAndGet() == 1) {
                            readGate.await()
                            error("Catalog read failure")
                        }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            f.store.library.choices(after)
                        }
                    },
                    { id ->
                        sourceReads.add(id)
                        if (sourceReads.size == 1) error("Selected source read failure")
                        kotlinx.coroutines.withContext(
                            kotlinx.coroutines.Dispatchers.IO,
                        ) { f.store.authoring.getActivityTemplate(id) }
                    },
                    { _, _ -> error("No-live must not query overlaps") },
                    { error("No-live must not write timed history") },
                    { proposal ->
                        attempts.incrementAndGet()
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            f.store.activityCommands.addManualNoLive(
                                proposal.source,
                                proposal.completedAt,
                                proposal.commandAt,
                                proposal.zoneId,
                                proposal.values,
                                proposal.expectedTemplateRevision,
                            )
                        }
                    },
                )
            f.host().manualActivityEntryRouteSessions.acquire { controller }
            f.invoke(R.string.day_add_record)
            f.await { catalogReads.get() == 1 }
            compose.onNodeWithText(f.text(R.string.manual_history_loading)).assertExists()
            assertTrue(sourceReads.isEmpty())
            readGate.complete(Unit)
            f.await { controller.state.value.catalog is ManualEntryLoad.Failure }
            val oldRetry =
                reachable(compose.onNodeWithTag("manual-history-catalog-retry"))
                    .fetchSemanticsNode()
                    .config[SemanticsActions.OnClick]
                    .action!!
            f.await { tryInvokeCurrent(hasTestTag("manual-history-catalog-retry")) }
            f.await { controller.state.value.catalog is ManualEntryLoad.Content }
            assertEquals(50, (controller.state.value.catalog as ManualEntryLoad.Content).value.size)
            f.await { tryInvokeCurrent(hasTestTag("manual-history-activity-${firstPage.first().id.value}")) }
            f.await { controller.state.value.selected is ManualEntryLoad.Failure }
            f.await { tryInvokeCurrent(hasTestTag("manual-history-source-retry")) }
            f.await { controller.state.value.selected is ManualEntryLoad.Content }
            val firstSource = (controller.state.value.selected as ManualEntryLoad.Content).value
            f.await { tryInvokeCurrent(hasTestTag("manual-history-source")) }
            val oldSelect =
                compose
                    .onNodeWithTag("manual-history-activity-${firstPage.last().id.value}")
                    .fetchSemanticsNode()
                    .config[SemanticsActions.OnClick]
                    .action!!
            val oldText =
                compose
                    .onNodeWithTag("manual-history-completed")
                    .fetchSemanticsNode()
                    .config[SemanticsActions.SetText]
                    .action!!
            val more = reachable(compose.onNodeWithTag("manual-history-load-more"))
            val oldMore = more.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            more.performSemanticsAction(SemanticsActions.RequestFocus)
            more.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
            f.await { (controller.state.value.catalog as? ManualEntryLoad.Content)?.value == secondPage }
            assertEquals(firstSource, (controller.state.value.selected as ManualEntryLoad.Content).value)
            assertEquals(listOf(firstSource.id, firstSource.id), sourceReads.toList())
            compose.runOnIdle {
                oldSelect()
                oldMore()
                oldRetry()
            }
            assertEquals(3, catalogReads.get())
            f.await { tryInvokeCurrent(hasTestTag("manual-history-activity-${secondPage.single().id.value}")) }
            f.await {
                (controller.state.value.selected as? ManualEntryLoad.Content)?.value?.id ==
                    secondPage.single().activityId
            }
            val source = (controller.state.value.selected as ManualEntryLoad.Content).value as ActivityTemplate
            val draft = controller.state.value.completedText
            compose.runOnIdle { oldText(AnnotatedString("obsolete")) }
            assertEquals(draft, controller.state.value.completedText)
            val changed =
                f.store.authoring.saveActivityTemplate(
                    source.id,
                    source.revision,
                    // Renaming alone does not invalidate a source revision. An updated default does.
                    source.toAuthoringDraft().copy(name = "Reviewed current source", shortComment = "New default"),
                    f.seedTime.plusMillis(1),
                )
            assertEquals(source.revision + 1, changed.revision)
            val beforeStale = f.store.durableFacts()
            f.await { tryInvokeCurrent(hasTestTag("manual-history-save")) }
            f.await { controller.state.value.command == ManualEntryCommand.Failure(ManualEntryIssue.TEMPLATE_STALE) }
            assertEquals(beforeStale, f.store.durableFacts())
            f.await { tryInvokeCurrent(hasTestTag("manual-history-command-retry")) }
            f.await {
                (controller.state.value.selected as? ManualEntryLoad.Content)?.value?.revision == changed.revision
            }
            assertEquals(changed, (controller.state.value.selected as ManualEntryLoad.Content).value)
            assertEquals(1, attempts.get())
            f.store.library.archiveActivityTemplate(changed.id, f.seedTime.plusMillis(2))
            val archived = f.store.durableFacts()
            f.await { tryInvokeCurrent(hasTestTag("manual-history-save")) }
            f.await { controller.state.value.command == ManualEntryCommand.Failure(ManualEntryIssue.TEMPLATE_STALE) }
            f.await { tryInvokeCurrent(hasTestTag("manual-history-command-retry")) }
            f.await {
                controller.state.value.selected ==
                    ManualEntryLoad.Failure(
                        ManualEntryIssue.TEMPLATE_UNAVAILABLE,
                    )
            }
            assertEquals(archived, f.store.durableFacts())
            f.systemBack()
            compose.runOnIdle {
                oldSelect()
                oldMore()
                oldRetry()
                oldText(AnnotatedString("disposed"))
            }
            assertEquals(3, catalogReads.get())
            assertEquals(2, attempts.get())
            assertEquals(listOf(firstSource.id, firstSource.id, source.id, source.id, source.id), sourceReads.toList())
            assertEquals(0L to 0L, f.store.executionCounts())
        }

    private val noPreflight =
        object : PreflightScheduler {
            override fun schedule(
                duration: Duration,
                onBoundary: () -> Unit,
            ): PreflightHandle = error("Fixture has no pre-start countdown")
        }

    @Test
    fun historyDuplicateRootsUseExactNativeRoutesAndRejectOutgoingCallbacksAcrossBackAndRecreation() =
        historyDuplicateJourney("en", 90, 90, 1f)

    @Test
    fun russianLargeFontHistoryDuplicateRootsKeepExactNativeRoutesAndReturnFocus() =
        historyDuplicateJourney("ru", 120, 130, 2f)

    private fun historyDuplicateJourney(
        language: String,
        interfaceScale: Int,
        textScale: Int,
        font: Float,
    ) = journey { f ->
        val createdAt = f.seedTime.minusSeconds(2)
        val source =
            f.store.authoring.createActivityTemplate(
                ActivityTemplateDraft("Duplicate history", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = createdAt,
            )
        val zone = ZoneId.systemDefault()
        val activities =
            List(2) {
                f.store.library.completeNoLiveActivityFromTemplate(source.id, f.seedTime, f.seedTime, zone)
            }
        val sequenceSource =
            f.store.authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Duplicate history",
                    null,
                    settings = SequenceTemplateSettings(),
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("history-step"),
                                    0,
                                    StepActivityDraft.FromTemplate(source.id),
                                ),
                            ),
                        ),
                ),
                createdAt = createdAt,
            )
        val sequence =
            f.store.library
                .startSequenceFromTemplate(
                    sequenceSource.id,
                    f.seedTime.minusSeconds(1),
                    f.seedTime.minusSeconds(1),
                    zone,
                ).execution
        f.store.live.endSequenceEarly(f.seedTime)
        val before = f.store.durableFacts()
        // Keep MainActivity's production saveable composition path for the recreation journey.
        if (language == "en") f.useProductionAppearance(interfaceScale, textScale)
        f.launch()
        if (language != "en") f.applyAppearance(language, font, interfaceScale, textScale)
        f.selectHistoryDay(activities.first().primaryLocalDate)
        val landing = compose.onNodeWithContentDescription(f.text(R.string.daily_previous_day))
        keyboard.awaitFocus(landing)
        for (execution in activities) {
            val row = compose.onNodeWithTag("daily-history-activity-" + execution.id.value)
            row.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
            keyboard.awaitFocus(row)
            val retained = row.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            row.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
            f.await {
                f
                    .host()
                    .activityHistoryMutationRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.load is HistoryDetailLoad.Content
            }
            val session = requireNotNull(f.host().activityHistoryMutationRouteSessions.activeSession)
            assertEquals(execution.id, session.executionId)
            keyboard.awaitFocus(compose.onNodeWithTag("history-heading"))
            compose.runOnIdle { retained() }
            assertSame(session, f.host().activityHistoryMutationRouteSessions.activeSession)
            assertNull(f.host().manualActivityEntryRouteSessions.activeSession)
            if (language == "en") f.recreate()
            assertSame(session, f.host().activityHistoryMutationRouteSessions.activeSession)
            f.systemBack()
            f.dailyLanding()
            compose.runOnIdle { retained() }
            assertNull(f.host().activityHistoryMutationRouteSessions.activeSession)
        }
        val sequenceRow = compose.onNodeWithTag("daily-history-sequence-" + sequence.id.value)
        sequenceRow.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard.awaitFocus(sequenceRow)
        sequenceRow.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
        f.await {
            f
                .host()
                .sequenceHistoryMutationRouteSessions.activeSession
                ?.controller
                ?.state
                ?.value
                ?.load is HistoryDetailLoad.Content
        }
        assertEquals(
            sequence.id,
            f
                .host()
                .sequenceHistoryMutationRouteSessions.activeSession!!
                .executionId,
        )
        keyboard.awaitFocus(compose.onNodeWithTag("history-heading"))
        f.systemBack()
        f.dailyLanding()
        assertNull(f.host().sequenceHistoryMutationRouteSessions.activeSession)
        assertEquals(before, f.store.durableFacts())
        f.reopen { assertEquals(before, durableFacts()) }
    }

    @Test
    fun historyProductionPagingFailureRetryAndExitKeepCanonicalBoundsAndRejectOldNativeActions() =
        journey { f ->
            val source =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft("Paged history", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                    createdAt = f.seedTime,
                )
            repeat(101) {
                f.store.library.completeNoLiveActivityFromTemplate(
                    source.id,
                    f.seedTime,
                    f.seedTime,
                    ZoneId.systemDefault(),
                )
            }
            val before = f.store.durableFacts()
            f.launch()
            val reads = AtomicInteger()
            var fail = true
            val queries = java.util.concurrent.CopyOnWriteArrayList<CompletedHistoryQuery>()
            val scope =
                kotlinx.coroutines.CoroutineScope(
                    kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
                )
            val history =
                com.alexandr5476.lifetracing.history.HistoryController(
                    scope,
                    { query ->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            reads.incrementAndGet()
                            queries += query
                            if (fail) {
                                fail = false
                                error("Injected bounded read failure")
                            }
                            f.store.history.getCompletedRoots(query)
                        }
                    },
                    readLatestDate = { context ->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            f.store.history.getLatestCompletedPrimaryLocalDate(context.now, context.zoneId)
                        }
                    },
                )
            try {
                // Exercise the bounded repository reads, including retry and late commands after exit.
                compose.runOnIdle { history.onRouteEntered() }
                f.await { history.state.value.load is HistoryRootsLoad.Failure }
                assertEquals(1, reads.get())
                assertEquals(
                    "Injected bounded read failure",
                    (history.state.value.load as HistoryRootsLoad.Failure).message,
                )
                compose.runOnIdle { history.dispatch(com.alexandr5476.lifetracing.history.HistoryAction.Retry) }
                f.await { history.state.value.load is HistoryRootsLoad.Content }
                assertEquals(100, (history.state.value.load as HistoryRootsLoad.Content).roots.size)
                compose.runOnIdle { history.dispatch(com.alexandr5476.lifetracing.history.HistoryAction.LoadMore) }
                f.await { !history.state.value.canLoadMore && history.state.value.load is HistoryRootsLoad.Content }
                assertEquals(1, (history.state.value.load as HistoryRootsLoad.Content).roots.size)
                assertTrue(queries.all { it.limit == 101 })
                assertEquals(queries[0], queries[1])
                assertTrue(queries[2].continuation != null)
                val count = reads.get()
                compose.runOnIdle {
                    history.onRouteExited()
                    history.dispatch(com.alexandr5476.lifetracing.history.HistoryAction.Older)
                    history.dispatch(com.alexandr5476.lifetracing.history.HistoryAction.LoadMore)
                }
                assertEquals(count, reads.get())
                // The current public paging control belongs to the Day timeline.
                val day = LifeTracingRuntimeGraph.from(f.host()).dailyController
                f.await { day.state.value.mayHaveMoreHistory }
                val firstPage =
                    (day.state.value.load as com.alexandr5476.lifetracing.daily.DailyLoadState.Content)
                        .daily.completedHistory
                val more = compose.onNodeWithText(f.text(R.string.daily_more_records))
                more.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
                keyboard.awaitFocus(more)
                more.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
                f.await {
                    val current =
                        (day.state.value.load as? com.alexandr5476.lifetracing.daily.DailyLoadState.Content)
                            ?.daily
                            ?.completedHistory
                    current != null && current.size > firstPage.size && current.take(firstPage.size) == firstPage
                }
                assertEquals(before, f.store.durableFacts())
            } finally {
                history.close()
                scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            }
        }

    @Test
    fun accessibleTimedDeletionKeepsIndistinguishableSiblingAfterPhysicalReopen() = deletionJourney(DeletionCase.TIMED)

    @Test
    fun accessiblePlanLinkedDeletionPreservesEntireFulfilledPlanAfterPhysicalReopen() =
        deletionJourney(DeletionCase.PLAN)

    @Test
    fun russianScaledNoLiveDeletionKeepsMissingDurationAfterPhysicalReopen() = deletionJourney(DeletionCase.NO_LIVE)

    @Test
    fun accessibleArchivedSourceDeletionLeavesTemplateUnchangedAfterPhysicalReopen() =
        deletionJourney(DeletionCase.ARCHIVED)

    @Test
    fun accessibleDeletionFailureRequiresExplicitCurrentTargetRetry() = deletionJourney(DeletionCase.FAILURE)

    @Test
    fun accessibleStaleDeletionReloadRequiresNewConfirmationWithoutOverwriting() = deletionJourney(DeletionCase.STALE)

    @Test
    fun accessibleConcurrentDeletionRecoversUnavailableWithoutRepeatingWriter() =
        deletionJourney(DeletionCase.UNAVAILABLE)

    @Test
    fun committedDeletionHistoryReadFailureRetriesOnlyCanonicalRead() = deletionJourney(DeletionCase.READ_FAILURE)

    @Test
    fun accessibleLastRootDeletionReturnsCanonicalEmptyHistoryAfterPhysicalReopen() = deletionJourney(DeletionCase.LAST)

    private enum class DeletionCase { TIMED, PLAN, NO_LIVE, ARCHIVED, FAILURE, STALE, UNAVAILABLE, READ_FAILURE, LAST }

    private fun deletionJourney(case: DeletionCase) =
        journey { f ->
            val zone = ZoneId.systemDefault()
            val noLive = case == DeletionCase.NO_LIVE
            val end = f.seedTime.minusSeconds(60)
            val start = end.minusSeconds(600)
            val source =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Indistinguishable deletion",
                        "Frozen comment",
                        if (noLive) TimeTrackingMode.NO_LIVE_TRACKING else TimeTrackingMode.STOPWATCH,
                        null,
                        fields =
                            listOf(
                                ActivityFieldDraft(
                                    DraftIdentity.New("amount"),
                                    0,
                                    "Amount",
                                    CustomFieldType.NUMBER,
                                    displayPrecision = 1,
                                    defaultNumberScaled = 12555,
                                ),
                            ),
                    ),
                    createdAt = f.seedTime.minusSeconds(7200),
                )
            val plan =
                if (case == DeletionCase.PLAN) {
                    f.store.plans.createActivityPlanFromTemplate(source.id, f.schedule(), f.seedTime.minusSeconds(3600))
                } else {
                    null
                }
            val entry =
                when {
                    plan != null ->
                        f.store.activityCommands.addManualTimedFromPlan(
                            f.store.planReads
                                .getFocusedAction(plan.id)
                                .identity,
                            start,
                            end,
                            f.seedTime,
                            zone,
                        )
                    noLive ->
                        f.store.activityCommands.addManualNoLive(
                            ActivityEntrySource.Template(source.id),
                            end,
                            f.seedTime,
                            zone,
                        )
                    else ->
                        f.store.activityCommands.addManualTimed(
                            ActivityEntrySource.Template(source.id),
                            start,
                            end,
                            f.seedTime,
                            zone,
                        )
                }
            val sibling =
                if (noLive) {
                    f.store.activityCommands.addManualNoLive(
                        ActivityEntrySource.Template(source.id),
                        end,
                        f.seedTime,
                        zone,
                    )
                } else {
                    f.store.activityCommands.addManualTimed(
                        ActivityEntrySource.Template(source.id),
                        start,
                        end,
                        f.seedTime,
                        zone,
                        overlapApproved = true,
                    )
                }
            if (case ==
                DeletionCase.ARCHIVED
            ) {
                f.store.library.archiveActivityTemplate(source.id, f.seedTime.plusMillis(1))
            }
            if (case == DeletionCase.LAST) {
                f.store.activityCommands.softDeleteHistory(sibling.id, sibling.updatedAt, f.seedTime.plusMillis(1))
            }
            val unrelatedSequence =
                if (case == DeletionCase.TIMED) {
                    val sequenceSource = f.sequenceTemplate()
                    val sequence =
                        f.store.library
                            .startSequenceFromTemplate(
                                sequenceSource.id,
                                f.seedTime,
                                f.seedTime,
                                zone,
                            ).execution
                    f.store.live.endSequenceEarly(f.seedTime.plusMillis(1))
                    sequence.id
                } else {
                    null
                }
            val frozenChildren = unrelatedSequence?.let { f.store.children(it) }
            val frozenSequenceDetail = unrelatedSequence?.let { f.store.history.getSequenceDetail(it) }
            val originalGlobal = f.store.statistics.global(StatisticsPeriod.AllTime)
            val original = f.store.activity(entry.id)
            val originalSnapshot =
                f.store.activityCommands
                    .getHistory(entry.id)!!
                    .snapshot
            val frozenSibling = f.store.activity(sibling.id)
            val frozenPlan = plan?.let { f.store.plans.getPlan(it.id) }
            if (plan != null) assertEquals(PlanEntryStatus.FULFILLED, frozenPlan!!.status)
            val before = f.store.durableFacts()
            val counts = f.store.executionCounts()
            val originalSeries = f.store.statistics.activitySeries(source.statisticsSeriesId, StatisticsPeriod.AllTime)
            f.useProductionAppearance(if (noLive) 120 else 90, if (noLive) 130 else 90)
            f.launch()
            if (noLive) f.applyAppearance("ru", 2f, 120, 130)
            val attempts = AtomicInteger()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val controller =
                ActivityHistoryMutationController(
                    f.uiScope(),
                    entry.id,
                    { id ->
                        kotlinx.coroutines.withContext(
                            kotlinx.coroutines.Dispatchers.IO,
                        ) { f.store.history.getActivityDetail(id) }
                    },
                    { _, _, _ -> error("Deletion journey cannot correct") },
                    { id, expected, at ->
                        val attempt = attempts.incrementAndGet()
                        if (case == DeletionCase.FAILURE && attempt == 1) error("ordinary writer failure")
                        if (case == DeletionCase.TIMED) {
                            entered.complete(Unit)
                            release.await()
                        }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            f.store.activityCommands.softDeleteHistory(id, expected, at)
                        }
                    },
                )
            compose.runOnIdle { f.host().activityHistoryMutationRouteSessions.acquire(entry.id) { controller } }
            val failHistory =
                java.util.concurrent.atomic
                    .AtomicBoolean(case == DeletionCase.READ_FAILURE)
            if (case == DeletionCase.READ_FAILURE) {
                compose.runOnIdle {
                    f
                        .host()
                        .historyControllerOwner
                        .get {
                            com.alexandr5476.lifetracing.history.HistoryController(
                                f.uiScope(),
                                { query ->
                                    if (controller.state.value.deleted &&
                                        failHistory.get()
                                    ) {
                                        error("History read after commit")
                                    }
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        f.store.history.getCompletedRoots(query)
                                    }
                                },
                                readLatestDate = { context ->
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        f.store.history.getLatestCompletedPrimaryLocalDate(context.now, context.zoneId)
                                    }
                                },
                            )
                        }.onRouteEntered()
                }
            }
            f.selectHistoryDay(entry.primaryLocalDate)
            val entryTag = "daily-history-activity-" + entry.id.value
            f.openDailyRecord(entryTag)
            f.await { controller.state.value.load is HistoryDetailLoad.Content }
            assertEquals(entry.id, (controller.state.value.load as HistoryDetailLoad.Content).value.root.executionId)
            if (plan != null) compose.onNodeWithTag("history-correct").assertDoesNotExist()
            val delete = reachable(compose.onNodeWithTag("history-delete"))
            val description =
                delete
                    .fetchSemanticsNode()
                    .config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
                    .single()
            assertTrue(description.contains(originalSnapshot.name))
            assertFalse(description.contains(entry.id.value))
            delete.performSemanticsAction(SemanticsActions.RequestFocus)
            delete.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
            compose.waitForIdle()
            val cancel = reachable(compose.onNodeWithTag("history-delete-cancel"))
            keyboard.awaitFocus(cancel)
            assertEquals(before, f.store.durableFacts())
            val obsolete =
                compose
                    .onNodeWithTag(
                        "history-delete-confirm",
                    ).fetchSemanticsNode()
                    .config[SemanticsActions.OnClick]
                    .action!!
            f.systemBack()
            keyboard.awaitFocus(compose.onNodeWithTag("history-delete"))
            compose.runOnIdle { obsolete() }
            assertEquals(0, attempts.get())
            f.await { tryInvokeCurrent(hasTestTag("history-delete")) }
            val confirmation = reachable(compose.onNodeWithTag("history-delete-confirm"))
            val retained = confirmation.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            if (plan != null) {
                compose
                    .onNodeWithText(
                        f.text(R.string.history_delete_plan_preserved),
                        substring = true,
                    ).revealInViewport()
                    .assertIsDisplayed()
            }
            f.await { tryInvokeCurrent(hasTestTag("history-delete-cancel")) }
            keyboard.awaitFocus(compose.onNodeWithTag("history-delete"))
            compose.runOnIdle { retained() }
            assertEquals(before, f.store.durableFacts())
            f.await { tryInvokeCurrent(hasTestTag("history-delete")) }
            f.systemBack()
            keyboard.awaitFocus(compose.onNodeWithTag("history-delete"))
            assertEquals(before, f.store.durableFacts())
            f.await { tryInvokeCurrent(hasTestTag("history-delete")) }
            val currentConfirm = reachable(compose.onNodeWithTag("history-delete-confirm"))
            val confirm = currentConfirm.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            val competing =
                when (case) {
                    DeletionCase.STALE ->
                        f.store.activityCommands
                            .correctHistory(
                                entry.id,
                                ActivityHistoryCorrection(
                                    original.updatedAt,
                                    ActivityHistoryTimeCorrection.Timed(start, end),
                                    zone,
                                    original.values,
                                    "Competing historical comment",
                                ),
                                f.seedTime.plusSeconds(1),
                            ).execution
                    DeletionCase.UNAVAILABLE ->
                        f.store.activityCommands.softDeleteHistory(
                            entry.id,
                            original.updatedAt,
                            f.seedTime.plusSeconds(1),
                        )
                    else -> null
                }
            val competingFacts = if (competing != null) f.store.durableFacts() else null
            // All accepted submissions use native semantics, including repeated events before disposal.
            currentConfirm.performSemanticsAction(SemanticsActions.RequestFocus)
            currentConfirm.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
            if (case == DeletionCase.TIMED) {
                f.await { entered.isCompleted }
                compose.runOnIdle {
                    confirm()
                    confirm()
                }
                compose.onNodeWithTag("history-delete-confirm").assertIsNotEnabled()
                compose.onNodeWithTag("history-delete-cancel").assertIsNotEnabled()
                f.systemBack()
                val session = f.host().activityHistoryMutationRouteSessions.activeSession
                f.recreate()
                assertSame(session, f.host().activityHistoryMutationRouteSessions.activeSession)
                release.complete(Unit)
            }
            if (case == DeletionCase.FAILURE) {
                f.await { controller.state.value.issue == ActivityHistoryMutationIssue.DELETE_FAILURE }
                val retry = reachable(compose.onNodeWithTag("history-delete-confirm"))
                keyboard.awaitFocus(retry)
                compose.onNodeWithText(f.text(R.string.history_delete_retry)).assertIsDisplayed()
                compose.runOnIdle { confirm() }
                assertEquals(1, attempts.get())
                retry.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
            }
            if (competing != null) {
                f.await {
                    controller.state.value.issue == ActivityHistoryMutationIssue.STALE &&
                        controller.state.value.load !is HistoryDetailLoad.Loading
                }
                assertEquals(competingFacts, f.store.durableFacts())
                assertTrue(!controller.state.value.deleteConfirmation)
                compose.runOnIdle {
                    confirm()
                    retained()
                    obsolete()
                }
                assertEquals(1, attempts.get())
                if (case == DeletionCase.UNAVAILABLE) {
                    assertTrue(controller.state.value.load is HistoryDetailLoad.Unavailable)
                    compose.onNodeWithTag("history-delete").assertDoesNotExist()
                    keyboard.awaitFocus(compose.onNodeWithTag("history-heading"))
                } else {
                    assertEquals(competing, f.store.activity(entry.id))
                }
                f.systemBack()
                f.selectHistoryDay(original.primaryLocalDate)
                if (case == DeletionCase.UNAVAILABLE) {
                    compose.onNodeWithTag(entryTag).assertDoesNotExist()
                } else {
                    compose.onNodeWithTag(entryTag).assertExists()
                }
                f.reopen(
                    historyDay = original.primaryLocalDate,
                    expectedAllTimeCount =
                        originalGlobal.topLevelExecutionCount - if (case == DeletionCase.UNAVAILABLE) 1 else 0,
                ) { assertEquals(competingFacts, durableFacts()) }
            } else {
                f.await { f.host().activityHistoryMutationRouteSessions.activeSession == null }
                f.selectHistoryDay(original.primaryLocalDate)
                if (case == DeletionCase.READ_FAILURE) {
                    val history = f.host().historyControllerOwner.get { error("Missing injected history reader") }
                    f.await { history.state.value.load is HistoryRootsLoad.Failure }
                    assertTrue(controller.state.value.deleted)
                    assertEquals(1, attempts.get())
                    failHistory.set(false)
                    compose.runOnIdle { history.dispatch(com.alexandr5476.lifetracing.history.HistoryAction.Retry) }
                    f.await { history.state.value.load is HistoryRootsLoad.Content }
                }
                compose.onNodeWithTag(entryTag).assertDoesNotExist()
                compose.runOnIdle {
                    confirm()
                    retained()
                    obsolete()
                }
                assertEquals(if (case == DeletionCase.FAILURE) 2 else 1, attempts.get())
                assertEquals(1L, controller.state.value.refreshGeneration)
                val deleted = f.store.activity(entry.id)
                assertTrue(deleted.deletedAt != null)
                assertEquals(original.copy(deletedAt = deleted.deletedAt, updatedAt = deleted.updatedAt), deleted)
                assertEquals(
                    before.filterKeys { it != "activity_executions" },
                    f.store.durableFacts().filterKeys {
                        it !=
                            "activity_executions"
                    },
                )
                assertEquals(counts, f.store.executionCounts())
                if (case ==
                    DeletionCase.LAST
                ) {
                    compose.onNodeWithText(f.text(R.string.day_add_record)).assertExists()
                }
                f.reopen(
                    historyDay = original.primaryLocalDate,
                    expectedAllTimeCount = originalGlobal.topLevelExecutionCount - 1,
                ) {
                    assertEquals(deleted, activity(entry.id))
                    assertEquals(frozenSibling, activity(sibling.id))
                    assertEquals(originalSnapshot, activityCommands.getHistory(entry.id)!!.snapshot)
                    assertEquals(frozenChildren, unrelatedSequence?.let { children(it) })
                    assertEquals(frozenSequenceDetail, unrelatedSequence?.let { this.history.getSequenceDetail(it) })
                    val global = statistics.global(StatisticsPeriod.AllTime)
                    assertEquals(originalGlobal.topLevelExecutionCount - 1, global.topLevelExecutionCount)
                    assertEquals(
                        originalGlobal.totalTrackedDuration - (original.activeDuration ?: Duration.ZERO),
                        global.totalTrackedDuration,
                    )
                    assertTrue(
                        daily
                            .getDaily(
                                DailyQuery(original.primaryLocalDate, Instant.now(), 20, zone),
                            ).completedHistory
                            .none {
                                it is CompletedActivityHistoryRoot && it.executionId == entry.id
                            },
                    )
                    assertEquals(frozenPlan, plan?.let { plans.getPlan(it.id) })
                    assertEquals(counts, executionCounts())
                    assertNull(this.history.getActivityDetail(entry.id))
                    assertTrue(f.roots(this).none { it is CompletedActivityHistoryRoot && it.executionId == entry.id })
                    val series = statistics.activitySeries(source.statisticsSeriesId, StatisticsPeriod.AllTime)
                    assertEquals(originalSeries.executionCount - 1, series.executionCount)
                    assertEquals(if (noLive || case == DeletionCase.LAST) 0L else 1L, series.durations.sampleCount)
                    assertEquals(
                        if (noLive ||
                            case == DeletionCase.LAST
                        ) {
                            Duration.ZERO
                        } else {
                            Duration.ofMinutes(10)
                        },
                        series.durations.total,
                    )
                    assertEquals(
                        if (case == DeletionCase.LAST) 0L else 1L,
                        statistics
                            .numberFieldStatistics(
                                source.statisticsSeriesId,
                                StatisticsFieldId.Activity(source.fields.single().id),
                                StatisticsPeriod.AllTime,
                            ).recordedCount,
                    )
                    assertNull(live.getActiveSession())
                }
            }
        }

    @Test
    fun nativeTimedChildTombstonePreservesFulfilledPlanAndCanonicalProjectionsAfterDiscardAndReopen() =
        sequenceChildDeletionJourney(noLive = false)

    @Test
    fun russianScaledEndedEarlyNoLiveChildTombstoneSurvivesDiscardAndPhysicalReopen() =
        sequenceChildDeletionJourney(noLive = true)

    @Test
    fun nativeStructuralPauseRemovesChildTombstoneAndPhysicallyReopensCanonicalProjections() =
        sequenceStructuralJourney(closeGap = false)

    @Test
    fun nativeStructuralCloseGapPlacesOwnerlessIntervalMovesChildPauseAndPhysicallyReopensProjections() =
        sequenceStructuralJourney(closeGap = true)

    private fun sequenceStructuralJourney(closeGap: Boolean) =
        journey { f ->
            val zone = ZoneId.systemDefault()
            val started =
                f.seedTime
                    .atZone(zone)
                    .toLocalDate()
                    .minusDays(1)
                    .atTime(23, 59, 57)
                    .atZone(zone)
                    .toInstant()
            val activity =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft("Shared structural child", null, TimeTrackingMode.STOPWATCH, null),
                    createdAt = started.minusSeconds(20),
                )
            val source =
                f.store.authoring.createSequenceTemplate(
                    SequenceTemplateDraft(
                        "Structural sequence",
                        null,
                        settings = SequenceTemplateSettings(autoAdvance = false),
                        nodes =
                            listOf(
                                SequenceNodeDraft.Repeat(
                                    com.alexandr5476.lifetracing.domain.SequenceRepeatBlockDraft(
                                        DraftIdentity.New("repeat"),
                                        0,
                                        2,
                                        listOf(
                                            ActivityStepDraft(
                                                DraftIdentity.New("step"),
                                                0,
                                                StepActivityDraft.FromTemplate(activity.id),
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                    ),
                    createdAt = started.minusSeconds(15),
                )
            val plan =
                f.store.plans.createSequencePlanFromTemplate(
                    source.id,
                    PlanSchedule.FloatingDay(started.atZone(zone).toLocalDate()),
                    started.minusSeconds(10),
                )
            val runtime =
                f.store.live.startSequenceFromPlan(
                    f.store.planReads
                        .getFocusedAction(plan.id)
                        .identity,
                    started,
                    started,
                    zone,
                )
            f.store.live.completeCurrentSequenceStep(runtime.execution.currentOccurrenceId!!, started.plusSeconds(1))
            val next = f.store.live.startNextSequenceStep(started.plusSeconds(3))
            f.store.live.pauseActiveSequence(started.plusMillis(3_100))
            f.store.live.resumeActiveSequence(started.plusMillis(3_200))
            f.store.live.completeCurrentSequenceStep(next.execution.currentOccurrenceId!!, started.plusSeconds(6))
            var before = f.store.history.getSequenceDetail(runtime.execution.id)!!
            val selectedId = before.occurrences.first().occurrenceId
            if (!closeGap) {
                f.store.sequenceHistoryCommands.deleteChildHistory(
                    runtime.execution.id,
                    com.alexandr5476.lifetracing.domain.SequenceChildHistoryDeletionCommand(
                        before.updatedAt,
                        selectedId,
                        before.occurrences
                            .first()
                            .childMutationFacts!!
                            .executionId,
                    ),
                    started.plusSeconds(10),
                )
                before = f.store.history.getSequenceDetail(runtime.execution.id)!!
                assertEquals(RuntimeOccurrenceStatus.DELETED_EXECUTION, before.occurrences.first().status)
                assertNull(before.occurrences.first().child)
            }
            val rootBefore = f.store.sequence(runtime.execution.id)
            val childrenBefore = f.store.children(runtime.execution.id)
            val target = before.occurrences.first()
            val removedChild = childrenBefore.single { it.sequenceOccurrenceId == target.occurrenceId }
            val laterChild = childrenBefore.single { it.id != removedChild.id }
            val planBefore = f.store.plans.getPlan(plan.id)!!
            val factsBefore = f.store.durableFacts()
            assertEquals(1, target.repeatIteration)
            assertEquals(2, before.occurrences.last().repeatIteration)
            assertTrue(laterChild.pauses.isNotEmpty())
            assertTrue(before.intervals.any { it.occurrenceId == null })
            f.launch()
            if (closeGap) f.applyAppearance("ru", 1.5f, 120, 130) else f.applyAppearance("en", 1f, 90, 90)
            val writes =
                java.util.concurrent.atomic
                    .AtomicInteger()
            val readFailure =
                java.util.concurrent.atomic
                    .AtomicBoolean(closeGap)
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val written =
                java.util.concurrent.atomic
                    .AtomicReference<SequenceHistoryTimingCorrection>()
            val controller =
                SequenceHistoryMutationController(
                    f.uiScope(),
                    runtime.execution.id,
                    { id ->
                        if (writes.get() > 0 && readFailure.get()) error("committed structural read failure")
                        kotlinx.coroutines.withContext(
                            kotlinx.coroutines.Dispatchers.IO,
                        ) { f.store.history.getSequenceDetail(id) }
                    },
                    { id, command, at ->
                        written.set(command)
                        gate.await()
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            f.store.sequenceHistoryCommands.correctTiming(id, command, at)
                        }
                        writes.incrementAndGet()
                    },
                    { _, _, _ -> error("Unexpected child-only write") },
                    { _, _, _ -> error("Structural changes belong to the sequence draft") },
                    previewDraft = { id, expected, edit ->
                        kotlinx.coroutines.withContext(
                            kotlinx.coroutines.Dispatchers.IO,
                        ) { f.store.history.readDraft(id, expected, edit) }
                    },
                )
            compose.runOnIdle {
                f.host().sequenceHistoryMutationRouteSessions.acquire(
                    runtime.execution.id,
                ) { controller }
            }
            f.openHistoryFact(source.name, before.root.primaryLocalDate)

            fun select() {
                compose
                    .onNodeWithTag(
                        "sequence-history-detail-list",
                    ).performScrollToKey("occurrence:${target.occurrenceId.value}")
                compose.onNodeWithTag("history-occurrence-${target.occurrenceId.value}").performClick()
                compose
                    .onNodeWithTag(
                        "sequence-history-delete-child-${target.occurrenceId.value}",
                    ).revealInViewport()
                    .performSemanticsAction(SemanticsActions.OnClick) {
                        it()
                    }
            }
            select()
            compose.onNodeWithTag("sequence-history-overlap-cancel").performClick()
            assertEquals(factsBefore, f.store.durableFacts())
            select()
            compose
                .onNodeWithTag(
                    if (closeGap) "sequence-history-close-gap" else "history-step-pause",
                ).revealInViewport()
                .performClick()
            if (closeGap) {
                val proposal =
                    requireNotNull(
                        com.alexandr5476.lifetracing.history.SequenceHistoryProposalBuilder.structural(
                            before,
                            target.occurrenceId,
                            com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalMode.CLOSE_GAP,
                        ),
                    )
                assertTrue(proposal.ownerlessChoices.isNotEmpty())
                proposal.ownerlessChoices.forEach { choice ->
                    compose
                        .onNodeWithTag(
                            "sequence-history-ownerless-${choice.intervalId.value}-fixed",
                        ).revealInViewport()
                        .performClick()
                }
                compose.onNodeWithTag("sequence-history-overlap-proceed").revealInViewport().performClick()
            }
            compose.onNodeWithTag("sequence-history-confirm-structural").revealInViewport().performClick()
            f.await { controller.state.value.draftDetail != null }
            val staged =
                controller.state.value.timelineEdit.operations
                    .single() as com.alexandr5476.lifetracing.domain.SequenceHistoryDraftOperation.Remove
            assertEquals(before.updatedAt, staged.command.expectedUpdatedAt)
            assertEquals(target.occurrenceId, staged.command.occurrenceId)
            assertEquals(removedChild.id, staged.command.childExecutionId)
            assertEquals(factsBefore, f.store.durableFacts())
            val confirm = compose.onNodeWithTag("timeline-save").revealInViewport().assertIsEnabled()
            val oldConfirm = confirm.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            keyboard.enter(confirm)
            confirm.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            keyboard.awaitFocus(confirm)
            confirm.performKeyInput { pressKey(Key.Enter) }
            f.await { controller.state.value.isMutating }
            compose.onNodeWithTag("timeline-save").assertIsNotEnabled()
            f.systemBack()
            assertEquals(factsBefore, f.store.durableFacts())
            compose.runOnIdle {
                oldConfirm()
                gate.complete(Unit)
            }
            f.await { controller.state.value.refreshGeneration == 1L && !controller.state.value.isMutating }
            assertEquals(1, writes.get())
            assertEquals(
                com.alexandr5476.lifetracing.history.SequenceHistoryCommittedMutation.TIMING,
                controller.state.value.committedMutation,
            )
            if (closeGap) {
                assertTrue(controller.state.value.load is HistoryDetailLoad.Failure)
                compose.runOnIdle {
                    oldConfirm()
                    readFailure.set(false)
                }
                compose
                    .onNodeWithTag(
                        "history-retry",
                    ).revealInViewport()
                    .performSemanticsAction(SemanticsActions.OnClick) {
                        it()
                    }
                f.await { controller.state.value.load is HistoryDetailLoad.Content }
            }
            compose.runOnIdle { oldConfirm() }
            assertEquals(1, writes.get())
            assertEquals(
                staged,
                written
                    .get()
                    .timeline!!
                    .operations
                    .single(),
            )
            val after = f.store.history.getSequenceDetail(runtime.execution.id)!!
            val rootAfter = f.store.sequence(runtime.execution.id)
            val childrenAfter = f.store.children(runtime.execution.id)
            if (!closeGap) assertEquals(childrenBefore, childrenAfter)
            val targetAfter = rootAfter.occurrences.single { it.id == target.occurrenceId }
            assertEquals(
                rootBefore.occurrences.single { it.id == target.occurrenceId }.copy(
                    status = RuntimeOccurrenceStatus.DELETED_EXECUTION,
                    isDeletedFromHistory = true,
                ),
                targetAfter,
            )
            val childAfter = childrenAfter.single { it.id == removedChild.id }
            if (closeGap) {
                assertEquals(
                    removedChild.copy(deletedAt = childAfter.deletedAt, updatedAt = childAfter.updatedAt),
                    childAfter,
                )
            } else {
                assertEquals(removedChild, childAfter)
            }
            assertTrue(childAfter.deletedAt != null)
            assertEquals(listOf(before.occurrences.last().occurrenceId), after.occurrences.map { it.occurrenceId })
            val shift = if (closeGap) 1_000L else 0L
            assertEquals(before.root.startedAt, after.root.startedAt)
            assertEquals(before.root.completedAt.minusMillis(shift), after.root.completedAt)
            assertEquals(before.root.primaryLocalDate, after.root.primaryLocalDate)
            val laterAfter = childrenAfter.single { it.id == laterChild.id }
            assertEquals(laterChild.startedAt!!.minusMillis(shift), laterAfter.startedAt)
            assertEquals(laterChild.completedAt!!.minusMillis(shift), laterAfter.completedAt)
            assertEquals(laterChild.originalZoneId, laterAfter.originalZoneId)
            assertEquals(
                laterAfter.startedAt!!
                    .atZone(laterChild.originalZoneId)
                    .offset.totalSeconds / 60,
                laterAfter.originalUtcOffsetMinutes,
            )
            val retainedOccurrence = after.occurrences.single()
            val originalOccurrence = before.occurrences.single { it.occurrenceId == retainedOccurrence.occurrenceId }
            assertEquals(
                originalOccurrence.copy(
                    enteredAt = originalOccurrence.enteredAt?.minusMillis(shift),
                    completedAt = originalOccurrence.completedAt?.minusMillis(shift),
                    child = retainedOccurrence.child,
                    childMutationFacts = retainedOccurrence.childMutationFacts,
                ),
                retainedOccurrence,
            )
            assertEquals(laterChild.id, retainedOccurrence.child!!.executionId)
            assertEquals(
                laterChild.copy(
                    startedAt = laterChild.startedAt!!.minusMillis(shift),
                    completedAt = laterChild.completedAt!!.minusMillis(shift),
                    primaryLocalDate = laterAfter.startedAt!!.atZone(laterChild.originalZoneId).toLocalDate(),
                    originalUtcOffsetMinutes =
                        laterAfter.startedAt!!
                            .atZone(laterChild.originalZoneId)
                            .offset.totalSeconds / 60,
                    updatedAt = laterAfter.updatedAt,
                    pauses =
                        laterChild.pauses.map {
                            it.copy(
                                startedAt = it.startedAt.minusMillis(shift),
                                endedAt = it.endedAt?.minusMillis(shift),
                            )
                        },
                ),
                laterAfter,
            )
            assertEquals(
                laterAfter.startedAt!!.atZone(laterChild.originalZoneId).toLocalDate(),
                laterAfter.primaryLocalDate,
            )
            assertEquals(
                laterChild.pauses.map {
                    it.copy(startedAt = it.startedAt.minusMillis(shift), endedAt = it.endedAt?.minusMillis(shift))
                },
                laterAfter.pauses,
            )
            if (closeGap) {
                assertTrue(staged.pauses.isEmpty())
            } else {
                val added = staged.pauses.single()
                assertEquals(target.enteredAt, added.startedAt)
                assertEquals(target.completedAt, added.endedAt)
                assertEquals(com.alexandr5476.lifetracing.domain.SequenceIntervalKind.EXPLICIT_PAUSE, added.kind)
            }
            // Moving owned intervals past fixed ownerless intervals changes canonical read order.
            assertEquals(
                (
                    before.intervals
                        .filter { it.occurrenceId != target.occurrenceId }
                        .map {
                            if (it.occurrenceId ==
                                laterChild.sequenceOccurrenceId
                            ) {
                                it.copy(
                                    startedAt = it.startedAt.minusMillis(shift),
                                    endedAt = it.endedAt?.minusMillis(shift),
                                )
                            } else {
                                it
                            }
                        } + staged.pauses
                ).sortedWith(compareBy({ it.startedAt }, { it.id.value })),
                after.intervals,
            )
            assertEquals(Duration.ofMillis(2_900), after.root.activeDuration)
            assertEquals(Duration.ofSeconds(if (closeGap) 5 else 6), after.root.wallDuration)
            assertEquals(after.root.wallDuration.minus(after.root.activeDuration), after.root.pauseDuration)
            val planAfter = f.store.plans.getPlan(plan.id)!!
            assertEquals(
                planBefore.copy(fulfilledAt = after.root.completedAt, updatedAt = planAfter.updatedAt),
                planAfter,
            )
            if (!closeGap) assertEquals(planBefore, planAfter)
            val immutable =
                factsBefore.keys -
                    setOf(
                        "sequence_executions",
                        "sequence_occurrences",
                        "sequence_intervals",
                        "activity_executions",
                        "activity_execution_pauses",
                        "plan_entries",
                    )
            assertEquals(
                factsBefore.filterKeys { it in immutable },
                f.store.durableFacts().filterKeys { it in immutable },
            )
            val sequenceStats = f.store.statistics.sequenceSeries(source.statisticsSeriesId, StatisticsPeriod.AllTime)
            val activityStats = f.store.statistics.activitySeries(activity.statisticsSeriesId, StatisticsPeriod.AllTime)
            val global = f.store.statistics.global(StatisticsPeriod.AllTime)
            val dailyQuery = DailyQuery(after.root.primaryLocalDate, Instant.now(), 20, zone)
            val dailyAfter =
                f.store.daily
                    .getDaily(dailyQuery)
                    .completedHistory
            val historyAfter = f.roots(f.store, after.root.primaryLocalDate)
            f.systemBack()
            f.reopen(historyDay = after.root.primaryLocalDate) {
                assertEquals(rootAfter, sequence(runtime.execution.id))
                assertEquals(childrenAfter, children(runtime.execution.id))
                assertEquals(after, history.getSequenceDetail(runtime.execution.id))
                assertEquals(historyAfter, f.roots(this, after.root.primaryLocalDate))
                assertTrue(historyAfter.contains(after.root))
                assertEquals(dailyAfter, daily.getDaily(dailyQuery).completedHistory)
                assertTrue(dailyAfter.contains(after.root))
                assertEquals(planAfter, plans.getPlan(plan.id))
                assertEquals(PlanEntryStatus.FULFILLED, planReads.getFocusedAction(plan.id).identity.status)
                assertEquals(after.root.completedAt, plans.getPlan(plan.id)!!.fulfilledAt)
                assertEquals(
                    sequenceStats,
                    statistics.sequenceSeries(source.statisticsSeriesId, StatisticsPeriod.AllTime),
                )
                assertEquals(after.root.activeDuration, sequenceStats.activeDurations.total)
                assertEquals(global, statistics.global(StatisticsPeriod.AllTime))
                assertEquals(after.root.activeDuration, global.totalTrackedDuration)
                assertEquals(
                    activityStats,
                    statistics.activitySeries(activity.statisticsSeriesId, StatisticsPeriod.AllTime),
                )
                assertEquals(1L, activityStats.executionCount)
                assertEquals(laterAfter.completedAt, activityStats.firstPerformedAt)
                assertEquals(
                    1L,
                    statistics
                        .activitySeries(
                            activity.statisticsSeriesId,
                            StatisticsPeriod.Day(laterAfter.primaryLocalDate),
                        ).executionCount,
                )
                assertEquals(
                    0L,
                    statistics
                        .activitySeries(
                            activity.statisticsSeriesId,
                            StatisticsPeriod.Day(laterAfter.primaryLocalDate.plusDays(if (closeGap) 1 else -1)),
                        ).executionCount,
                )
                assertEquals(factsBefore.filterKeys { it in immutable }, durableFacts().filterKeys { it in immutable })
            }
        }

    private fun sequenceChildDeletionJourney(noLive: Boolean) =
        journey { f ->
            val activity =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Repeated child",
                        null,
                        if (noLive) TimeTrackingMode.NO_LIVE_TRACKING else TimeTrackingMode.STOPWATCH,
                        null,
                        fields =
                            listOf(
                                ActivityFieldDraft(
                                    DraftIdentity.New("value"),
                                    0,
                                    "Recorded child value",
                                    CustomFieldType.NUMBER,
                                    defaultNumberScaled = 7_000,
                                ),
                            ),
                    ),
                    createdAt = f.seedTime,
                )
            val source =
                f.store.authoring.createSequenceTemplate(
                    SequenceTemplateDraft(
                        "Deletion sequence",
                        null,
                        settings = SequenceTemplateSettings(autoAdvance = false),
                        fields =
                            listOf(
                                com.alexandr5476.lifetracing.domain.SequenceFieldDraft(
                                    DraftIdentity.New("root-value"),
                                    0,
                                    "Root fact",
                                    CustomFieldType.TEXT,
                                    defaultText = "Retained",
                                ),
                            ),
                        nodes =
                            listOf(
                                SequenceNodeDraft.Repeat(
                                    com.alexandr5476.lifetracing.domain.SequenceRepeatBlockDraft(
                                        DraftIdentity.New("repeat"),
                                        0,
                                        2,
                                        listOf(
                                            ActivityStepDraft(
                                                DraftIdentity.New("step"),
                                                0,
                                                StepActivityDraft.FromTemplate(activity.id),
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                    ),
                    createdAt = f.seedTime,
                )
            val plan = f.store.plans.createSequencePlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val started = f.seedTime.plusMillis(1)
            val runtime =
                f.store.live.startSequenceFromPlan(
                    f.store.planReads
                        .getFocusedAction(plan.id)
                        .identity,
                    started,
                    started,
                    ZoneId.systemDefault(),
                )
            if (noLive) {
                f.store.live.endSequenceEarly(started)
            } else {
                f.store.live.pauseActiveSequence(started.plusMillis(100))
                f.store.live.resumeActiveSequence(started.plusMillis(200))
                f.store.live.completeCurrentSequenceStep(
                    requireNotNull(runtime.execution.currentOccurrenceId),
                    started.plusSeconds(1),
                )
                val next = f.store.live.startNextSequenceStep(started.plusSeconds(2))
                f.store.live.completeCurrentSequenceStep(
                    requireNotNull(next.execution.currentOccurrenceId),
                    started.plusSeconds(3),
                )
            }
            val before = f.store.history.getSequenceDetail(runtime.execution.id)!!
            val rootBefore = f.store.sequence(runtime.execution.id)
            val childrenBefore = f.store.children(runtime.execution.id)
            val planBefore = f.store.plans.getPlan(plan.id)!!
            val frozenPlanBefore = f.store.planReads.getFocusedAction(plan.id)
            val factsBefore = f.store.durableFacts()
            val target = before.occurrences.first()
            val childBefore = childrenBefore.single { it.sequenceOccurrenceId == target.occurrenceId }
            val activityBefore =
                f.store.statistics.activitySeries(
                    activity.statisticsSeriesId,
                    StatisticsPeriod.AllTime,
                )
            val sequenceBefore = f.store.statistics.sequenceSeries(source.statisticsSeriesId, StatisticsPeriod.AllTime)
            val globalBefore = f.store.statistics.global(StatisticsPeriod.AllTime)
            val historyBefore = f.roots(f.store, before.root.primaryLocalDate)
            val dailyQuery = DailyQuery(before.root.primaryLocalDate, Instant.now(), 20, before.originalZoneId)
            val dailyBefore =
                f.store.daily
                    .getDaily(dailyQuery)
                    .completedHistory
            assertEquals(PlanEntryStatus.FULFILLED, planBefore.status)
            assertEquals(
                if (noLive) SequenceExecutionStatus.ENDED_EARLY else SequenceExecutionStatus.COMPLETED,
                before.root.status,
            )
            assertTrue(childBefore.values.isNotEmpty())
            assertTrue(rootBefore.values.isNotEmpty())
            assertEquals(1, target.repeatIteration)
            if (noLive) {
                assertNull(childBefore.startedAt)
                assertNull(childBefore.activeDuration)
            } else {
                assertTrue(childBefore.pauses.isNotEmpty())
            }
            // Earlier versions kept a visible occurrence after the child execution was soft-deleted.
            f.store.sequenceHistoryCommands.deleteChildHistory(
                runtime.execution.id,
                com.alexandr5476.lifetracing.domain.SequenceChildHistoryDeletionCommand(
                    before.updatedAt,
                    target.occurrenceId,
                    childBefore.id,
                ),
                Instant.now(),
            )
            val tombstoneFacts = f.store.durableFacts()
            f.launch(languageTag = if (noLive) "ru" else null)
            if (noLive) f.applyAppearance("ru", 1.5f, 120, 130) else f.applyAppearance("en", 1f, 90, 90)
            f.openHistoryFact(source.name, before.root.primaryLocalDate)
            val controller = requireNotNull(f.host().sequenceHistoryMutationRouteSessions.activeSession).controller

            fun openTombstone() {
                compose
                    .onNodeWithTag(
                        "sequence-history-detail-list",
                    ).performScrollToKey("occurrence:${target.occurrenceId.value}")
                compose.onNodeWithTag("history-occurrence-${target.occurrenceId.value}").performClick()
                val deleted = compose.onNodeWithTag("sequence-deleted-${target.occurrenceId.value}")
                try {
                    // Opening the record must not pan the dialog to the empty comment or start input.
                    compose.onNodeWithTag("timeline-comment").assertIsNotFocused()
                    deleted.assertIsDisplayed()
                } catch (failure: AssertionError) {
                    val tree = compose.onAllNodes(isRoot()).printToString(maxDepth = Int.MAX_VALUE)
                    val report = nativeFailureReport("Deleted step status in the reopened dialog\n$tree")
                    throw AssertionError("${failure.message}\n$report", failure)
                }
                childBefore.values.forEach { value ->
                    compose.onNodeWithTag("timeline-field-${value.snapshotFieldId.value}").assertDoesNotExist()
                }
            }
            openTombstone()
            compose
                .onNodeWithTag(
                    "sequence-history-delete-child-${target.occurrenceId.value}",
                ).revealInViewport()
                .performClick()
            compose.onNodeWithTag("history-step-replace").assertDoesNotExist()
            compose.onNodeWithTag("history-step-pause").revealInViewport().performClick()
            if (noLive) compose.onNodeWithText(f.text(R.string.history_step_instant_delete_preview)).assertExists()
            compose.onNodeWithTag("sequence-history-confirm-structural").revealInViewport().performClick()
            f.await { controller.state.value.draftDetail != null }
            assertFalse(
                controller.state.value.draftDetail!!
                    .occurrences
                    .any { it.occurrenceId == target.occurrenceId },
            )
            assertEquals(tombstoneFacts, f.store.durableFacts())
            f.invoke(R.string.timeline_discard)
            f.await { controller.state.value.draftDetail == null }
            openTombstone()
            compose.onNodeWithTag("timeline-apply").revealInViewport().performClick()
            val after = f.store.history.getSequenceDetail(runtime.execution.id)!!
            val rootAfter = f.store.sequence(runtime.execution.id)
            val childAfter = f.store.activity(childBefore.id)
            assertEquals(
                rootBefore.copy(
                    updatedAt = rootAfter.updatedAt,
                    occurrences =
                        rootBefore.occurrences.map {
                            if (it.id ==
                                target.occurrenceId
                            ) {
                                it.copy(
                                    status = RuntimeOccurrenceStatus.DELETED_EXECUTION,
                                )
                            } else {
                                it
                            }
                        },
                ),
                rootAfter,
            )
            assertEquals(
                childBefore.copy(deletedAt = childAfter.deletedAt, updatedAt = childAfter.updatedAt),
                childAfter,
            )
            assertTrue(childAfter.deletedAt != null)
            val tombstone = after.occurrences.single { it.occurrenceId == target.occurrenceId }
            assertEquals(
                target.copy(
                    status = RuntimeOccurrenceStatus.DELETED_EXECUTION,
                    child = null,
                ),
                tombstone,
            )
            assertFalse(tombstone.isDeletedFromHistory)
            val immutableTables =
                factsBefore.keys - setOf("sequence_executions", "sequence_occurrences", "activity_executions")
            assertEquals(
                factsBefore.filterKeys { it in immutableTables },
                f.store.durableFacts().filterKeys {
                    it in
                        immutableTables
                },
            )
            assertEquals(
                childrenBefore.filter { it.id != childBefore.id },
                f.store.children(runtime.execution.id).filter {
                    it.id !=
                        childBefore.id
                },
            )
            assertEquals(before.root, after.root)
            assertEquals(before.intervals, after.intervals)
            assertEquals(before.fields, after.fields)
            assertEquals(tombstoneFacts, f.store.durableFacts())
            assertEquals(0L, controller.state.value.refreshGeneration)
            f.systemBack()
            f.reopen(historyDay = before.root.primaryLocalDate) {
                assertEquals(rootAfter, sequence(runtime.execution.id))
                assertEquals(childAfter, activity(childBefore.id))
                assertEquals(after, history.getSequenceDetail(runtime.execution.id))
                assertEquals(historyBefore, f.roots(this, before.root.primaryLocalDate))
                assertEquals(dailyBefore, daily.getDaily(dailyQuery).completedHistory)
                assertEquals(planBefore, plans.getPlan(plan.id))
                assertEquals(frozenPlanBefore, planReads.getFocusedAction(plan.id))
                assertEquals(
                    sequenceBefore,
                    statistics.sequenceSeries(source.statisticsSeriesId, StatisticsPeriod.AllTime),
                )
                assertEquals(globalBefore, statistics.global(StatisticsPeriod.AllTime))
                val activityAfter = statistics.activitySeries(activity.statisticsSeriesId, StatisticsPeriod.AllTime)
                assertEquals(activityBefore.executionCount - 1, activityAfter.executionCount)
                assertEquals(
                    childrenBefore.filter { it.id != childBefore.id },
                    children(runtime.execution.id).filter {
                        it.id !=
                            childBefore.id
                    },
                )
                assertEquals(
                    factsBefore.filterKeys { it in immutableTables },
                    durableFacts().filterKeys {
                        it in
                            immutableTables
                    },
                )
                if (noLive) {
                    assertNull(activity(childBefore.id).startedAt)
                    assertNull(activity(childBefore.id).activeDuration)
                }
            }
        }

    @Test
    fun nativeSequenceTimingCorrectionReopensCanonicalDateChildIntervalStatisticsAndFulfilledPlan() =
        journey { f ->
            val source = f.sequenceTemplate()
            val plan = f.store.plans.createSequencePlanFromTemplate(source.id, f.schedule(), f.seedTime)
            val started = f.seedTime.plusMillis(1)
            val runtime =
                f.store.live.startSequenceFromPlan(
                    f.store.planReads
                        .getFocusedAction(plan.id)
                        .identity,
                    started,
                    started,
                    ZoneId.systemDefault(),
                )
            f.store.live.pauseActiveSequence(started.plusMillis(100))
            f.store.live.resumeActiveSequence(started.plusMillis(200))
            f.store.live.completeCurrentSequenceStep(
                requireNotNull(runtime.execution.currentOccurrenceId),
                started.plusSeconds(1),
            )
            val secondRuntime = f.store.live.startNextSequenceStep(started.plusSeconds(2))
            f.store.live.completeCurrentSequenceStep(
                requireNotNull(secondRuntime.execution.currentOccurrenceId),
                started.plusSeconds(3),
            )
            val before = f.store.history.getSequenceDetail(runtime.execution.id)!!
            val beforeChildren = f.store.children(runtime.execution.id)
            val beforePlan = f.store.plans.getPlan(plan.id)!!
            val target = before.occurrences.last()
            val interval =
                before.intervals.last {
                    it.occurrenceId == target.occurrenceId &&
                        it.kind == com.alexandr5476.lifetracing.domain.SequenceIntervalKind.ACTIVE_STEP
                }
            val changedStart =
                started
                    .atZone(
                        before.originalZoneId,
                    ).toLocalDate()
                    .minusDays(1)
                    .atStartOfDay(before.originalZoneId)
                    .toInstant()
                    .plusMillis(123)
            val changedEnd = before.root.completedAt.plusMillis(123)
            val changedChildStart = requireNotNull(target.enteredAt).plusMillis(123)
            f.launch()
            f.openHistoryFact(source.name)
            val controller =
                f
                    .host()
                    .sequenceHistoryMutationRouteSessions.activeSession!!
                    .controller
            val originalFirst = before.occurrences.first()
            val staged =
                SequenceTimelineEdit(
                    stepTimes =
                        mapOf(
                            originalFirst.occurrenceId to
                                TimelineSpan(changedStart, requireNotNull(originalFirst.completedAt)),
                            target.occurrenceId to TimelineSpan(changedChildStart, changedEnd),
                        ),
                )

            fun stage(edit: SequenceTimelineEdit) {
                edit.stepTimes.forEach { (id, span) ->
                    compose.onNodeWithTag("sequence-history-detail-list").performScrollToKey("occurrence:${id.value}")
                    compose.onNodeWithTag("history-occurrence-${id.value}").performClick()
                    val child = before.occurrences.single { it.occurrenceId == id }.child!!
                    val startZone = child.originalZoneId ?: before.originalZoneId
                    val endZone = child.endZoneId ?: startZone
                    listOf("timeline-start" to span.start.atZone(startZone), "timeline-end" to span.end.atZone(endZone))
                        .forEach { (tag, at) ->
                            val local =
                                java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME
                                    .format(at)
                            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.SetText) { set ->
                                assertTrue(
                                    set(
                                        androidx.compose.ui.text
                                            .AnnotatedString(local),
                                    ),
                                )
                            }
                        }
                    compose.onNodeWithTag("timeline-apply").performClick()
                }
            }
            stage(staged)
            val oldSave =
                compose
                    .onNodeWithTag(
                        "timeline-save",
                    ).fetchSemanticsNode()
                    .config[SemanticsActions.OnClick]
                    .action!!
            f.store.sequenceHistoryCommands.correctTiming(
                runtime.execution.id,
                SequenceHistoryTimingCorrection(before.updatedAt, endedAt = before.root.completedAt.plusMillis(2)),
                Instant.now(),
            )
            val competing = f.store.history.getSequenceDetail(runtime.execution.id)!!
            val competingFacts = f.store.durableFacts()
            compose.onNodeWithTag("timeline-save").performClick()
            f.await {
                controller.state.value.issue == SequenceHistoryMutationIssue.STALE &&
                    controller.state.value.load is HistoryDetailLoad.Content
            }
            compose.runOnIdle { oldSave() }
            compose.waitForIdle()
            assertEquals(competing, f.store.history.getSequenceDetail(runtime.execution.id))
            assertEquals(competingFacts, f.store.durableFacts())
            assertEquals(0L, controller.state.value.refreshGeneration)
            stage(staged)
            compose.onNodeWithTag("timeline-save").performClick()
            f.await { controller.state.value.refreshGeneration == 1L && !controller.state.value.isMutating }
            assertTrue(controller.state.value.load is HistoryDetailLoad.Content)
            val after = f.store.history.getSequenceDetail(runtime.execution.id)!!
            assertEquals(changedStart, after.root.startedAt)
            assertEquals(before.root.primaryLocalDate.minusDays(1), after.root.primaryLocalDate)
            assertEquals(changedEnd, after.root.completedAt)
            assertEquals(
                changedChildStart,
                after.occurrences
                    .last()
                    .child!!
                    .startedAt,
            )
            assertEquals(changedChildStart, after.intervals.single { it.id == interval.id }.startedAt)
            assertTrue(beforeChildren.any { it.pauses.isNotEmpty() })
            assertEquals(
                beforeChildren.associate { it.id to it.pauses },
                f.store.children(runtime.execution.id).associate {
                    it.id to
                        it.pauses
                },
            )
            assertEquals(
                after.occurrences
                    .mapNotNull {
                        it.child?.activeDuration
                    }.fold(Duration.ZERO, Duration::plus),
                after.root.activeDuration,
            )
            assertEquals(before.root.snapshotId, after.root.snapshotId)
            assertEquals(before.occurrences.map { it.activity }, after.occurrences.map { it.activity })
            val correctedPlan = f.store.plans.getPlan(plan.id)!!
            assertEquals(beforePlan.copy(fulfilledAt = changedEnd, updatedAt = correctedPlan.updatedAt), correctedPlan)
            assertEquals(PlanEntryStatus.FULFILLED, correctedPlan.status)
            assertEquals(runtime.execution.id, correctedPlan.fulfilledSequenceExecutionId)
            val children = f.store.children(runtime.execution.id)
            f.systemBack()
            f.reopen(historyDay = after.root.primaryLocalDate) {
                assertEquals(after, history.getSequenceDetail(runtime.execution.id))
                assertEquals(children, children(runtime.execution.id))
                assertEquals(correctedPlan, plans.getPlan(plan.id))
                assertEquals(changedEnd, plans.getPlan(plan.id)!!.fulfilledAt)
                assertEquals(
                    1L,
                    statistics.sequenceSeries(source.statisticsSeriesId, StatisticsPeriod.AllTime).executionCount,
                )
                assertEquals(1L, statistics.global(StatisticsPeriod.AllTime).topLevelExecutionCount)
                assertEquals(
                    after.root.activeDuration,
                    statistics.global(StatisticsPeriod.AllTime).totalTrackedDuration,
                )
                assertTrue(
                    daily
                        .getDaily(
                            DailyQuery(after.root.primaryLocalDate, Instant.now(), 20, before.originalZoneId),
                        ).completedHistory
                        .any {
                            it is com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot &&
                                it.executionId == runtime.execution.id
                        },
                )
            }
        }

    @Test
    fun nativeSequenceDstNoLiveCommitReadFailureRetriesReadOnlyAndReopensCanonicalFacts() =
        journey { f ->
            val zone = ZoneId.of("Europe/Berlin")
            val started = Instant.parse("2026-10-25T00:20:12.123Z")
            val activity =
                f.store.authoring.createActivityTemplate(
                    ActivityTemplateDraft("No-live repeated hour", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                    createdAt = started.minusSeconds(2),
                )
            val source =
                f.store.authoring.createSequenceTemplate(
                    SequenceTemplateDraft(
                        "DST sequence",
                        null,
                        nodes =
                            listOf(
                                SequenceNodeDraft.Step(
                                    ActivityStepDraft(
                                        DraftIdentity.New("only"),
                                        0,
                                        StepActivityDraft.FromTemplate(activity.id),
                                    ),
                                ),
                            ),
                    ),
                    createdAt = started.minusSeconds(1),
                )
            val runtime = f.store.library.startSequenceFromTemplate(source.id, started, started, zone, source.revision)
            val previousZone = TimeZone.getDefault()
            try {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                f.store.live.completeCurrentSequenceStep(
                    requireNotNull(runtime.execution.currentOccurrenceId),
                    started.plusSeconds(60),
                )
            } finally {
                TimeZone.setDefault(previousZone)
            }
            val before = f.store.history.getSequenceDetail(runtime.execution.id)!!
            assertEquals(
                zone,
                before.occurrences
                    .single()
                    .child!!
                    .endZoneId,
            )
            assertNull(
                before.occurrences
                    .single()
                    .child!!
                    .startedAt,
            )
            assertNull(
                before.occurrences
                    .single()
                    .child!!
                    .activeDuration,
            )
            f.launch()
            val attempts =
                java.util.concurrent.atomic
                    .AtomicInteger()
            val reads =
                java.util.concurrent.atomic
                    .AtomicInteger()
            val failRead =
                java.util.concurrent.atomic
                    .AtomicBoolean(true)
            val controller =
                SequenceHistoryMutationController(
                    f.uiScope(),
                    runtime.execution.id,
                    { id ->
                        reads.incrementAndGet()
                        if (attempts.get() > 0 && failRead.get()) error("canonical reload unavailable after commit")
                        kotlinx.coroutines.withContext(
                            kotlinx.coroutines.Dispatchers.IO,
                        ) { f.store.history.getSequenceDetail(id) }
                    },
                    { id, correction, at ->
                        attempts.incrementAndGet()
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            f.store.sequenceHistoryCommands.correctTiming(id, correction, at)
                        }
                    },
                    { _, _, _ -> error("unexpected child writer") },
                    { _, _, _ -> error("unexpected structural writer") },
                )
            compose.runOnIdle {
                f.host().sequenceHistoryMutationRouteSessions.acquire(
                    runtime.execution.id,
                ) { controller }
            }
            f.openHistoryFact(source.name, before.root.primaryLocalDate)
            val secondOccurrence = Instant.parse("2026-10-25T01:35:27.456Z")
            val step = before.occurrences.single()
            compose.onNodeWithTag("history-occurrence-${step.occurrenceId.value}").performClick()
            compose.onNodeWithTag("timeline-end").performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(
                    it(
                        androidx.compose.ui.text
                            .AnnotatedString("2026-10-25T02:35:27.456"),
                    ),
                )
            }
            compose.onNodeWithTag("timeline-end-offset-+01:00").revealInViewport().performClick()
            compose.onNodeWithTag("timeline-apply").performClick()
            compose.onNodeWithTag("timeline-save").performClick()
            f.await { controller.state.value.load is HistoryDetailLoad.Failure }
            compose
                .onNodeWithText(
                    f.text(
                        R.string.history_correction_reload_failure,
                        f.text(R.string.history_changes_saved),
                    ),
                ).assertIsDisplayed()
            assertEquals(1, attempts.get())
            assertEquals(1L, controller.state.value.refreshGeneration)
            failRead.set(false)
            f.invoke(R.string.history_retry)
            f.await { controller.state.value.load is HistoryDetailLoad.Content }
            assertEquals(1, attempts.get())
            assertEquals(3, reads.get())
            val after = f.store.history.getSequenceDetail(runtime.execution.id)!!
            assertEquals(secondOccurrence, after.root.completedAt)
            assertNull(
                after.occurrences
                    .single()
                    .child!!
                    .activeDuration,
            )
            assertEquals(
                secondOccurrence,
                after.occurrences
                    .single()
                    .child
                    ?.completedAt,
            )
            assertEquals(step.occurrenceId, after.occurrences.single().occurrenceId)
            f.systemBack()
            f.reopen(historyDay = after.root.primaryLocalDate, originalZone = zone) {
                assertEquals(after, history.getSequenceDetail(runtime.execution.id))
                assertNull(
                    history
                        .getSequenceDetail(runtime.execution.id)!!
                        .occurrences
                        .single()
                        .child!!
                        .startedAt,
                )
                assertEquals(1L, statistics.global(StatisticsPeriod.AllTime).topLevelExecutionCount)
                assertEquals(
                    after.root.activeDuration,
                    statistics.global(StatisticsPeriod.AllTime).totalTrackedDuration,
                )
                assertEquals(
                    1L,
                    statistics.activitySeries(activity.statisticsSeriesId, StatisticsPeriod.AllTime).executionCount,
                )
                assertTrue(
                    daily
                        .getDaily(
                            DailyQuery(after.root.primaryLocalDate, Instant.now(), 20, zone),
                        ).completedHistory
                        .any {
                            it is com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot &&
                                it.executionId == runtime.execution.id
                        },
                )
            }
        }

    private fun journey(body: (Fixture) -> Unit) =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
            app.withDisposableRuntime { environment ->
                val fixture = Fixture(app) { runBlocking { environment.close() } }
                try {
                    body(fixture)
                } finally {
                    fixture.close()
                }
            }
        }

    private fun timerJourney(body: (Fixture, TimerOfferFixture, ManifestRuntimeEnvironment) -> Unit) =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
            TimerOfferFixture(app).use { timerOffer ->
                app.withDisposableRuntime(timerOffer = timerOffer) { environment ->
                    Fixture(app) { runBlocking { environment.close() } }.use { body(it, timerOffer, environment) }
                }
            }
        }

    private inner class Fixture(
        private val app: RuntimeIsolationApplication,
        private val closeGraph: () -> Unit,
    ) : AutoCloseable {
        val seedTime: Instant = Instant.ofEpochMilli(Instant.now().minusSeconds(10).toEpochMilli())
        private val zone = ZoneId.systemDefault()
        private val day = Instant.now().atZone(zone).toLocalDate()
        var store = RuntimeRecoveryStore(app, "lifetracing.db")
        private var scenario: ActivityScenario<MainActivity>? = null
        private var activity: MainActivity? = null
        private var originalLocales: LocaleListCompat? = null

        fun host() = requireNotNull(activity)

        // Match production UI dispatch while retaining the disposable graph's job.
        fun uiScope(): CoroutineScope =
            CoroutineScope(LifeTracingRuntimeGraph.from(host()).scope.coroutineContext + Dispatchers.Main.immediate)

        private var resourceContext: android.content.Context? = null
        private var originalAppearance: AppearancePreferences? = null

        fun useProductionAppearance(
            interfaceScale: Int,
            textScale: Int,
        ) = runBlocking {
            val preferences = AppearancePreferencesRepository(app)
            check(originalAppearance == null)
            originalAppearance = preferences.preferences.first()
            preferences.setInterfaceScalePercent(interfaceScale)
            preferences.setTextScalePercent(textScale)
        }

        fun text(
            id: Int,
            vararg args: Any,
        ) = (resourceContext ?: host()).getString(id, *args)

        fun applyAppearance(
            language: String,
            font: Float,
            interfaceScale: Int,
            textScale: Int,
            themeMode: ThemeMode = ThemeMode.SYSTEM,
        ) {
            val configuration =
                android.content.res.Configuration(host().resources.configuration).apply {
                    setLocale(Locale.forLanguageTag(language))
                    fontScale = font
                }
            mountAppearance(
                configuration,
                Density(host().resources.displayMetrics.density, font),
                AppearancePreferences(
                    themeMode = themeMode,
                    interfaceScalePercent = interfaceScale,
                    textScalePercent = textScale,
                ),
            )
        }

        fun applyAppearance(
            configuration: PrimaryWorkflowAppearance,
            runtimeAuthorization: RuntimeAuthorizationController? = null,
        ) = mountAppearance(
            configuration.configuration(host().resources.configuration),
            configuration.inheritedDensity(host().resources.displayMetrics.density),
            configuration.preferences,
            runtimeAuthorization,
        )

        private fun mountAppearance(
            configuration: android.content.res.Configuration,
            inheritedDensity: Density,
            appearance: AppearancePreferences,
            runtimeAuthorization: RuntimeAuthorizationController? = null,
        ) {
            val localized = host().createConfigurationContext(configuration)
            resourceContext = localized
            scenario!!.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(
                        LocalContext provides localized,
                        LocalConfiguration provides configuration,
                        LocalDensity provides inheritedDensity,
                    ) {
                        LifeTracingApp(
                            appearance = appearance,
                            runtimeAuthorization = runtimeAuthorization,
                            startActivityRouteSessions = activity.startActivityRouteSessions,
                            activityTemplateEditorRouteSessions = activity.activityTemplateEditorRouteSessions,
                            sequenceTemplateEditorRouteSessions = activity.sequenceTemplateEditorRouteSessions,
                            libraryControllerOwner = activity.libraryControllerOwner,
                            expandedLiveSequenceRouteSessions = activity.expandedLiveSequenceRouteSessions,
                            planControllerOwner = activity.planControllerOwner,
                            planExecutionRouteSessions = activity.planExecutionRouteSessions,
                            historyControllerOwner = activity.historyControllerOwner,
                            statisticsControllerOwner = activity.statisticsControllerOwner,
                            statisticsSeriesDetailRouteSessions = activity.statisticsSeriesDetailRouteSessions,
                            manualActivityEntryRouteSessions = activity.manualActivityEntryRouteSessions,
                            activityHistoryMutationRouteSessions = activity.activityHistoryMutationRouteSessions,
                            sequenceHistoryMutationRouteSessions = activity.sequenceHistoryMutationRouteSessions,
                        )
                    }
                }
            }
            compose.waitForIdle()
        }

        fun schedule() = PlanSchedule.FloatingDay(day)

        fun await(condition: () -> Boolean) = compose.waitUntil(10_000, condition)

        fun activeSessionState() = store.live.getActiveSession()?.state

        fun activeActivityId() = store.live.getActiveSession()?.activityExecutionId

        fun publishRuntime() = runBlocking { LifeTracingRuntimeGraph.from(host()).coordinator.onRuntimeStateChanged() }

        fun planFor(id: ActivityTemplateId) = store.plans.createActivityPlanFromTemplate(id, schedule(), seedTime)

        fun awaitTimerExplanation() {
            keyboard.withWindowDiagnosticsOnTimeout(
                "Timer notification explanation did not appear.",
                { compose.runOnUiThread { host().window.decorView } },
            ) {
                await { compose.onAllNodesWithTag("timer_notification_explanation").fetchSemanticsNodes().size == 1 }
            }
            compose.onNodeWithTag("timer_notification_explanation").assertIsDisplayed()
            // The in-window pane still needs a focused Activity before its actions can run.
            keyboard.awaitWindowFocus(compose.onNodeWithTag("timer_notification_decline"))
        }

        fun action(label: String) = compose.onNode(hasText(label) and hasClickAction())

        fun invoke(id: Int) {
            if (id in
                setOf(
                    R.string.plan_back,
                    R.string.history_back,
                    R.string.expanded_sequence_back,
                )
            ) {
                systemBack()
                return
            }
            await {
                tryInvokeCurrent(
                    (hasText(text(id)) or hasContentDescription(text(id))) and hasClickAction() and
                        androidx.compose.ui.test
                            .isEnabled(),
                )
            }
            // Let NavDisplay install the destination and its Back handler before the next input.
            compose.waitForIdle()
        }

        fun openSequenceActions() {
            val description = text(R.string.expanded_sequence_global_actions)
            await {
                host()
                    .expandedLiveSequenceRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.commandInFlight == false &&
                    tryInvokeCurrent(
                        hasContentDescription(description) and
                            androidx.compose.ui.test
                                .isEnabled(),
                    )
            }
        }

        fun dailyLanding() {
            await {
                compose
                    .onAllNodes(
                        hasTestTag("primary-tab-day") and
                            androidx.compose.ui.test
                                .isSelected(),
                    ).fetchSemanticsNodes()
                    .size ==
                    1
            }
            compose.waitForIdle()
            compose.onNodeWithContentDescription(text(R.string.daily_previous_day)).assertIsFocused()
        }

        fun launch(
            keyboardNavigation: Boolean = true,
            languageTag: String? = null,
        ) {
            scenario = ActivityScenario.launch(MainActivity::class.java)
            scenario!!.onActivity { activity = it }
            languageTag?.let {
                scenario!!.onActivity { originalLocales = AppCompatDelegate.getApplicationLocales() }
                setLocales(LocaleListCompat.forLanguageTags(it))
            }
            if (keyboardNavigation) {
                val previous = hasContentDescription(text(R.string.daily_previous_day))
                await { compose.onAllNodes(previous).fetchSemanticsNodes().size == 1 }
                val dayControl = compose.onNode(previous)
                keyboard.enter(dayControl)
                dayControl.performSemanticsAction(SemanticsActions.RequestFocus)
            }
        }

        private fun setLocales(locales: LocaleListCompat) {
            val active = requireNotNull(scenario)
            awaitAppLocaleRecreation(compose, active, locales.toLanguageTags()) {
                active.onActivity { AppCompatDelegate.setApplicationLocales(locales) }
            }
            active.onActivity { activity = it }
        }

        private fun closeActivity() {
            originalLocales?.let(::setLocales)
            originalLocales = null
            scenario?.close()
            scenario = null
        }

        fun moveTo(state: Lifecycle.State) {
            checkNotNull(scenario).moveToState(state)
        }

        fun recreate() {
            scenario!!.recreate()
            scenario!!.onActivity { activity = it }
            compose.waitForIdle()
        }

        fun systemBack() {
            compose.waitForIdle()
            scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }

        fun selectPinned(name: String) {
            invoke(R.string.daily_start_activity)
            compose.onNodeWithTag("launcher-search").assertIsFocused()
            await {
                host()
                    .startActivityRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.home is LauncherLoad.Content
            }
            // Large text can leave Pinned outside the lazy list's composed viewport.
            val pinned = hasText(name) and hasClickAction() and hasAnyAncestor(hasTestTag("launcher-pinned"))
            if (compose.onAllNodes(pinned).fetchSemanticsNodes().isEmpty()) {
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(pinned)
            }
            await { tryInvokeCurrent(pinned) }
        }

        fun awaitDailyRuntime() {
            await {
                host().startActivityRouteSessions.activeSession == null &&
                    host().planExecutionRouteSessions.activeSession == null &&
                    store.live.getActiveSession() != null
            }
            await {
                val state =
                    LifeTracingRuntimeGraph
                        .from(app)
                        .dailyController.state.value
                (state.load as? com.alexandr5476.lifetracing.daily.DailyLoadState.Content)?.daily?.active != null &&
                    !state.commandInFlight
            }
            compose.waitForIdle()
        }

        fun awaitDailyTerminal() {
            await {
                store.live.getActiveSession() == null &&
                    host().expandedLiveSequenceRouteSessions.activeSession == null
            }
            await {
                val state =
                    LifeTracingRuntimeGraph
                        .from(app)
                        .dailyController.state.value
                val daily =
                    when (val load = state.load) {
                        is com.alexandr5476.lifetracing.daily.DailyLoadState.Content -> load.daily
                        is com.alexandr5476.lifetracing.daily.DailyLoadState.Empty -> load.daily
                        else -> null
                    }
                daily != null && daily.active == null && !state.commandInFlight
            }
            compose.waitForIdle()
            noRuntimeActions()
            dailyLanding()
        }

        fun noRuntimeActions() {
            for (id in listOf(
                R.string.daily_pause,
                R.string.daily_resume,
                R.string.daily_finish,
                R.string.daily_expand_sequence,
            )) {
                action(text(id)).assertDoesNotExist()
            }
        }

        fun expand() {
            // Daily's header/focus survives Loading; wait for the refreshed active card after Back.
            awaitDailyRuntime()
            compose.onNodeWithTag("daily-expand-sequence").performSemanticsAction(SemanticsActions.OnClick)
            await {
                host()
                    .expandedLiveSequenceRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.confirmedSequence !=
                    null &&
                    compose.onAllNodesWithTag("expanded-heading").fetchSemanticsNodes().size == 1
            }
            keyboard.awaitFocus(compose.onNodeWithTag("expanded-heading"))
        }

        fun planAction(
            name: String,
            noLive: Boolean,
        ) = compose.onNodeWithContentDescription(
            text(
                R.string.plan_execution_action,
                name,
                text(if (noLive) R.string.plan_complete_action else R.string.plan_start_action),
            ),
            substring = true,
        )

        fun openPlan(
            name: String,
            noLive: Boolean,
            origin: PlanExecutionOrigin,
            enterOrigin: Boolean = true,
            waitForContent: Boolean = true,
        ) {
            if (origin == PlanExecutionOrigin.PLAN && enterOrigin) invoke(R.string.daily_plan)
            val description =
                text(
                    R.string.plan_execution_action,
                    name,
                    text(if (noLive) R.string.plan_complete_action else R.string.plan_start_action),
                )
            await {
                tryInvokeCurrent(
                    hasContentDescription(description, substring = true) and
                        androidx.compose.ui.test
                            .isEnabled(),
                )
            }
            await { compose.onAllNodes(hasTestTag("plan-execution-heading")).fetchSemanticsNodes().size == 1 }
            if (waitForContent) {
                await {
                    host()
                        .planExecutionRouteSessions.activeSession
                        ?.controller
                        ?.state
                        ?.value
                        ?.prepared is
                        com.alexandr5476.lifetracing.plan.PlanExecutionLoad.Content
                }
            }
            compose.waitForIdle()
            assertEquals(origin, host().planExecutionRouteSessions.activeSession!!.origin)
            compose.onNodeWithTag("plan-execution-heading").assertIsFocused()
        }

        fun activityTemplate(countdown: Duration = Duration.ZERO) =
            store.authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Journey stopwatch",
                    null,
                    TimeTrackingMode.STOPWATCH,
                    null,
                    settings = ActivityTemplateSettings(startCountdown = countdown),
                ),
                createdAt = seedTime,
            )

        fun timerTemplate(
            name: String,
            countdown: Duration = Duration.ZERO,
            target: Duration = Duration.ofHours(1),
        ) = store.authoring.createActivityTemplate(
            ActivityTemplateDraft(
                name,
                null,
                TimeTrackingMode.TIMER,
                target,
                settings = ActivityTemplateSettings(startCountdown = countdown),
            ),
            createdAt = seedTime,
        )

        fun sequenceTemplate(): com.alexandr5476.lifetracing.domain.SequenceTemplate {
            val activity = activityTemplate()
            return store.authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Journey sequence",
                    null,
                    settings = SequenceTemplateSettings(autoAdvance = false),
                    nodes =
                        (0..1).map { index ->
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("step-$index"),
                                    index,
                                    StepActivityDraft.FromTemplate(activity.id),
                                ),
                            )
                        },
                ),
                createdAt = seedTime,
            )
        }

        fun selectHistoryDay(target: LocalDate = day) {
            val controller = LifeTracingRuntimeGraph.from(app).dailyController
            compose.showHistoryDate(controller, target)
        }

        fun openDailyRecord(tag: String) {
            val daily =
                LifeTracingRuntimeGraph
                    .from(app)
                    .dailyController.state.value
            val page =
                when (val load = daily.load) {
                    is com.alexandr5476.lifetracing.daily.DailyLoadState.Content -> load.daily
                    is com.alexandr5476.lifetracing.daily.DailyLoadState.Empty -> load.daily
                    else -> error("Day " + daily.selectedDate + " has " + load)
                }
            val titles =
                page.completedHistory.map { root ->
                    when (root) {
                        is CompletedActivityHistoryRoot -> "daily-history-activity-" + root.executionId.value
                        is CompletedSequenceHistoryRoot -> "daily-history-sequence-" + root.executionId.value
                    }
                }
            assertTrue("Expected " + tag + " on " + daily.selectedDate + " with roots " + titles, tag in titles)
            compose.onNodeWithTag(tag).revealInViewport().performSemanticsAction(SemanticsActions.OnClick)
        }

        fun openHistoryFact(
            name: String,
            historyDay: LocalDate? = null,
        ) {
            selectHistoryDay(historyDay ?: day)
            await { tryInvokeCurrent(hasText(name) and hasClickAction()) }
            await {
                host()
                    .activityHistoryMutationRouteSessions.activeSession
                    ?.controller
                    ?.state
                    ?.value
                    ?.load is
                    com.alexandr5476.lifetracing.history.HistoryDetailLoad.Content ||
                    host()
                        .sequenceHistoryMutationRouteSessions.activeSession
                        ?.controller
                        ?.state
                        ?.value
                        ?.load is
                        com.alexandr5476.lifetracing.history.HistoryDetailLoad.Content
            }
            compose.waitForIdle()
        }

        fun roots(
            reads: RuntimeRecoveryStore,
            historyDay: LocalDate = day,
        ) = reads.history.getCompletedRoots(
            CompletedHistoryQuery(HistoryDateRange(historyDay, historyDay), 20),
        )

        fun reopen(
            historyDay: LocalDate = day,
            expectedAllTimeCount: Long? = null,
            originalZone: ZoneId = zone,
            checks: RuntimeRecoveryStore.() -> Unit,
        ) {
            val facts = store.durableFacts()
            val roots = roots(store, historyDay)
            roots.forEach { root ->
                assertEquals(originalZone, root.originalZoneId)
                assertEquals(historyDay, root.primaryLocalDate)
            }
            val statistics = store.statistics.global(StatisticsPeriod.AllTime)
            val daily = store.daily.getDaily(DailyQuery(day, Instant.now(), 20, zone))
            closeActivity()
            closeGraph()
            store.close()
            store = RuntimeRecoveryStore(app, "lifetracing.db")
            assertEquals(facts, store.durableFacts())
            assertEquals(roots, roots(store, historyDay))
            assertEquals(statistics, store.statistics.global(StatisticsPeriod.AllTime))
            assertEquals(expectedAllTimeCount ?: roots.size.toLong(), statistics.topLevelExecutionCount)
            assertEquals(
                daily.completedHistory,
                store.daily.getDaily(DailyQuery(day, Instant.now(), 20, zone)).completedHistory,
            )
            store.checks()
        }

        override fun close() {
            try {
                closeActivity()
                // Wait for graph-owned, potentially non-cancellable repository reads before closure.
                closeGraph()
                store.close()
            } finally {
                originalAppearance?.let { original ->
                    runBlocking {
                        val preferences = AppearancePreferencesRepository(app)
                        preferences.setInterfaceScalePercent(original.interfaceScalePercent)
                        preferences.setTextScalePercent(original.textScalePercent)
                    }
                }
            }
        }
    }
}
