package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

const val LEOPARD_RUNNING_FRAMES = 30

/**
 * Biomechanical 30-step timing curve mapping a full feline rotary gallop stride
 * onto the 10 head-registered Muybridge line-art poses (0..9):
 * lingers slightly on peak airborne stretch (1) and gathered coil (7) and snaps cleanly
 * through ground paw strikes & push-off with zero alpha-ghosting or rocking wobble.
 */
private val GALLOP_30_TO_POSE_LUT = intArrayOf(
    0, 0, 0,       // Hind push-off / launch
    1, 1, 1, 1,    // Full airborne horizontal extension
    2, 2, 2,       // Descending front-paw reach
    3, 3, 3,       // Front paw touchdown
    4, 4,          // Front-leg vertical support
    5, 5, 5,       // Front-leg vault
    6, 6, 6,       // Front push-off & leg crossover
    7, 7, 7, 7,    // Mid-air gathered coil
    8, 8,          // Hind legs uncoiling downward
    9, 9, 9        // Hind paws planting & loading
)

enum class LeopardMood {
    SLEEPING,
    SITTING,
    RUNNING
}

/**
 * Resolves the Persian leopard posture strictly from physical internet + VPN state:
 * - No physical internet -> SLEEPING (even if VPN service was still shutting down)
 * - Internet available + VPN Connected -> RUNNING
 * - Internet available + VPN Disconnected / Connecting / Error -> SITTING
 */
fun resolveLeopardMood(
    isInternetAvailable: Boolean,
    vpnState: VpnState
): LeopardMood = when {
    !isInternetAvailable -> LeopardMood.SLEEPING
    vpnState is VpnState.Connected -> LeopardMood.RUNNING
    else -> LeopardMood.SITTING
}

/**
 * Converts real delay (ms) into natural feline gallop strides per second.
 * Real sprinting leopards cycle ~2.65 strides/sec at peak speed (<=50ms) down to ~0.95 strides/sec at >=1500ms.
 */
