package com.example.ui.theme

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.AppColorTheme
import com.example.model.ThemePref

/**
 * Refined rounded Material 3 shapes for PalaNG.
 */
val PalangShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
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
 * Clean Atmospheric Luminous Backdrop (zero animal imagery):
 * Renders a velvet gradient canvas with adaptive proportional aurora glows
 * that respond dynamically to screen dimensions and active theme/VPN accent.
 */
@Composable
fun LeopardBackdrop(
    isDark: Boolean,
    ambientAccent: Color? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val surfaceLow = MaterialTheme.colorScheme.surface
    val accent = ambientAccent ?: MaterialTheme.colorScheme.secondary
    val primary = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to if (isDark) surfaceLow else bg,
                    0.35f to bg,
                    1.0f to bg
                )
            )
    ) {
        // Dynamic proportional luminous aurora mesh (scales cleanly on phones, foldables, tablets)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = size.minDimension.coerceAtLeast(1f)
            val topCenter = Offset(size.width * 0.50f, size.height * 0.14f)
            val topRadius = minDim * 0.95f

            // 1. Primary top-center luminous halo
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to accent.copy(alpha = if (isDark) 0.24f else 0.14f),
                    0.36f to accent.copy(alpha = if (isDark) 0.10f else 0.055f),
                    0.75f to Color.Transparent,
                    center = topCenter,
                    radius = topRadius
                ),
                radius = topRadius,
                center = topCenter
            )

            // 2. Subtle warm/cool upper-corner ambient bloom
            val sideCenter = Offset(size.width * 0.88f, size.height * 0.42f)
            val sideRadius = minDim * 0.72f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to primary.copy(alpha = if (isDark) 0.11f else 0.065f),
                    0.48f to primary.copy(alpha = if (isDark) 0.035f else 0.02f),
                    1.0f to Color.Transparent,
                    center = sideCenter,
                    radius = sideRadius
                ),
                radius = sideRadius,
                center = sideCenter
            )

            // 3. Soft bottom-start counter balance glow
            val bottomCenter = Offset(size.width * 0.12f, size.height * 0.84f)
            val bottomRadius = minDim * 0.78f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to accent.copy(alpha = if (isDark) 0.09f else 0.05f),
                    0.50f to Color.Transparent,
                    center = bottomCenter,
                    radius = bottomRadius
                ),
                radius = bottomRadius,
                center = bottomCenter
            )
        }

        // Subtle vertical depth sheen so glass cards pop cleanly
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to accent.copy(alpha = if (isDark) 0.05f else 0.03f),
                        0.28f to Color.Transparent,
                        0.82f to Color.Transparent,
                        1.0f to bg.copy(alpha = if (isDark) 0.55f else 0.35f)
                    )
                )
        )

        content()
    }
}

/**
 * Luminous specular border brush for refined glassmorphic PalaNG cards.
 */
fun specularBorderBrush(
    isDark: Boolean,
    outline: Color,
    accent: Color? = null
): Brush {
    val top = accent?.copy(alpha = if (isDark) 0.78f else 0.66f)
        ?: if (isDark) Color.White.copy(alpha = 0.18f) else outline.copy(alpha = 0.92f)
    val mid = accent?.copy(alpha = if (isDark) 0.40f else 0.36f)
        ?: outline.copy(alpha = if (isDark) 0.62f else 0.70f)
    val bottom = accent?.copy(alpha = if (isDark) 0.22f else 0.20f)
        ?: outline.copy(alpha = if (isDark) 0.34f else 0.48f)
    return Brush.verticalGradient(listOf(top, mid, bottom))
}
