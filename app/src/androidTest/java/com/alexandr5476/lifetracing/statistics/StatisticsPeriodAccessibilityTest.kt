package com.alexandr5476.lifetracing.statistics

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance
import com.alexandr5476.lifetracing.ui.assertNamedIcon
import com.alexandr5476.lifetracing.ui.assertTextFullyVisible
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.setCalendarValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.util.Locale

class StatisticsPeriodAccessibilityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val keyboard = KeyboardInputFixture(compose)

    @Test
    fun overviewRejectsInvalidDraftsAndUsesTheAppliedPeriodAtIncreasedEnglishScaling() =
        verifyPeriods(detail = false, language = "en")

    @Test
    fun detailRejectsInvalidDraftsAndUsesTheAppliedPeriodAtIncreasedRussianScaling() =
        verifyPeriods(detail = true, language = "ru")

    private fun verifyPeriods(
        detail: Boolean,
        language: String,
    ) {
        val fixture = PeriodFixture(detail, language)
        try {
            fixture.setContent()
            keyboard.enter()
            fixture.verifyBoundedDrafts()
            fixture.verifyCustomAndAllTime()
        } finally {
            fixture.scope.cancel()
        }
    }

    private inner class PeriodFixture(
        val detail: Boolean,
        language: String,
    ) {
        private val first = StatisticsPeriod.Month(YearMonth.of(2024, 2))
        private val configuration =
            Configuration(compose.activity.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
                fontScale = 1.5f
            }
        private val context = compose.activity.createConfigurationContext(configuration)
        private val reads = mutableListOf<StatisticsPeriod>()
        private val prefix = if (detail) "statistics-detail" else "statistics"
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())

        fun setContent() {
            val overview = if (detail) null else StatisticsController(scope, first, ::read)
            val series =
                if (detail) {
                    StatisticsSeriesDetailController(
                        scope,
                        StatisticsSeriesId("series"),
                        first,
                    ) { _, period -> read(period) }
                } else {
                    null
                }
            compose.setContent {
                val systemDensity = Density(LocalDensity.current.density, configuration.fontScale)
                CompositionLocalProvider(
                    LocalContext provides context,
                    LocalConfiguration provides configuration,
                    LocalDensity provides systemDensity,
                ) {
                    LifeTracingAppearance(AppearancePreferences(interfaceScalePercent = 120, textScalePercent = 130)) {
                        if (series != null) {
                            StatisticsSeriesDetailRoute(series) {}
                        } else {
                            StatisticsRoute(requireNotNull(overview)) {}
                        }
                    }
                }
            }
        }

        fun verifyBoundedDrafts() {
            applyKind("day")
            val input = "$prefix-period-input"
            val before = reads.toList()
            periodNode(input).setCalendarValue("2023-02-29", accepted = false)
            assertEquals(before, reads)
            periodNode(input).setCalendarValue("2024-02-29")
            assertEquals(StatisticsPeriod.Day(LocalDate.of(2024, 2, 29)), reads.last())
            periodNode("$prefix-next").assertNamedIcon(context.getString(R.string.statistics_next))
            periodNode("$prefix-previous")
                .assertNamedIcon(context.getString(R.string.statistics_previous))
                .performSemanticsAction(SemanticsActions.RequestFocus)
            press(Key.Enter)
            assertEquals(StatisticsPeriod.Day(LocalDate.of(2024, 2, 28)), reads.last())
            applyKind("week")
            periodNode(input).setCalendarValue("2024-02-15")
            assertEquals(StatisticsPeriod.Week(LocalDate.of(2024, 2, 12)), reads.last())
            applyKind("month")
            periodNode(input).setCalendarValue("2024-04")
            assertEquals(StatisticsPeriod.Month(YearMonth.of(2024, 4)), reads.last())
            applyKind("year")
            periodNode(input).setCalendarValue("2028")
            assertEquals(StatisticsPeriod.Year(Year.of(2028)), reads.last())
        }

        fun verifyCustomAndAllTime() {
            val before = reads.toList()
            applyKind("custom")
            periodNode("$prefix-custom-start").setCalendarValue("2028-03-02")
            periodNode("$prefix-custom-end").setCalendarValue("2028-03-01")
            periodNode("$prefix-custom-apply").performClick()
            assertEquals(before, reads)
            val rangeError = compose.onNodeWithText(context.getString(R.string.statistics_invalid_range))
            rangeError.assertTextFullyVisible()
            periodNode("$prefix-custom-end").setCalendarValue("2028-03-03")
            rangeError.assertDoesNotExist()
            periodNode("$prefix-custom-apply").performClick()
            assertEquals(StatisticsPeriod.Custom(LocalDate.of(2028, 3, 2), LocalDate.of(2028, 3, 3)), reads.last())
            applyKind("all_time")
            assertEquals(StatisticsPeriod.AllTime, reads.last())
            compose.onNodeWithTag("$prefix-previous").assertDoesNotExist()
            compose.onNodeWithTag("$prefix-next").assertDoesNotExist()
        }

        private fun read(period: StatisticsPeriod): Nothing {
            reads += period
            error("Offline")
        }

        private fun applyKind(kind: String) {
            periodNode("$prefix-period-$kind").performClick()
        }

        @OptIn(ExperimentalTestApi::class)
        private fun press(key: Key) {
            compose.onRoot().performKeyInput { pressKey(key) }
        }

        private fun periodNode(tag: String) =
            run {
                scrollToOverview(StatisticsOverviewItem.PERIOD)
                compose.onNodeWithTag(tag).revealInViewport()
            }

        private fun scrollToOverview(key: StatisticsOverviewItem) {
            if (detail) {
                compose.onNodeWithTag("statistics-detail-list").performScrollToKey(DetailAnchor.valueOf(key.name))
            } else {
                compose.onNodeWithTag("statistics-list").performScrollToKey(key)
            }
        }
    }
}
