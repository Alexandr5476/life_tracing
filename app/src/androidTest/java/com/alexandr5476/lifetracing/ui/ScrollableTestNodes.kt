package com.alexandr5476.lifetracing.ui

import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Scroll when the control belongs to a scroll container. Fixed toolbars must already be visible. */
internal fun SemanticsNodeInteraction.revealInViewport(): SemanticsNodeInteraction {
    val node = fetchSemanticsNode()
    val scrollParents =
        generateSequence(node.parent) { it.parent }
            .mapIndexedNotNull { index, parent ->
                (index + 1).takeIf { SemanticsActions.ScrollBy in parent.config }
            }.toList()
    if (scrollParents.isEmpty()) return assertIsDisplayed()
    // A horizontal list can itself be outside a vertical viewport. Reveal the containing
    // lists from outside in before Compose scrolls the innermost list to the actual control.
    for (depth in scrollParents.dropLast(1).asReversed()) {
        var container = this
        repeat(depth) { container = container.onParent() }
        container.performScrollTo()
    }
    return performScrollTo()
}

/** Child-level performScrollTo cannot discover an item that a lazy list has not composed. */
internal fun ComposeTestRule.onLazyNode(
    matcher: SemanticsMatcher,
    useUnmergedTree: Boolean = false,
): SemanticsNodeInteraction {
    val present = onAllNodes(matcher, useUnmergedTree).fetchSemanticsNodes()
    if (present.isNotEmpty()) {
        try {
            onNode(matcher, useUnmergedTree).revealInViewport()
            return onNode(matcher, useUnmergedTree)
        } catch (failure: AssertionError) {
            // A lazy row can be disposed while performScrollTo moves the viewport.
            // Rediscover just that row, before any click or other action is dispatched.
            val sameRow =
                onAllNodes(matcher, useUnmergedTree).fetchSemanticsNodes().any { node ->
                    present.any { it.id == node.id }
                }
            if (sameRow) throw failure
        }
    }
    val list = onNode(hasScrollToIndexAction())
    try {
        list.performScrollToNode(matcher)
        onNode(matcher, useUnmergedTree).revealInViewport()
        return onNode(matcher, useUnmergedTree)
    } catch (failure: AssertionError) {
        // Retain evidence before ActivityScenario teardown removes the failed viewport.
        // Never retry scrolling or invoke an action while collecting this report.
        val window =
            runCatching {
                val view = (list.fetchSemanticsNode().root as ViewRootForTest).view
                runOnIdle {
                    "attached=${view.isAttachedToWindow}, windowFocused=${view.hasWindowFocus()}, " +
                        "touchMode=${view.isInTouchMode}, " +
                        "imeVisible=${ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime())}"
                }
            }.getOrElse { "Window capture failed: $it" }
        val tree =
            runCatching {
                onAllNodes(isRoot(), useUnmergedTree).printToString(maxDepth = Int.MAX_VALUE)
            }.getOrElse { "Semantics capture failed: $it" }
        val report = nativeFailureReport("Lazy target: ${matcher.description}\n$window\n$tree")
        throw AssertionError("Lazy target reveal failed. $report", failure)
    }
}

/** The calendar exposes management commands after disclosing an individual row. */
internal fun ComposeTestRule.planControl(tag: String): SemanticsNodeInteraction {
    val prefix = listOf("plan-cancel-", "plan-update-", "plan-reschedule-").firstOrNull { tag.startsWith(it) }
    if (prefix != null && onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()) {
        onNodeWithTag("plan-details-" + tag.removePrefix(prefix)).revealInViewport().performClick()
    }
    return onNodeWithTag(tag)
}

internal fun hasLongPressLabel(label: String) =
    SemanticsMatcher("Long press labelled '$label'") { node ->
        node.config.getOrNull(SemanticsActions.OnLongClick)?.label == label
    }

internal fun hasClickLabel(label: String) =
    SemanticsMatcher("Action labelled '$label'") { node ->
        node.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }
