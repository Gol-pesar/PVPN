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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

const val LEOPARD_RUNNING_FRAMES = 30

private const val RUN_POSE_COUNT = 10

/**
 * Cumulative phase boundaries (in [0, 1]) for each of the 10 anatomical Muybridge rotary-gallop poses.
 * Gives slightly longer airtime on full horizontal extension (pose 1) and gathered coil (pose 7),
 * and brisk athletic drive through hind push-off (pose 0) and front-leg support (pose 4).
 */
private val GALLOP_POSE_CUMULATIVE = floatArrayOf(
    0.00f, // 0: Hind push-off / launch
    0.09f, // 1: Full airborne horizontal extension
    0.22f, // 2: Descending front-paw reach
    0.32f, // 3: Front paw touchdown
    0.42f, // 4: Front-leg vertical support
    0.50f, // 5: Front-leg vault
    0.60f, // 6: Front push-off & leg crossover
    0.70f, // 7: Mid-air gathered coil
    0.83f, // 8: Hind legs uncoiling downward
    0.91f, // 9: Hind paws planting & loading
    1.00f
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

/**
 * Continuous animation state for organic leopard posture transitions
 * (`SLEEPING <-> SITTING <-> RUNNING`) and fluid 60fps feline gallop kinematics.
 * Direct jumps (`SLEEPING <-> RUNNING`) always chain naturally through `SITTING`.
 */
data class LeopardMotionState(
    val fromMood: LeopardMood,
    val toMood: LeopardMood,
    val transitionProgress: Float = 1f, // 1f == settled in `toMood`
    val gallopPhase01: Float = 0f,
    val idlePhaseRad: Float = 0f,
    val smoothRunRate: Float = 1.45f,
    val scrollUnits: Float = 0f,
    val clockSec: Float = 0f
) {
    val isTransitioning: Boolean get() = fromMood != toMood && transitionProgress < 1f

    val easedTransition: Float
        get() = if (!isTransitioning) 1f else smootherStep(transitionProgress)

    val sleepWeight: Float
        get() = moodWeight(LeopardMood.SLEEPING)

    val sitWeight: Float
        get() = moodWeight(LeopardMood.SITTING)

    val runWeight: Float
        get() = moodWeight(LeopardMood.RUNNING)

    private fun moodWeight(m: LeopardMood): Float {
        if (!isTransitioning) return if (toMood == m) 1f else 0f
        val e = easedTransition
        return when {
            fromMood == m && toMood == m -> 1f
            fromMood == m -> 1f - e
            toMood == m -> e
            else -> 0f
        }
    }
}

private fun nextStepToward(current: LeopardMood, desired: LeopardMood): LeopardMood = when {
    current == desired -> desired
    current == LeopardMood.SLEEPING && desired == LeopardMood.RUNNING -> LeopardMood.SITTING
    current == LeopardMood.RUNNING && desired == LeopardMood.SLEEPING -> LeopardMood.SITTING
    else -> desired
}

private fun transitionDurationSec(from: LeopardMood, to: LeopardMood): Float = when {
    from == LeopardMood.SLEEPING && to == LeopardMood.SITTING -> 0.64f
    from == LeopardMood.SITTING && to == LeopardMood.SLEEPING -> 0.70f
    from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> 0.56f
    from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> 0.68f
    else -> 0.60f
}

/**
 * Advances [LeopardMotionState] by [dtSec] toward [desiredMood] and [targetRunRate].
 * Guarantees smooth organic transitions (never snapping instantaneously between poses).
 */
fun stepLeopardMotion(
    state: LeopardMotionState,
    desiredMood: LeopardMood,
    targetRunRate: Float,
    dtSec: Float
): LeopardMotionState {
    val dt = dtSec.coerceIn(0f, 0.05f)
    val twoPi = (2.0 * PI).toFloat()

    var from = state.fromMood
    var to = state.toMood
    var progress = state.transitionProgress
    var gallopPhase = state.gallopPhase01
    var runRate = state.smoothRunRate

    // 1. Update transition state machine cleanly
    if (from == to || progress >= 1f) {
        from = to
        progress = 1f
        if (to != desiredMood) {
            val step = nextStepToward(to, desiredMood)
            from = to
            to = step
            progress = 0f
            // Launch cleanly from hind push-off (pose 0) when accelerating out of a sit
            if (from == LeopardMood.SITTING && to == LeopardMood.RUNNING) {
                gallopPhase = 0.02f
                runRate = (targetRunRate * 0.52f).coerceAtLeast(0.75f)
            }
        }
    } else if (desiredMood == from) {
        // Reversed mid-transition: seamlessly invert progress so there is zero pop
        val oldFrom = from
        from = to
        to = oldFrom
        progress = (1f - progress).coerceIn(0f, 1f)
    }

    if (from != to) {
        val duration = transitionDurationSec(from, to)
        progress = (progress + dt / duration).coerceAtMost(1f)
        if (progress >= 1f) {
            from = to
            progress = 1f
            // Chain immediately to next leg if final desired mood is still further away
            if (to != desiredMood) {
                val step = nextStepToward(to, desiredMood)
                from = to
                to = step
                progress = 0f
                if (from == LeopardMood.SITTING && to == LeopardMood.RUNNING) {
                    gallopPhase = 0.02f
                    runRate = (targetRunRate * 0.52f).coerceAtLeast(0.75f)
                }
            }
        }
    }

    // 2. Smooth acceleration / deceleration of stride rate
    val desiredEffectiveRate = when {
        to == LeopardMood.RUNNING && from == LeopardMood.RUNNING -> targetRunRate
        from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> {
            val ramp = smootherStep(progress)
            (targetRunRate * (0.55f + 0.45f * ramp)).coerceAtLeast(0.75f)
        }
        from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> {
            val decel = 1f - smootherStep(progress)
            (targetRunRate * (0.28f + 0.72f * decel)).coerceAtLeast(0.45f)
        }
        else -> 0.90f
    }
    val rateLerp = (dt * 5.2f).coerceAtMost(1f)
    runRate += (desiredEffectiveRate - runRate) * rateLerp

    val nextTemp = state.copy(
        fromMood = from,
        toMood = to,
        transitionProgress = progress
    )
    val activeRunWeight = nextTemp.runWeight

    // 3. Advance gallop cycle & parallax scrolling proportional to runWeight
    if (activeRunWeight > 0.001f) {
        gallopPhase = (gallopPhase + dt * runRate) % 1f
        if (gallopPhase < 0f) gallopPhase += 1f
    }

    val scrollSpeed = runRate * 112f * activeRunWeight.pow(0.85f)
    val nextScroll = (state.scrollUnits + dt * scrollSpeed) % 1000f

    // 4. Gentle breathing clock for idle postures
    val idleRate = if (to == LeopardMood.SLEEPING) 0.27f else 0.38f
    val nextIdleRad = (state.idlePhaseRad + dt * idleRate * twoPi) % twoPi

    return LeopardMotionState(
        fromMood = from,
        toMood = to,
        transitionProgress = progress,
        gallopPhase01 = gallopPhase,
        idlePhaseRad = nextIdleRad,
        smoothRunRate = runRate,
        scrollUnits = nextScroll,
        clockSec = state.clockSec + dt
    )
}

/**
 * Maps continuous stride phase [phase01] in [0, 1) to continuous pose coordinate in [0, 10).
 */
internal fun continuousGallopPose(phase01: Float): Float {
    val p = ((phase01 % 1f) + 1f) % 1f
    for (i in 0 until RUN_POSE_COUNT) {
        val start = GALLOP_POSE_CUMULATIVE[i]
        val end = GALLOP_POSE_CUMULATIVE[i + 1]
        if (p < end || i == RUN_POSE_COUNT - 1) {
            val span = (end - start).coerceAtLeast(0.001f)
            val local = ((p - start) / span).coerceIn(0f, 0.9999f)
            return i + local
        }
    }
    return 0f
}

private fun smoothStep(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun smootherStep(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * c * (c * (c * 6f - 15f) + 10f)
}

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Real feline rotary gallop biomechanics computed from continuous [posePos] in [0, 10):
 * - Extended airborne flight peaks around pose 1.35; gathered airborne flight peaks around pose 7.15
 * - Firm ground contact around front support (pose 3.9) and hind plant (pose 9.2)
 * - Subtle spine pitch & torso elastic stretch/coil synchronized to stride phase
 */
private data class GallopKinematics(
    val liftDp: Float,       // positive = upward off ground
    val pitchDeg: Float,     // negative = nose up, positive = nose down
    val stretchX: Float,     // ~0.975..1.032
    val stretchY: Float,     // volume-conserving inverse
    val surgeXDp: Float      // subtle horizontal propulsion pulse
)

private fun sampleGallopKinematics(posePos: Float, speedFactor: Float): GallopKinematics {
    val angle = (posePos / RUN_POSE_COUNT.toFloat()) * (2.0 * PI).toFloat()
    val amp = 0.65f + 0.35f * speedFactor

    // Two distinct airborne arcs per gallop stride (Gaussian peaks at extended & gathered flight)
    val extDist = circularPoseDistance(posePos, 1.35f)
    val gathDist = circularPoseDistance(posePos, 7.15f)
    val extArc = gaussianBell(extDist, 1.15f)
    val gathArc = gaussianBell(gathDist, 1.05f)
    val liftDp = (extArc * 4.4f + gathArc * 3.1f) * amp

    // Spine pitch: gentle nose-up on hind launch (0.3), level in flight, gentle dip reaching for landing (3.0)
    val launchNoseUp = gaussianBell(circularPoseDistance(posePos, 0.25f), 1.1f)
    val reachNoseDown = gaussianBell(circularPoseDistance(posePos, 3.05f), 1.2f)
    val vaultNoseUp = gaussianBell(circularPoseDistance(posePos, 5.65f), 1.1f)
    val pitchDeg = (-launchNoseUp * 2.4f + reachNoseDown * 2.0f - vaultNoseUp * 1.4f) * amp

    // Elastic feline spine extension & gathered coil
    val elastic = (extArc * 0.032f - gathArc * 0.026f) * amp
    val stretchX = 1f + elastic
    val stretchY = 1f - elastic * 0.72f

    // Subtle muscular forward surge on push-off
    val surgeXDp = (sin(angle * 2f - 0.35f) * 1.6f + cos(angle - 0.6f) * 0.9f) * amp

    return GallopKinematics(
        liftDp = liftDp,
        pitchDeg = pitchDeg,
        stretchX = stretchX,
        stretchY = stretchY,
        surgeXDp = surgeXDp
    )
}

private fun circularPoseDistance(a: Float, b: Float): Float {
    val diff = abs(a - b)
    return minOf(diff, RUN_POSE_COUNT - diff)
}

private fun gaussianBell(dist: Float, sigma: Float): Float {
    val r = dist / sigma
    return kotlin.math.exp(-0.5f * r * r)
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
    val desiredMood = resolveLeopardMood(isInternetAvailable, vpnState)
    val targetRunRate = leopardCyclesPerSecondForPing(pingMs)

    val latestDesiredMood by rememberUpdatedState(desiredMood)
    val latestTargetRunRate by rememberUpdatedState(targetRunRate)

    var motion by remember {
        mutableStateOf(
            LeopardMotionState(
                fromMood = desiredMood,
                toMood = desiredMood,
                transitionProgress = 1f,
                smoothRunRate = targetRunRate
            )
        )
    }

    LaunchedEffect(Unit) {
        var lastFrameNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastFrameNs != 0L) {
                    val dt = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    motion = stepLeopardMotion(
                        state = motion,
                        desiredMood = latestDesiredMood,
                        targetRunRate = latestTargetRunRate,
                        dtSec = dt
                    )
                }
                lastFrameNs = nowNs
            }
        }
    }

    val lineColor by animateColorAsState(
        targetValue = when (desiredMood) {
            LeopardMood.SLEEPING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
            LeopardMood.SITTING -> MaterialTheme.colorScheme.secondary
            LeopardMood.RUNNING -> accentColor
        },
        animationSpec = tween(480),
        label = "leopard_line_color"
    )

    val accessibilityLabel = when (desiredMood) {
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

    val density = LocalDensity.current
    val sleepW = motion.sleepWeight
    val sitW = motion.sitWeight
    val runW = motion.runWeight
    val breath = sin(motion.idlePhaseRad) * 0.5f + 0.5f
    val speedIntensity = ((motion.smoothRunRate - 0.95f) / (2.65f - 0.95f)).coerceIn(0f, 1f)

    // Continuous 60fps gallop pose + feline kinematics
    val poseFloat = continuousGallopPose(motion.gallopPhase01)
    val currPoseIdx = floor(poseFloat).toInt().coerceIn(0, RUN_POSE_COUNT - 1)
    val nextPoseIdx = (currPoseIdx + 1) % RUN_POSE_COUNT
    val poseFrac = (poseFloat - currPoseIdx).coerceIn(0f, 1f)
    // Short tail-edge cross-dissolve (final 40% of each pose) removes frame-stepping jitter while staying crisp
    val poseBlendT = smoothStep((poseFrac - 0.60f) / 0.40f)
    val kin = sampleGallopKinematics(poseFloat, speedIntensity)

    // Posture-specific transition choreography so sleep <-> sit <-> run morphs physically
    val from = motion.fromMood
    val to = motion.toMood
    val p = motion.transitionProgress
    val e = motion.easedTransition

    // Sleep layer transform
    val sleepTransYDp: Float
    val sleepScaleX: Float
    val sleepScaleY: Float
    val sleepRotDeg: Float
    val sleepAlpha: Float
    when {
        from == LeopardMood.SLEEPING && to == LeopardMood.SITTING -> {
            // Waking & rising out of curl
            sleepTransYDp = -e * 6.5f
            sleepScaleX = 1f - e * 0.08f
            sleepScaleY = 1f + e * 0.16f
            sleepRotDeg = -e * 5.5f
            sleepAlpha = (1f - smoothStep((p - 0.08f) / 0.72f)).pow(0.85f)
        }
        from == LeopardMood.SITTING && to == LeopardMood.SLEEPING -> {
            // Settling down into sleep curl
            sleepTransYDp = -(1f - e) * 6.0f
            sleepScaleX = 1f - (1f - e) * 0.07f
            sleepScaleY = 1f + (1f - e) * 0.14f
            sleepRotDeg = -(1f - e) * 4.5f
            sleepAlpha = smoothStep((p - 0.20f) / 0.72f).pow(0.85f)
        }
        else -> {
            sleepTransYDp = 0f
            sleepScaleX = 1f - breath * 0.010f
            sleepScaleY = 1f + breath * 0.036f
            sleepRotDeg = 0f
            sleepAlpha = sleepW
        }
    }

    // Sit layer transform
    val sitTransXDp: Float
    val sitTransYDp: Float
    val sitScaleX: Float
    val sitScaleY: Float
    val sitRotDeg: Float
    val sitAlpha: Float
    when {
        from == LeopardMood.SLEEPING && to == LeopardMood.SITTING -> {
            // Rising gracefully into upright alert sit
            sitTransXDp = 0f
            sitTransYDp = (1f - e) * 7.5f
            sitScaleX = 1.09f - e * 0.09f
            sitScaleY = 0.84f + e * 0.16f
            sitRotDeg = (1f - e) * 4.5f
            sitAlpha = smoothStep((p - 0.18f) / 0.72f).pow(0.85f)
        }
        from == LeopardMood.SITTING && to == LeopardMood.SLEEPING -> {
            // Lowering chest & tucking down to sleep
            sitTransXDp = 0f
            sitTransYDp = e * 7.5f
            sitScaleX = 1f + e * 0.10f
            sitScaleY = 1f - e * 0.17f
            sitRotDeg = e * 5.0f
            sitAlpha = (1f - smoothStep((p - 0.10f) / 0.72f)).pow(0.85f)
        }
        from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> {
            // Forward lean & muscular launch coil into sprint
            val coil = sin(smoothStep((p / 0.55f).coerceAtMost(1f)) * PI.toFloat())
            sitTransXDp = lerpF(-2.5f * coil, 6.5f, e)
            sitTransYDp = coil * 3.8f
            sitScaleX = 1f + e * 0.14f
            sitScaleY = 1f - coil * 0.12f - e * 0.05f
            sitRotDeg = coil * 4.5f + e * 5.0f
            sitAlpha = (1f - smoothStep((p - 0.16f) / 0.62f)).pow(0.85f)
        }
        from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> {
            // Absorbing momentum & rising upright into alert sit
            val settle = 1f - e
            sitTransXDp = settle * 5.0f
            sitTransYDp = settle * 4.0f
            sitScaleX = 1f + settle * 0.09f
            sitScaleY = 1f - settle * 0.11f
            sitRotDeg = settle * 4.5f
            sitAlpha = smoothStep((p - 0.24f) / 0.68f).pow(0.85f)
        }
        else -> {
            sitTransXDp = 0f
            sitTransYDp = 0f
            sitScaleX = 1f
            sitScaleY = 1f + breath * 0.018f
            sitRotDeg = 0f
            sitAlpha = sitW
        }
    }

    // Run layer transform (combines continuous gallop biomechanics + launch/brake transitions)
    val runLaunchScaleX: Float
    val runLaunchScaleY: Float
    val runLaunchShiftXDp: Float
    val runLaunchShiftYDp: Float
    val runLaunchPitchDeg: Float
    val runAlpha: Float
    when {
        from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> {
            val inv = 1f - e
            runLaunchScaleX = 0.90f + e * 0.10f
            runLaunchScaleY = 0.95f + e * 0.05f
            runLaunchShiftXDp = -inv * 7.0f
            runLaunchShiftYDp = inv * 2.5f
            runLaunchPitchDeg = -inv * 3.5f
            runAlpha = smoothStep((p - 0.18f) / 0.64f).pow(0.85f)
        }
        from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> {
            // Decelerating & braking into upright sit
            runLaunchScaleX = 1f - e * 0.10f
            runLaunchScaleY = 1f - sin(e * PI.toFloat()) * 0.06f
            runLaunchShiftXDp = e * 5.5f
            runLaunchShiftYDp = e * 2.0f
            runLaunchPitchDeg = -e * 4.5f
            runAlpha = (1f - smoothStep((p - 0.12f) / 0.68f)).pow(0.85f)
        }
        else -> {
            runLaunchScaleX = 1f
            runLaunchScaleY = 1f
            runLaunchShiftXDp = 0f
            runLaunchShiftYDp = 0f
            runLaunchPitchDeg = 0f
            runAlpha = runW
        }
    }

    val effectiveLiftDp = kin.liftDp * runW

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
            // Ground horizon, dynamic contact shadow, parallax terrain dashes, wind streaks, paw dust, & sleeping Zzz
            Canvas(modifier = Modifier.fillMaxSize()) {
                val u = minOf(size.width / 240f, size.height / 94f)
                val groundY = size.height - 10f * u
                val fineStroke = (1.6f * u).coerceIn(1.8f, 3.8f)

                // Soft horizon ground line
                drawLine(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.12f to lineColor.copy(alpha = 0.22f),
                        0.5f to lineColor.copy(alpha = 0.56f),
                        0.88f to lineColor.copy(alpha = 0.22f),
                        1f to Color.Transparent
                    ),
                    start = Offset(0f, groundY),
                    end = Offset(size.width, groundY),
                    strokeWidth = fineStroke,
                    cap = StrokeCap.Round
                )

                // Dynamic grounded contact shadow that responds to posture & airborne flight height
                val baseShadowWidth = (sleepW * 74f + sitW * 54f + runW * 82f) * u
                val liftScale = (1f - (effectiveLiftDp / 14f)).coerceIn(0.68f, 1f)
                val shadowW = baseShadowWidth * (0.90f + 0.10f * liftScale)
                val shadowH = (3.4f + sleepW * 1.4f) * u * liftScale
                val shadowAlpha = (0.14f + sleepW * 0.05f + runW * 0.03f) * liftScale
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            lineColor.copy(alpha = shadowAlpha),
                            lineColor.copy(alpha = shadowAlpha * 0.35f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, groundY + 0.8f * u),
                        radius = (shadowW * 0.55f).coerceAtLeast(1f)
                    ),
                    topLeft = Offset(size.width * 0.5f - shadowW * 0.5f, groundY - shadowH * 0.45f),
                    size = Size(shadowW, shadowH)
                )

                // Parallax ground dashes, speed wind streaks & subtle hind-paw push-off wisps
                if (runW > 0.02f) {
                    val spacing = 32f * u
                    val offsetPx = (motion.scrollUnits * u) % spacing
                    var x = size.width + spacing - offsetPx
                    while (x > -spacing) {
                        val dashLen = (7f + speedIntensity * 14f) * u * (0.4f + 0.6f * runW)
                        val fade = (1f - abs(x - size.width * 0.5f) / (size.width * 0.54f)).coerceIn(0f, 1f)
                        drawLine(
                            color = lineColor.copy(alpha = fade * runW * (0.22f + speedIntensity * 0.32f)),
                            start = Offset(x, groundY + 3.8f * u),
                            end = Offset(x - dashLen, groundY + 3.8f * u),
                            strokeWidth = fineStroke * 0.82f,
                            cap = StrokeCap.Round
                        )
                        x -= spacing
                    }

                    val streakSpan = size.width + 90f * u
                    for (i in 0 until 4) {
                        val speedMul = 1.25f + i * 0.22f
                        val sx = size.width + 40f * u - ((motion.scrollUnits * u * speedMul + i * 79f * u) % streakSpan)
                        val sy = groundY - (18f + i * 14f) * u
                        val len = (14f + speedIntensity * 26f + (i % 2) * 8f) * u
                        val alpha = runW * (0.09f + speedIntensity * 0.24f) *
                            (1f - abs(sx - size.width * 0.5f) / (size.width * 0.58f)).coerceIn(0f, 1f)
                        if (alpha > 0.015f) {
                            drawLine(
                                color = lineColor.copy(alpha = alpha),
                                start = Offset(sx, sy),
                                end = Offset(sx - len, sy),
                                strokeWidth = fineStroke * 0.68f,
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    // Subtle minimalist paw-kick dust wisps triggered at hind push-off (phase ~0.04) & front vault (~0.48)
                    val kickPhases = floatArrayOf(0.04f, 0.48f)
                    for (k in kickPhases.indices) {
                        val age = ((motion.gallopPhase01 - kickPhases[k] + 1f) % 1f)
                        if (age < 0.36f) {
                            val t = age / 0.36f
                            val dustAlpha = runW * (1f - t) * (1f - t) * (0.22f + speedIntensity * 0.16f)
                            val baseX = size.width * 0.5f - (22f + k * 10f + t * 34f) * u
                            val baseY = groundY - (2.5f + t * 8.5f) * u
                            drawCircle(
                                color = lineColor.copy(alpha = dustAlpha),
                                radius = (1.6f + t * 2.2f) * u,
                                center = Offset(baseX, baseY)
                            )
                            drawCircle(
                                color = lineColor.copy(alpha = dustAlpha * 0.65f),
                                radius = (1.1f + t * 1.4f) * u,
                                center = Offset(baseX - 6f * u, baseY + 2.2f * u)
                            )
                        }
                    }
                }

                // Sleeping Zzz particles smoothly tied to sleepWeight
                if (sleepW > 0.02f) {
                    val cx = size.width * 0.5f
                    for (idx in 0 until 3) {
                        val progress = ((motion.clockSec * 0.34f) + idx * 0.33f) % 1f
                        val alpha = when {
                            progress < 0.2f -> progress / 0.2f
                            progress > 0.72f -> (1f - progress) / 0.28f
                            else -> 1f
                        }.coerceIn(0f, 1f) * 0.82f * sleepW
                        if (alpha > 0.015f) {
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
            }

            // 1. Sleeping leopard layer
            if (sleepAlpha > 0.01f) {
                LeopardSpriteLayer(
                    painter = sleepPainter,
                    heightDp = 74.dp,
                    bottomPaddingDp = 9.dp,
                    lineColor = lineColor,
                    alpha = sleepAlpha,
                    translationXPx = 0f,
                    translationYPx = with(density) { sleepTransYDp.dp.toPx() },
                    scaleX = sleepScaleX,
                    scaleY = sleepScaleY,
                    rotationZ = sleepRotDeg
                )
            }

            // 2. Sitting leopard layer
            if (sitAlpha > 0.01f) {
                LeopardSpriteLayer(
                    painter = sitPainter,
                    heightDp = 84.dp,
                    bottomPaddingDp = 9.dp,
                    lineColor = lineColor,
                    alpha = sitAlpha,
                    translationXPx = with(density) { sitTransXDp.dp.toPx() },
                    translationYPx = with(density) { sitTransYDp.dp.toPx() },
                    scaleX = sitScaleX,
                    scaleY = sitScaleY,
                    rotationZ = sitRotDeg
                )
            }

            // 3. Running leopard layer (60fps biomechanical gallop + crisp edge-only frame dissolve)
            if (runAlpha > 0.01f) {
                val baseShiftX = with(density) { (kin.surgeXDp * runW + runLaunchShiftXDp).dp.toPx() }
                val baseShiftY = with(density) { (-effectiveLiftDp + runLaunchShiftYDp).dp.toPx() }
                val totalScaleX = kin.stretchX * runLaunchScaleX
                val totalScaleY = kin.stretchY * runLaunchScaleY
                val totalRot = kin.pitchDeg * runW + runLaunchPitchDeg

                val currAlpha = runAlpha * (1f - poseBlendT).pow(0.72f)
                val nextAlpha = runAlpha * poseBlendT.pow(0.72f)
                val microLeadPx = with(density) { 1.1.dp.toPx() }

                if (currAlpha > 0.01f) {
                    LeopardSpriteLayer(
                        painter = runPainters[currPoseIdx],
                        heightDp = 88.dp,
                        bottomPaddingDp = 2.dp,
                        lineColor = lineColor,
                        alpha = currAlpha,
                        translationXPx = baseShiftX - poseBlendT * microLeadPx,
                        translationYPx = baseShiftY,
                        scaleX = totalScaleX,
                        scaleY = totalScaleY,
                        rotationZ = totalRot
                    )
                }
                if (nextAlpha > 0.01f) {
                    LeopardSpriteLayer(
                        painter = runPainters[nextPoseIdx],
                        heightDp = 88.dp,
                        bottomPaddingDp = 2.dp,
                        lineColor = lineColor,
                        alpha = nextAlpha,
                        translationXPx = baseShiftX + (1f - poseBlendT) * microLeadPx,
                        translationYPx = baseShiftY,
                        scaleX = totalScaleX,
                        scaleY = totalScaleY,
                        rotationZ = totalRot
                    )
                }
            }
        }
    }
}

@Composable
private fun LeopardSpriteLayer(
    painter: Painter,
    heightDp: Dp,
    bottomPaddingDp: Dp,
    lineColor: Color,
    alpha: Float,
    translationXPx: Float,
    translationYPx: Float,
    scaleX: Float,
    scaleY: Float,
    rotationZ: Float
) {
    Image(
        painter = painter,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        colorFilter = ColorFilter.tint(lineColor),
        modifier = Modifier
            .padding(bottom = bottomPaddingDp)
            .height(heightDp)
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 1f)
                this.alpha = alpha.coerceIn(0f, 1f)
                this.translationX = translationXPx
                this.translationY = translationYPx
                this.scaleX = scaleX
                this.scaleY = scaleY
                this.rotationZ = rotationZ
            }
    )
}
