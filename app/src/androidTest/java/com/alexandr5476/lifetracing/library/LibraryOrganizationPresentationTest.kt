@file:Suppress("LongMethod", "MagicNumber")

package com.alexandr5476.lifetracing.library

import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryContents
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.Tag
import com.alexandr5476.lifetracing.domain.TagId
import com.alexandr5476.lifetracing.ui.hasLongPressLabel
import com.alexandr5476.lifetracing.ui.nativeFailureReport
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class LibraryOrganizationPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val keyboard =
        com.alexandr5476.lifetracing.ui
            .KeyboardInputFixture(compose)

    @Test
    fun keyboardEntryWakesSleepingDisplayAndRetainsNativeLandingWithoutCommands() {
        val actions = mutableListOf<LibraryAction>()
        var mode by mutableStateOf(InputMode.Touch)
        val modes =
            object : InputModeManager {
                override val inputMode: InputMode get() = mode

                override fun requestInputMode(inputMode: InputMode): Boolean {
                    mode = inputMode
                    return true
                }
            }
        compose.setContent {
            CompositionLocalProvider(LocalInputModeManager provides modes) {
                LifeTracingTheme { LibraryScreen(content(emptyList()), actions::add) {} }
            }
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val power = instrumentation.targetContext.getSystemService(PowerManager::class.java)
        val search = compose.onNodeWithTag("library-search")
        try {
            keyboard.enter(search)
            keyboard.awaitWindowFocus(search)
            compose.runOnIdle { mode = InputMode.Keyboard }
            keyboard.awaitFocus(search)
            val diagnostics =
                nativeFailureReport(
                    keyboard.windowDiagnostics((search.fetchSemanticsNode().root as ViewRootForTest).view),
                )
            assertTrue(
                diagnostics,
                diagnostics.lineSequence().any {
                    "mCurrentFocus=" in it && instrumentation.targetContext.packageName in it
                },
            )
            screenKey("KEYCODE_SLEEP")
            compose.waitUntil(5_000) { !power.isInteractive }
            keyboard.enter(search)
            keyboard.awaitFocus(search)
            assertTrue("Keyboard entry must establish an awake display", power.isInteractive)
            val root = (search.fetchSemanticsNode().root as ViewRootForTest).view.rootView
            assertTrue("The fixture must keep its keyboard window awake", compose.runOnIdle { root.keepScreenOn })
            assertTrue(actions.isEmpty())
        } finally {
            screenKey("KEYCODE_WAKEUP")
        }
    }

    private fun screenKey(key: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val descriptor = automation.executeShellCommand("input keyevent $key")
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
    }

    private fun SemanticsNodeInteraction.awaitKeyboardFocus() = apply { keyboard.awaitFocus(this) }

    @Test
    fun pinnedBoundariesExpansionAndCollapseRetainNativeFocusWithoutCommands() {
        val only = item("only", false, 0)
        val actions = mutableListOf<LibraryAction>()
        compose.setContent { LifeTracingTheme { LibraryScreen(state(listOf(only)), actions::add) {} } }
        keyboard.enter()
        val entry = compose.onNodeWithText(text(R.string.library_pinned))
        entry.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        entry.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.library_expanded)),
        )
        val context = context(only, R.string.library_pinned, 1)
        val row = compose.onNode(hasLongPressLabel(text(R.string.library_organize_template, context)))
        row.assertExists()
        compose.onNodeWithContentDescription(text(R.string.library_pinned_move_up, context)).assertDoesNotExist()
        compose.onNodeWithContentDescription(text(R.string.library_pinned_move_down, context)).assertDoesNotExist()
        entry.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
        entry.awaitKeyboardFocus()
        entry.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.library_collapsed)),
        )
        row.assertDoesNotExist()
        compose.onNodeWithText(text(R.string.library_empty)).assertDoesNotExist()
        entry.performSemanticsAction(SemanticsActions.OnClick)
        entry.awaitKeyboardFocus()
        row.assertExists()
        assertTrue(actions.isEmpty())
    }

    @Test
    fun duplicateTemplateFolderAndTagControlsDispatchOnlyTypedTargetsAndExposeSelection() {
        val first = item("first", false, null)
        val second = item("second", false, null)
        val third = item("third", true, null)
        val folderA = folder("a", "Same folder")
        val folderB = folder("b", "Same folder")
        val tagA = Tag(TagId("a"), "Same tag", Instant.EPOCH, Instant.EPOCH)
        val tagB = Tag(TagId("b"), "Same tag", Instant.EPOCH, Instant.EPOCH)
        var state by mutableStateOf(content(listOf(first, second, third), listOf(folderA, folderB), listOf(tagA, tagB)))
        val actions = mutableListOf<LibraryAction>()
        compose.setContent { LifeTracingTheme { LibraryScreen(state, actions::add) {} } }

        fun openMenu(context: String) {
            compose
                .onNode(hasLongPressLabel(text(R.string.library_organize_template, context)))
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.OnLongClick)
        }
        for ((index, item) in listOf(first, second, third).withIndex()) {
            val context = context(item, R.string.library_all, index + 1)
            compose
                .onNode(
                    hasLongPressLabel(text(R.string.library_organize_template, context)),
                ).revealInViewport()
                .performSemanticsAction(SemanticsActions.OnLongClick)
            val pin = compose.onNodeWithContentDescription(text(R.string.library_pin_target, context))
            pin.revealInViewport().assertIsNotSelected().performClick()
            assertEquals(LibraryAction.SetPinned(item.id, true), actions.last())
            openMenu(context)
            val move =
                text(
                    R.string.library_move_target_folder,
                    context,
                    text(R.string.library_folder_context, folderB.name, 2),
                )
            compose.onNodeWithContentDescription(move).revealInViewport().performClick()
            assertEquals(LibraryAction.MoveTemplate(item.id, folderB.id), actions.last())
            openMenu(context)
            val assign =
                text(R.string.library_assign_target_tag, context, text(R.string.library_tag_context, tagB.name, 2))
            compose
                .onNodeWithContentDescription(assign)
                .revealInViewport()
                .assertIsNotSelected()
                .performClick()
            assertEquals(LibraryAction.AssignTag(item.id, tagB.id), actions.last())
            openMenu(context)
            compose.onNodeWithContentDescription(text(R.string.library_move_target_root, context)).assertDoesNotExist()
            compose.onNodeWithText(text(R.string.library_close_menu)).performClick()
        }
        state =
            content(
                listOf(first.copy(pinnedRank = 0, tagIds = setOf(tagB.id), folderId = folderB.id), second, third),
                listOf(folderA, folderB),
                listOf(tagA, tagB),
            )
        val context = context(first, R.string.library_pinned, 1)
        openMenu(context)
        val unpin = compose.onNodeWithContentDescription(text(R.string.library_unpin_target, context))
        unpin.revealInViewport().assertIsSelected().performClick()
        assertEquals(LibraryAction.SetPinned(first.id, false), actions.last())
        openMenu(context)
        compose
            .onNodeWithContentDescription(
                text(
                    R.string.library_unassign_target_tag,
                    context,
                    text(R.string.library_tag_context, tagB.name, 2),
                ),
            ).revealInViewport()
            .assertIsSelected()
            .performClick()
        assertEquals(LibraryAction.UnassignTag(first.id, tagB.id), actions.last())
        openMenu(context)
        compose
            .onNodeWithContentDescription(
                text(R.string.library_move_target_root, context),
            ).revealInViewport()
            .performClick()
        assertEquals(LibraryAction.MoveTemplate(first.id, null), actions.last())
        assertEquals(12, actions.size)
    }

    @Test
    fun folderMoveExcludesSourceAndDescendantsAndKeepsDuplicateDestinationsDistinct() {
        val source = folder("source", "Same")
        val child = folder("child", "Child", source.id)
        val first = folder("a", "Same")
        val second = folder("b", "Same")
        val actions = mutableListOf<LibraryAction>()
        compose.setContent {
            LifeTracingTheme {
                LibraryScreen(
                    content(
                        emptyList(),
                        listOf(source, first, second),
                        folders = listOf(source, child, first, second),
                    ),
                    actions::add,
                ) {}
            }
        }
        val folderRow = compose.onNode(hasLongPressLabel(text(R.string.library_organize_folder, source.name, 1)))
        folderRow.revealInViewport().performSemanticsAction(SemanticsActions.OnLongClick)
        val target = text(R.string.library_folder_context, source.name, 1)
        for ((index, forbidden) in listOf(source, child).withIndex()) {
            compose
                .onNodeWithContentDescription(
                    text(
                        R.string.library_move_target_folder,
                        target,
                        text(R.string.library_folder_context, forbidden.name, index + 1),
                    ),
                ).assertDoesNotExist()
        }
        compose
            .onNodeWithContentDescription(
                text(
                    R.string.library_move_target_folder,
                    target,
                    text(R.string.library_folder_context, second.name, 4),
                ),
            ).revealInViewport()
            .performClick()
        assertEquals(listOf(LibraryAction.MoveFolder(source.id, second.id)), actions)
        folderRow.revealInViewport().performSemanticsAction(SemanticsActions.OnLongClick)
        compose
            .onNodeWithContentDescription(
                text(R.string.library_move_target_root, target),
            ).revealInViewport()
            .performClick()
        assertEquals(LibraryAction.MoveFolder(source.id, null), actions.last())
    }

    @Test
    fun dialogsKeepDraftsValidateRestoreInvokerAndNeverMutateOnCancelOrDismiss() {
        val actions = mutableListOf<LibraryAction>()
        var state by mutableStateOf(content(emptyList()))
        var visible by mutableStateOf(true)
        compose.setContent {
            LifeTracingTheme {
                Box {
                    LibraryScreen(
                        state,
                        actions::add,
                        isRouteVisible = visible,
                        currentRouteVisible = { visible },
                    ) {}
                    if (!visible) TextButton(onClick = {}) { Text("Foreground") }
                }
            }
        }
        keyboard.enter()
        val context = text(R.string.library_create_folder_here, text(R.string.library_root))
        val entry = compose.onNodeWithContentDescription(text(R.string.library_create))

        fun chooseFolder() {
            compose.onNodeWithContentDescription(context).performSemanticsAction(SemanticsActions.OnClick)
        }
        entry.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        entry.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
        chooseFolder()
        compose.onNodeWithText(context).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val input = dialogInput(context)
        input.awaitKeyboardFocus()
        val dialogView = (input.fetchSemanticsNode().root as ViewRootForTest).view
        assertTrue(
            "The admitted dialog must be in native keyboard mode",
            compose.runOnIdle { !dialogView.isInTouchMode },
        )
        input.performTextInput("Draft")
        state = state.copy(mutationSuccessGeneration = 4)
        dialogInput(context).assertTextContains("Draft")
        assertTrue(actions.isEmpty())
        compose
            .onNodeWithContentDescription(text(R.string.library_cancel_context, context))
            .performSemanticsAction(SemanticsActions.OnClick)
        entry.awaitKeyboardFocus()
        assertTrue(actions.isEmpty())
        entry.performSemanticsAction(SemanticsActions.OnClick)
        chooseFolder()
        dialogInput(context).awaitKeyboardFocus().performTextInput("Hidden draft")
        val hiddenConfirm =
            compose
                .onNodeWithContentDescription(
                    text(R.string.library_confirm_context, text(R.string.library_create), context),
                ).fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.runOnIdle {
            visible = false
            hiddenConfirm()
        }
        dialogInput(context).assertDoesNotExist()
        compose
            .onNodeWithText("Foreground")
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .awaitKeyboardFocus()
        assertTrue(actions.isEmpty())
        compose.runOnIdle { visible = true }
        dialogInput(context).assertDoesNotExist()
        compose.runOnIdle { hiddenConfirm() }
        assertTrue(actions.isEmpty())
        entry.performSemanticsAction(SemanticsActions.OnClick)
        chooseFolder()
        val accept =
            compose.onNodeWithContentDescription(
                text(R.string.library_confirm_context, text(R.string.library_create), context),
            )
        accept.assertIsNotEnabled()
        dialogInput(context).awaitKeyboardFocus().performTextInput("  ")
        accept.assertIsNotEnabled()
        val cancel = compose.onNodeWithContentDescription(text(R.string.library_cancel_context, context))
        keyboard.dismissDialogWithBack(cancel)
        entry.awaitKeyboardFocus()
        assertTrue(actions.isEmpty())
        entry.performSemanticsAction(SemanticsActions.OnClick)
        chooseFolder()
        dialogInput(context).awaitKeyboardFocus().performTextInput("Created")
        accept.performSemanticsAction(SemanticsActions.RequestFocus).awaitKeyboardFocus()
        keyboard.sendKey(accept, android.view.KeyEvent.KEYCODE_ENTER)
        assertEquals(listOf(LibraryAction.CreateFolder("Created")), actions)
    }

    @Test
    fun longFolderNameKeepsRenameInputAndConfirmationReachable() {
        val source = folder("large", "Путешествия на велосипеде по горам и старым городам ".repeat(6).trim())
        val state = content(emptyList(), listOf(source))
        val actions = mutableListOf<LibraryAction>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                LifeTracingTheme { LibraryScreen(state, actions::add) {} }
            }
        }
        compose
            .onNode(hasLongPressLabel(text(R.string.library_organize_folder, source.name, 1)))
            .revealInViewport()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        val rename = text(R.string.library_rename_folder_target, text(R.string.library_folder_context, source.name, 1))
        compose.onNodeWithContentDescription(rename).revealInViewport().performSemanticsAction(SemanticsActions.OnClick)
        dialogInput(rename).performScrollTo().assertIsDisplayed().performTextReplacement("Поездки")
        compose
            .onNodeWithContentDescription(
                text(R.string.library_confirm_context, text(R.string.library_rename), rename),
            ).assertIsDisplayed()
            .performClick()
        assertEquals(listOf(LibraryAction.RenameFolder(source.id, "Поездки")), actions)
    }

    @Test
    fun renameAndCreateTagDialogsIdentifyExactDuplicateOwners() {
        val duplicate = folder("other", "Same")
        val folder = folder("rename", "Same")
        val template = item("target", true, null)
        val actions = mutableListOf<LibraryAction>()
        compose.setContent {
            LifeTracingTheme {
                LibraryScreen(
                    content(listOf(template), listOf(folder, duplicate)),
                    actions::add,
                ) {}
            }
        }
        compose
            .onNode(
                hasLongPressLabel(text(R.string.library_organize_folder, folder.name, 1)),
            ).revealInViewport()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        val rename = text(R.string.library_rename_folder_target, text(R.string.library_folder_context, folder.name, 1))
        compose.onNodeWithContentDescription(rename).revealInViewport().performClick()
        dialogInput(rename).performTextReplacement("Renamed")
        compose
            .onNodeWithContentDescription(
                text(R.string.library_confirm_context, text(R.string.library_rename), rename),
            ).performClick()
        assertEquals(listOf(LibraryAction.RenameFolder(folder.id, "Renamed")), actions)
        val context = context(template, R.string.library_all, 1)
        compose
            .onNode(
                hasLongPressLabel(text(R.string.library_organize_template, context)),
            ).revealInViewport()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        val create = text(R.string.library_create_tag_target, context)
        compose.onNodeWithContentDescription(create).revealInViewport().performClick()
        dialogInput(create).performTextInput("New tag")
        assertEquals(1, actions.size)
        compose
            .onNodeWithContentDescription(
                text(R.string.library_confirm_context, text(R.string.library_create), create),
            ).performClick()
        assertEquals(LibraryAction.CreateAndAssignTag(template.id, "New tag"), actions.last())
    }

    @Test
    fun disposedOrStaleCallbacksCannotSubmitAndFailureRecoveryDoesNotAnnounceFalseSuccess() {
        val item = item("target", false, null)
        var state by mutableStateOf(content(listOf(item)))
        val actions = mutableListOf<LibraryAction>()
        compose.setContent { LifeTracingTheme { LibraryScreen(state, actions::add) {} } }
        val context = context(item, R.string.library_all, 1)
        compose
            .onNode(
                hasLongPressLabel(text(R.string.library_organize_template, context)),
            ).revealInViewport()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        keyboard.enter(compose.onNodeWithContentDescription(text(R.string.library_pin_target, context)))
        val pin = compose.onNodeWithContentDescription(text(R.string.library_pin_target, context))
        pin.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus)
        pin.awaitKeyboardFocus()
        androidx.test.espresso.Espresso
            .pressBack()
        val organize = compose.onNode(hasLongPressLabel(text(R.string.library_organize_template, context)))
        organize.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).awaitKeyboardFocus()
        organize.performSemanticsAction(SemanticsActions.OnLongClick)
        pin.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).awaitKeyboardFocus()
        val retained = pin.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        state = state.copy(organization = LibraryLoad.Loading)
        compose.waitForIdle()
        pin.assertDoesNotExist()
        compose.onNodeWithTag("library-search").awaitKeyboardFocus()
        compose.runOnIdle { retained() }
        assertTrue(actions.isEmpty())
        state = content(listOf(item))
        organize.revealInViewport().performSemanticsAction(SemanticsActions.OnLongClick)
        pin.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).awaitKeyboardFocus()
        androidx.test.espresso.Espresso
            .pressBack()
        val search = compose.onNodeWithText(text(R.string.library_search_hint))
        search.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.library_search_inactive)),
        )
        search.revealInViewport().performSemanticsAction(SemanticsActions.RequestFocus).awaitKeyboardFocus()
        state = state.copy(organization = LibraryLoad.Loading)
        pin.assertDoesNotExist()
        search.awaitKeyboardFocus()
        assertTrue(actions.isEmpty())
        state = state.copy(organization = LibraryLoad.Failure("read"))
        compose.onNodeWithText(text(R.string.library_organization_failure)).revealInViewport().assertIsDisplayed()
        state = content(listOf(item))
        organize.revealInViewport().performSemanticsAction(SemanticsActions.OnLongClick)
        state = state.copy(isMutating = true)
        compose.onNodeWithContentDescription(text(R.string.library_pin_target, context)).assertIsNotEnabled()
        androidx.test.espresso.Espresso
            .pressBack()
        compose.onNodeWithText(text(R.string.library_organization_busy)).revealInViewport().assertIsDisplayed()
        state = state.copy(isMutating = false, mutationFailure = "writer rejected")
        compose.onNodeWithText(text(R.string.library_mutation_failure)).revealInViewport().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.library_organization_updated)).assertDoesNotExist()
        state = state.copy(mutationFailure = null, mutationSuccessGeneration = 1)
        compose.onNodeWithText(text(R.string.library_organization_updated)).revealInViewport().assertIsDisplayed()
        state = state.copy(query = "other", search = LibraryLoad.Content(emptyList()))
        compose.onNodeWithText(text(R.string.library_organization_updated)).assertDoesNotExist()
        assertTrue(actions.isEmpty())
    }

    @Test
    fun englishRussianOrganizationTargetsAndDialogsReflowAtCombinedScaleExtremes() {
        var language by mutableStateOf(java.util.Locale.US)
        var small by mutableStateOf(false)
        val target = item("target", false, 0)
        val actions = mutableListOf<LibraryAction>()
        compose.setContent {
            val configuration =
                android.content.res.Configuration(compose.activity.resources.configuration).apply {
                    setLocale(language)
                    fontScale = 2f
                }
            val context = compose.activity.createConfigurationContext(configuration)
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalContext provides context,
                androidx.compose.ui.platform.LocalConfiguration provides configuration,
                androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(
                        density.density,
                        2f,
                    ),
            ) {
                com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance(
                    com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences(
                        interfaceScalePercent = if (small) 90 else 120,
                        textScalePercent = if (small) 90 else 130,
                    ),
                ) {
                    LibraryScreen(state(listOf(target)), actions::add) {}
                }
            }
        }
        keyboard.enter()
        for (locale in listOf(java.util.Locale.US, java.util.Locale.forLanguageTag("ru"))) {
            for (minimum in listOf(false, true)) {
                compose.runOnIdle {
                    language = locale
                    small = minimum
                }

                fun label(
                    id: Int,
                    vararg args: Any,
                ): String {
                    val config = android.content.res.Configuration(compose.activity.resources.configuration)
                    config.setLocale(locale)
                    return compose.activity.createConfigurationContext(config).getString(id, *args)
                }
                val context =
                    label(
                        R.string.library_template_context,
                        label(R.string.library_activity),
                        target.name,
                        label(R.string.library_pinned),
                        1,
                    )
                val organize = compose.onNode(hasLongPressLabel(label(R.string.library_organize_template, context)))
                organize.revealInViewport().performSemanticsAction(SemanticsActions.OnLongClick)
                val create = label(R.string.library_create_tag_target, context)
                val entry = compose.onNodeWithContentDescription(create)
                entry.revealInViewport()
                val pin = compose.onNodeWithContentDescription(label(R.string.library_unpin_target, context))
                pin.revealInViewport().assertIsSelected()
                val minimumPixels = 48 * compose.activity.resources.displayMetrics.density
                for (node in listOf(pin, entry)) {
                    node.revealInViewport().assertIsDisplayed()
                    val bounds = node.fetchSemanticsNode().touchBoundsInRoot
                    assertTrue(bounds.height >= minimumPixels - 1)
                    assertTrue(bounds.width >= minimumPixels - 1)
                }
                assertTrue(
                    !pin.fetchSemanticsNode().touchBoundsInRoot.overlaps(entry.fetchSemanticsNode().touchBoundsInRoot),
                )
                entry.performSemanticsAction(SemanticsActions.RequestFocus)
                entry.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
                val input = compose.onNodeWithContentDescription(label(R.string.library_name_context, create))
                input.awaitKeyboardFocus().performTextInput("Readable / Читаемый")
                val cancel = compose.onNodeWithContentDescription(label(R.string.library_cancel_context, create))
                val confirm =
                    compose.onNodeWithContentDescription(
                        label(
                            R.string.library_confirm_context,
                            label(R.string.library_create),
                            create,
                        ),
                    )
                confirm.assertIsEnabled()
                assertTrue(
                    !cancel.fetchSemanticsNode().touchBoundsInRoot.overlaps(
                        confirm.fetchSemanticsNode().touchBoundsInRoot,
                    ),
                )
                cancel.performSemanticsAction(SemanticsActions.RequestFocus).awaitKeyboardFocus()
                keyboard.sendKey(cancel, android.view.KeyEvent.KEYCODE_ENTER)
                entry.awaitKeyboardFocus()
                organize.revealInViewport().performSemanticsAction(SemanticsActions.OnLongClick)
                assertTrue(actions.isEmpty())
            }
        }
    }

    @Test
    fun retainedMutationCallbackChecksLiveRouteOwnershipBeforeRecomposition() {
        val target = item("target", false, null)
        var visible by mutableStateOf(true)
        val actions = mutableListOf<LibraryAction>()
        compose.setContent {
            LifeTracingTheme {
                LibraryScreen(
                    content(listOf(target)),
                    actions::add,
                    isRouteVisible = visible,
                    currentRouteVisible = { visible },
                ) {}
            }
        }
        val context = context(target, R.string.library_all, 1)
        compose
            .onNode(
                hasLongPressLabel(text(R.string.library_organize_template, context)),
            ).revealInViewport()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        val callback =
            compose
                .onNodeWithContentDescription(text(R.string.library_pin_target, context))
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        val create = text(R.string.library_create_tag_target, context)
        val openDialog =
            compose
                .onNodeWithContentDescription(create)
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        compose.runOnIdle {
            visible = false
            callback()
            openDialog()
        }
        compose.onNodeWithContentDescription(text(R.string.library_name_context, create)).assertDoesNotExist()
        assertTrue(actions.isEmpty())
    }

    private fun context(
        item: LibraryTrackable,
        section: Int,
        position: Int,
    ) = text(
        R.string.library_template_context,
        text(if (item.id is LibraryTemplateId.Activity) R.string.library_activity else R.string.library_sequence),
        item.name,
        text(section),
        position,
    )

    private fun folder(
        id: String,
        name: String,
        parent: FolderId? = null,
    ) = Folder(FolderId(id), name, parent, Instant.EPOCH, Instant.EPOCH)

    private fun content(
        items: List<LibraryTrackable>,
        shownFolders: List<Folder> = emptyList(),
        tags: List<Tag> = emptyList(),
        folders: List<Folder> = shownFolders,
    ) = LibraryPresentationState(
        browse =
            LibraryLoad.Content(
                LibraryBrowse(
                    null,
                    emptyList(),
                    items.filter { it.pinnedRank != null },
                    LibraryContents(
                        shownFolders,
                        items.filter { it.id is LibraryTemplateId.Activity },
                        items.filter { it.id is LibraryTemplateId.Sequence },
                    ),
                ),
            ),
        organization = LibraryLoad.Content(LibraryOrganization(folders, tags)),
    )

    @Test
    fun filteredPinnedMovesSubmitTheCompleteTypedOrderAndRespectMutationAdmission() {
        val first = item("first", false, 0)
        val second = item("second", true, 1)
        val third = item("third", false, 2)
        val pinned = listOf(first, second, third)
        var state by mutableStateOf(state(pinned).copy(filter = LibraryKindFilter.ACTIVITIES))
        val actions = mutableListOf<LibraryAction>()
        compose.setContent { LifeTracingTheme { LibraryScreen(state, actions::add) {} } }
        val firstContext = context(first, R.string.library_pinned, 1)
        val lastContext = context(third, R.string.library_pinned, 2)

        fun open(context: String) {
            compose
                .onNode(hasLongPressLabel(text(R.string.library_organize_template, context)))
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.OnLongClick)
        }

        fun up(context: String) = compose.onNodeWithContentDescription(text(R.string.library_pinned_move_up, context))

        fun down(context: String) =
            compose.onNodeWithContentDescription(text(R.string.library_pinned_move_down, context))
        up(firstContext).assertDoesNotExist()
        open(firstContext)
        up(firstContext).assertIsNotEnabled()
        down(firstContext).assertIsEnabled()
        compose.onNodeWithText(text(R.string.library_close_menu)).performClick()
        assertTrue(actions.isEmpty())
        open(lastContext)
        down(lastContext).assertIsNotEnabled()
        up(lastContext).assertIsEnabled().revealInViewport().performClick()
        assertEquals(listOf(LibraryAction.ReorderPinned(listOf(third.id, second.id, first.id))), actions)
        open(lastContext)
        state = state.copy(isMutating = true)
        up(lastContext).assertIsNotEnabled()
        down(lastContext).assertIsNotEnabled()
    }

    private fun dialogInput(context: String) =
        compose.onNodeWithContentDescription(text(R.string.library_name_context, context))

    private fun text(
        id: Int,
        vararg args: Any,
    ) = compose.activity.getString(id, *args)

    private fun state(pinned: List<LibraryTrackable>) =
        LibraryPresentationState(
            browse =
                LibraryLoad.Content(
                    LibraryBrowse(null, emptyList(), pinned, LibraryContents(emptyList(), emptyList(), emptyList())),
                ),
            organization = LibraryLoad.Content(LibraryOrganization(emptyList(), emptyList())),
        )

    private fun item(
        id: String,
        sequence: Boolean,
        rank: Int?,
    ) = LibraryTrackable(
        if (sequence) {
            LibraryTemplateId.Sequence(
                SequenceTemplateId(id),
            )
        } else {
            LibraryTemplateId.Activity(ActivityTemplateId(id))
        },
        "Same",
        null,
        null,
        emptySet(),
        rank,
        null,
        null,
    )
}
