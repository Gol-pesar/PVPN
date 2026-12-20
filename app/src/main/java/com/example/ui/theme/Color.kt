package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.model.AppColorTheme

// Classic PalaNG Palette — Deep Midnight Obsidian (Dark) & Warm Alabaster (Light)
val LightBg = Color(0xFFF7F5F2)                 // Warm alabaster background
val LightSurface = Color(0xFFFFFFFF)            // Crisp white card surface
val LightSurfaceCard = Color(0xFFFDFCFB)        // Soft elevated paper card
val LightSurfaceHigh = Color(0xFFF0EDE8)        // Recessed track / chip surface
val LightPrimary = Color(0xFFEA580C)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightTextPrimary = Color(0xFF14171F)        // Deep charcoal ink
val LightTextSecondary = Color(0xFF5A6272)      // Muted slate secondary
val LightOutline = Color(0xFFDCD8D0)            // Warm subtle hairline

val DarkBg = Color(0xFF0B0D12)                  // Deep midnight obsidian
val DarkSurface = Color(0xFF12151E)             // Elevated slate base
val DarkSurfaceCard = Color(0xFF181C27)         // Classic rounded dark card
val DarkSurfaceHigh = Color(0xFF212636)         // Raised control / pill track
val DarkPrimary = Color(0xFFF97316)
val DarkOnPrimary = Color(0xFF140800)
val DarkTextPrimary = Color(0xFFF3F4F6)         // Clean crisp light ink
val DarkTextSecondary = Color(0xFF9CA3AF)       // Balanced cool silver
val DarkOutline = Color(0xFF2A3042)             // Smooth card border

val LeopardSpotLight = Color(0xFF949DAA)
val LeopardSpotDark = Color(0xFF3E4656)

// Classic vibrant status accents
val StatusConnectedLight = Color(0xFF059669)
val StatusConnectedDark = Color(0xFF34D399)
val StatusConnectingLight = Color(0xFFD97706)
val StatusConnectingDark = Color(0xFFFBBF24)
val StatusErrorLight = Color(0xFFE11D48)
val StatusErrorDark = Color(0xFFFB7185)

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
    // 1. Pumpkin (Classic PalaNG Default)
    AppColorTheme.PUMPKIN -> AccentPalette(
        lightPrimary = Color(0xFFEA580C),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFEA580C),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFFEDD5),
        lightOnSecondaryContainer = Color(0xFF7C2D12),
        darkPrimary = Color(0xFFF97316),
        darkOnPrimary = Color(0xFF1A0900),
        darkSecondary = Color(0xFFF97316),
        darkOnSecondary = Color(0xFF1A0900),
        darkSecondaryContainer = Color(0xFF331B0B),
        darkOnSecondaryContainer = Color(0xFFFED7AA),
        previewSwatchLight = Color(0xFFEA580C),
        previewSwatchDark = Color(0xFFF97316)
    )

    // 2. Emerald
    AppColorTheme.EMERALD -> AccentPalette(
        lightPrimary = Color(0xFF059669),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF059669),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFD1FAE5),
        lightOnSecondaryContainer = Color(0xFF064E3B),
        darkPrimary = Color(0xFF10B981),
        darkOnPrimary = Color(0xFF021A12),
        darkSecondary = Color(0xFF10B981),
        darkOnSecondary = Color(0xFF021A12),
        darkSecondaryContainer = Color(0xFF0B2B22),
        darkOnSecondaryContainer = Color(0xFFA7F3D0),
        previewSwatchLight = Color(0xFF059669),
        previewSwatchDark = Color(0xFF10B981)
    )

    // 3. Cobalt
    AppColorTheme.COBALT -> AccentPalette(
        lightPrimary = Color(0xFF2563EB),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF2563EB),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFDBEAFE),
        lightOnSecondaryContainer = Color(0xFF1E3A8A),
        darkPrimary = Color(0xFF3B82F6),
        darkOnPrimary = Color(0xFF051329),
        darkSecondary = Color(0xFF3B82F6),
        darkOnSecondary = Color(0xFF051329),
        darkSecondaryContainer = Color(0xFF132444),
        darkOnSecondaryContainer = Color(0xFFBFDBFE),
        previewSwatchLight = Color(0xFF2563EB),
        previewSwatchDark = Color(0xFF3B82F6)
    )

    // 4. Crimson
    AppColorTheme.CRIMSON -> AccentPalette(
        lightPrimary = Color(0xFFE11D48),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFE11D48),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFFE4E6),
        lightOnSecondaryContainer = Color(0xFF881337),
        darkPrimary = Color(0xFFF43F5E),
        darkOnPrimary = Color(0xFF24040C),
        darkSecondary = Color(0xFFF43F5E),
        darkOnSecondary = Color(0xFF24040C),
        darkSecondaryContainer = Color(0xFF38121D),
        darkOnSecondaryContainer = Color(0xFFFECDD3),
        previewSwatchLight = Color(0xFFE11D48),
        previewSwatchDark = Color(0xFFF43F5E)
    )

    // 5. Amethyst
    AppColorTheme.AMETHYST -> AccentPalette(
        lightPrimary = Color(0xFF9333EA),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF9333EA),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFF3E8FF),
        lightOnSecondaryContainer = Color(0xFF581C87),
        darkPrimary = Color(0xFFA855F7),
        darkOnPrimary = Color(0xFF1B072E),
        darkSecondary = Color(0xFFA855F7),
        darkOnSecondary = Color(0xFF1B072E),
        darkSecondaryContainer = Color(0xFF29143E),
        darkOnSecondaryContainer = Color(0xFFE9D5FF),
        previewSwatchLight = Color(0xFF9333EA),
        previewSwatchDark = Color(0xFFA855F7)
    )
}
