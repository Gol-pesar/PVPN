package com.example.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppColorTheme
import com.example.model.ThemePref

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
        content = content
    )
}

/**
 * Signature Architectural Carbon & Orbital Signal atmospheric backdrop:
 * subtle concentric telemetry rings + micro dot-matrix coordinates + status-reactive upper aurora +
 * heritage leopard texture watermark + anchored bottom vignette.
 */
@Composable
fun LeopardBackdrop(
    isDark: Boolean,
    ambientAccent: Color? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val glowColor = ambientAccent ?: MaterialTheme.colorScheme.secondary
    val dotColor = if (isDark) LeopardSpotDark.copy(alpha = 0.20f) else LeopardSpotLight.copy(alpha = 0.22f)
    val ringColor = if (isDark) glowColor.copy(alpha = 0.08f) else glowColor.copy(alpha = 0.09f)
    val spotTint = if (isDark) LeopardSpotDark else LeopardSpotLight
    val spotAlpha = if (isDark) 0.02f else 0.036f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_leopard_pattern_mask),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = spotAlpha,
            colorFilter = ColorFilter.tint(spotTint),
            modifier = Modifier.fillMaxSize()
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val auraCenter = Offset(w * 0.5f, h * 0.22f)
            val auraRadius = maxOf(w, h) * 0.65f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to glowColor.copy(alpha = if (isDark) 0.18f else 0.12f),
                    0.38f to glowColor.copy(alpha = if (isDark) 0.06f else 0.035f),
                    1.0f to Color.Transparent,
                    center = auraCenter,
                    radius = auraRadius
                ),
                radius = auraRadius,
                center = auraCenter
            )

            // Architectural orbital contour rings centered near upper cockpit
            val strokePx = 0.9.dp.toPx()
            val ringRadii = listOf(w * 0.34f, w * 0.54f, w * 0.78f)
            ringRadii.forEachIndexed { idx, r ->
                drawCircle(
                    color = ringColor.copy(alpha = ringColor.alpha * (1f - idx * 0.24f)),
                    radius = r,
                    center = auraCenter,
                    style = Stroke(width = strokePx)
                )
            }

            // Fine coordinate micro-dots
            val stepPx = 30.dp.toPx()
            val dotRadius = 0.8.dp.toPx()
            var y = stepPx * 0.5f
            while (y < h) {
                val yFactor = (1f - (y / h) * 0.6f).coerceIn(0.2f, 1f)
                val rowColor = dotColor.copy(alpha = dotColor.alpha * yFactor)
                var x = stepPx * 0.5f
                while (x < w) {
                    drawCircle(
                        color = rowColor,
                        radius = dotRadius,
                        center = Offset(x, y)
                    )
                    x += stepPx
                }
                y += stepPx
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.0f to bg.copy(alpha = if (isDark) 0.94f else 0.78f)
                    )
                )
        )

        content()
    }
}

/**
 * Top-lit specular metallic hairline border for sculpted stealth panels.
 */
fun specularBorderBrush(
    isDark: Boolean,
    outline: Color,
    accent: Color? = null
): Brush {
    val top = accent?.copy(alpha = if (isDark) 0.55f else 0.45f)
        ?: if (isDark) Color.White.copy(alpha = 0.14f) else outline.copy(alpha = 0.78f)
    val mid = outline.copy(alpha = if (isDark) 0.36f else 0.42f)
    val bottom = outline.copy(alpha = if (isDark) 0.16f else 0.24f)
    return Brush.verticalGradient(listOf(top, mid, bottom))
}
