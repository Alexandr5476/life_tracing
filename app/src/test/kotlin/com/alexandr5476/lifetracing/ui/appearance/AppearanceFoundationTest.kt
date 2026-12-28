package com.alexandr5476.lifetracing.ui.appearance

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.alexandr5476.lifetracing.daily.timelineSecondaryColor
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.theme.AccentPaletteId
import com.alexandr5476.lifetracing.ui.theme.toAccentPalette
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppearanceFoundationTest {
    @Test
    fun darkLilacPrimaryIsVisiblyTinted() {
        val color =
            AccentPaletteId.LILAC
                .toAccentPalette()
                .dark.primary
        assertTrue(color.blue - color.green > 0.15f)
        assertTrue(color.luminance() < 0.55f)
    }

    @Test
    fun detailShowsOneSharedZoneAndMidnightRetainsBothDates() {
        val start = java.time.Instant.parse("2026-11-29T22:15:00Z")
        val utc = java.time.ZoneId.of("UTC")

        fun range(seconds: Long) = HistoricalRange(start, start.plusSeconds(seconds), utc).details(java.util.Locale.US)
        assertEquals(1, Regex("2026").findAll(range(900)).count())
        assertEquals(1, Regex("UTC").findAll(range(900)).count())
        assertEquals(1, Regex("UTC").findAll(range(7200)).count())
        assertEquals(2, Regex("2026").findAll(range(7200)).count())
    }

    @Test
    fun accentLabelsAndContainersStayReadableInBothThemes() {
        val ids = AccentPaletteId.entries
        assertEquals(ids.size, ids.map { it.toAccentPalette().light.primary }.distinct().size)
        for (id in ids) {
            assertEquals(id, AccentPaletteId.fromStorage(id.name))
            val palette = id.toAccentPalette()
            for (colors in listOf(palette.light, palette.dark)) {
                for ((a, b) in listOf(
                    colors.primary to colors.onPrimary,
                    colors.primaryContainer to colors.onPrimaryContainer,
                    colors.primaryContainer to
                        timelineSecondaryColor(
                            colors.onPrimaryContainer,
                            colors.primaryContainer,
                        ).compositeOver(colors.primaryContainer),
                )) {
                    val luminance = listOf(a.luminance(), b.luminance()).sorted()
                    assertTrue((luminance.last() + 0.05) / (luminance.first() + 0.05) >= 4.5, id.name)
                }
            }
        }
    }

    @Test
    fun system_theme_follows_system_and_explicit_modes_override_it() {
        assertFalse(resolveDarkTheme(ThemeMode.SYSTEM, systemIsDark = false))
        assertTrue(resolveDarkTheme(ThemeMode.SYSTEM, systemIsDark = true))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemIsDark = true))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemIsDark = false))
    }

    @Test
    fun persisted_appearance_values_round_trip_and_unknown_values_fall_back() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorage(null))
        assertEquals(AccentPaletteId.DEFAULT, AccentPaletteId.fromStorage(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStorage(ThemeMode.DARK.name))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorage("future-theme"))
        assertEquals(AccentPaletteId.SLATE, AccentPaletteId.fromStorage(AccentPaletteId.SLATE.name))
        assertEquals(AccentPaletteId.DEFAULT, AccentPaletteId.fromStorage("future-accent"))
    }

    @Test
    fun accent_presets_supply_distinct_semantic_primary_colors() {
        assertNotEquals(
            AccentPaletteId.DEFAULT
                .toAccentPalette()
                .light
                .primary,
            AccentPaletteId.SLATE
                .toAccentPalette()
                .light
                .primary,
        )
    }

    @Test
    fun default_light_accent_uses_the_design_surface_tint() {
        assertEquals(
            Color(0xFF1A648C),
            AccentPaletteId.DEFAULT
                .toAccentPalette()
                .light
                .surfaceTint,
        )
    }

    @Test
    fun app_language_maps_supported_tags_and_defaults_to_system() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromLanguageTag("en"))
        assertEquals(AppLanguage.RUSSIAN, AppLanguage.fromLanguageTag("ru"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageTag("future-language"))
    }
}
