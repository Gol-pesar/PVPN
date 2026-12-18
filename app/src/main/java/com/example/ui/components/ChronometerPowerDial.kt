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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.drawscope.DrawScope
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

/**
 * PALANG EXECUTIVE MONOLITH Square Power Control:
 * Clean, understated machined square slab framed by hairline L-brackets and a restrained
 * perimeter indicator — authoritative, calm, and completely free of visual clutter.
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

    val infiniteTransition = rememberInfiniteTransition(label = "monolith_power_core")
    val perimeterProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "square_perimeter_trace"
    )
    val breathAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "square_breath"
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
        modifier = modifier.size(182.dp)
    ) {
        // Minimal precision square frame + 4 corner L-brackets
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pad = 4.dp.toPx()
            val bracketLen = 14.dp.toPx()
            val bracketStroke = 1.6.dp.toPx()

            val bracketColor = when {
                isConnected || isConnecting || isError -> accentColor.copy(alpha = 0.85f)
                else -> outlineColor.copy(alpha = if (isDark) 0.72f else 0.85f)
            }
            drawCornerBrackets(
                left = pad,
                top = pad,
                right = w - pad,
                bottom = h - pad,
                length = bracketLen,
                color = bracketColor,
                strokeWidth = bracketStroke
            )

            val trackInset = 13.dp.toPx()
            val trackRectSize = Size(w - trackInset * 2f, h - trackInset * 2f)
            drawRect(
                color = outlineColor.copy(alpha = if (isDark) 0.35f else 0.45f),
                topLeft = Offset(trackInset, trackInset),
                size = trackRectSize,
                style = Stroke(width = 1.dp.toPx())
            )

            if (isConnected) {
                drawRect(
                    color = accentColor.copy(alpha = 0.45f + breathAlpha * 0.45f),
                    topLeft = Offset(trackInset, trackInset),
                    size = trackRectSize,
                    style = Stroke(width = 2.dp.toPx())
                )
            } else if (isConnecting) {
                drawSquarePerimeterSegment(
                    left = trackInset,
                    top = trackInset,
                    right = w - trackInset,
                    bottom = h - trackInset,
                    startFraction = perimeterProgress,
                    lengthFraction = 0.28f,
                    color = accentColor,
                    strokeWidth = 2.4.dp.toPx()
                )
            } else if (isError) {
                drawRect(
                    color = accentColor.copy(alpha = 0.70f),
                    topLeft = Offset(trackInset, trackInset),
                    size = trackRectSize,
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }
        }

        // Inner Square Monolith Button (142.dp × 142.dp)
        val slabShape = RoundedCornerShape(4.dp)
        val slabBorder = specularBorderBrush(
            isDark = isDark,
            outline = outlineColor,
            accent = if (isConnected || isConnecting || isError) accentColor else null
        )
        val interactionSource = remember { MutableInteractionSource() }

        Surface(
            shape = slabShape,
            color = Color.Transparent,
            border = BorderStroke(if (isConnected) 1.5.dp else 1.dp, slabBorder),
            shadowElevation = if (isDark) 4.dp else 2.dp,
            modifier = Modifier
                .size(142.dp)
                .clip(slabShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = accentColor),
                    role = Role.Button,
                    onClick = onClick
                )
                .testTag("vpn_connect_button")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(surfaceTop, surfaceBottom)))
            ) {
                // Whisper-subtle tonal sheen
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to accentColor.copy(
                                    alpha = when {
                                        isConnected -> if (isDark) 0.14f else 0.09f
                                        isConnecting -> if (isDark) 0.10f else 0.07f
                                        else -> if (isDark) 0.04f else 0.02f
                                    }
                                ),
                                0.60f to Color.Transparent,
                                1.0f to Color.Transparent
                            )
                        )
                )

                // Center Power Command Content
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = if (isConnected) Icons.Filled.Shield else Icons.Filled.PowerSettingsNew,
                        contentDescription = if (isConnected) strings.disconnectAction else strings.connectAction,
                        tint = if (isConnected || isConnecting || isError) accentColor else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    if (isConnecting) {
                        LinearProgressIndicator(
                            color = accentColor,
                            trackColor = accentColor.copy(alpha = 0.20f),
                            modifier = Modifier
                                .width(56.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.dp))
                        )
                        Spacer(Modifier.height(7.dp))
                    }
                    Text(
                        text = when {
                            isConnected -> strings.disconnectAction
                            isConnecting -> strings.cancelConnectAction
                            else -> strings.connectAction
                        },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            letterSpacing = 0.2.sp
                        ),
                        color = if (isConnected || isConnecting) accentColor else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = when {
                            isConnected -> "PROTECTED"
                            isConnecting -> "CONNECTING"
                            isError -> "RETRY"
                            else -> "STANDBY"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFont,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.4.sp
                        ),
                        color = if (isConnected || isConnecting || isError) {
                            accentColor.copy(alpha = 0.85f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        }
                    )
                }

                // Bottom hairline status accent bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            if (isConnected || isConnecting || isError) accentColor
                            else outlineColor.copy(alpha = 0.55f)
                        )
                )
            }
        }
    }
}

private fun DrawScope.drawCornerBrackets(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    length: Float,
    color: Color,
    strokeWidth: Float
) {
    drawLine(color, Offset(left, top), Offset(left + length, top), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(left, top), Offset(left, top + length), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(right, top), Offset(right - length, top), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(right, top), Offset(right, top + length), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(left, bottom), Offset(left + length, bottom), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(left, bottom), Offset(left, bottom - length), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(right, bottom), Offset(right - length, bottom), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(right, bottom), Offset(right, bottom - length), strokeWidth, StrokeCap.Square)
}

private fun DrawScope.drawSquarePerimeterSegment(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    startFraction: Float,
    lengthFraction: Float,
    color: Color,
    strokeWidth: Float
) {
    val edgeLen = right - left
    val perimeter = edgeLen * 4f
    var remaining = perimeter * lengthFraction
    var dist = (startFraction % 1f) * perimeter

    while (remaining > 0.5f) {
        val normDist = dist % perimeter
        val edgeIdx = (normDist / edgeLen).toInt().coerceIn(0, 3)
        val edgeOffset = normDist - edgeIdx * edgeLen
        val drawLen = minOf(remaining, edgeLen - edgeOffset)

        val (p0, p1) = when (edgeIdx) {
            0 -> Offset(left + edgeOffset, top) to Offset(left + edgeOffset + drawLen, top)
            1 -> Offset(right, top + edgeOffset) to Offset(right, top + edgeOffset + drawLen)
            2 -> Offset(right - edgeOffset, bottom) to Offset(right - edgeOffset - drawLen, bottom)
            else -> Offset(left, bottom - edgeOffset) to Offset(left, bottom - edgeOffset - drawLen)
        }
        drawLine(
            color = color,
            start = p0,
            end = p1,
            strokeWidth = strokeWidth,
            cap = StrokeCap.Square
        )
        dist += drawLen
        remaining -= drawLen
    }
}
