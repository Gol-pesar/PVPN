package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.model.AppColorTheme

// PALANG EXECUTIVE MONOLITH — Matte Obsidian (Dark) & Architectural Alabaster (Light)
// Restrained, high-contrast executive surfaces engineered for clarity and calm focus.
val LightBg = Color(0xFFF3F4F6)                 // Matte architectural paper
val LightSurface = Color(0xFFFFFFFF)            // Pure alabaster panel
val LightSurfaceCard = Color(0xFFF8F9FA)        // Subtle recessed stone card
val LightSurfaceHigh = Color(0xFFECEEF2)        // Control track surface
val LightPrimary = Color(0xFF111419)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightTextPrimary = Color(0xFF0E1116)        // Deep ink (>16:1)
val LightTextSecondary = Color(0xFF525A68)      // Executive slate (>7.5:1)
val LightOutline = Color(0xFFD2D7E0)            // Crisp understated hairline

val DarkBg = Color(0xFF090B0E)                  // Matte obsidian carbon
val DarkSurface = Color(0xFF101318)             // Deep charcoal base
val DarkSurfaceCard = Color(0xFF151920)         // Executive graphite slab
val DarkSurfaceHigh = Color(0xFF1D222B)         // Elevated matte block
val DarkPrimary = Color(0xFFF2F4F8)
val DarkOnPrimary = Color(0xFF090B0E)
val DarkTextPrimary = Color(0xFFECEFF4)         // Soft porcelain white (>15:1)
val DarkTextSecondary = Color(0xFF8E97A8)       // Muted titanium silver (>7.2:1)
val DarkOutline = Color(0xFF252B36)             // Hairline machined seam

// Subtle architectural texture accents
val LeopardSpotLight = Color(0xFF949DAA)
val LeopardSpotDark = Color(0xFF3E4656)

// Restrained semantic telemetry status accents (non-neon, high legibility)
val StatusConnectedLight = Color(0xFF0E7A50)
val StatusConnectedDark = Color(0xFF34B37E)
val StatusConnectingLight = Color(0xFFA66A14)
val StatusConnectingDark = Color(0xFFD69F4C)
val StatusErrorLight = Color(0xFFB8233A)
val StatusErrorDark = Color(0xFFD95F72)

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
    // 1. Brushed Titanium (default executive monochrome silver-graphite — serious & refined)
    AppColorTheme.PUMPKIN -> AccentPalette(
        lightPrimary = Color(0xFF14181F),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF2B3544),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFE4E8EF),
        lightOnSecondaryContainer = Color(0xFF141A24),
        darkPrimary = Color(0xFFF2F4F8),
        darkOnPrimary = Color(0xFF0A0C10),
        darkSecondary = Color(0xFFC4CCD8),
        darkOnSecondary = Color(0xFF0E1218),
        darkSecondaryContainer = Color(0xFF222833),
        darkOnSecondaryContainer = Color(0xFFE6EBF2),
        previewSwatchLight = Color(0xFF2B3544),
        previewSwatchDark = Color(0xFFC4CCD8)
    )

    // 2. Matte Pine (deep British racing green)
    AppColorTheme.EMERALD -> AccentPalette(
        lightPrimary = Color(0xFF0E1C16),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF1A664A),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFDCEEE7),
        lightOnSecondaryContainer = Color(0xFF0B3525),
        darkPrimary = Color(0xFFEDF5F1),
        darkOnPrimary = Color(0xFF08120E),
        darkSecondary = Color(0xFF47A681),
        darkOnSecondary = Color(0xFF071E15),
        darkSecondaryContainer = Color(0xFF142821),
        darkOnSecondaryContainer = Color(0xFFC2E8D8),
        previewSwatchLight = Color(0xFF1A664A),
        previewSwatchDark = Color(0xFF47A681)
    )

    // 3. Steel Slate (executive navy-steel blue)
    AppColorTheme.COBALT -> AccentPalette(
        lightPrimary = Color(0xFF0F1724),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF244B86),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFDFE8F6),
        lightOnSecondaryContainer = Color(0xFF12284A),
        darkPrimary = Color(0xFFEEF3FA),
        darkOnPrimary = Color(0xFF0A101A),
        darkSecondary = Color(0xFF6391D4),
        darkOnSecondary = Color(0xFF09182E),
        darkSecondaryContainer = Color(0xFF16243A),
        darkOnSecondaryContainer = Color(0xFFCCDEF8),
        previewSwatchLight = Color(0xFF244B86),
        previewSwatchDark = Color(0xFF6391D4)
    )

    // 4. Oxblood Burgundy (muted luxury crimson-wine)
    AppColorTheme.CRIMSON -> AccentPalette(
        lightPrimary = Color(0xFF201015),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF8E243B),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFF6E2E7),
        lightOnSecondaryContainer = Color(0xFF47101C),
        darkPrimary = Color(0xFFFAF0F2),
        darkOnPrimary = Color(0xFF170B0E),
        darkSecondary = Color(0xFFC76074),
        darkOnSecondary = Color(0xFF260910),
        darkSecondaryContainer = Color(0xFF2E171E),
        darkOnSecondaryContainer = Color(0xFFF3CDD5),
        previewSwatchLight = Color(0xFF8E243B),
        previewSwatchDark = Color(0xFFC76074)
    )

    // 5. Brushed Bronze (refined warm metallic gold-bronze)
    AppColorTheme.AMETHYST -> AccentPalette(
        lightPrimary = Color(0xFF1B160F),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF876124),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFF4ECDE),
        lightOnSecondaryContainer = Color(0xFF3E2B0D),
        darkPrimary = Color(0xFFF7F4EE),
        darkOnPrimary = Color(0xFF120F0A),
        darkSecondary = Color(0xFFC79D59),
        darkOnSecondary = Color(0xFF1F1607),
        darkSecondaryContainer = Color(0xFF292114),
        darkOnSecondaryContainer = Color(0xFFEFDFC1),
        previewSwatchLight = Color(0xFF876124),
        previewSwatchDark = Color(0xFFC79D59)
    )
}
