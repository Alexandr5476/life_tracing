package com.alexandr5476.lifetracing.editor

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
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

/** A keyboard visit lands on the name before a lazy lookup is allowed to scroll it off screen. */
internal fun ComposeTestRule.enterSequenceForm(keyboard: KeyboardInputFixture) {
    keyboard.enter()
    awaitSequenceFormLanding(keyboard)
}

internal fun ComposeTestRule.awaitSequenceFormLanding(keyboard: KeyboardInputFixture) {
    val name = onNodeWithTag("sequence-editor-name")
    keyboard.awaitFocus(name)
    // A text field may still be requesting the IME when native insets report it hidden.
    // Traverse the two editable fields before scrolling to a step. Otherwise the focused
    // text field can scroll back into view and dispose that lazy row during admission.
    keyboard.sendKey(name, KeyEvent.KEYCODE_TAB)
    val comment = onNode(isFocused() and hasSetTextAction())
    keyboard.sendKey(comment, KeyEvent.KEYCODE_TAB)
    val control = onNode(isFocused() and hasClickAction() and !hasSetTextAction())
    keyboard.awaitFocus(control)
    keyboard.closeKeyboard(control)
}
