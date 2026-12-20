package com.example.ui.theme

import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppColorTheme
import com.example.model.ThemePref

/**
 * Classic rounded Material 3 shapes for PalaNG.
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
 * Restored Classic Atmospheric PalaNG Leopard Backdrop:
 * Combines the original PalaNG ambient artwork and subtle leopard-spot silhouette texture
 * with a deep rich vignette scrim and radiant status aura glow at the top.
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
        // 1. Original PalaNG atmospheric background artwork
        Image(
            painter = painterResource(id = R.drawable.img_leopard_bg_v2_1795800440704),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (isDark) 0.18f else 0.08f)
        )

        // 2. Signature subtle leopard-spot texture veil
        Image(
            painter = painterResource(id = R.drawable.img_leopard_pattern_mask),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (isDark) 0.065f else 0.045f)
        )

        // 3. Protective vignette scrim so cards and typography stay razor-sharp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to bg.copy(alpha = if (isDark) 0.62f else 0.72f),
                        0.38f to bg.copy(alpha = if (isDark) 0.78f else 0.85f),
                        0.75f to bg.copy(alpha = if (isDark) 0.90f else 0.94f),
                        1.0f to bg.copy(alpha = if (isDark) 0.96f else 0.98f)
                    )
                )
        )

        // 4. Radiant top status aura glow
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0.0f to accent.copy(alpha = if (isDark) 0.24f else 0.14f),
                        0.38f to accent.copy(alpha = if (isDark) 0.09f else 0.05f),
                        0.72f to Color.Transparent,
                        center = Offset(540f, 260f),
                        radius = 860f
                    )
                )
        )

        content()
    }
}

/**
 * Luminous specular border brush for classic rounded PalaNG glassmorphic cards.
 */
fun specularBorderBrush(
    isDark: Boolean,
    outline: Color,
    accent: Color? = null
): Brush {
    val top = accent?.copy(alpha = if (isDark) 0.72f else 0.62f)
        ?: if (isDark) Color.White.copy(alpha = 0.16f) else outline.copy(alpha = 0.92f)
    val mid = accent?.copy(alpha = if (isDark) 0.38f else 0.34f)
        ?: outline.copy(alpha = if (isDark) 0.60f else 0.70f)
    val bottom = accent?.copy(alpha = if (isDark) 0.20f else 0.20f)
        ?: outline.copy(alpha = if (isDark) 0.34f else 0.48f)
    return Brush.verticalGradient(listOf(top, mid, bottom))
}
