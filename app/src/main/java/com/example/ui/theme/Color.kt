package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.model.AppColorTheme

// Couture Silk Noir (Dark) & Ivory Pearl (Light) neutral hierarchy
// Tuned for ultra-high contrast, effortless Persian/Latin legibility, and luxury restraint.
val LightBg = Color(0xFFF6F5F2)                 // Warm editorial ivory
val LightSurface = Color(0xFFFFFFFF)            // Pure alabaster silk
val LightSurfaceCard = Color(0xFFFCFBF9)        // Satin pearl panel
val LightSurfaceHigh = Color(0xFFECEAE3)        // Cashmere recessed track
val LightPrimary = Color(0xFF111116)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightTextPrimary = Color(0xFF101116)        // Deep archival ink (>16:1 on white)
val LightTextSecondary = Color(0xFF474A59)      // Rich graphite slate (>8.2:1 on white)
val LightOutline = Color(0xFFD9D5CC)

val DarkBg = Color(0xFF09090D)                  // Pure velvet noir
val DarkSurface = Color(0xFF111117)             // Deep satin onyx
val DarkSurfaceCard = Color(0xFF171720)         // Sculpted silk carbon card
val DarkSurfaceHigh = Color(0xFF22222E)         // Brushed smoked titanium
val DarkPrimary = Color(0xFFFAFAFC)
val DarkOnPrimary = Color(0xFF09090D)
val DarkTextPrimary = Color(0xFFF8F8FC)         // Luminous porcelain white (>16:1)
val DarkTextSecondary = Color(0xFFB5B8C8)       // Clear platinum mist (>9.5:1)
val DarkOutline = Color(0xFF2D2E3D)

// Subtle atmospheric backdrop accents
val LeopardSpotLight = Color(0xFF9C968A)
val LeopardSpotDark = Color(0xFF5A5D72)

// Semantic telemetry status accents
val StatusConnectedLight = Color(0xFF0A8550)
val StatusConnectedDark = Color(0xFF32E6A0)
val StatusConnectingLight = Color(0xFFC2720A)
val StatusConnectingDark = Color(0xFFF7BC4E)
val StatusErrorLight = Color(0xFFC42336)
val StatusErrorDark = Color(0xFFFF6E7E)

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
    // 1. Rose Champagne Gold (signature haute-horlogerie gold)
    AppColorTheme.PUMPKIN -> AccentPalette(
        lightPrimary = Color(0xFF141210),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFB3680C),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFCF0DA),
        lightOnSecondaryContainer = Color(0xFF472602),
        darkPrimary = Color(0xFFFAF8F4),
        darkOnPrimary = Color(0xFF0E0C0A),
        darkSecondary = Color(0xFFF0BA5C),
        darkOnSecondary = Color(0xFF1C1202),
        darkSecondaryContainer = Color(0xFF2C2212),
        darkOnSecondaryContainer = Color(0xFFFFE5B8),
        previewSwatchLight = Color(0xFFB3680C),
        previewSwatchDark = Color(0xFFF0BA5C)
    )

    // 2. Tiffany Emerald (luminous jewel jade & silk noir)
    AppColorTheme.EMERALD -> AccentPalette(
        lightPrimary = Color(0xFF0C1E18),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF087F5B),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFD9F7EC),
        lightOnSecondaryContainer = Color(0xFF053D2C),
        darkPrimary = Color(0xFFF0FAF6),
        darkOnPrimary = Color(0xFF071611),
        darkSecondary = Color(0xFF2CE0A2),
        darkOnSecondary = Color(0xFF03261A),
        darkSecondaryContainer = Color(0xFF102D24),
        darkOnSecondaryContainer = Color(0xFFB5F5DE),
        previewSwatchLight = Color(0xFF087F5B),
        previewSwatchDark = Color(0xFF2CE0A2)
    )

    // 3. Electric Sapphire (midnight luxury blue & glacial accent)
    AppColorTheme.COBALT -> AccentPalette(
        lightPrimary = Color(0xFF0F192E),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF1D56C9),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFDFEBFF),
        lightOnSecondaryContainer = Color(0xFF0F2D6B),
        darkPrimary = Color(0xFFF0F5FF),
        darkOnPrimary = Color(0xFF0A1221),
        darkSecondary = Color(0xFF66ACFF),
        darkOnSecondary = Color(0xFF081B38),
        darkSecondaryContainer = Color(0xFF132544),
        darkOnSecondaryContainer = Color(0xFFCDE1FF),
        previewSwatchLight = Color(0xFF1D56C9),
        previewSwatchDark = Color(0xFF66ACFF)
    )

    // 4. Velvet Ruby Rose (tailored crimson & satin noir)
    AppColorTheme.CRIMSON -> AccentPalette(
        lightPrimary = Color(0xFF241016),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFFB81D45),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFFFE4EC),
        lightOnSecondaryContainer = Color(0xFF520A1E),
        darkPrimary = Color(0xFFFFF2F5),
        darkOnPrimary = Color(0xFF1C090F),
        darkSecondary = Color(0xFFF56E8E),
        darkOnSecondary = Color(0xFF330612),
        darkSecondaryContainer = Color(0xFF361320),
        darkOnSecondaryContainer = Color(0xFFFFCEDB),
        previewSwatchLight = Color(0xFFB81D45),
        previewSwatchDark = Color(0xFFF56E8E)
    )

    // 5. Imperial Orchid (deep amethyst & silk platinum)
    AppColorTheme.AMETHYST -> AccentPalette(
        lightPrimary = Color(0xFF181126),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightSecondary = Color(0xFF6834C7),
        lightOnSecondary = Color(0xFFFFFFFF),
        lightSecondaryContainer = Color(0xFFF0E8FF),
        lightOnSecondaryContainer = Color(0xFF2C1161),
        darkPrimary = Color(0xFFF6F1FF),
        darkOnPrimary = Color(0xFF130B21),
        darkSecondary = Color(0xFFB88CFF),
        darkOnSecondary = Color(0xFF1E0B42),
        darkSecondaryContainer = Color(0xFF241742),
        darkOnSecondaryContainer = Color(0xFFE3D4FF),
        previewSwatchLight = Color(0xFF6834C7),
        previewSwatchDark = Color(0xFFB88CFF)
    )
}
