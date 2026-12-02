package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import com.example.util.MoonPhaseCalculator
import com.example.util.MoonPhaseInfo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

const val LEOPARD_RUNNING_FRAMES = 30

private const val RUN_POSE_COUNT = 10
private const val CIRCLE_BEZIER_K = 0.5522848f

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
 * Continuous animation state for stride-aware leopard posture transitions
 * (`SLEEPING <-> SITTING <-> RUNNING`) and silky 60fps gallop motion.
 * Direct jumps (`SLEEPING <-> RUNNING`) always chain cleanly through `SITTING`.
 */
data class LeopardMotionState(
    val fromMood: LeopardMood,
    val toMood: LeopardMood,
    val transitionProgress: Float = 1f, // 1f == settled in `toMood`
    val gallopPhase01: Float = 0f,
    val idlePhaseRad: Float = 0f,
    val smoothRunRate: Float = 1.45f,
    val scrollUnits: Float = 0f,
    val clockSec: Float = 0f,
    val brakingToGroundSec: Float = 0f // waits briefly for paws to plant before rising to sit
) {
    val isTransitioning: Boolean
        get() = (fromMood != toMood && transitionProgress < 1f) || brakingToGroundSec > 0f

    val easedTransition: Float
        get() = if (fromMood == toMood || transitionProgress >= 1f) 1f else smootherStep(transitionProgress)

    val sleepWeight: Float
        get() = moodWeight(LeopardMood.SLEEPING)

    val sitWeight: Float
        get() = moodWeight(LeopardMood.SITTING)

    val runWeight: Float
        get() = moodWeight(LeopardMood.RUNNING)

    private fun moodWeight(m: LeopardMood): Float {
        if (fromMood == toMood || transitionProgress >= 1f) return if (toMood == m) 1f else 0f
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
    from == LeopardMood.SLEEPING && to == LeopardMood.SITTING -> 1.35f
    from == LeopardMood.SITTING && to == LeopardMood.SLEEPING -> 1.45f
    from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> 1.18f
    from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> 1.25f
    else -> 1.25f
}

private fun isGroundedGallopPose(phase01: Float): Boolean {
    val idx = (floor(((phase01 % 1f) + 1f) % 1f * RUN_POSE_COUNT).toInt()).coerceIn(0, RUN_POSE_COUNT - 1)
    // Pose 3/4 = front-paw firm ground support; Pose 9 = hind-paw firm plant
    return idx == 3 || idx == 4 || idx == 9
}

/**
 * Advances [LeopardMotionState] by [dtSec] toward [desiredMood] and [targetRunRate].
 * Guarantees slow, unhurried multi-keyframe posture transitions (`SLEEPING <-> SITTING <-> RUNNING`),
 * stride-aware deceleration onto grounded paws before sitting, coiled launch into gallop,
 * and seamless reversal if interrupted mid-transition.
 */
fun stepLeopardMotion(
    state: LeopardMotionState,
    desiredMood: LeopardMood,
    targetRunRate: Float,
    dtSec: Float
): LeopardMotionState {
    val dt = dtSec.coerceIn(0f, 0.04f)
    val twoPi = (2.0 * PI).toFloat()

    var from = state.fromMood
    var to = state.toMood
    var progress = state.transitionProgress
    var gallopPhase = state.gallopPhase01
    var runRate = state.smoothRunRate
    var brakingSec = state.brakingToGroundSec

    // 1. Handle stride-aware braking when transitioning out of a full run
    if (brakingSec > 0f) {
        if (desiredMood == LeopardMood.RUNNING) {
            // Resumed running before stopping: cancel brake seamlessly
            brakingSec = 0f
        } else {
            brakingSec += dt
            if (isGroundedGallopPose(gallopPhase) || brakingSec >= 0.28f) {
                brakingSec = 0f
                from = LeopardMood.RUNNING
                to = LeopardMood.SITTING
                progress = 0f
            }
        }
    }

    // 2. State machine transition logic
    if (brakingSec == 0f) {
        if (from == to || progress >= 1f) {
            from = to
            progress = 1f
            if (to != desiredMood) {
                if (to == LeopardMood.RUNNING && !isGroundedGallopPose(gallopPhase)) {
                    // Finish current airborne step cleanly onto grounded paws before slowing into sit
                    brakingSec = dt.coerceAtLeast(0.001f)
                } else {
                    val step = nextStepToward(to, desiredMood)
                    from = to
                    to = step
                    progress = 0f
                    if (from == LeopardMood.SITTING && to == LeopardMood.RUNNING) {
                        // Start launch cleanly at pose 0 (matched to s2r_4 leap frame)
                        gallopPhase = 0.005f
                        runRate = (targetRunRate * 0.45f).coerceAtLeast(0.70f)
                    }
                }
            }
        } else if (desiredMood == from) {
            // Reversed mid-transition: flip direction smoothly without visual jump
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
                if (to != desiredMood) {
                    val step = nextStepToward(to, desiredMood)
                    from = to
                    to = step
                    progress = 0f
                    if (from == LeopardMood.SITTING && to == LeopardMood.RUNNING) {
                        gallopPhase = 0.005f
                        runRate = (targetRunRate * 0.45f).coerceAtLeast(0.70f)
                    }
                }
            }
        }
    }

    // 3. Smooth acceleration / deceleration of stride rate
    val desiredEffectiveRate = when {
        brakingSec > 0f -> (targetRunRate * 0.58f).coerceAtLeast(0.85f)
        from == LeopardMood.RUNNING && to == LeopardMood.RUNNING -> targetRunRate
        from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> {
            // Gradually accelerate as leopard rises, coils, and springs forward
            val launchT = smoothStep(((progress - 0.55f) / 0.45f).coerceIn(0f, 1f))
            (targetRunRate * (0.38f + 0.62f * launchT)).coerceAtLeast(0.65f)
        }
        from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> {
            val decel = 1f - smootherStep(progress)
            (targetRunRate * (0.10f + 0.50f * decel)).coerceAtLeast(0.20f)
        }
        else -> 0.75f
    }
    val rateLerp = (dt * 4.5f).coerceAtMost(1f)
    runRate += (desiredEffectiveRate - runRate) * rateLerp

    val activeRunWeight = when {
        from == to || progress >= 1f -> if (to == LeopardMood.RUNNING) 1f else 0f
        from == LeopardMood.RUNNING -> 1f - smootherStep(progress)
        to == LeopardMood.RUNNING -> smootherStep(progress)
        else -> 0f
    }

    // 4. Advance uniform gallop cycle & silky ground parallax
    if (activeRunWeight > 0.001f || brakingSec > 0f) {
        val phaseMul = when {
            from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> {
                // Hold launch pose 0 while standing & coiling, then smoothly ignite gallop stride
                smoothStep(((progress - 0.72f) / 0.28f).coerceIn(0f, 1f))
            }
            from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> {
                // Gently bring gallop stride to rest before handing off into braking/standing keyframes
                (1f - smoothStep((progress / 0.30f).coerceIn(0f, 1f))).coerceAtLeast(0f)
            }
            else -> 1f
        }
        gallopPhase = (gallopPhase + dt * runRate * phaseMul) % 1f
        if (gallopPhase < 0f) gallopPhase += 1f
    }

    val scrollWeight = when {
        from == LeopardMood.SITTING && to == LeopardMood.RUNNING ->
            smoothStep(((progress - 0.50f) / 0.50f).coerceIn(0f, 1f))
        from == LeopardMood.RUNNING && to == LeopardMood.SITTING ->
            (1f - smoothStep((progress / 0.55f).coerceIn(0f, 1f))).coerceAtLeast(0f)
        else -> activeRunWeight
    }
    val scrollSpeed = runRate * 114f * scrollWeight.pow(1.15f)
    val nextScroll = (state.scrollUnits + dt * scrollSpeed) % 1000f

    // 5. Gentle breathing clock for idle postures
    val idleRate = if (to == LeopardMood.SLEEPING) 0.25f else 0.36f
    val nextIdleRad = (state.idlePhaseRad + dt * idleRate * twoPi) % twoPi

    return LeopardMotionState(
        fromMood = from,
        toMood = to,
        transitionProgress = progress,
        gallopPhase01 = gallopPhase,
        idlePhaseRad = nextIdleRad,
        smoothRunRate = runRate,
        scrollUnits = nextScroll,
        clockSec = state.clockSec + dt,
        brakingToGroundSec = brakingSec
    )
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
 * Zero-recomposition mutable draw-phase driver holding animation state, cached brushes,
 * pre-allocated paths, and real-time moon phase snapshot.
 */
private class LeopardStageDriver(
    initialMood: LeopardMood,
    initialRate: Float,
    initialColor: Color,
    initialIsDark: Boolean
) {
    var desiredMood: LeopardMood = initialMood
    var targetRunRate: Float = initialRate
    var targetLineColor: Color = initialColor
    var isDark: Boolean = initialIsDark

    var motion: LeopardMotionState = LeopardMotionState(
        fromMood = initialMood,
        toMood = initialMood,
        transitionProgress = 1f,
        smoothRunRate = initialRate
    )

    // Smoothly interpolated RGBA (avoids recomposition on color transition)
    var curR: Float = initialColor.red
    var curG: Float = initialColor.green
    var curB: Float = initialColor.blue
    var curA: Float = initialColor.alpha

    // Cached objects to guarantee zero GC allocations per frame inside Canvas.onDraw
    val zPath = Path()
    val moonLitPath = Path()
    var cachedColorArgb: Int = initialColor.toArgb()
    var cachedColorFilter: ColorFilter = ColorFilter.tint(initialColor)
    var cachedGroundWidth: Float = -1f
    var cachedGroundColorArgb: Int = 0
    var cachedGroundBrush: Brush? = null

    var moonPhase: MoonPhaseInfo = MoonPhaseCalculator.calculate()
    var lastMoonCalcMs: Long = System.currentTimeMillis()

    // Read ONLY inside Canvas.onDraw -> skips Compose composition & layout at 60/120fps!
    val frameTick = mutableLongStateOf(0L)

    fun step(dtSec: Float) {
        motion = stepLeopardMotion(motion, desiredMood, targetRunRate, dtSec)

        // Smooth color lerp (~380ms feel) without triggering Compose recomposition
        val cLerp = (dtSec * 7.5f).coerceAtMost(1f)
        curR += (targetLineColor.red - curR) * cLerp
        curG += (targetLineColor.green - curG) * cLerp
        curB += (targetLineColor.blue - curB) * cLerp
        curA += (targetLineColor.alpha - curA) * cLerp

        // Refresh real sky moon phase once every 60 seconds
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastMoonCalcMs > 60_000L) {
            moonPhase = MoonPhaseCalculator.calculate(nowMs)
            lastMoonCalcMs = nowMs
        }

        frameTick.longValue = frameTick.longValue + 1L
    }

    fun currentColor(): Color = Color(
        red = curR.coerceIn(0f, 1f),
        green = curG.coerceIn(0f, 1f),
        blue = curB.coerceIn(0f, 1f),
        alpha = curA.coerceIn(0f, 1f)
    )

    fun colorFilterFor(color: Color): ColorFilter {
        val argb = color.toArgb()
        if (argb != cachedColorArgb) {
            cachedColorArgb = argb
            cachedColorFilter = ColorFilter.tint(color)
        }
        return cachedColorFilter
    }

    fun groundBrushFor(width: Float, color: Color): Brush {
        val argb = color.toArgb()
        val existing = cachedGroundBrush
        if (existing != null && abs(width - cachedGroundWidth) < 1f && argb == cachedGroundColorArgb) {
            return existing
        }
        val created = Brush.horizontalGradient(
            0f to Color.Transparent,
            0.10f to color.copy(alpha = 0.22f),
            0.50f to color.copy(alpha = 0.56f),
            0.90f to color.copy(alpha = 0.22f),
            1f to Color.Transparent,
            startX = 0f,
            endX = width
        )
        cachedGroundWidth = width
        cachedGroundColorArgb = argb
        cachedGroundBrush = created
        return created
    }
}

