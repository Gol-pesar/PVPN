package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.model.AppColorTheme

// Obsidian Stealth & Architectural Titanium neutral hierarchy
val LightBg = Color(0xFFECEFF4)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceCard = Color(0xFFF6F8FB)
val LightSurfaceHigh = Color(0xFFE4E9F1)
val LightPrimary = Color(0xFF10151F)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightTextPrimary = Color(0xFF0C111B)      // Deep obsidian ink (>15:1 on white)
val LightTextSecondary = Color(0xFF4C596E)    // Precision slate (>7:1 on white)
val LightOutline = Color(0xFFCFD8E5)

val DarkBg = Color(0xFF07090E)                // True obsidian carbon
val DarkSurface = Color(0xFF0F141D)           // Recessed console panel
val DarkSurfaceCard = Color(0xFF141B27)       // Raised bento surface
val DarkSurfaceHigh = Color(0xFF1C2535)       // Tactile pill & control surface
val DarkPrimary = Color(0xFFF0F4FA)
val DarkOnPrimary = Color(0xFF0A0E15)
val DarkTextPrimary = Color(0xFFF3F6FB)       // Crisp luminous white (>15:1 on obsidian)
val DarkTextSecondary = Color(0xFF98A8BE)     // Composed instrument silver (>7.8:1)
val DarkOutline = Color(0xFF242F42)

// Subtle atmospheric dot-grid & watermark tints
val LeopardSpotLight = Color(0xFF8C9BB0)
val LeopardSpotDark = Color(0xFF5A6B82)

// Semantic status accents (tuned for horology / instrument legibility)
val StatusConnectedLight = Color(0xFF0E7C47)
val StatusConnectedDark = Color(0xFF2ED092)
val StatusConnectingLight = Color(0xFFB4690E)
val StatusConnectingDark = Color(0xFFE9AF42)
val StatusErrorLight = Color(0xFFBA2530)
val StatusErrorDark = Color(0xFFEB6F78)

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
        lightPrimary = Color(0xFF10151F),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFA36110),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFAF0DC),
        lightOnSecondaryContainer = Color(0xFF3E2304),
        darkPrimary = Color(0xFFF0F4FA),
        darkOnPrimary = Color(0xFF0A0E15),
        darkSecondary = Color(0xFFDDA348),
        darkOnSecondary = Color(0xFF1B1204),
        darkSecondaryContainer = Color(0xFF2A2012),
        darkOnSecondaryContainer = Color(0xFFF3D9A8),
        previewSwatchLight = Color(0xFFB56E18),
        previewSwatchDark = Color(0xFFDDA348)
    )

    // 2. Deep Forest Emerald (obsidian & tailored jade)
    AppColorTheme.EMERALD -> AccentPalette(
        lightPrimary = Color(0xFF0D211A),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF0D7557),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFDDF5EC),
        lightOnSecondaryContainer = Color(0xFF083A2B),
        darkPrimary = Color(0xFFEAF5F0),
        darkOnPrimary = Color(0xFF071812),
        darkSecondary = Color(0xFF36BE8E),
        darkOnSecondary = Color(0xFF04261B),
        darkSecondaryContainer = Color(0xFF0F2D23),
        darkOnSecondaryContainer = Color(0xFFA9E6CF),
        previewSwatchLight = Color(0xFF0D7557),
        previewSwatchDark = Color(0xFF36BE8E)
    )

    // 3. Executive Slate Cobalt (midnight navy & brushed sapphire)
    AppColorTheme.COBALT -> AccentPalette(
        lightPrimary = Color(0xFF0F1B33),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF2152B8),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFE2EBFC),
        lightOnSecondaryContainer = Color(0xFF132D66),
        darkPrimary = Color(0xFFECF1FA),
        darkOnPrimary = Color(0xFF0A1222),
        darkSecondary = Color(0xFF6B9FF5),
        darkOnSecondary = Color(0xFF0B1C38),
        darkSecondaryContainer = Color(0xFF132647),
        darkOnSecondaryContainer = Color(0xFFC4D8FB),
        previewSwatchLight = Color(0xFF2152B8),
        previewSwatchDark = Color(0xFF6B9FF5)
    )

    // 4. Burgundy Crimson (tailored ruby & dark graphite)
    AppColorTheme.CRIMSON -> AccentPalette(
        lightPrimary = Color(0xFF221217),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFA81D3F),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFBE6EB),
        lightOnSecondaryContainer = Color(0xFF4B0C1D),
        darkPrimary = Color(0xFFF8EDF0),
        darkOnPrimary = Color(0xFF1E0B10),
        darkSecondary = Color(0xFFE26E82),
        darkOnSecondary = Color(0xFF330913),
        darkSecondaryContainer = Color(0xFF36131E),
        darkOnSecondaryContainer = Color(0xFFF6C8D1),
        previewSwatchLight = Color(0xFFA81D3F),
        previewSwatchDark = Color(0xFFE26E82)
    )

    // 5. Royal Amethyst (muted plum-violet & carbon)
    AppColorTheme.AMETHYST -> AccentPalette(
        lightPrimary = Color(0xFF191326),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF6434B8),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFEEE8FB),
        lightOnSecondaryContainer = Color(0xFF2B1359),
        darkPrimary = Color(0xFFF1EDFA),
        darkOnPrimary = Color(0xFF140C22),
        darkSecondary = Color(0xFFA58AEB),
        darkOnSecondary = Color(0xFF1D0E3D),
        darkSecondaryContainer = Color(0xFF241744),
        darkOnSecondaryContainer = Color(0xFFD9CDF8),
        previewSwatchLight = Color(0xFF6434B8),
        previewSwatchDark = Color(0xFFA58AEB)
    )
}
