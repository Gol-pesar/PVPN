package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VpnState
import kotlinx.coroutines.delay

private val LEOPARD_RUN_FRAMES = intArrayOf(
    R.drawable.img_leopard_run_1,
    R.drawable.img_leopard_run_2,
    R.drawable.img_leopard_run_3,
    R.drawable.img_leopard_run_4,
    R.drawable.img_leopard_run_5,
    R.drawable.img_leopard_run_6,
    R.drawable.img_leopard_run_7,
    R.drawable.img_leopard_run_8,
    R.drawable.img_leopard_run_9,
    R.drawable.img_leopard_run_10
)

private enum class LeopardMood {
    SLEEPING,
    RUNNING,
    GUARDING
}

/**
 * Iconic classic PalaNG animated Leopard companion:
 * - Disconnected / Error: sleeping peacefully with a warm ambient floor glow
 * - Connecting: 10-frame animated sprint with subtle motion-streak aura
 * - Connected: alert seated guardian with a luminous emerald shield aura
 */
@Composable
fun LeopardGuardianStage(
    vpnState: VpnState,
    accentColor: Color,
    isDark: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val mood = when (vpnState) {
        is VpnState.Connected -> LeopardMood.GUARDING
        is VpnState.Connecting -> LeopardMood.RUNNING
        is VpnState.Disconnected, is VpnState.Error -> LeopardMood.SLEEPING
    }

    var runFrame by remember { mutableIntStateOf(0) }
    LaunchedEffect(mood) {
        if (mood == LeopardMood.RUNNING) {
            while (true) {
                delay(72L)
                runFrame = (runFrame + 1) % LEOPARD_RUN_FRAMES.size
            }
        } else {
            runFrame = 0
        }
    }

    val infinite = rememberInfiniteTransition(label = "leopard_companion")
    val gentleFloat by infinite.animateFloat(
        initialValue = -2.5f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "leopard_float"
    )
    val auraPulse by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "leopard_aura"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(82.dp)
    ) {
        // Soft ground aura + motion streaks when sprinting
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height * 0.72f
            val glowR = (size.height * 0.85f).coerceAtLeast(40f)
            val baseAlpha = when (mood) {
                LeopardMood.GUARDING -> if (isDark) 0.28f * auraPulse else 0.16f * auraPulse
                LeopardMood.RUNNING -> if (isDark) 0.24f else 0.14f
                LeopardMood.SLEEPING -> if (isDark) 0.14f else 0.08f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = baseAlpha),
                        accentColor.copy(alpha = baseAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = glowR
                ),
                radius = glowR,
                center = Offset(cx, cy)
            )

            // Ground horizon shimmer line
            val lineHalfW = (size.width * 0.24f).coerceAtMost(92.dp.toPx())
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        accentColor.copy(alpha = if (isDark) 0.45f else 0.35f),
                        Color.Transparent
                    ),
                    startX = cx - lineHalfW,
                    endX = cx + lineHalfW
                ),
                start = Offset(cx - lineHalfW, size.height - 4.dp.toPx()),
                end = Offset(cx + lineHalfW, size.height - 4.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        Crossfade(
            targetState = mood,
            animationSpec = tween(320),
            label = "leopard_mood_crossfade"
        ) { targetMood ->
            val drawableRes = when (targetMood) {
                LeopardMood.SLEEPING -> R.drawable.img_leopard_sleep
                LeopardMood.RUNNING -> LEOPARD_RUN_FRAMES[runFrame]
                LeopardMood.GUARDING -> R.drawable.img_leopard_sit
            }
            val yOffset = when (targetMood) {
                LeopardMood.GUARDING -> gentleFloat.dp
                LeopardMood.RUNNING -> 0.dp
                LeopardMood.SLEEPING -> (gentleFloat * 0.4f).dp
            }
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(width = 128.dp, height = 76.dp)
                    .offset(y = yOffset)
            )
        }
    }
}
