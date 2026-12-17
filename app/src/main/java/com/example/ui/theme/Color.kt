package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.model.AppColorTheme

// PALANG MONOLITH — Obsidian Slate (Dark) & Architectural Drafting Paper (Light)
// Crisp square-rectangular Swiss-industrial contrast tuned for Persian & Latin clarity.
val LightBg = Color(0xFFF1F3F6)                 // Architectural drafting sheet
val LightSurface = Color(0xFFFFFFFF)            // Crisp alabaster block
val LightSurfaceCard = Color(0xFFF7F8FB)        // Matte blueprint panel
val LightSurfaceHigh = Color(0xFFE6E9F0)        // Recessed steel-paper track
val LightPrimary = Color(0xFF0E1117)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightTextPrimary = Color(0xFF0B0E14)        // High-contrast technical ink (>17:1)
val LightTextSecondary = Color(0xFF434A59)      // Slate graphite (>8.5:1)
val LightOutline = Color(0xFFC6CDD9)            // Razor architectural grid hairline

val DarkBg = Color(0xFF07080B)                  // Obsidian monolith void
val DarkSurface = Color(0xFF0E1016)             // Machined slate base
val DarkSurfaceCard = Color(0xFF141720)         // Brushed steel-carbon slab
val DarkSurfaceHigh = Color(0xFF1D212E)         // Elevated tactical block
val DarkPrimary = Color(0xFFF7F9FC)
val DarkOnPrimary = Color(0xFF07080B)
val DarkTextPrimary = Color(0xFFF4F6FA)         // Crisp stark porcelain (>16.5:1)
val DarkTextSecondary = Color(0xFFA6B0C3)       // Technical silver-slate (>8.8:1)
val DarkOutline = Color(0xFF2B3142)             // Crisp machined edge border

// Blueprint grid & subtle texture accents
val LeopardSpotLight = Color(0xFF8C96A8)
val LeopardSpotDark = Color(0xFF4B556B)

// Semantic telemetry status accents
val StatusConnectedLight = Color(0xFF06804D)
val StatusConnectedDark = Color(0xFF2CE69B)
val StatusConnectingLight = Color(0xFFC26E06)
val StatusConnectingDark = Color(0xFFF8BA44)
val StatusErrorLight = Color(0xFFC81E35)
val StatusErrorDark = Color(0xFFFF6477)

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
    // 1. Industrial Amber Gold (signature PalaNG tactical gold)
    AppColorTheme.PUMPKIN -> AccentPalette(
        lightPrimary = Color(0xFF12110E),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFB86600),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFCF0D6),
        lightOnSecondaryContainer = Color(0xFF472500),
        darkPrimary = Color(0xFFFAF8F4),
        darkOnPrimary = Color(0xFF0D0B08),
        darkSecondary = Color(0xFFF3B749),
        darkOnSecondary = Color(0xFF1A1100),
        darkSecondaryContainer = Color(0xFF2B2110),
        darkOnSecondaryContainer = Color(0xFFFFE4B0),
        previewSwatchLight = Color(0xFFB86600),
        previewSwatchDark = Color(0xFFF3B749)
    )

    // 2. Signal Emerald (precision jade & obsidian)
    AppColorTheme.EMERALD -> AccentPalette(
        lightPrimary = Color(0xFF0A1D16),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF067E59),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFD6F6EA),
        lightOnSecondaryContainer = Color(0xFF043B2A),
        darkPrimary = Color(0xFFEEFAF5),
        darkOnPrimary = Color(0xFF06150F),
        darkSecondary = Color(0xFF28E09E),
        darkOnSecondary = Color(0xFF022418),
        darkSecondaryContainer = Color(0xFF0F2B22),
        darkOnSecondaryContainer = Color(0xFFB0F4DB),
        previewSwatchLight = Color(0xFF067E59),
        previewSwatchDark = Color(0xFF28E09E)
    )

    // 3. Blueprint Cobalt (architectural electric blue)
    AppColorTheme.COBALT -> AccentPalette(
        lightPrimary = Color(0xFF0D172B),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF1954CC),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFDBE9FF),
        lightOnSecondaryContainer = Color(0xFF0D2A66),
        darkPrimary = Color(0xFFEEF4FF),
        darkOnPrimary = Color(0xFF081020),
        darkSecondary = Color(0xFF5EA6FF),
        darkOnSecondary = Color(0xFF061936),
        darkSecondaryContainer = Color(0xFF122342),
        darkOnSecondaryContainer = Color(0xFFC8DFFF),
        previewSwatchLight = Color(0xFF1954CC),
        previewSwatchDark = Color(0xFF5EA6FF)
    )

    // 4. Laser Crimson (high-contrast industrial red)
    AppColorTheme.CRIMSON -> AccentPalette(
        lightPrimary = Color(0xFF220E14),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFBA1A42),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFFE1EA),
        lightOnSecondaryContainer = Color(0xFF52081C),
        darkPrimary = Color(0xFFFFF0F4),
        darkOnPrimary = Color(0xFF1A080D),
        darkSecondary = Color(0xFFF66687),
        darkOnSecondary = Color(0xFF300510),
        darkSecondaryContainer = Color(0xFF35121E),
        darkOnSecondaryContainer = Color(0xFFFFCBD8),
        previewSwatchLight = Color(0xFFBA1A42),
        previewSwatchDark = Color(0xFFF66687)
    )

    // 5. Cyber Amethyst (sharp violet & slate)
    AppColorTheme.AMETHYST -> AccentPalette(
        lightPrimary = Color(0xFF160F24),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF6630C9),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFEEE5FF),
        lightOnSecondaryContainer = Color(0xFF2A0F5E),
        darkPrimary = Color(0xFFF5EFFF),
        darkOnPrimary = Color(0xFF110A1F),
        darkSecondary = Color(0xFFB586FF),
        darkOnSecondary = Color(0xFF1C0940),
        darkSecondaryContainer = Color(0xFF221540),
        darkOnSecondaryContainer = Color(0xFFE0D0FF),
        previewSwatchLight = Color(0xFF6630C9),
        previewSwatchDark = Color(0xFFB586FF)
    )
}
