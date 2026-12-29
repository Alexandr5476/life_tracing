package com.alexandr5476.lifetracing.ui.components

import android.content.res.Configuration
import android.graphics.Paint
import android.os.Build
import android.widget.NumberPicker
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.daily.DayCalendar
import com.alexandr5476.lifetracing.ui.assertTextFullyVisible
import com.alexandr5476.lifetracing.ui.renderedTextLayout
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import org.hamcrest.Matchers.allOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

class TemporalInputTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun dateInNarrowControlKeepsMonthReadableAndFullDateAccessible() {
        val locale = Locale.forLanguageTag("ru")
        val day = LocalDate.of(2026, 9, 15)
        val full = day.format(temporalFormatter(TemporalPart.DATE, false, locale))
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply { setLocale(locale) }
            CompositionLocalProvider(
                LocalConfiguration provides config,
                LocalContext provides LocalContext.current.createConfigurationContext(config),
                LocalDensity provides Density(LocalDensity.current.density, 2.6f),
            ) {
                LifeTracingTheme {
                    Box(Modifier.width(192.dp)) {
                        TemporalInput(day.toString(), {}, label = { Text("Дата") }, part = TemporalPart.DATE)
                    }
                }
            }
        }
        compose.onNode(hasText("Дата") and hasText(full) and hasClickAction()).assertIsDisplayed()
        val layout = compose.onNodeWithText(full, useUnmergedTree = true).renderedTextLayout()
        val visible = layout.layoutInput.text.text
        assertTrue(visible, visible.contains(day.dayOfMonth.toString()) && visible.contains(day.year.toString()))
        val month = visible.split(" ").single { word -> word.any(Char::isLetter) }
        val start = visible.indexOf(month)
        assertEquals(visible, layout.getLineForOffset(start), layout.getLineForOffset(start + month.lastIndex))
    }

    @Test
    fun largeClockLabelsNeverSplitOrDisplaceOneOfThePickers() {
        lateinit var labels: List<String>
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag("ru")) }
            val app = LocalContext.current
            val width = app.resources.displayMetrics.widthPixels
            CompositionLocalProvider(
                LocalContext provides app.createConfigurationContext(config),
                LocalConfiguration provides config,
                LocalDensity provides Density(width / 320f, 2f),
            ) {
                LifeTracingTheme {
                    labels =
                        listOf(
                            stringResource(R.string.wheel_hour),
                            stringResource(R.string.wheel_minute),
                            stringResource(R.string.wheel_second),
                        )
                    TemporalInput("18:37:12", {}, Modifier.testTag("time"), { Text("Time") }, part = TemporalPart.TIME)
                }
            }
        }
        compose.onNodeWithTag("time").performClick()
        val abbreviations = mutableListOf<Boolean>()
        val bounds =
            labels.map { label ->
                val header =
                    compose.onNode(
                        (hasText(label) or hasContentDescription(label)) and
                            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
                        useUnmergedTree = true,
                    )
                val result = header.assertTextFullyVisible()
                assertEquals(label, 1, result.lineCount)
                abbreviations += result.layoutInput.text.text != label
                header.fetchSemanticsNode().boundsInRoot
            }
        bounds.zipWithNext().forEach { (before, after) ->
            assertEquals("Selections must align", before.bottom, after.bottom, 1f)
            assertTrue("Labels must be separate", before.right < after.left)
        }
        assertEquals("Use one unit style across the clock", 1, abbreviations.distinct().size)
    }

    @Test
    fun nativeClockValuesFollowTheChosenTypeScaleAndFitTheirColumns() {
        val scale = mutableStateOf(1f)
        lateinit var label: String
        compose.setContent {
            val screen = LocalContext.current.resources.displayMetrics
            CompositionLocalProvider(LocalDensity provides Density(screen.widthPixels / 320f, scale.value)) {
                LifeTracingTheme {
                    label = stringResource(R.string.wheel_minute)
                    ClockWheels(LocalDateTime.parse("2025-10-26T23:58:59"), minutesOnly = false) {}
                }
            }
        }

        fun inspect(): Float {
            compose.waitForIdle()
            var size = 0f
            onView(allOf(isAssignableFrom(NumberPicker::class.java), withContentDescription(label))).check {
                view,
                error,
                ->
                if (error != null) throw error
                val picker = view as NumberPicker
                assertEquals(58, picker.value)
                assertTrue(picker.isShown && picker.height > 0 && picker.width > 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    size = picker.textSize
                    val paint = Paint().apply { textSize = size }
                    assertTrue("The full minute must fit", paint.measureText("58") < picker.width)
                    assertTrue("Adjacent rows cannot overlap", paint.fontSpacing * 3 <= picker.height)
                }
            }
            return size
        }
        val regular = inspect()
        compose.runOnIdle { scale.value = 2f }
        val larger = inspect()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            assertTrue("The native text did not grow from $regular pixels at 200%", larger > regular)
        }
    }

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
        compose
            .onNodeWithText("2027", substring = true)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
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
        lateinit var shortHour: String
        lateinit var dateUnits: List<String>
        lateinit var january: String
        lateinit var march: String
        var value = "2024-01-31T18:37:12.456"
        inSecondLanguage {
            val locale = LocalConfiguration.current.locales[0]
            confirm = stringResource(R.string.activity_editor_done)
            hour = stringResource(R.string.wheel_hour)
            shortHour = stringResource(R.string.wheel_short_hour)
            dateUnits =
                listOf(
                    stringResource(R.string.wheel_day),
                    stringResource(R.string.wheel_month),
                    stringResource(R.string.wheel_year),
                )
            january = Month.JANUARY.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            march = Month.MARCH.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            TemporalInput(value, { value = it }, Modifier.testTag("edit"), label = { Text("Date") })
        }
        compose.onNodeWithTag("edit").performClick()
        val headers =
            dateUnits.map { unit ->
                compose
                    .onNode(
                        hasContentDescription(unit) and
                            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
                        useUnmergedTree = true,
                    ).assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
            }
        headers.zipWithNext().forEach { (left, right) ->
            assertEquals("Date headings belong to one line", left.center.y, right.center.y, 1f)
        }
        val clock =
            compose.onNode(
                hasContentDescription(hour) and (hasText(hour) or hasText(shortHour)),
                useUnmergedTree = true,
            )
        clock.performScrollTo().assertTextFullyVisible()
        compose.onNode(hasClickAction() and hasStateDescription(january)).performScrollTo().performClick()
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
    fun restoringAnOpenPickerKeepsOnlyChangesForTheSameSourceMoment() {
        var source = "2025-01-16T18:37:12.456"
        val submitted = mutableListOf<String>()
        lateinit var done: String
        lateinit var january: String
        lateinit var february: String
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
            done = stringResource(R.string.activity_editor_done)
            january = Month.JANUARY.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            february = Month.FEBRUARY.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            MaterialTheme {
                TemporalInput(source, { submitted.add(it) }, Modifier.testTag("moment"), label = { Text("Date") })
            }
        }
        compose.onNodeWithTag("moment").performClick()
        compose.onNode(hasClickAction() and hasStateDescription(january)).performClick()
        compose.onNodeWithText(february).performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNode(hasClickAction() and hasStateDescription(february)).assertExists()
        compose.runOnIdle { source = "2025-03-17T18:37:13.789" }
        restoration.emulateSavedInstanceStateRestore()
        // A newly loaded source must never receive the older unsaved wheel value.
        if (compose.onAllNodesWithText(done).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText(done).performClick()
        }
        compose.runOnIdle { assertEquals(emptyList<String>(), submitted) }
        compose.onNodeWithTag("moment").performClick()
        compose.onNodeWithText(done).performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), submitted) }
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
        compose.onNode(hasClickAction() and hasStateDescription(january)).performClick()
        compose.onNodeWithText(february).performClick()
        compose.onNodeWithText(done).performClick()
        compose.runOnIdle {
            assertEquals("2024-02-29T18:37:12", recorded)
            assertEquals(1, changes)
        }
    }
}
