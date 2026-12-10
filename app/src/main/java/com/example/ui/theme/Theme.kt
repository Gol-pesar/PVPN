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
 * Couture Silk Aurora Veil backdrop:
 * clean velvet noir / ivory pearl canvas bathed in a smooth dual-node silk aurora glow
 * and a single ultra-fine horizon halo — zero visual noise so typography shines effortlessly.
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
    val secondaryGlow = MaterialTheme.colorScheme.secondary
    val spotTint = if (isDark) LeopardSpotDark else LeopardSpotLight
    val spotAlpha = if (isDark) 0.015f else 0.026f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        // Ultra-subtle heritage texture watermark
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

            // Primary upper-center silky aurora bloom
            val topAuraCenter = Offset(w * 0.50f, h * 0.14f)
            val topAuraRadius = maxOf(w, h) * 0.68f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to glowColor.copy(alpha = if (isDark) 0.22f else 0.13f),
                    0.36f to glowColor.copy(alpha = if (isDark) 0.08f else 0.045f),
                    0.74f to glowColor.copy(alpha = if (isDark) 0.02f else 0.01f),
                    1.0f to Color.Transparent,
                    center = topAuraCenter,
                    radius = topAuraRadius
                ),
                radius = topAuraRadius,
                center = topAuraCenter
            )

            // Secondary lower-corner warm satin counter-bloom for depth
            val bottomAuraCenter = Offset(w * 0.88f, h * 0.86f)
            val bottomAuraRadius = maxOf(w, h) * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to secondaryGlow.copy(alpha = if (isDark) 0.10f else 0.07f),
                    0.50f to secondaryGlow.copy(alpha = if (isDark) 0.03f else 0.02f),
                    1.0f to Color.Transparent,
                    center = bottomAuraCenter,
                    radius = bottomAuraRadius
                ),
                radius = bottomAuraRadius,
                center = bottomAuraCenter
            )

            // Single gossamer luxury horizon arc behind the upper cockpit
            val arcCenter = Offset(w * 0.50f, h * 0.20f)
            drawCircle(
                color = glowColor.copy(alpha = if (isDark) 0.075f else 0.085f),
                radius = w * 0.62f,
                center = arcCenter,
                style = Stroke(width = 0.85.dp.toPx())
            )
        }

        // Smooth bottom anchor veil so bottom navigation floats effortlessly
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.76f to Color.Transparent,
                        1.0f to bg.copy(alpha = if (isDark) 0.90f else 0.72f)
                    )
                )
        )

        content()
    }
}

/**
 * Satin metallic top-lit hairline border for sculpted couture panels.
 */
fun specularBorderBrush(
    isDark: Boolean,
    outline: Color,
    accent: Color? = null
): Brush {
    val top = accent?.copy(alpha = if (isDark) 0.68f else 0.52f)
        ?: if (isDark) Color.White.copy(alpha = 0.16f) else outline.copy(alpha = 0.82f)
    val mid = accent?.copy(alpha = if (isDark) 0.26f else 0.24f)
        ?: outline.copy(alpha = if (isDark) 0.42f else 0.48f)
    val bottom = outline.copy(alpha = if (isDark) 0.18f else 0.28f)
    return Brush.verticalGradient(listOf(top, mid, bottom))
}
