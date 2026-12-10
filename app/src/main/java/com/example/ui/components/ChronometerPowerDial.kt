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
import androidx.compose.material3.CircularProgressIndicator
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
import com.example.ui.theme.specularBorderBrush
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Couture Diamond-Bezel Orbital Power Core:
 * silky breathing aurora halo, 12 minimalist cardinal watchmaker indices,
 * luminous orbital energy ring, and a sculpted satin-glass power medallion.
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

    val infiniteTransition = rememberInfiniteTransition(label = "couture_power_core")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1750, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "core_sweep"
    )
    val breathAlpha by infiniteTransition.animateFloat(
        initialValue = 0.18f,
        targetValue = 0.40f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "core_breath"
    )
    val pulseRadiusFactor by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "core_pulse_r"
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
        MaterialTheme.colorScheme.surfaceContainer
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(216.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val maxR = minOf(w, h) / 2f

            // Silky layered ambient halo
            val haloAlpha = when {
                isConnected -> breathAlpha
                isConnecting -> 0.28f
                isError -> 0.22f
                else -> if (isDark) 0.12f else 0.08f
            }
            val haloRadius = if (isConnected) maxR * pulseRadiusFactor else maxR * 0.96f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to accentColor.copy(alpha = haloAlpha),
                    0.56f to accentColor.copy(alpha = haloAlpha * 0.36f),
                    1.0f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = Offset(cx, cy)
            )

            // Outer gossamer bezel ring
            val outerRingR = maxR - 8.dp.toPx()
            drawCircle(
                color = if (isConnected) {
                    accentColor.copy(alpha = 0.28f)
                } else {
                    outlineColor.copy(alpha = if (isDark) 0.38f else 0.45f)
                },
                radius = outerRingR,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx())
            )

            // 12 minimalist watchmaker diamond indices around outer bezel
            val indexOuter = outerRingR + 3.dp.toPx()
            val indexInner = outerRingR - 3.dp.toPx()
            for (i in 0 until 12) {
                val deg = i * 30f - 90f
                val rad = deg * (PI / 180.0)
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val isCardinal = i % 3 == 0
                val dotColor = when {
                    isConnected -> accentColor.copy(alpha = if (isCardinal) 0.92f else 0.48f)
                    isConnecting -> {
                        val normDeg = ((i * 30f) - sweepAngle + 360f) % 360f
                        if (normDeg > 235f) accentColor.copy(alpha = 0.92f)
                        else outlineColor.copy(alpha = 0.35f)
                    }
                    isError -> accentColor.copy(alpha = if (isCardinal) 0.72f else 0.35f)
                    else -> outlineColor.copy(alpha = if (isCardinal) 0.68f else 0.32f)
                }
                if (isCardinal) {
                    drawLine(
                        color = dotColor,
                        start = Offset(cx + cosA * indexInner, cy + sinA * indexInner),
                        end = Offset(cx + cosA * indexOuter, cy + sinA * indexOuter),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                } else {
                    drawCircle(
                        color = dotColor,
                        radius = 1.5.dp.toPx(),
                        center = Offset(cx + cosA * outerRingR, cy + sinA * outerRingR)
                    )
                }
            }

            // Inner precision energy ring
            val trackR = outerRingR - 14.dp.toPx()
            val trackTopLeft = Offset(cx - trackR, cy - trackR)
            val trackSize = Size(trackR * 2f, trackR * 2f)

            drawCircle(
                color = outlineColor.copy(alpha = if (isDark) 0.30f else 0.36f),
                radius = trackR,
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx())
            )

            if (isConnected) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.0f to accentColor,
                        0.5f to accentColor.copy(alpha = 0.50f),
                        1.0f to accentColor,
                        center = Offset(cx, cy)
                    ),
                    radius = trackR,
                    center = Offset(cx, cy),
                    style = Stroke(width = 3.dp.toPx())
                )
            } else if (isConnecting) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.72f to accentColor.copy(alpha = 0.38f),
                        1.0f to accentColor,
                        center = Offset(cx, cy)
                    ),
                    startAngle = sweepAngle - 90f,
                    sweepAngle = 135f,
                    useCenter = false,
                    topLeft = trackTopLeft,
                    size = trackSize,
                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                )
            } else if (isError) {
                drawCircle(
                    color = accentColor.copy(alpha = 0.55f),
                    radius = trackR,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.2.dp.toPx())
                )
            }
        }

        // Sculpted Satin-Glass Medallion Button
        val medallionBorder = specularBorderBrush(
            isDark = isDark,
            outline = outlineColor,
            accent = if (isConnected || isConnecting || isError) accentColor else MaterialTheme.colorScheme.secondary
        )
        val interactionSource = remember { MutableInteractionSource() }

        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(if (isConnected) 1.8.dp else 1.25.dp, medallionBorder),
            shadowElevation = if (isDark) 18.dp else 10.dp,
            modifier = Modifier
                .size(144.dp)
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
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(surfaceTop, surfaceBottom)
                        )
                    )
                    .background(
                        Brush.radialGradient(
                            0.0f to accentColor.copy(
                                alpha = when {
                                    isConnected -> if (isDark) 0.25f else 0.16f
                                    isConnecting -> if (isDark) 0.18f else 0.12f
                                    else -> if (isDark) 0.09f else 0.05f
                                }
                            ),
                            1.0f to Color.Transparent
                        )
                    )
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 3.dp,
                            color = accentColor
                        )
                    } else {
                        Icon(
                            imageVector = if (isConnected) Icons.Filled.Shield else Icons.Filled.PowerSettingsNew,
                            contentDescription = if (isConnected) strings.disconnectAction else strings.connectAction,
                            tint = accentColor,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when {
                            isConnected -> strings.disconnectAction
                            isConnecting -> strings.cancelConnectAction
                            else -> strings.connectAction
                        },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = if (isConnected || isConnecting) accentColor else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
