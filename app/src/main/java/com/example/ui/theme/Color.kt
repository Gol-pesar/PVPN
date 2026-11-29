package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.model.AppColorTheme

// High-contrast neutral bases tuned for ultra-crisp legibility in both Light and Dark modes
val LightBg = Color(0xFFF2F4F7)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceCard = Color(0xFFF7F9FC)
val LightSurfaceHigh = Color(0xFFE9EDF4)
val LightPrimary = Color(0xFF12161F)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightTextPrimary = Color(0xFF0B0F17)      // Ultra-crisp ink (>16:1 on white)
val LightTextSecondary = Color(0xFF3A4454)    // High-contrast slate (>9:1 on white)
val LightOutline = Color(0xFFCBD4E1)

val DarkBg = Color(0xFF0A0D12)
val DarkSurface = Color(0xFF131720)
val DarkSurfaceCard = Color(0xFF191E29)
val DarkSurfaceHigh = Color(0xFF232A38)
val DarkPrimary = Color(0xFFEAF0F7)
val DarkOnPrimary = Color(0xFF0C1017)
val DarkTextPrimary = Color(0xFFF5F7FB)       // Luminous crisp text (>15:1 on dark surface)
val DarkTextSecondary = Color(0xFFBAC7D9)     // High-clarity secondary text (>9.5:1 on dark surface)
val DarkOutline = Color(0xFF313B4D)

// Subtle light-gray leopard spot tints (alpha-masked texture overlay)
val LeopardSpotLight = Color(0xFF8C94A0)
val LeopardSpotDark = Color(0xFF94A3B8)

// Semantic status accents (high contrast on both light & dark)
val StatusConnectedLight = Color(0xFF15803D)
val StatusConnectedDark = Color(0xFF34D399)
val StatusConnectingLight = Color(0xFFB45309)
val StatusConnectingDark = Color(0xFFFBBF24)
val StatusErrorLight = Color(0xFFB91C1C)
val StatusErrorDark = Color(0xFFF87171)

data class AccentPalette(
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightSecondary: Color,
    val lightOnSecondary: Color,
    val lightSecondaryContainer: Color,
    val lightOnSecondaryContainer: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkSecondary: Color,
    val darkOnSecondary: Color,
    val darkSecondaryContainer: Color,
    val darkOnSecondaryContainer: Color,
    val previewSwatchLight: Color,
    val previewSwatchDark: Color
)

fun accentPaletteFor(theme: AppColorTheme): AccentPalette = when (theme) {
    // 1. Pumpkin Gold (signature PalaNG executive amber-pumpkin)
    AppColorTheme.PUMPKIN -> AccentPalette(
        lightPrimary = Color(0xFF141821),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFB86200),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFFEFC8),
        lightOnSecondaryContainer = Color(0xFF3B1E00),
        darkPrimary = Color(0xFFEAF0F7),
        darkOnPrimary = Color(0xFF0D1117),
        darkSecondary = Color(0xFFFFB300),
        darkOnSecondary = Color(0xFF1F1200),
        darkSecondaryContainer = Color(0xFF3D2900),
        darkOnSecondaryContainer = Color(0xFFFFE599),
        previewSwatchLight = Color(0xFFD98200),
        previewSwatchDark = Color(0xFFFFB300)
    )

    // 2. Emerald Cyber (crisp deep emerald + obsidian)
    AppColorTheme.EMERALD -> AccentPalette(
        lightPrimary = Color(0xFF0F241D),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF047857),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFD1FAE5),
        lightOnSecondaryContainer = Color(0xFF043927),
        darkPrimary = Color(0xFFE6F7F0),
        darkOnPrimary = Color(0xFF061B14),
        darkSecondary = Color(0xFF34D399),
        darkOnSecondary = Color(0xFF022C22),
        darkSecondaryContainer = Color(0xFF063829),
        darkOnSecondaryContainer = Color(0xFFA7F3D0),
        previewSwatchLight = Color(0xFF059669),
        previewSwatchDark = Color(0xFF34D399)
    )

    // 3. Royal Cobalt (executive navy + cobalt blue)
    AppColorTheme.COBALT -> AccentPalette(
        lightPrimary = Color(0xFF101D38),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF1D4ED8),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFDBEAFE),
        lightOnSecondaryContainer = Color(0xFF102A63),
        darkPrimary = Color(0xFFE8F0FE),
        darkOnPrimary = Color(0xFF0A1429),
        darkSecondary = Color(0xFF60A5FA),
        darkOnSecondary = Color(0xFF0B1E3D),
        darkSecondaryContainer = Color(0xFF122B52),
        darkOnSecondaryContainer = Color(0xFFBFDBFE),
        previewSwatchLight = Color(0xFF2563EB),
        previewSwatchDark = Color(0xFF60A5FA)
    )

    // 4. Crimson Ruby (sharp executive ruby + charcoal)
    AppColorTheme.CRIMSON -> AccentPalette(
        lightPrimary = Color(0xFF231117),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFBE123C),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFFE4E6),
        lightOnSecondaryContainer = Color(0xFF4C0519),
        darkPrimary = Color(0xFFFCECEF),
        darkOnPrimary = Color(0xFF210B10),
        darkSecondary = Color(0xFFFB7185),
        darkOnSecondary = Color(0xFF3B0514),
        darkSecondaryContainer = Color(0xFF45101F),
        darkOnSecondaryContainer = Color(0xFFFECDD3),
        previewSwatchLight = Color(0xFFE11D48),
        previewSwatchDark = Color(0xFFFB7185)
    )

    // 5. Amethyst Violet (refined deep violet + obsidian)
    AppColorTheme.AMETHYST -> AccentPalette(
        lightPrimary = Color(0xFF1B1329),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF6D28D9),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFEDE9FE),
        lightOnSecondaryContainer = Color(0xFF2E1065),
        darkPrimary = Color(0xFFF2EEFD),
        darkOnPrimary = Color(0xFF160B29),
        darkSecondary = Color(0xFFA78BFA),
        darkOnSecondary = Color(0xFF1E0B42),
        darkSecondaryContainer = Color(0xFF2A1654),
        darkOnSecondaryContainer = Color(0xFFDDD6FE),
        previewSwatchLight = Color(0xFF7C3AED),
        previewSwatchDark = Color(0xFFA78BFA)
    )
}
