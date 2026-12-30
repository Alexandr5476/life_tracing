package com.alexandr5476.lifetracing

import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.alexandr5476.lifetracing.runtime.inDisposableRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The framework accessibility focus belongs to a specific virtual node, even across screen changes. */
class MainActivityAccessibilityTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules = compose.inDisposableRuntime()

    @Test
    fun dayAndOtherDestinationsKeepTheActivatedAccessibilityTab() {
        var previous: AccessibilityNodeInfo? = null

        fun activate(
            tag: String,
            resource: Int,
        ) {
            val name = compose.activity.getString(resource)
            val target = compose.currentAccessibilityNodes().single { it.isClickable && name in it.readings() }
            assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            compose.onNodeWithTag("primary-tab-$tag").assertIsDisplayed().assertIsSelected()
            assertTrue("Lost accessibility target on the way to $name", target.refresh())
            assertTrue("Focused tab must still identify $name", name in target.readings())
            assertTrue("Selected tab must remain available to a screen reader", target.isSelected)
            previous?.let {
                assertTrue("Previous tab must still exist", it.refresh())
                assertTrue("Previous tab must be actionable again", !it.isSelected && it.isClickable)
            }
            previous = target
        }
        activate("plan", R.string.daily_plan)
        activate("library", R.string.daily_library)
        activate("day", R.string.daily_title)
        activate("statistics", R.string.daily_statistics)
    }

    @Test
    fun emptyCatalogSearchHasOneReadingAndAcceptsInput() {
        compose.onNodeWithTag("primary-tab-library").performClick()
        compose.onNodeWithTag("library-search").assertIsDisplayed()
        val label = compose.activity.getString(R.string.library_search_hint)
        val field = compose.currentAccessibilityNodes().single { it.isEditable && label in it.readings() }
        assertEquals(listOf(label), field.readings())
        assertTrue(field.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT })
    }
}

internal fun ComposeTestRule.currentAccessibilityNodes(): List<AccessibilityNodeInfo> {
    waitForIdle()
    val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    ui.waitForIdle(200, 5_000)
    if (Build.VERSION.SDK_INT >= 33) ui.clearCache()
    return requireNotNull(ui.rootInActiveWindow).visibleNodes()
}

private fun AccessibilityNodeInfo.visibleNodes(): List<AccessibilityNodeInfo> =
    buildList {
        // Before UiAutomation.clearCache, getChild can still return a formerly selected tab after
        // the window has settled. Refresh the same virtual node before reading its state or children.
        if (Build.VERSION.SDK_INT < 33) check(refresh()) { "Accessibility node no longer attached" }
        if (isVisibleToUser) add(this@visibleNodes)
        for (index in 0 until childCount) getChild(index)?.let { addAll(it.visibleNodes()) }
    }

private fun AccessibilityNodeInfo.readings() =
    visibleNodes()
        .flatMap {
            listOfNotNull(it.contentDescription?.toString(), it.text?.toString())
        }.filter { it.isNotBlank() }

/** In a single Text node the description takes precedence. Sibling labels can still be read twice. */
internal fun AccessibilityNodeInfo.controlLabels(): List<String> =
    visibleNodes().mapNotNull { (it.contentDescription ?: it.text)?.toString()?.takeIf(String::isNotBlank) }
