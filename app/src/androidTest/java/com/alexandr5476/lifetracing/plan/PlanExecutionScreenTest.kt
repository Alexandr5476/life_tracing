@file:Suppress("LongMethod", "MagicNumber", "MaxLineLength")

package com.alexandr5476.lifetracing.plan

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOption
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.FocusedPlanAction
import com.alexandr5476.lifetracing.domain.NoLiveTimeAccounting
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanSourceState
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.SequenceConfigSnapshot
import com.alexandr5476.lifetracing.domain.SequenceSnapshotActivityStep
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotSettings
import com.alexandr5476.lifetracing.domain.SequenceStepOverrides
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.launcher.LauncherCommit
import com.alexandr5476.lifetracing.launcher.PreflightCountdown
import com.alexandr5476.lifetracing.launcher.PreflightHandle
import com.alexandr5476.lifetracing.launcher.PreflightScheduler
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.PrimaryWorkflowAppearance
import com.alexandr5476.lifetracing.ui.assertTextFullyVisible
import com.alexandr5476.lifetracing.ui.datedClock
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PlanExecutionScreenTest {
    @get:Rule val compose = createComposeRule()

    @get:Rule val keyboard = KeyboardInputFixture(compose)

    @Test
    fun unprojectedExactPlanKeepsATimeZoneAndHidesStoragePrecision() {
        val action =
            PlanExecutionActionTarget(
                "Activity",
                PlanTrackableKind.ACTIVITY,
                PlanTarget.ExactDay(Instant.parse("2026-04-01T11:22:33.456Z"), null),
                false,
                null,
                null,
                null,
            )
        compose.setContent { Text(action.scheduleDescription()) }
        val spoken =
            compose
                .onNode(hasText("11:22:33", substring = true))
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
                .text
        assertFalse(spoken, ".456" in spoken)
        assertTrue(spoken, "UTC" in spoken)
    }

    private fun expectedDateLabel(
        id: Int,
        iso: String,
    ): String {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val format =
            DateTimeFormatter
                .ofLocalizedDate(
                    FormatStyle.FULL,
                ).withLocale(context.resources.configuration.locales[0])
        return context.getString(id, format.format(LocalDate.parse(iso)))
    }

    @Test
    fun focusedHeadingAndFrozenSourceContextAreDiscoverable() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val timer = activity().copy(timeTrackingMode = TimeTrackingMode.TIMER, timerTarget = Duration.ofMinutes(5))
            val action = focusedActivity(timer)
            val controller = controller(scope, action)
            val session = PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.DAILY, controller)
            compose.setContent {
                LifeTracingTheme {
                    PlanExecutionScreen(
                        PlanExecutionState(
                            PlanExecutionLoad.Content(PreparedPlanExecution(action, Duration.ZERO, true)),
                        ),
                        session,
                        {},
                        {},
                    )
                }
            }
            compose.onNodeWithText("Plan execution").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            compose.onNodeWithText("Activity").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            compose.onNodeWithText("Source unavailable").assertExists()
            compose.onNodeWithText(expectedDateLabel(R.string.plan_execution_day, "2026-09-15")).assertExists()
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val goal = context.getString(R.string.record_timer_target, context.getString(R.string.record_minutes, 5))
            compose.onNodeWithText(goal).assertIsDisplayed()
            val status = context.getString(R.string.plan_execution_status, context.getString(R.string.plan_planned))
            val heading = compose.onNode(hasText("Activity") and hasClickAction())
            compose.onNodeWithText(status).assertDoesNotExist()
            heading.assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    context.getString(R.string.library_collapsed),
                ),
            )
            keyboard.enter()
            heading.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            heading.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
            compose.onNodeWithText(status).assertIsDisplayed()
            compose.onNodeWithText(goal).assertIsDisplayed()
            heading.assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    context.getString(R.string.library_expanded),
                ),
            )
            heading.performClick()
            compose.onNodeWithText(status).assertDoesNotExist()
            compose.onNodeWithText("Source unavailable").assertIsDisplayed()
            compose.onNodeWithTag("plan-execution-time-entry").revealInViewport().performClick()
            compose.onNodeWithText(goal).revealInViewport().assertIsDisplayed()
            compose.onNodeWithTag("launcher-options-start").assertExists()
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun exactExecutionShowsTheFrozenTargetAndBackAcrossCombinedAppearances() {
        val name = "A long activity name captured in the scheduled snapshot"
        val at = Instant.parse("2027-11-07T06:30:00Z")
        val zone = ZoneId.of("America/New_York")
        val base = focusedActivity(activity().copy(name = name))
        val action = base.copy(identity = base.identity.copy(target = PlanTarget.ExactDay(at, zone)))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val controller = controller(scope, action)
        val session = PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.PLAN, controller)
        val appearance = mutableStateOf(PrimaryWorkflowAppearance.EnglishMinimum)
        var backs = 0
        try {
            compose.setContent {
                appearance.value.Content {
                    PlanExecutionRoute(session, { backs++ }, {}, { error("No Plan was executed") })
                }
            }
            compose.waitUntil { controller.state.value.prepared is PlanExecutionLoad.Content }
            for (mode in PrimaryWorkflowAppearance.entries) {
                compose.runOnIdle { appearance.value = mode }
                val resources = mode.resourcesContext(context)
                compose.onNodeWithText(name).assertTextFullyVisible()
                val local = at.atZone(java.time.ZoneId.systemDefault())
                val rowTime =
                    DateTimeFormatter
                        .ofPattern(
                            "HH:mm",
                            resources.resources.configuration.locales[0],
                        ).format(local)
                compose.onNode(hasText(rowTime, substring = true)).assertExists()
                val clock =
                    datedClock(resources.resources.configuration.locales[0], seconds = false).format(local)
                val label =
                    if (local.zone.rules
                            .getValidOffsets(local.toLocalDateTime())
                            .size == 2
                    ) {
                        resources.getString(R.string.calendar_time_with_offset, clock, local.offset.id)
                    } else {
                        clock
                    }
                compose
                    .onNodeWithText(
                        resources.getString(R.string.plan_execution_exact, label),
                    ).assertTextFullyVisible()
                compose.onNodeWithTag("plan-execution-submit").revealInViewport().assertIsEnabled()
                compose.runOnIdle {
                    assertEquals(PlanExecutionCommandState.Idle, controller.state.value.command)
                    assertEquals(0, backs)
                }
            }
            val english = PrimaryWorkflowAppearance.EnglishMinimum.resourcesContext(context)
            androidx.test.espresso.Espresso
                .pressBack()
            compose.runOnIdle { assertEquals(1, backs) }
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun activityOffersSecondaryTimeEntry() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val activity = activity()
            val action = focusedActivity(activity)
            val controller = controller(scope, action)
            val session =
                PlanExecutionRouteSession(
                    action.identity,
                    PlanExecutionOrigin.DAILY,
                    controller,
                    now = { now },
                    deviceZone = { ZoneOffset.UTC },
                )
            compose.setContent {
                LifeTracingTheme {
                    PlanExecutionScreen(
                        PlanExecutionState(
                            PlanExecutionLoad.Content(PreparedPlanExecution(action, Duration.ZERO, true)),
                        ),
                        session,
                        {},
                        {},
                    )
                }
            }
            compose.onNodeWithTag("plan-execution-time-entry").assertExists().performClick()
            val startInput = compose.onNodeWithTag("launcher-options-start").assertExists()
            val completion = compose.onNodeWithTag("launcher-options-end").assertExists()
            val save = compose.onNodeWithTag("plan-time-save").assertExists()
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            save.assert(hasText(context.getString(R.string.launcher_one_off_start)))
            val futureStart = context.getString(R.string.launcher_options_future_start)
            val futureEnd = context.getString(R.string.manual_history_future_completion)
            val clear = SemanticsMatcher.keyNotDefined(SemanticsProperties.Error)
            startInput.performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(it(AnnotatedString("2026-09-15 10:01")))
            }
            save.revealInViewport().performClick()
            startInput.assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, futureStart))
            completion.assert(clear)
            compose.onNodeWithText(futureStart, useUnmergedTree = true).assertIsDisplayed()
            startInput.performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(it(AnnotatedString("2026-09-15 09:59")))
            }
            compose.onNodeWithText(futureStart, useUnmergedTree = true).assertDoesNotExist()
            completion.performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(it(AnnotatedString("2026-09-15 10:01")))
            }
            save.assert(hasText(context.getString(R.string.plan_time_entry_save))).revealInViewport().performClick()
            completion.assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, futureEnd))
            startInput.assert(clear)
            compose.onNodeWithText(futureEnd, useUnmergedTree = true).assertIsDisplayed()
            compose
                .onNode(
                    hasClickAction() and hasText(context.getString(R.string.launcher_cancel)),
                ).revealInViewport()
                .performClick()
            startInput.assertDoesNotExist()
            compose.onNodeWithTag("plan-execution-submit").revealInViewport().assertIsEnabled()
            compose.runOnIdle {
                assertNull(session.timeDraft)
                assertEquals(PlanExecutionCommandState.Idle, controller.state.value.command)
            }
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun sequenceOffersStartParametersWithoutActivityFieldsOrArbitraryEndTime() {
        val sequenceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val action = focusedSequence(activity())
            val controller = controller(sequenceScope, action)
            val zone = ZoneId.of("Asia/Yekaterinburg")
            val session =
                PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.PLAN, controller, deviceZone = { zone })
            compose.setContent {
                LifeTracingTheme {
                    PlanExecutionScreen(
                        PlanExecutionState(
                            PlanExecutionLoad.Content(PreparedPlanExecution(action, Duration.ZERO, true)),
                        ),
                        session,
                        {},
                        {},
                    )
                }
            }
            compose.onNodeWithTag("plan-execution-time-entry").assertDoesNotExist()
            compose
                .onNode(
                    hasText("Sequence") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
                ).assertExists()
            compose.onNode(hasText("Start") and hasClickAction()).assertIsEnabled()
            compose.onNode(hasText("Enter time") and hasClickAction()).assertDoesNotExist()
            compose.onNodeWithTag("plan-sequence-options").assertIsEnabled().performClick()
            compose.onNodeWithTag("launcher-options-start").assertExists()
            compose.onNodeWithText(zone.id, substring = true).assertExists()
            compose.onNodeWithTag("launcher-elapsed").assertExists().performTextReplacement("7")
            compose.onNodeWithTag("launcher-options-end").assertDoesNotExist()
            compose.onNodeWithTag("plan-execution-submit").assertDoesNotExist()
            compose.onNodeWithTag("launcher-options-save").assertIsEnabled()
            compose.onNodeWithTag("plan-sequence-cancel").performScrollTo().performClick()
            compose.onNodeWithTag("launcher-elapsed").assertDoesNotExist()
            compose.onNodeWithTag("plan-execution-submit").assertIsEnabled()
            controller.close()
        } finally {
            sequenceScope.cancel()
        }
    }

    @Test
    fun quickFieldsExposeNativeEditingMainValueSelectedCategoryAndMissingWithoutFocusWrites() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val fields = frozenFields()
            val snapshot = activity().copy(timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING, fields = fields)
            val action = focusedActivity(snapshot)
            val controller = controller(scope, action)
            val session = PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.PLAN, controller)
            session.prepareQuickDraft(snapshot)
            compose.setContent { LifeTracingTheme { PlanExecutionRoute(session, {}, {}, {}) } }
            keyboard.enter()
            val number = fields.first()
            val numberLabel = "Amount kg, Main Value"
            compose
                .onNode(hasText(numberLabel) and hasSetTextAction())
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .assert(
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Configured default, unchanged"),
                )
            compose.waitForIdle()
            assertTrue(session.quickDraft!!.changed.isEmpty())
            assertTrue(session.quickDraft!!.overrides(fields).isEmpty())
            set(numberLabel, "-1.25")
            assertEquals(NumberExecutionValue(number.id, -1250), session.quickDraft!!.values[number.id])
            set(numberLabel, "invalid")
            compose.onNode(hasText("Complete") and hasClickAction()).assertIsNotEnabled()
            compose
                .onNode(hasContentDescription("Clear $numberLabel") and hasClickAction())
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.onNode(hasContentDescription("Clear $numberLabel")).assertDoesNotExist()
            assertNull(session.quickDraft!!.values[number.id])
            compose
                .onNode(hasText(numberLabel) and hasSetTextAction())
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Missing"))
            set(numberLabel, "0")
            set("Note", "edited text")
            assertEquals(
                com.alexandr5476.lifetracing.domain
                    .TextExecutionValue(fields[1].id, "edited text"),
                session.quickDraft!!.values[fields[1].id],
            )
            keyboard.closeKeyboard(compose.onNode(hasText(numberLabel) and hasSetTextAction()))
            invoke("Effort: A")
            compose
                .onNode(
                    hasContentDescription("Effort: A") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                ).assertIsSelected()
            val category = fields.last()
            compose
                .onNode(
                    hasContentDescription("Effort: B") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                ).assertIsNotSelected()
                .performSemanticsAction(SemanticsActions.RequestFocus)
            assertEquals(
                CategoryExecutionValue(category.id, category.categoryOptions.first().id),
                session.quickDraft!!.values[category.id],
            )
            assertTrue(category.id !in session.quickDraft!!.changed)
            dismissCategoryMenu(compose.onNode(isPopup()))
            compose
                .onNode(
                    hasContentDescription("Effort: B") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                ).assertDoesNotExist()
            invoke("Effort: A")
            compose
                .onNode(
                    hasContentDescription("Effort: B") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                ).performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(
                CategoryExecutionValue(category.id, category.categoryOptions.last().id),
                session.quickDraft!!.values[category.id],
            )
            invoke("Effort: B")
            compose
                .onNode(hasContentDescription("Effort: Set missing") and hasClickAction())
                .performSemanticsAction(SemanticsActions.OnClick)
            invoke("Effort: Missing")
            compose
                .onNode(
                    hasContentDescription("Effort: Set missing") and
                        SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                ).assertIsSelected()
            compose
                .onNode(
                    hasContentDescription("Effort: B") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                ).assertIsNotSelected()
            compose.runOnIdle { session.prepareQuickDraft(snapshot) }
            assertEquals(3, session.quickDraft!!.overrides(fields).size)
            assertEquals(PlanExecutionCommandState.Idle, controller.state.value.command)
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun preflightKeepsCancellationVisibleAboveALongPlanComment() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val action =
                focusedActivity(activity().copy(shortComment = "Длинное описание запланированного дела. ".repeat(50)))
            val controller = controller(scope, action)
            val session = PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.DAILY, controller)
            val duration = Duration.ofSeconds(5)
            var cancelled = 0
            compose.setContent {
                LifeTracingTheme {
                    PlanExecutionScreen(
                        PlanExecutionState(
                            PlanExecutionLoad.Content(PreparedPlanExecution(action, duration, true)),
                            PlanExecutionCommandState.Preflight(7, duration, now, now.plus(duration)),
                        ),
                        session,
                        { cancelled++ },
                        {},
                    )
                }
            }
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            compose.onNodeWithText(context.getString(R.string.launcher_cancel)).assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(1, cancelled) }
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun countdownIsPassiveAtBeforeExactAndAfterZeroWithoutCommitClaim() {
        val deadline = now.plusSeconds(5)
        val preflight = PlanExecutionCommandState.Preflight(7, Duration.ofSeconds(5), now, deadline)
        val clock = mutableStateOf(now)
        compose.setContent { LifeTracingTheme { PreflightCountdown(preflight, clock.value) } }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose
            .onNodeWithContentDescription(
                context.getString(
                    R.string.launcher_countdown_remaining,
                    context.resources.spokenDuration(Duration.ofSeconds(5)),
                ),
            ).assertExists()
        for (instant in listOf(deadline, deadline.plusSeconds(2))) {
            compose.runOnIdle { clock.value = instant }
            compose
                .onNodeWithContentDescription(
                    context.getString(
                        R.string.launcher_countdown_remaining,
                        context.resources.spokenDuration(Duration.ZERO),
                    ),
                ).assertExists()
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).assertCountEquals(0)
            compose
                .onAllNodes(
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
                ).assertCountEquals(0)
            compose.onNodeWithText("Saved.").assertDoesNotExist()
        }
    }

    @Test
    fun materialCommandFeedbackRemainsDistinctAndCannotExposeSecondStart() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val action = focusedActivity(activity())
            val controller = controller(scope, action)
            val session = PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.DAILY, controller)
            val commit = LauncherCommit.Activity(ActivityExecutionId("saved"), true)
            val command = mutableStateOf<PlanExecutionCommandState>(PlanExecutionCommandState.Idle)
            compose.setContent {
                LifeTracingTheme {
                    PlanExecutionScreen(
                        PlanExecutionState(
                            PlanExecutionLoad.Content(PreparedPlanExecution(action, Duration.ZERO, true)),
                            command.value,
                        ),
                        session,
                        {},
                        {},
                    )
                }
            }
            val states =
                listOf(
                    PlanExecutionCommandState.Checking(1) to R.string.plan_execution_checking,
                    PlanExecutionCommandState.Committing(1) to R.string.plan_execution_committing,
                    PlanExecutionCommandState.Stale to R.string.plan_execution_stale,
                    PlanExecutionCommandState.Conflict("conflict") to R.string.launcher_switch_ended,
                    PlanExecutionCommandState.Rejected("rejected") to R.string.plan_execution_rejected,
                    PlanExecutionCommandState.ExpiredFinish to R.string.launcher_options_expired_finish,
                    PlanExecutionCommandState.Committed(commit) to R.string.plan_execution_committed,
                    PlanExecutionCommandState.CommittedCoordinationFailure(commit, "coordination") to
                        R.string.plan_execution_committed_coordination,
                )
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            for ((state, label) in states) {
                compose.runOnIdle { command.value = state }
                compose
                    .onNode(hasText(context.getString(label)))
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
                if (state is PlanExecutionCommandState.Conflict) {
                    compose.onNodeWithText("Retry").assertDoesNotExist()
                    compose.onNodeWithTag("live-switch-confirm").assertIsEnabled()
                } else {
                    compose.onNode(hasText("Start") and hasClickAction()).assertIsNotEnabled()
                    compose.onNode(hasText("Enter time") and hasClickAction()).assertIsNotEnabled()
                }
                if (state is PlanExecutionCommandState.Committed ||
                    state is PlanExecutionCommandState.CommittedCoordinationFailure
                ) {
                    compose.onNodeWithText("Retry").assertDoesNotExist()
                }
            }
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun loadingReadFailureRetryAndStaleReloadAreIndependentNativeActions() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val action = focusedActivity(activity())
            val controller = controller(scope, action)
            val session = PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.DAILY, controller)
            val state = mutableStateOf(PlanExecutionState())
            var reloads = 0
            var backs = 0
            compose.setContent {
                LifeTracingTheme {
                    PlanExecutionScreen(
                        state.value,
                        session,
                        { backs++ },
                        { reloads++ },
                    )
                }
            }
            compose.onNodeWithText("Loading the frozen plan…").assertExists()
            compose.runOnIdle { state.value = PlanExecutionState(PlanExecutionLoad.Failure("failure")) }
            for (unmerged in listOf(false, true)) {
                compose
                    .onAllNodes(
                        hasClickAction() and (hasText("Retry") or hasAnyDescendant(hasText("Retry"))),
                        useUnmergedTree = unmerged,
                    ).assertCountEquals(1)
            }
            invoke("Retry")
            compose.runOnIdle { state.value = PlanExecutionState(command = PlanExecutionCommandState.Stale) }
            compose.onNodeWithText("Loading the frozen plan…").assertDoesNotExist()
            invoke("Reload")
            assertEquals(1, reloads)
            assertEquals(0, backs)
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun frozenExactLegacyAndWeekContextsKeepSourceStateSeparateFromScheduling() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val base = focusedActivity(activity())
            val controller = controller(scope, base)
            val session = PlanExecutionRouteSession(base.identity, PlanExecutionOrigin.PLAN, controller)
            val action = mutableStateOf(base)
            compose.setContent {
                LifeTracingTheme {
                    PlanExecutionScreen(
                        PlanExecutionState(
                            PlanExecutionLoad.Content(PreparedPlanExecution(action.value, Duration.ZERO, true)),
                        ),
                        session,
                        {},
                        {},
                    )
                }
            }
            compose.runOnIdle {
                action.value =
                    base.copy(
                        identity = base.identity.copy(target = PlanTarget.ExactDay(now, null)),
                        sourceState = PlanSourceState.CHANGED,
                    )
            }
            val locale =
                InstrumentationRegistry
                    .getInstrumentation()
                    .targetContext.resources.configuration.locales[0]
            val local = now.atZone(java.time.ZoneId.systemDefault())
            val clock = datedClock(locale, seconds = local.second != 0).format(local)
            compose
                .onNodeWithText(
                    androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.getString(
                        R.string.plan_execution_exact,
                        clock,
                    ),
                ).assertExists()
            assertEquals(PlanTarget.ExactDay(now, null), action.value.identity.target)
            compose.onNode(hasText("Source changed")).assertExists()
            compose.onNode(hasText("Start") and hasClickAction()).assertIsEnabled()
            compose.runOnIdle {
                action.value =
                    base.copy(
                        identity = base.identity.copy(target = PlanTarget.Week(LocalDate.parse("2026-09-14"))),
                        sourceState = PlanSourceState.ARCHIVED,
                    )
            }
            compose.onNode(hasText(expectedDateLabel(R.string.plan_execution_week, "2026-09-14"))).assertExists()
            compose.onNode(hasText("Source archived")).assertExists()
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun englishRussianKeyboardAndNativeTargetsRemainReachableAtCombinedScaleExtremes() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val original = InstrumentationRegistry.getInstrumentation().targetContext
            val language = mutableStateOf("en")
            val appearance =
                mutableStateOf(
                    com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences(
                        interfaceScalePercent = 120,
                        textScalePercent = 130,
                    ),
                )
            val snapshot =
                activity().copy(
                    timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING,
                    fields = frozenFields(),
                )
            val action = focusedActivity(snapshot)
            val controller = controller(scope, action)
            val session =
                PlanExecutionRouteSession(
                    action.identity,
                    PlanExecutionOrigin.PLAN,
                    controller,
                    now = { now },
                    deviceZone = { ZoneOffset.UTC },
                )
            compose.setContent {
                val configuration =
                    android.content.res.Configuration(original.resources.configuration).apply {
                        setLocale(java.util.Locale.forLanguageTag(language.value))
                        fontScale = 2f
                    }
                val context = original.createConfigurationContext(configuration)
                val parent = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalContext provides context,
                    androidx.compose.ui.platform.LocalConfiguration provides configuration,
                    androidx.compose.ui.platform.LocalDensity provides
                        androidx.compose.ui.unit
                            .Density(parent.density, 2f),
                ) {
                    com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance(appearance.value) {
                        PlanExecutionRoute(session, {}, {}, {})
                    }
                }
            }
            keyboard.enter()
            for (locale in listOf("en", "ru")) {
                compose.runOnIdle { language.value = locale }
                val context =
                    original.createConfigurationContext(
                        android.content.res.Configuration(original.resources.configuration).apply {
                            setLocale(java.util.Locale.forLanguageTag(locale))
                        },
                    )

                fun actionNode(id: Int) =
                    compose.onNode(hasText(context.getString(id)) and hasClickAction()).revealInViewport()
                val complete =
                    actionNode(
                        R.string.plan_complete_action,
                    ).assertIsDisplayed().fetchSemanticsNode().touchBoundsInRoot
                val secondary =
                    actionNode(
                        R.string.plan_time_entry_action,
                    ).assertIsDisplayed().fetchSemanticsNode().touchBoundsInRoot
                // Coordinates are compared in content space by returning to the same scroll position.
                actionNode(R.string.plan_complete_action)
                val completeNow =
                    compose
                        .onNode(
                            hasText(context.getString(R.string.plan_complete_action)) and hasClickAction(),
                        ).fetchSemanticsNode()
                        .touchBoundsInRoot
                val secondaryNow =
                    compose
                        .onNode(
                            hasText(context.getString(R.string.plan_time_entry_action)) and hasClickAction(),
                        ).fetchSemanticsNode()
                        .touchBoundsInRoot
                assertTrue(!completeNow.overlaps(secondaryNow))
                assertTrue(complete.height > 0 && secondary.height > 0)
                keyboard.closeKeyboard(
                    compose.onNodeWithTag("plan-execution-heading"),
                )
                invoke(context.getString(R.string.field_value, "Effort", "A"))
                val missing =
                    compose
                        .onNode(
                            hasContentDescription(
                                context.getString(
                                    R.string.field_value,
                                    "Effort",
                                    context.getString(R.string.manual_history_set_missing),
                                ),
                            ) and
                                SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                        ).assertIsDisplayed()
                        .assertIsNotSelected()
                val menuBounds = missing.fetchSemanticsNode().touchBoundsInRoot
                val minimumTarget = 48 * original.resources.displayMetrics.density
                assertTrue(menuBounds.height >= minimumTarget - 1 && menuBounds.width >= minimumTarget - 1)
                dismissCategoryMenu(compose.onNode(isPopup()))
                assertTrue(session.quickDraft!!.changed.isEmpty())
                val timeEntry = actionNode(R.string.plan_time_entry_action)
                timeEntry.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                timeEntry.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
                compose
                    .onNode(hasText(context.getString(R.string.manual_history_completed)) and hasSetTextAction())
                    .revealInViewport()
                    .performSemanticsAction(SemanticsActions.RequestFocus)
                assertTrue(session.quickDraft!!.changed.isEmpty())
                actionNode(R.string.plan_time_entry_save).assertIsDisplayed().assertIsEnabled()
                keyboard.closeKeyboard(compose.onNodeWithTag("launcher-options-end"))
                androidx.test.espresso.Espresso
                    .pressBack()
                keyboard.awaitFocus(compose.onNodeWithTag("plan-execution-heading"))
            }
            compose.runOnIdle {
                appearance.value =
                    com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences(
                        interfaceScalePercent = 90,
                        textScalePercent = 90,
                    )
            }
            val context =
                original.createConfigurationContext(
                    android.content.res.Configuration(original.resources.configuration).apply {
                        setLocale(java.util.Locale.forLanguageTag("ru"))
                    },
                )
            val minimum = 48 * original.resources.displayMetrics.density
            for (id in listOf(R.string.plan_complete_action, R.string.plan_time_entry_action)) {
                val bounds =
                    compose
                        .onNode(hasText(context.getString(id)) and hasClickAction())
                        .revealInViewport()
                        .assertIsDisplayed()
                        .fetchSemanticsNode()
                        .touchBoundsInRoot
                assertTrue(bounds.height >= minimum - 1 && bounds.width >= minimum - 1)
            }
            keyboard.closeKeyboard(
                compose.onNodeWithTag("plan-execution-heading"),
            )
            invoke(context.getString(R.string.field_value, "Effort", "A"))
            val missingBounds =
                compose
                    .onNode(
                        hasContentDescription(
                            context.getString(
                                R.string.field_value,
                                "Effort",
                                context.getString(R.string.manual_history_set_missing),
                            ),
                        ) and
                            SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                    ).assertIsDisplayed()
                    .fetchSemanticsNode()
                    .touchBoundsInRoot
            val selectedBounds =
                compose
                    .onNode(
                        hasContentDescription(context.getString(R.string.field_value, "Effort", "A")) and
                            SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
                    ).assertIsDisplayed()
                    .assertIsSelected()
                    .fetchSemanticsNode()
                    .touchBoundsInRoot
            assertTrue(missingBounds.height >= minimum - 1 && selectedBounds.height >= minimum - 1)
            assertTrue(!missingBounds.overlaps(selectedBounds))
            dismissCategoryMenu(compose.onNode(isPopup()))
            assertTrue(session.quickDraft!!.changed.isEmpty())
            assertEquals(PlanExecutionCommandState.Idle, controller.state.value.command)
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun localizedTimedOffsetChoicesStayIndependentAtMaximumScaleAndZoneReviewRetainsText() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val original = InstrumentationRegistry.getInstrumentation().targetContext
            val language = mutableStateOf("en")
            var zone: java.time.ZoneId = java.time.ZoneId.of("America/New_York")
            val frozen = activity()
            val action = focusedActivity(frozen)
            val controller = controller(scope, action)
            val session =
                PlanExecutionRouteSession(
                    action.identity,
                    PlanExecutionOrigin.PLAN,
                    controller,
                    now = { Instant.parse("2026-11-01T12:00:00Z") },
                    deviceZone = { zone },
                )
            compose.setContent {
                val configuration =
                    android.content.res.Configuration(original.resources.configuration).apply {
                        setLocale(java.util.Locale.forLanguageTag(language.value))
                        fontScale = 2f
                    }
                val parent = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalContext provides
                        original.createConfigurationContext(configuration),
                    androidx.compose.ui.platform.LocalConfiguration provides configuration,
                    androidx.compose.ui.platform.LocalDensity provides
                        androidx.compose.ui.unit
                            .Density(parent.density, 2f),
                ) {
                    com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance(
                        com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences(
                            interfaceScalePercent = 120,
                            textScalePercent = 130,
                        ),
                    ) { PlanExecutionRoute(session, {}, {}, {}) }
                }
            }
            keyboard.enter()
            for (locale in listOf("en", "ru")) {
                compose.runOnIdle {
                    language.value = locale
                    zone = java.time.ZoneId.of("America/New_York")
                    session.openTimeEntry(frozen)
                    session.editStarted("2026-11-01T01:10")
                    session.editCompleted("2026-11-01T01:50")
                }
                val context =
                    original.createConfigurationContext(
                        android.content.res.Configuration(original.resources.configuration).apply {
                            setLocale(java.util.Locale.forLanguageTag(locale))
                        },
                    )

                fun choice(
                    start: Boolean,
                    second: Boolean,
                ): String =
                    context.getString(
                        R.string.offset_choice,
                        context.getString(
                            if (start) R.string.manual_history_started else R.string.manual_history_completed,
                        ),
                        context.getString(
                            if (second) {
                                R.string.manual_history_second_occurrence
                            } else {
                                R.string.manual_history_first_occurrence
                            },
                            if (second) "UTC-05:00" else "UTC-04:00",
                        ),
                    )
                val start = choice(true, false)
                val end = choice(false, true)
                val firstInput = compose.onNodeWithTag("launcher-options-start")
                keyboard.awaitFocus(firstInput)
                keyboard.closeKeyboard(firstInput)

                fun focusChoice(node: SemanticsNodeInteraction): SemanticsNodeInteraction {
                    // Keep focus and scroll on the same choice after selection changes its size.
                    node.performSemanticsAction(SemanticsActions.RequestFocus)
                    keyboard.awaitFocus(node)
                    return node.revealInViewport().assertIsDisplayed()
                }

                for (label in listOf(start, end)) {
                    val node = compose.onNode(hasContentDescription(label) and hasClickAction())
                    focusChoice(node).assertIsNotSelected()
                }
                assertNull(session.timeDraft?.startedOffset)
                assertNull(session.timeDraft?.completedOffset)
                for (label in listOf(start, end)) {
                    compose
                        .onNode(hasContentDescription(label) and hasClickAction())
                        .revealInViewport()
                        .performSemanticsAction(SemanticsActions.OnClick)
                }
                for (label in listOf(start, end)) {
                    val node = compose.onNode(hasContentDescription(label) and hasClickAction())
                    focusChoice(node).assertIsSelected()
                }
                compose.runOnIdle {
                    zone = ZoneOffset.UTC
                    session.submitTimeEntry(frozen)
                }
                compose
                    .onNode(
                        hasText(context.getString(R.string.launcher_options_zone_changed)),
                    ).revealInViewport()
                    .assertIsDisplayed()
                invoke(context.getString(R.string.plan_time_entry_review_zone))
                assertEquals("2026-11-01T01:10", session.timeDraft?.startedText)
                assertEquals("2026-11-01T01:50", session.timeDraft?.completedText)
                assertNull(session.timeDraft?.startedOffset)
                assertNull(session.timeDraft?.completedOffset)
                assertEquals(ZoneOffset.UTC, session.timeDraft?.zoneId)
                androidx.test.espresso.Espresso
                    .pressBack()
            }
            assertEquals(PlanExecutionCommandState.Idle, controller.state.value.command)
            controller.close()
        } finally {
            scope.cancel()
        }
    }

    private fun dismissCategoryMenu(target: SemanticsNodeInteraction) {
        keyboard.sendKey(target, android.view.KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { compose.onAllNodes(isPopup()).fetchSemanticsNodes().isEmpty() }
        compose.onNode(isPopup()).assertDoesNotExist()
    }

    private fun set(
        label: String,
        text: String,
    ) {
        compose
            .onNode(
                hasText(label) and hasSetTextAction(),
            ).revealInViewport()
            .performSemanticsAction(SemanticsActions.SetText) {
                it(AnnotatedString(text))
            }
    }

    private fun invoke(label: String) {
        compose
            .onNode(
                hasText(label) and hasClickAction(),
            ).revealInViewport()
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun frozenFields(): List<ActivitySnapshotField> {
        val a = ActivitySnapshotCategoryOption(ActivitySnapshotCategoryOptionId("a"), null, 0, "A")
        val b = ActivitySnapshotCategoryOption(ActivitySnapshotCategoryOptionId("b"), null, 1, "B")
        return listOf(
            ActivitySnapshotField(
                ActivitySnapshotFieldId("number"),
                null,
                2,
                "Amount",
                type = CustomFieldType.NUMBER,
                unit = "kg",
                displayPrecision = 2,
                defaultNumberScaled = 1234,
                isMainValue = true,
            ),
            ActivitySnapshotField(
                ActivitySnapshotFieldId("text"),
                null,
                0,
                "Note",
                type = CustomFieldType.TEXT,
                defaultText = "original",
            ),
            ActivitySnapshotField(
                ActivitySnapshotFieldId("category"),
                null,
                1,
                "Effort",
                type = CustomFieldType.CATEGORY,
                defaultCategoryOptionId = a.id,
                categoryOptions = listOf(a, b),
            ),
        )
    }

    private fun controller(
        scope: CoroutineScope,
        action: FocusedPlanAction,
    ) = PlanExecutionController(
        scope,
        action.identity,
        { action },
        { false },
        { error("No command is submitted in this presentation test") },
        {},
        WallClock { now },
        { ZoneOffset.UTC },
        object : PreflightScheduler {
            override fun schedule(
                duration: Duration,
                onBoundary: () -> Unit,
            ) = PreflightHandle {}
        },
    )

    private fun activity() =
        ActivityConfigSnapshot(
            ActivitySnapshotId("activity-snapshot"),
            "Activity",
            null,
            TimeTrackingMode.STOPWATCH,
            null,
            null,
            null,
            null,
            false,
            now,
        )

    private fun focusedActivity(snapshot: ActivityConfigSnapshot) =
        FocusedPlanAction(
            identity(PlanTrackableKind.ACTIVITY, snapshot.id, null),
            PlanSourceState.UNAVAILABLE,
            false,
            FocusedPlanAction.Snapshot.Activity(snapshot),
        )

    private fun focusedSequence(activity: ActivityConfigSnapshot): FocusedPlanAction {
        val snapshot =
            SequenceConfigSnapshot(
                SequenceSnapshotId("sequence-snapshot"),
                "Sequence",
                null,
                null,
                null,
                null,
                now,
                SequenceSnapshotSettings(
                    autoAdvance = false,
                    sequenceStartCountdown = Duration.ZERO,
                    beforeEachStepCountdown = Duration.ZERO,
                    transitionSound = false,
                    transitionVibration = false,
                    keepScreenAwake = false,
                    confirmJump = false,
                    confirmEarlyEnd = false,
                    noLiveTimeAccounting = NoLiveTimeAccounting.ACTIVE,
                ),
                nodes =
                    listOf(
                        SequenceSnapshotActivityStep(
                            SequenceSnapshotNodeId("step"),
                            0,
                            activity.id,
                            SequenceStepOverrides(),
                        ),
                    ),
            )
        return FocusedPlanAction(
            identity(PlanTrackableKind.SEQUENCE, null, snapshot.id),
            PlanSourceState.UNAVAILABLE,
            false,
            FocusedPlanAction.Snapshot.Sequence(snapshot, mapOf(activity.id to activity)),
        )
    }

    private fun identity(
        kind: PlanTrackableKind,
        activity: ActivitySnapshotId?,
        sequence: SequenceSnapshotId?,
    ) = PlanActionIdentity(
        PlanEntryId("plan"),
        kind,
        activity,
        sequence,
        PlanTarget.FloatingDay(LocalDate.parse("2026-09-15")),
        PlanEntryStatus.PLANNED,
        null,
        now,
    )

    private companion object {
        val now: Instant = Instant.parse("2026-09-15T10:00:00Z")
    }
}
