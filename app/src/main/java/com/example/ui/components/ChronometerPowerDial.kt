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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.specularBorderBrush
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Signature Obsidian Chronometer Power Dial:
 * 60 precision radial horology ticks, status-reactive sweep/breathing rings,
 * and a sculpted metallic/obsidian central tactile medallion.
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

    val infiniteTransition = rememberInfiniteTransition(label = "chronometer_dial")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dial_sweep"
    )
    val breathAlpha by infiniteTransition.animateFloat(
        initialValue = 0.14f,
        targetValue = 0.34f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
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
        MaterialTheme.colorScheme.surfaceContainer
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(214.dp)
    ) {
        // Precision Chronometer Ring & Ambient Aura
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val maxR = minOf(w, h) / 2f

            // Soft radial glow behind the medallion
            val haloAlpha = when {
                isConnected -> breathAlpha
                isConnecting -> 0.24f
                isError -> 0.20f
                else -> if (isDark) 0.10f else 0.06f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to accentColor.copy(alpha = haloAlpha),
                    0.62f to accentColor.copy(alpha = haloAlpha * 0.35f),
                    1.0f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = maxR
                ),
                radius = maxR,
                center = Offset(cx, cy)
            )

            // 60 radial horology tick marks
            val outerTickR = maxR - 4.dp.toPx()
            val minorInnerR = outerTickR - 5.dp.toPx()
            val majorInnerR = outerTickR - 10.dp.toPx()
            val minorStroke = 1.dp.toPx()
            val majorStroke = 1.6.dp.toPx()

            for (i in 0 until 60) {
                val deg = i * 6f - 90f
                val rad = deg * (PI / 180.0)
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val isMajor = i % 5 == 0
                val innerR = if (isMajor) majorInnerR else minorInnerR

                val tickColor = when {
                    isConnected -> accentColor.copy(alpha = if (isMajor) 0.78f else 0.34f)
                    isConnecting -> {
                        val normDeg = ((i * 6f) - sweepAngle + 360f) % 360f
                        val lit = normDeg > 250f
                        if (lit) accentColor.copy(alpha = if (isMajor) 0.90f else 0.55f)
                        else outlineColor.copy(alpha = if (isMajor) 0.45f else 0.22f)
                    }
                    isError -> accentColor.copy(alpha = if (isMajor) 0.65f else 0.26f)
                    else -> outlineColor.copy(alpha = if (isMajor) 0.58f else 0.25f)
                }

                drawLine(
                    color = tickColor,
                    start = Offset(cx + cosA * innerR, cy + sinA * innerR),
                    end = Offset(cx + cosA * outerTickR, cy + sinA * outerTickR),
                    strokeWidth = if (isMajor) majorStroke else minorStroke,
                    cap = StrokeCap.Round
                )
            }

            // Inner precision orbital track
            val trackR = majorInnerR - 10.dp.toPx()
            val trackRectTopLeft = Offset(cx - trackR, cy - trackR)
            val trackSize = Size(trackR * 2f, trackR * 2f)

            drawCircle(
                color = outlineColor.copy(alpha = if (isDark) 0.30f else 0.38f),
                radius = trackR,
                center = Offset(cx, cy),
                style = Stroke(width = 1.5.dp.toPx())
            )

            if (isConnected) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.0f to accentColor.copy(alpha = 0.92f),
                        0.5f to accentColor.copy(alpha = 0.45f),
                        1.0f to accentColor.copy(alpha = 0.92f),
                        center = Offset(cx, cy)
                    ),
                    radius = trackR,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.4.dp.toPx())
                )
            } else if (isConnecting) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.75f to accentColor.copy(alpha = 0.35f),
                        1.0f to accentColor,
                        center = Offset(cx, cy)
                    ),
                    startAngle = sweepAngle - 90f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = trackRectTopLeft,
                    size = trackSize,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        // Sculpted Tactile Center Medallion
        val medallionBorder = specularBorderBrush(
            isDark = isDark,
            outline = outlineColor,
            accent = if (isConnected || isConnecting || isError) accentColor else null
        )
        val interactionSource = remember { MutableInteractionSource() }

        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(if (isConnected) 1.6.dp else 1.2.dp, medallionBorder),
            shadowElevation = if (isDark) 14.dp else 8.dp,
            modifier = Modifier
                .size(134.dp)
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
                                    isConnected -> if (isDark) 0.22f else 0.14f
                                    isConnecting -> if (isDark) 0.16f else 0.10f
                                    else -> if (isDark) 0.08f else 0.04f
                                }
                            ),
                            1.0f to Color.Transparent
                        )
                    )
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(34.dp),
                            strokeWidth = 2.8.dp,
                            color = accentColor
                        )
                    } else {
                        Icon(
                            imageVector = if (isConnected) Icons.Filled.Shield else Icons.Filled.PowerSettingsNew,
                            contentDescription = if (isConnected) strings.disconnectAction else strings.connectAction,
                            tint = accentColor,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = when {
                            isConnected -> strings.disconnectAction
                            isConnecting -> strings.cancelConnectAction
                            else -> strings.connectAction
                        },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp
                        ),
                        color = if (isConnected || isConnecting) accentColor else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
