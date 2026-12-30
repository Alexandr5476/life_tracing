package com.alexandr5476.lifetracing.history

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.controlLabels
import com.alexandr5476.lifetracing.currentAccessibilityNodes
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CategoryOption
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.NewActivityEntry
import com.alexandr5476.lifetracing.domain.PlanActivityRowMetadata
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.PrimaryWorkflowAppearance
import com.alexandr5476.lifetracing.ui.assertTextFullyVisible
import com.alexandr5476.lifetracing.ui.durationLabel
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class ManualActivityEntryScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val keyboard = KeyboardInputFixture(compose)

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun setTextReportsAdmissionInBothTreesAcrossStaleHiddenPendingAndDisposedInputs() {
        val source = fieldTemplate().copy(timeTrackingMode = TimeTrackingMode.STOPWATCH)
        var state by androidx.compose.runtime.mutableStateOf(
            ManualActivityEntryState(
                selected = ManualEntryLoad.Content(source),
                values = source.fields.associate { it.id to ManualEntryFieldDraft(it.type) },
            ),
        )
        var visible by androidx.compose.runtime.mutableStateOf(true)
        var attached by androidx.compose.runtime.mutableStateOf(true)
        var owns = true
        val actions = mutableListOf<ManualActivityEntryAction>()
        compose.setContent {
            LifeTracingTheme {
                if (attached) {
                    ManualActivityEntryScreen(state, { action ->
                        actions += action
                        state =
                            when (action) {
                                is ManualActivityEntryAction.EditStarted -> state.copy(startedText = action.text)
                                is ManualActivityEntryAction.EditCompleted -> state.copy(completedText = action.text)
                                is ManualActivityEntryAction.EditNumber ->
                                    state.copy(
                                        values =
                                            state.values +
                                                (
                                                    action.id to
                                                        state.values.getValue(action.id).copy(numberText = action.text)
                                                ),
                                    )
                                is ManualActivityEntryAction.EditText ->
                                    state.copy(
                                        values =
                                            state.values +
                                                (
                                                    action.id to
                                                        state.values
                                                            .getValue(
                                                                action.id,
                                                            ).copy(text = action.text)
                                                ),
                                    )
                                else -> error("Unexpected text action")
                            }.copy(draftVersion = state.draftVersion + 1)
                    }, {}, visible, { state }, { owns })
                }
            }
        }
        val tags =
            listOf(
                "manual-history-started",
                "manual-history-completed",
                "entry-field-number-actual",
                "entry-field-text-actual",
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
                    state = state.copy(draftVersion = state.draftVersion + 1)
                    assertFalse(stale(value("stale", 13)))
                }
                val outgoing = node.fetchSemanticsNode().config[SemanticsActions.SetText].action!!
                compose.runOnIdle {
                    owns = false
                    assertFalse(outgoing(value("hidden", 14)))
                    owns = true
                    assertFalse(outgoing(value("returned", 15)))
                }
                node.performSemanticsAction(SemanticsActions.SetText) {
                    assertTrue(it(value("current", 12)))
                }
            }
        }
        compose.runOnIdle {
            assertEquals("2026-01-15 12:00", state.startedText)
            assertEquals("2026-01-15 12:00", state.completedText)
            assertEquals("current", state.values.getValue(ActivityTemplateFieldId("number")).numberText)
            assertEquals("current", state.values.getValue(ActivityTemplateFieldId("text")).text)
            state =
                state.copy(
                    command =
                        ManualEntryCommand.Invalid(
                            ManualEntryIssue.INVALID_NUMBER,
                            ActivityTemplateFieldId("number"),
                        ),
                )
        }
        for (unmerged in listOf(false, true)) {
            compose.onNodeWithTag("entry-field-number-actual", useUnmergedTree = unmerged).assert(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.Error),
            )
            compose.onNodeWithTag("entry-field-text-actual", useUnmergedTree = unmerged).assert(
                SemanticsMatcher.keyNotDefined(SemanticsProperties.Error),
            )
        }
        keyboard.enter()
        val started = compose.onNodeWithTag("manual-history-started").revealInViewport()
        started.performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard.awaitFocus(started)
        started.performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithTag("manual-history-completed").assertIsFocused()
        for (pending in listOf(false, true)) {
            compose.runOnIdle {
                visible = pending
                state = state.copy(command = if (pending) ManualEntryCommand.Committing else ManualEntryCommand.Idle)
            }
            for (tag in tags) {
                for (unmerged in listOf(false, true)) {
                    compose
                        .onNodeWithTag(tag, useUnmergedTree = unmerged)
                        .assertIsNotEnabled()
                        .performSemanticsAction(SemanticsActions.SetText) {
                            assertFalse(it(AnnotatedString("disabled")))
                        }
                }
            }
        }
        compose.runOnIdle {
            visible = true
            state = state.copy(command = ManualEntryCommand.Idle)
        }
        val retained =
            compose
                .onNodeWithTag(
                    tags.first(),
                ).fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        compose.runOnIdle { attached = false }
        val count = actions.size
        compose.runOnIdle {
            assertFalse(retained(AnnotatedString("disposed")))
            assertEquals(count, actions.size)
        }
    }

    @Test
    fun ambiguityChoicesShowBothOccurrencesAndConcreteOffsets() {
        val ambiguity =
            ManualTimeAmbiguity(
                LocalDateTime.parse("2026-10-25T02:30"),
                ZoneId.of("Europe/Berlin"),
                listOf(ZoneOffset.ofHours(2), ZoneOffset.ofHours(1)),
            )
        show(
            ManualActivityEntryState(
                catalog = ManualEntryLoad.Content(emptyList()),
                selected = ManualEntryLoad.Content(template(TimeTrackingMode.STOPWATCH)),
                startedText = "2026-10-25 02:30",
                completedText = "2026-10-25 03:30",
                startedAmbiguity = ambiguity,
                startedIssue = ManualEntryIssue.AMBIGUOUS_LOCAL_TIME,
                command = ManualEntryCommand.Invalid(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME),
            ),
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = context.getString(R.string.manual_history_first_occurrence, "UTC+02:00")
        val second = context.getString(R.string.manual_history_second_occurrence, "UTC+01:00")
        compose.onNodeWithText(first).revealInViewport().assertIsDisplayed()
        compose.onNodeWithText(second).revealInViewport().assertIsDisplayed()
        compose.onNodeWithTag("manual-history-started-offset-0").revealInViewport().assertIsDisplayed()
        compose.onNodeWithTag("manual-history-started-offset-1").revealInViewport().assertIsDisplayed()
    }

    @Test
    fun combinedAppearanceKeepsManualTimeErrorAndBothOffsetActionsReachable() {
        val zone = ZoneId.of("America/New_York")
        val offset = ZoneOffset.ofHours(-5)
        val state =
            ManualActivityEntryState(
                selected = ManualEntryLoad.Content(template(TimeTrackingMode.STOPWATCH)),
                startedText = "2024-11-03 01:30",
                completedText = "2024-11-03 02:30",
                entryZoneId = zone,
                startedAmbiguity =
                    ManualTimeAmbiguity(
                        LocalDateTime.parse("2024-11-03T01:30"),
                        zone,
                        listOf(ZoneOffset.ofHours(-4), offset),
                    ),
                startedIssue = ManualEntryIssue.AMBIGUOUS_LOCAL_TIME,
                command = ManualEntryCommand.Invalid(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME),
            )
        val appearance = mutableStateOf(PrimaryWorkflowAppearance.EnglishMinimum)
        val actions = mutableListOf<ManualActivityEntryAction>()
        var backs = 0
        compose.setContent {
            appearance.value.Content { ManualActivityEntryScreen(state, actions::add, { backs++ }) }
        }
        for (mode in PrimaryWorkflowAppearance.entries) {
            compose.runOnIdle { appearance.value = mode }
            val resources = mode.resourcesContext(ApplicationProvider.getApplicationContext<Context>())
            val labels =
                listOf(
                    resources.getString(R.string.record_time_zone, zone.id),
                    resources.getString(R.string.manual_history_ambiguous_time),
                    resources.getString(R.string.manual_history_first_occurrence, "UTC-04:00"),
                    resources.getString(R.string.manual_history_second_occurrence, "UTC-05:00"),
                )
            labels.forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertTextFullyVisible() }
            compose.onNodeWithTag("manual-history-save").revealInViewport().assertIsEnabled()
            compose.onNodeWithTag("manual-entry-heading").revealInViewport().assertIsDisplayed()
        }
        compose.runOnIdle {
            assertTrue(actions.isEmpty())
            assertEquals(0, backs)
        }
        compose.onNodeWithTag("manual-history-started-offset-1").revealInViewport().performClick()
        compose.runOnIdle { assertEquals(listOf(ManualActivityEntryAction.SelectStartedOffset(offset)), actions) }
        androidx.test.espresso.Espresso
            .pressBack()
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun creatingFromThePickerReturnsAnUnpublishedActivityAndKeepsTheSelectedDay() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val labels = ApplicationProvider.getApplicationContext<Context>()
        val day = LocalDate.of(2026, 1, 15)
        val controller =
            ManualActivityEntryController(
                scope,
                { CatalogPage() },
                { error("Created locally") },
                { _, _ -> error("No overlap lookup before confirmation") },
                { error("No timed write before confirmation") },
                { error("No mark before confirmation") },
                { Instant.parse("2026-01-17T12:14:27Z") },
                { ZoneOffset.UTC },
                entryDate = day,
            )
        try {
            compose.setContent { LifeTracingTheme { ManualActivityEntryRoute(controller, {}, {}) } }
            compose.onNodeWithTag("manual-history-new").revealInViewport().performClick()
            val toggle = labels.getString(R.string.creation_save_to_library)
            compose.onNodeWithText(toggle).revealInViewport().performClick()
            compose.onNodeWithTag("activity-editor-name").revealInViewport().performTextReplacement("Museum")
            compose.onNodeWithText(labels.getString(R.string.activity_editor_done)).performClick()
            compose.onNodeWithTag("manual-history-comment").revealInViewport().performTextReplacement("Park")
            compose.runOnIdle {
                val state = controller.state.value
                val created = (state.selected as ManualEntryLoad.Content).value as NewActivityEntry
                assertFalse(created.saveToLibrary)
                assertEquals("Museum", created.name)
                assertEquals("Park", state.comment)
                assertEquals("2026-01-15T12:14:27", state.completedText)
            }
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun noLiveHasNoStartInput() {
        show(
            ManualActivityEntryState(
                catalog = ManualEntryLoad.Content(emptyList()),
                selected = ManualEntryLoad.Content(template(TimeTrackingMode.NO_LIVE_TRACKING)),
                completedText = "2026-09-16 10:00",
            ),
        )
        compose.onNodeWithTag("manual-history-started").assertDoesNotExist()
        compose.onNodeWithTag("manual-history-completed").revealInViewport().assertIsDisplayed()
    }

    @Test
    fun timerTargetIsHumanReadable() {
        val zone = ZoneId.of("Europe/Berlin")
        show(
            ManualActivityEntryState(
                entryZoneId = zone,
                catalog = ManualEntryLoad.Content(emptyList()),
                selected = ManualEntryLoad.Content(template(TimeTrackingMode.TIMER)),
                startedText = "2026-09-16 09:00",
                completedText = "2026-09-16 10:00",
            ),
        )
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        compose
            .onNodeWithText(
                resources.getString(R.string.record_time_zone, zone.id),
            ).revealInViewport()
            .assertIsDisplayed()
        val target =
            resources.getString(R.string.record_timer_target, resources.durationLabel(Duration.ofSeconds(90)))
        compose
            .onNodeWithText(target)
            .revealInViewport()
            .assertIsDisplayed()
            .assertContentDescriptionEquals(
                resources.getString(
                    R.string.record_timer_target,
                    resources.spokenDuration(Duration.ofSeconds(90)),
                ),
            )
    }

    @Test
    fun expectedErrorsAndMissingPresentationHaveDistinctEnglishAndRussianResources() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val english = context.localized(Locale.ENGLISH)
        val russian = context.localized(Locale.forLanguageTag("ru"))
        val ids =
            listOf(
                R.string.manual_history_invalid_datetime,
                R.string.manual_history_nonexistent_time,
                R.string.manual_history_ambiguous_time,
                R.string.manual_history_future_completion,
                R.string.manual_history_reversed_interval,
                R.string.field_invalid_number,
                R.string.manual_history_invalid_category,
                R.string.manual_history_template_unavailable,
                R.string.manual_history_template_stale,
                R.string.manual_history_catalog_failure,
                R.string.manual_history_template_failure,
                R.string.manual_history_save_failure,
                R.string.manual_history_missing_value,
                R.string.manual_history_catalog_empty,
                R.string.manual_history_catalog_item,
                R.string.manual_history_more_pages,
                R.string.manual_history_catalog_end,
                R.string.manual_history_selected,
                R.string.record_time_zone,
                R.string.manual_history_field_context,
                R.string.manual_history_option_context,
                R.string.manual_history_present_value,
                R.string.manual_history_present_empty,
                R.string.entry_precision,
                R.string.manual_history_committed,
                R.string.manual_history_page,
                R.string.manual_history_loading_replacement,
                R.string.manual_history_retry_catalog,
                R.string.manual_history_retry_source,
                R.string.manual_history_retry_save,
                R.string.manual_history_selected_source,
            )
        ids.forEach { id -> assertNotEquals(english.getString(id), russian.getString(id)) }
        assertEquals("Missing", english.getString(R.string.manual_history_missing_value))
        assertEquals("Нет значения", russian.getString(R.string.manual_history_missing_value))
        assertEquals(
            "First occurrence (UTC+02:00)",
            english.getString(R.string.manual_history_first_occurrence, "UTC+02:00"),
        )
        assertEquals(
            "Второй вариант (UTC+01:00)",
            russian.getString(R.string.manual_history_second_occurrence, "UTC+01:00"),
        )
    }

    @Test
    fun initiallyMissingValuesHaveNoSpuriousRestoreCommand() {
        val source =
            fieldTemplate().let { template ->
                template.copy(
                    fields =
                        template.fields.map {
                            it.copy(defaultNumberScaled = null, defaultCategoryOptionId = null, defaultText = null)
                        },
                )
            }
        show(
            ManualActivityEntryState(
                catalog = ManualEntryLoad.Content(emptyList()),
                selected = ManualEntryLoad.Content(source),
                completedText = "2026-09-16 10:00",
                values = source.initialEntryValues(),
            ),
        )
        val context = ApplicationProvider.getApplicationContext<Context>()
        for ((index, tag) in listOf("number-actual", "text-actual").withIndex()) {
            compose.onNodeWithTag("entry-field-$tag").revealInViewport().assertIsDisplayed()
            val field = source.fields[index]
            val name = context.getString(R.string.manual_history_field_context, field.position + 1, field.name)
            val target = compose.currentAccessibilityNodes().single { it.isEditable && name in it.controlLabels() }
            assertEquals(listOf(name), target.controlLabels())
            compose.onNodeWithTag("entry-field-${tag.substringBefore('-')}-missing").assertDoesNotExist()
        }
        compose.onNodeWithTag("entry-option-option-b").revealInViewport().assertIsDisplayed()
        compose.onNodeWithTag("entry-field-category-missing").assertDoesNotExist()
    }

    @Test
    fun actualFieldInteractionsPreserveZeroEmptyAndStableCategoryIdentityAcrossMissing() {
        val labels = ApplicationProvider.getApplicationContext<Context>()
        val missing = labels.getString(R.string.manual_history_missing_value)
        showInteractive()

        compose.onAllNodesWithText(missing).assertCountEquals(0)
        compose.onNodeWithTag("entry-field-number-actual").assertTextContains("0")
        compose.onNodeWithTag("entry-field-number-missing").revealInViewport().performClick()
        compose.onAllNodesWithText(missing).assertCountEquals(1)
        compose.onNodeWithTag("entry-field-number-missing").revealInViewport().performClick()
        compose.onAllNodesWithText(missing).assertCountEquals(0)
        compose.onNodeWithTag("entry-field-number-actual").assertTextContains("0")

        compose.onNodeWithTag("entry-field-text-missing").revealInViewport().performClick()
        compose.onAllNodesWithText(missing).assertCountEquals(1)
        compose.onNodeWithTag("entry-field-text-missing").revealInViewport().performClick()
        compose.onAllNodesWithText(missing).assertCountEquals(0)
        compose.onNodeWithTag("entry-field-text-actual").revealInViewport().performTextInput("restored")
        compose.onNodeWithTag("entry-field-text-actual").assertTextContains("restored")

        compose.onNodeWithTag("entry-option-option-b").revealInViewport().performClick()
        compose.onNodeWithTag("entry-option-option-b").revealInViewport().assertIsSelected()
        compose.onNodeWithTag("entry-field-category-missing").revealInViewport().performClick()
        compose.onAllNodesWithText(missing).assertCountEquals(1)
        compose.onNodeWithTag("entry-field-category-missing").revealInViewport().performClick()
        compose.onNodeWithTag("entry-option-option-b").revealInViewport().assertIsSelected()
        compose.onNodeWithText("Archived").assertDoesNotExist()
    }

    @Test
    fun gapAndStaleRecoveryRenderTypedLocalizedActions() {
        var dispatched: ManualActivityEntryAction? = null
        show(
            ManualActivityEntryState(
                catalog = ManualEntryLoad.Content(emptyList()),
                selected = ManualEntryLoad.Content(template(TimeTrackingMode.STOPWATCH)),
                startedText = "2026-03-29 02:30",
                completedText = "2026-03-29 03:30",
                startedIssue = ManualEntryIssue.NONEXISTENT_LOCAL_TIME,
                command = ManualEntryCommand.Failure(ManualEntryIssue.TEMPLATE_STALE),
            ),
        ) { dispatched = it }

        val labels = ApplicationProvider.getApplicationContext<Context>()
        val gap = labels.getString(R.string.manual_history_nonexistent_time)
        compose.onNodeWithTag("manual-history-started").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.Error, gap),
        )
        compose
            .onNodeWithTag(
                "manual-history-completed",
            ).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        compose
            .onNodeWithText(gap)
            .revealInViewport()
            .assertIsDisplayed()
        val review = labels.getString(R.string.manual_history_review_current)
        compose.onNodeWithText(review).revealInViewport().performClick()
        compose.runOnIdle { assertEquals(ManualActivityEntryAction.ReviewStaleTemplate, dispatched) }
        compose
            .onNodeWithText(labels.getString(R.string.manual_history_template_stale))
            .revealInViewport()
            .assertIsDisplayed()
    }

    @Test
    fun choosingFromFullPagePrioritizesTheIntervalAndCanReopenTheSameCatalogWithoutARead() {
        val source = template(TimeTrackingMode.STOPWATCH)
        val page =
            List(50) { index ->
                TemplateChoice(
                    LibraryTemplateId.Activity(
                        if (index ==
                            49
                        ) {
                            source.id
                        } else {
                            ActivityTemplateId("item-$index")
                        },
                    ),
                    source.name,
                    null,
                    PlanActivityRowMetadata(source.timeTrackingMode, null),
                )
            }
        var state by androidx.compose.runtime.mutableStateOf(
            ManualActivityEntryState(catalog = ManualEntryLoad.Content(page)),
        )
        val actions = mutableListOf<ManualActivityEntryAction>()
        compose.setContent {
            LifeTracingTheme {
                ManualActivityEntryScreen(state, {
                    actions += it
                    state =
                        state.copy(
                            selectedTemplateId = source.id,
                            selected = ManualEntryLoad.Content(source),
                            startedText = "2026-09-16 11:12",
                            completedText = "2026-09-16 12:14",
                        )
                }, {}, readCurrent = { state })
            }
        }
        val first = compose.onNodeWithTag("manual-history-activity-item-0")
        val last = compose.onNodeWithTag("manual-history-activity-${source.id.value}")
        last.revealInViewport().performClick()
        first.assertDoesNotExist()
        compose.onNodeWithTag("manual-history-started").assertIsDisplayed()
        val choice = compose.onNodeWithTag("manual-history-source")
        choice.assertTextContains(source.name, substring = true).assertIsDisplayed().performClick()
        first.assertIsNotSelected()
        last.assertIsSelected()
        val retained = first.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        choice.performClick()
        compose.runOnIdle { retained() }
        first.assertDoesNotExist()
        compose.onNodeWithTag("manual-history-started").assertIsDisplayed()
        assertEquals(listOf(ManualActivityEntryAction.Select(source.id)), actions)
    }

    @Test
    fun catalogCallbacksLoseOwnershipOnReplacementAndDisposal() {
        val source = template(TimeTrackingMode.NO_LIVE_TRACKING)

        fun row(id: String) =
            TemplateChoice(
                LibraryTemplateId.Activity(ActivityTemplateId(id)),
                "Duplicate",
                null,
                PlanActivityRowMetadata(TimeTrackingMode.NO_LIVE_TRACKING, null),
            )
        val first = row(source.id.value)
        val second = row("second")
        val alternative = row("alternative")
        var state by androidx.compose.runtime.mutableStateOf(
            ManualActivityEntryState(
                catalog = ManualEntryLoad.Content(listOf(first, alternative)),
                nextCatalogCursor = alternative,
                selected = ManualEntryLoad.Content(source),
            ),
        )
        var visible by androidx.compose.runtime.mutableStateOf(true)
        val actions = mutableListOf<ManualActivityEntryAction>()
        compose.setContent {
            LifeTracingTheme {
                if (visible) ManualActivityEntryScreen(state, { actions += it }, {}, readCurrent = { state })
            }
        }
        compose.onNodeWithTag("manual-history-source").performClick()
        compose.onNodeWithTag("manual-history-activity-${first.id.value}").assertIsSelected()
        val oldSelect =
            compose
                .onNodeWithTag("manual-history-activity-${alternative.id.value}")
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        val oldMore =
            compose
                .onNodeWithTag("manual-history-load-more")
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.runOnIdle {
            state = state.copy(catalog = ManualEntryLoad.Content(listOf(second)), nextCatalogCursor = null)
            oldSelect()
            oldMore()
        }
        compose.runOnIdle { assertEquals(emptyList<ManualActivityEntryAction>(), actions) }
        val current = compose.onNodeWithTag("manual-history-activity-${second.id.value}")
        val outgoing = current.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        current.revealInViewport().performClick()
        compose.runOnIdle { assertEquals(listOf(ManualActivityEntryAction.Select(second.activityId)), actions) }
        compose.runOnIdle { visible = false }
        compose.runOnIdle {
            outgoing()
            oldSelect()
            oldMore()
        }
        compose.runOnIdle { assertEquals(1, actions.size) }
    }

    @Test
    fun emptyLoadingFailureAndExhaustedCatalogExposeSeparateRecoveryStates() {
        var state by androidx.compose.runtime.mutableStateOf(
            ManualActivityEntryState(catalog = ManualEntryLoad.Loading),
        )
        val actions = mutableListOf<ManualActivityEntryAction>()
        compose.setContent {
            LifeTracingTheme { ManualActivityEntryScreen(state, { actions += it }, {}, readCurrent = { state }) }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        compose.onNodeWithText(context.getString(R.string.manual_history_loading)).assertExists()
        compose.runOnIdle { state = state.copy(catalog = ManualEntryLoad.Content(emptyList())) }
        compose.onNodeWithText(context.getString(R.string.manual_history_catalog_empty)).assertExists()
        compose.onNodeWithTag("manual-history-load-more").assertDoesNotExist()
        compose.runOnIdle {
            state =
                state.copy(
                    catalog = ManualEntryLoad.Failure(ManualEntryIssue.CATALOG_READ_FAILURE),
                )
        }
        compose.onNodeWithTag("manual-history-catalog-retry").revealInViewport().performClick()
        compose.runOnIdle { assertEquals(listOf(ManualActivityEntryAction.RetryCatalog), actions) }
        val item =
            TemplateChoice(
                LibraryTemplateId.Activity(ActivityTemplateId("source")),
                "Source",
                null,
                PlanActivityRowMetadata(TimeTrackingMode.NO_LIVE_TRACKING, null),
            )
        compose.runOnIdle { state = state.copy(catalog = ManualEntryLoad.Content(listOf(item))) }
        compose.onNodeWithText(context.getString(R.string.manual_history_catalog_end)).assertDoesNotExist()
        compose.onNodeWithTag("manual-history-activity-source").assertIsEnabled()
        compose.onNodeWithTag("manual-history-load-more").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(catalogPageNumber = 2) }
        compose.onNodeWithText(context.getString(R.string.manual_history_catalog_end)).assertExists()
        compose.onNodeWithTag("manual-history-load-more").assertDoesNotExist()
    }

    @Test
    fun unrelatedCatalogPublicationPreservesNativeInputFocusWithoutDispatchingAnyAction() {
        var state by androidx.compose.runtime.mutableStateOf(
            ManualActivityEntryState(
                catalog = ManualEntryLoad.Content(emptyList()),
                selected = ManualEntryLoad.Content(template(TimeTrackingMode.STOPWATCH)),
            ),
        )
        val actions = mutableListOf<ManualActivityEntryAction>()
        compose.setContent {
            LifeTracingTheme { ManualActivityEntryScreen(state, { actions += it }, {}, readCurrent = { state }) }
        }
        keyboard.enter()
        compose.onNodeWithTag("manual-history-completed").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag("manual-history-completed").assertIsFocused()
        compose.runOnIdle { state = state.copy(catalog = ManualEntryLoad.Content(emptyList()), catalogPageNumber = 2) }
        compose.onNodeWithTag("manual-history-completed").assertIsFocused()
        compose.runOnIdle { assertEquals(emptyList<ManualActivityEntryAction>(), actions) }
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun failedTerminalCatalogRetryRestoresSelectableLastPageAndRevokesRetry() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val source = template(TimeTrackingMode.NO_LIVE_TRACKING)
        val rows =
            (0 until 100).map { index ->
                TemplateChoice(
                    LibraryTemplateId.Activity(ActivityTemplateId("page-$index")),
                    "Duplicate",
                    null,
                    PlanActivityRowMetadata(TimeTrackingMode.NO_LIVE_TRACKING, null),
                )
            }
        val cursors = mutableListOf<ActivityTemplateId?>()
        val templateReads = mutableListOf<ActivityTemplateId>()
        val controller =
            ManualActivityEntryController(
                scope,
                { request ->
                    val cursor = request.after
                    cursors += cursor?.activityId
                    if (cursors.size == 3) error("One-time continuation failure")
                    val start = cursor?.let { rows.indexOf(it) + 1 } ?: 0
                    CatalogPage(rows.drop(start).take(MANUAL_ACTIVITY_CATALOG_PAGE_SIZE))
                },
                { id ->
                    templateReads += id
                    source.copy(id = id)
                },
                { _, _ -> error("No overlap query before Save") },
                { error("No writer before Save") },
                { error("No writer before Save") },
            )
        try {
            compose.setContent { LifeTracingTheme { ManualActivityEntryRoute(controller, {}, {}) } }
            compose.onNodeWithTag("manual-history-activity-page-0").revealInViewport().performClick()
            val selected = compose.runOnIdle { controller.state.value.selected }
            compose.onNodeWithTag("manual-history-source").performClick()
            repeat(2) { compose.onNodeWithTag("manual-history-load-more").revealInViewport().performClick() }
            val retry = compose.onNodeWithTag("manual-history-catalog-retry")
            retry.revealInViewport().assertIsEnabled()
            val oldRetry = retry.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            retry.performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("manual-history-catalog-retry").assertDoesNotExist()
            compose.onNodeWithTag("manual-history-load-more").assertDoesNotExist()
            compose.runOnIdle {
                val state = controller.state.value
                assertEquals(rows.subList(50, 100), (state.catalog as ManualEntryLoad.Content).value)
                assertEquals(2, state.catalogPageNumber)
                assertFalse(state.canLoadMore)
                assertTrue(selected === state.selected)
                assertEquals(listOf(rows[0].activityId), templateReads)
                oldRetry()
                assertEquals(listOf(null, rows[49].activityId, rows[99].activityId, rows[99].activityId), cursors)
            }
            val target = compose.onNodeWithTag("manual-history-activity-page-73")
            target.revealInViewport().assertIsEnabled()
            keyboard.enter(target)
            target.performSemanticsAction(SemanticsActions.RequestFocus)
            keyboard.awaitFocus(target)
            target.performKeyInput { pressKey(Key.Enter) }
            compose.onNodeWithTag("manual-history-source").performClick()
            target.assertIsSelected()
            compose.runOnIdle {
                oldRetry()
                assertEquals(rows[73].activityId, controller.state.value.selectedTemplateId)
                assertEquals(listOf(rows[0].activityId, rows[73].activityId), templateReads)
                assertEquals(4, cursors.size)
            }
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun repeatedImmediateReadFailureKeepsTheProductionRouteRetryActionable() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val reads =
            java.util.concurrent.atomic
                .AtomicInteger()
        val controller =
            ManualActivityEntryController(
                scope,
                {
                    reads.incrementAndGet()
                    error("Read failure")
                },
                { error("No source selected") },
                { _, _ -> error("No interval selected") },
                { error("No Save requested") },
                { error("No Save requested") },
            )
        try {
            compose.setContent { LifeTracingTheme { ManualActivityEntryRoute(controller, {}, {}) } }
            repeat(3) { attempt ->
                compose.onNodeWithTag("manual-history-catalog-retry").revealInViewport().performClick()
                compose.runOnIdle { assertEquals(attempt + 2, reads.get()) }
            }
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    @Test
    fun replacingControllerWithEqualFailureContentKeepsCurrentRouteActionsAndRevokesOldCallbacks() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val firstReads =
            java.util.concurrent.atomic
                .AtomicInteger()
        val secondReads =
            java.util.concurrent.atomic
                .AtomicInteger()

        fun failingController(reads: java.util.concurrent.atomic.AtomicInteger) =
            ManualActivityEntryController(
                scope,
                {
                    reads.incrementAndGet()
                    error("Read failure")
                },
                { error("No source selected") },
                { _, _ -> error("No interval selected") },
                { error("No Save requested") },
                { error("No Save requested") },
            )
        val first = failingController(firstReads)
        val second = failingController(secondReads)
        var controller by androidx.compose.runtime.mutableStateOf(first)
        try {
            compose.setContent { LifeTracingTheme { ManualActivityEntryRoute(controller, {}, {}) } }
            val oldRetry =
                compose
                    .onNodeWithTag("manual-history-catalog-retry")
                    .fetchSemanticsNode()
                    .config[SemanticsActions.OnClick]
                    .action!!
            compose.runOnIdle {
                first.close()
                controller = second
            }
            compose.waitForIdle()
            compose.runOnIdle { oldRetry() }
            compose.onNodeWithTag("manual-history-catalog-retry").revealInViewport().performClick()
            compose.runOnIdle {
                assertEquals(1, firstReads.get())
                assertEquals(2, secondReads.get())
            }
        } finally {
            first.close()
            second.close()
            scope.cancel()
        }
    }

    @Test
    fun hiddenRouteExposesDisabledNativeTargetsForEditingAndOverlapCommands() {
        val source = template(TimeTrackingMode.STOPWATCH)
        val row =
            TemplateChoice(
                LibraryTemplateId.Activity(source.id),
                source.name,
                null,
                PlanActivityRowMetadata(source.timeTrackingMode, null),
            )
        val start = Instant.parse("2026-09-16T09:00:00Z")
        val end = start.plusSeconds(60)
        var state by androidx.compose.runtime.mutableStateOf(
            ManualActivityEntryState(
                catalog = ManualEntryLoad.Content(listOf(row)),
                selected = ManualEntryLoad.Content(source),
                startedText = "2026-09-16 09:00",
                completedText = "2026-09-16 09:01",
                entryZoneId = ZoneOffset.UTC,
                command = ManualEntryCommand.Failure(ManualEntryIssue.SAVE_FAILURE),
            ),
        )
        var calls = 0
        compose.setContent {
            LifeTracingTheme { ManualActivityEntryScreen(state, { calls++ }, { calls++ }, isRouteVisible = false) }
        }
        for (tag in listOf(
            "manual-history-source",
            "manual-history-started",
            "manual-history-completed",
            "manual-history-save",
            "manual-history-command-retry",
        )) {
            compose.onNodeWithTag(tag).assertIsNotEnabled()
        }
        compose.onNodeWithTag("manual-history-command-retry").assertContentDescriptionEquals(
            ApplicationProvider.getApplicationContext<Context>().getString(R.string.manual_history_retry_save),
        )
        compose.runOnIdle {
            state =
                state.copy(
                    command =
                        ManualEntryCommand.Overlap(
                            ManualEntryProposal(
                                ActivityEntrySource.Template(source.id),
                                source.revision,
                                start,
                                end,
                                end.plusSeconds(1),
                                ZoneOffset.UTC,
                                emptyList(),
                            ),
                        ),
                )
        }
        compose.onNodeWithTag("manual-history-overlap-cancel").assertIsNotEnabled()
        compose.onNodeWithTag("manual-history-overlap-proceed").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(0, calls) }
    }

    @Test
    fun lifecycleResumeReenablesNativeControlsAndRevokesCallbacksFromBeforePause() {
        class EntryOwner : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        val owner = compose.runOnIdle { EntryOwner().also { it.registry.currentState = Lifecycle.State.STARTED } }
        val state =
            ManualActivityEntryState(
                catalog = ManualEntryLoad.Content(emptyList()),
                selected = ManualEntryLoad.Content(template(TimeTrackingMode.NO_LIVE_TRACKING)),
                completedText = "2026-09-16 10:00",
            )
        var calls = 0
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                LifeTracingTheme { ManualActivityEntryScreen(state, { calls++ }, { calls++ }) }
            }
        }
        compose.onNodeWithTag("manual-history-save").assertIsNotEnabled()
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.onNodeWithTag("manual-history-save").assertIsEnabled()
        val oldSave =
            compose
                .onNodeWithTag("manual-history-save")
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.runOnIdle {
            owner.registry.currentState = Lifecycle.State.STARTED
            oldSave()
        }
        compose.onNodeWithTag("manual-history-save").assertIsNotEnabled()
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.onNodeWithTag("manual-history-save").assertIsEnabled()
        compose.runOnIdle {
            oldSave()
            assertEquals(0, calls)
        }
        compose.onNodeWithTag("manual-history-save").revealInViewport().performClick()
        compose.runOnIdle { assertEquals(1, calls) }
    }

    private fun show(
        state: ManualActivityEntryState,
        onAction: (ManualActivityEntryAction) -> Unit = {},
    ) {
        compose.setContent {
            LifeTracingTheme {
                ManualActivityEntryScreen(state, onAction, {})
            }
        }
    }

    private fun showInteractive() {
        compose.setContent {
            LifeTracingTheme {
                var state by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(
                        ManualActivityEntryState(
                            catalog = ManualEntryLoad.Content(emptyList()),
                            selected = ManualEntryLoad.Content(fieldTemplate()),
                            completedText = "2026-09-16 10:00",
                            values =
                                mapOf(
                                    ActivityTemplateFieldId("number") to
                                        ManualEntryFieldDraft(CustomFieldType.NUMBER, numberText = "0"),
                                    ActivityTemplateFieldId("text") to
                                        ManualEntryFieldDraft(CustomFieldType.TEXT, text = ""),
                                    ActivityTemplateFieldId("category") to
                                        ManualEntryFieldDraft(
                                            CustomFieldType.CATEGORY,
                                            selectedOptionId = CategoryOptionId("option-a"),
                                        ),
                                ),
                        ),
                    )
                }
                ManualActivityEntryScreen(
                    state,
                    { action ->
                        val id =
                            when (action) {
                                is ManualActivityEntryAction.SetMissing -> action.id
                                is ManualActivityEntryAction.SetPresent -> action.id
                                is ManualActivityEntryAction.EditText -> action.id
                                is ManualActivityEntryAction.SelectCategory -> action.id
                                else -> null
                            }
                        if (id != null) {
                            val draft = state.values.getValue(id)
                            val changed =
                                when (action) {
                                    is ManualActivityEntryAction.SetMissing -> draft.copy(missing = true)
                                    is ManualActivityEntryAction.SetPresent -> draft.copy(missing = false)
                                    is ManualActivityEntryAction.EditText ->
                                        draft.copy(
                                            text = action.text,
                                            missing = false,
                                        )
                                    is ManualActivityEntryAction.SelectCategory ->
                                        draft.copy(selectedOptionId = action.optionId, missing = false)
                                    else -> draft
                                }
                            state = state.copy(values = state.values + (id to changed))
                        }
                    },
                    {},
                )
            }
        }
    }

    private fun template(mode: TimeTrackingMode): ActivityTemplate =
        ActivityTemplate(
            ActivityTemplateId("template"),
            "Template",
            null,
            mode,
            if (mode == TimeTrackingMode.TIMER) Duration.ofSeconds(90) else null,
            StatisticsSeriesId("series"),
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )

    private fun fieldTemplate(): ActivityTemplate =
        template(TimeTrackingMode.NO_LIVE_TRACKING).copy(
            fields =
                listOf(
                    ActivityTemplateField(
                        ActivityTemplateFieldId("number"),
                        0,
                        "Number",
                        CustomFieldType.NUMBER,
                        defaultNumberScaled = 0,
                        createdAt = Instant.EPOCH,
                        updatedAt = Instant.EPOCH,
                    ),
                    ActivityTemplateField(
                        ActivityTemplateFieldId("text"),
                        1,
                        "Text",
                        CustomFieldType.TEXT,
                        defaultText = "",
                        createdAt = Instant.EPOCH,
                        updatedAt = Instant.EPOCH,
                    ),
                    ActivityTemplateField(
                        ActivityTemplateFieldId("category"),
                        2,
                        "Category",
                        CustomFieldType.CATEGORY,
                        defaultCategoryOptionId = CategoryOptionId("option-a"),
                        createdAt = Instant.EPOCH,
                        updatedAt = Instant.EPOCH,
                        categoryOptions =
                            listOf(
                                CategoryOption(CategoryOptionId("option-a"), 0, "A"),
                                CategoryOption(CategoryOptionId("option-b"), 1, "B"),
                                CategoryOption(CategoryOptionId("archived"), 2, "Archived", true),
                            ),
                    ),
                ),
        )

    private fun Context.localized(locale: Locale): Context =
        createConfigurationContext(Configuration(resources.configuration).apply { setLocale(locale) })
}
