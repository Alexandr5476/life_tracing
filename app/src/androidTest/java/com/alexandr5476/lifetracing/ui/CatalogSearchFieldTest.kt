package com.alexandr5476.lifetracing.ui

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.alexandr5476.lifetracing.ui.components.CatalogSearchField
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class CatalogSearchFieldTest {
    @get:Rule
    val compose = createComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun quickHardwareEditsSurviveDelayedResultsAndResetWhenTheCatalogChanges() {
        var published by mutableStateOf("")
        var shown by mutableStateOf(true)
        val edits = mutableListOf<String>()
        compose.setContent {
            if (shown) CatalogSearchField(published, edits::add, Modifier.testTag("query"))
        }
        val field = compose.onNodeWithTag("query")
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        field.performKeyInput { pressKey(Key.R) }
        compose.waitForIdle()
        field.performKeyInput {
            pressKey(Key.E)
            pressKey(Key.A)
            pressKey(Key.D)
        }
        field.assertTextEquals("read")
        compose.runOnIdle {
            assertEquals("read", edits.last())
            published = "r"
        }
        field.assertTextEquals("read")
        compose.runOnIdle { published = "read" }
        field.assertTextEquals("read")
        val count = compose.runOnIdle { edits.size }
        compose.runOnIdle { published = "" }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(count, edits.size)
            shown = false
        }
        compose.waitForIdle()
        compose.runOnIdle {
            published = "new catalog"
            shown = true
        }
        field.assertTextEquals("new catalog")
        compose.runOnIdle { assertEquals(count, edits.size) }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun intermediateSearchResultKeepsTheKeyboardsComposingRange() {
        val connection = AtomicReference<InputConnection>()
        val edits = mutableListOf<String>()
        var resultQuery by mutableStateOf("")
        compose.setContent {
            InterceptPlatformTextInput(
                interceptor = { request, _ ->
                    connection.set(request.createInputConnection(EditorInfo()))
                    awaitCancellation()
                },
            ) {
                CatalogSearchField(resultQuery, edits::add, Modifier.testTag("query"))
            }
        }
        val field = compose.onNodeWithTag("query")
        field.performClick()
        compose.waitUntil(5_000) { connection.get() != null }
        compose.runOnIdle { connection.get().setComposingText("п", 1) }
        field.assertTextEquals("п")
        compose.runOnIdle { connection.get().setComposingText("по", 1) }
        field.assertTextEquals("по")
        compose.runOnIdle { resultQuery = "п" }
        field.assertTextEquals("по")
        compose.runOnIdle {
            connection.get().commitText("поиск", 1)
        }
        field.assertTextEquals("поиск")
        compose.runOnIdle { assertEquals("поиск", edits.last()) }
    }
}
