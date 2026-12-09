package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.model.AppColorTheme

// Architectural Carbon & Warm Alabaster Porcelain neutral hierarchy
val LightBg = Color(0xFFF0F2F7)                 // Crisp architectural alabaster
val LightSurface = Color(0xFFFFFFFF)            // Pure porcelain
val LightSurfaceCard = Color(0xFFF7F9FC)        // Sculpted light card
val LightSurfaceHigh = Color(0xFFE6ECF4)        // Recessed pill & segmented track
val LightPrimary = Color(0xFF0E141E)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightTextPrimary = Color(0xFF0B101A)        // High-contrast ink (>15:1 on white)
val LightTextSecondary = Color(0xFF4B596F)      // Precision slate (>7:1 on white)
val LightOutline = Color(0xFFCDD7E5)

val DarkBg = Color(0xFF06080D)                  // Deep obsidian void
val DarkSurface = Color(0xFF0D121B)             // Recessed instrument chassis
val DarkSurfaceCard = Color(0xFF131A27)         // Raised carbon panel
val DarkSurfaceHigh = Color(0xFF1B2435)         // Tactile alloy capsule
val DarkPrimary = Color(0xFFF2F6FC)
val DarkOnPrimary = Color(0xFF080C12)
val DarkTextPrimary = Color(0xFFF4F7FC)         // Crisp luminous white (>15:1)
val DarkTextSecondary = Color(0xFF94A5BC)       // Brushed titanium silver (>7.6:1)
val DarkOutline = Color(0xFF232F44)

// Subtle atmospheric backdrop accents
val LeopardSpotLight = Color(0xFF8B9AB0)
val LeopardSpotDark = Color(0xFF566882)

// Semantic telemetry status accents
val StatusConnectedLight = Color(0xFF0D7D47)
val StatusConnectedDark = Color(0xFF2AD494)
val StatusConnectingLight = Color(0xFFB56A0D)
val StatusConnectingDark = Color(0xFFF0B446)
val StatusErrorLight = Color(0xFFBC2430)
val StatusErrorDark = Color(0xFFEF6C76)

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
    // 1. Brushed Champagne Gold (signature dignified PalaNG metallic amber)
    AppColorTheme.PUMPKIN -> AccentPalette(
        lightPrimary = Color(0xFF0E141E),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFAA630E),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFBF0DA),
        lightOnSecondaryContainer = Color(0xFF422403),
        darkPrimary = Color(0xFFF2F6FC),
        darkOnPrimary = Color(0xFF080C12),
        darkSecondary = Color(0xFFE5AA4B),
        darkOnSecondary = Color(0xFF1A1103),
        darkSecondaryContainer = Color(0xFF2B2010),
        darkOnSecondaryContainer = Color(0xFFF6DDB0),
        previewSwatchLight = Color(0xFFB86E14),
        previewSwatchDark = Color(0xFFE5AA4B)
    )

    // 2. Deep Forest Emerald (obsidian & tailored jade)
    AppColorTheme.EMERALD -> AccentPalette(
        lightPrimary = Color(0xFF0B2119),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF0B7858),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFDDF6ED),
        lightOnSecondaryContainer = Color(0xFF073B2B),
        darkPrimary = Color(0xFFEAF6F1),
        darkOnPrimary = Color(0xFF061812),
        darkSecondary = Color(0xFF34C794),
        darkOnSecondary = Color(0xFF04261B),
        darkSecondaryContainer = Color(0xFF0E2E23),
        darkOnSecondaryContainer = Color(0xFFA9EAD2),
        previewSwatchLight = Color(0xFF0B7858),
        previewSwatchDark = Color(0xFF34C794)
    )

    // 3. Executive Slate Cobalt (midnight navy & brushed sapphire)
    AppColorTheme.COBALT -> AccentPalette(
        lightPrimary = Color(0xFF0E1B33),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF1F53BD),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFE1EBFE),
        lightOnSecondaryContainer = Color(0xFF122D68),
        darkPrimary = Color(0xFFEDF2FB),
        darkOnPrimary = Color(0xFF091222),
        darkSecondary = Color(0xFF6BA2FA),
        darkOnSecondary = Color(0xFF0A1C3A),
        darkSecondaryContainer = Color(0xFF12264A),
        darkOnSecondaryContainer = Color(0xFFC5DAFD),
        previewSwatchLight = Color(0xFF1F53BD),
        previewSwatchDark = Color(0xFF6BA2FA)
    )

    // 4. Burgundy Crimson (tailored ruby & dark graphite)
    AppColorTheme.CRIMSON -> AccentPalette(
        lightPrimary = Color(0xFF231117),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFAD1C40),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFCE5EB),
        lightOnSecondaryContainer = Color(0xFF4D0B1D),
        darkPrimary = Color(0xFFF8EDF0),
        darkOnPrimary = Color(0xFF1E0A10),
        darkSecondary = Color(0xFFE86E84),
        darkOnSecondary = Color(0xFF340813),
        darkSecondaryContainer = Color(0xFF38121E),
        darkOnSecondaryContainer = Color(0xFFF7CAD3),
        previewSwatchLight = Color(0xFFAD1C40),
        previewSwatchDark = Color(0xFFE86E84)
    )

    // 5. Royal Amethyst (muted plum-violet & carbon)
    AppColorTheme.AMETHYST -> AccentPalette(
        lightPrimary = Color(0xFF191227),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF6633BD),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFEFE8FC),
        lightOnSecondaryContainer = Color(0xFF2B125C),
        darkPrimary = Color(0xFFF2EDFB),
        darkOnPrimary = Color(0xFF140B23),
        darkSecondary = Color(0xFFA98CF0),
        darkOnSecondary = Color(0xFF1E0D40),
        darkSecondaryContainer = Color(0xFF241647),
        darkOnSecondaryContainer = Color(0xFFDBD0FA),
        previewSwatchLight = Color(0xFF6633BD),
        previewSwatchDark = Color(0xFFA98CF0)
    )
}
