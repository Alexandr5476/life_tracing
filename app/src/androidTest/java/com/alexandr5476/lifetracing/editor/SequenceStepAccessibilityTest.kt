@file:Suppress("LongMethod", "TooManyFunctions")

package com.alexandr5476.lifetracing.editor

import android.content.res.Configuration
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.ReadCatalog
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceRepeatBlockDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance
import com.alexandr5476.lifetracing.ui.onLazyNode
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.Locale

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class SequenceStepAccessibilityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val keyboard = KeyboardInputFixture(compose)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val visible = mutableStateOf(true)
    private val attachment = mutableStateOf(0)
    private var editor: SequenceTemplateEditorController? = null
    private var resources: android.content.Context? = null

    @After
    fun close() {
        editor?.close()
        scope.cancel()
    }

    @Test
    fun nativePickerCreatesIndependentLocalAndSameNameTemplateStepsInExactContainers() {
        val choices = listOf(choice("one"), choice("two"))
        val repeat = SequenceRepeatBlockDraft(DraftIdentity.New("repeat"), 0, 2, emptyList())
        val controller =
            present(SequenceTemplateDraft("Sequence", null, nodes = listOf(SequenceNodeDraft.Repeat(repeat))), {
                choices
            })
        activate(native(R.string.sequence_editor_add_step))
        val choose = compose.onNodeWithTag("step-choose-template")
        val cancelled = choose.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        androidx.test.espresso.Espresso
            .pressBack()
        compose.runOnIdle { cancelled() }
        assertEquals(
            1,
            controller.state.value
                .readyDraft()!!
                .nodes.size,
        )
        activate(native(R.string.sequence_editor_add_step))
        val added =
            (
                controller.state.value
                    .readyDraft()!!
                    .nodes
                    .last() as SequenceNodeDraft.Step
            ).value
        assertTrue(added.identity is DraftIdentity.New)
        assertTrue(added.activity is StepActivityDraft.Local)
        input(R.string.sequence_editor_name, context(added)).performTextReplacement("Local")
        activate(compose.onNodeWithTag("step-editor-done"))
        val destination = text(R.string.sequence_manipulation_repeat, 2, 1)
        activate(
            compose.onLazyNode(hasContentDescription(text(R.string.sequence_editor_add_step_to_repeat, destination))),
        )
        chooseExisting()
        val description =
            text(
                R.string.sequence_step_picker_choice,
                2,
                choices[1].name,
                text(R.string.activity_editor_stopwatch),
                text(R.string.sequence_editor_add_step_to_repeat, destination),
            )
        val row = compose.onNode(hasContentDescription(description))
        assertEquals(
            text(R.string.sequence_editor_add_step_to_repeat, destination),
            row.fetchSemanticsNode().config[SemanticsActions.OnClick].label,
        )
        activate(row)
        val current = controller.state.value.readyDraft()!!
        val child = (current.nodes.first() as SequenceNodeDraft.Repeat).value.children.single()
        assertEquals(StepActivityDraft.FromTemplate(choices[1].activityId), child.activity)
        assertTrue(child.identity is DraftIdentity.New)
        assertTrue(child.identity != added.identity)
        assertEquals(0, child.position)
        assertEquals(1, added.position)
    }

    @Test
    fun pickerKeepsTheFolderAndIgnoresALateSearchBeforeKeyboardInsertion() {
        val shelf = Folder(FolderId("shelf"), "Books", null, Instant.EPOCH, Instant.EPOCH)
        val local = choice("local").copy(name = "Reading", folderId = shelf.id, pinnedRank = 0)
        val remote = choice("remote").copy(name = "Walking")
        val slow = CompletableDeferred<CatalogPage>()
        val controller =
            createEditor { request ->
                when {
                    request.location.query == "w" -> slow.await()
                    request.location.searching -> CatalogPage(listOf(remote))
                    request.location.folderId == shelf.id -> CatalogPage(listOf(local), folder = shelf)
                    else -> CatalogPage(listOf(local), listOf(shelf))
                }
            }
        showEditor(controller, SequenceTemplateDraft("Morning", null))
        activate(native(R.string.sequence_editor_add_step))
        chooseExisting()
        val list = compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog()))
        list.performScrollToNode(hasText(shelf.name))
        activate(compose.onNodeWithTag("catalog-folder-shelf"))
        val search = compose.onNodeWithTag("step-catalog-search")
        search.performTextReplacement("w")
        // The state-based text field publishes each edit through snapshotFlow.
        compose.waitUntil(5000) { controller.state.value.stepCatalog.location.query == "w" }
        assertTrue(controller.state.value.stepCatalog.loading)
        search.performTextReplacement("wa")
        compose.waitUntil(5000) {
            controller.state.value.stepCatalog.page
                ?.items == listOf(remote)
        }
        compose.runOnIdle { assertTrue(slow.complete(CatalogPage(listOf(local)))) }
        list.performScrollToNode(hasText(remote.name))
        compose.onNodeWithText(remote.name).assertExists()
        search.performTextReplacement("")
        compose.waitUntil(5000) {
            controller.state.value.stepCatalog.page
                ?.folder == shelf
        }
        compose.runOnIdle { assertEquals(shelf.id, controller.state.value.stepCatalog.location.folderId) }
        list.performScrollToNode(hasText(local.name))
        activate(compose.onNode(hasText(local.name) and hasAnyAncestor(isDialog())))
        val step =
            controller.state.value
                .readyDraft()!!
                .nodes
                .single() as SequenceNodeDraft.Step
        assertEquals(StepActivityDraft.FromTemplate(local.activityId), step.value.activity)
    }

    @Test
    fun nativePickerKeepsBoundedPagesAndRevokesHiddenRecreatedAndRemovedTargetActions() {
        var reads = 0
        var continuations = 0
        val first = List(50) { choice("first-$it") }
        val later = List(50) { choice("later-$it") }
        val repeat = SequenceRepeatBlockDraft(DraftIdentity.New("repeat"), 0, 2, emptyList())
        val controller =
            present(
                SequenceTemplateDraft("Sequence", null, nodes = listOf(SequenceNodeDraft.Repeat(repeat))),
                {
                    reads++
                    first
                },
                { cursor ->
                    assertEquals(first.last(), cursor)
                    continuations++
                    later
                },
            )
        assertEquals(0, reads)
        activate(native(R.string.sequence_editor_add_step))
        chooseExisting()
        assertEquals(1, reads)
        val list = compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog()))
        list.performScrollToNode(hasText(text(R.string.sequence_editor_load_more)))
        activate(dialog(R.string.sequence_editor_load_more))
        assertEquals(1, continuations)
        val destination = text(R.string.sequence_step_top_destination)
        val last =
            text(
                R.string.sequence_step_picker_choice,
                100,
                later.last().name,
                text(R.string.activity_editor_stopwatch),
                destination,
            )
        list.performScrollToNode(hasContentDescription(last))
        val action = compose.onNode(hasContentDescription(last)).fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertEquals(destination, action.label)
        val old = requireNotNull(action.action)
        compose.runOnIdle { visible.value = false }
        compose.waitForIdle()
        compose.runOnIdle { old() }
        assertEquals(
            1,
            controller.state.value
                .readyDraft()!!
                .nodes.size,
        )
        compose.runOnIdle { visible.value = true }
        compose.waitForIdle()
        activate(native(R.string.sequence_editor_add_step))
        chooseExisting()
        compose.runOnIdle { old() }
        compose.onNode(isDialog()).assertExists()
        compose
            .onNode(
                hasScrollToIndexAction() and hasAnyAncestor(isDialog()),
            ).performScrollToNode(hasContentDescription(last))
        activate(compose.onNode(hasContentDescription(last)))
        val selected =
            (
                controller.state.value
                    .readyDraft()!!
                    .nodes
                    .last() as SequenceNodeDraft.Step
            ).value
        assertEquals(StepActivityDraft.FromTemplate(later.last().activityId), selected.activity)
        val repeatContext = text(R.string.sequence_manipulation_repeat, 2, 1)
        activate(
            compose.onLazyNode(hasContentDescription(text(R.string.sequence_editor_add_step_to_repeat, repeatContext))),
        )
        val removed =
            compose
                .onNodeWithTag("step-choose-template")
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.runOnIdle {
            controller.updateDraft { it.copy(nodes = emptyList()) }
            removed()
        }
        assertTrue(
            controller.state.value
                .readyDraft()!!
                .nodes
                .isEmpty(),
        )
        compose.waitForIdle()
        activate(native(R.string.sequence_editor_add_step))
        val recreated =
            compose
                .onNodeWithTag("step-choose-template")
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        androidx.test.espresso.Espresso
            .pressBack()
        compose.runOnIdle { attachment.value++ }
        compose.waitForIdle()
        compose.runOnIdle { recreated() }
        assertTrue(
            controller.state.value
                .readyDraft()!!
                .nodes
                .isEmpty(),
        )
        assertEquals(1, reads)
        assertEquals(1, continuations)
    }

    @Test
    fun nativePickerReportsLoadingFailureEmptyAndCancellationWithoutWrites() {
        val pending = CompletableDeferred<List<TemplateChoice>>()
        var reads = 0
        val controller =
            present(SequenceTemplateDraft("Sequence", null), {
                if (++reads ==
                    1
                ) {
                    pending.await()
                } else {
                    emptyList()
                }
            })
        activate(native(R.string.sequence_editor_add_step))
        chooseExisting()
        compose.onNodeWithText(text(R.string.sequence_step_picker_loading)).assertExists()
        compose.runOnIdle { pending.completeExceptionally(IllegalStateException("Read failed")) }
        compose.waitUntil(5000) { controller.state.value.activityPickerFailed }
        compose.onNodeWithText(text(R.string.sequence_step_picker_failure)).assertExists()
        activate(dialog(R.string.sequence_editor_retry))
        compose.onNodeWithText(text(R.string.sequence_step_picker_empty)).assertExists()
        compose.onNode(isFocused() and hasAnyAncestor(isDialog())).assertExists()
        activate(dialog(R.string.sequence_editor_cancel))
        assertTrue(
            controller.state.value
                .readyDraft()!!
                .nodes
                .isEmpty(),
        )
        assertEquals(2, reads)
    }

    @Test
    fun nativeLocalTrackingSettingsOverridesAndRepeatExposeSelectedCheckedAndRawErrors() {
        val step = step("step")
        val repeat = SequenceRepeatBlockDraft(DraftIdentity.New("repeat"), 1, 2, emptyList())
        val controller =
            present(
                SequenceTemplateDraft(
                    "Sequence",
                    null,
                    nodes = listOf(SequenceNodeDraft.Step(step), SequenceNodeDraft.Repeat(repeat)),
                ),
            )

        fun effective() =
            com.alexandr5476.lifetracing.domain.EffectiveSequenceStepSettingsResolver.resolveLocalDraft(
                controller.state.value
                    .readyDraft()!!
                    .findStep(step.identity)!!,
                configuration(controller, step),
                controller.state.value
                    .readyDraft()!!
                    .settings,
                true,
            )
        open(step)
        input(R.string.sequence_editor_name, context(step)).performTextReplacement("Edited")
        input(R.string.sequence_editor_short_comment, context(step)).performTextReplacement("Comment")
        activate(trackingOption(R.string.activity_editor_timer))
        trackingOption(R.string.activity_editor_timer).assertIsSelected()
        for (raw in listOf("bad", "", "0")) {
            val currentTimer = input(R.string.activity_editor_timer_seconds, context(step))
            currentTimer.performTextReplacement(raw)
            currentTimer.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
            compose.onNodeWithTag("step-editor-done").assertIsNotEnabled()
        }
        input(R.string.activity_editor_timer_seconds, context(step)).performTextReplacement("45")
        assertEquals(Duration.ofSeconds(45), configuration(controller, step).timerTarget)
        val localZero =
            compose.onLazyNode(
                hasText(text(R.string.sequence_editor_timer_zero_overtime)) and
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, context(step)),
            )
        activate(localZero)
        localZero.assertIsSelected()
        assertEquals(TimerZeroBehavior.OVERTIME, effective().timerZeroBehavior)
        val sound = compose.onLazyNode(hasText(text(R.string.sequence_editor_local_timer_sound)) and hasClickAction())
        val initialSound = effective().timerEndSound
        activate(sound)
        assertEquals(!initialSound, effective().timerEndSound)
        val staleTimer =
            input(
                R.string.activity_editor_timer_seconds,
                context(step),
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        activate(trackingOption(R.string.activity_editor_stopwatch))
        compose.runOnIdle {
            staleTimer(AnnotatedString("bad"))
        }
        assertNull(
            controller.state.value
                .readyDraft()!!
                .findStep(step.identity)!!
                .overrides.timerZeroBehavior,
        )
        assertFalse(controller.state.value.hasInvalidInput(controller.state.value.readyDraft()!!))

        compose.onNodeWithText(text(R.string.sequence_editor_local_timer_sound)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.sequence_editor_local_timer_vibration)).assertDoesNotExist()
        activate(trackingOption(R.string.activity_editor_none))
        trackingOption(R.string.activity_editor_none).assertIsSelected()
        val flags: List<Pair<Int, (ActivityTemplateSettings) -> Boolean>> =
            listOf(
                R.string.sequence_editor_local_show_seconds to { it.showSeconds },
                R.string.sequence_editor_local_confirm_finish to { it.confirmManualFinish },
            )
        for ((label, value) in flags) {
            val expected = !value(configuration(controller, step).settings)
            val target = control(label, context(step))
            activate(target)
            if (expected) target.assertIsOn() else target.assertIsOff()
            assertEquals(expected, value(configuration(controller, step).settings))
            // Touching the visible label should operate the very same contextual checkbox.
            compose
                .onNode(hasText(text(label)) and hasAnyAncestor(isDialog()), useUnmergedTree = true)
                .performScrollTo()
                .performTouchInput { click() }
            compose.runOnIdle { assertEquals(!expected, value(configuration(controller, step).settings)) }
        }
        input(R.string.sequence_editor_local_start_countdown, context(step)).performTextReplacement("3")
        assertEquals(Duration.ofSeconds(3), effective().startCountdown)
        val initialAwake = effective().keepScreenAwake
        activate(control(R.string.sequence_editor_local_keep_awake, context(step)))
        assertEquals(!initialAwake, effective().keepScreenAwake)
        compose.onNodeWithText(text(R.string.sequence_editor_override_countdown)).assertDoesNotExist()
        activate(compose.onNodeWithTag("step-editor-done"))
        val repeatContext = text(R.string.sequence_manipulation_repeat, 2, 2)
        val count = input(R.string.sequence_editor_repeat_count, repeatContext)
        count.performTextReplacement("bad")
        count.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        assertEquals(
            2,
            (
                controller.state.value
                    .readyDraft()!!
                    .nodes
                    .last() as SequenceNodeDraft.Repeat
            ).value.repeatCount,
        )
        count.performTextReplacement("3")
        assertEquals(
            3,
            (
                controller.state.value
                    .readyDraft()!!
                    .nodes
                    .last() as SequenceNodeDraft.Repeat
            ).value.repeatCount,
        )
        val obsoleteCount =
            input(R.string.sequence_editor_repeat_count, text(R.string.sequence_manipulation_repeat, 3, 2))
                .fetchSemanticsNode()
                .config[SemanticsActions.SetText]
                .action!!
        compose.runOnIdle {
            controller.updateDraft {
                it.copy(
                    nodes =
                        listOf(
                            it.nodes.first(),
                            SequenceNodeDraft.Repeat(repeat.copy(identity = DraftIdentity.New("replacement"))),
                        ),
                )
            }
            val current = controller.state.value
            obsoleteCount(AnnotatedString("99"))
            assertEquals(current, controller.state.value)
        }
    }

    @Test
    fun linkedTimerSupportsExplicitAndInheritedOverrides() {
        val source = TemplateChoice(ActivityTemplateId("timed"), "Same", TimeTrackingMode.TIMER)
        val controller = present(SequenceTemplateDraft("Sequence", null), { listOf(source) })
        activate(native(R.string.sequence_editor_add_step))
        chooseExisting()
        activate(compose.onNodeWithText(source.name))
        val linked =
            (
                controller.state.value
                    .readyDraft()!!
                    .nodes
                    .single() as SequenceNodeDraft.Step
            ).value
        open(linked)
        val zeroContext =
            text(
                R.string.activity_editor_control_context,
                text(R.string.sequence_step_override_timer_behavior),
                context(linked),
            )
        val explicitZero =
            compose.onLazyNode(
                hasText(text(R.string.sequence_editor_timer_zero_finish)) and
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, zeroContext),
            )
        activate(explicitZero)
        explicitZero.assertIsSelected()
        val inheritedZero =
            compose.onLazyNode(
                hasText(text(R.string.sequence_editor_inherit)) and
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, zeroContext),
            )
        activate(inheritedZero)
        inheritedZero.assertIsSelected()
        assertNull(
            controller.state.value
                .readyDraft()!!
                .findStep(linked.identity)!!
                .overrides.timerZeroBehavior,
        )
        val overrideContext =
            text(
                R.string.activity_editor_control_context,
                text(R.string.sequence_editor_override_sound),
                context(linked),
            )
        val explicitFalse =
            compose.onLazyNode(
                hasText(text(R.string.sequence_editor_off)) and
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, overrideContext),
            )
        activate(explicitFalse)
        explicitFalse.assertIsSelected()
        input(R.string.sequence_editor_override_countdown, context(linked))
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")),
            ).performTextReplacement("0")
        assertEquals(
            false,
            controller.state.value
                .readyDraft()!!
                .findStep(linked.identity)!!
                .overrides.timerEndSound,
        )
        assertEquals(
            Duration.ZERO,
            controller.state.value
                .readyDraft()!!
                .findStep(linked.identity)!!
                .overrides.startCountdown,
        )
        for (intent in listOf(
            R.string.sequence_editor_on,
            R.string.sequence_editor_inherit,
            R.string.sequence_editor_off,
        )) {
            val target =
                compose.onLazyNode(
                    hasText(text(intent)) and
                        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, overrideContext),
                )
            activate(target)
            target.assertIsSelected()
            val expected =
                when (intent) {
                    R.string.sequence_editor_on -> true
                    R.string.sequence_editor_off -> false
                    else -> null
                }
            assertEquals(
                expected,
                controller.state.value
                    .readyDraft()!!
                    .findStep(linked.identity)!!
                    .overrides.timerEndSound,
            )
        }
        input(R.string.sequence_editor_override_countdown, context(linked)).performTextReplacement("5")
        assertEquals(
            Duration.ofSeconds(5),
            controller.state.value
                .readyDraft()!!
                .findStep(linked.identity)!!
                .overrides.startCountdown,
        )
        activate(control(R.string.sequence_editor_inherit, context(linked)))
        assertNull(
            controller.state.value
                .readyDraft()!!
                .findStep(linked.identity)!!
                .overrides.startCountdown,
        )
        input(R.string.sequence_editor_override_countdown, context(linked))
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")),
            ).performTextReplacement("0")
        assertEquals(
            Duration.ZERO,
            controller.state.value
                .readyDraft()!!
                .findStep(linked.identity)!!
                .overrides.startCountdown,
        )
        activate(control(R.string.sequence_editor_inherit, context(linked)))
        assertNull(
            controller.state.value
                .readyDraft()!!
                .findStep(linked.identity)!!
                .overrides.startCountdown,
        )
    }

    @Test
    fun nativeSnapshotFieldAndOptionCallbacksResolveIdentityAfterRemovalPrecisionTypeMovementAndCollapse() {
        val a = field("a", CustomFieldType.NUMBER)
        val b = field("b", CustomFieldType.NUMBER).copy(position = 1)
        val first = ActivitySnapshotCategoryOptionDraft(DraftIdentity.New("one"), null, 0, "Same")
        val second = first.copy(identity = DraftIdentity.New("two"), position = 1)
        val category =
            field(
                "category",
                CustomFieldType.CATEGORY,
            ).copy(position = 2, categoryOptions = listOf(first, second))
        val step = step("owner", listOf(a, b, category))
        val other = step("other").copy(position = 1)
        val controller =
            present(
                SequenceTemplateDraft(
                    "Sequence",
                    null,
                    nodes = listOf(SequenceNodeDraft.Step(step), SequenceNodeDraft.Step(other)),
                ),
            )
        open(step)
        val staleA =
            input(
                R.string.activity_editor_default,
                fieldContext(step, 0),
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        val bDefault =
            input(
                R.string.activity_editor_default,
                fieldContext(step, 1),
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        input(R.string.activity_editor_precision, fieldContext(step, 1)).performTextReplacement("2")
        compose.runOnIdle { bDefault(AnnotatedString("-1.25")) }
        assertEquals(-1250L, configuration(controller, step).fields[1].defaultNumberScaled)
        activate(control(R.string.activity_editor_remove, fieldContext(step, 0)))
        compose.runOnIdle { staleA(AnnotatedString("0")) }
        assertEquals(-1250L, configuration(controller, step).fields.first().defaultNumberScaled)
        val optionContext = text(R.string.activity_editor_option_context, fieldContext(step, 1), 1, "Same")
        val oldOption =
            input(
                R.string.activity_editor_option,
                optionContext,
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        activate(control(R.string.activity_editor_make_default, optionContext))
        assertEquals(first.identity, configuration(controller, step).fields.last().defaultCategoryOption)
        activate(control(R.string.activity_editor_clear_default, optionContext))
        assertNull(configuration(controller, step).fields.last().defaultCategoryOption)
        activate(control(R.string.activity_editor_make_default, optionContext))
        activate(control(R.string.activity_editor_remove, optionContext))
        compose.runOnIdle { oldOption(AnnotatedString("Wrong")) }
        val current = configuration(controller, step).fields.last()
        assertNull(current.defaultCategoryOption)
        assertEquals(listOf(second), current.categoryOptions.map { it.copy(position = 1) })
        val oldName =
            input(
                R.string.activity_editor_field_name,
                fieldContext(step, 0),
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        compose.runOnIdle {
            controller.updateDraft { draft ->
                val owner = draft.findStep(step.identity)!!
                draft.copy(
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(other.copy(position = 0)),
                            SequenceNodeDraft.Repeat(
                                SequenceRepeatBlockDraft(DraftIdentity.New("repeat"), 1, 2, listOf(owner)),
                            ),
                        ),
                )
            }
            oldName(AnnotatedString("Moved"))
        }
        assertEquals("Moved", configuration(controller, step).fields.first().nameAtCreation)
        assertEquals(
            other.copy(position = 0),
            controller.state.value
                .readyDraft()!!
                .findStep(other.identity),
        )
        val oldDefault =
            input(
                R.string.activity_editor_default,
                fieldContext(step, 0),
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        val textType =
            compose.onLazyNode(
                hasText(text(R.string.activity_editor_text)) and
                    hasContentDescription(
                        text(
                            R.string.activity_editor_change_type_context,
                            text(R.string.activity_editor_text),
                            fieldContext(step, 0),
                        ),
                    ),
            )
        activate(textType)
        compose.runOnIdle { oldDefault(AnnotatedString("17")) }
        assertNull(configuration(controller, step).fields.first().defaultNumberScaled)
        val retained =
            input(
                R.string.activity_editor_field_name,
                fieldContext(step, 0),
            ).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        activate(compose.onNodeWithTag("step-editor-done"))
        val before = controller.state.value
        compose.runOnIdle { retained(AnnotatedString("Collapsed")) }
        assertEquals(before, controller.state.value)
        open(step)
        compose.runOnIdle { retained(AnnotatedString("Reopened")) }
        assertEquals(before, controller.state.value)
    }

    @Test
    fun pendingTemplateDisclosureHasNativeGuidanceAndRetiredDisclosureCannotReopenOrCloseCurrentContent() {
        val source = choice("source")
        val controller = present(SequenceTemplateDraft("Sequence", null), { listOf(source) })
        activate(native(R.string.sequence_editor_add_step))
        chooseExisting()
        val target =
            text(
                R.string.sequence_step_picker_choice,
                1,
                source.name,
                text(R.string.activity_editor_stopwatch),
                text(R.string.sequence_step_top_destination),
            )
        activate(compose.onNode(hasContentDescription(target)))
        val pending =
            (
                controller.state.value
                    .readyDraft()!!
                    .nodes
                    .single() as SequenceNodeDraft.Step
            ).value
        val baseline = controller.state.value
        open(pending)
        compose.onLazyNode(hasText(text(R.string.sequence_editor_pending_source_configuration))).assertExists()
        compose
            .onNode(
                hasSetTextAction() and
                    hasContentDescription(
                        text(
                            R.string.activity_editor_control_context,
                            text(R.string.sequence_editor_name),
                            context(pending),
                        ),
                    ),
            ).assertDoesNotExist()
        val close = compose.onNodeWithTag("step-editor-done")
        val obsoleteClose = close.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        activate(close)
        compose.runOnIdle { obsoleteClose() }
        control(R.string.sequence_editor_edit_step, context(pending)).assertExists()
        assertEquals(baseline, controller.state.value)
        open(pending)
        compose.runOnIdle { obsoleteClose() }
        compose.onNodeWithTag("step-editor-done").assertExists()
        assertEquals(baseline, controller.state.value)
        assertEquals(
            StepActivityDraft.FromTemplate(source.activityId),
            controller.state.value
                .readyDraft()!!
                .findStep(pending.identity)!!
                .activity,
        )
    }

    @Test
    fun nativeSnapshotInputFocusSurvivesUnrelatedRemovalAndInsertion() {
        val first = field("first", CustomFieldType.TEXT)
        val second = field("second", CustomFieldType.TEXT).copy(position = 1)
        val step = step("owner", listOf(first, second))
        present(SequenceTemplateDraft("Sequence", null, nodes = listOf(SequenceNodeDraft.Step(step))))
        open(step)
        val remove =
            control(
                R.string.activity_editor_remove,
                fieldContext(step, 0),
            ).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        val add =
            compose
                .onLazyNode(
                    hasContentDescription(
                        text(
                            R.string.activity_editor_control_context,
                            text(R.string.activity_editor_add_field_context, text(R.string.activity_editor_text)),
                            context(step),
                        ),
                    ),
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        val focusedInput = input(R.string.activity_editor_default, fieldContext(step, 1))
        keyboard.enter(focusedInput)
        focusedInput.performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard.awaitFocus(focusedInput)
        val id = focusedInput.fetchSemanticsNode().id
        compose.runOnIdle { remove() }
        compose.waitForIdle()
        val survivor = input(R.string.activity_editor_default, fieldContext(step, 0))
        survivor.assertIsFocused()
        assertEquals(id, survivor.fetchSemanticsNode().id)
        compose.runOnIdle { add() }
        compose.waitForIdle()
        input(R.string.activity_editor_default, fieldContext(step, 0)).assertIsFocused()
        assertEquals(id, input(R.string.activity_editor_default, fieldContext(step, 0)).fetchSemanticsNode().id)
    }

    @Test
    fun stepConfigurationAndPickerReflowAtEnglishAndRussianCombinedScalingExtremes() {
        val step = step("scale", listOf(field("number", CustomFieldType.NUMBER)))
        val controller = create({ emptyList() })
        val locale = mutableStateOf(Locale.ENGLISH)
        val appearance = mutableStateOf(AppearancePreferences(interfaceScalePercent = 90, textScalePercent = 90))
        compose.setEditorContent {
            val configuration =
                Configuration(LocalConfiguration.current).apply {
                    setLocale(locale.value)
                    fontScale =
                        2f
                }
            val context = compose.activity.createConfigurationContext(configuration)
            resources = context
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides configuration,
                LocalDensity provides Density(density.density, 2f),
            ) {
                LifeTracingAppearance(appearance.value) { SequenceTemplateEditorRoute(controller) {} }
            }
        }
        ready(controller)
        compose.runOnIdle {
            controller.updateDraft {
                SequenceTemplateDraft("Sequence", null, nodes = listOf(SequenceNodeDraft.Step(step)))
            }
        }
        compose.enterSequenceForm(keyboard)
        open(step)
        for (language in listOf(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
            for (scale in listOf(90 to 90, 120 to 130)) {
                compose.runOnIdle {
                    locale.value = language
                    appearance.value =
                        AppearancePreferences(interfaceScalePercent = scale.first, textScalePercent = scale.second)
                }
                compose.waitForIdle()
                input(R.string.activity_editor_default, fieldContext(step, 0)).performTextReplacement("0")
                input(R.string.sequence_editor_local_start_countdown, context(step)).performTextReplacement("0")
                activate(compose.onNodeWithTag("step-editor-done"))
                activate(native(R.string.sequence_editor_add_step))
                chooseExisting()
                dialog(R.string.sequence_editor_cancel).assertExists()
                activate(dialog(R.string.sequence_editor_cancel))
                open(step)
                assertEquals(0L, configuration(controller, step).fields.single().defaultNumberScaled)
            }
        }
    }

    private fun create(
        catalog: suspend () -> List<TemplateChoice>,
        more: suspend (TemplateChoice) -> List<TemplateChoice> = {
            emptyList()
        },
    ) = createEditor { request -> CatalogPage(request.after?.let { more(it) } ?: catalog()) }

    private fun createEditor(read: ReadCatalog) =
        SequenceTemplateEditorController(
            scope,
            SequenceTemplateEditorTarget.New,
            { null },
            read,
            { _, _, _ ->
                error("No write")
            },
            { _, _, _, _ -> error("No write") },
            { Instant.EPOCH },
        ).also {
            editor =
                it
        }

    private fun present(
        draft: SequenceTemplateDraft,
        catalog: suspend () -> List<TemplateChoice> = {
            emptyList()
        },
        more: suspend (TemplateChoice) -> List<TemplateChoice> = {
            emptyList()
        },
    ): SequenceTemplateEditorController {
        val controller = create(catalog, more)
        showEditor(controller, draft)
        return controller
    }

    private fun showEditor(
        controller: SequenceTemplateEditorController,
        draft: SequenceTemplateDraft,
    ) {
        compose.setEditorContent {
            LifeTracingTheme {
                key(attachment.value) { SequenceTemplateEditorRoute(controller, isRouteVisible = visible.value) {} }
            }
        }
        ready(controller)
        compose.runOnIdle { controller.updateDraft { draft } }
        compose.enterSequenceForm(keyboard)
    }

    private fun ready(controller: SequenceTemplateEditorController) =
        compose.waitUntil(5000) {
            controller.state.value.load is SequenceTemplateEditorLoad.Ready
        }

    private fun text(
        id: Int,
        vararg args: Any,
    ) = (resources ?: compose.activity).getString(id, *args)

    private fun trackingOption(id: Int) =
        compose.onLazyNode(hasText(text(id)) and hasClickAction() and hasAnyAncestor(isDialog()))

    private fun native(id: Int) = compose.onLazyNode(hasText(text(id)) and hasClickAction())

    private fun chooseExisting() = activate(compose.onNodeWithTag("step-choose-template"))

    private fun dialog(id: Int) = compose.onNode(hasText(text(id)) and hasAnyAncestor(isDialog()))

    private fun control(
        id: Int,
        context: String,
    ) = compose.onLazyNode(hasContentDescription(text(R.string.activity_editor_control_context, text(id), context)))

    private fun input(
        id: Int,
        context: String,
    ) = compose.onLazyNode(
        hasSetTextAction() and hasContentDescription(text(R.string.activity_editor_control_context, text(id), context)),
    )

    private fun open(step: ActivityStepDraft) = activate(control(R.string.sequence_editor_edit_step, context(step)))

    private fun activate(node: SemanticsNodeInteraction) {
        keyboard.enter(node)
        node.performSemanticsAction(SemanticsActions.RequestFocus)
        keyboard.awaitFocus(node)
        keyboard.sendKey(node, KeyEvent.KEYCODE_ENTER)
        compose.waitForIdle()
    }

    private fun configuration(
        controller: SequenceTemplateEditorController,
        step: ActivityStepDraft,
    ) = controller.state.value
        .readyDraft()!!
        .findStep(step.identity)!!
        .configuration()!!

    private fun context(step: ActivityStepDraft): String {
        val draft = editor!!.state.value.readyDraft()!!
        val current = draft.findStep(step.identity)!!
        val name =
            current.configuration()?.name ?: (current.activity as? StepActivityDraft.FromTemplate)
                ?.let { pending ->
                    editor!!
                        .state.value.availableActivities
                        .firstOrNull { it.activityId == pending.templateId }
                        ?.name
                }.orEmpty()
        val parent =
            draft.nodes.filterIsInstance<SequenceNodeDraft.Repeat>().firstOrNull {
                it.value.children.any {
                    it.identity ==
                        step.identity
                }
            }
        return if (parent == null) {
            text(R.string.sequence_manipulation_top_step, name, current.position + 1)
        } else {
            text(
                R.string.sequence_manipulation_child,
                name,
                current.position + 1,
                text(
                    R.string.sequence_manipulation_repeat,
                    parent.value.repeatCount,
                    parent.position + 1,
                ),
            )
        }
    }

    private fun fieldContext(
        step: ActivityStepDraft,
        ordinal: Int,
    ): String {
        val field = configuration(editor!!, step).fields[ordinal]
        val type =
            when (field.type) {
                CustomFieldType.NUMBER -> R.string.activity_editor_number
                CustomFieldType.CATEGORY -> R.string.activity_editor_category
                CustomFieldType.TEXT -> R.string.activity_editor_text
            }
        return text(
            R.string.activity_editor_control_context,
            text(
                R.string.activity_editor_field_context,
                text(type),
                ordinal + 1,
                field.localNameOverride ?: field.nameAtCreation,
            ),
            context(step),
        )
    }

    private fun choice(id: String) = TemplateChoice(ActivityTemplateId(id), "Same")

    private fun field(
        id: String,
        type: CustomFieldType,
    ) = ActivitySnapshotFieldDraft(DraftIdentity.New(id), null, 0, "Same", type = type)

    private fun step(
        id: String,
        fields: List<ActivitySnapshotFieldDraft> = emptyList(),
    ) = ActivityStepDraft(
        DraftIdentity.New(id),
        0,
        StepActivityDraft.Local(
            ActivitySnapshotDraft("Same", null, TimeTrackingMode.STOPWATCH, null, fields = fields),
        ),
    )
}
