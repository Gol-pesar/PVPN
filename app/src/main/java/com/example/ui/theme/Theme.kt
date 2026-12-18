package com.example.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.AppColorTheme
import com.example.model.ThemePref

/**
 * Crisp architectural square & rectangular shapes applied globally across Material 3 components.
 */
val PalangShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(4.dp),
    extraLarge = RoundedCornerShape(6.dp)
)

private fun buildLightColorScheme(colorTheme: AppColorTheme): ColorScheme {
    val p = accentPaletteFor(colorTheme)
    return lightColorScheme(
        primary = p.lightPrimary,
        onPrimary = p.lightOnPrimary,
        primaryContainer = p.lightSecondaryContainer,
        onPrimaryContainer = p.lightOnSecondaryContainer,
        secondary = p.lightSecondary,
        onSecondary = p.lightOnSecondary,
        secondaryContainer = p.lightSecondaryContainer,
        onSecondaryContainer = p.lightOnSecondaryContainer,
        tertiary = p.lightSecondary,
        onTertiary = p.lightOnSecondary,
        background = LightBg,
        onBackground = LightTextPrimary,
        surface = LightSurface,
        onSurface = LightTextPrimary,
        surfaceVariant = LightSurfaceCard,
        onSurfaceVariant = LightTextSecondary,
        surfaceContainerLowest = LightBg,
        surfaceContainerLow = LightSurface,
        surfaceContainer = LightSurfaceCard,
        surfaceContainerHigh = LightSurfaceHigh,
        outline = LightOutline,
        outlineVariant = LightOutline,
        error = StatusErrorLight,
        onError = LightOnPrimary
    )
}

private fun buildDarkColorScheme(colorTheme: AppColorTheme): ColorScheme {
    val p = accentPaletteFor(colorTheme)
    return darkColorScheme(
        primary = p.darkPrimary,
        onPrimary = p.darkOnPrimary,
        primaryContainer = p.darkSecondaryContainer,
        onPrimaryContainer = p.darkOnSecondaryContainer,
        secondary = p.darkSecondary,
        onSecondary = p.darkOnSecondary,
        secondaryContainer = p.darkSecondaryContainer,
        onSecondaryContainer = p.darkOnSecondaryContainer,
        tertiary = p.darkSecondary,
        onTertiary = p.darkOnSecondary,
        background = DarkBg,
        onBackground = DarkTextPrimary,
        surface = DarkSurface,
        onSurface = DarkTextPrimary,
        surfaceVariant = DarkSurfaceCard,
        onSurfaceVariant = DarkTextSecondary,
        surfaceContainerLowest = DarkBg,
        surfaceContainerLow = DarkSurface,
        surfaceContainer = DarkSurfaceCard,
        surfaceContainerHigh = DarkSurfaceHigh,
        outline = DarkOutline,
        outlineVariant = DarkOutline,
        error = StatusErrorDark,
        onError = DarkOnPrimary
    )
}

@Composable
fun PalangTheme(
    themePref: ThemePref,
    colorTheme: AppColorTheme = AppColorTheme.PUMPKIN,
    content: @Composable () -> Unit
) {
    val isDark = when (themePref) {
        ThemePref.SYSTEM -> isSystemInDarkTheme()
        ThemePref.LIGHT -> false
        ThemePref.DARK -> true
    }
    val scheme = remember(isDark, colorTheme) {
        if (isDark) buildDarkColorScheme(colorTheme) else buildLightColorScheme(colorTheme)
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = PalangTypography,
        shapes = PalangShapes,
        content = content
    )
}

/**
 * Calm, distraction-free executive matte obsidian / alabaster canvas.
 * Removes busy drafting grids & crosshairs in favor of a whisper-subtle top tonal elevation.
 */
@Composable
fun LeopardBackdrop(
    isDark: Boolean,
    ambientAccent: Color? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val accent = ambientAccent ?: MaterialTheme.colorScheme.secondary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to accent.copy(alpha = if (isDark) 0.055f else 0.035f),
                        0.24f to accent.copy(alpha = if (isDark) 0.015f else 0.01f),
                        0.55f to Color.Transparent,
                        1.0f to Color.Transparent
                    )
                )
        )
        content()
    }
}

/**
 * Understated hairline border brush for square & rectangular executive panels.
 */
fun specularBorderBrush(
    isDark: Boolean,
    outline: Color,
    accent: Color? = null
): Brush {
    val top = accent?.copy(alpha = if (isDark) 0.70f else 0.62f)
        ?: outline.copy(alpha = if (isDark) 0.90f else 0.92f)
    val mid = accent?.copy(alpha = if (isDark) 0.45f else 0.40f)
        ?: outline.copy(alpha = if (isDark) 0.68f else 0.76f)
    val bottom = accent?.copy(alpha = if (isDark) 0.30f else 0.28f)
        ?: outline.copy(alpha = if (isDark) 0.50f else 0.62f)
    return Brush.verticalGradient(listOf(top, mid, bottom))
}
