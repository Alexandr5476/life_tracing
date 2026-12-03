@file:Suppress("MagicNumber")

package com.alexandr5476.lifetracing.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class AccentPaletteId {
    DEFAULT,
    SLATE,
    SAGE,
    LILAC,
    ROSE,
    SAND,
    TEAL,
    CLAY,
    CORNFLOWER,
    ;

    companion object {
        fun fromStorage(value: String?): AccentPaletteId = entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

@Immutable
data class AccentPalette(
    val id: AccentPaletteId,
    val light: AccentColors,
    val dark: AccentColors,
)

@Immutable
data class AccentColors(
    val primary: Color,
    val surfaceTint: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val inversePrimary: Color,
    val primaryFixed: Color,
    val primaryFixedDim: Color,
    val onPrimaryFixed: Color,
    val onPrimaryFixedVariant: Color,
)

internal fun AccentPaletteId.toAccentPalette(): AccentPalette =
    when (this) {
        AccentPaletteId.DEFAULT -> defaultAccentPalette
        AccentPaletteId.SLATE -> slateAccentPalette
        AccentPaletteId.SAGE ->
            mutedPalette(
                Color(0xFF486353),
                Color(0xFF9DBFA7),
                Color(0xFFDFEBDD),
                Color(0xFF22392D),
                Color(0xFF314C3B),
            )
        AccentPaletteId.LILAC ->
            mutedPalette(
                Color(0xFF655577),
                Color(0xFFB89DD2),
                Color(0xFFECE3F2),
                Color(0xFF35293F),
                Color(0xFF4F405D),
            )
        AccentPaletteId.ROSE ->
            mutedPalette(
                Color(0xFF79535D),
                Color(0xFFD7A0AF),
                Color(0xFFF3E1E4),
                Color(0xFF402A30),
                Color(0xFF593D45),
            )
        AccentPaletteId.SAND ->
            mutedPalette(
                Color(0xFF715D43),
                Color(0xFFD0B488),
                Color(0xFFF0E6D6),
                Color(0xFF3D3022),
                Color(0xFF534431),
            )
        AccentPaletteId.CLAY -> clayPalette
        AccentPaletteId.CORNFLOWER -> cornflowerPalette
        AccentPaletteId.TEAL ->
            mutedPalette(
                Color(0xFF426663),
                Color(0xFF92C5BD),
                Color(0xFFDCEDE9),
                Color(0xFF203A37),
                Color(0xFF304E4B),
            )
    }

private val defaultAccentPalette =
    AccentPalette(
        id = AccentPaletteId.DEFAULT,
        light =
            AccentColors(
                primary = Color(0xFF00567C),
                surfaceTint = Color(0xFF1A648C),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFF2A6F97),
                onPrimaryContainer = Color(0xFFD7ECFF),
                inversePrimary = Color(0xFF8FCEFA),
                primaryFixed = Color(0xFFC8E6FF),
                primaryFixedDim = Color(0xFF8FCEFA),
                onPrimaryFixed = Color(0xFF001E2F),
                onPrimaryFixedVariant = Color(0xFF004C6E),
            ),
        dark =
            AccentColors(
                primary = Color(0xFF8FCEFA),
                surfaceTint = Color(0xFF8FCEFA),
                onPrimary = Color(0xFF00344D),
                primaryContainer = Color(0xFF004C6E),
                onPrimaryContainer = Color(0xFFC8E6FF),
                inversePrimary = Color(0xFF00567C),
                primaryFixed = Color(0xFFC8E6FF),
                primaryFixedDim = Color(0xFF8FCEFA),
                onPrimaryFixed = Color(0xFF001E2F),
                onPrimaryFixedVariant = Color(0xFF004C6E),
            ),
    )

private val slateAccentPalette =
    AccentPalette(
        id = AccentPaletteId.SLATE,
        light =
            AccentColors(
                primary = Color(0xFF315F7C),
                surfaceTint = Color(0xFF315F7C),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFCFE5F7),
                onPrimaryContainer = Color(0xFF163A52),
                inversePrimary = Color(0xFF9DCBEB),
                primaryFixed = Color(0xFFCFE5F7),
                primaryFixedDim = Color(0xFF9DCBEB),
                onPrimaryFixed = Color(0xFF001E2F),
                onPrimaryFixedVariant = Color(0xFF254B63),
            ),
        dark =
            AccentColors(
                primary = Color(0xFF9DCBEB),
                surfaceTint = Color(0xFF9DCBEB),
                onPrimary = Color(0xFF00344C),
                primaryContainer = Color(0xFF254B63),
                onPrimaryContainer = Color(0xFFCFE5F7),
                inversePrimary = Color(0xFF315F7C),
                primaryFixed = Color(0xFFCFE5F7),
                primaryFixedDim = Color(0xFF9DCBEB),
                onPrimaryFixed = Color(0xFF001E2F),
                onPrimaryFixedVariant = Color(0xFF254B63),
            ),
    )

private fun AccentPaletteId.mutedPalette(
    ink: Color,
    accent: Color,
    pale: Color,
    deep: Color,
    shade: Color,
): AccentPalette {
    val light =
        AccentColors(
            primary = ink,
            surfaceTint = ink,
            onPrimary = Color.White,
            primaryContainer = pale,
            onPrimaryContainer = deep,
            inversePrimary = accent,
            primaryFixed = pale,
            primaryFixedDim = accent,
            onPrimaryFixed = deep,
            onPrimaryFixedVariant = shade,
        )
    val dark =
        light.copy(
            primary = accent,
            surfaceTint = accent,
            onPrimary = deep,
            primaryContainer = shade,
            onPrimaryContainer = pale,
            inversePrimary = ink,
        )
    return AccentPalette(this, light, dark)
}

private val clayPalette =
    AccentPaletteId.CLAY.mutedPalette(
        Color(0xFF784F3F),
        Color(0xFFD5A18B),
        Color(0xFFF3DFD4),
        Color(0xFF382619),
        Color(0xFF554033),
    )
private val cornflowerPalette =
    AccentPaletteId.CORNFLOWER.mutedPalette(
        Color(0xFF505F86),
        Color(0xFF9FAFDD),
        Color(0xFFDFE6F5),
        Color(0xFF222D45),
        Color(0xFF37435E),
    )
