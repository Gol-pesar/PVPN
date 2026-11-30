package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class LeopardMood {
    SLEEPING,
    SITTING,
    CONNECTING,
    RUNNING
}

fun resolveLeopardMood(
    isInternetAvailable: Boolean,
    vpnState: VpnState
): LeopardMood = when {
    vpnState is VpnState.Connected -> LeopardMood.RUNNING
    !isInternetAvailable -> LeopardMood.SLEEPING
    vpnState is VpnState.Connecting -> LeopardMood.CONNECTING
    else -> LeopardMood.SITTING
}

/**
 * Converts real delay (ms) into continuous gallop cycles per second.
 * Lower ping -> faster sprint (up to 3.40 Hz at <=50ms); higher ping -> slower trot (0.85 Hz at >=1500ms).
 */
fun leopardCyclesPerSecondForPing(pingMs: Long?): Float {
    if (pingMs == null || pingMs <= 0L) return 1.65f
    val clamped = pingMs.coerceIn(50L, 1500L).toFloat()
    val t = (clamped - 50f) / (1500f - 50f)
    val eased = (1f - t) * (1f - t)
    return (0.85f + eased * 2.55f).coerceIn(0.85f, 3.40f)
}

@Composable
fun PalangLeopardStage(
    isInternetAvailable: Boolean,
    vpnState: VpnState,
    pingMs: Long?,
    accentColor: Color,
    strings: AppStrings,
    modifier: Modifier = Modifier
) {
    val mood = resolveLeopardMood(isInternetAvailable, vpnState)
    val targetCyclesPerSec = when (mood) {
        LeopardMood.RUNNING -> leopardCyclesPerSecondForPing(pingMs)
        LeopardMood.CONNECTING -> 1.15f
        LeopardMood.SITTING -> 0.40f
        LeopardMood.SLEEPING -> 0.28f
    }

    val latestMood by rememberUpdatedState(mood)
    val latestTargetRate by rememberUpdatedState(targetCyclesPerSec)

    var phaseRad by remember { mutableFloatStateOf(0f) }
    var scrollUnits by remember { mutableFloatStateOf(0f) }
    var smoothRate by remember { mutableFloatStateOf(targetCyclesPerSec) }
    var clockSec by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var lastFrameNs = 0L
        val twoPi = (2.0 * PI).toFloat()
        while (true) {
            withFrameNanos { nowNs ->
                if (lastFrameNs != 0L) {
                    val dt = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    clockSec += dt
                    val lerpFactor = (dt * 4.5f).coerceAtMost(1f)
                    smoothRate += (latestTargetRate - smoothRate) * lerpFactor

                    phaseRad = (phaseRad + dt * smoothRate * twoPi) % twoPi
                    if (latestMood == LeopardMood.RUNNING) {
                        scrollUnits = (scrollUnits + dt * smoothRate * 92f) % 1000f
                    }
                }
                lastFrameNs = nowNs
            }
        }
    }

    val lineColor by animateColorAsState(
        targetValue = when (mood) {
            LeopardMood.SLEEPING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
            LeopardMood.SITTING -> MaterialTheme.colorScheme.secondary
            LeopardMood.CONNECTING -> accentColor
            LeopardMood.RUNNING -> accentColor
        },
        animationSpec = tween(380),
        label = "leopard_line_color"
    )

    val statusText = when (mood) {
        LeopardMood.SLEEPING -> strings.leopardSleeping
        LeopardMood.SITTING -> strings.leopardSitting
        LeopardMood.CONNECTING -> strings.leopardConnecting
        LeopardMood.RUNNING -> strings.leopardRunning
    }

    // Pre-cache all 6 transparent line-art painters so frame swaps during running have 0ms jank
    val sleepPainter = painterResource(id = R.drawable.img_leopard_sleep)
    val sitPainter = painterResource(id = R.drawable.img_leopard_sit)
    val runPainters = listOf(
        painterResource(id = R.drawable.img_leopard_run_1),
        painterResource(id = R.drawable.img_leopard_run_2),
        painterResource(id = R.drawable.img_leopard_run_3),
        painterResource(id = R.drawable.img_leopard_run_4)
    )

    val intensity = ((smoothRate - 0.85f) / (3.40f - 0.85f)).coerceIn(0f, 1f)
    val runFrameIndex = ((phaseRad / (2.0 * PI).toFloat()) * 4f).toInt().coerceIn(0, 3)

    val activePainter = when (mood) {
        LeopardMood.SLEEPING -> sleepPainter
        LeopardMood.SITTING -> sitPainter
        LeopardMood.CONNECTING -> runPainters[2]
        LeopardMood.RUNNING -> runPainters[runFrameIndex]
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = statusText }
            .testTag("palang_leopard_stage"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(98.dp)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                // Background horizon line, speed streaks, and floating Zzz particles
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val u = minOf(size.width / 240f, size.height / 94f)
                    val groundY = size.height - 8f * u
                    val fineStroke = (1.6f * u).coerceIn(1.8f, 3.8f)

                    // Crisp gradient horizon baseline directly under the leopard
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.14f to lineColor.copy(alpha = 0.25f),
                            0.5f to lineColor.copy(alpha = 0.62f),
                            0.86f to lineColor.copy(alpha = 0.25f),
                            1f to Color.Transparent
                        ),
                        start = Offset(0f, groundY),
                        end = Offset(size.width, groundY),
                        strokeWidth = fineStroke,
                        cap = StrokeCap.Round
                    )

                    if (mood == LeopardMood.RUNNING) {
                        // Scrolling ground dust dashes
                        val spacing = 34f * u
                        val offsetPx = (scrollUnits * u) % spacing
                        var x = size.width + spacing - offsetPx
                        while (x > -spacing) {
                            val dashLen = (9f + intensity * 14f) * u
                            val fade = (1f - abs(x - size.width * 0.5f) / (size.width * 0.55f)).coerceIn(0f, 1f)
                            drawLine(
                                color = lineColor.copy(alpha = fade * (0.26f + intensity * 0.34f)),
                                start = Offset(x, groundY + 3.6f * u),
                                end = Offset(x - dashLen, groundY + 3.6f * u),
                                strokeWidth = fineStroke * 0.85f,
                                cap = StrokeCap.Round
                            )
                            x -= spacing
                        }

                        // Dynamic wind / speed lines scaling with ping speed
                        val streakSpan = size.width + 90f * u
                        for (i in 0 until 4) {
                            val speedMul = 1.25f + i * 0.22f
                            val sx = size.width + 40f * u - ((scrollUnits * u * speedMul + i * 79f * u) % streakSpan)
                            val sy = groundY - (20f + i * 14f) * u
                            val len = (15f + intensity * 28f + (i % 2) * 8f) * u
                            val alpha = (0.12f + intensity * 0.30f) *
                                (1f - abs(sx - size.width * 0.5f) / (size.width * 0.58f)).coerceIn(0f, 1f)
                            if (alpha > 0.02f) {
                                drawLine(
                                    color = lineColor.copy(alpha = alpha),
                                    start = Offset(sx, sy),
                                    end = Offset(sx - len, sy),
                                    strokeWidth = fineStroke * 0.72f,
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    } else if (mood == LeopardMood.SLEEPING) {
                        // Gentle floating line-art Zzz rising from the sleeping leopard's head
                        val cx = size.width * 0.5f
                        for (idx in 0 until 3) {
                            val progress = ((clockSec * 0.34f) + idx * 0.33f) % 1f
                            val alpha = when {
                                progress < 0.2f -> progress / 0.2f
                                progress > 0.72f -> (1f - progress) / 0.28f
                                else -> 1f
                            }.coerceIn(0f, 1f) * 0.82f
                            val zSize = (4.5f + progress * 4.8f) * u
                            val zx = cx + (38f + progress * 18f + sin(progress * 5f + idx) * 2.5f) * u
                            val zy = groundY - (34f + progress * 34f) * u
                            val zPath = Path().apply {
                                moveTo(zx, zy)
                                lineTo(zx + zSize, zy)
                                lineTo(zx, zy + zSize)
                                lineTo(zx + zSize, zy + zSize)
                            }
                            drawPath(
                                path = zPath,
                                color = lineColor.copy(alpha = alpha),
                                style = Stroke(
                                    width = fineStroke * 0.95f,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }
                }

                // Authentic Real Persian Leopard Line-Art Sprite (dynamically tinted to app theme)
                val breath = sin(phaseRad) * 0.5f + 0.5f
                val spriteHeight = when (mood) {
                    LeopardMood.SLEEPING -> 76.dp
                    LeopardMood.SITTING -> 88.dp
                    LeopardMood.CONNECTING -> 82.dp
                    LeopardMood.RUNNING -> 86.dp
                }

                Image(
                    painter = activePainter,
                    contentDescription = statusText,
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(lineColor),
                    modifier = Modifier
                        .padding(bottom = 7.dp)
                        .height(spriteHeight)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            when (mood) {
                                LeopardMood.SLEEPING -> {
                                    scaleY = 1f + breath * 0.036f
                                    scaleX = 1f - breath * 0.010f
                                }
                                LeopardMood.SITTING -> {
                                    scaleY = 1f + breath * 0.018f
                                }
                                LeopardMood.CONNECTING -> {
                                    val tense = sin(phaseRad * 2f) * 0.5f + 0.5f
                                    scaleX = 1f + tense * 0.035f
                                    scaleY = 1f - tense * 0.03f
                                }
                                LeopardMood.RUNNING -> {
                                    val bobPx = (-cos(phaseRad) * (2.2f + intensity * 3.2f)).dp.toPx()
                                    translationY = bobPx
                                    rotationZ = cos(phaseRad) * (1.6f + intensity * 1.4f)
                                }
                            }
                        }
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = lineColor.copy(alpha = 0.92f)
            )
            if (mood == LeopardMood.RUNNING && pingMs != null) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "• $pingMs ms",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = lineColor
                    )
                }
            }
        }
    }
}
