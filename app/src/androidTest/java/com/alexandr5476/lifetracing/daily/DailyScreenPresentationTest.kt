@file:Suppress(
    "LargeClass",
    "LongMethod",
    "LongParameterList",
    "MagicNumber",
    "MaxLineLength",
    "TooManyFunctions",
)

package com.alexandr5476.lifetracing.daily

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.controlLabels
import com.alexandr5476.lifetracing.currentAccessibilityNodes
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSession
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.ActiveSessionValidator
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecutionFactory
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionTransitions
import com.alexandr5476.lifetracing.domain.ActivityExecutionValidator
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.DailyActiveSequenceState
import com.alexandr5476.lifetracing.domain.DailyPlan
import com.alexandr5476.lifetracing.domain.DailyPlanSnapshot
import com.alexandr5476.lifetracing.domain.DailyRead
import com.alexandr5476.lifetracing.domain.DailySequenceOccurrence
import com.alexandr5476.lifetracing.domain.LiveActivityTimingEdit
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.NoLiveTimeAccounting
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntry
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanSourceState
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.RecordedTime
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceMaterializer
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceConfigSnapshot
import com.alexandr5476.lifetracing.domain.SequenceExecutionFactory
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionValidator
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceRuntimeEngine
import com.alexandr5476.lifetracing.domain.SequenceRuntimeState
import com.alexandr5476.lifetracing.domain.SequenceSnapshotActivityStep
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotSettings
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.domain.WallMonotonicAnchor
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.live.timelineSecondaryColor
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.PrimaryWorkflowAppearance
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance
import com.alexandr5476.lifetracing.ui.assertTextFullyVisible
import com.alexandr5476.lifetracing.ui.components.PrimaryTab
import com.alexandr5476.lifetracing.ui.components.PrimaryTabs
import com.alexandr5476.lifetracing.ui.durationLabel
import com.alexandr5476.lifetracing.ui.renderedTextLayout
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import com.alexandr5476.lifetracing.ui.theme.toAccentPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.TimeZone

class DailyScreenPresentationTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val keyboard = KeyboardInputFixture(composeTestRule)

    @Test
    fun tappingChangeActivityPassesTheCurrentExecutionWithoutFinishing() {
        val runtime = activity("Read a book", TimeTrackingMode.STOPWATCH)
        val commands = mutableListOf<DailyAction>()
        var replacement: com.alexandr5476.lifetracing.domain.ActiveActivityRuntime? = null
        composeTestRule.setContent {
            LifeTracingTheme {
                DailyScreen(daily(DailyActive.Activity(runtime), null), commands::add, onReplace = {
                    replacement =
                        it
                })
            }
        }
        composeTestRule.onNodeWithText("Read a book").revealInViewport().performClick()
        composeTestRule
            .onNodeWithText(
                composeTestRule.activity.getString(R.string.live_replace),
            ).revealInViewport()
            .performClick()
        composeTestRule.runOnIdle {
            assertEquals(runtime, replacement)
            assertTrue(commands.isEmpty())
        }
    }

    @Test
    fun pastDayOpensTheTappedRecordAndContainsOnlyDailyHistory() {
        val day = LocalDate.parse("2026-08-20")
        val record =
            CompletedActivityHistoryRoot(
                ActivityExecutionId("record"),
                ActivitySnapshotId("snap"),
                day,
                at.plusSeconds(120),
                at,
                Duration.ofMinutes(2),
                null,
                "Walk",
                "Evening",
                TimeTrackingMode.STOPWATCH,
                null,
                ZoneOffset.UTC,
                0,
            )
        var opened: ActivityExecutionId? = null
        composeTestRule.setContent {
            LifeTracingTheme {
                DailyScreen(
                    state(DailyDateRelation.PAST, DailyRead(emptyList(), emptyList(), listOf(record), null), day),
                    {},
                    onOpenCompletedActivity = { opened = it },
                )
            }
        }
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.daily_planned)).assertDoesNotExist()
        composeTestRule
            .onNodeWithText(
                composeTestRule.activity.getString(R.string.daily_start_activity),
            ).assertDoesNotExist()
        composeTestRule.onNodeWithText("Walk").performClick()
        composeTestRule.runOnIdle { assertEquals(record.executionId, opened) }
    }

    @Test
    fun refreshingAnActiveNameKeepsTheOpenDraftAndCurrentValue() {
        val before = activity("Walk", TimeTrackingMode.STOPWATCH)
        val field =
            ActivitySnapshotField(ActivitySnapshotFieldId("where"), null, 0, "Place", type = CustomFieldType.TEXT)
        val original =
            before.copy(
                snapshot =
                    before.snapshot.copy(
                        sourceTemplateId = ActivityTemplateId("source"),
                        sourceRevision = 1,
                        statisticsSeriesId = StatisticsSeriesId("series"),
                        fields = listOf(field),
                    ),
            )
        val running = mutableStateOf(original)
        var writes = 0
        composeTestRule.setContent {
            LifeTracingTheme {
                DailyScreen(daily(DailyActive.Activity(running.value), null), {}, onSaveLive = {
                    target,
                    comment,
                    values,
                    _,
                    ->
                    writes++
                    assertEquals(original.execution, target.execution)
                    assertEquals("Bridge", comment)
                    assertEquals(listOf(TextExecutionValue(field.id, "Park")), values)
                })
            }
        }
        composeTestRule.onNodeWithText("Walk").revealInViewport().performClick()
        composeTestRule.onNodeWithText(string(R.string.live_comment)).performTextReplacement("Bridge")
        composeTestRule.onNodeWithText("Place").revealInViewport().performTextReplacement("Park")
        composeTestRule.runOnIdle {
            running.value =
                original.copy(snapshot = original.snapshot.copy(name = "Morning walk"))
        }
        val dialog = hasAnyAncestor(isDialog())
        composeTestRule.onNode(hasText("Morning walk") and dialog).assertExists()
        composeTestRule.onNode(hasText("Bridge") and dialog).assertExists()
        composeTestRule.onNode(hasText("Park") and dialog).assertExists()
        composeTestRule.onNodeWithText(string(R.string.activity_editor_done)).performClick()
        composeTestRule.runOnIdle { assertEquals(1, writes) }
    }

    @Test
    fun switchingWhileEditingMakesDraftReadOnlyAndRejectsTheHeldSave() {
        val running = mutableStateOf(activity("Walk", TimeTrackingMode.STOPWATCH))
        var writes = 0
        composeTestRule.setContent {
            LifeTracingTheme {
                DailyScreen(daily(DailyActive.Activity(running.value), null), {}, onSaveLive = {
                    _,
                    _,
                    _,
                    _,
                    ->
                    writes++
                })
            }
        }
        composeTestRule.onNodeWithText("Walk").revealInViewport().performClick()
        composeTestRule.onNodeWithText(string(R.string.live_comment)).performTextReplacement("Unsubmitted")
        val done = composeTestRule.onNodeWithText(string(R.string.activity_editor_done))
        val held = requireNotNull(done.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        composeTestRule.runOnIdle { running.value = activity("Other", TimeTrackingMode.STOPWATCH) }
        done.assertIsNotEnabled()
        composeTestRule.onNodeWithText("Unsubmitted").assertExists()
        composeTestRule.runOnIdle { held() }
        composeTestRule.onNodeWithText(string(android.R.string.cancel)).performClick()
        composeTestRule.onNodeWithText("Other").revealInViewport().assertIsDisplayed()
        composeTestRule.runOnIdle { assertEquals(0, writes) }
    }

    @Test
    fun pausedCardSubmitsRevisedStartAndBothPauseNotesWithoutResuming() {
        val original = activity("Walk", TimeTrackingMode.STOPWATCH, pausedAtSeconds = 4)
        val resumed = ActivityExecutionTransitions.resume(original.execution, instant(9))
        val second = ActivityExecutionPauseId("second")
        val paused = ActivityExecutionTransitions.pause(resumed, second, instant(15))
        val active = DailyActive.Activity(original.copy(execution = paused))
        var submitted: LiveActivityTimingEdit? = null
        composeTestRule.setContent {
            LifeTracingTheme {
                DailyScreen(daily(active, null), { error("No command expected") }, onSaveLive = {
                    runtime,
                    _,
                    _,
                    edit,
                    ->
                    assertEquals(paused, runtime.execution)
                    submitted = edit
                })
            }
        }
        // The full card also contains independent Resume and Finish actions.
        composeTestRule.onNodeWithText("Walk", useUnmergedTree = true).revealInViewport().performClick()
        composeTestRule
            .onNodeWithTag("live-start")
            .revealInViewport()
            .performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(it(AnnotatedString("2026-08-20 09:59:15")))
            }
        listOf("Tea", "Train").forEachIndexed { index, note ->
            composeTestRule
                .onNodeWithText(string(R.string.pause_comment_label, index + 1))
                .revealInViewport()
                .performTextReplacement(note)
        }
        composeTestRule.onNodeWithText(string(R.string.activity_editor_done)).performClick()
        composeTestRule.runOnIdle {
            val edit = requireNotNull(submitted)
            assertEquals(instant(-45), edit.startedAt)
            assertEquals(mapOf(paused.pauses.first().id to "Tea", second to "Train"), edit.pauseComments)
        }
    }

    @Test
    fun tappingRunningCardSavesCommentWithoutPausingOrFinishing() {
        val runtime = activity("Read a book", TimeTrackingMode.STOPWATCH)
        var saved: String? = null
        val commands = mutableListOf<DailyAction>()
        composeTestRule.setContent {
            LifeTracingTheme {
                DailyScreen(daily(DailyActive.Activity(runtime), null), commands::add, onSaveLive = {
                    item,
                    comment,
                    _,
                    _,
                    ->
                    assertEquals(runtime.execution.id, item.execution.id)
                    saved = comment
                })
            }
        }
        composeTestRule.onNodeWithText("Read a book").revealInViewport().performClick()
        val label = composeTestRule.activity.getString(R.string.live_comment)
        composeTestRule.onNodeWithText(label).performTextReplacement("Page 42")
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.activity_editor_done)).performClick()
        composeTestRule.runOnIdle {
            assertEquals("Page 42", saved)
            assertTrue(commands.isEmpty())
        }
    }

    @Test
    fun completedGroupStartsCollapsedAndTappingItsNameTogglesBothChildren() {
        val group =
            com.alexandr5476.lifetracing.domain
                .CompletedActivityGroup("g", "Commute", at, instant(600), 2)
        val records = listOf("Train", "Walk").map { completedActivity(it, Duration.ofMinutes(2)).copy(group = group) }
        screen(state(DailyDateRelation.PAST, DailyRead(emptyList(), emptyList(), records, null)))
        composeTestRule.onNodeWithText("Train").assertDoesNotExist()
        composeTestRule.onNodeWithText("Commute").performClick()
        composeTestRule.onNodeWithText("Train").assertExists()
        composeTestRule.onNodeWithText("Walk").assertExists()
        composeTestRule.onNodeWithText("Commute").performClick()
        composeTestRule.onNodeWithText("Walk").assertDoesNotExist()
    }

    @Test
    fun sameDayRefreshKeepsTheExpandedGroupAndItsParticipantInView() {
        val group =
            com.alexandr5476.lifetracing.domain
                .CompletedActivityGroup("g", "Commute", at, instant(600), 2)
        val earlier =
            listOf("Train", "Walk").mapIndexed { index, title ->
                val start = if (index == 0) 480L else 0L
                completedActivity(title, Duration.ofMinutes(2)).copy(
                    startedAt = instant(start),
                    completedAt = instant(start + 120),
                    group = group,
                )
            }
        val recent =
            List(30) { index ->
                val end = 3_000 - index * 60L
                completedActivity("Stop $index", Duration.ofMinutes(1)).copy(
                    startedAt = instant(end - 60),
                    completedAt = instant(end),
                )
            }
        val content = state(DailyDateRelation.PAST, DailyRead(emptyList(), emptyList(), recent + earlier, null))
        val day = mutableStateOf(content)
        composeTestRule.setContent { LifeTracingTheme { DailyScreen(day.value, {}) } }
        composeTestRule.onNodeWithText("Commute").revealInViewport().performClick()
        composeTestRule.onNodeWithText("Walk").revealInViewport().assertIsDisplayed()
        composeTestRule.runOnIdle { day.value = content.copy(load = DailyLoadState.Loading) }
        composeTestRule.onNodeWithText("Walk").assertDoesNotExist()
        composeTestRule.runOnIdle { day.value = content }
        composeTestRule.onNodeWithText("Walk").assertIsDisplayed()
    }

    @Test
    fun nestedHistoryGroupsExpandOneLevelAtATime() {
        val outer =
            com.alexandr5476.lifetracing.domain
                .CompletedActivityGroup("outer", "Trip", at, instant(600), 3)
        val inner =
            com.alexandr5476.lifetracing.domain
                .CompletedActivityGroup("inner", "Station", at, instant(400), 2)
        val records =
            listOf("Train", "Platform", "Walk").mapIndexed { index, title ->
                completedActivity(title, Duration.ofMinutes(2)).copy(
                    group = outer,
                    nestedGroups = if (index < 2) listOf(inner) else emptyList(),
                )
            }
        screen(state(DailyDateRelation.PAST, DailyRead(emptyList(), emptyList(), records, null)))
        composeTestRule.onNodeWithText("Station").assertDoesNotExist()
        composeTestRule.onNodeWithText("Trip").performClick()
        composeTestRule.onNodeWithText("Walk").assertExists()
        composeTestRule.onNodeWithText("Train").assertDoesNotExist()
        composeTestRule.onNodeWithText("Station").performClick()
        composeTestRule.onNodeWithText("Train").assertExists()
        composeTestRule.onNodeWithText("Platform").assertExists()
        composeTestRule.onNodeWithText("Trip").performClick()
        composeTestRule.onNodeWithText("Station").assertDoesNotExist()
        composeTestRule.onNodeWithText("Train").assertDoesNotExist()
    }

    @Test
    fun ordinaryPlanTimeOmitsOffsetAndOnlyPendingRowsAreDisplayed() {
        val pending =
            plan(
                "Pending",
                target = PlanTarget.ExactDay(Instant.parse("2026-04-15T10:00:00Z"), ZoneOffset.UTC),
                exactTime = LocalTime.NOON,
            ).copy(exactUtcOffset = ZoneOffset.ofHours(2))
        val active = plan("Already started").copy(engaged = true)
        screen(state(DailyDateRelation.TODAY, DailyRead(listOf(pending, active), emptyList(), emptyList(), null)))
        composeTestRule.onNodeWithText("Pending").assertExists()
        composeTestRule.onNodeWithText("Already started").assertDoesNotExist()
        composeTestRule.onNodeWithText("UTC", substring = true).assertDoesNotExist()
    }

    @Test
    fun repeated_hour_labels_use_canonical_occurrence_offsets() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.parse("2026-10-25")
        val entries =
            listOf("2026-10-25T00:30:00Z", "2026-10-25T01:30:00Z").mapIndexed { index, text ->
                val instant = Instant.parse(text)
                val occurrence = instant.atZone(zone)
                plan(
                    "Overlap $index",
                    target = PlanTarget.ExactDay(instant, ZoneOffset.UTC),
                    exactTime = occurrence.toLocalTime(),
                ).copy(
                    effectiveLocalDate = occurrence.toLocalDate(),
                    exactUtcOffset = occurrence.offset,
                )
            }
        screen(state(DailyDateRelation.TODAY, DailyRead(entries, emptyList(), emptyList(), null), selectedDate = date))
        val clock =
            LocalTime
                .of(
                    2,
                    30,
                ).format(DateTimeFormatter.ofPattern("HH:mm", effectiveLocale()))
        for (offset in listOf("+02:00", "+01:00")) {
            val attributed = string(R.string.calendar_time_with_offset, clock, offset)
            composeTestRule.onNodeWithText(string(R.string.plan_exact_at, attributed)).assertExists()
        }
    }

    @Test
    fun header_empty_idle_failure_and_temporal_order_are_explicit() {
        val actions = mutableListOf<DailyAction>()
        val selected = LocalDate.parse("2026-08-19")
        val harness = screen(presentation(selected, DailyDateRelation.PAST, DailyLoadState.Loading), actions)
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_date_past, localizedDate(selected)),
            ).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_loading)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_previous_day)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_next_day)).assertIsDisplayed()

        harness.state.value =
            presentation(
                LocalDate.parse("2026-08-20"),
                DailyDateRelation.TODAY,
                DailyLoadState.Empty(emptyDaily),
            )
        composeTestRule.onNodeWithText(string(R.string.day_empty)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.day_add_record)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_no_plans)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.daily_no_completed)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.daily_active)).assertDoesNotExist()

        val planned = plan("Today idle plan", target = PlanTarget.FloatingDay(LocalDate.parse("2026-08-20")))
        val completed = completedActivity("Today completed fact", Duration.ofMinutes(5))
        val active = activity("Today active", TimeTrackingMode.STOPWATCH)
        harness.state.value =
            DailyPresentationState(
                LocalDate.parse("2026-08-20"),
                DailyDateRelation.TODAY,
                DailyLoadState.Content(
                    DailyRead(listOf(planned), emptyList(), listOf(completed), DailyActive.Activity(active)),
                ),
                runtimeDisplayBaseline = baseline(active, 1),
            )
        assertSectionAbove(active.snapshot.name, string(R.string.daily_planned))
        assertSectionAbove(string(R.string.daily_planned), string(R.string.daily_completed))

        harness.state.value =
            state(DailyDateRelation.TODAY, DailyRead(listOf(planned), emptyList(), listOf(completed), null))
        assertSectionAbove(string(R.string.daily_planned), string(R.string.daily_completed))
        composeTestRule.onNodeWithText(string(R.string.daily_active)).assertDoesNotExist()

        val failedDate = LocalDate.parse("2026-08-21")
        harness.state.value =
            presentation(failedDate, DailyDateRelation.FUTURE, DailyLoadState.Failure("offline"))
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_date_future, localizedDate(failedDate)),
            ).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_retry)).performClick()
        assertEquals(listOf(DailyAction.Retry), actions)

        harness.state.value =
            state(DailyDateRelation.PAST, DailyRead(listOf(planned), emptyList(), listOf(completed), null))
        composeTestRule.onNodeWithText(completed.title).assertExists()
        composeTestRule.onNodeWithText(planned.snapshot.title).assertDoesNotExist()
        harness.state.value =
            state(DailyDateRelation.FUTURE, DailyRead(listOf(planned), emptyList(), listOf(completed), null))
        composeTestRule.onNodeWithText(planned.snapshot.title).assertExists()
        composeTestRule.onNodeWithText(completed.title).assertDoesNotExist()
        harness.state.value =
            state(DailyDateRelation.FUTURE, DailyRead(listOf(planned), emptyList(), emptyList(), null))
        composeTestRule.onNodeWithText("Today completed fact").assertDoesNotExist()

        actions.clear()
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_previous_day)).performClick()
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_next_day)).performClick()
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_return_today)).performClick()
        assertEquals(listOf(DailyAction.PreviousDay, DailyAction.NextDay, DailyAction.Today), actions)
    }

    @Test
    fun dayActionsCarryTheSelectedDateAndCalendarConfirmationDispatchesIt() {
        val dates = mutableListOf<LocalDate>()
        val planned = mutableListOf<LocalDate>()
        val actions = mutableListOf<DailyAction>()
        val past = LocalDate.of(2025, 3, 4)
        val future = past.plusYears(3)
        val state = mutableStateOf(presentation(past, DailyDateRelation.PAST, DailyLoadState.Empty(emptyDaily)))
        composeTestRule.setContent {
            LifeTracingTheme {
                DailyScreen(state.value, actions::add, onAddRecord = dates::add, onSchedule = planned::add)
            }
        }
        composeTestRule.onNodeWithText(string(R.string.day_add_record)).performClick()
        assertEquals(listOf(past), dates)
        val header = composeTestRule.onNodeWithContentDescription(string(R.string.daily_date_past, localizedDate(past)))
        header.performClick()
        composeTestRule.onNode(hasText(localizedDate(past.withDayOfMonth(21))) and hasClickAction()).performClick()
        composeTestRule.onNodeWithText(string(R.string.activity_editor_done)).performClick()
        assertEquals(listOf(DailyAction.SelectDate(past.withDayOfMonth(21))), actions)
        composeTestRule.runOnIdle {
            state.value = presentation(future, DailyDateRelation.FUTURE, DailyLoadState.Empty(emptyDaily))
        }
        composeTestRule.onNodeWithText(string(R.string.day_add_record)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.plan_add)).performClick()
        assertEquals(listOf(future), planned)
    }

    @Test
    fun dailyShellExposesStatisticsActionInAdaptiveActionLayout() {
        val selected = mutableStateOf(PrimaryTab.DAY)
        val width = mutableStateOf(320.dp)
        val locale = Locale.forLanguageTag("ru")
        composeTestRule.setContent {
            val config =
                android.content.res
                    .Configuration(LocalConfiguration.current)
                    .apply { setLocale(locale) }
            CompositionLocalProvider(
                LocalConfiguration provides config,
                LocalContext provides composeTestRule.activity.createConfigurationContext(config),
                LocalDensity provides Density(LocalDensity.current.density, 2f),
            ) {
                LifeTracingTheme {
                    Box(Modifier.width(width.value)) {
                        PrimaryTabs(selected.value) { selected.value = it }
                    }
                }
            }
        }
        val bar = composeTestRule.onNodeWithTag("daily-shell-actions").assertIsDisplayed()
        for (window in listOf(320.dp, 360.dp)) {
            composeTestRule.runOnIdle {
                width.value = window
                selected.value = PrimaryTab.DAY
            }
            val singleLine = bar.getUnclippedBoundsInRoot().let { it.bottom - it.top }
            for (tab in listOf(PrimaryTab.STATISTICS, PrimaryTab.LIBRARY, PrimaryTab.SETTINGS)) {
                val name = localizedString(locale, tab.label)
                val action = composeTestRule.onNodeWithTag("primary-tab-" + tab.name.lowercase(Locale.ROOT))
                action.assertIsDisplayed().performClick()
                action.assertIsSelected().assert(hasContentDescription(name))
                assertEquals(tab, selected.value)
                val height = bar.getUnclippedBoundsInRoot().let { it.bottom - it.top }
                assertTrue("$name wraps at $window ($height vs $singleLine)", height <= singleLine + 1.dp)
                for (item in PrimaryTab.entries) {
                    val bounds =
                        composeTestRule
                            .onNodeWithTag("primary-tab-" + item.name.lowercase(Locale.ROOT))
                            .getUnclippedBoundsInRoot()
                    assertTrue(
                        "$item too narrow at $window",
                        bounds.right - bounds.left >= 48.dp && bounds.bottom - bounds.top >= 48.dp,
                    )
                }
            }
        }
    }

    @Test
    fun plans_keep_original_context_lifecycle_source_and_absent_comment_semantics() {
        val overdueDay = plan("Past day plan", overdue = true)
        val overdueWeek =
            plan(
                "Past week plan",
                target = PlanTarget.Week(LocalDate.parse("2026-08-17")),
                overdue = true,
            )
        val exact =
            plan(
                "Exact plan",
                target = PlanTarget.ExactDay(at, ZoneOffset.UTC),
                exactTime = LocalTime.of(10, 30),
                sourceState = PlanSourceState.CHANGED,
            )
        val harness =
            screen(
                state(
                    DailyDateRelation.TODAY,
                    DailyRead(listOf(overdueDay, exact), listOf(overdueWeek), emptyList(), null),
                    selectedDate = LocalDate.parse("2026-08-19"),
                ),
            )

        composeTestRule.onNodeWithText("Past day plan").fetchSemanticsNode()
        composeTestRule.onNodeWithText(string(R.string.plan_anytime)).fetchSemanticsNode()
        composeTestRule
            .onNodeWithText(string(R.string.daily_week_of, weekDate(LocalDate.parse("2026-08-17"), effectiveLocale())))
            .fetchSemanticsNode()
        composeTestRule
            .onNodeWithText(string(R.string.plan_exact_at, localizedTime(LocalTime.of(10, 30))))
            .fetchSemanticsNode()
        composeTestRule.onNodeWithText(exact.snapshot.title).assertExists()
        composeTestRule.onNodeWithText("No comment").assertDoesNotExist()
        listOf(overdueDay, overdueWeek, exact).forEach {
            composeTestRule
                .onNodeWithTag(
                    "daily-plan-action-" + it.plan.id.value,
                ).assertExists()
        }

        harness.state.value =
            state(
                DailyDateRelation.TODAY,
                DailyRead(listOf(plan("Only today's canonical plan")), emptyList(), emptyList(), null),
            )
        composeTestRule.onNodeWithText("Past day plan").assertDoesNotExist()
        composeTestRule.onNodeWithText("Past week plan").assertDoesNotExist()

        harness.state.value =
            state(
                DailyDateRelation.TODAY,
                DailyRead(listOf(plan("Engaged plan", engaged = true)), emptyList(), emptyList(), null),
            )
        composeTestRule.onNodeWithText("Engaged plan").assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.day_empty)).assertExists()
        composeTestRule.onNodeWithText(string(R.string.plan_fulfilled)).assertDoesNotExist()

        harness.state.value =
            state(
                DailyDateRelation.PAST,
                DailyRead(
                    listOf(plan("Fulfilled plan", status = PlanEntryStatus.FULFILLED)),
                    emptyList(),
                    emptyList(),
                    null,
                ),
            )
        composeTestRule.onNodeWithText("Fulfilled plan").assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.plan_engaged)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.plan_overdue)).assertDoesNotExist()
        composeTestRule.onNodeWithText("Start").assertDoesNotExist()
    }

    @Test
    fun dayExactAndWeekRowsExposeFrozenModeActionsAndExactClickedIdentity() {
        val day = plan("No-live day", overdue = true, mode = TimeTrackingMode.NO_LIVE_TRACKING)
        val exact =
            plan(
                "Timed exact",
                target = PlanTarget.ExactDay(at, ZoneOffset.UTC),
                exactTime = LocalTime.of(10, 30),
                sourceState = PlanSourceState.ARCHIVED,
            )
        val week = sequencePlan("Sequence week", LocalDate.parse("2026-08-17"))
        val engaged = plan("Engaged", engaged = true)
        val fulfilled = plan("Frozen fulfilled Plan", status = PlanEntryStatus.FULFILLED)
        val clicked = mutableListOf<PlanActionIdentity>()
        screen(
            state(
                DailyDateRelation.TODAY,
                DailyRead(
                    listOf(day, exact, engaged, fulfilled),
                    listOf(week),
                    emptyList(),
                    DailyActive.Activity(activity("Unrelated live", TimeTrackingMode.STOPWATCH)),
                ),
            ),
            planExecutions = clicked,
        )

        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.plan_execution_action, day.snapshot.title, string(R.string.plan_complete_action)),
                substring = true,
            ).revealInViewport()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.plan_execution_action, week.snapshot.title, string(R.string.plan_start_action)),
                substring = true,
            ).revealInViewport()
            .performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf(day.plan.actionIdentity(), week.plan.actionIdentity()), clicked)
    }

    @Test
    fun completedOverlapClocksStayOriginalAndLocalizedAfterDeviceZoneChange() {
        val previousZone = TimeZone.getDefault()
        val locale = mutableStateOf(Locale.US)
        val generation = mutableStateOf(0)
        val zone = ZoneId.of("Europe/Berlin")
        val first = Instant.parse("2026-10-25T00:30:00Z")
        val second = Instant.parse("2026-10-25T01:30:00Z")
        val date = LocalDate.parse("2026-10-25")
        val timed =
            completedActivity("Crossing timed", Duration.ofHours(1)).copy(
                primaryLocalDate = date,
                startedAt = first,
                completedAt = second,
                originalZoneId = zone,
                originalUtcOffsetMinutes = 120,
            )
        val noLive =
            completedActivity("Second completion", null, TimeTrackingMode.NO_LIVE_TRACKING).copy(
                primaryLocalDate = date,
                completedAt = second,
                originalZoneId = zone,
                originalUtcOffsetMinutes = 60,
            )
        val sequence =
            completedSequence("Crossing sequence", SequenceExecutionStatus.ENDED_EARLY).copy(
                primaryLocalDate = date,
                startedAt = first,
                completedAt = second,
                originalZoneId = zone,
                originalUtcOffsetMinutes = 120,
                activeDuration = Duration.ofHours(1),
                pauseDuration = Duration.ZERO,
                wallDuration = Duration.ofHours(1),
            )
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            composeTestRule.setContent {
                val configuration = android.content.res.Configuration(composeTestRule.activity.resources.configuration)
                configuration.setLocale(locale.value)
                val context = composeTestRule.activity.createConfigurationContext(configuration)
                CompositionLocalProvider(LocalConfiguration provides configuration, LocalContext provides context) {
                    LifeTracingTheme {
                        DailyScreen(
                            state(
                                DailyDateRelation.PAST,
                                DailyRead(
                                    emptyList(),
                                    emptyList(),
                                    listOf(timed.copy(title = "Crossing timed ${generation.value}"), noLive, sequence),
                                    null,
                                ),
                                date,
                            ),
                            onAction = {},
                        )
                    }
                }
            }
            for (language in listOf(Locale.US, Locale.forLanguageTag("ru"))) {
                composeTestRule.runOnIdle { locale.value = language }
                val clock =
                    DateTimeFormatter
                        .ofLocalizedTime(FormatStyle.SHORT)
                        .withLocale(language)
                        .format(LocalTime.of(2, 30))
                val range = "02:30–02:30"
                composeTestRule.onAllNodesWithText(range).assertCountEquals(2)
                composeTestRule.onAllNodesWithText(range)[0].revealInViewport().assertIsDisplayed()
                composeTestRule
                    .onAllNodesWithContentDescription("$clock (UTC+02:00)", substring = true)
                    .assertCountEquals(2)
                composeTestRule.onNodeWithText("02:30").revealInViewport().assertIsDisplayed()
                composeTestRule.onAllNodesWithText("UTC", substring = true).assertCountEquals(0)
                composeTestRule
                    .onNodeWithText("Crossing sequence")
                    .revealInViewport()
                    .assertIsDisplayed()
                composeTestRule.runOnIdle {
                    TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
                    generation.value++
                }
                composeTestRule.onAllNodesWithText(range).assertCountEquals(2)
                composeTestRule.onNodeWithText(string(R.string.record_seconds, 0)).assertDoesNotExist()
            }
        } finally {
            TimeZone.setDefault(previousZone)
        }
    }

    @Test
    fun completed_history_distinguishes_no_live_timed_and_terminal_sequence_roots() {
        val noLive = completedActivity("No-live fact", null, TimeTrackingMode.NO_LIVE_TRACKING)
        val timed = completedActivity("Timed fact", Duration.ofMinutes(5))
        val completedSequence = completedSequence("Completed sequence root", SequenceExecutionStatus.COMPLETED)
        val earlySequence = completedSequence("Early sequence root", SequenceExecutionStatus.ENDED_EARLY)
        screen(
            state(
                DailyDateRelation.PAST,
                DailyRead(emptyList(), emptyList(), listOf(noLive, timed, completedSequence, earlySequence), null),
            ),
        )

        composeTestRule.onNodeWithText("No-live fact").fetchSemanticsNode()
        composeTestRule.onNodeWithText(string(R.string.record_seconds, 0)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.record_minutes, 5)).fetchSemanticsNode()
        composeTestRule.onNodeWithText(historyRange(timed)).fetchSemanticsNode()
        composeTestRule.onNodeWithText("Completed sequence root").fetchSemanticsNode()
        composeTestRule.onNodeWithText(string(R.string.record_minutes, 4)).fetchSemanticsNode()
        composeTestRule
            .onAllNodesWithText(
                localizedTime(completedSequence.startedAt) + "–" + localizedTime(completedSequence.completedAt),
            )[0]
            .fetchSemanticsNode()
        composeTestRule.onNodeWithText(string(R.string.daily_completed)).assertExists()
        composeTestRule.onNodeWithText("Sequence child row").assertDoesNotExist()
        composeTestRule.onNodeWithText("Early sequence root").fetchSemanticsNode()
        composeTestRule.onNodeWithText(string(R.string.record_minutes, 3)).fetchSemanticsNode()
        composeTestRule.onNodeWithText(string(R.string.daily_ended_early)).fetchSemanticsNode()
    }

    @Test
    fun daily_formatting_uses_effective_configuration_locale_and_recomposes() {
        val originalDefault = Locale.getDefault()
        val russian = Locale.forLanguageTag("ru")
        val selectedDate = LocalDate.parse("2026-08-20")
        val weekStart = LocalDate.parse("2026-08-17")
        val exactTime = LocalTime.of(10, 30)
        val noLive = completedActivity("Localized completion", null, TimeTrackingMode.NO_LIVE_TRACKING)
        val timed = completedActivity("Localized range", Duration.ofMinutes(10))
        val effectiveLocale = mutableStateOf(russian)
        try {
            Locale.setDefault(Locale.US)
            composeTestRule.setContent {
                val locale by effectiveLocale
                val configuration =
                    android.content.res.Configuration(composeTestRule.activity.resources.configuration).apply {
                        setLocale(locale)
                    }
                val context = composeTestRule.activity.createConfigurationContext(configuration)
                CompositionLocalProvider(
                    LocalConfiguration provides configuration,
                    LocalContext provides context,
                ) {
                    LifeTracingTheme {
                        DailyScreen(
                            state(
                                DailyDateRelation.TODAY,
                                DailyRead(
                                    listOf(
                                        plan(
                                            "Localized exact",
                                            target = PlanTarget.ExactDay(at, ZoneOffset.UTC),
                                            exactTime = exactTime,
                                        ),
                                    ),
                                    listOf(plan("Localized week", target = PlanTarget.Week(weekStart))),
                                    listOf(noLive, timed),
                                    null,
                                ),
                                selectedDate,
                            ),
                            onAction = {},
                        )
                    }
                }
            }

            assertDailyFormatting(russian, selectedDate, weekStart, exactTime, noLive, timed)

            composeTestRule.runOnIdle { effectiveLocale.value = Locale.US }
            assertDailyFormatting(Locale.US, selectedDate, weekStart, exactTime, noLive, timed)
            composeTestRule.onNodeWithText(localizedDate(selectedDate, russian)).assertDoesNotExist()

            Locale.setDefault(russian)
            composeTestRule.runOnIdle { effectiveLocale.value = Locale.UK }
            composeTestRule
                .onNodeWithContentDescription(
                    localizedString(Locale.UK, R.string.daily_date_today, localizedDate(selectedDate, Locale.UK)),
                ).revealInViewport()
                .assertIsDisplayed()
        } finally {
            Locale.setDefault(originalDefault)
        }
    }

    @Test
    fun liveEditorAndDayUseTheSameStopwatchReading() {
        val running = activity("Morning Walk", TimeTrackingMode.STOPWATCH)
        val harness = screen(daily(DailyActive.Activity(running), baseline(running, 7)), mutableListOf(), 7_000)
        composeTestRule.onNodeWithText(running.snapshot.name).performClick()
        composeTestRule.onNodeWithText(string(R.string.live_comment)).assertExists()
        composeTestRule.onAllNodesWithText(durationText(7), useUnmergedTree = true).assertCountEquals(2)
        composeTestRule.runOnIdle { harness.tick.longValue = 8_000 }
        composeTestRule.onAllNodesWithText(durationText(8), useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun activity_stopwatch_progresses_pauses_canonically_and_disables_in_flight_actions() {
        val actions = mutableListOf<DailyAction>()
        val running = activity("Running stopwatch", TimeTrackingMode.STOPWATCH)
        val runningBaseline = baseline(running, 2)
        val harness = screen(daily(DailyActive.Activity(running), runningBaseline), actions, 2_000)
        composeTestRule.onNodeWithText(string(R.string.day_started_at, localizedTime(at))).assertIsDisplayed()
        composeTestRule.onNodeWithText(durationText(2)).assertIsDisplayed()

        composeTestRule.runOnIdle { harness.tick.longValue = 5_000 }
        composeTestRule.onNodeWithText(durationText(5)).assertIsDisplayed()
        assertEquals(emptyList<DailyAction>(), actions)
        composeTestRule.onNodeWithText(string(R.string.daily_pause)).performClick()

        val paused = activity("Paused stopwatch", TimeTrackingMode.STOPWATCH, pausedAtSeconds = 3)
        val pausedBaseline = baseline(paused, 10)
        harness.state.value = daily(DailyActive.Activity(paused), pausedBaseline)
        composeTestRule.runOnIdle { harness.tick.longValue = 10_000 }
        composeTestRule.onNodeWithText(durationText(3)).assertIsDisplayed()
        composeTestRule.runOnIdle { harness.tick.longValue = 100_000 }
        composeTestRule.onNodeWithText(durationText(3)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_resume)).performClick()
        composeTestRule.onNodeWithText(string(R.string.daily_finish)).performClick()
        assertEquals(
            listOf(DailyAction.PauseActivity, DailyAction.ResumeActivity, DailyAction.FinishActivity),
            actions,
        )

        harness.state.value = daily(DailyActive.Activity(paused), pausedBaseline).copy(commandInFlight = true)
        composeTestRule.onNodeWithText(string(R.string.daily_resume)).assertIsNotEnabled()
        composeTestRule.onNodeWithText(string(R.string.daily_finish)).assertIsNotEnabled()
    }

    @Test
    fun stopwatch_honors_frozen_show_seconds_while_timer_keeps_second_precision() {
        val standalone = activity("Minute stopwatch", TimeTrackingMode.STOPWATCH, showSeconds = false)
        val harness = screen(daily(DailyActive.Activity(standalone), baseline(standalone, 65)), tick = 65_000)
        composeTestRule.onNodeWithText(string(R.string.record_minutes, 1)).assertIsDisplayed()

        val sequence = singleStepSequence(snapshot("Sequence minute stopwatch", showSeconds = false)).active()
        harness.state.value = daily(sequence, baseline(sequence.runtime, 65))
        composeTestRule.runOnIdle { harness.tick.longValue = 65_000 }
        composeTestRule.onNodeWithText(string(R.string.record_minutes, 1)).assertIsDisplayed()

        val timer = activity("Precise timer", TimeTrackingMode.TIMER, showSeconds = false)
        harness.state.value = daily(DailyActive.Activity(timer), baseline(timer, 2))
        composeTestRule.runOnIdle { harness.tick.longValue = 2_000 }
        composeTestRule.onNodeWithText(string(R.string.daily_remaining, durationText(3))).assertIsDisplayed()
    }

    @Test
    fun activity_timer_uses_remaining_then_overtime_and_missing_baseline_is_unavailable() {
        val timer = activity("Overtime timer", TimeTrackingMode.TIMER, TimerZeroBehavior.OVERTIME)
        val timerBaseline = baseline(timer, 2)
        val harness = screen(daily(DailyActive.Activity(timer), timerBaseline), tick = 2_000)
        composeTestRule.onNodeWithText(string(R.string.daily_remaining, durationText(3))).assertIsDisplayed()

        composeTestRule.runOnIdle { harness.tick.longValue = 7_000 }
        composeTestRule.onNodeWithText(string(R.string.daily_overtime, durationText(2))).assertIsDisplayed()

        harness.state.value = daily(DailyActive.Activity(timer), null)
        composeTestRule.onNodeWithText(string(R.string.daily_timing_unavailable)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_remaining, durationText(3))).assertDoesNotExist()
    }

    @Test
    fun sequence_total_includes_pauses_while_step_stopwatch_freezes() {
        val actions = mutableListOf<DailyAction>()
        val runningFixture = stopwatchAfterPriorStep(paused = false)
        val running = runningFixture.active()
        val runningBaseline = baseline(running.runtime, 12)
        val expanded = mutableListOf<SequenceExecutionId>()
        val harness = screen(daily(running, runningBaseline), actions, 12_000, expanded)

        fun assertTotal(seconds: Int) {
            // The combined spoken label replaces both visual text fragments in the accessible tree.
            composeTestRule.onNodeWithText(durationText(seconds.toLong()), useUnmergedTree = true).assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(
                    string(R.string.daily_sequence_total, spokenSeconds(seconds)),
                    useUnmergedTree = true,
                ).assertIsDisplayed()
        }

        // The second step starts ten seconds later in the same minute. One start label is sufficient.
        composeTestRule.onNodeWithText(string(R.string.day_started_at, localizedTime(at))).assertIsDisplayed()
        assertTotal(12)
        composeTestRule.onNodeWithText(durationText(2)).assertIsDisplayed()
        // A card-wide centre tap may hit a child command. Tap the title as a user would.
        composeTestRule
            .onNodeWithText(running.runtime.snapshot.name, useUnmergedTree = true)
            .revealInViewport()
            .performClick()
        assertTrue(actions.isEmpty())
        assertEquals(listOf(running.runtime.execution.id), expanded)

        composeTestRule.runOnIdle { harness.tick.longValue = 15_000 }
        assertTotal(15)
        composeTestRule.onNodeWithText(durationText(5)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_complete_step)).performClick()
        assertEquals(
            running.current?.occurrence?.id,
            (actions.single() as DailyAction.CompleteCurrentSequenceStep).occurrenceId,
        )
        harness.state.value = daily(running, runningBaseline).copy(commandInFlight = true)
        composeTestRule.onNodeWithText(string(R.string.daily_pause)).assertIsNotEnabled()
        composeTestRule.onNodeWithText(string(R.string.daily_complete_step)).assertIsNotEnabled()

        val pausedFixture = stopwatchAfterPriorStep(paused = true)
        val paused = pausedFixture.active()
        val pausedBaseline = baseline(paused.runtime, 20)
        harness.state.value = daily(paused, pausedBaseline)
        composeTestRule.runOnIdle { harness.tick.longValue = 20_000 }
        assertTotal(20)
        composeTestRule.onNodeWithText(durationText(2)).assertIsDisplayed()
        composeTestRule.runOnIdle { harness.tick.longValue = 200_000 }
        assertTotal(200)
        composeTestRule.onNodeWithText(durationText(2)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_resume)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_complete_step)).assertDoesNotExist()
    }

    @Test
    fun resumedActivityRetainsItsCompletedPauseAndStepClockIsNotDuplicated() {
        fun range(
            start: Long,
            end: Long,
            spoken: Boolean = false,
        ): String {
            val clock = DateTimeFormatter.ofPattern("HH:mm", effectiveLocale()).withZone(ZoneOffset.UTC)
            return string(
                R.string.day_event_duration,
                clock.format(instant(start)) + "–" + clock.format(instant(end)),
                if (spoken) spokenSeconds((end - start).toInt()) else durationText(end - start),
            )
        }
        val paused = activity("Walk", TimeTrackingMode.STOPWATCH, pausedAtSeconds = 4)
        val resumed =
            paused.copy(
                session = paused.session.copy(state = ActiveSessionState.RUNNING),
                execution = ActivityExecutionTransitions.resume(paused.execution, instant(9)),
            )
        val harness = screen(daily(DailyActive.Activity(resumed), baseline(resumed, 11)), tick = 11_000)
        composeTestRule
            .onNode(
                hasText(string(R.string.day_pause)) and hasText(range(4, 9, spoken = true)),
            ).assertExists()
        composeTestRule.onNodeWithText(range(4, 9), useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText(string(R.string.day_wall_time), useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText(durationText(11), useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText(durationText(6), useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText(string(R.string.day_wall_time)).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_sequence_total, spokenSeconds(11)),
                useUnmergedTree = true,
            ).assertExists()
        harness.state.value = daily(DailyActive.Activity(paused), baseline(paused, 11))
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.live_pause_clock, spokenSeconds(7)),
                useUnmergedTree = true,
            ).assertIsDisplayed()

        val zeroLengthPause =
            resumed.copy(execution = ActivityExecutionTransitions.resume(paused.execution, instant(4)))
        harness.state.value = daily(DailyActive.Activity(zeroLengthPause), baseline(zeroLengthPause, 11))
        composeTestRule.onNodeWithText(string(R.string.day_wall_time), useUnmergedTree = true).assertDoesNotExist()

        val single = singleStepSequence(snapshot("One step")).active()
        harness.state.value = daily(single, baseline(single.runtime, 11))
        composeTestRule.onNodeWithText(string(R.string.day_current_step), useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText(string(R.string.day_wall_time), useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onAllNodesWithText(durationText(11), useUnmergedTree = true).assertCountEquals(1)

        val prior = stopwatchAfterPriorStep(paused = true).active()
        harness.state.value = daily(prior, baseline(prior.runtime, 15))
        composeTestRule.onNodeWithText("Prior timer", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithContentDescription("Prior timer", substring = true).assertExists()
        composeTestRule.onNodeWithText(string(R.string.timeline_marker)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.day_wall_time), useUnmergedTree = true).assertExists()
        val priorBounds =
            composeTestRule
                .onNodeWithText(
                    string(R.string.record_seconds, 10),
                    useUnmergedTree = true,
                ).getUnclippedBoundsInRoot()
        val currentBounds =
            composeTestRule
                .onNodeWithText(
                    "Current stopwatch",
                    useUnmergedTree = true,
                ).getUnclippedBoundsInRoot()
        val resume = composeTestRule.onNodeWithText(string(R.string.daily_resume)).getUnclippedBoundsInRoot()
        assertTrue(currentBounds.bottom <= resume.top && resume.bottom <= priorBounds.top)
    }

    @Test
    fun sequence_timer_and_no_live_current_use_their_frozen_values() {
        val timerFixture =
            singleStepSequence(snapshot("Timer child", TimeTrackingMode.TIMER, TimerZeroBehavior.OVERTIME))
        val timer = timerFixture.active()
        val timerBaseline = baseline(timer.runtime, 2)
        val harness = screen(daily(timer, timerBaseline), tick = 2_000)
        composeTestRule.onNodeWithText(string(R.string.daily_remaining, durationText(3))).assertIsDisplayed()
        composeTestRule.runOnIdle { harness.tick.longValue = 7_000 }
        composeTestRule.onNodeWithText(string(R.string.daily_overtime, durationText(2))).assertIsDisplayed()

        val noLiveWithMainValue =
            singleStepSequence(
                snapshot("No-live with value", TimeTrackingMode.NO_LIVE_TRACKING).copy(
                    fields =
                        listOf(
                            ActivitySnapshotField(
                                ActivitySnapshotFieldId("pages"),
                                null,
                                0,
                                "Pages",
                                type = CustomFieldType.NUMBER,
                                unit = "pages",
                                displayPrecision = 0,
                                defaultNumberScaled = 0,
                                isMainValue = true,
                            ),
                        ),
                ),
            ).active()
        harness.state.value = daily(noLiveWithMainValue, baseline(noLiveWithMainValue.runtime, 3))
        composeTestRule.runOnIdle { harness.tick.longValue = 3_000 }
        composeTestRule.onNodeWithText("0 pages").assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_no_live_current_step)).assertDoesNotExist()

        val noLiveWithoutMainValue =
            singleStepSequence(
                snapshot("No-live current", TimeTrackingMode.NO_LIVE_TRACKING),
            ).active()
        harness.state.value = daily(noLiveWithoutMainValue, baseline(noLiveWithoutMainValue.runtime, 3))
        composeTestRule.onNodeWithText(string(R.string.daily_no_live_current_step)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_remaining, durationText(2))).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.daily_overtime, durationText(2))).assertDoesNotExist()
    }

    @Test
    fun waiting_and_transition_states_never_fabricate_a_current_child_or_countdown() {
        val waiting = waitingSequence().active()
        val harness = screen(daily(waiting, baseline(waiting.runtime, 4)), tick = 4_000)
        composeTestRule
            .onNodeWithTag(
                "daily-expand-sequence",
            ).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(R.string.daily_waiting)))
        composeTestRule.onNodeWithText(string(R.string.daily_start_next)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Waiting first").assertExists()
        val pending = composeTestRule.onNodeWithText("Waiting next", useUnmergedTree = true).assertIsDisplayed()
        val play = composeTestRule.onNodeWithText(string(R.string.daily_start_next)).assertIsDisplayed()
        assertTrue(
            "Show the intended step before asking to start it",
            pending.getUnclippedBoundsInRoot().bottom <= play.getUnclippedBoundsInRoot().top,
        )
        composeTestRule.onNodeWithText(string(R.string.daily_transition_countdown)).assertDoesNotExist()

        val runningCountdown = countdownSequence(paused = false).active()
        val runningBaseline = baseline(runningCountdown.runtime, 7)
        harness.state.value = daily(runningCountdown, runningBaseline)
        composeTestRule.runOnIdle { harness.tick.longValue = 7_000 }
        composeTestRule.onNodeWithText(string(R.string.daily_transition_countdown)).assertIsDisplayed()
        val next = composeTestRule.onNodeWithText("Countdown next", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(durationText(3)).assertIsDisplayed()
        // The merged node is the whole expandable card. Compare the two rendered lines.
        val remaining = composeTestRule.onNodeWithText(durationText(3), useUnmergedTree = true).assertIsDisplayed()
        assertTrue(next.getUnclippedBoundsInRoot().bottom <= remaining.getUnclippedBoundsInRoot().top)
        composeTestRule.onNodeWithText("Countdown first").assertExists()
        composeTestRule.runOnIdle { harness.tick.longValue = 8_000 }
        composeTestRule.onNodeWithText(durationText(2)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.daily_pause)).assertIsDisplayed()

        val pausedCountdown = countdownSequence(paused = true).active()
        val pausedBaseline = baseline(pausedCountdown.runtime, 10)
        harness.state.value = daily(pausedCountdown, pausedBaseline)
        composeTestRule.runOnIdle { harness.tick.longValue = 10_000 }
        composeTestRule.onNodeWithText(durationText(3)).assertIsDisplayed()
        composeTestRule.runOnIdle { harness.tick.longValue = 100_000 }
        composeTestRule.onNodeWithText(durationText(3)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Countdown first").assertExists()
        composeTestRule.onNodeWithText(string(R.string.daily_resume)).assertIsDisplayed()

        listOf("Go now", "Make next", "Runtime Add", "Do again", "Early End").forEach {
            composeTestRule.onNodeWithText(it, substring = true).assertDoesNotExist()
        }
        composeTestRule.onNodeWithTag("daily-expand-sequence").assertIsDisplayed()
    }

    @Test
    fun accessibilityHeadingsDatesAndFeedbackRecoverWithoutStaleActions() {
        val actions = mutableListOf<DailyAction>()
        val running = activity("Accessible frozen Activity", TimeTrackingMode.STOPWATCH)
        val harness = screen(daily(DailyActive.Activity(running), baseline(running, 2)), actions, 2_000)
        composeTestRule
            .onNode(
                hasText(
                    string(R.string.daily_completed),
                ) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
            ).assertExists()
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_date_today, localizedDate(harness.state.value.selectedDate)),
            ).assertExists()
        assertSectionAbove(running.snapshot.name, string(R.string.daily_completed))
        composeTestRule.onNodeWithText(string(R.string.daily_planned)).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_previous_day)).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex, 1f),
        )
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_next_day)).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex, 2f),
        )
        assertSingleLabeledAction(string(R.string.daily_pause))
        for (unmerged in listOf(false, true)) {
            composeTestRule
                .onAllNodes(
                    hasClickAction() and hasContentDescription(string(R.string.daily_previous_day)),
                    unmerged,
                ).assertCountEquals(1)
        }
        harness.state.value = harness.state.value.copy(load = DailyLoadState.Loading)
        composeTestRule.onNodeWithText(string(R.string.daily_loading)).assertExists()
        runtimeAction(R.string.daily_pause).assertDoesNotExist()
        runtimeAction(R.string.daily_finish).assertDoesNotExist()
        harness.state.value = harness.state.value.copy(load = DailyLoadState.Failure("read failure"))
        composeTestRule.onNodeWithText(string(R.string.daily_read_failure)).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        )
        runtimeAction(R.string.daily_retry).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(DailyAction.Retry), actions)
        harness.state.value = harness.state.value.copy(load = DailyLoadState.Empty(emptyDaily))
        composeTestRule.onNodeWithText(string(R.string.daily_loading)).assertDoesNotExist()
        runtimeAction(R.string.daily_retry).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.day_empty)).assertExists()
        composeTestRule.onNodeWithText(string(R.string.day_add_record)).assertExists()
        harness.state.value = daily(DailyActive.Activity(running), baseline(running, 2))
        runtimeAction(R.string.daily_pause).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(DailyAction.Retry, DailyAction.PauseActivity), actions)
        for ((failure, resource) in listOf(
            DailyCommandFailure.Rejected("stale") to R.string.daily_command_rejected,
            DailyCommandFailure.Coordination("committed") to R.string.daily_command_coordinating,
        )) {
            harness.state.value = harness.state.value.copy(commandFailure = failure)
            composeTestRule.onNodeWithText(string(resource)).assert(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
            )
        }
        composeTestRule
            .onNodeWithContentDescription(string(R.string.daily_previous_day))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule
            .onNodeWithContentDescription(string(R.string.daily_next_day))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(
            listOf(DailyAction.Retry, DailyAction.PauseActivity, DailyAction.PreviousDay, DailyAction.NextDay),
            actions,
        )
        for ((relation, resource) in listOf(
            DailyDateRelation.PAST to R.string.daily_date_past,
            DailyDateRelation.FUTURE to R.string.daily_date_future,
        )) {
            harness.state.value = harness.state.value.copy(dateRelation = relation, commandFailure = null)
            composeTestRule
                .onNodeWithContentDescription(
                    string(resource, localizedDate(harness.state.value.selectedDate)),
                ).assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        }
    }

    @Test
    fun accessibilityActivityTimingAndActionsFollowCanonicalState() {
        val actions = mutableListOf<DailyAction>()
        val running = activity("Frozen stopwatch", TimeTrackingMode.STOPWATCH, showSeconds = false)
        val harness = screen(daily(DailyActive.Activity(running), baseline(running, 65)), actions, 65_000)
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_stopwatch_elapsed, spokenSeconds(65, showSeconds = false)),
            ).assertExists()
        composeTestRule
            .onNode(
                androidx.compose.ui.test.SemanticsMatcher.expectValue(
                    androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                    string(R.string.daily_running),
                ),
            ).assertExists()
        runtimeAction(R.string.daily_resume).assertDoesNotExist()
        runtimeAction(R.string.daily_pause).performSemanticsAction(SemanticsActions.OnClick)
        val paused = activity("Frozen stopwatch", TimeTrackingMode.STOPWATCH, pausedAtSeconds = 65, showSeconds = false)
        harness.state.value = daily(DailyActive.Activity(paused), baseline(paused, 70))
        composeTestRule.runOnIdle { harness.tick.longValue = 700_000 }
        composeTestRule
            .onNode(
                androidx.compose.ui.test.SemanticsMatcher.expectValue(
                    androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                    string(R.string.daily_paused),
                ),
            ).assertExists()
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_stopwatch_elapsed, spokenSeconds(65, showSeconds = false)),
            ).assertExists()
        runtimeAction(R.string.daily_pause).assertDoesNotExist()
        runtimeAction(R.string.daily_resume).performSemanticsAction(SemanticsActions.OnClick)
        runtimeAction(R.string.daily_finish).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(DailyAction.PauseActivity, DailyAction.ResumeActivity, DailyAction.FinishActivity), actions)
        harness.state.value = harness.state.value.copy(commandInFlight = true)
        runtimeAction(R.string.daily_resume).assertIsNotEnabled()
        runtimeAction(R.string.daily_finish).assertIsNotEnabled()
        harness.state.value = harness.state.value.copy(runtimeDisplayBaseline = null)
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_stopwatch_elapsed, string(R.string.daily_timing_unavailable)),
            ).assertExists()
        harness.state.value = state(DailyDateRelation.TODAY, emptyDaily)
        runtimeAction(R.string.daily_resume).assertDoesNotExist()
        runtimeAction(R.string.daily_finish).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.daily_active)).assertDoesNotExist()
    }

    @Test
    fun accessibilityTimerBoundariesRemainPassiveAndUnannounced() {
        val actions = mutableListOf<DailyAction>()
        val timer = activity("Frozen Timer", TimeTrackingMode.TIMER, TimerZeroBehavior.OVERTIME)
        val harness = screen(daily(DailyActive.Activity(timer), baseline(timer, 2)), actions, 2_000)
        for ((tick, expected) in listOf(
            2_000L to string(R.string.daily_remaining, spokenSeconds(3)),
            5_000L to string(R.string.daily_timer_complete),
            7_000L to string(R.string.daily_overtime, spokenSeconds(2)),
        )) {
            composeTestRule.runOnIdle { harness.tick.longValue = tick }
            val node = composeTestRule.onNodeWithContentDescription(string(R.string.daily_timer_value, expected))
            node.assertExists()
            assertNoAnnouncingAncestor(node.fetchSemanticsNode())
            assertEquals(emptyList<DailyAction>(), actions)
            assertEquals(
                timer,
                (harness.state.value.load as DailyLoadState.Content).daily.active.let {
                    (it as DailyActive.Activity).runtime
                },
            )
        }
        harness.state.value = daily(DailyActive.Activity(timer), null)
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_timer_value, string(R.string.daily_timing_unavailable)),
            ).assertExists()
        val paused = activity("Frozen Timer", TimeTrackingMode.TIMER, TimerZeroBehavior.OVERTIME, pausedAtSeconds = 2)
        harness.state.value = daily(DailyActive.Activity(paused), baseline(paused, 8))
        composeTestRule.runOnIdle { harness.tick.longValue = 100_000 }
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_timer_value, string(R.string.daily_remaining, spokenSeconds(3))),
            ).assertExists()
    }

    @Test
    fun dayShowsOnlyTheNearestUpcomingStep() {
        val current = snapshot("First step")
        val next = snapshot("Second step")
        val later = snapshot("Third step")
        val active = sequenceFixture(listOf(current, next, later), countdownSeconds = 0).active()
        val state = daily(active, baseline(active.runtime, 1))
        composeTestRule.setContent { LifeTracingTheme { DailyScreen(state, {}) } }
        composeTestRule.onNodeWithText(next.name, useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText(later.name, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun collapsedCountdownKeepsTimingAndTheFullNextStepReadableAcrossAppearanceChanges() {
        val appearance = mutableStateOf(PrimaryWorkflowAppearance.EnglishMinimum)
        val name = "Вечерняя тренировка с дополнительным шагом для восстановления дыхания"
        val active = countdownSequence(paused = true, nextName = name).active()
        val running = daily(active, baseline(active.runtime, 7))
        val state = mutableStateOf(running)
        val actions = mutableListOf<DailyAction>()
        val expanded = mutableListOf<SequenceExecutionId>()
        composeTestRule.setContent {
            appearance.value.Content {
                DailyScreen(
                    state.value,
                    actions::add,
                    displayElapsedRealtimeMs = 7_000,
                    onExpandSequence = { expanded += it },
                )
            }
        }
        for (configuration in PrimaryWorkflowAppearance.entries.reversed()) {
            composeTestRule.runOnIdle { appearance.value = configuration }
            val resources = configuration.resourcesContext(composeTestRule.activity).resources

            fun label(
                id: Int,
                vararg args: Any,
            ) = resources.getString(id, *args)

            val accent = configuration.preferences.accentPaletteId.toAccentPalette()
            val colors = if (configuration == PrimaryWorkflowAppearance.RussianMaximum) accent.dark else accent.light
            val preview =
                composeTestRule
                    .onNodeWithText(name, useUnmergedTree = true)
                    .assertTextFullyVisible()
            assertEquals(
                timelineSecondaryColor(colors.onPrimaryContainer, colors.primaryContainer),
                preview.layoutInput.style.color,
            )
            composeTestRule
                .onNodeWithContentDescription(
                    label(R.string.daily_countdown_remaining, resources.spokenDuration(Duration.ofSeconds(3))),
                ).assertTextFullyVisible()
            composeTestRule
                .onNodeWithTag("daily-expand-sequence")
                .assert(
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.StateDescription,
                        label(R.string.daily_sequence_paused_transition),
                    ),
                )
        }
        composeTestRule.runOnIdle { assertTrue(actions.isEmpty() && expanded.isEmpty()) }
        val expand = composeTestRule.onNodeWithTag("daily-expand-sequence").revealInViewport().assertIsDisplayed()
        composeTestRule.runOnIdle { state.value = running.copy(commandInFlight = true) }
        expand.assertIsNotEnabled()
        composeTestRule.runOnIdle { state.value = running }
        expand.performClick()
        composeTestRule.runOnIdle { assertEquals(listOf(active.runtime.execution.id), expanded) }
        val russian = appearance.value.resourcesContext(composeTestRule.activity)
        composeTestRule.runOnIdle { state.value = running.copy(load = DailyLoadState.Loading) }
        composeTestRule.onNodeWithText(russian.getString(R.string.daily_loading)).assertTextFullyVisible()
        composeTestRule.runOnIdle { state.value = running.copy(load = DailyLoadState.Failure("read failed")) }
        val failure =
            composeTestRule.onNodeWithText(russian.getString(R.string.daily_read_failure)).assertTextFullyVisible()
        assertEquals(Color(0xFFFFDAD6), failure.layoutInput.style.color)
        composeTestRule
            .onNode(hasText(russian.getString(R.string.daily_retry)) and hasClickAction())
            .revealInViewport()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.runOnIdle { assertEquals(listOf(DailyAction.Retry), actions) }
    }

    @Test
    fun accessibilitySequenceStatesExposeOnlyCanonicalActions() {
        val actions = mutableListOf<DailyAction>()
        val expanded = mutableListOf<SequenceExecutionId>()
        val variants =
            listOf(
                Triple(
                    stopwatchAfterPriorStep(false).active(),
                    R.string.daily_sequence_running_current,
                    listOf(R.string.daily_pause, R.string.daily_complete_step),
                ),
                Triple(
                    stopwatchAfterPriorStep(true).active(),
                    R.string.daily_sequence_paused_current,
                    listOf(R.string.daily_resume, R.string.sequence_finish_all),
                ),
                Triple(waitingSequence().active(), R.string.daily_waiting, listOf(R.string.daily_start_next)),
                Triple(
                    countdownSequence(false).active(),
                    R.string.daily_sequence_running_transition,
                    listOf(R.string.daily_pause),
                ),
                Triple(
                    countdownSequence(true).active(),
                    R.string.daily_sequence_paused_transition,
                    listOf(R.string.daily_resume, R.string.sequence_finish_all),
                ),
            )
        val harness = screen(daily(variants.first().first, null), actions, 20_000, expanded)
        val allControls =
            listOf(
                R.string.daily_pause,
                R.string.daily_resume,
                R.string.daily_complete_step,
                R.string.daily_start_next,
                R.string.sequence_finish_all,
            )
        for ((active, stateLabel, legal) in variants) {
            harness.state.value = daily(active, baseline(active.runtime, 20))
            composeTestRule.onNodeWithText(active.runtime.snapshot.name).assertExists()
            composeTestRule
                .onNodeWithTag(
                    "daily-expand-sequence",
                ).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(stateLabel)))
            active.current?.let {
                composeTestRule
                    .onNodeWithContentDescription(
                        string(R.string.daily_current_occurrence, it.occurrence.runtimePosition + 1, it.activity.name),
                    ).assertExists()
            }
            for (control in allControls) {
                if (control == R.string.sequence_finish_all && control in legal) {
                    runtimeAction(control).performSemanticsAction(SemanticsActions.OnClick)
                    composeTestRule.onNodeWithText(string(R.string.expanded_sequence_cancel)).performClick()
                    assertEquals(listOf(DailyAction.ResumeSequence), actions)
                    runtimeAction(control).performSemanticsAction(SemanticsActions.OnClick)
                    composeTestRule.onNodeWithText(string(R.string.expanded_sequence_confirm)).performClick()
                } else if (control in legal) {
                    runtimeAction(control).performSemanticsAction(SemanticsActions.OnClick)
                } else {
                    runtimeAction(control).assertDoesNotExist()
                }
            }
            val expected =
                when (active.state) {
                    DailyActiveSequenceState.RUNNING_CURRENT ->
                        listOf(
                            DailyAction.PauseSequence,
                            DailyAction.CompleteCurrentSequenceStep(active.current!!.occurrence.id),
                        )
                    DailyActiveSequenceState.PAUSED_CURRENT, DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN ->
                        listOf(
                            DailyAction.ResumeSequence,
                            DailyAction.EndPausedSequence(RuntimeDisplayIdentity.capture(active.runtime)),
                        )
                    DailyActiveSequenceState.WAITING_NEXT -> listOf(DailyAction.StartNextSequenceStep)
                    DailyActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN -> listOf(DailyAction.PauseSequence)
                }
            assertEquals(expected, actions.toList())
            actions.clear()
            composeTestRule.onNodeWithTag("daily-expand-sequence").performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(active.runtime.execution.id, expanded.last())
            harness.state.value = harness.state.value.copy(commandInFlight = true)
            legal.forEach { runtimeAction(it).assertIsNotEnabled() }
            composeTestRule.onNodeWithTag("daily-expand-sequence").assertIsNotEnabled()
            if (active.state == DailyActiveSequenceState.WAITING_NEXT) {
                val waiting = string(R.string.daily_waiting)
                val card =
                    composeTestRule.currentAccessibilityNodes().single { node ->
                        node.isLongClickable && active.runtime.snapshot.name in node.controlLabels()
                    }
                assertTrue(waiting !in card.controlLabels())
                composeTestRule
                    .onAllNodes(
                        hasContentDescription(string(R.string.day_current_step), substring = true),
                    ).assertCountEquals(0)
            }
        }
    }

    @Test
    fun accessibilitySequenceMissingAndNoLiveDataStayHonest() {
        val noLive = singleStepSequence(snapshot("No-live step", TimeTrackingMode.NO_LIVE_TRACKING)).active()
        val harness = screen(daily(noLive, baseline(noLive.runtime, 3)), tick = 3_000)
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_no_live_value, string(R.string.daily_no_main_value)),
            ).assertExists()
        val field =
            ActivitySnapshotField(
                ActivitySnapshotFieldId("accessible-pages"),
                null,
                0,
                "Pages",
                type = CustomFieldType.NUMBER,
                unit = "pages",
                displayPrecision = 0,
                defaultNumberScaled = 0,
                isMainValue = true,
            )
        val valued =
            singleStepSequence(
                snapshot("Valued step", TimeTrackingMode.NO_LIVE_TRACKING).copy(fields = listOf(field)),
            ).active()
        harness.state.value = daily(valued, baseline(valued.runtime, 3))
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_no_live_value, "0 pages"),
            ).assertExists()
        val running = stopwatchAfterPriorStep(false).active()
        harness.state.value = daily(running.copy(current = null), null)
        runtimeAction(R.string.daily_complete_step).assertDoesNotExist()
        composeTestRule
            .onNodeWithText(string(R.string.daily_timing_unavailable), useUnmergedTree = true)
            .assertExists()
        val timer = singleStepSequence(snapshot("Missing child", TimeTrackingMode.TIMER)).active()
        harness.state.value =
            daily(timer.copy(runtime = timer.runtime.copy(currentChild = null)), baseline(timer.runtime, 2))
        composeTestRule
            .onNodeWithContentDescription(
                string(R.string.daily_timer_value, string(R.string.daily_timing_unavailable)),
            ).assertExists()
        val countdown = countdownSequence(true).active()
        harness.state.value = daily(countdown, null)
        composeTestRule
            .onNodeWithContentDescription(
                string(
                    R.string.daily_countdown_remaining,
                    string(R.string.daily_timing_unavailable),
                ),
            ).assertExists()
    }

    @Test
    fun accessibilityPlansAndHistoryPreserveContextAndIdentity() {
        val execute = mutableListOf<PlanActionIdentity>()
        val exact =
            plan(
                "Frozen exact",
                target = PlanTarget.ExactDay(at, ZoneOffset.ofHours(-5)),
                exactTime = LocalTime.of(5, 0),
            ).copy(effectiveLocalDate = LocalDate.parse("2026-08-20"), exactUtcOffset = ZoneOffset.ofHours(-5))
        val engaged = plan("Engaged", engaged = true)
        val fulfilled = plan("Frozen fulfilled Plan", status = PlanEntryStatus.FULFILLED)
        val cancelled = plan("Frozen cancelled Plan", status = PlanEntryStatus.CANCELLED)
        val plans =
            listOf(
                exact,
                engaged,
                fulfilled,
                cancelled,
                plan("Changed", sourceState = PlanSourceState.CHANGED, overdue = true),
                plan("Archived", sourceState = PlanSourceState.ARCHIVED),
                plan("Unavailable", sourceState = PlanSourceState.UNAVAILABLE),
            )
        val history =
            listOf(
                completedActivity("No-live history", null, TimeTrackingMode.NO_LIVE_TRACKING),
                completedActivity("Timed history", Duration.ofSeconds(65)),
                completedSequence("Ended history", SequenceExecutionStatus.ENDED_EARLY),
            )
        screen(state(DailyDateRelation.TODAY, DailyRead(plans, emptyList(), history, null)), planExecutions = execute)
        for (p in plans) {
            val action = composeTestRule.onNodeWithTag("daily-plan-action-" + p.plan.id.value)
            if (p.engaged || p.plan.status != PlanEntryStatus.PLANNED) {
                action.assertDoesNotExist()
            } else {
                action.performSemanticsAction(SemanticsActions.OnClick)
                assertEquals(p.plan.actionIdentity(), execute.last())
            }
        }
        listOf(
            engaged,
            fulfilled,
            cancelled,
        ).forEach { composeTestRule.onNodeWithText(it.snapshot.title).assertDoesNotExist() }
        composeTestRule.onNodeWithText(string(R.string.daily_ended_early)).assertExists()
        composeTestRule
            .onNodeWithText(
                string(R.string.plan_exact_at, localizedTime(LocalTime.of(5, 0))),
            ).assertExists()
        val timed = history[1] as CompletedActivityHistoryRoot
        composeTestRule
            .onNode(
                hasClickAction() and
                    hasContentDescription(timed.title, substring = true) and
                    hasContentDescription(
                        string(R.string.history_active_duration, spokenSeconds(65)),
                        substring = true,
                    ) and
                    hasText(historyRange(timed)),
            ).assertExists()
    }

    @Test
    fun sequenceControlsStayInViewWithLargeTextOnAShortDay() {
        val config =
            android.content.res.Configuration(composeTestRule.activity.resources.configuration).apply {
                setLocale(Locale.forLanguageTag("ru"))
                fontScale = 1.5f
            }
        val context = composeTestRule.activity.createConfigurationContext(config)
        val steps =
            listOf(
                snapshot("Разминка", TimeTrackingMode.TIMER, timerSeconds = 300),
                snapshot("Утренняя прогулка по городу"),
                snapshot("Отдых"),
            )
        val original = sequenceFixture(steps, countdownSeconds = 0)
        val next = original.engine.reconcile(original.state, original.snapshot, original.activities, instant(420))
        val title = original.snapshot.copy(name = "Утренняя зарядка")
        val sequence = original.copy(state = next, snapshot = title).active()
        val paused =
            original
                .copy(
                    state = original.engine.pause(next, instant(420), original.snapshot, original.activities),
                    snapshot = title,
                ).active()
        val showPause = mutableStateOf(false)
        val date = LocalDate.parse("2026-09-15")
        val runningState = daily(sequence, baseline(sequence.runtime, 420)).copy(selectedDate = date)
        val pausedState = daily(paused, baseline(paused.runtime, 494)).copy(selectedDate = date)
        val actions = mutableListOf<DailyAction>()
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides config,
                LocalDensity provides Density(LocalDensity.current.density, config.fontScale),
            ) {
                LifeTracingTheme {
                    // 320 × 568 dp minus status, system navigation and the primary tabs.
                    Box(Modifier.width(320.dp).height(448.dp)) {
                        DailyScreen(
                            if (showPause.value) pausedState else runningState,
                            actions::add,
                            if (showPause.value) 494_000 else 420_000,
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithText(steps[1].name, useUnmergedTree = true).assertIsDisplayed()

        val time = localizedTime(requireNotNull(sequence.current?.occurrence?.enteredAt), config.locales[0])
        composeTestRule
            .onNodeWithContentDescription(
                context.getString(R.string.day_step_started_at, time),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        composeTestRule
            .onNodeWithText(context.getString(R.string.day_step_since, time), useUnmergedTree = true)
            .assertIsDisplayed()

        fun action(id: Int) = composeTestRule.onNode(hasText(context.getString(id)) and hasClickAction())
        val minimum = with(composeTestRule.density) { 48.dp.toPx() }

        fun clickVisible(id: Int) {
            val start = action(R.string.daily_start_activity).fetchSemanticsNode().touchBoundsInRoot
            val target = action(id)
            val bounds = target.fetchSemanticsNode().touchBoundsInRoot
            assertTrue(
                "Action ${context.getString(id)} is behind the footer $bounds vs $start",
                bounds.bottom <= start.top,
            )
            assertTrue(bounds.width >= minimum && bounds.height >= minimum)
            target.assertIsDisplayed().performClick()
        }
        clickVisible(R.string.daily_pause)
        clickVisible(R.string.daily_complete_step)
        composeTestRule.runOnIdle { showPause.value = true }
        composeTestRule.onNodeWithText(steps[1].name, useUnmergedTree = true).assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription(
                context.getString(R.string.live_pause_clock, context.resources.spokenDuration(Duration.ofSeconds(74))),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        clickVisible(R.string.daily_resume)
        assertEquals(
            listOf(
                DailyAction.PauseSequence,
                DailyAction.CompleteCurrentSequenceStep(requireNotNull(sequence.current).occurrence.id),
                DailyAction.ResumeSequence,
            ),
            actions,
        )
    }

    @Test
    fun historicalEntryActionKeepsWholeWordsAtMaximumScale() {
        val scale = mutableFloatStateOf(2.6f)
        val locale = Locale.forLanguageTag("ru")
        val configuration =
            android.content.res.Configuration(composeTestRule.activity.resources.configuration).apply {
                setLocale(locale)
                fontScale = 2.6f
            }
        val context = composeTestRule.activity.createConfigurationContext(configuration)
        val state =
            DailyPresentationState(
                LocalDate.parse("2026-08-19"),
                DailyDateRelation.PAST,
                DailyLoadState.Content(DailyRead(emptyList(), emptyList(), emptyList(), null)),
            )
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides configuration,
                LocalDensity provides Density(LocalDensity.current.density, scale.floatValue),
            ) {
                LifeTracingTheme {
                    Box(Modifier.width(320.dp)) { DailyScreen(state, {}) }
                }
            }
        }
        for (id in listOf(R.string.day_add_record, R.string.daily_completed)) {
            val label = context.getString(id)
            val layout =
                composeTestRule
                    .onNodeWithText(label, useUnmergedTree = true)
                    .revealInViewport()
                    .assertIsDisplayed()
                    .renderedTextLayout()
            for (line in 1 until layout.lineCount) {
                val offset = layout.getLineStart(line)
                assertFalse(
                    "Broken word in $label at $offset",
                    label[offset - 1].isLetter() && label[offset].isLetter(),
                )
            }
        }
        composeTestRule.runOnIdle { scale.floatValue = 1.5f }
        val title =
            composeTestRule
                .onNodeWithText(context.getString(R.string.daily_completed))
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val add =
            composeTestRule
                .onNode(hasText(context.getString(R.string.day_add_record)) and hasClickAction())
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .touchBoundsInRoot
        assertTrue(
            "Wasted vertical space despite room for whole words $title $add",
            title.center.y in add.top..add.bottom,
        )
        assertFalse("Heading under the add action", title.overlaps(add))
    }

    @Test
    fun accessibilityEnglishAndRussianReflowAtCombinedScales() {
        val locale = mutableStateOf(Locale.US)
        val systemFont = mutableFloatStateOf(2f)
        val appearance = mutableStateOf(AppearancePreferences(interfaceScalePercent = 120, textScalePercent = 130))
        val running = activity("Scaled Activity", TimeTrackingMode.STOPWATCH)
        val state = mutableStateOf(daily(DailyActive.Activity(running), baseline(running, 2)))
        val actions = mutableListOf<DailyAction>()
        composeTestRule.setContent {
            val configuration =
                android.content.res.Configuration(composeTestRule.activity.resources.configuration).apply {
                    setLocale(locale.value)
                    fontScale = systemFont.floatValue
                }
            val context = composeTestRule.activity.createConfigurationContext(configuration)
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalContext provides context,
                LocalDensity provides
                    androidx.compose.ui.unit
                        .Density(density.density, configuration.fontScale),
            ) {
                LifeTracingAppearance(appearance.value) {
                    DailyScreen(state.value, actions::add, displayElapsedRealtimeMs = 2_000)
                }
            }
        }
        val sequence = stopwatchAfterPriorStep(false).active()
        val pausedSequence = stopwatchAfterPriorStep(true).active()
        val paused = activity("Scaled Activity", TimeTrackingMode.STOPWATCH, pausedAtSeconds = 2)
        for (language in listOf(Locale.US, Locale.forLanguageTag("ru"))) {
            composeTestRule.runOnIdle {
                locale.value = language
                state.value = daily(DailyActive.Activity(running), baseline(running, 2))
            }
            composeTestRule
                .onNodeWithContentDescription(localizedString(language, R.string.daily_previous_day))
                .revealInViewport()
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(localizedString(language, R.string.daily_next_day))
                .revealInViewport()
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription(
                    localizedString(
                        language,
                        R.string.daily_date_today,
                        localizedDate(state.value.selectedDate, language),
                    ).also { assertFalse(it, ".." in it) },
                ).assertExists()
            composeTestRule
                .onNodeWithContentDescription(
                    localizedString(
                        language,
                        R.string.daily_stopwatch_elapsed,
                        if (language.language == "ru") "2 секунды" else "2 seconds",
                    ),
                ).assertExists()
            activateScaledControls(language, listOf(R.string.daily_pause, R.string.daily_finish))
            state.value = daily(DailyActive.Activity(paused), baseline(paused, 2))
            composeTestRule
                .onNode(hasText(localizedString(language, R.string.daily_pause)) and hasClickAction())
                .assertDoesNotExist()
            activateScaledControls(language, listOf(R.string.daily_resume, R.string.daily_finish))
            state.value = daily(sequence, baseline(sequence.runtime, 12))
            activateScaledControls(language, listOf(R.string.daily_pause, R.string.daily_complete_step))
            composeTestRule
                .onNode(
                    androidx.compose.ui.test
                        .hasTestTag("daily-expand-sequence") and hasClickAction(),
                ).revealInViewport()
                .assertIsDisplayed()
            state.value = daily(pausedSequence, baseline(pausedSequence.runtime, 20))
            activateScaledControls(language, listOf(R.string.daily_resume))
        }
        val perLocale =
            listOf(
                DailyAction.PauseActivity,
                DailyAction.FinishActivity,
                DailyAction.ResumeActivity,
                DailyAction.FinishActivity,
                DailyAction.PauseSequence,
                DailyAction.CompleteCurrentSequenceStep(sequence.current!!.occurrence.id),
                DailyAction.ResumeSequence,
            )
        composeTestRule.runOnIdle {
            locale.value = Locale.US
            systemFont.floatValue = 1f
            appearance.value = AppearancePreferences(interfaceScalePercent = 90, textScalePercent = 90)
            state.value = daily(DailyActive.Activity(running), baseline(running, 2))
        }
        activateScaledControls(Locale.US, listOf(R.string.daily_pause, R.string.daily_finish))
        assertEquals(perLocale + perLocale + listOf(DailyAction.PauseActivity, DailyAction.FinishActivity), actions)
    }

    @Test
    fun accessibilityKeyboardFocusRecoversOnTerminalRemovalWithoutFollowingTicksOrRefreshes() {
        val actions = mutableListOf<DailyAction>()
        val running = activity("Focus timer", TimeTrackingMode.TIMER)
        val content = daily(DailyActive.Activity(running), baseline(running, 2))
        val harness = screen(content, actions, 2_000)
        keyboard.enter()
        val finish = runtimeAction(R.string.daily_finish)
        finish.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        for (tick in listOf(4_999L, 5_000L, 5_001L)) {
            composeTestRule.runOnIdle { harness.tick.longValue = tick }
            finish.assertIsFocused()
            assertTrue(actions.isEmpty())
        }
        val history = composeTestRule.onNodeWithContentDescription(string(R.string.daily_next_day))
        history.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        harness.state.value = content.copy(load = DailyLoadState.Loading)
        history.assertIsFocused()
        harness.state.value = content
        history.assertIsFocused()
        harness.state.value =
            content.copy(
                selectedDate = content.selectedDate.plusDays(1),
                load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)),
            )
        history.assertIsFocused()
        harness.state.value = content
        history.assertIsFocused()
        // A canonical automatic terminal transition must preserve surviving focus.
        harness.state.value =
            content.copy(load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)))
        history.assertIsFocused()
        assertTrue(actions.isEmpty())
        harness.state.value = content
        history.assertIsFocused()
        finish.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        harness.state.value =
            content.copy(load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)))
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_previous_day)).assertIsFocused()
        assertTrue(actions.isEmpty())
        runtimeAction(R.string.daily_finish).assertDoesNotExist()
        harness.visible.value = false
        history.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        harness.state.value = content
        history.assertIsFocused()
        harness.state.value =
            content.copy(load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)))
        history.assertIsFocused()
        harness.visible.value = true
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_previous_day)).assertIsFocused()
        assertTrue(actions.isEmpty())
    }

    @Test
    fun explicitFinishRecoversRuntimeFocusAcrossCanonicalLoadingWithoutReplayingTheCommand() {
        val actions = mutableListOf<DailyAction>()
        val content = daily(DailyActive.Activity(activity("Explicit finish", TimeTrackingMode.STOPWATCH)), null)
        val harness = screen(content, actions)
        keyboard.enter()
        runtimeAction(R.string.daily_finish).revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        runtimeAction(R.string.daily_finish).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(DailyAction.FinishActivity), actions)
        harness.state.value = content.copy(load = DailyLoadState.Loading)
        composeTestRule.waitForIdle()
        harness.state.value =
            content.copy(load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)))
        composeTestRule.onNodeWithContentDescription(string(R.string.daily_previous_day)).assertIsFocused()
        assertEquals(listOf(DailyAction.FinishActivity), actions)
        // Surviving focus acquired while the canonical read is pending cancels recovery.
        harness.state.value = content
        runtimeAction(R.string.daily_finish).revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        runtimeAction(R.string.daily_finish).performSemanticsAction(SemanticsActions.OnClick)
        harness.state.value = content.copy(load = DailyLoadState.Loading)
        val history = composeTestRule.onNodeWithContentDescription(string(R.string.daily_next_day))
        history.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        harness.state.value =
            content.copy(load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)))
        history.assertIsFocused()
        assertEquals(listOf(DailyAction.FinishActivity, DailyAction.FinishActivity), actions)
    }

    @Test
    fun dateChangesDiscardRuntimeFocusOwnershipBeforeTerminalPublication() {
        val content = daily(DailyActive.Activity(activity("Changed date", TimeTrackingMode.STOPWATCH)), null)
        val actions = mutableListOf<DailyAction>()
        val harness = screen(content, actions)
        keyboard.enter()
        runtimeAction(R.string.daily_finish)
            .revealInViewport()
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .assertIsFocused()
        val changed =
            content.copy(
                selectedDate = content.selectedDate.plusDays(1),
                dateRelation = DailyDateRelation.FUTURE,
                load = DailyLoadState.Loading,
            )
        harness.state.value = changed
        composeTestRule.waitForIdle()
        // Removing Finish can trigger native fallback during Loading. Establish the
        // user's surviving focus before publishing terminal data; that focus must stay.
        val history = composeTestRule.onNodeWithContentDescription(string(R.string.daily_next_day))
        history.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        harness.state.value =
            changed.copy(load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)))
        history.assertIsFocused()
        harness.state.value =
            content.copy(load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)))
        history.assertIsFocused()
        assertTrue(actions.isEmpty())
    }

    @Test
    fun terminalSequenceRemovalPreservesNavigationFocusAndRecoversRuntimeFocus() {
        val actions = mutableListOf<DailyAction>()
        val scenarios =
            listOf(
                daily(waitingSequence().active(), null) to R.string.daily_start_next,
                daily(singleStepSequence(snapshot("Terminal timer", TimeTrackingMode.TIMER)).active(), null) to
                    R.string.daily_pause,
            )
        val harness = screen(scenarios.first().first, actions)
        keyboard.enter()
        for ((content, control) in scenarios) {
            val terminal =
                content.copy(
                    load = DailyLoadState.Empty(DailyRead(emptyList(), emptyList(), emptyList(), null)),
                )
            harness.state.value = content
            val history = composeTestRule.onNodeWithContentDescription(string(R.string.daily_next_day))
            history.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            harness.state.value = terminal
            history.assertIsFocused()
            harness.state.value = content
            runtimeAction(control).revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
            harness.state.value = terminal
            composeTestRule.onNodeWithContentDescription(string(R.string.daily_previous_day)).assertIsFocused()
            runtimeAction(control).assertDoesNotExist()
            assertTrue(actions.isEmpty())
        }
    }

    @Test
    fun duplicatePlanActionsRemainDistinctLocalizedAndDispatchOnlyTheirOriginalIdentity() {
        val frozen = plan("Shared frozen")
        val week = LocalDate.parse("2026-08-17")
        val entries =
            listOf(
                frozen,
                frozen.copy(sourceState = PlanSourceState.CHANGED),
                frozen.copy(sourceState = PlanSourceState.ARCHIVED),
                frozen.copy(sourceState = PlanSourceState.UNAVAILABLE),
                plan("Shared frozen", PlanTarget.ExactDay(at, null), exactTime = LocalTime.NOON),
                plan("Shared frozen", PlanTarget.Week(week)),
                sequencePlan("Shared frozen", week).let { it.copy(plan = it.plan.copy(target = frozen.plan.target)) },
                plan("Shared frozen", mode = TimeTrackingMode.NO_LIVE_TRACKING),
                plan("Shared frozen", mode = TimeTrackingMode.NO_LIVE_TRACKING),
            ).mapIndexed { index, row -> row.copy(plan = row.plan.copy(id = PlanEntryId("distinct-$index"))) }
        val ineligible =
            listOf(
                plan("Engaged duplicate", engaged = true),
                plan("Fulfilled duplicate", status = PlanEntryStatus.FULFILLED),
                plan("Cancelled duplicate", status = PlanEntryStatus.CANCELLED),
            )
        val executions = mutableListOf<PlanActionIdentity>()
        val locale = mutableStateOf(Locale.US)
        val rows = mutableStateOf(entries + ineligible)
        val selectedDate = mutableStateOf(LocalDate.parse("2026-08-20"))
        composeTestRule.setContent {
            val configuration =
                android.content.res
                    .Configuration(
                        LocalConfiguration.current,
                    ).apply { setLocale(locale.value) }
            val context = composeTestRule.activity.createConfigurationContext(configuration)
            CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides configuration) {
                LifeTracingTheme {
                    DailyScreen(
                        state(
                            DailyDateRelation.TODAY,
                            DailyRead(rows.value, emptyList(), emptyList(), null),
                            selectedDate.value,
                        ),
                        {},
                        onExecutePlan = executions::add,
                    )
                }
            }
        }
        keyboard.enter()
        for (language in listOf(Locale.US, Locale.forLanguageTag("ru"))) {
            composeTestRule.runOnIdle { locale.value = language }
            val names =
                entries.map { row ->
                    composeTestRule
                        .onNodeWithTag("daily-plan-action-${row.plan.id.value}")
                        .fetchSemanticsNode()
                        .config[SemanticsProperties.ContentDescription]
                        .single()
                }
            assertEquals(names.size, names.toSet().size)
            val floating =
                localizedString(
                    language,
                    R.string.plan_execution_day,
                    localizedDate((frozen.plan.target as PlanTarget.FloatingDay).date, language),
                )
            val base =
                localizedString(
                    language,
                    R.string.plan_execution_action_context,
                    localizedString(
                        language,
                        R.string.plan_execution_action,
                        "Shared frozen",
                        localizedString(language, R.string.plan_start_action),
                    ),
                    localizedString(language, R.string.plan_execution_activity_kind),
                    floating,
                )
            for (index in 0..3) {
                assertEquals(
                    localizedString(
                        language,
                        R.string.plan_execution_action_ordinal,
                        base,
                        index + 1,
                        4,
                    ),
                    names[index],
                )
            }
            assertTrue(
                names[5].contains(
                    localizedString(language, R.string.plan_execution_week, localizedDate(week, language)),
                ),
            )
            assertTrue(!names[4].contains("UTC"))
            names.forEachIndexed { index, name ->
                assertTrue(name.contains("Shared frozen"))
                val node = composeTestRule.onNodeWithContentDescription(name)
                for (unmerged in listOf(false, true)) {
                    composeTestRule
                        .onAllNodes(
                            hasContentDescription(name) and hasClickAction(),
                            useUnmergedTree = unmerged,
                        ).assertCountEquals(1)
                }
                val kind =
                    if (index == 6) {
                        R.string.plan_execution_sequence
                    } else {
                        R.string.plan_execution_activity_kind
                    }
                val operation = if (index >= 7) R.string.plan_complete_action else R.string.plan_start_action
                assertTrue(name.contains(localizedString(language, kind)))
                assertTrue(name.contains(localizedString(language, operation)))
                assertTrue(!name.contains(entries[index].plan.id.value))
                node.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                assertTrue(executions.isEmpty())
                node.performSemanticsAction(SemanticsActions.OnClick)
                assertEquals(listOf(entries[index].plan.actionIdentity()), executions)
                executions.clear()
            }
            ineligible.forEach {
                composeTestRule
                    .onNodeWithTag(
                        "daily-plan-action-${it.plan.id.value}",
                    ).assertDoesNotExist()
            }
        }
        val oldName =
            composeTestRule
                .onNodeWithTag("daily-plan-action-distinct-0")
                .fetchSemanticsNode()
                .config[SemanticsProperties.ContentDescription]
                .single()
        composeTestRule.runOnIdle {
            selectedDate.value = week.plusDays(7)
            rows.value =
                listOf(
                    entries.first().copy(
                        plan = entries.first().plan.copy(target = PlanTarget.FloatingDay(week.plusDays(7))),
                    ),
                )
        }
        composeTestRule.onNodeWithContentDescription(oldName).assertDoesNotExist()
        val refreshed =
            composeTestRule
                .onNodeWithTag(
                    "daily-plan-action-distinct-0",
                ).fetchSemanticsNode()
                .config[SemanticsProperties.ContentDescription]
                .single()
        assertTrue(refreshed.contains(localizedDate(week.plusDays(7), Locale.forLanguageTag("ru"))))
    }

    private fun activateScaledControls(
        locale: Locale,
        controls: List<Int>,
    ) {
        for (control in controls) {
            val label = localizedString(locale, control)
            val node = composeTestRule.onNode(hasText(label) and hasClickAction())
            node.revealInViewport().assertIsDisplayed()
            val touch = node.fetchSemanticsNode().touchBoundsInRoot
            val minimumPx = 48 * composeTestRule.activity.resources.displayMetrics.density
            assertTrue("Touch height must be at least 48 Android dp", touch.height >= minimumPx - 1)
            assertTrue("Touch width must be at least 48 Android dp", touch.width >= minimumPx - 1)
            node.performSemanticsAction(SemanticsActions.OnClick)
            assertSingleLabeledAction(label)
        }
        if (controls.size == 2) {
            val first =
                composeTestRule
                    .onNode(hasText(localizedString(locale, controls[0])) and hasClickAction())
                    .getUnclippedBoundsInRoot()
            val second =
                composeTestRule
                    .onNode(hasText(localizedString(locale, controls[1])) and hasClickAction())
                    .getUnclippedBoundsInRoot()
            assertTrue("Runtime targets must not overlap", first.bottom <= second.top || first.right <= second.left)
        }
    }

    private fun assertSingleLabeledAction(label: String) {
        composeTestRule.onAllNodes(hasText(label) and hasClickAction()).assertCountEquals(1)
        composeTestRule.onAllNodes(hasText(label), useUnmergedTree = true).assertCountEquals(1)
    }

    private fun runtimeAction(resource: Int) = composeTestRule.onNode(hasText(string(resource)) and hasClickAction())

    private fun spokenSeconds(
        seconds: Int,
        showSeconds: Boolean = true,
    ) = composeTestRule.activity.resources.spokenDuration(Duration.ofSeconds(seconds.toLong()), showSeconds)

    private fun assertNoAnnouncingAncestor(node: androidx.compose.ui.semantics.SemanticsNode) {
        var current: androidx.compose.ui.semantics.SemanticsNode? = node
        while (current != null) {
            assertTrue(
                "Timer or ancestor must not announce ticks",
                !current.config.contains(SemanticsProperties.LiveRegion),
            )
            current = current.parent
        }
    }

    private fun screen(
        state: DailyPresentationState,
        actions: MutableList<DailyAction> = mutableListOf(),
        tick: Long? = null,
        expanded: MutableList<SequenceExecutionId> = mutableListOf(),
        planExecutions: MutableList<PlanActionIdentity> = mutableListOf(),
    ): ScreenHarness {
        val stateHolder = mutableStateOf(state)
        val tickHolder = mutableLongStateOf(tick ?: 0)
        val visibleHolder = mutableStateOf(true)
        composeTestRule.setContent {
            LifeTracingTheme {
                DailyScreen(
                    stateHolder.value,
                    actions::add,
                    tickHolder.value.takeIf { tick != null },
                    onExpandSequence = expanded::add,
                    onExecutePlan = planExecutions::add,
                    isRouteVisible = visibleHolder.value,
                )
            }
        }
        return ScreenHarness(stateHolder, tickHolder, visibleHolder)
    }

    private data class ScreenHarness(
        val state: androidx.compose.runtime.MutableState<DailyPresentationState>,
        val tick: androidx.compose.runtime.MutableLongState,
        val visible: androidx.compose.runtime.MutableState<Boolean>,
    )

    private fun presentation(
        selectedDate: LocalDate,
        relation: DailyDateRelation,
        load: DailyLoadState,
    ) = DailyPresentationState(selectedDate, relation, load)

    private fun state(
        relation: DailyDateRelation,
        daily: DailyRead,
        selectedDate: LocalDate = LocalDate.parse("2026-08-20"),
    ) = DailyPresentationState(selectedDate, relation, DailyLoadState.Content(daily))

    private fun daily(
        active: DailyActive,
        baseline: RuntimeDisplayBaseline?,
    ) = DailyPresentationState(
        LocalDate.parse("2026-08-20"),
        DailyDateRelation.TODAY,
        DailyLoadState.Content(DailyRead(emptyList(), emptyList(), emptyList(), active)),
        runtimeDisplayBaseline = baseline,
    )

    private fun activity(
        name: String,
        mode: TimeTrackingMode,
        zeroBehavior: TimerZeroBehavior = TimerZeroBehavior.FINISH,
        pausedAtSeconds: Long? = null,
        showSeconds: Boolean = true,
    ): ActiveActivityRuntime {
        val snapshot = snapshot(name, mode, zeroBehavior, showSeconds = showSeconds)
        var execution =
            ActivityExecutionFactory {
                ActivityExecutionId(
                    name,
                )
            }.startTimed(snapshot, at, at, ZoneOffset.UTC)
        if (pausedAtSeconds != null) {
            execution =
                ActivityExecutionTransitions.pause(
                    execution,
                    ActivityExecutionPauseId("pause-$name"),
                    instant(pausedAtSeconds),
                )
        }
        ActivityExecutionValidator.requireValid(execution, snapshot)
        val session =
            ActiveSession(
                ActiveSessionKind.ACTIVITY,
                if (pausedAtSeconds == null) ActiveSessionState.RUNNING else ActiveSessionState.PAUSED,
                execution.id,
                null,
                execution.updatedAt,
            )
        ActiveSessionValidator.requireValid(session)
        return ActiveActivityRuntime(session, execution, snapshot)
    }

    private fun snapshot(
        name: String,
        mode: TimeTrackingMode = TimeTrackingMode.STOPWATCH,
        zeroBehavior: TimerZeroBehavior = TimerZeroBehavior.FINISH,
        timerSeconds: Long = 5,
        showSeconds: Boolean = true,
    ) = ActivityConfigSnapshot(
        ActivitySnapshotId(name),
        name,
        null,
        mode,
        if (mode == TimeTrackingMode.TIMER) Duration.ofSeconds(timerSeconds) else null,
        null,
        null,
        null,
        false,
        at,
        ActivityTemplateSettings(showSeconds = showSeconds, timerZeroBehavior = zeroBehavior),
    )

    private fun plan(
        title: String,
        target: PlanTarget = PlanTarget.FloatingDay(LocalDate.parse("2026-08-19")),
        status: PlanEntryStatus = PlanEntryStatus.PLANNED,
        exactTime: LocalTime? = null,
        sourceState: PlanSourceState = PlanSourceState.CURRENT,
        engaged: Boolean = false,
        overdue: Boolean = false,
        mode: TimeTrackingMode = TimeTrackingMode.STOPWATCH,
    ): DailyPlan {
        val snapshot = snapshot(title, mode)
        val plan =
            PlanEntry(
                PlanEntryId(title),
                PlanTrackableKind.ACTIVITY,
                null,
                null,
                null,
                snapshot.id,
                null,
                target,
                status,
                null,
                null,
                at,
                at,
                null,
                if (status == PlanEntryStatus.FULFILLED) at else null,
            )
        return DailyPlan(
            plan,
            LocalDate.parse("2026-08-19"),
            exactTime,
            DailyPlanSnapshot.Activity(snapshot),
            sourceState,
            engaged,
            overdue,
        )
    }

    private fun sequencePlan(
        title: String,
        weekStart: LocalDate,
    ): DailyPlan {
        val snapshotId = SequenceSnapshotId(title)
        val plan =
            PlanEntry(
                PlanEntryId(title),
                PlanTrackableKind.SEQUENCE,
                null,
                null,
                null,
                null,
                snapshotId,
                PlanTarget.Week(weekStart),
                PlanEntryStatus.PLANNED,
                null,
                null,
                at,
                at,
                null,
                null,
            )
        return DailyPlan(
            plan,
            LocalDate.parse("2026-08-19"),
            null,
            DailyPlanSnapshot.Sequence(
                com.alexandr5476.lifetracing.domain.DailySequencePlanMetadata(
                    snapshotId,
                    title,
                    null,
                    null,
                    null,
                ),
            ),
            PlanSourceState.UNAVAILABLE,
            false,
            false,
        )
    }

    private fun completedActivity(
        title: String,
        duration: Duration?,
        mode: TimeTrackingMode = TimeTrackingMode.STOPWATCH,
    ): CompletedActivityHistoryRoot =
        CompletedActivityHistoryRoot(
            ActivityExecutionId(title),
            ActivitySnapshotId(title),
            LocalDate.parse("2026-08-20"),
            instant(600),
            at.takeIf { mode != TimeTrackingMode.NO_LIVE_TRACKING },
            duration,
            null,
            title,
            null,
            mode,
            null,
            java.time.ZoneOffset.UTC,
            null,
        )

    private fun completedSequence(
        title: String,
        status: SequenceExecutionStatus,
    ): CompletedSequenceHistoryRoot {
        val startOffset = if (status == SequenceExecutionStatus.COMPLETED) 100L else 200L
        val active =
            if (status == SequenceExecutionStatus.COMPLETED) {
                Duration.ofMinutes(4)
            } else {
                Duration.ofMinutes(3)
            }
        return CompletedSequenceHistoryRoot(
            SequenceExecutionId(title),
            SequenceSnapshotId(title),
            LocalDate.parse("2026-08-20"),
            instant(startOffset + 600),
            instant(startOffset),
            status,
            active,
            Duration.ofMinutes(10).minus(active),
            Duration.ofMinutes(10),
            null,
            title,
            null,
            java.time.ZoneOffset.UTC,
            null,
        )
    }

    private fun stopwatchAfterPriorStep(paused: Boolean): SequenceFixture {
        val first = snapshot("Prior timer", TimeTrackingMode.TIMER, timerSeconds = 10)
        val second = snapshot("Current stopwatch")
        var fixture = sequenceFixture(listOf(first, second), countdownSeconds = 0)
        fixture =
            fixture.copy(
                state = fixture.engine.reconcile(fixture.state, fixture.snapshot, fixture.activities, instant(10)),
            )
        if (paused) {
            fixture =
                fixture.copy(
                    state = fixture.engine.pause(fixture.state, instant(12), fixture.snapshot, fixture.activities),
                )
        }
        return fixture
    }

    private fun singleStepSequence(activity: ActivityConfigSnapshot): SequenceFixture =
        sequenceFixture(listOf(activity), countdownSeconds = 0)

    private fun waitingSequence(): SequenceFixture {
        val first = snapshot("Waiting first")
        val next = snapshot("Waiting next")
        var fixture = sequenceFixture(listOf(first, next), countdownSeconds = 0, autoAdvance = false)
        fixture =
            fixture.copy(
                state =
                    fixture.engine.completeCurrent(
                        fixture.state,
                        requireNotNull(fixture.state.execution.currentOccurrenceId),
                        instant(1),
                        fixture.snapshot,
                        fixture.activities,
                    ),
            )
        return fixture
    }

    private fun countdownSequence(
        paused: Boolean,
        nextName: String = "Countdown next",
    ): SequenceFixture {
        val first = snapshot("Countdown first", TimeTrackingMode.TIMER)
        val next = snapshot(nextName)
        var fixture = sequenceFixture(listOf(first, next), countdownSeconds = 5)
        fixture =
            fixture.copy(
                state = fixture.engine.reconcile(fixture.state, fixture.snapshot, fixture.activities, instant(5)),
            )
        if (paused) {
            fixture =
                fixture.copy(
                    state = fixture.engine.pause(fixture.state, instant(7), fixture.snapshot, fixture.activities),
                )
        }
        return fixture
    }

    private fun sequenceFixture(
        activities: List<ActivityConfigSnapshot>,
        countdownSeconds: Long,
        autoAdvance: Boolean = true,
    ): SequenceFixture {
        var occurrenceId = 0
        var childId = 0
        var pauseId = 0
        var intervalId = 0
        val engine =
            SequenceRuntimeEngine(
                SequenceExecutionFactory(
                    { SequenceExecutionId("sequence-execution") },
                    RuntimeOccurrenceMaterializer { SequenceOccurrenceId("occurrence-${++occurrenceId}") },
                ),
                ActivityExecutionFactory { ActivityExecutionId("child-${++childId}") },
                { ActivityExecutionPauseId("child-pause-${++pauseId}") },
                { SequenceIntervalId("interval-${++intervalId}") },
                { SequenceOccurrenceId("occurrence-${++occurrenceId}") },
            )
        val snapshot =
            SequenceConfigSnapshot(
                SequenceSnapshotId("sequence"),
                "Sequence",
                null,
                null,
                null,
                null,
                at,
                SequenceSnapshotSettings(
                    autoAdvance,
                    Duration.ZERO,
                    Duration.ofSeconds(countdownSeconds),
                    true,
                    true,
                    false,
                    true,
                    true,
                    NoLiveTimeAccounting.ACTIVE,
                ),
                nodes =
                    activities.mapIndexed { index, activity ->
                        SequenceSnapshotActivityStep(
                            SequenceSnapshotNodeId("step-$index"),
                            index,
                            activity.id,
                        )
                    },
            )
        val activityMap = activities.associateBy(ActivityConfigSnapshot::id)
        return SequenceFixture(
            engine,
            snapshot,
            activityMap,
            engine.start(snapshot, activityMap, at, at, ZoneOffset.UTC),
        )
    }

    private data class SequenceFixture(
        val engine: SequenceRuntimeEngine,
        val snapshot: SequenceConfigSnapshot,
        val activities: Map<ActivitySnapshotId, ActivityConfigSnapshot>,
        val state: SequenceRuntimeState,
    ) {
        fun active(): DailyActive.Sequence {
            SequenceExecutionValidator.requireValid(state.execution, snapshot)
            state.children.forEach { (occurrenceId, child) ->
                val occurrence = state.execution.occurrences.single { it.id == occurrenceId }
                ActivityExecutionValidator.requireValid(child, activities.getValue(occurrence.activitySnapshotId))
            }
            val current = state.execution.currentOccurrenceId
            val open = state.execution.intervals.single { it.endedAt == null }
            val presentationState =
                when {
                    state.execution.status == SequenceExecutionStatus.PAUSED && current != null ->
                        DailyActiveSequenceState.PAUSED_CURRENT
                    state.execution.status == SequenceExecutionStatus.PAUSED ->
                        DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN
                    current != null -> DailyActiveSequenceState.RUNNING_CURRENT
                    open.kind == SequenceIntervalKind.IMPLICIT_IDLE -> DailyActiveSequenceState.WAITING_NEXT
                    else -> DailyActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN
                }
            val sessionState =
                when (presentationState) {
                    DailyActiveSequenceState.PAUSED_CURRENT,
                    DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN,
                    -> ActiveSessionState.PAUSED
                    DailyActiveSequenceState.WAITING_NEXT -> ActiveSessionState.WAITING_NEXT
                    else -> ActiveSessionState.RUNNING
                }
            val session =
                ActiveSession(
                    ActiveSessionKind.SEQUENCE,
                    sessionState,
                    null,
                    state.execution.id,
                    state.execution.updatedAt,
                )
            ActiveSessionValidator.requireValid(session)
            val next =
                state.execution.occurrences
                    .filter { it.status == RuntimeOccurrenceStatus.NOT_STARTED }
                    .minByOrNull { it.runtimePosition }
            val runtime =
                ActiveSequenceRuntime(
                    session,
                    state.execution,
                    snapshot,
                    activities,
                    state.currentChild,
                    next?.id.takeIf {
                        presentationState == DailyActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN ||
                            presentationState == DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN
                    },
                )

            fun view(occurrenceId: SequenceOccurrenceId?): DailySequenceOccurrence? =
                occurrenceId?.let { id ->
                    val occurrence = state.execution.occurrences.single { it.id == id }
                    DailySequenceOccurrence(
                        occurrence,
                        activities.getValue(occurrence.activitySnapshotId),
                        NextRuntimeDeadlineResolver.effectiveSettings(runtime, occurrence),
                    )
                }
            val completed =
                state.children
                    .mapNotNull { (id, child) ->
                        child.completedAt?.let { end ->
                            id to
                                RecordedTime(
                                    child.startedAt,
                                    end,
                                    child.originalZoneId,
                                    child.endZoneId,
                                    child.activeDuration,
                                )
                        }
                    }.toMap()
            return DailyActive.Sequence(runtime, presentationState, view(current), view(next?.id), completed)
        }
    }

    private fun baseline(
        runtime: com.alexandr5476.lifetracing.domain.ActiveRuntime,
        observedAtSeconds: Long,
    ): RuntimeDisplayBaseline =
        RuntimeDisplayBaseline
            .capture(
                runtime,
                WallMonotonicAnchor(instant(observedAtSeconds), observedAtSeconds * 1_000),
                observedAtSeconds * 1_000,
            ).also { require(it.matches(runtime)) }

    private fun assertSectionAbove(
        first: String,
        second: String,
    ) {
        val firstTop = composeTestRule.onNodeWithText(first).getUnclippedBoundsInRoot().top
        val secondTop = composeTestRule.onNodeWithText(second).getUnclippedBoundsInRoot().top
        assertTrue("Expected $first above $second", firstTop < secondTop)
    }

    private fun historyRange(
        root: CompletedActivityHistoryRoot,
        locale: Locale = effectiveLocale(),
    ): String = localizedTime(requireNotNull(root.startedAt), locale) + "–" + localizedTime(root.completedAt, locale)

    private fun assertDailyFormatting(
        locale: Locale,
        selectedDate: LocalDate,
        weekStart: LocalDate,
        exactTime: LocalTime,
        noLive: CompletedActivityHistoryRoot,
        timed: CompletedActivityHistoryRoot,
    ) {
        composeTestRule
            .onNodeWithContentDescription(
                localizedString(locale, R.string.daily_date_today, localizedDate(selectedDate, locale)),
            ).revealInViewport()
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(localizedString(locale, R.string.daily_week_of, weekDate(weekStart, locale)))
            .revealInViewport()
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(localizedString(locale, R.string.plan_exact_at, localizedTime(exactTime, locale)))
            .revealInViewport()
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(
                localizedTime(noLive.completedAt, locale),
            ).revealInViewport()
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(
                historyRange(timed, locale),
            ).revealInViewport()
            .assertIsDisplayed()
    }

    private fun localizedDate(
        date: LocalDate,
        locale: Locale = effectiveLocale(),
    ): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(date)

    private fun weekDate(
        date: LocalDate,
        locale: Locale,
    ) = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date)

    private fun localizedTime(
        time: LocalTime,
        locale: Locale = effectiveLocale(),
    ): String = DateTimeFormatter.ofPattern("HH:mm", locale).format(time)

    private fun localizedTime(
        instant: Instant,
        locale: Locale = effectiveLocale(),
    ): String =
        DateTimeFormatter
            .ofPattern("HH:mm", locale)
            .format(instant.atZone(ZoneOffset.UTC))

    private fun effectiveLocale(): Locale = composeTestRule.activity.resources.configuration.locales[0]

    private fun durationText(seconds: Long): String =
        composeTestRule.activity.resources.durationLabel(java.time.Duration.ofSeconds(seconds))

    private fun instant(seconds: Long): Instant = at.plusSeconds(seconds)

    private fun string(
        id: Int,
        vararg arguments: Any,
    ): String = composeTestRule.activity.getString(id, *arguments)

    private fun localizedString(
        locale: Locale,
        id: Int,
        vararg arguments: Any,
    ): String {
        val configuration = android.content.res.Configuration(composeTestRule.activity.resources.configuration)
        configuration.setLocale(locale)
        return composeTestRule.activity.createConfigurationContext(configuration).getString(id, *arguments)
    }

    private companion object {
        val at: Instant = Instant.parse("2026-08-20T10:00:00Z")
        val emptyDaily = DailyRead(emptyList(), emptyList(), emptyList(), null)
    }
}
