package com.alexandr5476.lifetracing.editor

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityStep
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSourceStatus
import com.alexandr5476.lifetracing.domain.CatalogMainNumber
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.SequenceCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.SequenceFieldDraft
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceNodeId
import com.alexandr5476.lifetracing.domain.SequenceRepeatBlock
import com.alexandr5476.lifetracing.domain.SequenceRepeatBlockDraft
import com.alexandr5476.lifetracing.domain.SequenceStepOverrides
import com.alexandr5476.lifetracing.domain.SequenceTemplate
import com.alexandr5476.lifetracing.domain.SequenceTemplateAuthoringState
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance
import com.alexandr5476.lifetracing.ui.durationLabel
import com.alexandr5476.lifetracing.ui.hasClickLabel
import com.alexandr5476.lifetracing.ui.hasLongPressLabel
import com.alexandr5476.lifetracing.ui.nativeFailureReport
import com.alexandr5476.lifetracing.ui.onLazyNode
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.Locale

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class SequenceTemplateEditorScreenPresentationTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val keyboard = KeyboardInputFixture(composeTestRule)

    @Test
    fun submissionStaysInReachAtTheTitleOfALongSequence() {
        val controller = existingController(manipulationAuthoring())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        sequenceInput(R.string.sequence_editor_name).performTextReplacement("Long sequence")
        composeTestRule.onNodeWithTag("sequence-editor-save").assertIsDisplayed().assertIsEnabled()
        controller.close()
    }

    @Test
    fun applyAndDiscardStayInReachWhenOrganisingALaterStep() {
        val controller = existingController(manipulationAuthoring())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        nativeManipulationNode(controller, "c", enter = true).performSemanticsAction(SemanticsActions.OnLongClick)
        val row = nativeManipulationNode(controller, "c").assertIsDisplayed()
        val apply = composeTestRule.onNodeWithText(text(R.string.sequence_editor_apply)).assertIsDisplayed()
        val cancel =
            composeTestRule
                .onNodeWithContentDescription(
                    text(R.string.sequence_editor_manipulation_cancel),
                ).assertIsDisplayed()
        val step = row.fetchSemanticsNode().touchBoundsInRoot
        assertFalse(step.overlaps(apply.fetchSemanticsNode().touchBoundsInRoot))
        assertFalse(step.overlaps(cancel.fetchSemanticsNode().touchBoundsInRoot))
        cancel.performClick()
        assertNull(controller.state.value.manipulation)
        composeTestRule.onNodeWithTag("sequence-editor-save").assertIsDisplayed()
        controller.close()
    }

    @Test
    fun sourceActionsRemainVisibleAcrossCanonicalReloadsAndNewSourceRelink() {
        val stepId = SequenceNodeId("source-step")
        val sourceId = ActivityTemplateId("source")
        val newSourceId = ActivityTemplateId("new-source")
        var canonical = linkedAuthoring(stepId, ActivitySnapshotId("snapshot-1"), sourceId, 1, 1)
        val revisions = mutableMapOf(sourceId to 1L)
        var libraryRefreshes = 0
        var sourceLoads = 0
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(canonical.sequence.id),
                { canonical },
                { CatalogPage() },
                { _, _, _ -> error("Create is not used") },
                { _, _, _, _ -> error("Save is not used") },
                Instant::now,
                loadSourceStatuses = { ids ->
                    sourceLoads++
                    ids
                        .mapNotNull { id ->
                            revisions[id]?.let { id to ActivityTemplateSourceStatus(id, it, false) }
                        }.toMap()
                },
                updateFromSource = { _, _, _, _ ->
                    canonical = linkedAuthoring(stepId, ActivitySnapshotId("snapshot-2"), sourceId, 1, 2)
                },
                updateSource = { _, _, _, _, _, _ -> revisions[sourceId] = 2 },
                saveAsNewSource = { _, _, _, _ ->
                    revisions[newSourceId] = 1
                    canonical = linkedAuthoring(stepId, ActivitySnapshotId("snapshot-3"), newSourceId, 1, 3)
                },
            )
        val session = SequenceTemplateEditorRouteSession(controller.target, controller)
        val compositionGeneration = mutableStateOf(0)
        composeTestRule.setEditorContent {
            LifeTracingTheme {
                key(compositionGeneration.value) {
                    SequenceTemplateEditorRoute(
                        controller,
                        onApplied = { generation -> session.deliverApplied(generation) { libraryRefreshes++ } },
                    ) {}
                }
            }
        }
        awaitReady(controller)

        composeTestRule.onLazyNode(hasClickLabel(text(R.string.sequence_editor_edit_step))).performClick()
        assertSourceActionsVisible()
        assertEquals(1, sourceLoads)
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_update_from_source)))
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) { controller.state.value.appliedGeneration == 1L }
        assertSourceActionsVisible()
        composeTestRule
            .onLazyNode(
                hasText(text(R.string.sequence_editor_update_source)),
            ).revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) { controller.state.value.appliedGeneration == 2L }
        assertEquals(
            2L,
            controller.state.value.sourceStatuses
                .getValue(sourceId)
                .takeUnless { it.isArchived }
                ?.revision,
        )
        assertSourceActionsVisible()
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_save_as_new_template)))
            .revealInViewport()
            .performClick()
        composeTestRule.waitUntil(5_000) { controller.state.value.appliedGeneration == 3L }
        assertEquals(newSourceId, controller.state.value.stepSourceIds[stepId])
        assertSourceActionsVisible()
        assertEquals(4, sourceLoads)
        composeTestRule.waitUntil(5_000) { libraryRefreshes == 3 }
        composeTestRule.runOnIdle { compositionGeneration.value++ }
        composeTestRule.waitForIdle()
        assertEquals(3, libraryRefreshes)
        controller.close()
    }

    @Test
    fun localAndArchivedCommittedStepsOfferOnlySaveAsNew() {
        val localSnapshot = ActivitySnapshotId("local-snapshot")
        val archivedSnapshot = ActivitySnapshotId("archived-snapshot")
        val archivedSource = ActivityTemplateId("archived-source")
        val authoring =
            SequenceTemplateAuthoringState(
                SequenceTemplate(
                    SequenceTemplateId("availability-sequence"),
                    "Availability",
                    null,
                    StatisticsSeriesId("availability-series"),
                    createdAt = Instant.EPOCH,
                    updatedAt = Instant.EPOCH,
                    nodes =
                        listOf(
                            ActivityStep(SequenceNodeId("local-step"), 0, localSnapshot),
                            ActivityStep(SequenceNodeId("archived-step"), 1, archivedSnapshot),
                        ),
                ),
                mapOf(
                    localSnapshot to snapshot(localSnapshot, "Local activity"),
                    archivedSnapshot to
                        snapshot(archivedSnapshot, "Archived activity").copy(
                            sourceTemplateId = archivedSource,
                            sourceRevision = 1,
                        ),
                ),
            )
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(authoring.sequence.id),
                { authoring },
                { CatalogPage() },
                { _, _, _ -> error("Create is not used") },
                { _, _, _, _ -> error("Save is not used") },
                Instant::now,
                loadSourceStatuses = {
                    mapOf(archivedSource to ActivityTemplateSourceStatus(archivedSource, 1, true))
                },
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)

        composeTestRule
            .onAllNodes(hasClickLabel(text(R.string.sequence_editor_edit_step)))[1]
            .revealInViewport()
            .performClick()
        assertOnlySaveAsNewVisible()
        composeTestRule.onNodeWithTag("step-editor-done").revealInViewport().performClick()

        composeTestRule
            .onAllNodes(hasClickLabel(text(R.string.sequence_editor_edit_step)))[0]
            .revealInViewport()
            .performClick()
        assertOnlySaveAsNewVisible()
        controller.close()
    }

    @Test
    fun compactRowsKeepPendingAndLocalStepsIdentifiable() {
        val choices =
            listOf(
                choice("bench", "Bench press", TimeTrackingMode.STOPWATCH),
                choice(
                    "pushups",
                    "Push-ups",
                    TimeTrackingMode.STOPWATCH,
                    mainValue = "Reps",
                    unit = "reps",
                    value = 15_000,
                ),
                choice("rest", "Rest", TimeTrackingMode.TIMER, Duration.ofSeconds(90)),
                choice("stretch", "Stretch", TimeTrackingMode.NO_LIVE_TRACKING),
                choice(
                    "read",
                    "Read",
                    TimeTrackingMode.NO_LIVE_TRACKING,
                    mainValue = "Pages",
                    unit = "pages",
                    value = 20_000,
                ),
                choice("count", "Count", TimeTrackingMode.NO_LIVE_TRACKING, mainValue = "Reps", unit = "reps"),
            )
        val controller = controller(choices)
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        controller.loadActivityPicker()
        composeTestRule
            .waitUntil(5_000) {
                controller.state.value.availableActivities
                    .isNotEmpty()
            }

        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            step(
                                "bench-step",
                                0,
                                StepActivityDraft.FromTemplate(ActivityTemplateId("bench")),
                            ),
                        ),
                )
            }
        }
        composeTestRule.onNodeWithText("Bench press").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stopwatch").assertIsDisplayed()

        showPending(controller, "pushups", "pushups-step")
        composeTestRule.onNodeWithText("Push-ups").assertIsDisplayed()
        composeTestRule.onNodeWithText("15 reps").assertIsDisplayed()

        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            step(
                                "rest-step",
                                0,
                                StepActivityDraft.FromTemplate(ActivityTemplateId("rest")),
                            ),
                        ),
                )
            }
        }
        composeTestRule.onNodeWithText("Rest").assertIsDisplayed()
        composeTestRule
            .onNodeWithText(composeTestRule.activity.resources.durationLabel(Duration.ofSeconds(90)))
            .assertIsDisplayed()
        val spoken = composeTestRule.activity.resources.spokenDuration(Duration.ofSeconds(90))
        composeTestRule.onNodeWithText("Rest").assert(
            SemanticsMatcher("Step reports the timer along with its source") {
                it.config.getOrNull(SemanticsProperties.StateDescription)?.contains(spoken) == true
            },
        )

        showPending(controller, "stretch", "stretch-step")
        composeTestRule.onNodeWithText("Stretch").assertIsDisplayed()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_complete_only)).assertIsDisplayed()

        showPending(controller, "read", "read-step")
        composeTestRule.onNodeWithText("Read").assertIsDisplayed()
        composeTestRule.onNodeWithText("20 pages").assertIsDisplayed()

        showPending(controller, "count", "count-step")
        composeTestRule.onNodeWithText("Count").assertIsDisplayed()
        composeTestRule.onNodeWithText("reps").assertIsDisplayed()
        composeTestRule.onNodeWithText("0 reps").assertDoesNotExist()
        composeTestRule.onLazyNode(hasClickLabel(text(R.string.sequence_editor_edit_step))).performClick()
        composeTestRule
            .onNodeWithText(text(R.string.sequence_editor_pending_source_configuration))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_save_as_new_template)).assertDoesNotExist()
        assertEquals(
            1,
            composeTestRule
                .onAllNodes(hasText(text(R.string.sequence_editor_inherit)) and isSelected())
                .fetchSemanticsNodes()
                .size,
        )

        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            step(
                                "frozen-main",
                                0,
                                StepActivityDraft.Existing(
                                    ActivitySnapshotId("frozen-main-snapshot"),
                                    ActivitySnapshotDraft(
                                        "Frozen push-ups",
                                        null,
                                        TimeTrackingMode.STOPWATCH,
                                        null,
                                        fields =
                                            listOf(
                                                ActivitySnapshotFieldDraft(
                                                    DraftIdentity.Existing(ActivitySnapshotFieldId("frozen-reps")),
                                                    null,
                                                    0,
                                                    "Reps",
                                                    type = CustomFieldType.NUMBER,
                                                    unit = "reps",
                                                    displayPrecision = 0,
                                                    defaultNumberScaled = 18_000,
                                                    isMainValue = true,
                                                ),
                                            ),
                                    ),
                                ),
                            ),
                        ),
                )
            }
        }
        composeTestRule.onNodeWithText("Frozen push-ups").assertIsDisplayed()
        composeTestRule.onNodeWithText("18 reps").assertIsDisplayed()

        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            step(
                                "existing-step",
                                0,
                                StepActivityDraft.Existing(
                                    ActivitySnapshotId("frozen"),
                                    ActivitySnapshotDraft(
                                        "Frozen stretch",
                                        null,
                                        TimeTrackingMode.NO_LIVE_TRACKING,
                                        null,
                                    ),
                                ),
                            ),
                        ),
                )
            }
        }
        composeTestRule.onNodeWithText("Frozen stretch").assertIsDisplayed()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_complete_only)).assertIsDisplayed()

        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            step(
                                "local-step",
                                0,
                                StepActivityDraft.Local(
                                    ActivitySnapshotDraft(
                                        "Local stretch",
                                        null,
                                        TimeTrackingMode.NO_LIVE_TRACKING,
                                        null,
                                    ),
                                ),
                            ),
                        ),
                )
            }
        }
        composeTestRule.onNodeWithText("Local stretch").assertIsDisplayed()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_complete_only)).assertIsDisplayed()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_linked_step)).assertDoesNotExist()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_local_step)).assertDoesNotExist()
        controller.close()
    }

    @Test
    fun oneCompactPickerServesTopLevelAndDoesNotRenderItsCatalogUntilOpened() {
        val choice = choice("foldered", "Foldered activity", TimeTrackingMode.TIMER, Duration.ofSeconds(45))
        val controller = controller(listOf(choice))
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)

        composeTestRule.onNodeWithText("Foldered activity").assertDoesNotExist()
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_add_step))).assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("step-choose-template").performClick()
        composeTestRule.onNodeWithText("Foldered activity").assertIsDisplayed().performClick()

        composeTestRule.runOnIdle {
            val activity =
                (
                    controller.state.value
                        .readyDraft()!!
                        .nodes
                        .single() as SequenceNodeDraft.Step
                ).value
                    .activity
            assertEquals(StepActivityDraft.FromTemplate(ActivityTemplateId("foldered")), activity)
        }
        composeTestRule.onNodeWithText("Foldered activity").revealInViewport().assertIsDisplayed()
        controller.close()
    }

    @Test
    fun settingsAreDisclosedAndInvalidCountdownRemainsVisible() {
        val controller = controller(emptyList())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)

        val countdown = text(R.string.sequence_editor_start_countdown)
        composeTestRule.onNode(hasText(countdown) and hasSetTextAction()).assertDoesNotExist()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_settings)).performClick()
        composeTestRule
            .onNode(hasText(countdown) and hasSetTextAction())
            .revealInViewport()
            .assertIsDisplayed()
            .performTextReplacement("-1")
        composeTestRule.onNodeWithText("-1").assertIsDisplayed()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_invalid_number)).assertIsDisplayed()
        assertTrue(controller.state.value.inputIsInvalid(SequenceEditorInputKey.SEQUENCE_START_COUNTDOWN))
        controller.close()
    }

    @Test
    fun largeRepeatChildrenRemainLazy() {
        val choices = List(200) { choice("activity-$it", "Activity $it", TimeTrackingMode.STOPWATCH) }
        val controller = controller(choices)
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.runOnIdle { controller.loadActivityPicker() }
        composeTestRule.waitUntil(5_000) { controller.state.value.availableActivities == choices }
        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            SequenceNodeDraft.Repeat(
                                SequenceRepeatBlockDraft(
                                    DraftIdentity.New("repeat"),
                                    0,
                                    2,
                                    choices.mapIndexed { index, choice ->
                                        ActivityStepDraft(
                                            DraftIdentity.New("step-$index"),
                                            index,
                                            StepActivityDraft.FromTemplate(choice.activityId),
                                        )
                                    },
                                ),
                            ),
                        ),
                )
            }
        }

        composeTestRule.onNodeWithText("Activity 199").assertDoesNotExist()
        val label = text(R.string.sequence_editor_repeat_label, 2)
        composeTestRule.onLazyNode(hasText(label)).assertIsDisplayed()
        composeTestRule.onLazyNode(hasText("Activity 0")).assertIsDisplayed()
        composeTestRule.onNodeWithText("Activity 199").assertDoesNotExist()
        val child = text(R.string.sequence_editor_repeat_child_label, label)
        composeTestRule.onAllNodesWithText(child)[0].assertIsDisplayed()
        repeatAddStep(repetitions = 2, position = 1).assertIsDisplayed()
        controller.close()
    }

    @Test
    fun topLevelAndRepeatAddStepShareTheBoundedPicker() {
        val choice = choice("shared", "Shared activity", TimeTrackingMode.STOPWATCH)
        val controller = controller(listOf(choice))
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            SequenceNodeDraft.Repeat(
                                SequenceRepeatBlockDraft(DraftIdentity.New("repeat"), 0, 3, emptyList()),
                            ),
                        ),
                )
            }
        }

        composeTestRule.onNodeWithText("Shared activity").assertDoesNotExist()
        repeatAddStep(repetitions = 3, position = 1).assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("step-choose-template").performClick()
        composeTestRule.onNodeWithText("Shared activity").assertIsDisplayed().performClick()
        composeTestRule.runOnIdle {
            val repeat =
                controller.state.value
                    .readyDraft()!!
                    .nodes
                    .single() as SequenceNodeDraft.Repeat
            assertEquals(
                StepActivityDraft.FromTemplate(choice.activityId),
                repeat.value.children
                    .single()
                    .activity,
            )
        }
        controller.close()
    }

    @Test
    fun finiteChoicesExposeTheirCurrentSelectedValue() {
        val controller = controller(emptyList())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    fields =
                        listOf(
                            SequenceFieldDraft(
                                DraftIdentity.New("sequence-category"),
                                0,
                                "Mood",
                                CustomFieldType.CATEGORY,
                                defaultCategoryOption = DraftIdentity.New("calm"),
                                categoryOptions =
                                    listOf(
                                        SequenceCategoryOptionDraft(DraftIdentity.New("calm"), 0, "Calm"),
                                    ),
                            ),
                        ),
                    nodes =
                        listOf(
                            step(
                                "timer-step",
                                0,
                                StepActivityDraft.Local(
                                    ActivitySnapshotDraft(
                                        "Intervals",
                                        null,
                                        TimeTrackingMode.TIMER,
                                        Duration.ofSeconds(30),
                                        settings =
                                            com.alexandr5476.lifetracing.domain.ActivityTemplateSettings(
                                                timerZeroBehavior = TimerZeroBehavior.OVERTIME,
                                            ),
                                        fields =
                                            listOf(
                                                ActivitySnapshotFieldDraft(
                                                    DraftIdentity.New("local-text"),
                                                    null,
                                                    0,
                                                    "Notes",
                                                    type = CustomFieldType.TEXT,
                                                ),
                                                ActivitySnapshotFieldDraft(
                                                    DraftIdentity.New("local-category"),
                                                    null,
                                                    1,
                                                    "Effort",
                                                    type = CustomFieldType.CATEGORY,
                                                    categoryOptions =
                                                        listOf(
                                                            ActivitySnapshotCategoryOptionDraft(
                                                                DraftIdentity.New("easy"),
                                                                null,
                                                                0,
                                                                "Easy",
                                                            ),
                                                        ),
                                                ),
                                            ),
                                    ),
                                ),
                            ).let { node ->
                                SequenceNodeDraft.Step(
                                    node.value.copy(
                                        overrides =
                                            SequenceStepOverrides(
                                                timerZeroBehavior = TimerZeroBehavior.FINISH,
                                                timerEndSound = false,
                                                timerEndVibration = true,
                                                keepScreenAwake = null,
                                            ),
                                    ),
                                )
                            },
                        ),
                )
            }
        }

        composeTestRule.onNode(hasText("Category") and isSelected()).assertIsSelected()
        composeTestRule
            .onNode(hasText(text(R.string.activity_editor_default)) and isSelected())
            .revealInViewport()
            .assertIsSelected()
            .performClick()
        assertNull(singleSequenceField(controller).defaultCategoryOption)
        verifyCheckboxDefault(controller)
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(fields = emptyList()) } }
        composeTestRule
            .onLazyNode(
                hasClickLabel(text(R.string.sequence_editor_edit_step)),
            ).revealInViewport()
            .performClick()
        val location = text(R.string.sequence_manipulation_top_step, "Intervals", 1)
        val name = text(R.string.activity_editor_field_context, text(R.string.activity_editor_category), 2, "Effort")
        val field = text(R.string.activity_editor_control_context, name, location)
        val option = text(R.string.activity_editor_option_context, field, 1, "Easy")
        val target = text(R.string.activity_editor_control_context, text(R.string.activity_editor_make_default), option)
        composeTestRule
            .onNode(hasContentDescription(target))
            .revealInViewport()
            .assertIsNotSelected()
        composeTestRule.onNode(hasText("Timer") and isSelected()).revealInViewport().assertIsSelected()
        composeTestRule
            .onNode(hasText(text(R.string.sequence_editor_timer_zero_finish)) and isSelected())
            .revealInViewport()
            .assertIsSelected()
        composeTestRule.onNode(hasText("Text") and isSelected()).revealInViewport().assertIsSelected()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_inherit)).assertDoesNotExist()
        controller.close()
    }

    @Test
    fun stepRowOffersEditAndStructureWithoutPermanentControls() {
        val controller = existingController(manipulationAuthoring())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        val context = text(R.string.sequence_manipulation_top_step, "Same", 1)
        val edit = text(R.string.activity_editor_control_context, text(R.string.sequence_editor_edit_step), context)
        val move = text(R.string.activity_editor_control_context, text(R.string.sequence_manipulation_enter), context)
        val row = composeTestRule.onLazyNode(hasContentDescription(edit))
        val previous = row.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        assertEquals(move, row.fetchSemanticsNode().config[SemanticsActions.OnLongClick].label)
        composeTestRule.onNodeWithText(text(R.string.sequence_manipulation_enter)).assertDoesNotExist()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_edit_step)).assertDoesNotExist()
        composeTestRule.onNodeWithTag(moveTag("a"), useUnmergedTree = true).assertDoesNotExist()
        row.performClick()
        composeTestRule.onNodeWithTag("step-editor-done").assertIsDisplayed().performClick()
        assertNull(controller.state.value.manipulation)
        val current = composeTestRule.onLazyNode(hasContentDescription(edit))
        current.performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule.runOnIdle { previous() }
        assertEquals(
            DraftIdentity.Existing(SequenceNodeId("a")),
            controller.state.value.manipulation
                ?.selected,
        )
        composeTestRule.onNodeWithTag("step-editor-done").assertDoesNotExist()
        composeTestRule.runOnIdle { controller.discardManipulation() }
        composeTestRule.onNodeWithTag("step-editor-done").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun activeStepCanBeEditedInsideStructureAndDiscardDoesNotOpenADeferredDialog() {
        val controller = existingController(manipulationAuthoring())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        val first = DraftIdentity.Existing(SequenceNodeId("a"))
        composeTestRule.runOnIdle { controller.enterManipulation(first) }
        val context = text(R.string.sequence_manipulation_top_step, "Same", 1)
        val edit = text(R.string.activity_editor_control_context, text(R.string.sequence_editor_edit_step), context)
        composeTestRule.onLazyNode(hasContentDescription(edit)).performClick()
        composeTestRule.onNodeWithTag("step-editor-done").assertIsDisplayed().performClick()
        assertEquals(
            first,
            controller.state.value.manipulation
                ?.selected,
        )
        composeTestRule.runOnIdle { controller.discardManipulation() }
        composeTestRule.onNodeWithTag("step-editor-done").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun longPressShowsAccessibleHandlesAndPointerDragMovesTopLevelStepIntoRepeat() {
        val firstSnapshot = ActivitySnapshotId("first-snapshot")
        val childSnapshot = ActivitySnapshotId("child-snapshot")
        val authoring =
            SequenceTemplateAuthoringState(
                SequenceTemplate(
                    SequenceTemplateId("existing"),
                    "Workout",
                    null,
                    StatisticsSeriesId("sequence-series"),
                    revision = 4,
                    createdAt = Instant.EPOCH,
                    updatedAt = Instant.EPOCH,
                    nodes =
                        listOf(
                            ActivityStep(SequenceNodeId("first"), 0, firstSnapshot),
                            SequenceRepeatBlock(
                                SequenceNodeId("repeat"),
                                1,
                                2,
                                listOf(ActivityStep(SequenceNodeId("child"), 0, childSnapshot)),
                            ),
                        ),
                ),
                mapOf(
                    firstSnapshot to snapshot(firstSnapshot, "Warmup"),
                    childSnapshot to snapshot(childSnapshot, "Rest"),
                ),
            )
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(authoring.sequence.id),
                { authoring },
                { CatalogPage() },
                { _, _, _ -> error("Create is not used") },
                { _, _, _, _ -> error("Save is not used") },
                Instant::now,
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)

        composeTestRule.onLazyNode(hasText("Warmup")).performTouchInput { longClick() }
        showEditorRows(stepDropTag("first"))

        composeTestRule.onNode(hasText("Warmup") and isSelected()).assertIsSelected()
        composeTestRule
            .onNodeWithTag(moveTag("first"), useUnmergedTree = true)
            .assertContentDescriptionEquals(text(R.string.sequence_editor_move_step))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(duplicateTag("first"), useUnmergedTree = true)
            .assertContentDescriptionEquals(text(R.string.sequence_editor_duplicate_step))
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(text(R.string.sequence_editor_move_repeat)).assertIsDisplayed()
        for (handle in listOf(moveTag("first"), duplicateTag("first"), moveTag("repeat"))) {
            val node = composeTestRule.onNodeWithTag(handle, useUnmergedTree = true).fetchSemanticsNode()
            val minimum = 48 * composeTestRule.activity.resources.displayMetrics.density
            val size = node.boundsInRoot
            assertTrue(
                "Full handle $handle must be reachable: $size",
                size.width >= minimum - 1 && size.height >= minimum - 1,
            )
        }
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_apply))).assertIsDisplayed()
        showEditorRows(stepDropTag("first"))

        drag(
            moveTag("first"),
            dropTarget(repeatDropTag("repeat")),
        )
        composeTestRule.runOnIdle {
            val draft = requireNotNull(controller.state.value.readyDraft())
            assertTrue(draft.nodes.first() is SequenceNodeDraft.Repeat)
            assertEquals(2, (draft.nodes.first() as SequenceNodeDraft.Repeat).value.children.size)
            assertEquals(
                1,
                controller.state.value.manipulation
                    ?.operationCount,
            )
        }
        controller.close()
    }

    @Test
    fun pointerDragReordersTopLevelAndSelectsTheDraggedRow() {
        val controller =
            existingController(
                pointerAuthoring(
                    ActivityStep(SequenceNodeId("a"), 0, ActivitySnapshotId("snapshot-a")),
                    ActivityStep(SequenceNodeId("b"), 1, ActivitySnapshotId("snapshot-b")),
                ),
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.onLazyNode(hasText("Top A")).performTouchInput { longClick() }
        val source = composeTestRule.onNodeWithTag(moveTag("b"), useUnmergedTree = true)
        val target = dropTarget(stepDropTag("a"))
        showEditorRows(stepDropTag("a"))
        composeTestRule.waitForIdle()
        source.assertIsDisplayed()
        target.assertIsDisplayed()

        drag(moveTag("b"), target, 0.1f)

        composeTestRule.runOnIdle {
            val draft = requireNotNull(controller.state.value.readyDraft())
            assertEquals(listOf("b", "a"), draft.nodes.map { it.identity.existingValue() })
            assertEquals(
                DraftIdentity.Existing(SequenceNodeId("b")),
                controller.state.value.manipulation
                    ?.selected,
            )
            assertEquals(
                1,
                controller.state.value.manipulation
                    ?.operationCount,
            )
        }
        controller.close()
    }

    @Test
    fun committedApplyReloadFailureKeepsRetryReachableFromManipulationToolbar() {
        val authoring =
            pointerAuthoring(
                ActivityStep(SequenceNodeId("a"), 0, ActivitySnapshotId("snapshot-a")),
                ActivityStep(SequenceNodeId("b"), 1, ActivitySnapshotId("snapshot-b")),
            )
        var loads = 0
        var writes = 0
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(authoring.sequence.id),
                {
                    loads++
                    if (loads == 2) error("temporary reload failure")
                    authoring
                },
                { CatalogPage() },
                { _, _, _ -> error("Create is not used") },
                { _, _, _, _ ->
                    writes++
                    authoring.sequence
                },
                Instant::now,
            )
        val session = SequenceTemplateEditorRouteSession(controller.target, controller)
        val compositionGeneration = mutableStateOf(0)
        var deliveries = 0
        composeTestRule.setEditorContent {
            LifeTracingTheme {
                Box(Modifier.size(width = 320.dp, height = 540.dp)) {
                    key(compositionGeneration.value) {
                        SequenceTemplateEditorRoute(
                            controller,
                            onApplied = { generation -> session.deliverApplied(generation) { deliveries++ } },
                        ) {}
                    }
                }
            }
        }
        awaitReady(controller)
        composeTestRule.enterSequenceForm(keyboard)
        val entry =
            text(
                R.string.activity_editor_control_context,
                text(R.string.sequence_manipulation_enter),
                text(R.string.sequence_manipulation_top_step, "Top A", 1),
            )
        activateNative(composeTestRule.onLazyNode(hasLongPressLabel(entry)), structure = true)
        nativeMove(null, 1)
        val selected = text(R.string.sequence_manipulation_top_step, "Top A", 2)
        val edit = text(R.string.activity_editor_control_context, text(R.string.sequence_editor_edit_step), selected)
        // A short pair of steps should be visible with its controls before Apply, without scrolling.
        composeTestRule.onNodeWithText(text(R.string.sequence_manipulation_move)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(edit).assertIsSelected().assertIsDisplayed()
        val apply = composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_apply)))
        val retainedApply = apply.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        activateNative(apply)
        composeTestRule.waitUntil { controller.state.value.save is SequenceTemplateEditorSave.Failure }
        composeTestRule.runOnIdle { retainedApply() }
        assertEquals("A retained Apply must not activate canonical-read Retry", 2, loads)
        assertTrue(controller.state.value.save is SequenceTemplateEditorSave.Failure)
        assertEquals(0, deliveries)

        val focusedRetry = hasText(text(R.string.sequence_editor_retry)) and isFocused()
        composeTestRule.waitUntil(5_000) { composeTestRule.onAllNodes(focusedRetry).fetchSemanticsNodes().size == 1 }
        val retry = composeTestRule.onNode(focusedRetry).assertIsDisplayed()
        composeTestRule.assertEditorActionInWindow(retry)
        activateNative(retry)
        composeTestRule.waitUntil {
            controller.state.value.save is SequenceTemplateEditorSave.Idle &&
                controller.state.value.manipulation == null
        }
        assertEquals(1, writes)
        assertEquals(3, loads)
        composeTestRule.waitUntil { deliveries == 1 }
        composeTestRule.runOnIdle { compositionGeneration.value++ }
        composeTestRule.waitForIdle()
        assertEquals(1, deliveries)
        assertEquals(1, writes)
        sequenceInput(R.string.sequence_editor_name).performTextReplacement("After canonical recovery")
        val afterRecovery = controller.state.value
        composeTestRule.runOnIdle { retainedApply() }
        assertEquals("The old Apply belongs to the obsolete load generation", afterRecovery, controller.state.value)
        assertEquals(1, writes)
        controller.close()
    }

    @Test
    fun doneRetryRecoversCanonicallyWithoutRepeatingTheWriterAndExitsOnce() {
        val initial =
            pointerAuthoring(
                ActivityStep(SequenceNodeId("a"), 0, ActivitySnapshotId("snapshot-a")),
                ActivityStep(SequenceNodeId("b"), 1, ActivitySnapshotId("snapshot-b")),
            )
        var canonical = initial
        var loads = 0
        var writes = 0
        var committed = 0
        var backs = 0
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(initial.sequence.id),
                {
                    loads++
                    if (loads == 2) error("temporary reload failure")
                    canonical
                },
                { CatalogPage() },
                { _, _, _ -> error("Create is not used") },
                { _, revision, draft, _ ->
                    writes++
                    canonical =
                        canonical.copy(
                            sequence =
                                canonical.sequence.copy(
                                    name = draft.name,
                                    revision = revision + 1,
                                    updatedAt = Instant.EPOCH.plusSeconds(1),
                                ),
                        )
                    canonical.sequence
                },
                Instant::now,
            )
        composeTestRule.setEditorContent {
            LifeTracingTheme {
                SequenceTemplateEditorRoute(
                    controller,
                    onCommitted = { committed++ },
                    onBack = { backs++ },
                )
            }
        }
        awaitReady(controller)
        controller.updateDraft { it.copy(name = "Recovered Done") }

        controller.save()
        composeTestRule.waitUntil { controller.state.value.save is SequenceTemplateEditorSave.Failure }
        assertEquals(1, writes)
        assertEquals(2, loads)
        assertTrue(
            (controller.state.value.save as SequenceTemplateEditorSave.Failure).committedAwaitingReload,
        )

        controller.retry()
        composeTestRule.waitUntil {
            val ready = controller.state.value.load as? SequenceTemplateEditorLoad.Ready
            controller.state.value.save is SequenceTemplateEditorSave.Committed &&
                ready?.expectedRevision == 2L &&
                ready.draft.name == "Recovered Done"
        }
        composeTestRule.waitUntil { committed == 1 }
        composeTestRule.waitForIdle()

        assertEquals(1, writes)
        assertEquals(3, loads)
        assertEquals(1, committed)
        assertEquals(0, backs)
        controller.close()
    }

    @Test
    fun pointerDragMovesRepeatChildToTopLevel() {
        val controller =
            existingController(
                pointerAuthoring(
                    SequenceRepeatBlock(
                        SequenceNodeId("r1"),
                        0,
                        2,
                        listOf(ActivityStep(SequenceNodeId("c"), 0, ActivitySnapshotId("snapshot-c"))),
                    ),
                    ActivityStep(SequenceNodeId("a"), 1, ActivitySnapshotId("snapshot-a")),
                ),
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.onLazyNode(hasText("Child C")).performTouchInput { longClick() }

        showEditorRows(repeatDropTag("r1"))
        drag(moveTag("c"), dropTarget(repeatDropTag("r1")), 0.1f)
        composeTestRule.runOnIdle {
            val draft = requireNotNull(controller.state.value.readyDraft())
            assertEquals(
                "c",
                draft.nodes
                    .first()
                    .identity
                    .existingValue(),
            )
            assertEquals(
                1,
                controller.state.value.manipulation
                    ?.operationCount,
            )
        }
        controller.close()
    }

    @Test
    fun pointerDragMovesStepFromOneRepeatToAnotherEmptyRepeat() {
        val controller =
            existingController(
                pointerAuthoring(
                    SequenceRepeatBlock(
                        SequenceNodeId("r1"),
                        0,
                        2,
                        listOf(ActivityStep(SequenceNodeId("c"), 0, ActivitySnapshotId("snapshot-c"))),
                    ),
                    SequenceRepeatBlock(SequenceNodeId("r2"), 1, 3, emptyList()),
                ),
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.onLazyNode(hasText("Child C")).performTouchInput { longClick() }
        showEditorRows(stepDropTag("c"))
        drag(moveTag("c"), dropTarget(repeatDropTag("r2")))
        composeTestRule.runOnIdle {
            val draft = requireNotNull(controller.state.value.readyDraft())
            assertEquals(
                1,
                controller.state.value.manipulation
                    ?.operationCount,
            )
            val secondRepeat =
                draft.nodes.filterIsInstance<SequenceNodeDraft.Repeat>().single {
                    it.identity.existingValue() ==
                        "r2"
                }
            val placements =
                draft.nodes.joinToString { node ->
                    when (node) {
                        is SequenceNodeDraft.Step -> "top:${node.identity.existingValue()}"
                        is SequenceNodeDraft.Repeat -> {
                            val children = node.value.children.joinToString { it.identity.existingValue() }
                            "${node.identity.existingValue()}:$children"
                        }
                    }
                }
            assertEquals(placements, listOf("c"), secondRepeat.value.children.map { it.identity.existingValue() })
        }
        controller.close()
    }

    @Test
    fun edgeHeldHandleDragScrollsToOffscreenRepeatAndMovesFrozenChildOnce() {
        val authoring =
            pointerAuthoring(
                SequenceRepeatBlock(
                    SequenceNodeId("r1"),
                    0,
                    2,
                    listOf(
                        ActivityStep(SequenceNodeId("a"), 0, ActivitySnapshotId("snapshot-a")),
                        ActivityStep(SequenceNodeId("b"), 1, ActivitySnapshotId("snapshot-b")),
                        ActivityStep(
                            SequenceNodeId("c"),
                            2,
                            ActivitySnapshotId("snapshot-c"),
                            SequenceStepOverrides(timerEndVibration = false, keepScreenAwake = true),
                        ),
                    ),
                ),
                // Keep the drop target genuinely offscreen even with compact single-line rows.
                ActivityStep(SequenceNodeId("d"), 1, ActivitySnapshotId("snapshot-d")),
                ActivityStep(SequenceNodeId("e"), 2, ActivitySnapshotId("snapshot-e")),
                ActivityStep(SequenceNodeId("f"), 3, ActivitySnapshotId("snapshot-f")),
                SequenceRepeatBlock(SequenceNodeId("r2"), 4, 3, emptyList()),
            ).let { state ->
                val id = ActivitySnapshotId("snapshot-c")
                val frozen =
                    state.activitySnapshots.getValue(id).copy(
                        sourceTemplateId = ActivityTemplateId("frozen-source"),
                        sourceRevision = 7,
                        statisticsSeriesId = StatisticsSeriesId("frozen-series"),
                        locallyModified = true,
                    )
                val between =
                    listOf("d", "e", "f").associate { key ->
                        val snapshotId = ActivitySnapshotId("snapshot-" + key)
                        snapshotId to snapshot(snapshotId, "Between " + key)
                    }
                state.copy(activitySnapshots = state.activitySnapshots + between + (id to frozen))
            }
        val controller = existingController(authoring)
        composeTestRule.setEditorContent {
            LifeTracingTheme {
                // Keep the viewport deterministic across the API matrix, with the target below the source.
                Box(Modifier.fillMaxWidth().height(360.dp)) { SequenceTemplateEditorRoute(controller) {} }
            }
        }
        awaitReady(controller)
        composeTestRule.onLazyNode(hasText("Child C")).performTouchInput { longClick() }
        // Only arrange the source. No scrolling action is issued after the pointer goes down.
        showEditorRows(stepDropTag("b"))
        composeTestRule.onNodeWithTag(moveTag("c"), useUnmergedTree = true).revealInViewport().assertIsDisplayed()
        dropTarget(repeatDropTag("r2")).assertIsNotDisplayed()
        val before = requireNotNull(controller.state.value.readyDraft())
        val scrollBefore = editorScrollPosition()
        val page = editorPage()
        val pageBounds = page.fetchSemanticsNode().boundsInRoot
        val edge = Offset(pageBounds.width / 2, pageBounds.height - 8f)
        val trace = mutableListOf(edgeDragFrame("before down", "c", null))
        var released = false
        val slopRoot = startHandleDrag("c")
        trace += edgeDragFrame("after slop", "c", slopRoot)
        try {
            // Separate event batches allow real LazyColumn layout between edge events. Event time,
            // not sleeps, crosses the production rate limit; a one-pixel horizontal wobble keeps
            // generating drag events while holding the same vertical edge position.
            var reachedTarget = false
            for (attempt in 0 until 40) {
                page.performTouchInput { moveTo(edge.copy(x = edge.x + attempt % 2), delayMillis = 32) }
                composeTestRule.waitForIdle()
                trace += edgeDragFrame("frame=$attempt", "c", pageBounds.topLeft + edge.copy(x = edge.x + attempt % 2))
                val target = dropTarget(repeatDropTag("r2"))
                // Prefetched lazy items can retain positive bounds while not placed. Geometry alone
                // cannot establish a reachable target; use the same native check as the assertion below.
                val bounds = if (target.isDisplayed()) target.fetchSemanticsNode().boundsInRoot else null
                val inset = with(composeTestRule.density) { 64.dp.toPx() }
                if (bounds != null && bounds.intersect(pageBounds).height >= inset) {
                    reachedTarget = true
                    break
                }
            }
            assertTrue("Edge-held drag must scroll the actual list", editorScrollPosition() > scrollBefore)
            assertTrue("A displayed Repeat drop interior must be reached within the event budget", reachedTarget)
            val targetBounds = dropTarget(repeatDropTag("r2")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("Offscreen Repeat must become reachable", targetBounds.height > 0f)
            composeTestRule.runOnIdle {
                assertEquals(before, controller.state.value.readyDraft())
                assertEquals(
                    0,
                    controller.state.value.manipulation
                        ?.operationCount,
                )
            }
            page.performTouchInput {
                moveTo(targetBounds.center - pageBounds.topLeft, delayMillis = 32)
                up()
            }
            released = true
            trace += edgeDragFrame("after up", "c", targetBounds.center)
        } catch (failure: AssertionError) {
            throw edgeDragFailure(failure, trace)
        } finally {
            if (!released) page.performTouchInput { cancel() }
        }
        try {
            composeTestRule.runOnIdle {
                val first = before.nodes[0] as SequenceNodeDraft.Repeat
                val second = before.nodes.last() as SequenceNodeDraft.Repeat
                val child = first.value.children.last()
                val expected =
                    before.copy(
                        nodes =
                            buildList {
                                add(first.copy(value = first.value.copy(children = first.value.children.dropLast(1))))
                                addAll(before.nodes.drop(1).dropLast(1))
                                add(second.copy(value = second.value.copy(children = listOf(child.copy(position = 0)))))
                            },
                    )
                // Full equality includes Step/snapshot IDs, frozen configuration, source revision,
                // StatisticsSeries, local-modification flag, explicit overrides, container and order.
                assertEquals(expected, controller.state.value.readyDraft())
                assertEquals(
                    1,
                    controller.state.value.manipulation
                        ?.operationCount,
                )
                controller.undoManipulation()
                assertEquals(before, controller.state.value.readyDraft())
                assertEquals(
                    0,
                    controller.state.value.manipulation
                        ?.operationCount,
                )
            }
        } catch (failure: AssertionError) {
            throw edgeDragFailure(failure, trace)
        }
        controller.close()
    }

    @Test
    fun edgeHeldHandleDragAtFirstRowBoundaryDoesNotScrollOrMoveOnCancel() {
        val controller =
            existingController(
                pointerAuthoring(
                    ActivityStep(SequenceNodeId("a"), 0, ActivitySnapshotId("snapshot-a")),
                    ActivityStep(SequenceNodeId("b"), 1, ActivitySnapshotId("snapshot-b")),
                    ActivityStep(SequenceNodeId("c"), 2, ActivitySnapshotId("snapshot-c")),
                ),
            )
        composeTestRule.setEditorContent {
            LifeTracingTheme {
                Box(Modifier.fillMaxWidth().height(360.dp)) { SequenceTemplateEditorRoute(controller) {} }
            }
        }
        awaitReady(controller)
        composeTestRule.onLazyNode(hasText("Top A")).performTouchInput { longClick() }
        showEditorRows(stepDropTag("a"))
        val before = requireNotNull(controller.state.value.readyDraft())
        val scrollBefore = editorScrollPosition()
        // The form above the first Step could still scroll: this specifically checks the editor
        // row boundary, rather than relying on LazyColumn already being at absolute scroll zero.
        assertTrue(scrollBefore > 0f)
        val page = editorPage()
        val edge = Offset(page.fetchSemanticsNode().boundsInRoot.width / 2, 8f)
        val trace = mutableListOf(edgeDragFrame("before down", "a", null))
        val slopRoot = startHandleDrag("a")
        trace += edgeDragFrame("after slop", "a", slopRoot)
        try {
            repeat(8) { attempt ->
                page.performTouchInput { moveTo(edge.copy(x = edge.x + attempt % 2), delayMillis = 32) }
                composeTestRule.waitForIdle()
                trace +=
                    edgeDragFrame(
                        "frame=$attempt",
                        "a",
                        page.fetchSemanticsNode().boundsInRoot.topLeft + edge.copy(x = edge.x + attempt % 2),
                    )
                assertEquals(scrollBefore, editorScrollPosition(), 0.001f)
                assertEquals(before, controller.state.value.readyDraft())
                assertEquals(
                    0,
                    controller.state.value.manipulation
                        ?.operationCount,
                )
            }
        } catch (failure: AssertionError) {
            throw edgeDragFailure(failure, trace)
        } finally {
            page.performTouchInput { cancel() }
        }
        composeTestRule.runOnIdle {
            assertEquals(before, controller.state.value.readyDraft())
            assertEquals(
                0,
                controller.state.value.manipulation
                    ?.operationCount,
            )
        }
        controller.close()
    }

    @Test
    fun pointerDuplicateMovesDirectlyAcrossContainersAsOneOperation() {
        val controller =
            existingController(
                pointerAuthoring(
                    ActivityStep(SequenceNodeId("a"), 0, ActivitySnapshotId("snapshot-a")),
                    SequenceRepeatBlock(SequenceNodeId("r2"), 1, 3, emptyList()),
                ),
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.onLazyNode(hasText("Top A")).performTouchInput { longClick() }

        showEditorRows(stepDropTag("a"))
        drag(
            duplicateTag("a"),
            dropTarget(repeatDropTag("r2")),
        )

        composeTestRule.runOnIdle {
            val draft = requireNotNull(controller.state.value.readyDraft())
            val secondRepeat =
                draft.nodes.filterIsInstance<SequenceNodeDraft.Repeat>().single {
                    it.identity.existingValue() ==
                        "r2"
                }
            val duplicate = secondRepeat.value.children.first()
            assertEquals(SequenceNodeId("a"), (duplicate.activity as StepActivityDraft.Duplicate).sourceStepId)
            assertEquals(
                1,
                controller.state.value.manipulation
                    ?.operationCount,
            )
            assertEquals(1, draft.nodes.flatMap { it.stepsForTest() }.count { it.identity is DraftIdentity.Existing })
        }
        controller.close()
    }

    @Test
    fun cancelledDragAddsNoOperationAndRepeatHasMoveOnly() {
        val controller =
            existingController(
                pointerAuthoring(
                    ActivityStep(SequenceNodeId("a"), 0, ActivitySnapshotId("snapshot-a")),
                    SequenceRepeatBlock(
                        SequenceNodeId("r1"),
                        1,
                        2,
                        listOf(ActivityStep(SequenceNodeId("c"), 0, ActivitySnapshotId("snapshot-c"))),
                    ),
                ),
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.onLazyNode(hasText("Top A")).performTouchInput { longClick() }

        showEditorRows(stepDropTag("a"))
        composeTestRule.onNodeWithTag(moveTag("r1"), useUnmergedTree = true).performTouchInput {
            down(center)
            moveTo(center.copy(y = center.y - 200f))
            cancel()
        }
        composeTestRule.onNodeWithTag(moveTag("r1"), useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag(duplicateTag("r1"), useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertEquals(
                0,
                controller.state.value.manipulation
                    ?.operationCount,
            )
        }

        showEditorRows(stepDropTag("a"))
        drag(moveTag("r1"), dropTarget(stepDropTag("a")), 0.1f)
        composeTestRule.runOnIdle {
            val draft = requireNotNull(controller.state.value.readyDraft())
            assertEquals(
                "r1",
                draft.nodes
                    .first()
                    .identity
                    .existingValue(),
            )
            assertEquals(
                1,
                controller.state.value.manipulation
                    ?.operationCount,
            )
        }
        controller.close()
    }

    @Test
    fun newContextHeadingsNativeSetTextAndTabKeepDraftUncommitted() {
        val controller = controller(emptyList())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        keyboard.enter()
        sequenceInput(R.string.sequence_editor_name).apply { keyboard.awaitFocus(this) }
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_new_context)))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        sequenceInput(R.string.sequence_editor_name).performSemanticsAction(SemanticsActions.RequestFocus)
        sequenceInput(R.string.sequence_editor_name)
            .apply { performTextReplacement("Keyboard Sequence") }
            .performKeyInput { pressKey(Key.Tab) }
        sequenceInput(R.string.sequence_editor_short_comment)
            .apply { keyboard.awaitFocus(this) }
            .performTextReplacement("Comment")
        sequenceInput(R.string.sequence_editor_short_comment).performKeyInput {
            keyDown(Key.ShiftLeft)
            pressKey(Key.Tab)
            keyUp(Key.ShiftLeft)
        }
        sequenceInput(R.string.sequence_editor_name).apply { keyboard.awaitFocus(this) }
        assertEquals(
            "Keyboard Sequence",
            controller.state.value
                .readyDraft()
                ?.name,
        )
        assertEquals(
            "Comment",
            controller.state.value
                .readyDraft()
                ?.shortComment,
        )
        assertEquals(SequenceTemplateEditorSave.Idle, controller.state.value.save)
        controller.close()
    }

    @Test
    fun existingLoadingBackFailureRetryAndReadyHaveDeterministicKeyboardTargets() {
        val release = CompletableDeferred<Unit>()
        var reads = 0
        var exits = 0
        val canonical = pointerAuthoring()
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(canonical.sequence.id),
                {
                    if (++reads == 1) {
                        release.await()
                        error("unavailable")
                    }
                    canonical
                },
                { CatalogPage() },
                { _, _, _ -> error("No write") },
                { _, _, _, _ -> error("No write") },
                Instant::now,
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) { exits++ } } }
        keyboard.enter()
        composeTestRule
            .onLazyNode(
                hasText(text(R.string.sequence_editor_existing_context)),
            ).apply { keyboard.awaitFocus(this) }
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_existing_context))).assertIsDisplayed()
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, exits)
        composeTestRule.runOnIdle { release.complete(Unit) }
        composeTestRule.waitUntil { controller.state.value.load is SequenceTemplateEditorLoad.Failure }
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_retry)))
            .apply { keyboard.awaitFocus(this) }
            .performKeyInput { pressKey(Key.Enter) }
        awaitReady(controller)
        sequenceInput(R.string.sequence_editor_name).apply { keyboard.awaitFocus(this) }
        assertEquals(canonical.sequence.id, (controller.target as SequenceTemplateEditorTarget.Existing).id)
        controller.close()
    }

    @Test
    fun settingsExposeDisclosureCheckedStatesAndRawCountdownErrors() {
        val controller = presentSequenceFields()
        keyboard.enter()
        val settings = composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_settings)))
        settings
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    text(R.string.sequence_editor_collapsed),
                ),
            ).performSemanticsAction(SemanticsActions.RequestFocus)
            .performKeyInput { pressKey(Key.Enter) }
        composeTestRule
            .onNode(
                hasText(text(R.string.sequence_editor_settings)) and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription),
            ).assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    text(R.string.sequence_editor_expanded),
                ),
            )
        for (label in listOf(
            R.string.sequence_editor_no_live_pause,
            R.string.sequence_editor_auto_advance,
            R.string.sequence_editor_transition_sound,
            R.string.sequence_editor_transition_vibration,
            R.string.sequence_editor_keep_awake,
            R.string.sequence_editor_confirm_jump,
            R.string.sequence_editor_confirm_early_end,
        )) {
            val node = composeTestRule.onLazyNode(hasContentDescription(text(label))).revealInViewport()
            val previous = node.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
            node.performClick()
            assertTrue(previous != node.fetchSemanticsNode().config[SemanticsProperties.ToggleableState])
        }
        for (label in listOf(
            R.string.sequence_editor_start_countdown,
            R.string.sequence_editor_before_step_countdown,
        )) {
            sequenceInput(label)
                .apply { performTextReplacement("bad") }
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
            composeTestRule
                .onLazyNode(
                    hasTestTag("sequence-editor-save"),
                ).revealInViewport()
                .assertIsNotEnabled()
            sequenceInput(label).performTextReplacement("0")
        }
        assertTrue(
            controller.state.value
                .readyDraft()!!
                .settings.sequenceStartCountdown.isZero,
        )
        controller.close()
    }

    @Test
    fun duplicateFieldsAndOptionsKeepExactNativeTargetsAfterMutationAndTypeChange() {
        val first = SequenceFieldDraft(DraftIdentity.New("first"), 0, "Same", CustomFieldType.TEXT)
        val option1 = SequenceCategoryOptionDraft(DraftIdentity.New("one"), 0, "Same")
        val option2 = option1.copy(identity = DraftIdentity.New("two"), position = 1)
        val second =
            SequenceFieldDraft(
                DraftIdentity.New("second"),
                1,
                "Same",
                CustomFieldType.CATEGORY,
                categoryOptions = listOf(option1, option2),
            )
        val controller = presentSequenceFields(first, second)
        val staleFirst =
            sequenceControl(controller, 0, R.string.activity_editor_field_name)
                .fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        val staleOption =
            sequenceOptionControl(controller, 1, 0, R.string.activity_editor_option)
                .fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        val staleDefault =
            sequenceOptionControl(controller, 1, 0, R.string.activity_editor_make_default)
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        sequenceControl(controller, 0, R.string.activity_editor_remove).performClick()
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_remove).performClick()
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_make_default)
            .assertIsNotSelected()
            .performClick()
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_clear_default).assertIsSelected()
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_option).performTextReplacement("Renamed")
        composeTestRule.runOnIdle {
            staleFirst(AnnotatedString("Wrong"))
            staleOption(AnnotatedString("Wrong"))
            staleDefault()
        }
        assertEquals(
            "Same",
            controller.state.value
                .readyDraft()!!
                .fields
                .single()
                .name,
        )
        assertEquals(
            "Renamed",
            controller.state.value
                .readyDraft()!!
                .fields
                .single()
                .categoryOptions
                .single()
                .label,
        )
        assertEquals(
            option2.identity,
            controller.state.value
                .readyDraft()!!
                .fields
                .single()
                .defaultCategoryOption,
        )
        val removedSelection =
            sequenceOptionControl(controller, 0, 0, R.string.activity_editor_clear_default)
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_remove).performClick()
        assertNull(
            controller.state.value
                .readyDraft()!!
                .fields
                .single()
                .defaultCategoryOption,
        )
        sequenceControl(controller, 0, R.string.activity_editor_add_option).performClick()
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_option).performTextReplacement("Renamed")
        val newOption =
            controller.state.value
                .readyDraft()!!
                .fields
                .single()
                .categoryOptions
                .single()
                .identity
        assertTrue(newOption != option2.identity)
        composeTestRule.runOnIdle { removedSelection() }
        assertNull(
            controller.state.value
                .readyDraft()!!
                .fields
                .single()
                .defaultCategoryOption,
        )
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_make_default)
            .assertIsNotSelected()
            .performClick()
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_clear_default).assertIsSelected()
        val context = sequenceContext(controller, 0)
        composeTestRule
            .onLazyNode(
                hasContentDescription(
                    text(
                        R.string.activity_editor_change_type_context,
                        text(R.string.activity_editor_text),
                        context,
                    ),
                ),
            ).revealInViewport()
            .performClick()
        composeTestRule.runOnIdle { staleDefault() }
        assertEquals(
            CustomFieldType.TEXT,
            controller.state.value
                .readyDraft()!!
                .fields
                .single()
                .type,
        )
        assertNull(
            controller.state.value
                .readyDraft()!!
                .fields
                .single()
                .defaultCategoryOption,
        )
        controller.close()
    }

    @Test
    fun localStepMainValueNativeUncheckKeepsPublishedIntentWhenAnotherFieldBecomesMain() {
        var writes = 0
        val controller = controller(emptyList(), onWrite = { writes++ })
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        val identity = DraftIdentity.New("local-main-step")
        val fields =
            (0..1).map {
                ActivitySnapshotFieldDraft(
                    DraftIdentity.New("number-$it"),
                    null,
                    it,
                    "Same",
                    type = CustomFieldType.NUMBER,
                )
            }
        composeTestRule.runOnIdle {
            controller.updateDraft { draft ->
                draft.copy(
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    identity,
                                    0,
                                    StepActivityDraft.Local(
                                        ActivitySnapshotDraft(
                                            "Local main",
                                            null,
                                            TimeTrackingMode.STOPWATCH,
                                            null,
                                            fields = fields,
                                        ),
                                    ),
                                ),
                            ),
                        ),
                )
            }
        }
        composeTestRule.onLazyNode(hasClickLabel(text(R.string.sequence_editor_edit_step))).performClick()

        fun main(ordinal: Int) =
            composeTestRule.onLazyNode(
                hasContentDescription(
                    text(
                        R.string.activity_editor_control_context,
                        text(R.string.activity_editor_main_value),
                        text(
                            R.string.activity_editor_control_context,
                            text(
                                R.string.activity_editor_field_context,
                                text(R.string.activity_editor_number),
                                ordinal + 1,
                                "Same",
                            ),
                            text(R.string.sequence_manipulation_top_step, "Local main", 1),
                        ),
                    ),
                ),
            )
        main(0).performSemanticsAction(SemanticsActions.OnClick) { it() }
        main(0).assertIsOn()
        val uncheckA = main(0).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        main(1).performSemanticsAction(SemanticsActions.OnClick) { it() }
        main(1).assertIsOn()
        main(0).assertIsOff()
        composeTestRule.runOnIdle { uncheckA() }
        main(1).assertIsOn()
        main(0).assertIsOff()
        assertEquals(
            listOf(
                false,
                true,
            ),
            controller.state.value.readyDraft()!!.findStep(identity)!!.configuration()!!.fields.map {
                it.isMainValue
            },
        )
        main(1).performSemanticsAction(SemanticsActions.OnClick) { it() }
        main(1).assertIsOff()
        assertEquals(0, writes)
        controller.close()
    }

    @Test
    fun numberMainValueAndMissingVersusZeroUseNativeStateAndCurrentPrecision() {
        val number = SequenceFieldDraft(DraftIdentity.New("n1"), 0, "Same", CustomFieldType.NUMBER)
        val controller = presentSequenceFields(number, number.copy(identity = DraftIdentity.New("n2"), position = 1))
        assertNull(
            controller.state.value
                .readyDraft()!!
                .fields[0]
                .defaultNumberScaled,
        )
        val literals =
            listOf(
                "" to null,
                "0" to 0L,
                "+12" to 12000L,
                "-12" to -12000L,
                "+1.25" to 1250L,
                "-1.25" to -1250L,
            )
        for ((literal, scaled) in literals) {
            sequenceControl(controller, 0, R.string.activity_editor_default).performTextReplacement(literal)
            sequenceControl(controller, 0, R.string.activity_editor_default).assertTextContains(literal)
            assertEquals(
                scaled,
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .first()
                    .defaultNumberScaled,
            )
            assertFalse(controller.state.value.hasInvalidInput(controller.state.value.readyDraft()!!))
        }
        for (literal in listOf("1.2345", "--1", "bad", "9223372036854775.808")) {
            sequenceControl(controller, 0, R.string.activity_editor_default).performTextReplacement(literal)
            sequenceControl(controller, 0, R.string.activity_editor_default)
                .assertTextContains(literal)
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
            assertEquals(
                -1250L,
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .first()
                    .defaultNumberScaled,
            )
            assertTrue(controller.state.value.hasInvalidInput(controller.state.value.readyDraft()!!))
        }
        sequenceControl(controller, 0, R.string.activity_editor_default).performTextReplacement("0")
        assertEquals(
            0L,
            controller.state.value
                .readyDraft()!!
                .fields[0]
                .defaultNumberScaled,
        )
        sequenceControl(controller, 0, R.string.activity_editor_default).performTextReplacement("")
        assertNull(
            controller.state.value
                .readyDraft()!!
                .fields[0]
                .defaultNumberScaled,
        )
        sequenceControl(controller, 0, R.string.activity_editor_main_value).performClick().assertIsOn()
        val capturedUncheck =
            sequenceControl(controller, 0, R.string.activity_editor_main_value)
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        sequenceControl(controller, 1, R.string.activity_editor_main_value).performClick().assertIsOn()
        composeTestRule.runOnIdle { capturedUncheck() }
        sequenceControl(controller, 1, R.string.activity_editor_main_value).assertIsOn()
        sequenceControl(controller, 1, R.string.activity_editor_main_value).performClick().assertIsOff()
        sequenceControl(controller, 1, R.string.activity_editor_main_value).performClick().assertIsOn()
        sequenceControl(controller, 0, R.string.activity_editor_main_value).assertIsOff()
        sequenceControl(controller, 1, R.string.activity_editor_precision).performTextReplacement("2")
        sequenceControl(controller, 1, R.string.activity_editor_default).performTextReplacement("-1.25")
        assertEquals(
            -1250L,
            controller.state.value
                .readyDraft()!!
                .fields[1]
                .defaultNumberScaled,
        )
        val capturedPrecision =
            sequenceControl(controller, 1, R.string.activity_editor_default)
                .fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        sequenceControl(controller, 1, R.string.activity_editor_precision).performTextReplacement("0")
        sequenceControl(controller, 1, R.string.activity_editor_default).assertTextContains("-1.25")
        sequenceControl(controller, 1, R.string.activity_editor_default)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        assertTrue(controller.state.value.hasInvalidInput(controller.state.value.readyDraft()!!))
        composeTestRule.runOnIdle { capturedPrecision(AnnotatedString("-2.25")) }
        assertEquals(
            -1250L,
            controller.state.value
                .readyDraft()!!
                .fields[1]
                .defaultNumberScaled,
        )
        sequenceControl(controller, 1, R.string.activity_editor_default)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        sequenceControl(controller, 1, R.string.activity_editor_default).performTextReplacement("-2")
        assertEquals(
            -2000L,
            controller.state.value
                .readyDraft()!!
                .fields[1]
                .defaultNumberScaled,
        )
        sequenceControl(controller, 1, R.string.activity_editor_precision)
            .apply { performTextReplacement("9") }
            .assertTextContains("9")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        assertTrue(controller.state.value.hasInvalidInput(controller.state.value.readyDraft()!!))
        val staleMainValue =
            sequenceControl(controller, 0, R.string.activity_editor_main_value)
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        composeTestRule
            .onLazyNode(
                hasContentDescription(
                    text(
                        R.string.activity_editor_change_type_context,
                        text(R.string.activity_editor_text),
                        sequenceContext(controller, 0),
                    ),
                ),
            ).performClick()
        composeTestRule.runOnIdle { staleMainValue() }
        assertEquals(
            listOf(false, true),
            controller.state.value
                .readyDraft()!!
                .fields
                .map { it.isMainValue },
        )
        controller.close()
    }

    @Test
    fun survivingFieldFocusAndRemovedTargetRecoveryRespectNativeOwnership() {
        val first = SequenceFieldDraft(DraftIdentity.New("first"), 0, "Same", CustomFieldType.TEXT)
        val second = first.copy(identity = DraftIdentity.New("second"), position = 1)
        val nativeFocus =
            java.util.concurrent.atomic
                .AtomicReference<androidx.compose.ui.focus.FocusManager>()
        val controller = controller(emptyList())
        composeTestRule.setEditorContent {
            val manager = LocalFocusManager.current
            SideEffect { nativeFocus.set(manager) }
            LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} }
        }
        awaitReady(controller)
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(fields = listOf(first, second)) } }
        composeTestRule.enterSequenceForm(keyboard)
        sequenceControl(
            controller,
            1,
            R.string.activity_editor_default,
        ).performSemanticsAction(SemanticsActions.RequestFocus)
            .apply { keyboard.awaitFocus(this) }
        val survivorId = sequenceControl(controller, 1, R.string.activity_editor_default).fetchSemanticsNode().id
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(fields = it.fields.drop(1)) } }
        sequenceControl(controller, 0, R.string.activity_editor_default)
            .apply { keyboard.awaitFocus(this) }
            .apply { assertEquals(survivorId, fetchSemanticsNode().id) }
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(fields = emptyList()) } }
        // Native fallback may already own a surviving editor control (Settings on API 35).
        // Recovery must preserve that owner rather than force the landing Name input.
        composeTestRule.waitUntil { composeTestRule.onAllNodes(isFocused()).fetchSemanticsNodes().size == 1 }
        val recovered = composeTestRule.onNode(isFocused())
        val recoveredId = recovered.fetchSemanticsNode().id
        recovered.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus))
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(shortComment = "Unrelated edit") } }
        composeTestRule.onNode(SemanticsMatcher("surviving focus") { it.id == recoveredId }).assertIsFocused()
        recovered.performKeyInput { pressKey(Key.Tab) }
        composeTestRule.waitUntil {
            composeTestRule
                .onAllNodes(isFocused())
                .fetchSemanticsNodes()
                .singleOrNull()
                ?.id
                ?.let { it != recoveredId } == true
        }
        // Clear the old native owner as well. Android may synchronously assign a surviving
        // control (Back on API 35); recovery must preserve that real owner too.
        composeTestRule
            .onLazyNode(
                hasContentDescription(
                    text(
                        R.string.activity_editor_add_field_context,
                        text(R.string.activity_editor_text),
                    ),
                ),
            ).performClick()
        sequenceControl(controller, 0, R.string.activity_editor_default)
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle {
            requireNotNull(nativeFocus.get()).clearFocus(force = true)
            controller.updateDraft { it.copy(fields = emptyList()) }
        }
        composeTestRule.waitUntil { composeTestRule.onAllNodes(isFocused()).fetchSemanticsNodes().size == 1 }
        val finalOwner = composeTestRule.onNode(isFocused())
        val finalOwnerId = finalOwner.fetchSemanticsNode().id
        finalOwner.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus))
        finalOwner.performKeyInput { pressKey(Key.Tab) }
        composeTestRule.waitUntil {
            composeTestRule
                .onAllNodes(isFocused())
                .fetchSemanticsNodes()
                .singleOrNull()
                ?.id
                ?.let { it != finalOwnerId } == true
        }
        controller.close()
    }

    @Test
    fun discardKeyboardDismissalRestoresFocusAndRevokesRetainedDialogActions() {
        val controller = presentSequenceFields()
        keyboard.enter()
        sequenceInput(R.string.sequence_editor_name).performTextReplacement("Dirty")
        val back =
            composeTestRule
                .onNodeWithTag("sequence-editor-name")
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.onNode(hasText("Dirty") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        val keep =
            composeTestRule
                .onNodeWithText(
                    text(R.string.editor_continue),
                ).apply { keyboard.awaitFocus(this) }
        val discard =
            composeTestRule
                .onNodeWithText(text(R.string.editor_discard))
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        keep.performKeyInput { pressKey(Key.Enter) }
        back.apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.onNodeWithText(text(R.string.editor_continue)).apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle { discard() }
        assertTrue(controller.state.value.discardConfirmationVisible)
        val currentKeep = composeTestRule.onNodeWithText(text(R.string.editor_continue))
        keyboard.closeKeyboard(currentKeep)
        keyboard.sendKey(currentKeep, android.view.KeyEvent.KEYCODE_BACK)
        composeTestRule.waitUntil { !controller.state.value.discardConfirmationVisible }
        back.apply { keyboard.awaitFocus(this) }
        controller.close()
    }

    @Test
    fun hiddenAndDisposedSequenceCannotFocusOrSubmitRetainedNativeActions() {
        val visible = mutableStateOf(true)
        val shown = mutableStateOf(true)
        val controller = controller(emptyList())
        composeTestRule.setEditorContent {
            LifeTracingTheme {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.material3.Button(onClick = {}) { androidx.compose.material3.Text("Foreground") }
                    if (shown.value) SequenceTemplateEditorRoute(controller, isRouteVisible = visible.value) {}
                }
            }
        }
        awaitReady(controller)
        keyboard.enter()
        val stale =
            sequenceInput(
                R.string.sequence_editor_name,
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        val save =
            composeTestRule
                .onLazyNode(hasTestTag("sequence-editor-save"))
                .revealInViewport()
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        composeTestRule.runOnIdle { visible.value = false }
        val foreground =
            composeTestRule
                .onNodeWithText("Foreground")
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .apply { keyboard.awaitFocus(this) }
        val before = controller.state.value
        composeTestRule.runOnIdle {
            stale(AnnotatedString("Hidden"))
            save()
        }
        assertEquals(before, controller.state.value)
        composeTestRule.runOnIdle { visible.value = true }
        sequenceInput(R.string.sequence_editor_name).apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle {
            stale(AnnotatedString("Must not revive after showing"))
            save()
        }
        assertEquals(before, controller.state.value)
        composeTestRule.runOnIdle { visible.value = false }
        foreground.performSemanticsAction(SemanticsActions.RequestFocus).apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle { controller.retry() }
        awaitReady(controller)
        foreground.apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle { visible.value = true }
        sequenceInput(R.string.sequence_editor_name).apply { keyboard.awaitFocus(this) }
        val disposed =
            sequenceInput(
                R.string.sequence_editor_name,
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        composeTestRule.runOnIdle { shown.value = false }
        foreground.performSemanticsAction(SemanticsActions.RequestFocus).apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle { disposed(AnnotatedString("Disposed")) }
        assertEquals(before.readyDraft(), controller.state.value.readyDraft())
        controller.close()
    }

    @Test
    fun lazyScrollingDoesNotTreatOffscreenNativeFocusAsARemovedDraftControl() {
        val controller =
            presentSequenceFields(SequenceFieldDraft(DraftIdentity.New("field"), 0, "Field", CustomFieldType.NUMBER))
        keyboard.enter()
        sequenceInput(R.string.sequence_editor_name).apply { keyboard.awaitFocus(this) }
        composeTestRule.onNodeWithTag("sequence-editor-page").performScrollToKey("top-end")
        composeTestRule.waitForIdle()
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_add_step))).assertIsDisplayed()
        controller.close()
    }

    @Test
    fun gatedSavingAndCommittedRecoveryRejectDuplicateNativeSaveAndReadCanonically() {
        val release = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        var canonical = pointerAuthoring()
        var reads = 0
        var writes = 0
        var deliveries = 0
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(canonical.sequence.id),
                {
                    if (++reads == 2) error("reload failure")
                    canonical
                },
                { CatalogPage() },
                { _, _, _ -> error("No create") },
                { _, _, draft, _ ->
                    writes++
                    entered.complete(Unit)
                    release.await()
                    canonical = canonical.copy(sequence = canonical.sequence.copy(name = draft.name))
                    canonical.sequence
                },
                Instant::now,
            )
        composeTestRule.setEditorContent {
            LifeTracingTheme {
                SequenceTemplateEditorRoute(controller, onCommitted = { deliveries++ }) {}
            }
        }
        awaitReady(controller)
        keyboard.enter()
        sequenceInput(R.string.sequence_editor_name).apply { keyboard.awaitFocus(this) }
        sequenceInput(R.string.sequence_editor_name).performTextReplacement("Saved")
        val staleText =
            sequenceInput(
                R.string.sequence_editor_name,
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        val save = composeTestRule.onLazyNode(hasTestTag("sequence-editor-save")).revealInViewport()
        val saveNodeId = save.fetchSemanticsNode().id
        val duplicate = save.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        save
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .apply { keyboard.awaitFocus(this) }
            .performKeyInput { pressKey(Key.Enter) }
        composeTestRule.waitUntil { entered.isCompleted }
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue(controller.state.value.save is SequenceTemplateEditorSave.Saving)
        val before = controller.state.value
        composeTestRule.runOnIdle {
            duplicate()
            staleText(AnnotatedString("Too late"))
        }
        assertEquals(before, controller.state.value)
        composeTestRule.runOnIdle { release.complete(Unit) }
        composeTestRule.waitUntil { controller.state.value.save is SequenceTemplateEditorSave.Failure }
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_reload_failure)))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        composeTestRule.runOnIdle { duplicate() }
        assertEquals(1, writes)
        assertEquals("A retained Save must not activate canonical-read Retry", 2, reads)
        assertTrue(controller.state.value.save is SequenceTemplateEditorSave.Failure)
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_retry)))
            .apply {
                assertTrue("Retry has separate native command identity", fetchSemanticsNode().id != saveNodeId)
                keyboard.awaitFocus(this)
            }.performKeyInput { pressKey(Key.Enter) }
        composeTestRule.waitUntil { deliveries == 1 }
        composeTestRule.onLazyNode(hasTestTag("sequence-editor-save")).revealInViewport().assertIsNotEnabled()
        composeTestRule.runOnIdle {
            duplicate()
            staleText(AnnotatedString("Committed"))
        }
        assertEquals(1, writes)
        assertEquals(3, reads)
        assertEquals(1, deliveries)
        assertEquals(
            "Saved",
            controller.state.value
                .readyDraft()
                ?.name,
        )
        controller.close()
    }

    @Test
    fun ordinaryNativeSaveFailureRetainsDraftForExplicitRetryWithoutReload() {
        var canonical = pointerAuthoring()
        var writes = 0
        var reads = 0
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(canonical.sequence.id),
                {
                    reads++
                    canonical
                },
                { CatalogPage() },
                { _, _, _ -> error("No create") },
                { _, _, draft, _ ->
                    if (++writes == 1) error("disk full")
                    canonical =
                        canonical.copy(
                            sequence = canonical.sequence.copy(name = draft.name, shortComment = draft.shortComment),
                        )
                    canonical.sequence
                },
                Instant::now,
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        sequenceInput(R.string.sequence_editor_name).performTextReplacement("Retained")
        composeTestRule.onLazyNode(hasTestTag("sequence-editor-save")).revealInViewport().performClick()
        composeTestRule.waitUntil { controller.state.value.save is SequenceTemplateEditorSave.Failure }
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_save_failure)))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        assertEquals(
            "Retained",
            controller.state.value
                .readyDraft()
                ?.name,
        )
        sequenceInput(R.string.sequence_editor_short_comment).performTextReplacement("Retry")
        composeTestRule.onLazyNode(hasTestTag("sequence-editor-save")).revealInViewport().performClick()
        composeTestRule.waitUntil { controller.state.value.save is SequenceTemplateEditorSave.Committed }
        assertEquals(2, writes)
        assertEquals(2, reads)
        assertEquals("Retry", canonical.sequence.shortComment)
        controller.close()
    }

    @Test
    fun englishCombinedScalingKeepsNativeSequenceTargetsReachable() = sequenceScales(Locale.ENGLISH)

    @Test
    fun russianCombinedScalingKeepsNativeSequenceTargetsReachable() = sequenceScales(Locale.forLanguageTag("ru"))

    @Test
    fun retainedNormalFormAndDoneCannotActDuringOrAfterManipulation() {
        var writes = 0
        var exits = 0
        val controller = controller(emptyList(), onWrite = { writes++ })
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) { exits++ } } }
        awaitReady(controller)
        val identity = DraftIdentity.New("step")
        val activity = StepActivityDraft.Local(controller.newLocalActivityDraft().copy(name = "Step"))
        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    name = "Sequence",
                    fields = listOf(SequenceFieldDraft(DraftIdentity.New("field"), 0, "Field", CustomFieldType.TEXT)),
                    nodes = listOf(step("step", 0, activity)),
                )
            }
        }
        val name =
            sequenceInput(
                R.string.sequence_editor_name,
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        val field =
            sequenceControl(controller, 0, R.string.activity_editor_field_name)
                .fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_settings))).performClick()
        val toggle =
            composeTestRule
                .onLazyNode(hasContentDescription(text(R.string.sequence_editor_auto_advance)))
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        val countdown =
            sequenceInput(R.string.sequence_editor_start_countdown)
                .fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        val done =
            composeTestRule
                .onLazyNode(hasTestTag("sequence-editor-save"))
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        composeTestRule.runOnIdle { controller.enterManipulation(identity) }
        val before = controller.state.value
        composeTestRule.runOnIdle {
            name(AnnotatedString("Obsolete name"))
            field(AnnotatedString("Obsolete Field"))
            toggle()
            countdown(AnnotatedString("8"))
            done()
        }
        assertEquals(before, controller.state.value)
        assertFalse(
            controller.state.value.manipulation!!
                .canUndo,
        )
        assertEquals(0, writes)
        assertEquals(0, exits)
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(shortComment = "Current controller edit") } }
        assertEquals(
            1,
            controller.state.value.manipulation!!
                .operationCount,
        )
        val undoMatcher = hasText(text(R.string.sequence_editor_undo)) and isEnabled()
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_undo)))
        composeTestRule.waitUntil(5_000) { composeTestRule.onAllNodes(undoMatcher).fetchSemanticsNodes().size == 1 }
        // Match the retained-callback checks above: explicitly dispatch the current native command.
        composeTestRule
            .onNode(undoMatcher)
            .assertIsEnabled()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        assertEquals(before.readyDraft(), controller.state.value.readyDraft())
        assertEquals(
            0,
            controller.state.value.manipulation!!
                .operationCount,
        )
        assertTrue(
            controller.state.value.manipulation!!
                .canRedo,
        )
        composeTestRule.runOnIdle {
            controller.discardManipulation()
            name(AnnotatedString("Must not revive"))
            done()
        }
        assertEquals(before.readyDraft(), controller.state.value.readyDraft())
        assertEquals(0, writes)
        assertEquals(0, exits)
        controller.close()
    }

    @Test
    fun retainedManipulationApplyCannotCommitAfterDiscardOrReentry() {
        var writes = 0
        var exits = 0
        var canonical = pointerAuthoring(ActivityStep(SequenceNodeId("step"), 0, ActivitySnapshotId("snapshot-a")))
        val controller =
            SequenceTemplateEditorController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                SequenceTemplateEditorTarget.Existing(canonical.sequence.id),
                { canonical },
                { CatalogPage() },
                { _, _, _ -> error("No create") },
                { _, _, draft, _ ->
                    writes++
                    assertEquals("Pre-entry draft", draft.shortComment)
                    canonical =
                        canonical.copy(
                            sequence =
                                canonical.sequence.copy(
                                    revision = canonical.sequence.revision + 1,
                                    shortComment = draft.shortComment,
                                ),
                        )
                    canonical.sequence
                },
                Instant::now,
            )
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) { exits++ } } }
        awaitReady(controller)
        val identity = DraftIdentity.Existing(SequenceNodeId("step"))
        composeTestRule.runOnIdle {
            controller.updateDraft { it.copy(shortComment = "Pre-entry draft") }
            controller.enterManipulation(identity)
        }
        val apply =
            composeTestRule
                .onLazyNode(hasText(text(R.string.sequence_editor_apply)))
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        composeTestRule.runOnIdle {
            controller.updateDraft { it.copy(shortComment = "Manipulation draft") }
            controller.discardManipulation()
        }
        val discarded = controller.state.value
        composeTestRule.runOnIdle { apply() }
        assertEquals(discarded, controller.state.value)
        assertEquals("Pre-entry draft", discarded.readyDraft()?.shortComment)
        assertEquals(0, writes)
        composeTestRule.runOnIdle { controller.enterManipulation(identity) }
        composeTestRule.runOnIdle { apply() }
        assertEquals(0, writes)
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_apply))).performClick()
        composeTestRule.waitUntil { controller.state.value.appliedGeneration == 1L }
        assertEquals(1, writes)
        assertEquals(0, exits)
        assertEquals(
            "Pre-entry draft",
            controller.state.value
                .readyDraft()
                ?.shortComment,
        )
        controller.close()
    }

    @Test
    fun settingsCollapseRevokesNativeCallbacksAndRecoversOnlyMissingFocus() {
        var writes = 0
        val controller = controller(emptyList(), onWrite = { writes++ })
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        keyboard.enter()
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_settings))).performClick()
        val disclosure =
            composeTestRule
                .onNode(
                    hasText(text(R.string.sequence_editor_settings)) and
                        SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription),
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        val toggle =
            composeTestRule
                .onLazyNode(hasContentDescription(text(R.string.sequence_editor_auto_advance)))
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        val input = sequenceInput(R.string.sequence_editor_start_countdown)
        val countdown = input.fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        input.performTextReplacement("bad")
        keyboard.enter(input)
        input.performSemanticsAction(SemanticsActions.RequestFocus).apply { keyboard.awaitFocus(this) }
        val before = controller.state.value
        composeTestRule.runOnIdle { disclosure() }
        composeTestRule.runOnIdle {
            toggle()
            countdown(AnnotatedString("9"))
        }
        assertEquals(before, controller.state.value)
        assertEquals(0, writes)
        composeTestRule.waitUntil { composeTestRule.onAllNodes(isFocused()).fetchSemanticsNodes().size == 1 }
        val survivor = composeTestRule.onNode(isFocused())
        val survivorId = survivor.fetchSemanticsNode().id
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(shortComment = "Unrelated") } }
        composeTestRule.onNode(SemanticsMatcher("surviving owner") { it.id == survivorId }).assertIsFocused()
        survivor.performKeyInput { pressKey(Key.Tab) }
        composeTestRule.waitUntil {
            composeTestRule
                .onAllNodes(isFocused())
                .fetchSemanticsNodes()
                .singleOrNull()
                ?.id
                ?.let { it != survivorId } == true
        }
        composeTestRule.onNode(isFocused()).performKeyInput {
            keyDown(Key.ShiftLeft)
            pressKey(Key.Tab)
            keyUp(Key.ShiftLeft)
        }
        assertEquals(survivorId, composeTestRule.onNode(isFocused()).fetchSemanticsNode().id)
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_settings))).performClick()
        val reopened = controller.state.value
        composeTestRule.runOnIdle {
            toggle()
            countdown(AnnotatedString("7"))
        }
        assertEquals(reopened, controller.state.value)
        composeTestRule.onLazyNode(hasContentDescription(text(R.string.sequence_editor_auto_advance))).performClick()
        sequenceInput(R.string.sequence_editor_start_countdown).performTextReplacement("4")
        assertEquals(
            Duration.ofSeconds(4),
            controller.state.value
                .readyDraft()!!
                .settings.sequenceStartCountdown,
        )
        assertEquals(
            !before.readyDraft()!!.settings.autoAdvance,
            controller.state.value
                .readyDraft()!!
                .settings.autoAdvance,
        )
        assertEquals(0, writes)
        controller.close()
    }

    @Test
    fun expandedSettingsLazyDetachmentDoesNotRecoverOrRevokeItsLogicalControls() {
        val controller = presentSequenceFields()
        keyboard.enter()
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_settings))).performClick()
        val input = sequenceInput(R.string.sequence_editor_start_countdown)
        val countdown = input.fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        keyboard.enter(input)
        input.performSemanticsAction(SemanticsActions.RequestFocus).apply { keyboard.awaitFocus(this) }
        composeTestRule.onNodeWithTag("sequence-editor-page").performScrollToKey("top-end")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_add_step)).assertIsDisplayed()
        val position = editorScrollPosition()
        composeTestRule.runOnIdle { countdown(AnnotatedString("3")) }
        assertEquals(
            Duration.ofSeconds(3),
            controller.state.value
                .readyDraft()!!
                .settings.sequenceStartCountdown,
        )
        composeTestRule.waitForIdle()
        assertEquals(position, editorScrollPosition())
        controller.close()
    }

    @Test
    fun nativeManipulationMovesEveryContainerShapeDuplicatesAndDiscardsToPreEntryEdits() {
        val controller = existingController(manipulationAuthoring())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        keyboard.enter()
        val name = sequenceInput(R.string.sequence_editor_name)
        keyboard.awaitFocus(name)
        name.performTextReplacement("Before manipulation")
        name.assertTextContains("Before manipulation")
        composeTestRule.awaitSequenceFormLanding(keyboard)
        val baseline = controller.state.value.readyDraft()!!
        assertEquals("Before manipulation", baseline.name)
        activateNative(nativeManipulationNode(controller, "a", enter = true), structure = true)
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodes(
                    isFocused() and
                        SemanticsMatcher.expectValue(
                            SemanticsProperties.Role,
                            androidx.compose.ui.semantics.Role.Button,
                        ),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        nativeManipulationNode(controller, "a").assertIsSelected()
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_undo))).assertIsNotEnabled()
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_redo))).assertIsNotEnabled()
        nativeMove("r2", 0)
        assertManipulationHierarchy(controller, listOf("r1", "r2"), listOf("b", "c"), listOf("a"))
        activateNative(nativeManipulationNode(controller, "b"))
        nativeMove(null, 0)
        assertManipulationHierarchy(controller, listOf("b", "r1", "r2"), listOf("c"), listOf("a"))
        activateNative(nativeManipulationNode(controller, "c"))
        nativeMove("r2", 1)
        assertManipulationHierarchy(controller, listOf("b", "r1", "r2"), emptyList(), listOf("a", "c"))
        activateNative(nativeManipulationNode(controller, "a"))
        nativeMove("r2", 1)
        assertManipulationHierarchy(controller, listOf("b", "r1", "r2"), emptyList(), listOf("c", "a"))
        activateNative(nativeManipulationNode(controller, "r2"))
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_manipulation_duplicate))).assertIsNotEnabled()
        nativeMove(null, 0)
        assertManipulationHierarchy(controller, listOf("r2", "b", "r1"), emptyList(), listOf("c", "a"))
        activateNative(nativeManipulationNode(controller, "b"))
        nativeMove(null, 2)
        assertManipulationHierarchy(controller, listOf("r2", "r1", "b"), emptyList(), listOf("c", "a"))
        activateNative(composeTestRule.onLazyNode(hasText(text(R.string.sequence_manipulation_duplicate))))
        chooseNativeDestination("r1", 0)
        val duplicated = controller.state.value.readyDraft()!!
        val duplicate =
            controller.state.value.manipulation!!
                .selected
        assertTrue(duplicate is DraftIdentity.New)
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_manipulation_duplicate))).assertIsNotEnabled()
        activateNative(composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_undo))))
        assertEquals(
            DraftIdentity.Existing(SequenceNodeId("b")),
            controller.state.value.manipulation!!
                .selected,
        )
        activateNative(nativeManipulationNode(controller, "r1"))
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_redo))).assertIsEnabled()
        activateNative(composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_redo))))
        assertEquals(duplicated, controller.state.value.readyDraft())
        assertEquals(
            duplicate,
            controller.state.value.manipulation!!
                .selected,
        )
        activateNative(
            composeTestRule.onLazyNode(hasContentDescription(text(R.string.sequence_editor_manipulation_cancel))),
        )
        assertNull(controller.state.value.manipulation)
        assertEquals(baseline, controller.state.value.readyDraft())
        sequenceInput(R.string.sequence_editor_name).assertIsEnabled()
        assertEquals(0L, controller.state.value.appliedGeneration)
        controller.close()
    }

    @Test
    fun nativeMoveThenPointerDragUsesTheCurrentSourceContainer() {
        val controller = existingController(manipulationAuthoring())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.enterSequenceForm(keyboard)
        activateNative(nativeManipulationNode(controller, "a", enter = true), structure = true)
        nativeMove("r2", 0)
        // The preserved lazy row now belongs to r2; its drag scope must use that container.
        showEditorRows(repeatDropTag("r2"))
        drag(moveTag("a"), dropTarget("sequence-drop-top-end"), 0.9f)
        assertManipulationHierarchy(controller, listOf("r1", "r2", "a"), listOf("b", "c"), emptyList())
        assertEquals(
            2,
            controller.state.value.manipulation!!
                .operationCount,
        )
        controller.close()
    }

    @Test
    fun nativeRepeatEntryHasOnlyTopLevelSlotsAndDismissalRestoresAnExistingControl() {
        val controller = existingController(manipulationAuthoring())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.enterSequenceForm(keyboard)
        activateNative(nativeManipulationNode(controller, "r1", enter = true), structure = true)
        nativeManipulationNode(controller, "r1").assertIsSelected()
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_manipulation_duplicate))).assertIsNotEnabled()
        val move = composeTestRule.onLazyNode(hasText(text(R.string.sequence_manipulation_move)))
        activateNative(move)
        composeTestRule.onNodeWithTag("sequence-destination-top-0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sequence-destination-top-2").assertExists()
        composeTestRule
            .onNodeWithTag(
                sequenceDestinationKey(SequenceDropDestination(DraftIdentity.Existing(SequenceNodeId("r2")), 0)),
            ).assertDoesNotExist()
        val cancel = composeTestRule.onNodeWithText(text(R.string.sequence_manipulation_cancel_destination))
        activateNative(cancel)
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodes(
                    isFocused() and
                        SemanticsMatcher.expectValue(
                            SemanticsProperties.Role,
                            androidx.compose.ui.semantics.Role.Button,
                        ),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertEquals(
            0,
            controller.state.value.manipulation!!
                .operationCount,
        )
        nativeMove(null, 2)
        assertManipulationHierarchy(controller, listOf("a", "r2", "r1"), listOf("b", "c"), emptyList())
        controller.close()
    }

    @Test
    fun retainedNativeDestinationsRejectDismissalStructureDiscardHiddenAndCanonicalGenerations() {
        val controller = existingController(manipulationAuthoring())
        val visible = mutableStateOf(true)
        val shown = mutableStateOf(true)
        composeTestRule.setEditorContent {
            LifeTracingTheme {
                if (shown.value) {
                    SequenceTemplateEditorRoute(
                        controller,
                        isRouteVisible = visible.value,
                    ) {}
                }
            }
        }
        awaitReady(controller)
        composeTestRule.enterSequenceForm(keyboard)
        activateNative(nativeManipulationNode(controller, "a", enter = true), structure = true)

        fun open(): () -> Boolean {
            activateNative(composeTestRule.onLazyNode(hasText(text(R.string.sequence_manipulation_move))))
            return composeTestRule
                .onNodeWithTag(
                    "sequence-destination-top-0",
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        }

        fun rejected(action: () -> Boolean) {
            val before = controller.state.value
            composeTestRule.runOnIdle { action() }
            assertEquals(before, controller.state.value)
        }
        val dismissed = open()
        activateNative(composeTestRule.onNodeWithText(text(R.string.sequence_manipulation_cancel_destination)))
        rejected(dismissed)
        val completed = open()
        chooseNativeDestination("r2", 0)
        rejected(completed)
        val mutated = open()
        composeTestRule.runOnIdle {
            controller.moveManipulation(
                DraftIdentity.Existing(SequenceNodeId("b")),
                SequenceDropDestination(position = 0),
            )
        }
        val beforeRejection = controller.state.value.readyDraft()
        composeTestRule.runOnIdle { mutated() }
        assertEquals(beforeRejection, controller.state.value.readyDraft())
        val discard =
            composeTestRule
                .onLazyNode(hasContentDescription(text(R.string.sequence_editor_manipulation_cancel)))
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        val discarded = open()
        composeTestRule.runOnIdle { discard() }
        composeTestRule.waitForIdle()
        rejected(discarded)
        // Discard may keep a surviving control focused. It must not strand focus in the removed toolbar.
        composeTestRule.waitUntil { composeTestRule.onAllNodes(isFocused()).fetchSemanticsNodes().size == 1 }
        composeTestRule.onNode(isFocused()).assertIsEnabled().assertIsDisplayed()
        activateNative(nativeManipulationNode(controller, "a", enter = true), structure = true)
        val hidden = open()
        composeTestRule.runOnIdle { visible.value = false }
        composeTestRule.waitForIdle()
        rejected(hidden)
        composeTestRule.onNodeWithTag("sequence-destinations").assertDoesNotExist()
        composeTestRule.runOnIdle { visible.value = true }
        composeTestRule.waitForIdle()
        rejected(hidden)
        val canonical = open()
        composeTestRule.runOnIdle { controller.retry() }
        awaitReady(controller)
        rejected(canonical)
        assertNull(controller.state.value.manipulation)
        // Controller Ready precedes the deferred canonical focus landing. Observe
        // production recovery before scrolling away and requesting another control.
        composeTestRule.awaitSequenceFormLanding(keyboard)
        activateNative(nativeManipulationNode(controller, "a", enter = true), structure = true)
        val disposed = open()
        composeTestRule.runOnIdle { shown.value = false }
        composeTestRule.waitForIdle()
        rejected(disposed)
        controller.close()
    }

    @Test
    fun keyboardTraversalReachesOffscreenDestinationWithoutDragging() {
        val count = 24
        val base = manipulationAuthoring()
        val initial =
            base.sequence.nodes
                .filterIsInstance<ActivityStep>()
                .single()
        val nodes = List(count) { index -> initial.copy(id = SequenceNodeId("row-$index"), position = index) }
        val authoring = base.copy(sequence = base.sequence.copy(nodes = nodes))
        val controller = existingController(authoring)
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.enterSequenceForm(keyboard)
        activateNative(nativeManipulationNode(controller, "row-0", enter = true), structure = true)
        activateNative(composeTestRule.onLazyNode(hasText(text(R.string.sequence_manipulation_move))))
        val first = composeTestRule.onNodeWithTag("sequence-destination-top-0")
        keyboard.awaitFocus(first)
        for (index in 0 until count - 1) {
            val current = composeTestRule.onNodeWithTag("sequence-destination-top-$index")
            keyboard.sendKey(current, android.view.KeyEvent.KEYCODE_TAB)
            keyboard.awaitFocus(composeTestRule.onNodeWithTag("sequence-destination-top-${index + 1}"))
        }
        val last = composeTestRule.onNodeWithTag("sequence-destination-top-${count - 1}")
        last.assertIsDisplayed()
        keyboard.sendKey(last, android.view.KeyEvent.KEYCODE_ENTER)
        composeTestRule.waitForIdle()
        assertEquals(
            nodes.drop(1).map {
                it.id
            } + initial.copy(id = SequenceNodeId("row-0")).id,
            controller.state.value.readyDraft()!!.nodes.map {
                (it.identity as DraftIdentity.Existing).id
            },
        )
        assertEquals(
            1,
            controller.state.value.manipulation!!
                .operationCount,
        )
        controller.close()
    }

    @Test
    fun englishManipulationNativeTargetsSupportCombinedScaling() = manipulationScales(Locale.ENGLISH)

    @Test
    fun russianManipulationNativeTargetsSupportCombinedScaling() = manipulationScales(Locale.forLanguageTag("ru"))

    @Test
    fun equivalentNativeCountdownApplyCleansInputWithoutWritingAndAllowsBackAndSourceActions() {
        val canonical = manipulationAuthoring()
        val controller = existingController(canonical)
        var exits = 0
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) { exits++ } } }
        awaitReady(controller)
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_settings))).performClick()
        sequenceInput(R.string.sequence_editor_start_countdown).performTextReplacement("00")
        sequenceInput(R.string.sequence_editor_start_countdown).assertTextContains("00")
        keyboard.enter()
        assertTrue(controller.state.value.dirtyInput)
        activateNative(nativeManipulationNode(controller, "a", enter = true), structure = true)
        activateNative(composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_apply))))
        assertFalse(controller.state.value.dirtyInput)
        assertTrue(
            controller.state.value.textInputs
                .isEmpty(),
        )
        assertEquals(canonical.toAuthoringDraft(), controller.state.value.readyDraft())
        assertEquals(
            canonical.sequence.revision,
            (controller.state.value.load as SequenceTemplateEditorLoad.Ready).expectedRevision,
        )
        sequenceInput(R.string.sequence_editor_start_countdown).assertTextContains("0")
        val context = text(R.string.sequence_manipulation_top_step, "Same", 1)
        activateNative(
            composeTestRule.onLazyNode(
                hasContentDescription(
                    text(R.string.activity_editor_control_context, text(R.string.sequence_editor_edit_step), context),
                ),
            ),
        )
        composeTestRule.onLazyNode(hasText(text(R.string.sequence_editor_save_as_new_template))).assertIsEnabled()
        androidx.test.espresso.Espresso
            .pressBack()
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, exits)
        assertFalse(controller.state.value.discardConfirmationVisible)
        controller.close()
    }

    private fun manipulationScales(locale: Locale) {
        val configuration =
            android.content.res.Configuration(composeTestRule.activity.resources.configuration).apply {
                setLocale(locale)
                fontScale =
                    2f
            }
        val context = composeTestRule.activity.createConfigurationContext(configuration)
        val appearance = mutableStateOf(AppearancePreferences(interfaceScalePercent = 90, textScalePercent = 90))
        val controller = existingController(manipulationAuthoring())
        composeTestRule.setEditorContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides configuration,
                LocalDensity provides Density(density.density, 2f),
            ) {
                LifeTracingAppearance(appearance.value) { SequenceTemplateEditorRoute(controller) {} }
            }
        }
        awaitReady(controller)
        val entry =
            context.getString(
                R.string.activity_editor_control_context,
                context.getString(R.string.sequence_manipulation_enter),
                context.getString(R.string.sequence_manipulation_repeat, 2, 2),
            )
        composeTestRule.onLazyNode(hasLongPressLabel(entry)).performSemanticsAction(SemanticsActions.OnLongClick)
        val repeatContext = context.getString(R.string.sequence_manipulation_repeat, 2, 2)
        val childContext = context.getString(R.string.sequence_manipulation_child, "Same", 1, repeatContext)
        for ((interfaceScale, textScale) in listOf(90 to 90, 120 to 130)) {
            composeTestRule.runOnIdle {
                appearance.value =
                    AppearancePreferences(interfaceScalePercent = interfaceScale, textScalePercent = textScale)
            }
            val operations =
                listOf(
                    R.string.sequence_manipulation_move to repeatContext,
                    R.string.sequence_manipulation_duplicate to childContext,
                )
            for ((operation, nodeContext) in operations) {
                val select =
                    context.getString(
                        R.string.activity_editor_control_context,
                        context.getString(R.string.sequence_manipulation_select),
                        nodeContext,
                    )
                composeTestRule
                    .onLazyNode(
                        hasContentDescription(select),
                    ).performSemanticsAction(SemanticsActions.OnClick)
                val action = composeTestRule.onLazyNode(hasText(context.getString(operation)))
                val minimum = 48 * context.resources.displayMetrics.density
                val bounds = action.fetchSemanticsNode().touchBoundsInRoot
                assertTrue(bounds.width >= minimum - 1)
                assertTrue(bounds.height >= minimum - 1)
                action.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
                val sourceContext =
                    context.getString(
                        R.string.sequence_manipulation_destination_title,
                        context.getString(operation),
                        nodeContext,
                    )
                composeTestRule.onNode(hasContentDescription(sourceContext)).assert(
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
                )
                val destinations = composeTestRule.onNodeWithTag("sequence-destinations")
                assertTrue(
                    "Destinations retain a usable viewport",
                    destinations.fetchSemanticsNode().boundsInRoot.height >= minimum - 1,
                )
                destinations.performScrollToKey("sequence-destination-top-0")
                val first = composeTestRule.onNodeWithTag("sequence-destination-top-0")
                try {
                    first.assertIsDisplayed().assert(
                        SemanticsMatcher.expectValue(
                            SemanticsProperties.Role,
                            androidx.compose.ui.semantics.Role.Button,
                        ),
                    )
                } catch (failure: AssertionError) {
                    throw AssertionError(
                        "Destination layout locale=$locale scales=$interfaceScale/$textScale operation=$operation: " +
                            "list=${destinations.fetchSemanticsNode().boundsInRoot} first=${first.fetchSemanticsNode().boundsInRoot}",
                        failure,
                    )
                }
                val firstBounds = first.fetchSemanticsNode().touchBoundsInRoot
                assertTrue(firstBounds.width >= minimum - 1)
                assertTrue(firstBounds.height >= minimum - 1)
                val lastKey =
                    if (operation == R.string.sequence_manipulation_duplicate) {
                        sequenceDestinationKey(
                            SequenceDropDestination(DraftIdentity.Existing(SequenceNodeId("r2")), 0),
                        )
                    } else {
                        "sequence-destination-top-2"
                    }
                destinations.performScrollToKey(lastKey)
                composeTestRule.onNodeWithTag(lastKey).assertIsDisplayed()
                composeTestRule
                    .onNodeWithText(context.getString(R.string.sequence_manipulation_cancel_destination))
                    .performSemanticsAction(SemanticsActions.OnClick)
            }
        }
        controller.close()
    }

    private fun manipulationAuthoring(): SequenceTemplateAuthoringState =
        pointerAuthoring(
            ActivityStep(SequenceNodeId("a"), 0, ActivitySnapshotId("snapshot-a")),
            SequenceRepeatBlock(
                SequenceNodeId("r1"),
                1,
                2,
                listOf(
                    ActivityStep(SequenceNodeId("b"), 0, ActivitySnapshotId("snapshot-b")),
                    ActivityStep(SequenceNodeId("c"), 1, ActivitySnapshotId("snapshot-c")),
                ),
            ),
            SequenceRepeatBlock(SequenceNodeId("r2"), 2, 2, emptyList()),
        ).let {
            it.copy(
                activitySnapshots =
                    it.activitySnapshots.mapValues { (_, snapshot) ->
                        snapshot.copy(name = "Same")
                    },
            )
        }

    private fun nativeManipulationNode(
        controller: SequenceTemplateEditorController,
        id: String,
        enter: Boolean = false,
    ): SemanticsNodeInteraction {
        val draft = controller.state.value.readyDraft()!!
        val identity = DraftIdentity.Existing(SequenceNodeId(id))
        var label: String? = null
        draft.nodes.forEach { node ->
            when (node) {
                is SequenceNodeDraft.Step ->
                    if (node.identity ==
                        identity
                    ) {
                        label = text(R.string.sequence_manipulation_top_step, "Same", node.position + 1)
                    }
                is SequenceNodeDraft.Repeat -> {
                    val parent = text(R.string.sequence_manipulation_repeat, node.value.repeatCount, node.position + 1)
                    if (node.identity == identity) label = parent
                    node.value.children.forEach { child ->
                        if (child.identity ==
                            identity
                        ) {
                            label = text(R.string.sequence_manipulation_child, "Same", child.position + 1, parent)
                        }
                    }
                }
            }
        }
        val operation =
            when {
                enter -> R.string.sequence_manipulation_enter
                controller.state.value.manipulation
                    ?.selected == identity &&
                    draft.nodes.none {
                        it is SequenceNodeDraft.Repeat && it.identity == identity
                    } -> R.string.sequence_editor_edit_step
                else -> R.string.sequence_manipulation_select
            }
        val description = text(R.string.activity_editor_control_context, text(operation), requireNotNull(label))
        return composeTestRule.onLazyNode(
            if (enter) hasLongPressLabel(description) else hasContentDescription(description),
        )
    }

    private fun nativeMove(
        repeat: String?,
        position: Int,
    ) {
        activateNative(composeTestRule.onLazyNode(hasText(text(R.string.sequence_manipulation_move))))
        chooseNativeDestination(repeat, position)
    }

    private fun chooseNativeDestination(
        repeat: String?,
        position: Int,
    ) {
        val destination = SequenceDropDestination(repeat?.let { DraftIdentity.Existing(SequenceNodeId(it)) }, position)
        val key = sequenceDestinationKey(destination)
        composeTestRule.onNodeWithTag("sequence-destinations").performScrollToKey(key)
        activateNative(composeTestRule.onNodeWithTag(key))
    }

    private fun activateNative(
        node: SemanticsNodeInteraction,
        structure: Boolean = false,
    ) {
        node.performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard.awaitFocus(node)
        keyboard.sendKey(
            node,
            if (structure) android.view.KeyEvent.KEYCODE_MENU else android.view.KeyEvent.KEYCODE_ENTER,
        )
        composeTestRule.waitForIdle()
        if (composeTestRule.onAllNodes(hasTestTag("sequence-destinations")).fetchSemanticsNodes().isNotEmpty()) {
            // Observe the deferred production landing before requesting a destination or Cancel's focus.
            keyboard.awaitFocus(composeTestRule.onNodeWithTag("sequence-destination-top-0"))
        }
    }

    private fun assertManipulationHierarchy(
        controller: SequenceTemplateEditorController,
        top: List<String>,
        first: List<String>,
        second: List<String>,
    ) {
        val draft = controller.state.value.readyDraft()!!
        assertEquals(top, draft.nodes.map { it.identity.existingValue() })
        assertEquals(draft.nodes.indices.toList(), draft.nodes.map { it.position })
        val repeats =
            draft.nodes.filterIsInstance<SequenceNodeDraft.Repeat>().associateBy {
                it.identity.existingValue()
            }
        for ((id, expected) in listOf("r1" to first, "r2" to second)) {
            val children = repeats.getValue(id).value.children
            assertEquals(expected, children.map { it.identity.existingValue() })
            assertEquals(children.indices.toList(), children.map { it.position })
        }
    }

    private fun sequenceScales(locale: Locale) {
        val configuration =
            android.content.res.Configuration(composeTestRule.activity.resources.configuration).apply {
                setLocale(locale)
                fontScale = 2f
            }
        val context = composeTestRule.activity.createConfigurationContext(configuration)
        val appearance = mutableStateOf(AppearancePreferences(interfaceScalePercent = 90, textScalePercent = 90))
        val controller = controller(emptyList())
        composeTestRule.setEditorContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides configuration,
                LocalDensity provides Density(density.density, 2f),
            ) {
                LifeTracingAppearance(appearance.value) { SequenceTemplateEditorRoute(controller) {} }
            }
        }
        awaitReady(controller)
        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    fields =
                        listOf(
                            SequenceFieldDraft(
                                DraftIdentity.New("scale"),
                                0,
                                "Repeated name",
                                CustomFieldType.CATEGORY,
                                categoryOptions =
                                    listOf(
                                        SequenceCategoryOptionDraft(DraftIdentity.New("option"), 0, "Repeated label"),
                                    ),
                            ),
                        ),
                )
            }
        }
        for (scale in listOf(90 to 90, 120 to 130)) {
            composeTestRule.runOnIdle {
                appearance.value =
                    AppearancePreferences(interfaceScalePercent = scale.first, textScalePercent = scale.second)
            }
            composeTestRule.onLazyNode(
                hasContentDescription(
                    context.getString(
                        R.string.activity_editor_add_field_context,
                        context.getString(R.string.activity_editor_category),
                    ),
                ),
            )
            val targets =
                composeTestRule
                    .onAllNodes(
                        SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick),
                    ).fetchSemanticsNodes()
            val minimum = 48 * context.resources.displayMetrics.density
            assertEditorTargetsSeparate(targets, scale)
            targets.forEach { target ->
                val description = target.config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull()
                val matcher =
                    if (description != null) {
                        hasContentDescription(description)
                    } else {
                        hasText(target.config[SemanticsProperties.Text].first().text) and
                            SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
                    }
                val node = composeTestRule.onLazyNode(matcher)
                node.revealInViewport().assertIsDisplayed()
                val bounds = node.fetchSemanticsNode().touchBoundsInRoot
                assertTrue(bounds.width >= minimum - 1)
                assertTrue(bounds.height >= minimum - 1)
                assertTrue(bounds.left >= 0)
                assertTrue(bounds.right <= composeTestRule.activity.resources.displayMetrics.widthPixels)
            }
        }
        keyboard.enter()
        val back = composeTestRule.onNodeWithTag("sequence-editor-name")
        keyboard.closeKeyboard(back)
        back.performSemanticsAction(SemanticsActions.RequestFocus).apply { keyboard.awaitFocus(this) }
        composeTestRule.runOnIdle { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        val keep =
            composeTestRule
                .onNodeWithText(context.getString(R.string.editor_continue))
                .apply { keyboard.awaitFocus(this) }
        val minimum = 48 * context.resources.displayMetrics.density
        assertTrue(keep.fetchSemanticsNode().touchBoundsInRoot.height >= minimum - 1)
        keyboard.sendKey(keep, android.view.KeyEvent.KEYCODE_ENTER)
        composeTestRule.waitUntil { !controller.state.value.discardConfirmationVisible }
        controller.close()
    }

    private fun presentSequenceFields(vararg fields: SequenceFieldDraft): SequenceTemplateEditorController {
        val controller = controller(emptyList())
        composeTestRule.setEditorContent { LifeTracingTheme { SequenceTemplateEditorRoute(controller) {} } }
        awaitReady(controller)
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(fields = fields.toList()) } }
        return controller
    }

    private fun repeatAddStep(
        repetitions: Int,
        position: Int,
    ): SemanticsNodeInteraction {
        val label = text(R.string.sequence_editor_repeat_label, repetitions)
        val context = text(R.string.sequence_manipulation_repeat, repetitions, position)
        return composeTestRule.onLazyNode(
            hasText(text(R.string.sequence_editor_add_step_to_repeat, label)) and
                hasContentDescription(text(R.string.sequence_editor_add_step_to_repeat, context)),
        )
    }

    private fun sequenceInput(label: Int) = composeTestRule.onLazyNode(hasText(text(label)) and hasSetTextAction())

    private fun sequenceContext(
        controller: SequenceTemplateEditorController,
        ordinal: Int,
    ): String {
        val field =
            controller.state.value
                .readyDraft()!!
                .fields[ordinal]
        val type =
            when (field.type) {
                CustomFieldType.NUMBER -> R.string.activity_editor_number
                CustomFieldType.CATEGORY -> R.string.activity_editor_category
                CustomFieldType.TEXT -> R.string.activity_editor_text
            }
        return text(R.string.activity_editor_field_context, text(type), ordinal + 1, field.name)
    }

    private fun singleSequenceField(controller: SequenceTemplateEditorController) =
        controller.state.value
            .readyDraft()!!
            .fields
            .single()

    private fun verifyCheckboxDefault(controller: SequenceTemplateEditorController) {
        val no = SequenceCategoryOptionDraft(DraftIdentity.New("no"), 0, "No")
        val yes = SequenceCategoryOptionDraft(DraftIdentity.New("yes"), 1, "Yes")
        val preset =
            SequenceFieldDraft(
                DraftIdentity.New("checkbox"),
                0,
                "Confirmed",
                CustomFieldType.CATEGORY,
                defaultCategoryOption = no.identity,
                categoryOptions = listOf(no, yes),
            )
        composeTestRule.runOnIdle { controller.updateDraft { it.copy(fields = listOf(preset)) } }
        sequenceControl(controller, 0, R.string.field_checkbox_default).assertIsOff().performClick()
        sequenceControl(controller, 0, R.string.field_checkbox_default).assertIsOn()
        assertEquals(yes.identity, singleSequenceField(controller).defaultCategoryOption)
        sequenceControl(controller, 0, R.string.field_unanswered).performClick()
        val empty = singleSequenceField(controller)
        assertNull(empty.defaultCategoryOption)
        sequenceControl(controller, 0, R.string.field_category_options).performClick()
        sequenceOptionControl(controller, 0, 0, R.string.activity_editor_make_default).assertIsNotSelected()
        sequenceOptionControl(controller, 0, 1, R.string.activity_editor_make_default).assertIsNotSelected()
        assertEquals(preset.copy(defaultCategoryOption = null), singleSequenceField(controller))
    }

    private fun sequenceControl(
        controller: SequenceTemplateEditorController,
        ordinal: Int,
        operation: Int,
    ) = composeTestRule
        .onLazyNode(
            hasContentDescription(
                text(
                    R.string.activity_editor_control_context,
                    text(operation),
                    sequenceContext(controller, ordinal),
                ),
            ),
        ).revealInViewport()

    private fun sequenceOptionControl(
        controller: SequenceTemplateEditorController,
        field: Int,
        option: Int,
        operation: Int,
    ) = composeTestRule
        .onLazyNode(
            hasContentDescription(
                text(
                    R.string.activity_editor_control_context,
                    text(operation),
                    text(
                        R.string.activity_editor_option_context,
                        sequenceContext(controller, field),
                        option + 1,
                        controller.state.value
                            .readyDraft()!!
                            .fields[field]
                            .categoryOptions[option]
                            .label,
                    ),
                ),
            ),
        ).revealInViewport()

    private fun controller(
        choices: List<TemplateChoice>,
        onWrite: () -> Unit = {},
    ) = SequenceTemplateEditorController(
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        SequenceTemplateEditorTarget.New,
        { null },
        { CatalogPage(choices) },
        { draft, _, at ->
            onWrite()
            template(draft, at)
        },
        { _, _, draft, at ->
            onWrite()
            template(draft, at)
        },
        Instant::now,
    )

    private fun existingController(authoring: SequenceTemplateAuthoringState) =
        SequenceTemplateEditorController(
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            SequenceTemplateEditorTarget.Existing(authoring.sequence.id),
            { authoring },
            { CatalogPage() },
            { _, _, _ -> error("Create is not used") },
            { _, _, _, _ -> error("Save is not used") },
            Instant::now,
        )

    private fun drag(
        sourceTag: String,
        target: SemanticsNodeInteraction,
        targetYFraction: Float = 0.5f,
    ) {
        val source = composeTestRule.onNodeWithTag(sourceTag, useUnmergedTree = true)
        composeTestRule.waitForIdle()
        val sourceBounds = source.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val targetBounds = target.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val targetPoint = targetBounds.center.copy(y = targetBounds.top + targetBounds.height * targetYFraction)
        source.performTouchInput {
            swipe(center, targetPoint - sourceBounds.topLeft, 400)
        }
        composeTestRule.waitForIdle()
    }

    private fun showEditorRows(firstRowTag: String) {
        // Align the first participating row, not the form above it, with the viewport.
        composeTestRule
            .onNodeWithTag("sequence-editor-page")
            .performScrollToKey(firstRowTag.removePrefix("sequence-drop-"))
    }

    private fun editorPage() = composeTestRule.onNodeWithTag("sequence-editor-page", useUnmergedTree = true)

    private fun editorScrollPosition() =
        editorPage().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    /** At most 43 frames and 12 current fixture nodes; no sleeps or extra scrolling actions. */
    private fun edgeDragFrame(
        label: String,
        sourceId: String,
        pointerRoot: Offset?,
    ): String {
        val range = editorPage().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        val nodes =
            composeTestRule
                .onAllNodes(
                    SemanticsMatcher("current edge-drag geometry") {
                        val tag = it.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
                        tag == "sequence-editor-page" || tag == moveTag(sourceId) || tag.startsWith("sequence-drop-")
                    },
                    useUnmergedTree = true,
                ).fetchSemanticsNodes()
        val sourceDisplayed = composeTestRule.onNodeWithTag(moveTag(sourceId), useUnmergedTree = true).isDisplayed()
        val repeatDisplayed = dropTarget(repeatDropTag("r2")).isDisplayed()
        return buildString {
            append(
                "$label; injectedRoot=$pointerRoot; " +
                    "scroll=${range.value()}/${range.maxValue()}; nodes=${nodes.size}; " +
                    "sourceDisplayed=$sourceDisplayed; repeatR2Displayed=$repeatDisplayed",
            )
            nodes.take(12).forEach { node ->
                append("\n  ${node.config.getOrNull(SemanticsProperties.TestTag)}: ")
                append("origin=${node.positionInRoot}; size=${node.size}; clipped=${node.boundsInRoot}")
            }
        }
    }

    private fun edgeDragFailure(
        failure: AssertionError,
        trace: List<String>,
    ): AssertionError {
        // Retain before pointer cancellation changes the state, using the established file/logcat transport.
        val diagnostics = "Sequence edge-held drag assertion: ${failure.message}\n" + trace.joinToString("\n")
        return AssertionError("Sequence edge-held drag failed. ${nativeFailureReport(diagnostics)}", failure)
    }

    private fun startHandleDrag(id: String): Offset {
        val page = editorPage()
        val origin = page.fetchSemanticsNode().boundsInRoot.topLeft
        val handle = composeTestRule.onNodeWithTag(moveTag(id), useUnmergedTree = true)
        val handleBounds = handle.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val start = handleBounds.center - origin
        val horizontalSlop = with(composeTestRule.density) { 32.dp.toPx() }
        page.performTouchInput {
            down(start)
            // Cross touch slop horizontally first so drag recognition does not overshoot pointerY.
            moveTo(start + Offset(horizontalSlop, 0f), delayMillis = 32)
        }
        return handleBounds.center + Offset(horizontalSlop, 0f)
    }

    private fun pointerAuthoring(
        vararg nodes: com.alexandr5476.lifetracing.domain.SequenceNode,
    ): SequenceTemplateAuthoringState {
        val snapshots =
            listOf("a", "b", "c").associate { value ->
                val id = ActivitySnapshotId("snapshot-$value")
                id to snapshot(id, mapOf("a" to "Top A", "b" to "Top B", "c" to "Child C").getValue(value))
            }
        return SequenceTemplateAuthoringState(
            SequenceTemplate(
                SequenceTemplateId("pointer-sequence"),
                "Pointer workout",
                null,
                StatisticsSeriesId("pointer-series"),
                revision = 1,
                createdAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
                nodes = nodes.toList(),
            ),
            snapshots,
        )
    }

    private fun moveTag(id: String) = "sequence-move-${DraftIdentity.Existing(SequenceNodeId(id)).editorKey()}"

    private fun duplicateTag(id: String) =
        "sequence-duplicate-${DraftIdentity.Existing(SequenceNodeId(id)).editorKey()}"

    private fun dropTarget(tag: String) = composeTestRule.onNodeWithTag(tag, useUnmergedTree = true)

    private fun stepDropTag(id: String) = dropTag("step", id)

    private fun repeatDropTag(id: String) = dropTag("repeat", id)

    private fun dropTag(
        prefix: String,
        id: String,
    ) = "sequence-drop-$prefix:${DraftIdentity.Existing(SequenceNodeId(id)).editorKey()}"

    private fun awaitReady(controller: SequenceTemplateEditorController) {
        composeTestRule.waitUntil(5_000) { controller.state.value.load !is SequenceTemplateEditorLoad.Loading }
        val load = controller.state.value.load
        assertTrue("Expected a Ready fixture, got $load", load is SequenceTemplateEditorLoad.Ready)
    }

    private fun choice(
        id: String,
        name: String,
        mode: TimeTrackingMode,
        timer: Duration? = null,
        mainValue: String? = null,
        unit: String? = null,
        value: Long? = null,
    ) = TemplateChoice(
        ActivityTemplateId(id),
        name,
        mode,
        timer,
        mainValue?.let { CatalogMainNumber(it, unit, 0, value) },
    )

    private fun showPending(
        controller: SequenceTemplateEditorController,
        templateId: String,
        stepKey: String,
    ) {
        composeTestRule.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            step(
                                stepKey,
                                0,
                                StepActivityDraft.FromTemplate(ActivityTemplateId(templateId)),
                            ),
                        ),
                )
            }
        }
    }

    private fun step(
        key: String,
        position: Int,
        activity: StepActivityDraft,
    ) = SequenceNodeDraft.Step(ActivityStepDraft(DraftIdentity.New(key), position, activity))

    private fun template(
        draft: SequenceTemplateDraft,
        at: Instant,
    ) = SequenceTemplate(
        SequenceTemplateId("saved"),
        draft.name,
        draft.shortComment,
        StatisticsSeriesId("series"),
        createdAt = at,
        updatedAt = at,
    )

    private fun snapshot(
        id: ActivitySnapshotId,
        name: String,
    ) = ActivityConfigSnapshot(
        id,
        name,
        null,
        TimeTrackingMode.STOPWATCH,
        null,
        null,
        null,
        null,
        false,
        Instant.EPOCH,
    )

    private fun linkedAuthoring(
        stepId: SequenceNodeId,
        snapshotId: ActivitySnapshotId,
        sourceId: ActivityTemplateId,
        sourceRevision: Long,
        sequenceRevision: Long,
    ) = SequenceTemplateAuthoringState(
        SequenceTemplate(
            SequenceTemplateId("source-sequence"),
            "Source sequence",
            null,
            StatisticsSeriesId("source-sequence-series"),
            revision = sequenceRevision,
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
            nodes = listOf(ActivityStep(stepId, 0, snapshotId)),
        ),
        mapOf(
            snapshotId to
                snapshot(snapshotId, "Linked activity").copy(
                    sourceTemplateId = sourceId,
                    sourceRevision = sourceRevision,
                    statisticsSeriesId = StatisticsSeriesId("source-series"),
                ),
        ),
    )

    private fun assertSourceActionsVisible() {
        composeTestRule.onNodeWithTag("step-editor-done").assertIsDisplayed()
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_update_from_source)))
            .revealInViewport()
            .assertIsDisplayed()
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_update_source)))
            .revealInViewport()
            .assertIsDisplayed()
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_save_as_new_template)))
            .revealInViewport()
            .assertIsDisplayed()
    }

    private fun assertOnlySaveAsNewVisible() {
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_update_from_source)).assertDoesNotExist()
        composeTestRule.onNodeWithText(text(R.string.sequence_editor_update_source)).assertDoesNotExist()
        composeTestRule
            .onLazyNode(hasText(text(R.string.sequence_editor_save_as_new_template)))
            .revealInViewport()
            .assertIsDisplayed()
    }

    private fun text(
        id: Int,
        vararg arguments: Any,
    ) = composeTestRule.activity.getString(id, *arguments)

    private fun DraftIdentity<SequenceNodeId>.existingValue() = (this as DraftIdentity.Existing).id.value

    private fun SequenceNodeDraft.stepsForTest() =
        when (this) {
            is SequenceNodeDraft.Step -> listOf(value)
            is SequenceNodeDraft.Repeat -> value.children
        }
}
