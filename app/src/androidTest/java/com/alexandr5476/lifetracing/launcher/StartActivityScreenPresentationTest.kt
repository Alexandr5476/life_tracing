package com.alexandr5476.lifetracing.launcher

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityLaunchMainValue
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CategoryOption
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryContents
import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.assertTextFitsLayout
import com.alexandr5476.lifetracing.ui.durationLabel
import com.alexandr5476.lifetracing.ui.onLazyNode
import com.alexandr5476.lifetracing.ui.renderedTextLayout
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class StartActivityScreenPresentationTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val keyboardInput = KeyboardInputFixture(composeTestRule)

    @Test
    fun searchKeepsFocusWhenTypingAfterATap() {
        val interaction = StartActivityRouteInteraction()
        val found = trackable("Read").copy(timeTrackingMode = TimeTrackingMode.STOPWATCH)
        var state by mutableStateOf(homeState(emptyList()))
        lateinit var inputModes: InputModeManager
        composeTestRule.setContent {
            inputModes = LocalInputModeManager.current
            LifeTracingTheme {
                // Available space above a software keyboard in a compact, 320 dp wide window.
                Box(Modifier.width(320.dp).height(250.dp)) {
                    StartActivityScreen(state, { action ->
                        if (action is StartActivityAction.Search) {
                            state = state.copy(searchQuery = action.query, search = LauncherLoad.Content(listOf(found)))
                        }
                    }, interaction)
                }
            }
        }
        val field = composeTestRule.onNode(hasSetTextAction())
        field.performTouchInput { click() }.assertIsFocused()
        val window = composeTestRule.activity.window.decorView

        fun keyboardVisible() =
            composeTestRule.runOnIdle {
                ViewCompat.getRootWindowInsets(window)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
        composeTestRule.waitUntil(5_000) { keyboardVisible() }
        composeTestRule.runOnIdle { inputModes.requestInputMode(InputMode.Keyboard) }
        field.assertIsFocused().performTextInput("Read")
        composeTestRule.runOnIdle { assertEquals("Read", state.searchQuery) }
        val label = composeTestRule.activity.getString(R.string.creation_start_named, found.name)
        val play = composeTestRule.onNodeWithContentDescription(label).assertIsDisplayed()
        val bounds = play.fetchSemanticsNode().touchBoundsInRoot
        val minimum = 48 * composeTestRule.activity.resources.displayMetrics.density - 1
        assertTrue("First result under the creation actions: $bounds", bounds.height >= minimum)
        field.assertIsFocused()
        keyboardInput.closeKeyboard(field)
        composeTestRule.waitUntil(5_000) { !keyboardVisible() }
        field.assertTextContains("Read")
        composeTestRule.onNodeWithTag("launcher-create-template").assertIsDisplayed()
        composeTestRule.onNodeWithTag("launcher-create-sequence").assertIsDisplayed()
    }

    @Test
    fun emptyLauncherOffersBothCreationEditorsInItsFooter() {
        var activities = 0
        var sequences = 0
        val state = StartActivityState(home = LauncherLoad.Content(LauncherHome(emptyList(), emptyList(), false)))
        val interaction = StartActivityRouteInteraction()
        composeTestRule.setContent {
            LifeTracingTheme {
                StartActivityScreen(
                    state,
                    {},
                    interaction,
                    onCreateTemplate = { activities++ },
                    onCreateSequence = { sequences++ },
                )
            }
        }
        composeTestRule.onNodeWithText(text(R.string.launcher_browse_open)).assertDoesNotExist()
        composeTestRule.onNodeWithTag("launcher-create-template").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("launcher-create-sequence").assertIsDisplayed().performClick()
        composeTestRule.runOnIdle {
            assertEquals(1, activities)
            assertEquals(1, sequences)
        }
    }

    @Test
    fun launcherHeadingsAndOneOffSelectedModeExposeNativeSemantics() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        var state by mutableStateOf(homeState(emptyList(), emptyList()))
        composeTestRule.setContent {
            LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) }
        }
        listOf(R.string.launcher_title, R.string.launcher_recent, R.string.library_pinned).forEach { id ->
            composeTestRule.onNodeWithText(text(id)).assertDoesNotExist()
        }
        composeTestRule.onNodeWithText(text(R.string.launcher_browse)).assertDoesNotExist()
        composeTestRule.onNodeWithText(text(R.string.manual_history_title)).assertDoesNotExist()
        state = state.copy(oneOff = OneOffDraft(name = "One off", mode = TimeTrackingMode.TIMER))
        composeTestRule
            .onLazyNode(
                hasText(text(R.string.launcher_one_off_timer)) and
                    SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
            ).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.EditOneOffMode(TimeTrackingMode.TIMER), actions.single())
        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_one_off_stopwatch)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
    }

    @Test
    fun oneOffTimerValidationRequiresPositiveDurationBeforeAnAttempt() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        var state by mutableStateOf(homeState(recent = listOf(trackable("Sequence", sequence = true))))
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }

        fun fieldError(tag: String): String {
            val input = composeTestRule.onLazyNode(hasTestTag(tag)).assertIsDisplayed()
            val message = input.fetchSemanticsNode().config[SemanticsProperties.Error]
            composeTestRule.onNodeWithText(message, useUnmergedTree = true).assertIsDisplayed()
            return message
        }

        state = state.copy(oneOff = OneOffDraft())
        val nameError = fieldError("launcher-one-off-name")
        composeTestRule.onLazyNode(hasTestTag("launcher-one-off-execute")).assertIsNotEnabled()
        state = state.copy(oneOff = OneOffDraft(name = "Run", mode = TimeTrackingMode.TIMER))
        val timerError = fieldError("launcher-one-off-timer")
        assertTrue(nameError != timerError)
        composeTestRule.onNodeWithText(nameError).assertDoesNotExist()
        composeTestRule.onLazyNode(hasTestTag("launcher-one-off-execute")).assertIsNotEnabled()
        state = state.copy(oneOff = OneOffDraft(name = "Run", mode = TimeTrackingMode.TIMER, timerMinutes = "5"))
        composeTestRule.onNodeWithText(timerError).assertDoesNotExist()
        composeTestRule.onLazyNode(hasTestTag("launcher-one-off-execute")).assertIsEnabled()
        composeTestRule.onLazyNode(hasTestTag("launcher-one-off-execute")).performClick()
        assertEquals(StartActivityAction.ExecuteOneOff, actions.last())
        state = state.copy(command = LauncherCommandState.Conflict("active"))
        composeTestRule.onLazyNode(hasTestTag("live-switch-confirm")).performClick()
        assertEquals(StartActivityAction.ConfirmSwitch(null), actions.last())
    }

    @Test
    fun immediateSelectionUsesOneSelectThenLaunchWithoutConfirmation() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val recent = trackable("Recent Activity")
        var state by mutableStateOf(homeState(recent = listOf(recent)))
        var hostGeneration by mutableIntStateOf(0)
        composeTestRule.setContent {
            key(hostGeneration) {
                LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) }
            }
        }

        composeTestRule.onNodeWithText("Recent Activity").performClick()
        assertEquals(listOf(StartActivityAction.Select(recent.id)), actions)

        state = state.copy(selected = LauncherLoad.Loading)
        hostGeneration++
        state =
            state.copy(
                selected =
                    LauncherLoad.Content(
                        activityTarget(trackable("Wrong").id, mode = TimeTrackingMode.STOPWATCH),
                    ),
            )
        composeTestRule.runOnIdle {
            assertFalse(actions.any { it is StartActivityAction.Launch })
        }
        state = state.copy(selected = LauncherLoad.Failure("failed"))
        hostGeneration++
        composeTestRule.onNodeWithText(text(com.alexandr5476.lifetracing.R.string.launcher_retry)).performClick()
        assertEquals(StartActivityAction.Retry, actions.last())
        state =
            state.copy(
                selected = LauncherLoad.Content(activityTarget(recent.id, mode = TimeTrackingMode.STOPWATCH)),
            )
        composeTestRule.runOnIdle {
            assertEquals(
                1,
                actions.count { it is StartActivityAction.Launch },
            )
        }
        hostGeneration++
        composeTestRule.runOnIdle { assertEquals(1, actions.count { it is StartActivityAction.Launch }) }
    }

    @Test
    fun catalogLoadingFailureEmptySearchBrowseAndMixedRowsAreVisibleAndActionable() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        var state by mutableStateOf(StartActivityState())
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }

        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_loading)))
            .assertIsDisplayed()
        state = state.copy(home = LauncherLoad.Failure("failed"))
        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_home_failure)))
            .assertIsDisplayed()
        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_retry)))
            .performClick()
        assertEquals(StartActivityAction.Retry, actions.last())

        state = state.copy(home = LauncherLoad.Content(LauncherHome(emptyList(), emptyList())))
        composeTestRule
            .onNodeWithText(text(R.string.launcher_recent_empty))
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithText(text(R.string.launcher_pinned_empty))
            .assertDoesNotExist()

        val activity = trackable("Mixed activity")
        val sequence = trackable("Mixed sequence", sequence = true)
        state =
            state.copy(
                home = LauncherLoad.Content(LauncherHome(listOf(activity, sequence), emptyList())),
                search = LauncherLoad.Loading,
                browse = LauncherLoad.Loading,
            )
        composeTestRule
            .onLazyNode(hasText("Mixed activity"))
            .assertIsDisplayed()
        composeTestRule
            .onLazyNode(hasText("Mixed sequence"))
            .assertIsDisplayed()
        composeTestRule
            .onAllNodesWithText(
                text(R.string.library_activity),
            ).assertCountEquals(1)
        composeTestRule
            .onAllNodesWithText(
                text(R.string.library_sequence),
            ).assertCountEquals(1)
        composeTestRule
            .onNodeWithText(text(R.string.launcher_recent_empty))
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithText(text(R.string.launcher_pinned_empty))
            .assertDoesNotExist()
        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_search_loading)))
            .assertIsDisplayed()
        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_browse_loading)))
            .revealInViewport()
            .assertIsDisplayed()

        state = state.copy(searchQuery = "result", search = LauncherLoad.Content(listOf(trackable("Search result"))))
        composeTestRule.onNodeWithText(text(R.string.launcher_recent)).assertDoesNotExist()
        composeTestRule.onNodeWithText(text(R.string.launcher_browse)).assertDoesNotExist()
        composeTestRule.onNodeWithTag("launcher-create-sequence").assertIsDisplayed()
        composeTestRule
            .onLazyNode(hasText("Search result"))
            .assertIsDisplayed()
        state = state.copy(search = LauncherLoad.Content(emptyList()), browse = LauncherLoad.Content(emptyContents()))
        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_search_empty)))
            .assertIsDisplayed()
        state = state.copy(searchQuery = "", search = LauncherLoad.Idle)
        composeTestRule.onNodeWithText(text(R.string.launcher_browse_empty)).assertDoesNotExist()

        state = state.copy(search = LauncherLoad.Failure("search"), browse = LauncherLoad.Failure("browse"))
        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_search_failure)))
            .assertIsDisplayed()
        composeTestRule
            .onLazyNode(hasText(text(R.string.launcher_browse_failure)))
            .revealInViewport()
            .assertIsDisplayed()
    }

    @Test
    fun browseRootNestedFolderTargetLoadingAndSequenceSelectionUseTheirExactIdentities() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        var routeBacks = 0
        val folder = Folder(FolderId("nested"), "Nested", null, Instant.EPOCH, Instant.EPOCH)
        val sequence = trackable("Run sequence", sequence = true)
        var state by mutableStateOf(homeState(recent = listOf(sequence), pinned = emptyList()))
        var hostGeneration by mutableIntStateOf(0)
        composeTestRule.setContent {
            key(hostGeneration) {
                LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) { routeBacks++ } }
            }
        }

        state = state.copy(browse = LauncherLoad.Content(LibraryContents(listOf(folder), emptyList(), emptyList())))
        composeTestRule.onLazyNode(hasText("Nested")).performClick()
        assertEquals(StartActivityAction.Browse(folder.id), actions.last())
        state = state.copy(browseFolderId = folder.id, browse = LauncherLoad.Content(emptyContents()))
        hostGeneration++
        composeTestRule.onLazyNode(hasText("Nested")).assertIsDisplayed()
        composeTestRule
            .onNodeWithText(text(com.alexandr5476.lifetracing.R.string.launcher_browse_open))
            .assertDoesNotExist()
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(StartActivityAction.Browse(null), actions.last())
        assertEquals(0, routeBacks)

        composeTestRule.onLazyNode(hasText("Run sequence")).performClick()
        assertEquals(StartActivityAction.Select(sequence.id), actions.last())
        state = state.copy(selected = LauncherLoad.Loading)
        hostGeneration++
        composeTestRule
            .onNodeWithText(
                text(com.alexandr5476.lifetracing.R.string.launcher_target_loading),
            ).assertIsDisplayed()
        state = state.copy(selected = LauncherLoad.Failure("target"))
        composeTestRule
            .onNodeWithText(
                text(com.alexandr5476.lifetracing.R.string.launcher_target_failure),
            ).assertIsDisplayed()
        composeTestRule.onNodeWithText(text(com.alexandr5476.lifetracing.R.string.launcher_retry)).performClick()
        assertEquals(StartActivityAction.Retry, actions.last())
        state = state.copy(selected = LauncherLoad.Content(sequenceTarget(sequence.id)))
        composeTestRule.runOnIdle { assertEquals(StartActivityAction.Launch(), actions.last()) }
    }

    @Test
    fun preflightConflictRejectedAndCommitStatesExposeOnlyTheirAcceptedActions() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        var state by mutableStateOf(homeState(recent = emptyList(), pinned = emptyList()))
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }

        state =
            state.copy(
                command =
                    LauncherCommandState.Preflight(
                        1,
                        LibraryTemplateId.Activity(ActivityTemplateId("activity")),
                        Duration.ofSeconds(5),
                        Instant.now(),
                        Instant.now().plusSeconds(5),
                    ),
            )
        composeTestRule.onNodeWithText(text(com.alexandr5476.lifetracing.R.string.launcher_cancel)).performClick()
        assertEquals(StartActivityAction.CancelPreflight, actions.last())

        state = state.copy(command = LauncherCommandState.Conflict("conflict"))
        composeTestRule
            .onNodeWithText(
                text(com.alexandr5476.lifetracing.R.string.launcher_switch_ended),
            ).assertIsDisplayed()
        composeTestRule.onNodeWithText(text(com.alexandr5476.lifetracing.R.string.launcher_cancel)).assertDoesNotExist()
        composeTestRule.onNodeWithText(text(R.string.launcher_retry)).assertDoesNotExist()
        composeTestRule.onLazyNode(hasTestTag("live-switch-confirm")).performClick()
        assertEquals(StartActivityAction.ConfirmSwitch(null), actions.last())

        state = state.copy(command = LauncherCommandState.Rejected("rejected"))
        composeTestRule
            .onNodeWithText(
                text(com.alexandr5476.lifetracing.R.string.launcher_rejected),
            ).assertIsDisplayed()
        state = state.copy(command = LauncherCommandState.Committing(1))
        composeTestRule
            .onNodeWithText(
                text(com.alexandr5476.lifetracing.R.string.launcher_committing),
            ).assertIsDisplayed()
    }

    @Test
    fun noLiveMainValueStaysCompactAndSearchStartsIdle() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val trackable = trackable("Count glasses")
        var state by mutableStateOf(homeState(recent = listOf(trackable)))
        var hostGeneration by mutableIntStateOf(0)
        composeTestRule.setContent {
            key(hostGeneration) {
                LifeTracingTheme {
                    StartActivityScreen(
                        state,
                        onAction = { action ->
                            actions.add(action)
                            // Mirror the controller's immediate feedback to the controlled search field.
                            if (action is StartActivityAction.Search) state = state.copy(searchQuery = action.query)
                        },
                        interaction = interaction,
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Count glasses").performClick()
        state =
            state.copy(
                selected =
                    LauncherLoad.Content(
                        activityTarget(
                            trackable.id,
                            mainValue =
                                ActivityLaunchMainValue(
                                    ActivityTemplateFieldId("water"),
                                    "Glasses",
                                    "cups",
                                    0,
                                    2_000,
                                ),
                        ),
                    ),
            )
        composeTestRule.onNodeWithText("Glasses cups").assertIsDisplayed()
        composeTestRule.onNodeWithText("Complete").assertIsDisplayed()
        composeTestRule.runOnIdle {
            assertFalse(actions.any { it is StartActivityAction.Launch })
        }

        val mainValueInput = composeTestRule.onNode(hasText("Glasses cups") and hasSetTextAction())
        mainValueInput.assertTextContains("2").performTextClearance()
        mainValueInput.performTextInput("-1.25")
        hostGeneration++
        composeTestRule.onNodeWithText("-1.25").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").performClick()
        hostGeneration++
        composeTestRule.onNodeWithText("Complete").assertDoesNotExist()
        val searchLabel = text(R.string.library_search_hint)
        val searchInput = composeTestRule.onLazyNode(hasContentDescription(searchLabel) and hasSetTextAction())
        searchInput.assertIsEnabled()
        composeTestRule.runOnIdle {
            assertFalse(actions.any { it is StartActivityAction.Search })
        }
        searchInput.performTextInput("wa")
        searchInput.assertTextContains("wa")
        searchInput.performTextInput("ter")
        searchInput.assertTextContains("water")
        composeTestRule.runOnIdle {
            assertEquals(
                listOf(StartActivityAction.Search("wa"), StartActivityAction.Search("water")),
                actions.filterIsInstance<StartActivityAction.Search>(),
            )
        }
    }

    @Test
    fun filteredPinnedSelectionAndDisclosureSurviveSearchAndRestorationWithoutLosingHiddenSlots() {
        val first = trackable("Walk")
        val other = trackable("Morning", sequence = true)
        val last = trackable("Read")
        val pinned = listOf(first, other, last)
        var state by mutableStateOf(homeState(emptyList(), pinned))
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val restoration = StateRestorationTester(composeTestRule)
        restoration.setContent {
            LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) }
        }
        val activities = composeTestRule.onNodeWithText(text(R.string.library_filter_activities))
        activities.performClick()
        composeTestRule.onNodeWithText(other.name).assertDoesNotExist()
        val heading = composeTestRule.onNodeWithText(text(R.string.library_pinned))
        heading.performClick()
        composeTestRule.onNodeWithText(first.name).assertDoesNotExist()
        composeTestRule.runOnIdle {
            state = state.copy(searchQuery = "r", search = LauncherLoad.Content(listOf(other, last, last)))
        }
        composeTestRule.onNodeWithText(last.name).assertIsDisplayed()
        composeTestRule.onNodeWithText(other.name).assertDoesNotExist()
        composeTestRule.runOnIdle { state = state.copy(searchQuery = "", search = LauncherLoad.Idle) }
        restoration.emulateSavedInstanceStateRestore()
        activities.assertIsSelected()
        composeTestRule.onNodeWithText(last.name).assertDoesNotExist()
        heading.performClick()
        composeTestRule.onNodeWithText(first.name).performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule.onNodeWithText(text(R.string.library_move_down)).performClick()
        assertEquals(listOf(StartActivityAction.ReorderPinned(listOf(last.id, other.id, first.id))), actions)
    }

    @Test
    fun roundedDefaultRemainsEnabledAndPinnedMoveUsesTheCompleteOrder() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val activity = trackable("Precise value")
        val sequence = trackable("Pinned sequence", sequence = true)
        val pinnedActivity = trackable("Pinned activity")
        var state by mutableStateOf(homeState(recent = listOf(activity), pinned = listOf(sequence, pinnedActivity)))
        composeTestRule.setContent {
            LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) }
        }

        composeTestRule.onNodeWithText(sequence.name).performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule
            .onNodeWithText(
                text(R.string.library_move_down),
            ).assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(StartActivityAction.ReorderPinned(listOf(pinnedActivity.id, sequence.id)), actions.single())
        state = state.copy(organizationInFlight = true)
        composeTestRule.onNodeWithText(pinnedActivity.name).assertIsNotEnabled()
        state = state.copy(organizationInFlight = false, organizationFailure = "failed")
        composeTestRule.onNodeWithText(text(R.string.launcher_pinned_failure)).assertIsDisplayed()
        composeTestRule.onNodeWithText(sequence.name).assertIsEnabled()
        assertEquals(
            sequence.name,
            composeTestRule
                .onAllNodes(hasText(sequence.name) or hasText(pinnedActivity.name))[0]
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .first()
                .text,
        )
        state =
            state.copy(
                home = LauncherLoad.Content(LauncherHome(listOf(activity), listOf(pinnedActivity, sequence))),
                organizationFailure = null,
            )
        composeTestRule.onNodeWithText(pinnedActivity.name).assertIsEnabled()

        composeTestRule.onNodeWithText("Precise value").performClick()
        state =
            state.copy(
                selected =
                    LauncherLoad.Content(
                        activityTarget(
                            activity.id,
                            mainValue =
                                ActivityLaunchMainValue(
                                    ActivityTemplateFieldId("precise"),
                                    "Value",
                                    null,
                                    2,
                                    1_234,
                                ),
                        ),
                    ),
            )
        composeTestRule.onNodeWithText("Complete").assertIsEnabled().performClick()
        composeTestRule.runOnIdle {
            assertEquals(StartActivityAction.Launch(), actions.last())
        }
    }

    @Test
    fun longPressOpensOnlyTheOrderMenuAndDismissalDoesNotWrite() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val first = trackable("Pinned sequence", sequence = true)
        val other = trackable("Pinned activity")
        composeTestRule.setContent {
            LifeTracingTheme {
                StartActivityScreen(homeState(emptyList(), listOf(first, other)), actions::add, interaction)
            }
        }
        composeTestRule.onNodeWithText(text(R.string.library_move_down)).assertDoesNotExist()
        composeTestRule.onNodeWithText(first.name).performTouchInput { longClick() }
        composeTestRule.onNodeWithText(text(R.string.library_move_down)).assertIsDisplayed()
        androidx.test.espresso.Espresso
            .pressBack()
        composeTestRule.onNodeWithText(text(R.string.library_move_down)).assertDoesNotExist()
        assertTrue(actions.isEmpty())
    }

    @Test
    fun russianElapsedLabelClearsTheStartPickerOnANarrowPhone() {
        val now = Instant.parse("2026-09-15T09:07:00Z")
        val target = sequenceTarget(LibraryTemplateId.Sequence(SequenceTemplateId("Утренняя зарядка")))
        val initial = SequenceStartDraft.initial(target, now, ZoneId.of("Europe/Moscow"))
        var draft by mutableStateOf(initial.withElapsed("7", now))
        val config =
            Configuration(composeTestRule.activity.resources.configuration).apply {
                setLocale(Locale.forLanguageTag("ru"))
                fontScale = 1.5f
            }
        val context = composeTestRule.activity.createConfigurationContext(config)
        val interaction = StartActivityRouteInteraction()
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides config,
                LocalDensity provides Density(2f, config.fontScale),
            ) {
                LifeTracingTheme {
                    Box(Modifier.width(320.dp)) {
                        StartActivityScreen(StartActivityState(sequenceOptions = draft), {}, interaction)
                    }
                }
            }
        }
        val picker = composeTestRule.onNodeWithTag("launcher-options-start").assertIsDisplayed()
        val elapsed =
            composeTestRule.onNodeWithText(
                context.getString(R.string.sequence_elapsed),
                useUnmergedTree = true,
            )
        elapsed.renderedTextLayout().assertTextFitsLayout()
        val pickerBottom = picker.getUnclippedBoundsInRoot().bottom
        val labelTop = elapsed.getUnclippedBoundsInRoot().top
        assertTrue("Elapsed label $labelTop overlaps start picker ending at $pickerBottom", labelTop >= pickerBottom)
        val elapsedInput = composeTestRule.onNodeWithTag("launcher-elapsed").assertTextContains("7")
        composeTestRule.onNodeWithTag("launcher-options-save").assertIsDisplayed()
        val invalid = initial.withElapsed("-", now)
        draft = invalid.reviewIssue(invalid.resolve(now, initial.zone), initial.zone)
        val message = context.getString(R.string.sequence_elapsed_invalid)
        elapsedInput.assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, message))
        composeTestRule.onNodeWithText(message, useUnmergedTree = true).revealInViewport().assertIsDisplayed()
        draft = initial.withElapsed("7", now)
        composeTestRule.onNodeWithText(message).assertDoesNotExist()
    }

    @Test
    fun secondaryStartOptionsOpensWithoutChangingOneActionPrimarySelection() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val activity = trackable("Options activity")
        val sequence = trackable("Sequence", sequence = true)
        var state by mutableStateOf(homeState(recent = listOf(activity, sequence)))
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }

        composeTestRule.onNodeWithTag("launcher-options-${activity.id.value}").performClick()
        assertEquals(listOf(StartActivityAction.OpenOptions(ActivityTemplateId(activity.id.value))), actions)
        assertFalse(actions.any { it is StartActivityAction.Launch })
        composeTestRule.onNodeWithTag("launcher-options-${sequence.id.value}").performClick()
        assertEquals(StartActivityAction.OpenOptions(sequence.id), actions.last())
        assertFalse(actions.any { it is StartActivityAction.Launch })

        val template =
            ActivityTemplate(
                ActivityTemplateId(activity.id.value),
                activity.name,
                null,
                TimeTrackingMode.STOPWATCH,
                null,
                StatisticsSeriesId("series"),
                1,
                Instant.parse("2026-08-20T10:00:00Z"),
                Instant.parse("2026-08-20T10:00:00Z"),
            )
        val draft = template.initialStartOptions(Instant.parse("2026-08-20T10:00:00Z"), ZoneOffset.UTC)
        val future = draft.copy(startedText = "2026-08-20T10:01")
        val invalid = future.validate(Instant.parse("2026-08-20T10:00:00Z"), ZoneOffset.UTC)
        val reviewed = future.reviewIssue(invalid as StartOptionsValidation.Invalid) { ZoneOffset.UTC }
        state = state.copy(options = LauncherLoad.Content(reviewed))
        val message = text(R.string.launcher_options_future_start)
        composeTestRule.onNodeWithTag("launcher-options-start").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.Error, message),
        )
        composeTestRule.onNodeWithText(message, useUnmergedTree = true).assertIsDisplayed()
        val target = Duration.ofSeconds(90)
        val resources = composeTestRule.activity.resources
        val goal = resources.getString(R.string.record_timer_target, resources.durationLabel(target))
        val spoken = resources.getString(R.string.record_timer_target, resources.spokenDuration(target))
        composeTestRule.onNodeWithText(goal).assertDoesNotExist()
        val timer = template.copy(timeTrackingMode = TimeTrackingMode.TIMER, timerTarget = target)
        state =
            state.copy(
                options = LauncherLoad.Content(draft.copy(template = timer, issue = StartOptionsIssue.EXPIRED_FINISH)),
            )
        composeTestRule.onNodeWithText(message).assertDoesNotExist()
        composeTestRule.onNode(hasText(goal) and hasContentDescription(spoken)).assertIsDisplayed()
        val submit = composeTestRule.onNodeWithTag("launcher-options-save")
        submit.assertIsDisplayed().assertIsEnabled().assert(hasText(text(R.string.launcher_one_off_start)))
        state = state.copy(options = LauncherLoad.Content(draft.copy(completedText = "2026-08-20T10:00")))
        submit.assert(hasText(text(R.string.plan_time_entry_save)))
        composeTestRule.onNodeWithText(goal).assertDoesNotExist()
        state =
            state.copy(
                options = LauncherLoad.Content(draft.copy(issue = StartOptionsIssue.STALE_TEMPLATE, stale = true)),
            )
        composeTestRule.onNodeWithTag("launcher-options-save").assertDoesNotExist()
        composeTestRule
            .onNodeWithText(text(com.alexandr5476.lifetracing.R.string.manual_history_review_current))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.ReviewOptionsTemplate, actions.last())
        state =
            state.copy(
                options =
                    LauncherLoad.Content(
                        draft.copy(
                            overlap =
                                StartOptionsProposal(
                                    com.alexandr5476.lifetracing.domain.ActivityEntrySource
                                        .Template(template.id),
                                    template.revision,
                                    Instant.parse("2026-08-20T08:00:00Z"),
                                    Instant.parse("2026-08-20T09:00:00Z"),
                                    Instant.parse("2026-08-20T10:00:00Z"),
                                    ZoneOffset.UTC,
                                    emptyList(),
                                    0,
                                ),
                        ),
                    ),
            )
        composeTestRule.onNodeWithTag("launcher-options-save").assertDoesNotExist()
        state = state.copy(command = LauncherCommandState.Committing(1))
        composeTestRule
            .onNodeWithText(text(com.alexandr5476.lifetracing.R.string.manual_history_proceed))
            .assertIsNotEnabled()
    }

    @Test
    fun ambiguousOffsetShowsSelectedIndicatorOnlyOnChosenOffset() {
        val zone = ZoneId.of("Europe/Berlin")
        val local = LocalDateTime.parse("2026-10-25T02:30:00")
        val offsets = zone.rules.getValidOffsets(local)
        assertEquals(2, offsets.size)
        val draft =
            optionsTemplate().initialStartOptions(Instant.parse("2026-10-25T10:00:00Z"), zone).copy(
                startedText = "2026-10-25 02:30",
                startedOffsets = offsets,
                startedOffset = offsets[1],
            )
        var state by mutableStateOf(StartActivityState(options = LauncherLoad.Content(draft)))
        val interaction = StartActivityRouteInteraction()
        val actions = mutableListOf<StartActivityAction>()
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }

        val firstLabel =
            composeTestRule.activity.getString(
                com.alexandr5476.lifetracing.R.string.manual_history_first_occurrence,
                "UTC${offsets[0].id}",
            )
        val secondLabel =
            composeTestRule.activity.getString(
                com.alexandr5476.lifetracing.R.string.manual_history_second_occurrence,
                "UTC${offsets[1].id}",
            )
        assertChoicePair(secondLabel, firstLabel)
        composeTestRule.onNodeWithText(firstLabel).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.ChooseOptionStartOffset(offsets[0]), actions.single())

        state =
            state.copy(
                options =
                    LauncherLoad.Content(
                        draft.copy(
                            startedOffsets = emptyList(),
                            completedText = "2026-10-25 02:30",
                            completedOffsets = offsets,
                            completedOffset = offsets[0],
                        ),
                    ),
            )
        assertChoicePair(firstLabel, secondLabel)
        composeTestRule.onNodeWithText(secondLabel).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.ChooseOptionEndOffset(offsets[1]), actions.last())
    }

    private fun assertChoicePair(
        selected: String,
        other: String,
    ) {
        val option = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        composeTestRule.onLazyNode(hasText(selected) and option).assertIsDisplayed().assertIsSelected()
        composeTestRule.onLazyNode(hasText(other) and option).assertIsDisplayed().assertIsNotSelected()
    }

    @Test
    fun categoryShowsSelectedIndicatorOnlyOnNonMissingChosenOption() {
        val now = Instant.parse("2026-08-20T10:00:00Z")
        val chosen = CategoryOption(CategoryOptionId("chosen"), 1, "Chosen option")
        val other = CategoryOption(CategoryOptionId("other"), 0, "Other option")
        val field =
            ActivityTemplateField(
                id = ActivityTemplateFieldId("category"),
                position = 0,
                name = "Category field",
                type = CustomFieldType.CATEGORY,
                defaultCategoryOptionId = chosen.id,
                createdAt = now,
                updatedAt = now,
                categoryOptions = listOf(other, chosen),
            )
        val draft = optionsTemplate(listOf(field)).initialStartOptions(now, ZoneOffset.UTC)
        assertEquals(chosen.id, draft.values.getValue(field.id).selectedOptionId)
        assertFalse(draft.values.getValue(field.id).missing)
        var state by mutableStateOf(StartActivityState(options = LauncherLoad.Content(draft)))
        val interaction = StartActivityRouteInteraction()
        val actions = mutableListOf<StartActivityAction>()
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }

        assertChoicePair(chosen.label, other.label)
        composeTestRule.onNodeWithText(other.label).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.ChooseOptionCategory(field.id, other.id), actions.single())

        state =
            state.copy(
                options =
                    LauncherLoad.Content(
                        draft.copy(values = mapOf(field.id to draft.values.getValue(field.id).copy(missing = true))),
                    ),
            )
        listOf(chosen.label, other.label).forEach { label ->
            composeTestRule.onLazyNode(hasText(label) and hasClickAction()).assertIsDisplayed().assertIsNotSelected()
        }
    }

    @Test
    fun typedDuplicateNamesKeepPrimaryAndOptionsActionsIndependentInBothTrees() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val activity = trackable("Same")
        val sequence = trackable("Same", sequence = true)
        var state by mutableStateOf(homeState(listOf(activity, sequence), emptyList()))
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }
        keyboardInput.enter()
        val activityAction = hasText("Same") and hasText(text(R.string.library_activity)) and hasClickAction()
        val sequenceAction = hasText("Same") and hasText(text(R.string.library_sequence)) and hasClickAction()
        for ((action, kind) in listOf(
            activityAction to R.string.library_activity,
            sequenceAction to R.string.library_sequence,
        )) {
            val target = composeTestRule.onNode(action).fetchSemanticsNode().config
            assertTrue(
                "Namesakes must retain their kind in the spoken label",
                target[SemanticsProperties.StateDescription].contains(text(kind)),
            )
        }
        composeTestRule.onNode(activityAction).performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        composeTestRule.runOnIdle { assertEquals(emptyList<StartActivityAction>(), actions) }
        composeTestRule.onNode(activityAction).performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.onNode(sequenceAction).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(StartActivityAction.Select(activity.id), StartActivityAction.Select(sequence.id)), actions)
        val options = composeTestRule.activity.getString(R.string.launcher_options_for, "Same")
        val sequenceOptions = composeTestRule.activity.getString(R.string.launcher_sequence_options_for, "Same")
        for (unmerged in listOf(false, true)) {
            val primary = hasClickAction() and (hasText("Same") or hasAnyDescendant(hasText("Same")))
            composeTestRule.onAllNodes(primary, useUnmergedTree = unmerged).assertCountEquals(2)
            composeTestRule
                .onAllNodes(hasContentDescription(sequenceOptions) and hasClickAction(), useUnmergedTree = unmerged)
                .assertCountEquals(1)
            composeTestRule
                .onAllNodes(hasContentDescription(options) and hasClickAction(), useUnmergedTree = unmerged)
                .assertCountEquals(1)
        }
        composeTestRule.onNodeWithContentDescription(options).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.OpenOptions(ActivityTemplateId(activity.id.value)), actions.last())
        for (blocked in listOf(
            state.copy(organizationInFlight = true),
            state.copy(selected = LauncherLoad.Loading),
            state.copy(options = LauncherLoad.Loading),
            state.copy(oneOff = OneOffDraft()),
            state.copy(command = LauncherCommandState.Checking(1)),
            state.copy(command = LauncherCommandState.Committing(1)),
        )) {
            state = blocked
            if (blocked.options != LauncherLoad.Idle || blocked.oneOff != null) {
                composeTestRule.onAllNodes(activityAction or sequenceAction).assertCountEquals(0)
                composeTestRule.onNodeWithContentDescription(options).assertDoesNotExist()
                continue
            }
            composeTestRule
                .onLazyNode(activityAction)
                .assertIsNotEnabled()
                .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
            composeTestRule.onLazyNode(hasContentDescription(options)).assertIsNotEnabled()
        }
        assertEquals(3, actions.size)
    }

    @Test
    fun boundaryMovesAreDisabledAndMixedOrderIsSubmittedOnce() {
        val first = trackable("First", sequence = true)
        val middle = trackable("Middle")
        val last = trackable("Last", sequence = true)
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val state = homeState(emptyList(), listOf(first, middle, last))
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }
        composeTestRule.onNodeWithText(text(R.string.library_move_up)).assertDoesNotExist()
        for ((item, boundary) in listOf(first to R.string.library_move_up, last to R.string.library_move_down)) {
            composeTestRule.onNodeWithText(item.name).performSemanticsAction(SemanticsActions.OnLongClick)
            composeTestRule.onNodeWithText(text(boundary)).assertIsNotEnabled()
            androidx.test.espresso.Espresso
                .pressBack()
        }
        composeTestRule.onNodeWithText(middle.name).performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule.onNodeWithText(text(R.string.library_move_up)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.ReorderPinned(listOf(middle.id, first.id, last.id)), actions.single())
    }

    @Test
    fun quickEditableValueDistinguishesDefaultZeroMissingNegativeAndInvalidWithoutFocusCommit() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val row = trackable("Quick")
        val field = ActivityLaunchMainValue(ActivityTemplateFieldId("exact-field"), "Quantity", null, 2, 1234)
        var state by mutableStateOf(homeState(listOf(row), emptyList()))
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }
        keyboardInput.enter()
        composeTestRule.onNodeWithText("Quick").performSemanticsAction(SemanticsActions.OnClick)
        state = state.copy(selected = LauncherLoad.Content(activityTarget(row.id, field)))
        val input = composeTestRule.onNode(hasText("Quantity") and hasSetTextAction())
        input.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.launcher_value_default)),
        )
        input.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        assertEquals(1, actions.size)
        input.performSemanticsAction(
            SemanticsActions.SetText,
        ) {
            it(
                androidx.compose.ui.text
                    .AnnotatedString("invalid"),
            )
        }
        input.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        composeTestRule.onNodeWithText(text(R.string.launcher_complete)).assertIsNotEnabled()
        for (value in listOf("0", "", "-1.25")) {
            input.performSemanticsAction(
                SemanticsActions.SetText,
            ) {
                it(
                    androidx.compose.ui.text
                        .AnnotatedString(value),
                )
            }
            composeTestRule.onNodeWithText(text(R.string.launcher_complete)).assertIsEnabled()
            val editor = requireNotNull(interaction.quickEditor)
            assertEquals(row.id, editor.targetId)
            assertEquals(field.fieldId, editor.fieldId)
            assertEquals(value, editor.text)
        }
        composeTestRule
            .onNodeWithText(
                text(R.string.launcher_complete),
            ).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(
            StartActivityAction.Launch(QuickMainValueOverride(field.fieldId, QuickMainValue.Number(-1250))),
            actions.last(),
        )
        composeTestRule.runOnIdle {
            interaction.select(row.id)
        }
        composeTestRule.waitUntil { interaction.quickEditor != null }
        composeTestRule.onNodeWithText(text(R.string.launcher_cancel)).performSemanticsAction(SemanticsActions.OnClick)
        state = state.copy(searchQuery = "recomposition")
        composeTestRule.onNodeWithTag("launcher-search").assertIsFocused()
        composeTestRule.runOnIdle {
            assertEquals(1, actions.count { it is StartActivityAction.Launch })
            assertEquals(null, interaction.quickEditor)
            assertEquals(null, interaction.pendingSelectionId)
        }
    }

    @Test
    fun historicalFieldsKeepNativeSetTextAndExactCategoryIdentityWithMissingSelection() {
        val now = Instant.parse("2026-08-20T10:00:00Z")
        val chosen = CategoryOption(CategoryOptionId("chosen-id"), 1, "Chosen")
        val other = CategoryOption(CategoryOptionId("other-id"), 0, "Other")
        val fields =
            listOf(
                ActivityTemplateField(
                    ActivityTemplateFieldId("number-id"),
                    0,
                    "Weight",
                    CustomFieldType.NUMBER,
                    displayPrecision = 2,
                    createdAt = now,
                    updatedAt = now,
                ),
                ActivityTemplateField(
                    ActivityTemplateFieldId("text-id"),
                    1,
                    "Note",
                    CustomFieldType.TEXT,
                    createdAt = now,
                    updatedAt = now,
                ),
                ActivityTemplateField(
                    ActivityTemplateFieldId("category-id"),
                    2,
                    "Mood",
                    CustomFieldType.CATEGORY,
                    defaultCategoryOptionId = chosen.id,
                    createdAt = now,
                    updatedAt = now,
                    categoryOptions = listOf(other, chosen),
                ),
            )
        val draft = optionsTemplate(fields).initialStartOptions(now, ZoneOffset.UTC)
        var state by mutableStateOf(StartActivityState(options = LauncherLoad.Content(draft)))
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }
        fields.take(2).forEach { field ->
            val label = field.name
            composeTestRule
                .onLazyNode(hasText(label) and hasSetTextAction())
                .performSemanticsAction(SemanticsActions.SetText) {
                    it(
                        androidx.compose.ui.text
                            .AnnotatedString("0"),
                    )
                }
        }
        assertEquals(
            listOf(
                StartActivityAction.EditOptionNumber(fields[0].id, "0"),
                StartActivityAction.EditOptionText(fields[1].id, "0"),
            ),
            actions,
        )
        composeTestRule
            .onLazyNode(hasText(chosen.label, substring = true) and hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        composeTestRule
            .onLazyNode(hasText(other.label) and hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.ChooseOptionCategory(fields[2].id, other.id), actions.last())
        state =
            state.copy(
                options =
                    LauncherLoad.Content(
                        draft.copy(
                            values =
                                draft.values +
                                    (fields[2].id to draft.values.getValue(fields[2].id).copy(missing = true)),
                        ),
                    ),
            )
        composeTestRule
            .onLazyNode(hasText(chosen.label) and hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
        val missing =
            composeTestRule.activity.getString(
                R.string.field_value,
                "Mood",
                text(R.string.manual_history_restore_value),
            )
        composeTestRule.onLazyNode(hasContentDescription(missing)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(StartActivityAction.SetOptionMissing(fields[2].id, false), actions.last())
        state =
            state.copy(
                options =
                    LauncherLoad.Content(
                        draft.copy(
                            values =
                                draft.values + (
                                    fields[0].id to
                                        draft.values
                                            .getValue(
                                                fields[0].id,
                                            ).copy(numberText = "invalid", missing = false)
                                ),
                        ),
                    ),
            )
        val typed = (state.options as LauncherLoad.Content).value
        val invalid = typed.validate(now.plusSeconds(1), ZoneOffset.UTC) as StartOptionsValidation.Invalid
        assertEquals(StartOptionsIssue.INVALID_NUMBER, invalid.issue)
        state = state.copy(options = LauncherLoad.Content(typed.reviewIssue(invalid) { ZoneOffset.UTC }))
        composeTestRule
            .onNodeWithText(
                text(R.string.field_invalid_number),
                useUnmergedTree = true,
            ).assertExists()
        val numberLabel = fields[0].name
        composeTestRule
            .onLazyNode(hasText(numberLabel) and hasSetTextAction())
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        state = state.copy(command = LauncherCommandState.Committing(1))
        composeTestRule.onLazyNode(hasText(other.label) and hasClickAction()).assertIsNotEnabled()
        composeTestRule
            .onLazyNode(
                hasTestTag("launcher-options-save"),
            ).assertIsNotEnabled()
    }

    @Test
    fun bothAmbiguousTimestampsRequireExplicitOffsetSemanticActivation() {
        val zone = ZoneId.of("Europe/Berlin")
        val offsets = zone.rules.getValidOffsets(LocalDateTime.parse("2026-10-25T02:30"))
        val draft =
            optionsTemplate().initialStartOptions(Instant.parse("2026-10-25T10:00:00Z"), zone).copy(
                startedText = "2026-10-25 02:10",
                completedText = "2026-10-25 02:30",
                startedOffset = null,
                completedOffset = null,
                startedOffsets = offsets,
                completedOffsets = offsets,
                draftVersion = 42,
            )
        var state by mutableStateOf(StartActivityState(options = LauncherLoad.Content(draft)))
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }
        keyboardInput.enter()
        composeTestRule.onNodeWithText(zone.id, substring = true).assertExists()
        for ((timestamp, start) in listOf(
            R.string.manual_history_started to true,
            R.string.manual_history_completed to false,
        )) {
            offsets.forEachIndexed { index, offset ->
                val occurrence =
                    composeTestRule.activity.getString(
                        if (index ==
                            0
                        ) {
                            R.string.manual_history_first_occurrence
                        } else {
                            R.string.manual_history_second_occurrence
                        },
                        "UTC${offset.id}",
                    )
                val label =
                    composeTestRule.activity.getString(
                        R.string.offset_choice,
                        text(timestamp),
                        occurrence,
                    )
                val node = composeTestRule.onLazyNode(hasContentDescription(label))
                node
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
                    .performSemanticsAction(SemanticsActions.RequestFocus)
                    .assertIsFocused()
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
                assertEquals(if (start) index else index + 2, actions.size)
                node.performSemanticsAction(SemanticsActions.OnClick)
                assertEquals(
                    if (start) {
                        StartActivityAction.ChooseOptionStartOffset(
                            offset,
                        )
                    } else {
                        StartActivityAction.ChooseOptionEndOffset(offset)
                    },
                    actions.last(),
                )
            }
        }
        assertEquals(42L, (state.options as LauncherLoad.Content).value.draftVersion)
        state =
            state.copy(
                options = LauncherLoad.Content(draft.copy(startedOffset = offsets[1], completedOffset = offsets[0])),
            )
        val startSecond =
            composeTestRule.activity.getString(
                R.string.offset_choice,
                text(R.string.manual_history_started),
                composeTestRule.activity.getString(R.string.manual_history_second_occurrence, "UTC${offsets[1].id}"),
            )
        composeTestRule
            .onLazyNode(hasContentDescription(startSecond))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        state = state.copy(command = LauncherCommandState.Checking(1))
        composeTestRule.onLazyNode(hasContentDescription(startSecond)).assertIsNotEnabled()
    }

    @Test
    fun commandFeedbackIsDistinctAndPreflightTicksHaveStableNoninteractiveSemantics() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        var state by mutableStateOf(homeState(emptyList(), emptyList()))
        composeTestRule.setContent { LifeTracingTheme { StartActivityScreen(state, actions::add, interaction) } }
        val result =
            LauncherCommit.Activity(
                com.alexandr5476.lifetracing.domain
                    .ActivityExecutionId("persisted"),
                true,
            )
        for ((command, label) in listOf(
            LauncherCommandState.Checking(1) to R.string.launcher_checking,
            LauncherCommandState.Committing(1) to R.string.launcher_committing,
            LauncherCommandState.Conflict("busy") to R.string.launcher_switch_ended,
            LauncherCommandState.Rejected("invalid") to R.string.launcher_rejected,
            LauncherCommandState.Committed(result) to R.string.launcher_committed,
            LauncherCommandState.CommittedCoordinationFailure(result, "coordination") to
                R.string.launcher_committed_coordination,
        )) {
            state = state.copy(command = command)
            composeTestRule
                .onLazyNode(hasText(text(label)))
                .assert(
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.LiveRegion,
                        androidx.compose.ui.semantics.LiveRegionMode.Polite,
                    ),
                )
            composeTestRule.onNodeWithText(text(R.string.launcher_cancel)).assertDoesNotExist()
        }
        val at = Instant.now()
        state =
            state.copy(
                command =
                    LauncherCommandState.Preflight(
                        7,
                        LibraryTemplateId.Activity(ActivityTemplateId("preflight")),
                        Duration.ofSeconds(30),
                        at,
                        at.plusSeconds(30),
                    ),
            )
        val remainingPrefix =
            composeTestRule.activity
                .getString(R.string.launcher_countdown_remaining, "COUNTDOWN")
                .substringBefore("COUNTDOWN")
        val timerMatcher =
            SemanticsMatcher("passive remaining countdown") {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { label ->
                    label.startsWith(remainingPrefix)
                } == true
            }
        composeTestRule.onLazyNode(timerMatcher)
        composeTestRule.mainClock.advanceTimeBy(1_000)
        val timer =
            composeTestRule
                .onNode(timerMatcher)
                .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        val config = timer.fetchSemanticsNode().config
        val visual = config[SemanticsProperties.Text].single().text
        val context = composeTestRule.activity
        val remaining =
            (0L..30L).single {
                visual == context.getString(R.string.launcher_countdown, context.getString(R.string.record_seconds, it))
            }
        assertEquals(
            listOf(
                context.getString(
                    R.string.launcher_countdown_remaining,
                    context.resources.spokenDuration(Duration.ofSeconds(remaining)),
                ),
            ),
            config[SemanticsProperties.ContentDescription],
        )
        var node: androidx.compose.ui.semantics.SemanticsNode? = timer.fetchSemanticsNode()
        while (node != null) {
            assertFalse(node.config.contains(SemanticsProperties.LiveRegion))
            node = node.parent
        }
        composeTestRule
            .onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            ).assertCountEquals(0)
        assertEquals(emptyList<StartActivityAction>(), actions)
        val previousCancel =
            requireNotNull(
                composeTestRule
                    .onNodeWithText(text(R.string.launcher_cancel))
                    .fetchSemanticsNode()
                    .config[SemanticsActions.OnClick]
                    .action,
            )
        state =
            state.copy(
                command =
                    LauncherCommandState.Preflight(
                        8,
                        LibraryTemplateId.Activity(ActivityTemplateId("preflight")),
                        Duration.ofSeconds(30),
                        Instant.EPOCH,
                        Instant.EPOCH.plusSeconds(30),
                    ),
            )
        composeTestRule
            .onNodeWithContentDescription(
                composeTestRule.activity.getString(
                    R.string.launcher_countdown_remaining,
                    composeTestRule.activity.resources.spokenDuration(Duration.ZERO),
                ),
            ).assertIsDisplayed()
        composeTestRule.onNodeWithText(text(R.string.launcher_preflight)).assertIsDisplayed()
        composeTestRule.onNodeWithText(text(R.string.launcher_committed)).assertDoesNotExist()
        composeTestRule.runOnIdle { previousCancel() }
        assertEquals(emptyList<StartActivityAction>(), actions)
        composeTestRule.onNodeWithText(text(R.string.launcher_cancel)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(StartActivityAction.CancelPreflight), actions)
        state = state.copy(command = LauncherCommandState.Committing(8))
        composeTestRule.onNode(timerMatcher).assertDoesNotExist()
        composeTestRule.onNodeWithText(text(R.string.launcher_cancel)).assertDoesNotExist()
        state = state.copy(command = LauncherCommandState.Idle)
        composeTestRule.onNode(timerMatcher).assertDoesNotExist()
        assertEquals(listOf(StartActivityAction.CancelPreflight), actions)
    }

    @Test
    fun nestedBrowseBackUsesRouteOwnershipForEveryNonIdleCommand() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        val folder = Folder(FolderId("nested"), "Nested", null, Instant.EPOCH, Instant.EPOCH)
        val result =
            LauncherCommit.Activity(
                com.alexandr5476.lifetracing.domain
                    .ActivityExecutionId("saved"),
                false,
            )
        var state by mutableStateOf(homeState(emptyList(), emptyList()))
        var policy = LauncherRouteExitPolicy()
        var exits = 0
        var deliveries = 0
        var arbitrations = 0
        composeTestRule.setContent {
            LifeTracingTheme {
                StartActivityScreen(state, actions::add, interaction) {
                    policy.requestExit(
                        {
                            arbitrations++
                            when (state.command) {
                                is LauncherCommandState.Committing -> LauncherRouteExitDecision.WAIT_FOR_COMMIT
                                is LauncherCommandState.Committed,
                                is LauncherCommandState.CommittedCoordinationFailure,
                                -> LauncherRouteExitDecision.DELIVER_COMMIT
                                else -> LauncherRouteExitDecision.BACK
                            }
                        },
                        { exits++ },
                        { deliveries++ },
                    )
                }
            }
        }
        for (command in listOf(
            LauncherCommandState.Idle,
            LauncherCommandState.Checking(1),
            LauncherCommandState.Preflight(
                1,
                LibraryTemplateId.Activity(ActivityTemplateId("target")),
                Duration.ofSeconds(30),
                Instant.now(),
                Instant.now().plusSeconds(30),
            ),
            LauncherCommandState.Committing(1),
            LauncherCommandState.Conflict("busy"),
            LauncherCommandState.Rejected("invalid"),
            LauncherCommandState.Committed(result),
            LauncherCommandState.CommittedCoordinationFailure(result, "coordination"),
        )) {
            for (system in listOf(false, true)) {
                composeTestRule.runOnIdle {
                    interaction.openRoot()
                    interaction.openFolder(folder)
                    state = state.copy(command = command, browseFolderId = folder.id)
                    actions.clear()
                    policy = LauncherRouteExitPolicy()
                    exits = 0
                    deliveries = 0
                    arbitrations = 0
                }
                repeat(2) {
                    if (system) {
                        composeTestRule.runOnIdle {
                            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
                        }
                    } else {
                        androidx.test.espresso.Espresso
                            .pressBack()
                    }
                    composeTestRule.waitForIdle()
                }
                if (command == LauncherCommandState.Idle) {
                    assertEquals(listOf(StartActivityAction.Browse(null)), actions)
                    assertTrue(interaction.browsePath.isEmpty())
                    assertEquals(1, exits)
                } else {
                    assertTrue(actions.isEmpty())
                    assertEquals(listOf(folder.id), interaction.browsePath.map { it.id })
                    assertEquals(2, arbitrations)
                    assertEquals(if (command.isCommittedResult()) 1 else 0, deliveries)
                    val waitsOrDelivers = command is LauncherCommandState.Committing || command.isCommittedResult()
                    assertEquals(if (waitsOrDelivers) 0 else 2, exits)
                }
            }
        }
    }

    @Test
    fun passiveCountdownUsesRemainingTimeAtBeforeExactAndOverdueBoundaries() {
        val at = Instant.parse("2026-10-20T12:00:00Z")
        val preflight =
            LauncherCommandState.Preflight(
                9,
                LibraryTemplateId.Activity(ActivityTemplateId("timer")),
                Duration.ofSeconds(30),
                at,
                at.plusSeconds(30),
            )
        var now by mutableStateOf(at.plusSeconds(18))
        composeTestRule.setContent {
            LifeTracingTheme { PreflightCountdown(preflight, now) }
        }
        for (instant in listOf(at.plusSeconds(18), preflight.endsAt, preflight.endsAt.plusSeconds(5))) {
            composeTestRule.runOnIdle { now = instant }
            val seconds = if (instant < preflight.endsAt) 12L else 0L
            val remaining = composeTestRule.activity.getString(R.string.record_seconds, seconds)
            assertEquals(Duration.ofSeconds(seconds), preflight.remainingAt(instant))
            val visual = composeTestRule.activity.getString(R.string.launcher_countdown, remaining)
            val spoken =
                composeTestRule.activity.getString(
                    R.string.launcher_countdown_remaining,
                    composeTestRule.activity.resources.spokenDuration(Duration.ofSeconds(seconds)),
                )
            val timer =
                composeTestRule
                    .onNodeWithText(visual)
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(spoken)))
                    .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
            var node: androidx.compose.ui.semantics.SemanticsNode? = timer.fetchSemanticsNode()
            while (node != null) {
                assertFalse(node.config.contains(SemanticsProperties.LiveRegion))
                node = node.parent
            }
            composeTestRule
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
                .assertCountEquals(0)
            composeTestRule.onNodeWithText(text(R.string.launcher_committed)).assertDoesNotExist()
        }
    }

    @Test
    fun nativeBackReturnsToParentFolderAndClosesNestedEditorsInPlace() {
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        var exits = 0
        val folder = Folder(FolderId("nested"), "Nested", null, Instant.EPOCH, Instant.EPOCH)
        interaction.openFolder(folder)
        var state by mutableStateOf(homeState(emptyList(), emptyList()))
        composeTestRule.setContent {
            LifeTracingTheme {
                StartActivityScreen(
                    state,
                    actions::add,
                    interaction,
                ) { exits++ }
            }
        }
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(StartActivityAction.Browse(null), actions.single())
        assertEquals(0, exits)
        state = state.copy(oneOff = OneOffDraft())
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(StartActivityAction.CloseOneOff, actions.last())
        state = state.copy(oneOff = null, options = LauncherLoad.Loading)
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(StartActivityAction.CloseOptions, actions.last())
        assertEquals(0, exits)
    }

    @Test
    fun englishRussianLabelsAndIndependentActionsReflowAtCombinedScaleExtremes() {
        val locale = mutableStateOf(java.util.Locale.US)
        val font = mutableStateOf(2f)
        val appearance =
            mutableStateOf(
                com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences(
                    interfaceScalePercent = 120,
                    textScalePercent = 130,
                ),
            )
        val row = trackable("Scaled Activity")
        var state by mutableStateOf(homeState(listOf(row), emptyList()))
        val actions = mutableListOf<StartActivityAction>()
        val interaction = StartActivityRouteInteraction()
        composeTestRule.setContent {
            val config =
                android.content.res.Configuration(composeTestRule.activity.resources.configuration).apply {
                    setLocale(locale.value)
                    fontScale = font.value
                }
            val context = composeTestRule.activity.createConfigurationContext(config)
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalContext provides context,
                androidx.compose.ui.platform.LocalConfiguration provides config,
                androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit
                        .Density(density.density, config.fontScale),
            ) {
                com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance(appearance.value) {
                    StartActivityScreen(state, actions::add, interaction)
                }
            }
        }
        keyboardInput.enter()
        for (language in listOf(java.util.Locale.US, java.util.Locale.forLanguageTag("ru"))) {
            for (small in listOf(false, true)) {
                composeTestRule.runOnIdle {
                    locale.value = language
                    font.value = if (small) 1f else 2f
                    appearance.value =
                        com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences(
                            interfaceScalePercent = if (small) 90 else 120,
                            textScalePercent = if (small) 90 else 130,
                        )
                    state = homeState(listOf(row), emptyList())
                }

                fun label(
                    id: Int,
                    vararg args: Any,
                ): String {
                    val config = android.content.res.Configuration(composeTestRule.activity.resources.configuration)
                    config.setLocale(language)
                    return composeTestRule.activity.createConfigurationContext(config).getString(id, *args)
                }
                val primary = composeTestRule.onLazyNode(hasText(row.name) and hasClickAction())
                primary.assertIsDisplayed()
                val primaryBounds = primary.fetchSemanticsNode().touchBoundsInRoot
                val options =
                    composeTestRule.onLazyNode(
                        hasContentDescription(label(R.string.launcher_options_for, row.name)),
                    )
                options.assertIsDisplayed()
                val optionsBounds = options.fetchSemanticsNode().touchBoundsInRoot
                val minimum = 48 * composeTestRule.activity.resources.displayMetrics.density
                assertTrue(primaryBounds.height >= minimum - 1)
                assertTrue(optionsBounds.height >= minimum - 1)
                assertSeparateTargets(primary, options)
                options.performSemanticsAction(SemanticsActions.RequestFocus)
                options.assertIsFocused()
                options.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
                assertEquals(StartActivityAction.OpenOptions(ActivityTemplateId(row.id.value)), actions.last())
                state = state.copy(oneOff = OneOffDraft(name = "Scaled one-off"))
                val mode = composeTestRule.onLazyNode(hasText(label(R.string.launcher_one_off_no_live)))
                mode.assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
                assertEquals(StartActivityAction.EditOneOffMode(TimeTrackingMode.NO_LIVE_TRACKING), actions.last())
                state =
                    state.copy(oneOff = OneOffDraft(name = "Scaled one-off", mode = TimeTrackingMode.NO_LIVE_TRACKING))
                composeTestRule
                    .onLazyNode(hasText(label(R.string.launcher_complete)) and hasClickAction())
                    .assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.OnClick)
                assertEquals(StartActivityAction.ExecuteOneOff, actions.last())
                state = homeState(listOf(row), emptyList())
                composeTestRule
                    .onLazyNode(hasText(row.name) and hasClickAction())
                    .performSemanticsAction(SemanticsActions.OnClick)
                val value = ActivityLaunchMainValue(ActivityTemplateFieldId("scaled-value"), "Quantity", null, 2, 1234)
                state = state.copy(selected = LauncherLoad.Content(activityTarget(row.id, value)))
                val complete =
                    composeTestRule.onLazyNode(
                        hasText(label(R.string.launcher_complete)) and hasClickAction(),
                    )
                val cancel = composeTestRule.onLazyNode(hasText(label(R.string.launcher_cancel)) and hasClickAction())
                assertSeparateTargets(complete, cancel)
                cancel.performSemanticsAction(SemanticsActions.OnClick)
                composeTestRule.onNodeWithTag("launcher-search").assertIsFocused()

                val zone = ZoneId.of("Europe/Berlin")
                val now = Instant.parse("2026-11-01T12:00:00Z")
                val offsets = zone.rules.getValidOffsets(LocalDateTime.parse("2026-10-25T02:10"))
                val draft =
                    optionsTemplate().initialStartOptions(now, zone).copy(
                        startedText = "2026-10-25 02:10",
                        startedOffsets = offsets,
                        startedOffset = null,
                    )
                state = homeState(emptyList(), emptyList()).copy(options = LauncherLoad.Content(draft))

                fun offsetLabel(index: Int): String {
                    val occurrence =
                        if (index == 0) {
                            R.string.manual_history_first_occurrence
                        } else {
                            R.string.manual_history_second_occurrence
                        }
                    return label(
                        R.string.offset_choice,
                        label(R.string.manual_history_started),
                        label(occurrence, "UTC${offsets[index].id}"),
                    )
                }
                val firstOffset = composeTestRule.onLazyNode(hasContentDescription(offsetLabel(0)))
                val secondOffset = composeTestRule.onLazyNode(hasContentDescription(offsetLabel(1)))
                assertSeparateTargets(firstOffset, secondOffset)
                secondOffset.performSemanticsAction(SemanticsActions.OnClick)
                assertEquals(StartActivityAction.ChooseOptionStartOffset(offsets[1]), actions.last())
                val save = composeTestRule.onLazyNode(hasTestTag("launcher-options-save"))
                save.revealInViewport().assertIsDisplayed()
                assertSeparateTargets(save, secondOffset)
                val reviewed = draft.copy(startedOffset = offsets[1], completedText = "2026-10-25 03:00")
                val proposal = (reviewed.validate(now, zone) as StartOptionsValidation.Valid).proposal
                state = state.copy(options = LauncherLoad.Content(reviewed.copy(overlap = proposal)))
                val proceed =
                    composeTestRule.onLazyNode(
                        hasText(label(R.string.manual_history_proceed)) and hasClickAction(),
                    )
                val cancelOverlap =
                    composeTestRule.onLazyNode(
                        hasText(label(R.string.launcher_cancel_overlap)) and hasClickAction(),
                    )
                assertSeparateTargets(proceed, cancelOverlap)
                proceed.performSemanticsAction(SemanticsActions.OnClick)
                assertEquals(StartActivityAction.ConfirmOptionsOverlap, actions.last())
                state = homeState(emptyList(), listOf(row, trackable("Scaled Sequence", sequence = true)))
                composeTestRule.onLazyNode(hasText(row.name)).performSemanticsAction(SemanticsActions.OnLongClick)
                val up = composeTestRule.onNodeWithContentDescription(label(R.string.library_pinned_move_up, row.name))
                val down =
                    composeTestRule.onNodeWithContentDescription(
                        label(R.string.library_pinned_move_down, row.name),
                    )
                up.assertIsNotEnabled()
                assertSeparateTargets(up, down)
                down.performSemanticsAction(SemanticsActions.OnClick)
                val sequenceId = LibraryTemplateId.Sequence(SequenceTemplateId("Scaled Sequence"))
                assertEquals(StartActivityAction.ReorderPinned(listOf(sequenceId, row.id)), actions.last())
            }
        }
    }

    private fun assertSeparateTargets(
        first: androidx.compose.ui.test.SemanticsNodeInteraction,
        second: androidx.compose.ui.test.SemanticsNodeInteraction,
    ) {
        val minimum = 48 * composeTestRule.activity.resources.displayMetrics.density
        for (target in listOf(first, second)) {
            target.revealInViewport().assertIsDisplayed()
            val touch = target.fetchSemanticsNode().touchBoundsInRoot
            assertTrue(touch.height >= minimum - 1)
            assertTrue(touch.width >= minimum - 1)
        }
        val a = first.getUnclippedBoundsInRoot()
        val b = second.getUnclippedBoundsInRoot()
        assertTrue(
            "Interactive targets must not overlap",
            a.bottom <= b.top || b.bottom <= a.top || a.right <= b.left || b.right <= a.left,
        )
    }

    private fun optionsTemplate(fields: List<ActivityTemplateField> = emptyList()) =
        ActivityTemplate(
            id = ActivityTemplateId("options-activity"),
            name = "Options activity",
            shortComment = null,
            timeTrackingMode = TimeTrackingMode.STOPWATCH,
            timerTarget = null,
            statisticsSeriesId = StatisticsSeriesId("series"),
            createdAt = Instant.parse("2026-08-20T10:00:00Z"),
            updatedAt = Instant.parse("2026-08-20T10:00:00Z"),
            fields = fields,
        )

    private fun homeState(
        recent: List<LibraryTrackable>,
        pinned: List<LibraryTrackable> = listOf(trackable("Pinned Sequence", sequence = true)),
    ) = StartActivityState(
        home = LauncherLoad.Content(LauncherHome(recent, pinned)),
    )

    private fun trackable(
        name: String,
        sequence: Boolean = false,
    ): LibraryTrackable {
        val id =
            if (sequence) {
                LibraryTemplateId.Sequence(
                    com.alexandr5476.lifetracing.domain
                        .SequenceTemplateId(name),
                )
            } else {
                LibraryTemplateId.Activity(ActivityTemplateId(name))
            }
        return LibraryTrackable(id, name, null, null, emptySet(), null, null, null)
    }

    private fun activityTarget(
        id: LibraryTemplateId,
        mainValue: ActivityLaunchMainValue? = null,
        mode: TimeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING,
    ) = LibraryLaunchTarget.Activity(
        id as LibraryTemplateId.Activity,
        id.value,
        Duration.ZERO,
        mode,
        mainValue,
    )

    private fun sequenceTarget(id: LibraryTemplateId) =
        LibraryLaunchTarget.Sequence(id as LibraryTemplateId.Sequence, id.value, Duration.ZERO)

    private fun emptyContents() = LibraryContents(emptyList(), emptyList(), emptyList())

    private fun text(id: Int): String = composeTestRule.activity.getString(id)
}
