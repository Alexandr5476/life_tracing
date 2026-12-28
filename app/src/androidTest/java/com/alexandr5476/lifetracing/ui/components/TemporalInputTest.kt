package com.alexandr5476.lifetracing.ui.components

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.daily.DayCalendar
import com.alexandr5476.lifetracing.ui.assertTextFullyVisible
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

class TemporalInputTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun lastDayOfTheWeekFitsAndCanBeChosenInANarrowRussianCalendar() {
        var chosen: LocalDate? = null
        lateinit var done: String
        narrowRussianCalendar {
            done = stringResource(R.string.activity_editor_done)
            DayCalendar(LocalDate.of(2026, 9, 15), {}, { chosen = it })
        }
        val sunday = compose.onNodeWithText("20", useUnmergedTree = true)
        sunday.assertTextFullyVisible()
        sunday.performTouchInput { click() }
        compose.onNodeWithText(done).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(LocalDate.of(2026, 9, 20), chosen) }
    }

    @Test
    fun selectingADateInAnotherMonthAndCancellingLeavesTheDayUnchanged() {
        var dismissed = false
        var chosen: LocalDate? = null
        lateinit var next: String
        lateinit var cancel: String
        narrowRussianCalendar {
            next = stringResource(R.string.next_calendar_month)
            cancel = stringResource(R.string.launcher_cancel)
            DayCalendar(LocalDate.of(2026, 12, 25), { dismissed = true }, { chosen = it })
        }
        compose.onNodeWithContentDescription(next).performClick()
        compose.onNodeWithText("2027", substring = true).assertIsDisplayed()
        compose.onNodeWithText("1", useUnmergedTree = true).performScrollTo().performTouchInput { click() }
        compose.onNodeWithText(cancel).performClick()
        compose.runOnIdle {
            assertEquals(true, dismissed)
            assertEquals(null, chosen)
        }
    }

    private fun narrowRussianCalendar(content: @Composable () -> Unit) {
        compose.setContent {
            val configuration =
                Configuration(
                    LocalConfiguration.current,
                ).apply { setLocale(Locale.forLanguageTag("ru")) }
            val context = LocalContext.current
            val width = context.resources.displayMetrics.widthPixels
            CompositionLocalProvider(
                LocalContext provides context.createConfigurationContext(configuration),
                LocalConfiguration provides configuration,
                LocalDensity provides Density(width / 320f, 1.5f),
            ) {
                MaterialTheme {
                    content()
                }
            }
        }
    }

    @Test
    fun dateDialogKeepsSelectedLanguageAndCalendarSelection() {
        val date = LocalDate.of(2026, 5, 31)
        var chosen: LocalDate? = null
        lateinit var confirm: String
        inSecondLanguage {
            confirm = stringResource(R.string.activity_editor_done)
            DayCalendar(date, {}, { chosen = it })
        }
        compose.onNodeWithText(confirm).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(date, chosen) }
    }

    @Test
    fun momentWheelsAndMonthMenuKeepSelectedLanguage() {
        lateinit var confirm: String
        lateinit var hour: String
        lateinit var january: String
        lateinit var march: String
        var value = "2024-01-31T18:37:12.456"
        inSecondLanguage {
            val locale = LocalConfiguration.current.locales[0]
            confirm = stringResource(R.string.activity_editor_done)
            hour = stringResource(R.string.wheel_hour)
            january = Month.JANUARY.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            march = Month.MARCH.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            TemporalInput(value, { value = it }, Modifier.testTag("edit"), label = { Text("Date") })
        }
        compose.onNodeWithTag("edit").performClick()
        compose.onNodeWithText(hour).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("$january ▾").performScrollTo().performClick()
        compose.onNodeWithText(march).assertIsDisplayed().performClick()
        compose.onNodeWithText(confirm).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("2024-03-31T18:37:12", value) }
    }

    private fun inSecondLanguage(content: @Composable () -> Unit) {
        compose.setContent {
            val current = LocalConfiguration.current
            val alternate = if (current.locales[0].language == "ru") "en" else "ru"
            val configuration =
                remember(current) {
                    Configuration(current).apply { setLocale(Locale.forLanguageTag(alternate)) }
                }
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalContext provides LocalContext.current.createConfigurationContext(configuration),
                LocalDensity provides Density(LocalDensity.current.density, 1.5f),
            ) { MaterialTheme { content() } }
        }
    }

    @Test
    fun confirmingUnchangedRetainsPrecisionAndChangingMonthClampsLeapDay() {
        var recorded = "2024-01-31T18:37:12.456"
        var changes = 0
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
                    changes++
                    current = it
                    recorded = it
                }, Modifier.testTag("moment"), label = { Text("Date") })
            }
        }
        compose.onNodeWithTag("moment").performClick()
        compose.onNodeWithText(done).performClick()
        compose.runOnIdle {
            assertEquals("2024-01-31T18:37:12.456", recorded)
            assertEquals(0, changes)
        }
        compose.onNodeWithTag("moment").performClick()
        compose.onNodeWithText("$january ▾").performClick()
        compose.onNodeWithText(february).performClick()
        compose.onNodeWithText(done).performClick()
        compose.runOnIdle {
            assertEquals("2024-02-29T18:37:12", recorded)
            assertEquals(1, changes)
        }
    }
}
