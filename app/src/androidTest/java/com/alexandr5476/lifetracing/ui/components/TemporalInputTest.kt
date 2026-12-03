package com.alexandr5476.lifetracing.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.alexandr5476.lifetracing.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Month
import java.time.format.TextStyle

class TemporalInputTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun confirmingUnchangedRetainsPrecisionAndChangingMonthClampsLeapDay() {
        var recorded = "2024-01-31T18:37:12.456"
        lateinit var done: String
        lateinit var january: String
        lateinit var february: String
        compose.setContent {
            val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
            done = stringResource(R.string.activity_editor_done)
            january = Month.JANUARY.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            february = Month.FEBRUARY.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            var current by remember { mutableStateOf(recorded) }
            MaterialTheme {
                TemporalInput(current, {
                    current = it
                    recorded = it
                }, Modifier.testTag("moment"), label = { Text("Date") })
            }
        }
        compose.onNodeWithTag("moment").performClick()
        compose.onNodeWithText(done).performClick()
        compose.runOnIdle { assertEquals("2024-01-31T18:37:12.456", recorded) }
        compose.onNodeWithTag("moment").performClick()
        compose.onNodeWithText("$january ▾").performClick()
        compose.onNodeWithText(february).performClick()
        compose.onNodeWithText(done).performClick()
        compose.runOnIdle { assertEquals("2024-02-29T18:37:12", recorded) }
    }
}
