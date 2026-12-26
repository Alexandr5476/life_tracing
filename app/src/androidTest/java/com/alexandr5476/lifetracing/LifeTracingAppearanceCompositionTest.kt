package com.alexandr5476.lifetracing

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance
import com.alexandr5476.lifetracing.ui.components.PrimaryTab
import com.alexandr5476.lifetracing.ui.components.PrimaryTabs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LifeTracingAppearanceCompositionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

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
