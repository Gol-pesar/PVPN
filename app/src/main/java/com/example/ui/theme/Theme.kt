package com.example.ui.theme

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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

@Composable
fun LeopardBackdrop(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val spotTint = if (isDark) LeopardSpotDark else LeopardSpotLight
    val spotAlpha = if (isDark) 0.08f else 0.18f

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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            bg.copy(alpha = if (isDark) 0.62f else 0.34f),
                            Color.Transparent,
                            bg.copy(alpha = if (isDark) 0.78f else 0.42f)
                        )
                    )
                )
        )
        content()
    }
}
