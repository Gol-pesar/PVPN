package com.example.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R

@Immutable
data class PalaNgColors(
    val isDark: Boolean,
    val cardBg: Color,
    val cardElevated: Color,
    val cardBorder: Color,
    val pumpkin: Color,
    val pumpkinText: Color,
    val pumpkinContainer: Color,
    val pumpkinBorder: Color,
    val connected: Color,
    val connectedBg: Color,
    val connecting: Color,
    val error: Color,
    val errorBg: Color,
    val info: Color,
    val textMuted: Color,
    val terminalBg: Color,
    val navBarBg: Color
)

private val LightPalaNgExtended = PalaNgColors(
    isDark = false,
    cardBg = LightCardSurface,
    cardElevated = LightCardElevated,
    cardBorder = LightBorder,
    pumpkin = PumpkinPrimary,
    pumpkinText = PumpkinTextLight,
    pumpkinContainer = PumpkinContainerLight,
    pumpkinBorder = PumpkinBorderLight,
    connected = StatusConnectedLight,
    connectedBg = StatusConnectedBgLight,
    connecting = StatusConnectingLight,
    error = StatusErrorLight,
    errorBg = StatusErrorBgLight,
    info = StatusInfoLight,
    textMuted = LightTextMuted,
    terminalBg = LightTerminalBg,
    navBarBg = Color(0xFAFFFFFF)
)

private val DarkPalaNgExtended = PalaNgColors(
    isDark = true,
    cardBg = DarkCardSurface,
    cardElevated = DarkCardElevated,
    cardBorder = DarkBorder,
    pumpkin = PumpkinBright,
    pumpkinText = PumpkinBright,
    pumpkinContainer = PumpkinContainerDark,
    pumpkinBorder = Color(0xFF6B4212),
    connected = StatusConnectedDark,
    connectedBg = StatusConnectedBgDark,
    connecting = StatusConnectingDark,
    error = StatusErrorDark,
    errorBg = StatusErrorBgDark,
    info = StatusInfoDark,
    textMuted = DarkTextMuted,
    terminalBg = DarkTerminalBg,
    navBarBg = Color(0xF5121720)
)

val LocalPalaNgColors = staticCompositionLocalOf { LightPalaNgExtended }

private val PalaNgLightColorScheme = lightColorScheme(
    primary = PumpkinPrimary,
    onPrimary = Color(0xFF1A0F00),
    primaryContainer = PumpkinContainerLight,
    onPrimaryContainer = PumpkinTextLight,
    secondary = PumpkinDeep,
    onSecondary = Color.White,
    secondaryContainer = PumpkinContainerLight,
    onSecondaryContainer = PumpkinTextLight,
    tertiary = StatusInfoLight,
    onTertiary = Color.White,
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightCardSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightCardElevated,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightBg,
    surfaceContainerLow = LightCardElevated,
    surfaceContainer = LightCardHigh,
    surfaceContainerHigh = LightCardHigh,
    outline = LightBorder,
    outlineVariant = LightBorder,
    error = StatusErrorLight,
    onError = Color.White,
    errorContainer = StatusErrorBgLight,
    onErrorContainer = StatusErrorLight
)

private val PalaNgDarkColorScheme = darkColorScheme(
    primary = PumpkinBright,
    onPrimary = Color(0xFF1A0E00),
    primaryContainer = PumpkinContainerDark,
    onPrimaryContainer = PumpkinBright,
    secondary = StatusConnectedDark,
    onSecondary = DarkBg,
    secondaryContainer = StatusConnectedBgDark,
    onSecondaryContainer = StatusConnectedDark,
    tertiary = StatusInfoDark,
    onTertiary = DarkBg,
    background = DarkBg,
    onBackground = DarkTextPrimary,
    surface = DarkCardSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkCardElevated,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkBg,
    surfaceContainerLow = DarkCardSurface,
    surfaceContainer = DarkCardElevated,
    surfaceContainerHigh = DarkCardHigh,
    outline = DarkBorder,
    outlineVariant = DarkBorder,
    error = StatusErrorDark,
    onError = DarkBg,
    errorContainer = StatusErrorBgDark,
    onErrorContainer = StatusErrorDark
)

private val PalaNgShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun PalaNgTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) PalaNgDarkColorScheme else PalaNgLightColorScheme
    val extended = if (darkTheme) DarkPalaNgExtended else LightPalaNgExtended

    CompositionLocalProvider(LocalPalaNgColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = TwilightTypography,
            shapes = PalaNgShapes,
            content = content
        )
    }
}

/**
 * Renders the realistic gray leopard spots pattern over the app canvas.
 * - In Light Mode: crisp white base with gray leopard rosettes at balanced opacity.
 * - In Dark Mode: deep obsidian base with inverted subtle charcoal-gray rosettes so text stays ultra-clear.
 */
@Composable
fun LeopardPatternBackground(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val invertMatrix = ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (isDark) DarkBg else LightBg)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_leopard_bg_v2_1795800440704),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = if (isDark) 0.16f else 0.72f,
            colorFilter = if (isDark) ColorFilter.colorMatrix(invertMatrix) else null,
            modifier = Modifier.fillMaxSize()
        )
    }
}
