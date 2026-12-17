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
 * PALANG MONOLITH Square Command Core:
 * Bold architectural square power slab framed by 4 precision L-brackets,
 * straight-edge millimeter ticks, an animated square perimeter energy track,
 * and a full-width bottom status LED bar — zero circles, pure square geometry.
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
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "square_perimeter_trace"
    )
    val breathAlpha by infiniteTransition.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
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
        modifier = modifier.size(208.dp)
    ) {
        // Outer Precision Square Reticle + 4 L-Brackets + Straight Perimeter Energy Track
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pad = 6.dp.toPx()
            val bracketLen = 20.dp.toPx()
            val bracketStroke = 2.4.dp.toPx()

            // Subtle square ambient glow plate behind the slab
            val plateInset = 18.dp.toPx()
            val plateAlpha = when {
                isConnected -> breathAlpha * 0.42f
                isConnecting -> 0.16f
                isError -> 0.14f
                else -> if (isDark) 0.06f else 0.04f
            }
            drawRect(
                color = accentColor.copy(alpha = plateAlpha),
                topLeft = Offset(plateInset, plateInset),
                size = Size(w - plateInset * 2f, h - plateInset * 2f)
            )

            // 4 Precision Corner L-Brackets (┌ ┐ └ ┘)
            val bracketColor = when {
                isConnected || isConnecting || isError -> accentColor
                else -> outlineColor.copy(alpha = if (isDark) 0.85f else 0.90f)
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

            // Subtle millimeter ticks centered along each of the 4 straight outer edges
            val tickColor = if (isConnected) {
                accentColor.copy(alpha = 0.55f)
            } else {
                outlineColor.copy(alpha = if (isDark) 0.48f else 0.56f)
            }
            val tickStep = 10.dp.toPx()
            val tickLen = 4.dp.toPx()
            for (k in -2..2) {
                val tx = w / 2f + k * tickStep
                val ty = h / 2f + k * tickStep
                val len = if (k == 0) tickLen * 1.45f else tickLen
                // Top & Bottom ticks
                drawLine(tickColor, Offset(tx, pad), Offset(tx, pad + len), strokeWidth = 1.1.dp.toPx())
                drawLine(tickColor, Offset(tx, h - pad), Offset(tx, h - pad - len), strokeWidth = 1.1.dp.toPx())
                // Left & Right ticks
                drawLine(tickColor, Offset(pad, ty), Offset(pad + len, ty), strokeWidth = 1.1.dp.toPx())
                drawLine(tickColor, Offset(w - pad, ty), Offset(w - pad - len, ty), strokeWidth = 1.1.dp.toPx())
            }

            // Inner Square Energy Track
            val trackInset = 16.dp.toPx()
            val trackRectSize = Size(w - trackInset * 2f, h - trackInset * 2f)
            drawRect(
                color = outlineColor.copy(alpha = if (isDark) 0.42f else 0.52f),
                topLeft = Offset(trackInset, trackInset),
                size = trackRectSize,
                style = Stroke(width = 1.5.dp.toPx())
            )

            if (isConnected) {
                drawRect(
                    color = accentColor.copy(alpha = 0.45f + breathAlpha * 0.55f),
                    topLeft = Offset(trackInset, trackInset),
                    size = trackRectSize,
                    style = Stroke(width = 2.8.dp.toPx())
                )
            } else if (isConnecting) {
                // Animated straight-edge square perimeter beam tracing all 4 edges clockwise
                drawSquarePerimeterSegment(
                    left = trackInset,
                    top = trackInset,
                    right = w - trackInset,
                    bottom = h - trackInset,
                    startFraction = perimeterProgress,
                    lengthFraction = 0.30f,
                    color = accentColor,
                    strokeWidth = 3.dp.toPx()
                )
            } else if (isError) {
                drawRect(
                    color = accentColor.copy(alpha = 0.72f),
                    topLeft = Offset(trackInset, trackInset),
                    size = trackRectSize,
                    style = Stroke(width = 2.2.dp.toPx())
                )
            }
        }

        // Inner Square Command Slab Button (152.dp × 152.dp, crisp 4.dp corners)
        val slabShape = RoundedCornerShape(4.dp)
        val slabBorder = specularBorderBrush(
            isDark = isDark,
            outline = outlineColor,
            accent = if (isConnected || isConnecting || isError) accentColor else MaterialTheme.colorScheme.secondary
        )
        val interactionSource = remember { MutableInteractionSource() }

        Surface(
            shape = slabShape,
            color = Color.Transparent,
            border = BorderStroke(if (isConnected) 1.8.dp else 1.3.dp, slabBorder),
            shadowElevation = if (isDark) 8.dp else 4.dp,
            modifier = Modifier
                .size(152.dp)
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
                // Top linear highlight wash inside the square slab
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to accentColor.copy(
                                    alpha = when {
                                        isConnected -> if (isDark) 0.22f else 0.14f
                                        isConnecting -> if (isDark) 0.15f else 0.10f
                                        else -> if (isDark) 0.08f else 0.05f
                                    }
                                ),
                                0.65f to Color.Transparent,
                                1.0f to Color.Transparent
                            )
                        )
                )

                // Crisp top-edge architectural bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            if (isConnected || isConnecting || isError) accentColor
                            else outlineColor.copy(alpha = 0.65f)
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
                        tint = accentColor,
                        modifier = Modifier.size(38.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    if (isConnecting) {
                        LinearProgressIndicator(
                            color = accentColor,
                            trackColor = accentColor.copy(alpha = 0.22f),
                            modifier = Modifier
                                .width(64.dp)
                                .height(4.dp)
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
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            letterSpacing = 0.3.sp
                        ),
                        color = if (isConnected || isConnecting) accentColor else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = when {
                            isConnected -> "ACTIVE"
                            isConnecting -> "SYNC"
                            isError -> "RETRY"
                            else -> "STANDBY"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFont,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp
                        ),
                        color = if (isConnected || isConnecting || isError) {
                            accentColor.copy(alpha = 0.85f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        }
                    )
                }

                // Bottom full-width solid rectangular LED bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            if (isConnected || isConnecting || isError) accentColor
                            else MaterialTheme.colorScheme.secondary.copy(alpha = 0.40f)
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
    // Top-Left ┌
    drawLine(color, Offset(left, top), Offset(left + length, top), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(left, top), Offset(left, top + length), strokeWidth, StrokeCap.Square)
    // Top-Right ┐
    drawLine(color, Offset(right, top), Offset(right - length, top), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(right, top), Offset(right, top + length), strokeWidth, StrokeCap.Square)
    // Bottom-Left └
    drawLine(color, Offset(left, bottom), Offset(left + length, bottom), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(left, bottom), Offset(left, bottom - length), strokeWidth, StrokeCap.Square)
    // Bottom-Right ┘
    drawLine(color, Offset(right, bottom), Offset(right - length, bottom), strokeWidth, StrokeCap.Square)
    drawLine(color, Offset(right, bottom), Offset(right, bottom - length), strokeWidth, StrokeCap.Square)
}

/**
 * Draws a crisp straight-edged beam along the 4 edges of a square perimeter clockwise,
 * wrapping cleanly around corners without allocations.
 */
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
