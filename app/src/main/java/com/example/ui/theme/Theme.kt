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
 * Signature Obsidian Stealth / Architectural Titanium atmospheric backdrop:
 * precision dot-matrix instrument grid + dynamic status-reactive radial halo +
 * whisper-subtle brand texture + top/bottom depth vignette.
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
    val dotColor = if (isDark) LeopardSpotDark.copy(alpha = 0.22f) else LeopardSpotLight.copy(alpha = 0.26f)
    val spotTint = if (isDark) LeopardSpotDark else LeopardSpotLight
    val spotAlpha = if (isDark) 0.024f else 0.045f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        // Ultra-subtle heritage leopard texture watermark
        Image(
            painter = painterResource(id = R.drawable.img_leopard_pattern_mask),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = spotAlpha,
            colorFilter = ColorFilter.tint(spotTint),
            modifier = Modifier.fillMaxSize()
        )

        // Architectural dot-matrix grid + soft radial aura behind upper cockpit
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Status-reactive radial aurora focused behind top-center dial zone
            val auraCenter = Offset(w * 0.5f, h * 0.24f)
            val auraRadius = maxOf(w, h) * 0.62f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to glowColor.copy(alpha = if (isDark) 0.16f else 0.10f),
                    0.42f to glowColor.copy(alpha = if (isDark) 0.055f else 0.03f),
                    1.0f to Color.Transparent,
                    center = auraCenter,
                    radius = auraRadius
                ),
                radius = auraRadius,
                center = auraCenter
            )

            // Precision micro dot-matrix grid
            val stepPx = 28.dp.toPx()
            val dotRadius = 0.85.dp.toPx()
            var y = stepPx * 0.5f
            while (y < h) {
                // Fade grid gently toward bottom for calm depth
                val yFactor = (1f - (y / h) * 0.55f).coerceIn(0.25f, 1f)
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

        // Restrained bottom vignette to anchor floating dock
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.68f to Color.Transparent,
                        1.0f to bg.copy(alpha = if (isDark) 0.92f else 0.72f)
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
    val top = accent?.copy(alpha = if (isDark) 0.50f else 0.42f)
        ?: if (isDark) Color.White.copy(alpha = 0.13f) else outline.copy(alpha = 0.75f)
    val mid = outline.copy(alpha = if (isDark) 0.36f else 0.42f)
    val bottom = outline.copy(alpha = if (isDark) 0.16f else 0.24f)
    return Brush.verticalGradient(listOf(top, mid, bottom))
}