private class LeopardBitmaps(
    val sleep: ImageBitmap,
    val sit: ImageBitmap,
    val sleepToSit: Array<ImageBitmap>, // 4 intermediate frames: sleep -> s2s_1..4 -> sit
    val sitToRun: Array<ImageBitmap>,   // 4 intermediate frames: sit -> s2r_1..4 -> run_1
    val run: Array<ImageBitmap>
)

@Composable
fun PalangLeopardStage(
    isInternetAvailable: Boolean,
    vpnState: VpnState,
    pingMs: Long?,
    accentColor: Color,
    strings: AppStrings,
    modifier: Modifier = Modifier,
    isDark: Boolean = false
) {
    val desiredMood = resolveLeopardMood(isInternetAvailable, vpnState)
    val targetRunRate = leopardCyclesPerSecondForPing(pingMs)
    val targetLineColor = when (desiredMood) {
        LeopardMood.SLEEPING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
        LeopardMood.SITTING -> MaterialTheme.colorScheme.secondary
        LeopardMood.RUNNING -> accentColor
    }
    val accessibilityLabel = when (desiredMood) {
        LeopardMood.SLEEPING -> strings.leopardSleeping
        LeopardMood.SITTING -> strings.leopardSitting
        LeopardMood.RUNNING -> strings.leopardRunning
    }

    // Decode all 20 transparent line-art bitmaps ONCE per composition (zero per-frame lookup)
    val res = LocalContext.current.resources
    val bitmaps = remember(res) {
        LeopardBitmaps(
            sleep = ImageBitmap.imageResource(res, R.drawable.img_leopard_sleep),
            sit = ImageBitmap.imageResource(res, R.drawable.img_leopard_sit),
            sleepToSit = arrayOf(
                ImageBitmap.imageResource(res, R.drawable.img_leopard_s2s_1),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_s2s_2),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_s2s_3),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_s2s_4)
            ),
            sitToRun = arrayOf(
                ImageBitmap.imageResource(res, R.drawable.img_leopard_s2r_1),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_s2r_2),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_s2r_3),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_s2r_4)
            ),
            run = arrayOf(
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_1),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_2),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_3),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_4),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_5),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_6),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_7),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_8),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_9),
                ImageBitmap.imageResource(res, R.drawable.img_leopard_run_10)
            )
        )
    }

    val driver = remember {
        LeopardStageDriver(
            initialMood = desiredMood,
            initialRate = targetRunRate,
            initialColor = targetLineColor,
            initialIsDark = isDark
        )
    }

    SideEffect {
        driver.desiredMood = desiredMood
        driver.targetRunRate = targetRunRate
        driver.targetLineColor = targetLineColor
        driver.isDark = isDark
    }

    LaunchedEffect(Unit) {
        var lastFrameNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastFrameNs != 0L) {
                    val dt = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.04f)
                    driver.step(dt)
                }
                lastFrameNs = nowNs
            }
        }
    }

    // Single zero-recomposition GPU Canvas rendering sky (Sun/Real Moon), ground, shadows, & leopard
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(98.dp)
            .padding(horizontal = 4.dp)
            .semantics { contentDescription = accessibilityLabel }
            .testTag("palang_leopard_stage")
    ) {
        // Subscribe ONLY the draw phase to frame ticks -> 0 Compose recompositions per second!
        driver.frameTick.longValue

        val m = driver.motion
        val lineColor = driver.currentColor()
        val colorFilter = driver.colorFilterFor(lineColor)
        val u = minOf(size.width / 260f, size.height / 96f)
        val groundY = size.height - 9.5f * u
        val fineStroke = (1.55f * u).coerceIn(1.7f, 3.6f)

        val sleepW = m.sleepWeight
        val sitW = m.sitWeight
        val runW = m.runWeight
        val speedIntensity = ((m.smoothRunRate - 0.95f) / (2.65f - 0.95f)).coerceIn(0f, 1f)
        val breath = sin(m.idlePhaseRad) * 0.5f + 0.5f

        // Leopard shifts slightly left of center when sprinting so it actively chases the Sun/Moon ahead
        val leopardCenterX = size.width * lerpF(0.45f, 0.39f, runW)

        // 1. Celestial Body Ahead on Right: Sun (Light Mode) or Real Astronomical Moon (Dark Mode)
        val celestialR = (11.2f * u).coerceIn(10f, 22f)
        val celestialX = (size.width * lerpF(0.845f, 0.875f, runW))
            .coerceAtMost(size.width - celestialR * 1.55f)
        val bobY = sin(m.clockSec * (0.95f + runW * 0.65f)) * (1.8f + runW * 0.8f) * u
        val celestialY = (groundY - lerpF(47f, 51f, runW) * u + bobY)
            .coerceAtLeast(celestialR * 1.45f)

        if (driver.isDark) {
            drawRealPhaseMoonAndStars(
                cx = celestialX,
                cy = celestialY,
                radius = celestialR,
                moonPhase = driver.moonPhase,
                clockSec = m.clockSec,
                scrollUnits = m.scrollUnits,
                runW = runW,
                sleepW = sleepW,
                u = u,
                fineStroke = fineStroke,
                reusablePath = driver.moonLitPath
            )
        } else {
            drawChasedSun(
                cx = celestialX,
                cy = celestialY,
                radius = celestialR,
                clockSec = m.clockSec,
                runW = runW,
                sleepW = sleepW,
                speedIntensity = speedIntensity,
                u = u,
                fineStroke = fineStroke
            )
        }

        // 2. Ground Horizon Line (cached Brush -> 0 allocations)
        drawLine(
            brush = driver.groundBrushFor(size.width, lineColor),
            start = Offset(0f, groundY),
            end = Offset(size.width, groundY),
            strokeWidth = fineStroke,
            cap = StrokeCap.Round
        )

        // 3. Subtle Ground Contact Shadow under the leopard
        val gallopCycleAngle = m.gallopPhase01 * (2.0 * PI).toFloat()
        val runBuoyancyDp = ((sin(gallopCycleAngle * 2f - 0.5f) * 0.5f + 0.5f) * 1.8f) * runW
        val shadowBaseW = (sleepW * 74f + sitW * 52f + runW * 82f) * u
        val shadowLiftFactor = (1f - runBuoyancyDp / 8f).coerceIn(0.75f, 1f)
        val shadowW = shadowBaseW * (0.92f + 0.08f * shadowLiftFactor)
        val shadowH = (3.0f + sleepW * 1.2f) * u * shadowLiftFactor
        drawOval(
            color = lineColor.copy(alpha = (0.11f + sleepW * 0.04f) * shadowLiftFactor),
            topLeft = Offset(leopardCenterX - shadowW * 0.5f, groundY - shadowH * 0.42f),
            size = Size(shadowW, shadowH)
        )

        // 4. Parallax Terrain Dashes, Wind Speed Streaks & Paw Push-Off Dust Wisps
        if (runW > 0.015f) {
            val spacing = 32f * u
            val offsetPx = (m.scrollUnits * u) % spacing
            var x = size.width + spacing - offsetPx
            while (x > -spacing) {
                val dashLen = (7f + speedIntensity * 14f) * u * (0.35f + 0.65f * runW)
                val fade = (1f - abs(x - size.width * 0.5f) / (size.width * 0.54f)).coerceIn(0f, 1f)
                val dashAlpha = fade * runW * (0.20f + speedIntensity * 0.30f)
                if (dashAlpha > 0.01f) {
                    drawLine(
                        color = lineColor.copy(alpha = dashAlpha),
                        start = Offset(x, groundY + 3.6f * u),
                        end = Offset(x - dashLen, groundY + 3.6f * u),
                        strokeWidth = fineStroke * 0.80f,
                        cap = StrokeCap.Round
                    )
                }
                x -= spacing
            }

            val streakSpan = size.width + 88f * u
            for (i in 0 until 4) {
                val speedMul = 1.25f + i * 0.22f
                val sx = size.width + 38f * u - ((m.scrollUnits * u * speedMul + i * 79f * u) % streakSpan)
                val sy = groundY - (17f + i * 13.5f) * u
                val len = (13f + speedIntensity * 24f + (i % 2) * 7f) * u
                val streakAlpha = runW * (0.08f + speedIntensity * 0.20f) *
                    (1f - abs(sx - size.width * 0.5f) / (size.width * 0.58f)).coerceIn(0f, 1f)
                if (streakAlpha > 0.015f) {
                    drawLine(
                        color = lineColor.copy(alpha = streakAlpha),
                        start = Offset(sx, sy),
                        end = Offset(sx - len, sy),
                        strokeWidth = fineStroke * 0.65f,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Minimalist paw-kick dust puffs on hind push-off (phase 0.03) and front vault (0.48)
            for (k in 0..1) {
                val trigger = if (k == 0) 0.03f else 0.48f
                val age = (m.gallopPhase01 - trigger + 1f) % 1f
                if (age < 0.34f) {
                    val t = age / 0.34f
                    val dustAlpha = runW * (1f - t) * (1f - t) * (0.20f + speedIntensity * 0.14f)
                    val dx = leopardCenterX - (24f + k * 9f + t * 34f) * u
                    val dy = groundY - (2.2f + t * 7.5f) * u
                    drawCircle(
                        color = lineColor.copy(alpha = dustAlpha),
                        radius = (1.5f + t * 2.0f) * u,
                        center = Offset(dx, dy)
                    )
                }
            }
        }

        // 5. Sleeping Zzz Particles smoothly tied to sleepWeight
        if (sleepW > 0.02f) {
            val zPath = driver.zPath
            for (idx in 0 until 3) {
                val progress = ((m.clockSec * 0.34f) + idx * 0.33f) % 1f
                val alpha = when {
                    progress < 0.20f -> progress / 0.20f
                    progress > 0.72f -> (1f - progress) / 0.28f
                    else -> 1f
                }.coerceIn(0f, 1f) * 0.80f * sleepW
                if (alpha > 0.015f) {
                    val zSize = (4.4f + progress * 4.6f) * u
                    val zx = leopardCenterX + (36f + progress * 17f + sin(progress * 5f + idx) * 2.4f) * u
                    val zy = groundY - (34f + progress * 32f) * u
                    zPath.reset()
                    zPath.moveTo(zx, zy)
                    zPath.lineTo(zx + zSize, zy)
                    zPath.lineTo(zx, zy + zSize)
                    zPath.lineTo(zx + zSize, zy + zSize)
                    drawPath(
                        path = zPath,
                        color = lineColor.copy(alpha = alpha),
                        style = Stroke(
                            width = fineStroke * 0.92f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }
        }

        // 6. Leopard Posture Rendering — True Slow 6-Keyframe Multi-Pose Transitions!
        val from = m.fromMood
        val to = m.toMood
        val poseIdx = floor(m.gallopPhase01 * RUN_POSE_COUNT).toInt().coerceIn(0, RUN_POSE_COUNT - 1)

        if (from != to && m.transitionProgress < 1f) {
            val easedP = smootherStep(m.transitionProgress)
            when {
                from == LeopardMood.SLEEPING && to == LeopardMood.SITTING -> {
                    drawSleepSitTransition(
                        bitmaps = bitmaps,
                        progress01 = easedP, // 0 = sleep -> 1 = sit
                        anchorX = leopardCenterX,
                        groundY = groundY,
                        u = u,
                        colorFilter = colorFilter
                    )
                }
                from == LeopardMood.SITTING && to == LeopardMood.SLEEPING -> {
                    drawSleepSitTransition(
                        bitmaps = bitmaps,
                        progress01 = 1f - easedP, // 1 = sit -> 0 = sleep
                        anchorX = leopardCenterX,
                        groundY = groundY,
                        u = u,
                        colorFilter = colorFilter
                    )
                }
                from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> {
                    drawSitRunTransition(
                        bitmaps = bitmaps,
                        runBitmap = bitmaps.run[poseIdx],
                        progress01 = easedP, // 0 = sit -> 1 = run
                        anchorX = leopardCenterX,
                        groundY = groundY,
                        u = u,
                        colorFilter = colorFilter
                    )
                }
                from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> {
                    drawSitRunTransition(
                        bitmaps = bitmaps,
                        runBitmap = bitmaps.run[poseIdx],
                        progress01 = 1f - easedP, // 1 = run -> 0 = sit
                        anchorX = leopardCenterX,
                        groundY = groundY,
                        u = u,
                        colorFilter = colorFilter
                    )
                }
            }
        } else {
            // Settled steady-state posture (zero crossfade overhead!)
            when (to) {
                LeopardMood.SLEEPING -> {
                    drawLeopardSprite(
                        bitmap = bitmaps.sleep,
                        targetHeightPx = 72f * u,
                        anchorX = leopardCenterX,
                        anchorBottomY = groundY + 1.0f * u,
                        shiftX = 0f,
                        shiftY = 0f,
                        scaleX = 1f - breath * 0.010f,
                        scaleY = 1f + breath * 0.032f,
                        rotDeg = 0f,
                        alpha = 1f,
                        colorFilter = colorFilter
                    )
                }
                LeopardMood.SITTING -> {
                    drawLeopardSprite(
                        bitmap = bitmaps.sit,
                        targetHeightPx = 82f * u,
                        anchorX = leopardCenterX,
                        anchorBottomY = groundY + 1.0f * u,
                        shiftX = 0f,
                        shiftY = 0f,
                        scaleX = 1f,
                        scaleY = 1f + breath * 0.016f,
                        rotDeg = 0f,
                        alpha = 1f,
                        colorFilter = colorFilter
                    )
                }
                LeopardMood.RUNNING -> {
                    val surgeX = sin(gallopCycleAngle * 2f - 0.4f) * 1.6f * u
                    drawLeopardSprite(
                        bitmap = bitmaps.run[poseIdx],
                        targetHeightPx = 86f * u,
                        anchorX = leopardCenterX,
                        anchorBottomY = groundY + 7.5f * u,
                        shiftX = surgeX,
                        shiftY = -runBuoyancyDp * u,
                        scaleX = 1f,
                        scaleY = 1f,
                        rotDeg = 0f,
                        alpha = 1f,
                        colorFilter = colorFilter
                    )
                }
            }
        }
    }
}

/**
 * Smoothly interpolates the 6-keyframe `SLEEPING <-> SITTING` sequence:
 * 0: sleep -> 1: wake head lift -> 2: sphinx forepaws -> 3: half-risen -> 4: almost upright -> 5: sit.
 * Uses equal-brightness cosine crossfading ONLY between adjacent poses with gentle physical lift/settle.
 */
private fun DrawScope.drawSleepSitTransition(
    bitmaps: LeopardBitmaps,
    progress01: Float,
    anchorX: Float,
    groundY: Float,
    u: Float,
    colorFilter: ColorFilter
) {
    val t = progress01.coerceIn(0f, 1f) * 5f
    val idxA = floor(t).toInt().coerceIn(0, 4)
    val idxB = idxA + 1
    val localBlend = smoothStep((t - idxA).coerceIn(0f, 1f))
    val halfPi = (PI * 0.5).toFloat()
    val alphaA = cos(localBlend * halfPi)
    val alphaB = sin(localBlend * halfPi)

    fun frameBitmap(idx: Int): ImageBitmap = when (idx) {
        0 -> bitmaps.sleep
        1 -> bitmaps.sleepToSit[0]
        2 -> bitmaps.sleepToSit[1]
        3 -> bitmaps.sleepToSit[2]
        4 -> bitmaps.sleepToSit[3]
        else -> bitmaps.sit
    }

    fun frameHeightU(idx: Int): Float = when (idx) {
        0 -> 72f
        1 -> 74f
        2 -> 77f
        3 -> 79.5f
        4 -> 81f
        else -> 82f
    }

    if (alphaA > 0.01f) {
        drawLeopardSprite(
            bitmap = frameBitmap(idxA),
            targetHeightPx = frameHeightU(idxA) * u,
            anchorX = anchorX,
            anchorBottomY = groundY + 1.0f * u,
            shiftX = 0f,
            shiftY = -localBlend * 1.4f * u,
            scaleX = 1f - localBlend * 0.025f,
            scaleY = 1f + localBlend * 0.03f,
            rotDeg = -localBlend * 1.2f,
            alpha = alphaA,
            colorFilter = colorFilter
        )
    }
    if (alphaB > 0.01f) {
        val inv = 1f - localBlend
        drawLeopardSprite(
            bitmap = frameBitmap(idxB),
            targetHeightPx = frameHeightU(idxB) * u,
            anchorX = anchorX,
            anchorBottomY = groundY + 1.0f * u,
            shiftX = 0f,
            shiftY = inv * 1.4f * u,
            scaleX = 1f + inv * 0.025f,
            scaleY = 1f - inv * 0.03f,
            rotDeg = inv * 1.2f,
            alpha = alphaB,
            colorFilter = colorFilter
        )
    }
}

/**
 * Smoothly interpolates the 6-keyframe `SITTING <-> RUNNING` sequence:
 * 0: sit -> 1: lean forward -> 2: four-legged stand -> 3: coiled low crouch -> 4: launch push-off -> 5: gallop.
 * Equal-brightness cosine crossfade between adjacent keyframes keeps every line crisp and continuous.
 */
private fun DrawScope.drawSitRunTransition(
    bitmaps: LeopardBitmaps,
    runBitmap: ImageBitmap,
    progress01: Float,
    anchorX: Float,
    groundY: Float,
    u: Float,
    colorFilter: ColorFilter
) {
    val t = progress01.coerceIn(0f, 1f) * 5f
    val idxA = floor(t).toInt().coerceIn(0, 4)
    val idxB = idxA + 1
    val localBlend = smoothStep((t - idxA).coerceIn(0f, 1f))
    val halfPi = (PI * 0.5).toFloat()
    val alphaA = cos(localBlend * halfPi)
    val alphaB = sin(localBlend * halfPi)

    fun frameBitmap(idx: Int): ImageBitmap = when (idx) {
        0 -> bitmaps.sit
        1 -> bitmaps.sitToRun[0]
        2 -> bitmaps.sitToRun[1]
        3 -> bitmaps.sitToRun[2]
        4 -> bitmaps.sitToRun[3]
        else -> runBitmap
    }

    fun frameHeightU(idx: Int): Float = when (idx) {
        0 -> 82f
        1 -> 82f
        2 -> 80f
        3 -> 74f
        4 -> 78f
        else -> 86f
    }

    fun frameBottomOffsetU(idx: Int): Float = when (idx) {
        0, 1, 2 -> 1.0f
        3 -> 1.5f
        4 -> 4.2f
        else -> 7.5f
    }

    if (alphaA > 0.01f) {
        drawLeopardSprite(
            bitmap = frameBitmap(idxA),
            targetHeightPx = frameHeightU(idxA) * u,
            anchorX = anchorX,
            anchorBottomY = groundY + frameBottomOffsetU(idxA) * u,
            shiftX = localBlend * 1.8f * u,
            shiftY = 0f,
            scaleX = 1f + localBlend * 0.025f,
            scaleY = 1f - localBlend * 0.02f,
            rotDeg = localBlend * 1.4f,
            alpha = alphaA,
            colorFilter = colorFilter
        )
    }
    if (alphaB > 0.01f) {
        val inv = 1f - localBlend
        drawLeopardSprite(
            bitmap = frameBitmap(idxB),
            targetHeightPx = frameHeightU(idxB) * u,
            anchorX = anchorX,
            anchorBottomY = groundY + frameBottomOffsetU(idxB) * u,
            shiftX = -inv * 1.8f * u,
            shiftY = 0f,
            scaleX = 1f - inv * 0.025f,
            scaleY = 1f + inv * 0.02f,
            rotDeg = -inv * 1.4f,
            alpha = alphaB,
            colorFilter = colorFilter
        )
    }
}

private fun DrawScope.drawLeopardSprite(
    bitmap: ImageBitmap,
    targetHeightPx: Float,
    anchorX: Float,
    anchorBottomY: Float,
    shiftX: Float,
    shiftY: Float,
    scaleX: Float,
    scaleY: Float,
    rotDeg: Float,
    alpha: Float,
    colorFilter: ColorFilter
) {
    val bmpH = bitmap.height.coerceAtLeast(1).toFloat()
    val bmpW = bitmap.width.coerceAtLeast(1).toFloat()
    val dstH = targetHeightPx.roundToInt().coerceAtLeast(1)
    val dstW = (targetHeightPx * (bmpW / bmpH)).roundToInt().coerceAtLeast(1)
    val left = (anchorX - dstW * 0.5f).roundToInt()
    val top = (anchorBottomY - dstH).roundToInt()

    withTransform({
        translate(left = shiftX, top = shiftY)
        rotate(degrees = rotDeg, pivot = Offset(anchorX, anchorBottomY))
        scale(scaleX = scaleX, scaleY = scaleY, pivot = Offset(anchorX, anchorBottomY))
    }) {
        drawImage(
            image = bitmap,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(dstW, dstH),
            alpha = alpha.coerceIn(0f, 1f),
            colorFilter = colorFilter,
            filterQuality = FilterQuality.Medium
        )
    }
}

/**
 * Light-mode radiant minimalist line-art Sun ahead of the leopard.
 */
private fun DrawScope.drawChasedSun(
    cx: Float,
    cy: Float,
    radius: Float,
    clockSec: Float,
    runW: Float,
    sleepW: Float,
    speedIntensity: Float,
    u: Float,
    fineStroke: Float
) {
    val sunColor = Color(0xFFE68A00)
    val sunCoreFill = Color(0xFFFFC247)
    val visibility = (1f - sleepW * 0.35f).coerceIn(0.55f, 1f)

    // Soft warm glow rings (zero Brush allocation!)
    drawCircle(
        color = sunCoreFill.copy(alpha = (0.12f + runW * 0.08f) * visibility),
        radius = radius * (1.85f + sin(clockSec * 1.8f) * 0.08f),
        center = Offset(cx, cy)
    )
    drawCircle(
        color = sunCoreFill.copy(alpha = (0.20f + runW * 0.08f) * visibility),
        radius = radius * 1.32f,
        center = Offset(cx, cy)
    )

    // Luminous sun disc + crisp line-art rim
    drawCircle(
        color = sunCoreFill.copy(alpha = 0.34f * visibility),
        radius = radius,
        center = Offset(cx, cy)
    )
    drawCircle(
        color = sunColor.copy(alpha = 0.92f * visibility),
        radius = radius,
        center = Offset(cx, cy),
        style = Stroke(width = fineStroke * 0.95f)
    )

    // 12 gently rotating alternating long/short sunburst rays
    val rayAngleOffset = clockSec * (0.26f + runW * (0.25f + speedIntensity * 0.25f))
    val pulse = 1f + sin(clockSec * 2.4f) * 0.08f
    for (i in 0 until 12) {
        val angle = rayAngleOffset + (i * (2.0 * PI / 12.0)).toFloat()
        val isMajor = (i % 2 == 0)
        val innerR = radius * 1.24f
        val outerR = radius * (if (isMajor) 1.72f else 1.48f) * pulse
        val cosA = cos(angle)
        val sinA = sin(angle)
        drawLine(
            color = sunColor.copy(alpha = (if (isMajor) 0.85f else 0.56f) * visibility),
            start = Offset(cx + cosA * innerR, cy + sinA * innerR),
            end = Offset(cx + cosA * outerR, cy + sinA * outerR),
            strokeWidth = fineStroke * (if (isMajor) 0.82f else 0.65f),
            cap = StrokeCap.Round
        )
    }

    // Subtle trailing golden breeze beams when sprinting after the sun
    if (runW > 0.08f) {
        for (i in 0..1) {
            val offsetY = if (i == 0) -radius * 0.45f else radius * 0.52f
            val len = (14f + speedIntensity * 12f + i * 4f) * u
            val startX = cx - radius * 1.75f
            drawLine(
                color = sunColor.copy(alpha = runW * 0.28f),
                start = Offset(startX, cy + offsetY),
                end = Offset(startX - len, cy + offsetY),
                strokeWidth = fineStroke * 0.58f,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Dark-mode astronomically accurate real-sky Moon (exact crescent / quarter / gibbous / full phase)
 * plus softly twinkling night stars.
 */
private fun DrawScope.drawRealPhaseMoonAndStars(
    cx: Float,
    cy: Float,
    radius: Float,
    moonPhase: MoonPhaseInfo,
    clockSec: Float,
    scrollUnits: Float,
    runW: Float,
    sleepW: Float,
    u: Float,
    fineStroke: Float,
    reusablePath: Path
) {
    val moonBright = Color(0xFFF6ECCE)
    val moonGlow = Color(0xFFDDE6FA)
    val illum = moonPhase.illumination.coerceIn(0f, 1f)
    val visibility = (1f - sleepW * 0.20f).coerceIn(0.75f, 1f)

    // Subtle twinkling stars in the upper night sky
    val starSpan = size.width * 0.82f
    for (i in 0 until 5) {
        val baseX = ((i * 67f + 22f) * u - scrollUnits * u * 0.14f * (0.6f + i * 0.12f))
        val sx = ((baseX % starSpan) + starSpan) % starSpan + size.width * 0.05f
        val sy = (11f + ((i * 19) % 28)) * u
        // Keep stars clear of the moon's immediate glow
        val dx = sx - cx
        val dy = sy - cy
        if (dx * dx + dy * dy > (radius * 2.1f) * (radius * 2.1f)) {
            val twinkle = 0.30f + 0.55f * (sin(clockSec * (1.4f + i * 0.53f) + i * 1.9f) * 0.5f + 0.5f)
            val starR = (1.0f + (i % 2) * 0.55f) * u
            drawCircle(
                color = moonGlow.copy(alpha = twinkle * 0.55f),
                radius = starR,
                center = Offset(sx, sy)
            )
        }
    }

    // Moonlight atmospheric halo scaled by real lunar illumination
    val glowStrength = (0.30f + 0.70f * illum) * visibility
    drawCircle(
        color = moonGlow.copy(alpha = (0.08f + runW * 0.04f) * glowStrength),
        radius = radius * 1.78f,
        center = Offset(cx, cy)
    )
    drawCircle(
        color = moonBright.copy(alpha = (0.12f + runW * 0.05f) * glowStrength),
        radius = radius * 1.28f,
        center = Offset(cx, cy)
    )

    // Natural mid-northern sky tilt (-12 deg)
    rotate(degrees = -12f, pivot = Offset(cx, cy)) {
        // Faint earthshine disc outline so even thin crescents / New Moon read clearly as the Moon
        drawCircle(
            color = moonGlow.copy(alpha = 0.07f * visibility),
            radius = radius,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = moonGlow.copy(alpha = 0.22f * visibility),
            radius = radius,
            center = Offset(cx, cy),
            style = Stroke(width = fineStroke * 0.55f)
        )

        when {
            illum >= 0.975f -> {
                // Full Moon
                drawCircle(
                    color = moonBright.copy(alpha = 0.42f * visibility),
                    radius = radius,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = moonBright.copy(alpha = 0.94f * visibility),
                    radius = radius,
                    center = Offset(cx, cy),
                    style = Stroke(width = fineStroke * 0.90f)
                )
                // Delicate minimalist lunar craters on full moon
                drawCircle(
                    color = moonBright.copy(alpha = 0.26f * visibility),
                    radius = radius * 0.22f,
                    center = Offset(cx - radius * 0.28f, cy - radius * 0.18f),
                    style = Stroke(width = fineStroke * 0.50f)
                )
                drawCircle(
                    color = moonBright.copy(alpha = 0.22f * visibility),
                    radius = radius * 0.15f,
                    center = Offset(cx + radius * 0.24f, cy + radius * 0.26f),
                    style = Stroke(width = fineStroke * 0.45f)
                )
            }

            illum > 0.025f -> {
                // Geometrically exact Crescent / Quarter / Gibbous phase path
                buildRealMoonLitPath(
                    path = reusablePath,
                    cx = cx,
                    cy = cy,
                    r = radius,
                    illumination = illum,
                    isWaxing = moonPhase.isWaxing
                )
                drawPath(
                    path = reusablePath,
                    color = moonBright.copy(alpha = (0.30f + 0.14f * illum) * visibility)
                )
                drawPath(
                    path = reusablePath,
                    color = moonBright.copy(alpha = 0.94f * visibility),
                    style = Stroke(
                        width = fineStroke * 0.88f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }
    }
}

/**
 * Builds the exact orthographic projection path of the sunlit portion of the Moon for any
 * [illumination] in (0, 1) and [isWaxing] direction (Northern Hemisphere: right limb lit when waxing,
 * left limb lit when waning). Reuses [path] for zero per-frame allocations.
 */
internal fun buildRealMoonLitPath(
    path: Path,
    cx: Float,
    cy: Float,
    r: Float,
    illumination: Float,
    isWaxing: Boolean
) {
    path.reset()
    val k = CIRCLE_BEZIER_K
    val tx = r * abs(1f - 2f * illumination)
    val isGibbous = illumination >= 0.5f

    if (isWaxing) {
        // Sunlit outer limb on RIGHT: North Pole -> Right -> South Pole
        path.moveTo(cx, cy - r)
        path.cubicTo(cx + r * k, cy - r, cx + r, cy - r * k, cx + r, cy)
        path.cubicTo(cx + r, cy + r * k, cx + r * k, cy + r, cx, cy + r)

        // Terminator returning South Pole -> North Pole:
        // Crescent curves right (+tx); Gibbous bulges left (-tx)
        val dir = if (isGibbous) -1f else 1f
        val signedTx = dir * tx
        path.cubicTo(cx + signedTx * k, cy + r, cx + signedTx, cy + r * k, cx + signedTx, cy)
        path.cubicTo(cx + signedTx, cy - r * k, cx + signedTx * k, cy - r, cx, cy - r)
    } else {
        // Sunlit outer limb on LEFT: North Pole -> Left -> South Pole
        path.moveTo(cx, cy - r)
        path.cubicTo(cx - r * k, cy - r, cx - r, cy - r * k, cx - r, cy)
        path.cubicTo(cx - r, cy + r * k, cx - r * k, cy + r, cx, cy + r)

        // Terminator returning South Pole -> North Pole:
        // Crescent curves left (-tx); Gibbous bulges right (+tx)
        val dir = if (isGibbous) 1f else -1f
        val signedTx = dir * tx
        path.cubicTo(cx + signedTx * k, cy + r, cx + signedTx, cy + r * k, cx + signedTx, cy)
        path.cubicTo(cx + signedTx, cy - r * k, cx + signedTx * k, cy - r, cx, cy - r)
    }
    path.close()
}