fun leopardCyclesPerSecondForPing(pingMs: Long?): Float {
    if (pingMs == null || pingMs <= 0L) return 1.85f
    val clamped = pingMs.coerceIn(50L, 1500L).toFloat()
    val t = (clamped - 50f) / (1500f - 50f)
    val eased = (1f - t) * (1f - t)
    return (0.95f + eased * 1.70f).coerceIn(0.95f, 2.65f)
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
                        scrollUnits = (scrollUnits + dt * smoothRate * 104f) % 1000f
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
            LeopardMood.RUNNING -> accentColor
        },
        animationSpec = tween(380),
        label = "leopard_line_color"
    )

    val accessibilityLabel = when (mood) {
        LeopardMood.SLEEPING -> strings.leopardSleeping
        LeopardMood.SITTING -> strings.leopardSitting
        LeopardMood.RUNNING -> strings.leopardRunning
    }

    // Pre-cache all 12 transparent line-art painters (sleep, sit + 10 head-registered Muybridge gallop poses)
    val sleepPainter = painterResource(id = R.drawable.img_leopard_sleep)
    val sitPainter = painterResource(id = R.drawable.img_leopard_sit)
    val runPainters = listOf(
        painterResource(id = R.drawable.img_leopard_run_1),
        painterResource(id = R.drawable.img_leopard_run_2),
        painterResource(id = R.drawable.img_leopard_run_3),
        painterResource(id = R.drawable.img_leopard_run_4),
        painterResource(id = R.drawable.img_leopard_run_5),
        painterResource(id = R.drawable.img_leopard_run_6),
        painterResource(id = R.drawable.img_leopard_run_7),
        painterResource(id = R.drawable.img_leopard_run_8),
        painterResource(id = R.drawable.img_leopard_run_9),
        painterResource(id = R.drawable.img_leopard_run_10)
    )

    val twoPi = (2.0 * PI).toFloat()
    val phase01 = (phaseRad / twoPi).coerceIn(0f, 0.9999f)
    val intensity = ((smoothRate - 0.95f) / (2.65f - 0.95f)).coerceIn(0f, 1f)

    val step30 = (phase01 * LEOPARD_RUNNING_FRAMES).toInt().coerceIn(0, LEOPARD_RUNNING_FRAMES - 1)
    val poseIndex = GALLOP_30_TO_POSE_LUT[step30]

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(96.dp)
                .padding(horizontal = 4.dp)
                .semantics { contentDescription = accessibilityLabel }
                .testTag("palang_leopard_stage"),
            contentAlignment = Alignment.BottomCenter
        ) {
            // Ground horizon line, parallax terrain dashes, wind streaks, and sleeping Zzz
            Canvas(modifier = Modifier.fillMaxSize()) {
                val u = minOf(size.width / 240f, size.height / 94f)
                val groundY = size.height - 10f * u
                val fineStroke = (1.6f * u).coerceIn(1.8f, 3.8f)

                drawLine(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.12f to lineColor.copy(alpha = 0.24f),
                        0.5f to lineColor.copy(alpha = 0.60f),
                        0.88f to lineColor.copy(alpha = 0.24f),
                        1f to Color.Transparent
                    ),
                    start = Offset(0f, groundY),
                    end = Offset(size.width, groundY),
                    strokeWidth = fineStroke,
                    cap = StrokeCap.Round
                )

                if (mood == LeopardMood.RUNNING) {
                    val spacing = 32f * u
                    val offsetPx = (scrollUnits * u) % spacing
                    var x = size.width + spacing - offsetPx
                    while (x > -spacing) {
                        val dashLen = (8f + intensity * 14f) * u
                        val fade = (1f - abs(x - size.width * 0.5f) / (size.width * 0.54f)).coerceIn(0f, 1f)
                        drawLine(
                            color = lineColor.copy(alpha = fade * (0.24f + intensity * 0.34f)),
                            start = Offset(x, groundY + 3.8f * u),
                            end = Offset(x - dashLen, groundY + 3.8f * u),
                            strokeWidth = fineStroke * 0.85f,
                            cap = StrokeCap.Round
                        )
                        x -= spacing
                    }

                    val streakSpan = size.width + 90f * u
                    for (i in 0 until 4) {
                        val speedMul = 1.25f + i * 0.22f
                        val sx = size.width + 40f * u - ((scrollUnits * u * speedMul + i * 79f * u) % streakSpan)
                        val sy = groundY - (18f + i * 14f) * u
                        val len = (14f + intensity * 26f + (i % 2) * 8f) * u
                        val alpha = (0.10f + intensity * 0.26f) *
                            (1f - abs(sx - size.width * 0.5f) / (size.width * 0.58f)).coerceIn(0f, 1f)
                        if (alpha > 0.02f) {
                            drawLine(
                                color = lineColor.copy(alpha = alpha),
                                start = Offset(sx, sy),
                                end = Offset(sx - len, sy),
                                strokeWidth = fineStroke * 0.70f,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                } else if (mood == LeopardMood.SLEEPING) {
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

            // Authentic Head-Registered Persian Leopard Line-Art Sprite (crisp 100% single-frame draw)
            val breath = sin(phaseRad) * 0.5f + 0.5f
            when (mood) {
                LeopardMood.SLEEPING -> {
                    Image(
                        painter = sleepPainter,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.tint(lineColor),
                        modifier = Modifier
                            .padding(bottom = 9.dp)
                            .height(74.dp)
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                scaleY = 1f + breath * 0.036f
                                scaleX = 1f - breath * 0.010f
                            }
                    )
                }

                LeopardMood.SITTING -> {
                    Image(
                        painter = sitPainter,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.tint(lineColor),
                        modifier = Modifier
                            .padding(bottom = 9.dp)
                            .height(84.dp)
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                scaleY = 1f + breath * 0.018f
                            }
                    )
                }

                LeopardMood.RUNNING -> {
                    // Crisp single-frame head-locked rotary gallop — zero double-leg ghosting, zero artificial wobble
                    Image(
                        painter = runPainters[poseIndex],
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.tint(lineColor),
                        modifier = Modifier
                            .padding(bottom = 2.dp)
                            .height(88.dp)
                    )
                }
            }
        }
    }
}
