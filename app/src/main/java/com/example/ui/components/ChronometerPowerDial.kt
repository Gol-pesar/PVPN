package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.specularBorderBrush
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Classic Circular PalaNG Chronometer Power Dial:
 * Orbital bezel ticks, smooth connecting sweep arc, breathing connected glow halo,
 * and a tactile circular center power button.
 */
@Composable
fun ChronometerPowerDial(
    isDark: Boolean,
    vpnState: VpnState,
    accentColor: Color,
    strings: AppStrings,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isConnected = vpnState is VpnState.Connected
    val isConnecting = vpnState is VpnState.Connecting
    val isError = vpnState is VpnState.Error

    val infiniteTransition = rememberInfiniteTransition(label = "classic_power_dial")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dial_sweep"
    )
    val breath by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dial_breath"
    )

    val outlineColor = MaterialTheme.colorScheme.outline
    val surfaceTop = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surface
    }
    val surfaceBottom = if (isDark) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(214.dp)
    ) {
        // Soft ambient halo + circular orbital bezel ticks + progress arc
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f

            // Multi-layer ambient radial glow behind the dial
            val glowAlpha = when {
                isConnected -> if (isDark) 0.24f + breath * 0.16f else 0.16f + breath * 0.10f
                isConnecting -> if (isDark) 0.24f else 0.16f
                isError -> if (isDark) 0.20f else 0.12f
                else -> if (isDark) 0.11f else 0.06f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = glowAlpha),
                        accentColor.copy(alpha = glowAlpha * 0.42f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxRadius
                ),
                radius = maxRadius,
                center = center
            )

            // Expanding subtle breathing ring when connected
            if (isConnected) {
                val pulseRadius = maxRadius - 20.dp.toPx() + breath * 14.dp.toPx()
                drawCircle(
                    color = accentColor.copy(alpha = (1f - breath) * 0.38f),
                    radius = pulseRadius,
                    center = center,
                    style = Stroke(width = 1.6.dp.toPx())
                )
            }

            // 48 precision bezel ticks
            val outerTickR = maxRadius - 6.dp.toPx()
            val innerMinorR = outerTickR - 5.dp.toPx()
            val innerMajorR = outerTickR - 9.5.dp.toPx()
            val tickCount = 48
            for (i in 0 until tickCount) {
                val angleRad = (i * (360.0 / tickCount) - 90.0) * (PI / 180.0)
                val isMajor = i % 4 == 0
                val innerR = if (isMajor) innerMajorR else innerMinorR
                val tickColor = when {
                    isConnected -> accentColor.copy(alpha = if (isMajor) 0.84f else 0.38f)
                    isConnecting -> accentColor.copy(alpha = if (isMajor) 0.68f else 0.26f)
                    isError -> accentColor.copy(alpha = if (isMajor) 0.65f else 0.26f)
                    else -> outlineColor.copy(alpha = if (isMajor) 0.78f else 0.40f)
                }
                val start = Offset(
                    x = center.x + (cos(angleRad) * innerR).toFloat(),
                    y = center.y + (sin(angleRad) * innerR).toFloat()
                )
                val end = Offset(
                    x = center.x + (cos(angleRad) * outerTickR).toFloat(),
                    y = center.y + (sin(angleRad) * outerTickR).toFloat()
                )
                drawLine(
                    color = tickColor,
                    start = start,
                    end = end,
                    strokeWidth = if (isMajor) 2.2.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Inner orbital track ring
            val ringRadius = maxRadius - 22.dp.toPx()
            val ringTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
            val ringSize = Size(ringRadius * 2f, ringRadius * 2f)
            drawCircle(
                color = outlineColor.copy(alpha = if (isDark) 0.46f else 0.54f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            when {
                isConnected -> {
                    drawCircle(
                        color = accentColor.copy(alpha = 0.65f + breath * 0.35f),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = 3.5.dp.toPx())
                    )
                }

                isConnecting -> {
                    drawArc(
                        color = accentColor,
                        startAngle = sweepAngle - 90f,
                        sweepAngle = 115f,
                        useCenter = false,
                        topLeft = ringTopLeft,
                        size = ringSize,
                        style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = accentColor.copy(alpha = 0.40f),
                        startAngle = sweepAngle + 90f,
                        sweepAngle = 55f,
                        useCenter = false,
                        topLeft = ringTopLeft,
                        size = ringSize,
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                isError -> {
                    drawCircle(
                        color = accentColor.copy(alpha = 0.78f),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = 2.8.dp.toPx())
                    )
                }
            }
        }

        // Tactile luminous circular center orb (146.dp)
        val buttonBorder = specularBorderBrush(
            isDark = isDark,
            outline = outlineColor,
            accent = if (isConnected || isConnecting || isError) accentColor else MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
        )
        val interactionSource = remember { MutableInteractionSource() }

        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(if (isConnected) 2.2.dp else 1.5.dp, buttonBorder),
            shadowElevation = if (isDark) 14.dp else 8.dp,
            modifier = Modifier
                .size(146.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = accentColor),
                    role = Role.Button,
                    onClick = onClick
                )
                .testTag("vpn_connect_button")
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(surfaceTop, surfaceBottom)))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(
                                    alpha = when {
                                        isConnected -> if (isDark) 0.28f else 0.18f
                                        isConnecting -> if (isDark) 0.22f else 0.14f
                                        isError -> if (isDark) 0.18f else 0.12f
                                        else -> if (isDark) 0.12f else 0.06f
                                    }
                                ),
                                Color.Transparent
                            )
                        )
                    )
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = if (isDark) 0.10f else 0.35f),
                            0.42f to Color.Transparent,
                            1.0f to Color.Transparent
                        )
                    )
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = if (isConnected) Icons.Filled.Shield else Icons.Filled.PowerSettingsNew,
                        contentDescription = if (isConnected) strings.disconnectAction else strings.connectAction,
                        tint = if (isConnected || isConnecting || isError) accentColor else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(38.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when {
                            isConnected -> strings.disconnectAction
                            isConnecting -> strings.cancelConnectAction
                            else -> strings.connectAction
                        },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        ),
                        color = if (isConnected || isConnecting) accentColor else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            isConnected -> "PROTECTED"
                            isConnecting -> "CONNECTING"
                            isError -> "RETRY"
                            else -> "READY"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFont,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        ),
                        color = if (isConnected || isConnecting || isError) {
                            accentColor.copy(alpha = 0.85f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                        }
                    )
                }
            }
        }
    }
}
