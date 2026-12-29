package com.alexandr5476.lifetracing

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance
import com.alexandr5476.lifetracing.ui.components.LifeTracingLinearProgressIndicator
import com.alexandr5476.lifetracing.ui.components.PrimaryTab
import com.alexandr5476.lifetracing.ui.components.PrimaryTabs
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.durationLabel
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.text.BreakIterator
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class LifeTracingAppearanceCompositionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun emptyCountdownTrackRemainsDistinguishableOnTheActiveCard() {
        var background = Color.Unspecified
        compose.setContent {
            LifeTracingTheme(systemIsDark = true) {
                background = MaterialTheme.colorScheme.primaryContainer
                RecordList(style = RecordStyle.ACTIVE) {
                    LifeTracingLinearProgressIndicator({ 0f }, Modifier.testTag("countdown"))
                }
            }
        }
        val pixels = compose.onNodeWithTag("countdown").captureToImage().toPixelMap()
        val track = (0 until pixels.width).map { x -> pixels[x, pixels.height / 2].toArgb() }
        val dominant =
            track
                .groupingBy { it }
                .eachCount()
                .maxBy { it.value }
                .key
        assertTrue(
            "The track vanished on the active background",
            ColorUtils.calculateContrast(dominant, background.toArgb()) > 1.2,
        )
    }

    @Test
    fun mirroringLayoutKeepsTheEarlierReadingBeforeTheLaterOne() {
        val first = Instant.parse("2026-09-15T07:00:00Z")
        val range =
            HistoricalRange(first, first.plusSeconds(7200), ZoneId.of("Europe/Moscow"), ZoneId.of("Asia/Yekaterinburg"))
        val text = range.clocks(Locale.forLanguageTag("ru"))
        lateinit var result: TextLayoutResult
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                LifeTracingTheme {
                    Text(text, style = MaterialTheme.typography.labelMedium, onTextLayout = { result = it })
                }
            }
        }
        compose.waitForIdle()
        assertEquals(ResolvedTextDirection.Ltr, result.getParagraphDirection(0))
        val opening = result.getBoundingBox(text.indexOf("10:00"))
        val closing = result.getBoundingBox(text.indexOf("14:00"))
        assertTrue("Time ran backwards in a mirrored layout: $opening, $closing", opening.left < closing.left)
    }

    @Test
    fun narrowRussianDestinationsHaveDistinctLabelsAndUsableTargets() {
        val resources = compose.activity.resources
        val config = Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag("ru")) }
        val localized = compose.activity.createConfigurationContext(config)
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalConfiguration provides config) {
                LifeTracingAppearance(AppearancePreferences(), systemIsDark = false) {
                    Box(Modifier.width(320.dp)) { PrimaryTabs(PrimaryTab.DAY, onSelect = {}) }
                }
            }
        }
        val labels =
            PrimaryTab.entries.drop(1).map {
                compose.onNodeWithText(localized.getString(it.label), useUnmergedTree = true).getUnclippedBoundsInRoot()
            }
        labels.zipWithNext().forEach { (left, right) ->
            assertTrue("Adjacent names must not read as one word", right.left - left.right >= 4.dp)
        }
    }

    @Test
    fun localizedDurationWrapsBetweenMeasuresWithoutStrandingTheUnit() {
        for (language in listOf("en", "ru")) {
            val locale = Locale.forLanguageTag(language)
            val config = Configuration(compose.activity.resources.configuration).apply { setLocale(locale) }
            val resources = compose.activity.createConfigurationContext(config).resources
            val label = resources.durationLabel(Duration.ofSeconds(425))
            val lines = BreakIterator.getLineInstance(locale).apply { setText(label) }
            val measures =
                buildList {
                    var start = lines.first()
                    while (start != BreakIterator.DONE) {
                        val end = lines.next()
                        if (end != BreakIterator.DONE) add(label.substring(start, end).trim())
                        start = end
                    }
                }
            assertEquals(
                listOf(
                    resources.getString(R.string.record_minutes, 7),
                    resources.getString(R.string.record_seconds, 5),
                ),
                measures,
            )
        }
    }

    @Test
    fun narrowNavigationKeepsReadableSelectedLabelAndAccessibleDestinations() {
        val current = mutableStateOf(PrimaryTab.DAY)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                Box(Modifier.width(280.dp)) {
                    PrimaryTabs(current.value, onSelect = { current.value = it })
                }
            }
        }
        PrimaryTab.entries.forEach {
            val target =
                compose
                    .onNodeWithTag(
                        "primary-tab-" + it.name.lowercase(Locale.ROOT),
                    ).getUnclippedBoundsInRoot()
            assertTrue(
                "Independent tab touch target",
                target.right - target.left >= 48.dp && target.bottom - target.top >= 48.dp,
            )
        }
        val settings = compose.activity.getString(PrimaryTab.SETTINGS.label)
        compose.onNodeWithText(settings, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription(settings).performClick()
        compose.onNodeWithContentDescription(settings).assertExists()
        compose.runOnIdle { assertEquals(PrimaryTab.SETTINGS, current.value) }
    }

    @Test
    fun darkBackgroundStaysBlackForEveryAccentAndTabsShareOneCompactRow() {
        val palette = mutableStateOf(com.alexandr5476.lifetracing.ui.theme.AccentPaletteId.DEFAULT)
        var background = androidx.compose.ui.graphics.Color.Transparent
        val pressed = mutableListOf<com.alexandr5476.lifetracing.ui.components.PrimaryTab>()
        compose.setContent {
            LifeTracingAppearance(AppearancePreferences(accentPaletteId = palette.value), systemIsDark = true) {
                background = androidx.compose.material3.MaterialTheme.colorScheme.background
                com.alexandr5476.lifetracing.ui.components.PrimaryTabs(
                    com.alexandr5476.lifetracing.ui.components.PrimaryTab.DAY,
                    onSelect = pressed::add,
                )
            }
        }
        for (id in com.alexandr5476.lifetracing.ui.theme.AccentPaletteId.entries) {
            compose.runOnIdle { palette.value = id }
            compose.runOnIdle { assertEquals(androidx.compose.ui.graphics.Color.Black, background) }
        }
        val bar = compose.onNodeWithTag("daily-shell-actions")
        bar.assertHeightIsEqualTo(48.dp)
        val label = compose.activity.getString(R.string.daily_library)
        compose.onNodeWithText(label).performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(com.alexandr5476.lifetracing.ui.components.PrimaryTab.LIBRARY),
                pressed,
            )
        }
    }

    @Test
    fun inherited_system_components_survive_recomposition_and_preference_changes() {
        val parent = mutableStateOf(Density(density = 2.75f, fontScale = 1.4f))
        val appearance = mutableStateOf(AppearancePreferences(interfaceScalePercent = 115, textScalePercent = 130))
        val systemIsDark = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides parent.value) {
                LifeTracingAppearance(appearance.value, systemIsDark = systemIsDark.value) {
                    Box(Modifier.testTag("density-probe")) { Text("Scale") }
                }
            }
        }
        assertDensity(2.75f * 1.15f, 1.4f * 1.3f)
        repeat(3) {
            compose.runOnIdle { systemIsDark.value = !systemIsDark.value }
            assertDensity(2.75f * 1.15f, 1.4f * 1.3f)
        }
        compose.runOnIdle { appearance.value = AppearancePreferences() }
        assertDensity(2.75f, 1.4f)
        compose.runOnIdle { parent.value = Density(density = 3.25f, fontScale = 1.65f) }
        assertDensity(3.25f, 1.65f)
        compose.runOnIdle {
            appearance.value = AppearancePreferences(interfaceScalePercent = 90, textScalePercent = 125)
        }
        assertDensity(3.25f * 0.9f, 1.65f * 1.25f)
    }

    private fun assertDensity(
        density: Float,
        fontScale: Float,
    ) {
        val effective =
            compose
                .onNodeWithTag("density-probe")
                .fetchSemanticsNode()
                .layoutInfo
                .density
        assertEquals(density, effective.density, 0f)
        assertEquals(fontScale, effective.fontScale, 0f)
    }
}
