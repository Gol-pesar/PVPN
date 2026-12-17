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
 * Crisp architectural square & rectangular shapes applied globally across Material 3 components
 * (Buttons, OutlinedTextFields, Dialogs, Cards, FilterChips, Sheets).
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
 * PALANG MONOLITH Architectural Blueprint Square Grid Backdrop:
 * crisp orthogonal square drafting matrix + clean top linear light wash + subtle corner framing ticks.
 * Zero circular blobs, zero round arcs — pure rectangular Swiss-industrial geometry.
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
    val gridColor = MaterialTheme.colorScheme.outline

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        // Linear architectural top light wash (strictly rectangular gradient, no circular blobs)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to accent.copy(alpha = if (isDark) 0.11f else 0.07f),
                        0.28f to accent.copy(alpha = if (isDark) 0.03f else 0.02f),
                        0.60f to Color.Transparent,
                        1.0f to Color.Transparent
                    )
                )
        )

        // Precision orthogonal square drafting grid
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val stepPx = 32.dp.toPx()
            val minorColor = gridColor.copy(alpha = if (isDark) 0.16f else 0.24f)
            val majorColor = gridColor.copy(alpha = if (isDark) 0.30f else 0.38f)
            val thinStroke = 0.65.dp.toPx()
            val majorStroke = 0.9.dp.toPx()

            var col = 0
            var x = 0f
            while (x <= w) {
                val isMajor = col % 4 == 0
                drawLine(
                    color = if (isMajor) majorColor else minorColor,
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = if (isMajor) majorStroke else thinStroke
                )
                x += stepPx
                col++
            }

            var row = 0
            var y = 0f
            while (y <= h) {
                val isMajor = row % 4 == 0
                drawLine(
                    color = if (isMajor) majorColor else minorColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = if (isMajor) majorStroke else thinStroke
                )
                y += stepPx
                row++
            }

            // Crisp architectural accent crosshair ticks at major grid intersections in upper viewport
            val tickLen = 3.5.dp.toPx()
            val tickColor = accent.copy(alpha = if (isDark) 0.30f else 0.24f)
            val majorStep = stepPx * 4f
            var gx = majorStep
            while (gx < w) {
                var gy = majorStep
                while (gy < h * 0.42f) {
                    drawLine(
                        color = tickColor,
                        start = Offset(gx - tickLen, gy),
                        end = Offset(gx + tickLen, gy),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = tickColor,
                        start = Offset(gx, gy - tickLen),
                        end = Offset(gx, gy + tickLen),
                        strokeWidth = 1.dp.toPx()
                    )
                    gy += majorStep
                }
                gx += majorStep
            }
        }

        // Subtle bottom grounding fade for the rectangular bottom bar
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.80f to Color.Transparent,
                        1.0f to bg.copy(alpha = if (isDark) 0.92f else 0.78f)
                    )
                )
        )

        content()
    }
}

/**
 * Crisp machined-edge vertical border gradient for square & rectangular Monolith panels.
 */
fun specularBorderBrush(
    isDark: Boolean,
    outline: Color,
    accent: Color? = null
): Brush {
    val top = accent?.copy(alpha = if (isDark) 0.85f else 0.72f)
        ?: if (isDark) outline.copy(alpha = 0.95f) else outline.copy(alpha = 0.95f)
    val mid = accent?.copy(alpha = if (isDark) 0.55f else 0.48f)
        ?: outline.copy(alpha = if (isDark) 0.72f else 0.78f)
    val bottom = accent?.copy(alpha = if (isDark) 0.38f else 0.34f)
        ?: outline.copy(alpha = if (isDark) 0.52f else 0.62f)
    return Brush.verticalGradient(listOf(top, mid, bottom))
}
