package com.alexandr5476.lifetracing.editor

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import org.junit.Assert.assertTrue
import org.junit.Assert.fail

private fun SemanticsNode.description(): String {
    val name =
        config.getOrNull(SemanticsProperties.TestTag)
            ?: config.getOrNull(SemanticsProperties.Text)?.joinToString()
            ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
    return "$name touch=$touchBoundsInRoot, visible=$boundsInRoot"
}

internal fun assertEditorTargetsSeparate(
    targets: List<SemanticsNode>,
    scale: Pair<Int, Int>,
) {
    val visible = targets.filter { it.touchBoundsInRoot.run { width > 0 && height > 0 } }
    visible.forEachIndexed { index, node ->
        visible.drop(index + 1).forEach { other ->
            if (node.touchBoundsInRoot.overlaps(other.touchBoundsInRoot)) {
                fail("Interactive targets overlap $scale: " + node.description() + " and " + other.description())
            }
        }
    }
}

/** Standalone ComponentActivity tests do not have MainActivity's NavigationColumn. */
internal fun ComposeContentTestRule.setEditorContent(content: @Composable () -> Unit) {
    setContent {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) { content() }
    }
}

/** A visible Compose node may still be behind Android's navigation bar or keyboard. */
internal fun ComposeTestRule.assertEditorActionInWindow(action: SemanticsNodeInteraction) {
    val node = action.fetchSemanticsNode()
    val root = (node.root as ViewRootForTest).view
    runOnIdle {
        val insets = requireNotNull(ViewCompat.getRootWindowInsets(root))
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        val bounds = node.boundsInWindow
        val window = root.rootView
        assertTrue(
            "Editor action $bounds must fit ${window.width} x ${window.height} excluding $bars",
            bounds.top >= bars.top &&
                bounds.bottom <= window.height - bars.bottom &&
                bounds.left >= bars.left &&
                bounds.right <= window.width - bars.right,
        )
    }
}

/** A keyboard visit lands on the name before a lazy lookup is allowed to scroll it off screen. */
internal fun ComposeTestRule.enterSequenceForm(keyboard: KeyboardInputFixture) {
    keyboard.enter()
    awaitSequenceFormLanding(keyboard)
}

internal fun ComposeTestRule.awaitSequenceFormLanding(keyboard: KeyboardInputFixture) {
    val name = onNodeWithTag("sequence-editor-name")
    keyboard.awaitFocus(name)
    tabPastEditorInputs(keyboard, name)
}

/**
 * Let focus leave Name and Comment before scrolling to a field or step.
 * An outstanding IME request can otherwise move a target between lookup and input.
 */
internal fun ComposeTestRule.tabPastEditorInputs(
    keyboard: KeyboardInputFixture,
    name: SemanticsNodeInteraction,
) {
    keyboard.sendKey(name, KeyEvent.KEYCODE_TAB)
    val comment = onNode(isFocused() and hasSetTextAction())
    keyboard.sendKey(comment, KeyEvent.KEYCODE_TAB)
    val control = onNode(isFocused() and hasClickAction() and !hasSetTextAction())
    keyboard.awaitFocus(control)
    keyboard.closeKeyboard(control)
}
