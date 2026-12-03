package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Decoded transparent RGBA real photorealistic Persian leopard rig parts
 * loaded once per composition from `res/drawable/img_leopard_part_*.png`.
 */
internal class RealLeopardParts(
    val head: Bitmap,
    val torso: Bitmap,
    val tail: Bitmap,
    val hindLeg: Bitmap,
    val foreLeg: Bitmap
)

/**
 * Mutable pose state representing every anatomical joint of a single unified Persian leopard
 * in normalized stage units (`u`), with origin at `(anchorX, groundY)` (+X right, -Y up).
 *
 * `SLEEPING`, `SITTING`, `RUNNING`, and every transition frame evaluate into this exact same
 * skeleton, deforming the real photorealistic leopard's torso, 4 legs, tail, and head smoothly
 * on the GPU via `drawBitmapMesh` at native 60/120fps with zero sprite swaps.
 */
internal class MutableLeopardPose {
    // Spine chain (pelvis -> lumbar waist -> deep chest -> neck base -> skull)
    var hipX = 0f; var hipY = 0f
    var waistX = 0f; var waistY = 0f
    var chestX = 0f; var chestY = 0f
    var neckX = 0f; var neckY = 0f
    var headX = 0f; var headY = 0f
    var headAngleDeg = 0f

    // Expression & anatomical posture weights
    var eyeOpen01 = 1f
    var earFlatten01 = 0f
    var torsoDepthScale = 1f

    // 4-point cubic Bezier tail centerline (base at hip -> mid1 -> mid2 -> tip)
    var tail0X = 0f; var tail0Y = 0f
    var tail1X = 0f; var tail1Y = 0f
    var tail2X = 0f; var tail2Y = 0f
    var tail3X = 0f; var tail3Y = 0f

    // Hind legs: hip -> knee (stifle forward) -> hock (ankle back) -> paw
    var nearHindKneeX = 0f; var nearHindKneeY = 0f
    var nearHindHockX = 0f; var nearHindHockY = 0f
    var nearHindPawX = 0f; var nearHindPawY = 0f

    var farHindKneeX = 0f; var farHindKneeY = 0f
    var farHindHockX = 0f; var farHindHockY = 0f
    var farHindPawX = 0f; var farHindPawY = 0f

    // Fore legs: shoulder -> elbow (back) -> wrist -> paw
    var nearForeShoulderX = 0f; var nearForeShoulderY = 0f
    var nearForeElbowX = 0f; var nearForeElbowY = 0f
    var nearForeWristX = 0f; var nearForeWristY = 0f
    var nearForePawX = 0f; var nearForePawY = 0f

    var farForeShoulderX = 0f; var farForeShoulderY = 0f
    var farForeElbowX = 0f; var farForeElbowY = 0f
    var farForeWristX = 0f; var farForeWristY = 0f
    var farForePawX = 0f; var farForePawY = 0f

    fun copyFrom(src: MutableLeopardPose) {
        hipX = src.hipX; hipY = src.hipY
        waistX = src.waistX; waistY = src.waistY
        chestX = src.chestX; chestY = src.chestY
        neckX = src.neckX; neckY = src.neckY
        headX = src.headX; headY = src.headY
        headAngleDeg = src.headAngleDeg
        eyeOpen01 = src.eyeOpen01
        earFlatten01 = src.earFlatten01
        torsoDepthScale = src.torsoDepthScale

        tail0X = src.tail0X; tail0Y = src.tail0Y
        tail1X = src.tail1X; tail1Y = src.tail1Y
        tail2X = src.tail2X; tail2Y = src.tail2Y
        tail3X = src.tail3X; tail3Y = src.tail3Y

        nearHindKneeX = src.nearHindKneeX; nearHindKneeY = src.nearHindKneeY
        nearHindHockX = src.nearHindHockX; nearHindHockY = src.nearHindHockY
        nearHindPawX = src.nearHindPawX; nearHindPawY = src.nearHindPawY

        farHindKneeX = src.farHindKneeX; farHindKneeY = src.farHindKneeY
        farHindHockX = src.farHindHockX; farHindHockY = src.farHindHockY
        farHindPawX = src.farHindPawX; farHindPawY = src.farHindPawY

        nearForeShoulderX = src.nearForeShoulderX; nearForeShoulderY = src.nearForeShoulderY
        nearForeElbowX = src.nearForeElbowX; nearForeElbowY = src.nearForeElbowY
        nearForeWristX = src.nearForeWristX; nearForeWristY = src.nearForeWristY
        nearForePawX = src.nearForePawX; nearForePawY = src.nearForePawY

        farForeShoulderX = src.farForeShoulderX; farForeShoulderY = src.farForeShoulderY
        farForeElbowX = src.farForeElbowX; farForeElbowY = src.farForeElbowY
        farForeWristX = src.farForeWristX; farForeWristY = src.farForeWristY
        farForePawX = src.farForePawX; farForePawY = src.farForePawY
    }
}

/**
 * Reusable pre-allocated mesh vertex buffers, paints, and rects owned by [LeopardStageDriver]
 * so every 60/120fps GPU mesh draw allocates ZERO heap objects.
 */
internal class LeopardVectorRig {
    val poseOut = MutableLeopardPose()
    val poseA = MutableLeopardPose()
    val poseMid = MutableLeopardPose()
    val poseB = MutableLeopardPose()
    val poseTrotScratch = MutableLeopardPose()
    val poseGallopScratch = MutableLeopardPose()

    // Pre-allocated vertex grids for nativeCanvas.drawBitmapMesh (2 floats per vertex: x, y)
    val torsoVerts = FloatArray((TORSO_COLS + 1) * (TORSO_ROWS + 1) * 2)
    val tailVerts = FloatArray((TAIL_COLS + 1) * (TAIL_ROWS + 1) * 2)
    val legVerts = FloatArray((LEG_COLS + 1) * (LEG_ROWS + 1) * 2)

    val headRect: RectF by lazy(LazyThreadSafetyMode.NONE) { RectF() }
    val eyelidPath: Path by lazy(LazyThreadSafetyMode.NONE) { Path() }

    private val nearPaintBacking: Paint by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
    private val farPaintBacking: Paint by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
    private var cachedNearArgb: Int = 0
    private var cachedFarArgb: Int = 0
    private var nearFilterInit: Boolean = false
    private var farFilterInit: Boolean = false

    fun nearPaintFor(argb: Int): Paint {
        val p = nearPaintBacking
        if (!nearFilterInit || cachedNearArgb != argb) {
            p.colorFilter = PorterDuffColorFilter(argb, PorterDuff.Mode.SRC_IN)
            cachedNearArgb = argb
            nearFilterInit = true
        }
        return p
    }

    fun farPaintFor(argb: Int): Paint {
        val p = farPaintBacking
        if (!farFilterInit || cachedFarArgb != argb) {
            p.colorFilter = PorterDuffColorFilter(argb, PorterDuff.Mode.SRC_IN)
            cachedFarArgb = argb
            farFilterInit = true
        }
        return p
    }

    companion object {
        const val TORSO_COLS = 14
        const val TORSO_ROWS = 2
        const val TAIL_COLS = 16
        const val TAIL_ROWS = 2
        const val LEG_COLS = 2
        const val LEG_ROWS = 15
    }
}

/**
 * Real photorealistic Persian leopard GPU mesh-skinning renderer & continuous kinematic solver.
 *
 * Uses Android's hardware-accelerated `drawBitmapMesh` to smoothly bend the real spotted leopard's
 * torso, 4 muscular limbs, and long banded tail along continuous 60/120fps spline trajectories,
 * paired with a real spotted Persian leopard head with an animated blinking/sleeping eyelid.
 */
internal object LeopardSkeletonRenderer {

    private const val TWO_PI = (2.0 * PI).toFloat()

    /**
     * Evaluates the continuous Persian leopard skeleton pose for the current [LeopardMotionState].
     */
    fun evaluatePose(
        motion: LeopardMotionState,
        rig: LeopardVectorRig
    ): MutableLeopardPose {
        val from = motion.fromMood
        val to = motion.toMood
        val clock = motion.clockSec
        val breath = sin(motion.idlePhaseRad) * 0.5f + 0.5f
        val blink = computeNaturalBlink01(clock)

        if (from != to && motion.transitionProgress < 1f) {
            val t = smootherStep01(motion.transitionProgress)
            when {
                from == LeopardMood.SLEEPING && to == LeopardMood.SITTING -> {
                    fillSleepingPose(rig.poseA, breath, clock)
                    fillSphinxMidPose(rig.poseMid, breath, clock)
                    fillSittingPose(rig.poseB, breath, clock, blink)
                    blendQuadraticPose(rig.poseA, rig.poseMid, rig.poseB, t, rig.poseOut)
                }
                from == LeopardMood.SITTING && to == LeopardMood.SLEEPING -> {
                    fillSleepingPose(rig.poseA, breath, clock)
                    fillSphinxMidPose(rig.poseMid, breath, clock)
                    fillSittingPose(rig.poseB, breath, clock, blink)
                    blendQuadraticPose(rig.poseA, rig.poseMid, rig.poseB, 1f - t, rig.poseOut)
                }
                from == LeopardMood.SITTING && to == LeopardMood.RUNNING -> {
                    fillSittingPose(rig.poseA, breath, clock, blink)
                    fillCrouchMidPose(rig.poseMid, clock)
                    fillRunningPose(rig.poseB, motion.gallopPhase01, motion.smoothRunRate, rig)
                    blendQuadraticPose(rig.poseA, rig.poseMid, rig.poseB, t, rig.poseOut)
                }
                from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> {
                    fillSittingPose(rig.poseA, breath, clock, blink)
                    fillCrouchMidPose(rig.poseMid, clock)
                    fillRunningPose(rig.poseB, motion.gallopPhase01, motion.smoothRunRate, rig)
                    blendQuadraticPose(rig.poseA, rig.poseMid, rig.poseB, 1f - t, rig.poseOut)
                }
                else -> {
                    fillSittingPose(rig.poseOut, breath, clock, blink)
                }
            }
        } else {
            when (to) {
                LeopardMood.SLEEPING -> fillSleepingPose(rig.poseOut, breath, clock)
                LeopardMood.SITTING -> fillSittingPose(rig.poseOut, breath, clock, blink)
                LeopardMood.RUNNING -> fillRunningPose(rig.poseOut, motion.gallopPhase01, motion.smoothRunRate, rig)
            }
        }
        return rig.poseOut
    }

    /**
     * Curled, peacefully sleeping real Persian leopard facing right with head resting on crossed forepaws.
     */
    private fun fillSleepingPose(out: MutableLeopardPose, breath: Float, clockSec: Float) {
        val ribLift = breath * 1.15f
        val tailPulse = sin(clockSec * 0.85f) * 0.65f

        out.hipX = -19.5f; out.hipY = -9.6f - ribLift * 0.30f
        out.waistX = -5.5f; out.waistY = -13.4f - ribLift
        out.chestX = 10.0f; out.chestY = -11.8f - ribLift * 0.82f
        out.neckX = 18.0f; out.neckY = -10.2f - ribLift * 0.35f
        out.headX = 24.0f; out.headY = -9.6f - ribLift * 0.14f
        out.headAngleDeg = 12f

        out.eyeOpen01 = 0f
        out.earFlatten01 = 0.20f
        out.torsoDepthScale = 1.00f

        // Long plush spotted tail resting gracefully behind and gently curling along the floor
        out.tail0X = out.hipX - 6.0f; out.tail0Y = out.hipY + 2.6f
        out.tail1X = -35.0f; out.tail1Y = -6.0f
        out.tail2X = -46.0f; out.tail2Y = -3.4f
        out.tail3X = -56.0f + tailPulse; out.tail3Y = -3.8f + tailPulse * 0.25f

        // Smoothly tucked resting hind legs (gentle open curve so fur mesh never kinks!)
        out.nearHindKneeX = -14.0f; out.nearHindKneeY = -7.5f
        out.nearHindHockX = -19.5f; out.nearHindHockY = -4.2f
        out.nearHindPawX = -11.5f; out.nearHindPawY = -2.2f

        out.farHindKneeX = -16.2f; out.farHindKneeY = -6.8f
        out.farHindHockX = -21.8f; out.farHindHockY = -3.8f
        out.farHindPawX = -14.2f; out.farHindPawY = -2.0f

        // Forelegs stretched forward smoothly under the resting chin
        out.nearForeShoulderX = out.chestX + 0.5f; out.nearForeShoulderY = out.chestY + 1.5f
        out.nearForeElbowX = 13.5f; out.nearForeElbowY = -5.4f
        out.nearForeWristX = 22.5f; out.nearForeWristY = -3.2f
        out.nearForePawX = 29.5f; out.nearForePawY = -2.0f

        out.farForeShoulderX = out.chestX + 2.8f; out.farForeShoulderY = out.chestY + 1.8f
        out.farForeElbowX = 16.0f; out.farForeElbowY = -5.0f
        out.farForeWristX = 25.0f; out.farForeWristY = -3.0f
        out.farForePawX = 32.0f; out.farForePawY = -1.9f
    }

    /**
     * Intermediate sphinx posture between SLEEPING and SITTING.
     */
    private fun fillSphinxMidPose(out: MutableLeopardPose, breath: Float, clockSec: Float) {
        val tailSway = sin(clockSec * 1.3f) * 1.1f

        out.hipX = -17.5f; out.hipY = -10.5f
        out.waistX = -6.0f; out.waistY = -16.2f - breath * 0.35f
        out.chestX = 7.0f; out.chestY = -21.2f - breath * 0.45f
        out.neckX = 14.2f; out.neckY = -26.0f
        out.headX = 20.4f; out.headY = -29.2f
        out.headAngleDeg = 3f

        out.eyeOpen01 = 0.68f
        out.earFlatten01 = 0.05f
        out.torsoDepthScale = 0.98f

        out.tail0X = out.hipX - 5.8f; out.tail0Y = out.hipY + 2.6f
        out.tail1X = -34.0f; out.tail1Y = -7.2f
        out.tail2X = -45.0f; out.tail2Y = -4.2f
        out.tail3X = -53.0f + tailSway; out.tail3Y = -10.5f

        out.nearHindKneeX = -11.5f; out.nearHindKneeY = -9.6f
        out.nearHindHockX = -18.2f; out.nearHindHockY = -4.8f
        out.nearHindPawX = -9.5f; out.nearHindPawY = -2.2f

        out.farHindKneeX = -13.8f; out.farHindKneeY = -8.8f
        out.farHindHockX = -20.4f; out.farHindHockY = -4.4f
        out.farHindPawX = -12.0f; out.farHindPawY = -2.0f

        out.nearForeShoulderX = out.chestX + 0.5f; out.nearForeShoulderY = out.chestY + 2.2f
        out.nearForeElbowX = 8.4f; out.nearForeElbowY = -11.2f
        out.nearForeWristX = 14.2f; out.nearForeWristY = -5.2f
        out.nearForePawX = 18.8f; out.nearForePawY = -2.2f

        out.farForeShoulderX = out.chestX + 2.8f; out.farForeShoulderY = out.chestY + 2.4f
        out.farForeElbowX = 11.4f; out.farForeElbowY = -10.8f
        out.farForeWristX = 17.2f; out.farForeWristY = -4.8f
        out.farForePawX = 22.0f; out.farForePawY = -2.0f
    }

    /**
     * Regal seated real Persian leopard facing right with proud upright chest, straight forelegs,
     * muscular resting haunch, alert golden eye (with slow natural blink), and swaying tail.
     */
    private fun fillSittingPose(
        out: MutableLeopardPose,
        breath: Float,
        clockSec: Float,
        blink01: Float
    ) {
        val chestLift = breath * 0.72f
        val tailSwishX = sin(clockSec * 1.15f) * 2.0f
        val tailSwishY = cos(clockSec * 1.15f) * 1.5f

        out.hipX = -14.8f; out.hipY = -11.4f
        out.waistX = -7.6f; out.waistY = -20.8f - chestLift * 0.4f
        out.chestX = 2.6f; out.chestY = -30.5f - chestLift
        out.neckX = 7.8f; out.neckY = -37.2f - chestLift
        out.headX = 13.4f; out.headY = -42.0f - chestLift * 0.85f
        out.headAngleDeg = -2f

        out.eyeOpen01 = blink01
        out.earFlatten01 = 0f
        out.torsoDepthScale = 0.96f

        // Plush real spotted tail sweeping gracefully along ground behind and curling up softly
        out.tail0X = out.hipX - 5.2f; out.tail0Y = out.hipY + 3.2f
        out.tail1X = -29.5f; out.tail1Y = -4.2f
        out.tail2X = -42.5f + tailSwishX * 0.5f; out.tail2Y = -5.5f + tailSwishY * 0.4f
        out.tail3X = -48.0f + tailSwishX; out.tail3Y = -17.5f + tailSwishY

        // Folded muscular hind thigh planted firmly on the ground
        out.nearHindKneeX = -8.4f; out.nearHindKneeY = -13.0f
        out.nearHindHockX = -15.4f; out.nearHindHockY = -5.2f
        out.nearHindPawX = -4.8f; out.nearHindPawY = -2.2f

        out.farHindKneeX = -10.8f; out.farHindKneeY = -12.0f
        out.farHindHockX = -17.8f; out.farHindHockY = -4.8f
        out.farHindPawX = -7.6f; out.farHindPawY = -2.0f

        // Straight, poised upright spotted forelegs supporting the proud chest
        out.nearForeShoulderX = out.chestX + 0.5f; out.nearForeShoulderY = out.chestY + 2.8f
        out.nearForeElbowX = 4.6f; out.nearForeElbowY = -18.0f
        out.nearForeWristX = 7.6f; out.nearForeWristY = -7.6f
        out.nearForePawX = 9.4f; out.nearForePawY = -2.2f

        out.farForeShoulderX = out.chestX + 3.2f; out.farForeShoulderY = out.chestY + 3.0f
        out.farForeElbowX = 8.2f; out.farForeElbowY = -17.6f
        out.farForeWristX = 11.4f; out.farForeWristY = -7.2f
        out.farForePawX = 13.4f; out.farForePawY = -2.0f
    }

    /**
     * Predatory four-legged coiled crouch / stride transition stance between SITTING and RUNNING.
     */
    private fun fillCrouchMidPose(out: MutableLeopardPose, clockSec: Float) {
        val tailBalance = sin(clockSec * 2.1f) * 1.4f

        out.hipX = -18.0f; out.hipY = -20.5f
        out.waistX = -3.2f; out.waistY = -22.2f
        out.chestX = 12.2f; out.chestY = -21.8f
        out.neckX = 20.4f; out.neckY = -24.8f
        out.headX = 27.2f; out.headY = -27.2f
        out.headAngleDeg = 4f

        out.eyeOpen01 = 1f
        out.earFlatten01 = 0.22f
        out.torsoDepthScale = 0.92f

        out.tail0X = out.hipX - 5.5f; out.tail0Y = out.hipY + 1.0f
        out.tail1X = -34.5f; out.tail1Y = -14.5f
        out.tail2X = -47.5f; out.tail2Y = -15.0f + tailBalance * 0.5f
        out.tail3X = -56.0f; out.tail3Y = -23.0f + tailBalance

        out.nearHindKneeX = -12.0f; out.nearHindKneeY = -13.2f
        out.nearHindHockX = -21.5f; out.nearHindHockY = -8.4f
        out.nearHindPawX = -18.0f; out.nearHindPawY = -2.2f

        out.farHindKneeX = -15.2f; out.farHindKneeY = -13.4f
        out.farHindHockX = -24.8f; out.farHindHockY = -8.6f
        out.farHindPawX = -22.2f; out.farHindPawY = -2.0f

        out.nearForeShoulderX = out.chestX + 0.2f; out.nearForeShoulderY = out.chestY + 2.4f
        out.nearForeElbowX = 10.6f; out.nearForeElbowY = -12.8f
        out.nearForeWristX = 16.4f; out.nearForeWristY = -6.6f
        out.nearForePawX = 19.6f; out.nearForePawY = -2.2f

        out.farForeShoulderX = out.chestX + 2.6f; out.farForeShoulderY = out.chestY + 2.4f
        out.farForeElbowX = 14.8f; out.farForeElbowY = -12.4f
        out.farForeWristX = 22.0f; out.farForeWristY = -6.4f
        out.farForePawX = 25.4f; out.farForePawY = -2.0f
    }

    /**
     * Biomechanically authentic Persian leopard locomotion blending smoothly between:
     * - **Diagonal Trot (یورتمه)** at slow pace / high latency (opposite diagonal leg pairs move
     *   in unison, steady spine, hind paws track near forepaws without overlapping ahead).
     * - **Spring-Spine Rotary Gallop (تاخت)** at medium-to-fast pace (trailing hind -> leading hind
     *   -> extended airborne flight -> trailing fore -> leading fore -> gathered airborne flight where
     *   the flexible spine coils like a spring and muscular hind legs sweep forward BETWEEN and AHEAD
     *   of the forelegs before exploding into the next bound, counterbalanced by the long tail).
     */
    private fun fillRunningPose(
        out: MutableLeopardPose,
        phase01: Float,
        runRate: Float,
        rig: LeopardVectorRig
    ) {
        val p = ((phase01 % 1f) + 1f) % 1f
        val speedNorm = ((runRate - 0.95f) / (2.65f - 0.95f)).coerceIn(0f, 1f)
        // Very slow ping (<= ~0.04 speedNorm) -> pure Trot; normal/fast ping (>= 0.38) -> pure Rotary Gallop
        val gallopBlend = smootherStep01((speedNorm - 0.04f) / 0.34f)

        when {
            gallopBlend >= 0.999f -> fillRotaryGallopPose(out, p, speedNorm)
            gallopBlend <= 0.001f -> fillDiagonalTrotPose(out, p, speedNorm)
            else -> {
                fillDiagonalTrotPose(rig.poseTrotScratch, p, speedNorm)
                fillRotaryGallopPose(rig.poseGallopScratch, p, speedNorm)
                blendLinearPose(rig.poseTrotScratch, rig.poseGallopScratch, gallopBlend, out)
            }
        }
    }

    /**
     * Authentic feline Rotary Gallop (تاخت سریع پلنگ):
     * - `p ≈ 0.00`: Extended airborne suspension (پرواز کشیده) — spine stretched taut like a spring,
     *   all 4 paws off ground, forelegs reaching far ahead, muscular hind legs thrusting far back.
     * - `p ≈ 0.12 -> 0.22`: Trailing foreleg then leading foreleg plant and vault forward.
     * - `p ≈ 0.50`: Gathered airborne suspension (جمع شدن فنری) — spine arches strongly upward storing
     *   elastic energy; hind legs sweep far forward BETWEEN and AHEAD of the sweeping-back forelegs!
     * - `p ≈ 0.58 -> 0.68`: Trailing hind leg then leading hind leg strike forward beneath the chest
     *   and explode backward as the spine snaps into full extension!
     */
    private fun fillRotaryGallopPose(
        out: MutableLeopardPose,
        p: Float,
        speedNorm: Float
    ) {
        val theta = p * TWO_PI
        val stretch = cos(theta)       // +1 at p=0.00 (full extension), -1 at p=0.50 (peak coiled gather)
        val gather = -stretch          // +1 at p=0.50 (flexion), -1 at p=0.00 (extension)
        val pitchWave = sin(theta)     // +1 at p=0.25 (fore landing dip), -1 at p=0.75 (hind propulsion lift)

        // Two distinct airborne suspension moments: big extended leap (p=0.00) + compact gathered flight (p=0.50)
        val extFlight = powPositive(stretch, 1.55f) * (3.8f + speedNorm * 2.6f)
        val gathFlight = powPositive(gather, 1.55f) * (2.0f + speedNorm * 1.6f)
        val baseBodyY = -24.8f - extFlight - gathFlight

        // Spring-like flexible spine: pelvis surges dramatically forward during flexion, extends far back in leap
        val halfSpine = 16.8f + stretch * (4.6f + speedNorm * 1.4f)
        val pelvisSurgeX = max(0f, gather) * (2.4f + speedNorm * 0.8f)

        out.hipX = -halfSpine - 1.0f + pelvisSurgeX
        out.chestX = halfSpine - 0.8f + pelvisSurgeX * 0.18f

        // Physically grounded body pitch: chest dips gently on foreleg catch (0.25), rises powerfully on hind push-off (0.75)
        out.hipY = baseBodyY + 1.6f - pitchWave * (2.8f + speedNorm * 0.8f) - max(0f, gather) * 1.2f
        out.chestY = baseBodyY + 0.6f + pitchWave * (2.6f + speedNorm * 0.8f)

        // Lumbar spring arch: taut & flat in full extension (0.00), strongly flexed upward in gather (0.50)
        out.waistX = out.hipX * 0.52f + out.chestX * 0.48f
        val lumbarArch = 0.9f + max(0f, gather) * (6.2f + speedNorm * 1.8f)
        out.waistY = (out.hipY + out.chestY) * 0.5f - lumbarArch

        // Predator head stabilization: skull stays steady & forward-locked on target despite spine oscillation
        out.neckX = out.chestX + 7.8f + stretch * 1.1f
        out.neckY = out.chestY - 2.4f - pitchWave * 1.2f
        out.headX = out.neckX + 6.5f + stretch * 0.45f
        out.headY = out.neckY - 2.1f - pitchWave * 0.8f
        out.headAngleDeg = 1.8f + pitchWave * 1.8f

        out.eyeOpen01 = 1f
        out.earFlatten01 = 0.48f + speedNorm * 0.28f
        out.torsoDepthScale = 0.89f - max(0f, stretch) * 0.03f

        // Long counterbalance tail (60–90 cm): streams sleekly behind during extended flight, whips upward on gather
        val tailWhip1 = sin(theta - 0.70f)
        val tailWhip2 = sin(theta - 1.55f)
        val tailWhip3 = sin(theta - 2.35f)
        val tailStretch = stretch * (2.2f + speedNorm * 1.0f)
        out.tail0X = out.hipX - 5.4f
        out.tail0Y = out.hipY + 0.6f
        out.tail1X = out.hipX - 20.5f - tailStretch
        out.tail1Y = out.hipY + 2.2f + tailWhip1 * (4.4f + speedNorm * 1.4f) - max(0f, gather) * 2.0f
        out.tail2X = out.hipX - 36.5f - tailStretch * 1.3f
        out.tail2Y = out.hipY - 2.2f + tailWhip2 * (7.2f + speedNorm * 2.0f) - max(0f, gather) * 3.2f
        out.tail3X = out.hipX - 50.5f - tailStretch * 1.2f
        out.tail3Y = out.hipY - 7.5f + tailWhip3 * (8.4f + speedNorm * 2.2f)

        // Exact feline rotary gallop footfall sequence:
        // 1) farHind (0.60) -> 2) nearHind (0.70) -> [Extended Flight ~0.92..0.11]
        // -> 3) farFore (0.11) -> 4) nearFore (0.20) -> [Gathered Flight ~0.42..0.60 with hind-over-fore overlap!]
        val stanceFrac = 0.24f - speedNorm * 0.03f

        // Powerful hindquarters: swing far forward BETWEEN & AHEAD of forelegs (+6..+10u), drive explosively back (-33..-37u)
        solveGallopHindLeg(
            hipX = out.hipX - 0.6f,
            hipY = out.hipY,
            phase01 = p,
            touchPhase = 0.60f,
            stanceFrac = stanceFrac,
            touchX = 6.2f + speedNorm * 2.8f,
            liftOffX = -32.0f - speedNorm * 4.2f,
            swingLift = 8.4f + speedNorm * 2.4f,
            outKnee = { x, y -> out.farHindKneeX = x; out.farHindKneeY = y },
            outHock = { x, y -> out.farHindHockX = x; out.farHindHockY = y },
            outPaw = { x, y -> out.farHindPawX = x; out.farHindPawY = y }
        )
        solveGallopHindLeg(
            hipX = out.hipX + 0.6f,
            hipY = out.hipY,
            phase01 = p,
            touchPhase = 0.70f,
            stanceFrac = stanceFrac,
            touchX = 8.6f + speedNorm * 3.0f,
            liftOffX = -30.4f - speedNorm * 4.0f,
            swingLift = 8.8f + speedNorm * 2.4f,
            outKnee = { x, y -> out.nearHindKneeX = x; out.nearHindKneeY = y },
            outHock = { x, y -> out.nearHindHockX = x; out.nearHindHockY = y },
            outPaw = { x, y -> out.nearHindPawX = x; out.nearHindPawY = y }
        )

        // Agile forelegs: reach far forward (+31..+37u), vault cleanly back underneath belly (-8..-13u)
        out.farForeShoulderX = out.chestX + 1.8f
        out.farForeShoulderY = out.chestY + 2.1f
        solveGallopForeLeg(
            shoulderX = out.farForeShoulderX,
            shoulderY = out.farForeShoulderY,
            phase01 = p,
            touchPhase = 0.11f,
            stanceFrac = stanceFrac,
            touchX = 31.0f + speedNorm * 4.2f,
            liftOffX = -8.8f - speedNorm * 3.2f,
            swingLift = 9.0f + speedNorm * 2.4f,
            outElbow = { x, y -> out.farForeElbowX = x; out.farForeElbowY = y },
            outWrist = { x, y -> out.farForeWristX = x; out.farForeWristY = y },
            outPaw = { x, y -> out.farForePawX = x; out.farForePawY = y }
        )

        out.nearForeShoulderX = out.chestX - 0.4f
        out.nearForeShoulderY = out.chestY + 2.1f
        solveGallopForeLeg(
            shoulderX = out.nearForeShoulderX,
            shoulderY = out.nearForeShoulderY,
            phase01 = p,
            touchPhase = 0.20f,
            stanceFrac = stanceFrac,
            touchX = 33.4f + speedNorm * 4.4f,
            liftOffX = -6.8f - speedNorm * 3.0f,
            swingLift = 9.4f + speedNorm * 2.4f,
            outElbow = { x, y -> out.nearForeElbowX = x; out.nearForeElbowY = y },
            outWrist = { x, y -> out.nearForeWristX = x; out.nearForeWristY = y },
            outPaw = { x, y -> out.nearForePawX = x; out.nearForePawY = y }
        )
    }

    /**
     * Authentic feline Diagonal Trot (یورتمه پلنگ) for slower cruising speeds:
     * - Opposite diagonal leg pairs move in unison: `(nearFore + farHind)` at phase `0.00`,
     *   `(farFore + nearHind)` at phase `0.50`.
     * - Steady, poised spine with gentle 2-beat suspension bounce.
     * - Hind paws direct-register near the forepaw track WITHOUT crossing ahead between forelegs.
     */
    private fun fillDiagonalTrotPose(
        out: MutableLeopardPose,
        p: Float,
        speedNorm: Float
    ) {
        val theta = p * TWO_PI
        val doubleBounce = (cos(theta * 2f) * 0.5f + 0.5f) * (1.8f + speedNorm * 0.8f)
        val baseBodyY = -24.4f - doubleBounce

        out.hipX = -17.8f
        out.hipY = baseBodyY + 1.4f + sin(theta * 2f) * 0.6f
        out.chestX = 16.4f
        out.chestY = baseBodyY + 0.6f - sin(theta * 2f) * 0.6f
        out.waistX = -0.7f
        out.waistY = (out.hipY + out.chestY) * 0.5f - 1.6f

        out.neckX = out.chestX + 7.6f
        out.neckY = out.chestY - 3.2f
        out.headX = out.neckX + 6.2f
        out.headY = out.neckY - 2.6f
        out.headAngleDeg = 0.8f + sin(theta * 2f) * 0.8f

        out.eyeOpen01 = 1f
        out.earFlatten01 = 0.14f
        out.torsoDepthScale = 0.92f

        // Graceful low-slung counterbalance tail gently undulating in rhythm
        val tailSway = sin(theta - 0.6f)
        out.tail0X = out.hipX - 5.4f
        out.tail0Y = out.hipY + 1.0f
        out.tail1X = out.hipX - 20.0f
        out.tail1Y = out.hipY + 5.2f + tailSway * 1.8f
        out.tail2X = out.hipX - 35.5f
        out.tail2Y = out.hipY + 6.4f + sin(theta - 1.5f) * 2.8f
        out.tail3X = out.hipX - 48.5f
        out.tail3Y = out.hipY + 1.2f + sin(theta - 2.3f) * 3.8f

        val trotStance = 0.46f
        // Diagonal Pair A (phase 0.00): farHind + nearFore
        // Diagonal Pair B (phase 0.50): nearHind + farFore
        solveGallopHindLeg(
            hipX = out.hipX - 0.8f,
            hipY = out.hipY,
            phase01 = p,
            touchPhase = 0.00f,
            stanceFrac = trotStance,
            touchX = -5.2f,
            liftOffX = -27.2f,
            swingLift = 5.4f,
            outKnee = { x, y -> out.farHindKneeX = x; out.farHindKneeY = y },
            outHock = { x, y -> out.farHindHockX = x; out.farHindHockY = y },
            outPaw = { x, y -> out.farHindPawX = x; out.farHindPawY = y }
        )
        solveGallopHindLeg(
            hipX = out.hipX + 0.6f,
            hipY = out.hipY,
            phase01 = p,
            touchPhase = 0.50f,
            stanceFrac = trotStance,
            touchX = -4.2f,
            liftOffX = -26.2f,
            swingLift = 5.6f,
            outKnee = { x, y -> out.nearHindKneeX = x; out.nearHindKneeY = y },
            outHock = { x, y -> out.nearHindHockX = x; out.nearHindHockY = y },
            outPaw = { x, y -> out.nearHindPawX = x; out.nearHindPawY = y }
        )

        out.farForeShoulderX = out.chestX + 1.8f
        out.farForeShoulderY = out.chestY + 2.2f
        solveGallopForeLeg(
            shoulderX = out.farForeShoulderX,
            shoulderY = out.farForeShoulderY,
            phase01 = p,
            touchPhase = 0.50f,
            stanceFrac = trotStance,
            touchX = 27.0f,
            liftOffX = 4.6f,
            swingLift = 5.6f,
            outElbow = { x, y -> out.farForeElbowX = x; out.farForeElbowY = y },
            outWrist = { x, y -> out.farForeWristX = x; out.farForeWristY = y },
            outPaw = { x, y -> out.farForePawX = x; out.farForePawY = y }
        )

        out.nearForeShoulderX = out.chestX - 0.4f
        out.nearForeShoulderY = out.chestY + 2.2f
        solveGallopForeLeg(
            shoulderX = out.nearForeShoulderX,
            shoulderY = out.nearForeShoulderY,
            phase01 = p,
            touchPhase = 0.00f,
            stanceFrac = trotStance,
            touchX = 25.8f,
            liftOffX = 3.4f,
            swingLift = 5.8f,
            outElbow = { x, y -> out.nearForeElbowX = x; out.nearForeElbowY = y },
            outWrist = { x, y -> out.nearForeWristX = x; out.nearForeWristY = y },
            outPaw = { x, y -> out.nearForePawX = x; out.nearForePawY = y }
        )
    }

    /**
     * Evaluates a C¹-continuous paw trajectory over a 1-cycle stride:
     * - Stance `[0, stanceFrac]`: flat ground-speed sweep from [touchX] to [liftOffX] (`pawY = -2.0`).
     * - Swing `[stanceFrac, 1]`: Hermite loop matching stance tangents at liftoff & touchdown for
     *   authentic follow-through kick, forward reach overshoot, and smooth airborne clearance.
     */
    private inline fun evalFootfallTrajectory(
        phase01: Float,
        touchPhase: Float,
        stanceFrac: Float,
        touchX: Float,
        liftOffX: Float,
        swingLift: Float,
        outPaw: (Float, Float) -> Unit
    ) {
        var local = (phase01 - touchPhase) % 1f
        if (local < 0f) local += 1f

        if (local <= stanceFrac) {
            val u = local / stanceFrac
            val pawX = touchX + (liftOffX - touchX) * u
            outPaw(pawX, -2.0f)
        } else {
            val swingFrac = 1f - stanceFrac
            val v = (local - stanceFrac) / swingFrac
            val v2 = v * v
            val v3 = v2 * v
            // C¹ Hermite tangents scaled for organic follow-through kick & ground-speed-matched landing
            val tangent = (liftOffX - touchX) * (swingFrac / stanceFrac) * 0.34f
            val h00 = 2f * v3 - 3f * v2 + 1f
            val h10 = v3 - 2f * v2 + v
            val h01 = -2f * v3 + 3f * v2
            val h11 = v3 - v2
            val pawX = h00 * liftOffX + h10 * tangent + h01 * touchX + h11 * tangent

            val s = sin(v * PI.toFloat()).coerceAtLeast(0f)
            val lift = powPositive(s, 0.90f) * swingLift
            outPaw(pawX, (-2.0f - lift).coerceAtMost(-1.9f))
        }
    }

    private inline fun solveGallopHindLeg(
        hipX: Float,
        hipY: Float,
        phase01: Float,
        touchPhase: Float,
        stanceFrac: Float,
        touchX: Float,
        liftOffX: Float,
        swingLift: Float,
        outKnee: (Float, Float) -> Unit,
        outHock: (Float, Float) -> Unit,
        outPaw: (Float, Float) -> Unit
    ) {
        evalFootfallTrajectory(phase01, touchPhase, stanceFrac, touchX, liftOffX, swingLift) { pawX, pawY ->
            val dx = pawX - hipX
            val dy = pawY - hipY
            val rearExtension = ((-dx) / 16f).coerceIn(0f, 1f)
            val forwardTuck = (dx / 18f).coerceIn(0f, 1f)

            // Muscular thigh driving forward (stifle bends ahead) and springy hock angled behind
            val kneeX = hipX + dx * 0.36f + (5.8f - rearExtension * 1.8f + forwardTuck * 1.4f)
            val kneeY = (hipY + dy * 0.38f + 1.0f - forwardTuck * 1.6f).coerceAtMost(pawY - 3.6f)

            val hockX = hipX + dx * 0.70f - (5.6f - rearExtension * 2.8f)
            val hockY = (hipY + dy * 0.70f - 0.8f).coerceAtMost(pawY - 2.0f)

            outKnee(kneeX, kneeY)
            outHock(hockX, hockY)
            outPaw(pawX, pawY)
        }
    }

    private inline fun solveGallopForeLeg(
        shoulderX: Float,
        shoulderY: Float,
        phase01: Float,
        touchPhase: Float,
        stanceFrac: Float,
        touchX: Float,
        liftOffX: Float,
        swingLift: Float,
        outElbow: (Float, Float) -> Unit,
        outWrist: (Float, Float) -> Unit,
        outPaw: (Float, Float) -> Unit
    ) {
        evalFootfallTrajectory(phase01, touchPhase, stanceFrac, touchX, liftOffX, swingLift) { pawX, pawY ->
            val dx = pawX - shoulderX
            val dy = pawY - shoulderY
            val airTuck = ((-2.0f - pawY) / 7.5f).coerceIn(0f, 1f)
            val reachForward = (dx / 18f).coerceIn(0f, 1f)

            // Feline elbow trails naturally backward; wrist tucks gracefully in flight & locks taut on landing
            val elbowX = shoulderX + dx * 0.34f - (3.4f - reachForward * 1.4f)
            val elbowY = (shoulderY + dy * 0.42f + 1.0f - airTuck * 1.2f).coerceAtMost(pawY - 3.4f)

            val wristX = shoulderX + dx * 0.72f + (1.6f + airTuck * 2.4f - reachForward * 0.8f)
            val wristY = (shoulderY + dy * 0.72f - airTuck * 1.8f).coerceAtMost(pawY - 1.9f)

            outElbow(elbowX, elbowY)
            outWrist(wristX, wristY)
            outPaw(pawX, pawY)
        }
    }

    private fun powPositive(v: Float, exp: Float): Float {
        if (v <= 0f) return 0f
        return Math.pow(v.toDouble(), exp.toDouble()).toFloat()
    }

    private fun blendLinearPose(
        a: MutableLeopardPose,
        b: MutableLeopardPose,
        t: Float,
        out: MutableLeopardPose
    ) {
        val inv = 1f - t
        fun l(va: Float, vb: Float): Float = va * inv + vb * t

        out.hipX = l(a.hipX, b.hipX); out.hipY = l(a.hipY, b.hipY)
        out.waistX = l(a.waistX, b.waistX); out.waistY = l(a.waistY, b.waistY)
        out.chestX = l(a.chestX, b.chestX); out.chestY = l(a.chestY, b.chestY)
        out.neckX = l(a.neckX, b.neckX); out.neckY = l(a.neckY, b.neckY)
        out.headX = l(a.headX, b.headX); out.headY = l(a.headY, b.headY)
        out.headAngleDeg = l(a.headAngleDeg, b.headAngleDeg)

        out.eyeOpen01 = l(a.eyeOpen01, b.eyeOpen01).coerceIn(0f, 1f)
        out.earFlatten01 = l(a.earFlatten01, b.earFlatten01).coerceIn(0f, 1f)
        out.torsoDepthScale = l(a.torsoDepthScale, b.torsoDepthScale)

        out.tail0X = l(a.tail0X, b.tail0X); out.tail0Y = l(a.tail0Y, b.tail0Y)
        out.tail1X = l(a.tail1X, b.tail1X); out.tail1Y = l(a.tail1Y, b.tail1Y)
        out.tail2X = l(a.tail2X, b.tail2X); out.tail2Y = l(a.tail2Y, b.tail2Y)
        out.tail3X = l(a.tail3X, b.tail3X); out.tail3Y = l(a.tail3Y, b.tail3Y)

        out.nearHindKneeX = l(a.nearHindKneeX, b.nearHindKneeX); out.nearHindKneeY = l(a.nearHindKneeY, b.nearHindKneeY)
        out.nearHindHockX = l(a.nearHindHockX, b.nearHindHockX); out.nearHindHockY = l(a.nearHindHockY, b.nearHindHockY)
        out.nearHindPawX = l(a.nearHindPawX, b.nearHindPawX); out.nearHindPawY = l(a.nearHindPawY, b.nearHindPawY).coerceAtMost(-1.8f)

        out.farHindKneeX = l(a.farHindKneeX, b.farHindKneeX); out.farHindKneeY = l(a.farHindKneeY, b.farHindKneeY)
        out.farHindHockX = l(a.farHindHockX, b.farHindHockX); out.farHindHockY = l(a.farHindHockY, b.farHindHockY)
        out.farHindPawX = l(a.farHindPawX, b.farHindPawX); out.farHindPawY = l(a.farHindPawY, b.farHindPawY).coerceAtMost(-1.8f)

        out.nearForeShoulderX = l(a.nearForeShoulderX, b.nearForeShoulderX); out.nearForeShoulderY = l(a.nearForeShoulderY, b.nearForeShoulderY)
        out.nearForeElbowX = l(a.nearForeElbowX, b.nearForeElbowX); out.nearForeElbowY = l(a.nearForeElbowY, b.nearForeElbowY)
        out.nearForeWristX = l(a.nearForeWristX, b.nearForeWristX); out.nearForeWristY = l(a.nearForeWristY, b.nearForeWristY)
        out.nearForePawX = l(a.nearForePawX, b.nearForePawX); out.nearForePawY = l(a.nearForePawY, b.nearForePawY).coerceAtMost(-1.8f)

        out.farForeShoulderX = l(a.farForeShoulderX, b.farForeShoulderX); out.farForeShoulderY = l(a.farForeShoulderY, b.farForeShoulderY)
        out.farForeElbowX = l(a.farForeElbowX, b.farForeElbowX); out.farForeElbowY = l(a.farForeElbowY, b.farForeElbowY)
        out.farForeWristX = l(a.farForeWristX, b.farForeWristX); out.farForeWristY = l(a.farForeWristY, b.farForeWristY)
        out.farForePawX = l(a.farForePawX, b.farForePawX); out.farForePawY = l(a.farForePawY, b.farForePawY).coerceAtMost(-1.8f)
    }

    private fun blendQuadraticPose(
        a: MutableLeopardPose,
        mid: MutableLeopardPose,
        b: MutableLeopardPose,
        t: Float,
        out: MutableLeopardPose
    ) {
        val u = 1f - t
        val wA = u * u
        val wM = 2f * u * t
        val wB = t * t

        fun q(va: Float, vm: Float, vb: Float): Float = va * wA + vm * wM + vb * wB

        out.hipX = q(a.hipX, mid.hipX, b.hipX); out.hipY = q(a.hipY, mid.hipY, b.hipY)
        out.waistX = q(a.waistX, mid.waistX, b.waistX); out.waistY = q(a.waistY, mid.waistY, b.waistY)
        out.chestX = q(a.chestX, mid.chestX, b.chestX); out.chestY = q(a.chestY, mid.chestY, b.chestY)
        out.neckX = q(a.neckX, mid.neckX, b.neckX); out.neckY = q(a.neckY, mid.neckY, b.neckY)
        out.headX = q(a.headX, mid.headX, b.headX); out.headY = q(a.headY, mid.headY, b.headY)
        out.headAngleDeg = q(a.headAngleDeg, mid.headAngleDeg, b.headAngleDeg)

        out.eyeOpen01 = q(a.eyeOpen01, mid.eyeOpen01, b.eyeOpen01).coerceIn(0f, 1f)
        out.earFlatten01 = q(a.earFlatten01, mid.earFlatten01, b.earFlatten01).coerceIn(0f, 1f)
        out.torsoDepthScale = q(a.torsoDepthScale, mid.torsoDepthScale, b.torsoDepthScale)

        out.tail0X = q(a.tail0X, mid.tail0X, b.tail0X); out.tail0Y = q(a.tail0Y, mid.tail0Y, b.tail0Y)
        out.tail1X = q(a.tail1X, mid.tail1X, b.tail1X); out.tail1Y = q(a.tail1Y, mid.tail1Y, b.tail1Y)
        out.tail2X = q(a.tail2X, mid.tail2X, b.tail2X); out.tail2Y = q(a.tail2Y, mid.tail2Y, b.tail2Y)
        out.tail3X = q(a.tail3X, mid.tail3X, b.tail3X); out.tail3Y = q(a.tail3Y, mid.tail3Y, b.tail3Y)

        out.nearHindKneeX = q(a.nearHindKneeX, mid.nearHindKneeX, b.nearHindKneeX)
        out.nearHindKneeY = q(a.nearHindKneeY, mid.nearHindKneeY, b.nearHindKneeY)
        out.nearHindHockX = q(a.nearHindHockX, mid.nearHindHockX, b.nearHindHockX)
        out.nearHindHockY = q(a.nearHindHockY, mid.nearHindHockY, b.nearHindHockY)
        out.nearHindPawX = q(a.nearHindPawX, mid.nearHindPawX, b.nearHindPawX)
        out.nearHindPawY = q(a.nearHindPawY, mid.nearHindPawY, b.nearHindPawY).coerceAtMost(-1.8f)

        out.farHindKneeX = q(a.farHindKneeX, mid.farHindKneeX, b.farHindKneeX)
        out.farHindKneeY = q(a.farHindKneeY, mid.farHindKneeY, b.farHindKneeY)
        out.farHindHockX = q(a.farHindHockX, mid.farHindHockX, b.farHindHockX)
        out.farHindHockY = q(a.farHindHockY, mid.farHindHockY, b.farHindHockY)
        out.farHindPawX = q(a.farHindPawX, mid.farHindPawX, b.farHindPawX)
        out.farHindPawY = q(a.farHindPawY, mid.farHindPawY, b.farHindPawY).coerceAtMost(-1.8f)

        out.nearForeShoulderX = q(a.nearForeShoulderX, mid.nearForeShoulderX, b.nearForeShoulderX)
        out.nearForeShoulderY = q(a.nearForeShoulderY, mid.nearForeShoulderY, b.nearForeShoulderY)
        out.nearForeElbowX = q(a.nearForeElbowX, mid.nearForeElbowX, b.nearForeElbowX)
        out.nearForeElbowY = q(a.nearForeElbowY, mid.nearForeElbowY, b.nearForeElbowY)
        out.nearForeWristX = q(a.nearForeWristX, mid.nearForeWristX, b.nearForeWristX)
        out.nearForeWristY = q(a.nearForeWristY, mid.nearForeWristY, b.nearForeWristY)
        out.nearForePawX = q(a.nearForePawX, mid.nearForePawX, b.nearForePawX)
        out.nearForePawY = q(a.nearForePawY, mid.nearForePawY, b.nearForePawY).coerceAtMost(-1.8f)

        out.farForeShoulderX = q(a.farForeShoulderX, mid.farForeShoulderX, b.farForeShoulderX)
        out.farForeShoulderY = q(a.farForeShoulderY, mid.farForeShoulderY, b.farForeShoulderY)
        out.farForeElbowX = q(a.farForeElbowX, mid.farForeElbowX, b.farForeElbowX)
        out.farForeElbowY = q(a.farForeElbowY, mid.farForeElbowY, b.farForeElbowY)
        out.farForeWristX = q(a.farForeWristX, mid.farForeWristX, b.farForeWristX)
        out.farForeWristY = q(a.farForeWristY, mid.farForeWristY, b.farForeWristY)
        out.farForePawX = q(a.farForePawX, mid.farForePawX, b.farForePawX)
        out.farForePawY = q(a.farForePawY, mid.farForePawY, b.farForePawY).coerceAtMost(-1.8f)
    }

    /**
     * Renders the transparent theme-adaptive Asiatic Cheetah via GPU mesh deformation (`drawBitmapMesh`).
     * Body contour lines, solid cheetah spots, tear marks, and ringed tail adapt dynamically to [lineColor]
     * with a 100% transparent interior so any light, dark, or accent theme shines cleanly through.
     */
    fun DrawScope.drawRealLeopard(
        pose: MutableLeopardPose,
        rig: LeopardVectorRig,
        parts: RealLeopardParts,
        lineColor: Color,
        anchorX: Float,
        groundY: Float,
        u: Float
    ) {
        val nearPaint = rig.nearPaintFor(lineColor.toArgb())
        val farPaint = rig.farPaintFor(lineColor.copy(alpha = (lineColor.alpha * 0.42f).coerceIn(0f, 1f)).toArgb())

        // Sleek aerodynamic Asiatic Cheetah head dimensions
        val headW = 19.2f * u
        val headH = headW * (parts.head.height.toFloat() / parts.head.width.coerceAtLeast(1).toFloat())
        val headCenterX = anchorX + (pose.headX - 1.2f) * u
        val headCenterY = groundY + (pose.headY + 1.0f) * u

        drawIntoCanvas { composeCanvas ->
            val nc = composeCanvas.nativeCanvas

            // 1. Far-side Slender Fore Leg (translucent depth layer; outer far track)
            drawDeformedLegMesh(
                nc = nc,
                bitmap = parts.foreLeg,
                verts = rig.legVerts,
                paint = farPaint,
                j0x = anchorX + (pose.farForeShoulderX + 0.4f) * u, j0y = groundY + (pose.farForeShoulderY - 3.6f) * u,
                j1x = anchorX + pose.farForeElbowX * u, j1y = groundY + pose.farForeElbowY * u,
                j2x = anchorX + pose.farForeWristX * u, j2y = groundY + pose.farForeWristY * u,
                j3x = anchorX + pose.farForePawX * u, j3y = groundY + (pose.farForePawY + 2.0f) * u,
                halfWidthPx = 3.8f * u
            )

            // 2. Far-side Athletic Hind Leg (passes cleanly INSIDE between forelegs during rotary gallop!)
            drawDeformedLegMesh(
                nc = nc,
                bitmap = parts.hindLeg,
                verts = rig.legVerts,
                paint = farPaint,
                j0x = anchorX + (pose.hipX - 0.8f) * u, j0y = groundY + (pose.hipY - 3.6f) * u,
                j1x = anchorX + pose.farHindKneeX * u, j1y = groundY + pose.farHindKneeY * u,
                j2x = anchorX + pose.farHindHockX * u, j2y = groundY + pose.farHindHockY * u,
                j3x = anchorX + pose.farHindPawX * u, j3y = groundY + (pose.farHindPawY + 2.0f) * u,
                halfWidthPx = 4.7f * u
            )

            // 3. Long Slender Spotted-to-Ringed Cheetah Counterbalance Tail
            drawDeformedTailMesh(
                nc = nc,
                bitmap = parts.tail,
                verts = rig.tailVerts,
                paint = nearPaint,
                p0x = anchorX + pose.tail0X * u, p0y = groundY + pose.tail0Y * u,
                p1x = anchorX + pose.tail1X * u, p1y = groundY + pose.tail1Y * u,
                p2x = anchorX + pose.tail2X * u, p2y = groundY + pose.tail2Y * u,
                p3x = anchorX + pose.tail3X * u, p3y = groundY + pose.tail3Y * u,
                halfHeightPx = 2.65f * u
            )

            // 4. Transparent Aerodynamic Cheetah Torso (deep chest, tucked wasp waist, solid round spots)
            drawDeformedTorsoMesh(
                nc = nc,
                bitmap = parts.torso,
                verts = rig.torsoVerts,
                paint = nearPaint,
                pose = pose,
                anchorX = anchorX,
                groundY = groundY,
                u = u
            )

            // 5. Near-side Athletic Hind Leg (slender sprinter thigh sweeping between forelegs!)
            drawDeformedLegMesh(
                nc = nc,
                bitmap = parts.hindLeg,
                verts = rig.legVerts,
                paint = nearPaint,
                j0x = anchorX + (pose.hipX + 0.6f) * u, j0y = groundY + (pose.hipY - 3.8f) * u,
                j1x = anchorX + pose.nearHindKneeX * u, j1y = groundY + pose.nearHindKneeY * u,
                j2x = anchorX + pose.nearHindHockX * u, j2y = groundY + pose.nearHindHockY * u,
                j3x = anchorX + pose.nearHindPawX * u, j3y = groundY + (pose.nearHindPawY + 2.0f) * u,
                halfWidthPx = 5.0f * u
            )

            // 6. Near-side Slender Fore Leg (outer near track)
            drawDeformedLegMesh(
                nc = nc,
                bitmap = parts.foreLeg,
                verts = rig.legVerts,
                paint = nearPaint,
                j0x = anchorX + pose.nearForeShoulderX * u, j0y = groundY + (pose.nearForeShoulderY - 3.8f) * u,
                j1x = anchorX + pose.nearForeElbowX * u, j1y = groundY + pose.nearForeElbowY * u,
                j2x = anchorX + pose.nearForeWristX * u, j2y = groundY + pose.nearForeWristY * u,
                j3x = anchorX + pose.nearForePawX * u, j3y = groundY + (pose.nearForePawY + 2.0f) * u,
                halfWidthPx = 4.1f * u
            )

            // 7. Sleek Small Rounded Asiatic Cheetah Head with Iconic Tear Marks
            rig.headRect.set(
                headCenterX - headW * 0.48f,
                headCenterY - headH * 0.48f,
                headCenterX + headW * 0.52f,
                headCenterY + headH * 0.52f
            )

            nc.save()
            nc.rotate(pose.headAngleDeg, headCenterX, headCenterY)
            nc.drawBitmap(parts.head, null, rig.headRect, nearPaint)
            nc.restore()
        }

        // 8. Living Theme-Colored Transparent-Safe Cheetah Eye (alert almond -> smooth blink -> peaceful sleeping curve)
        val headLeft = headCenterX - headW * 0.48f
        val headTop = headCenterY - headH * 0.48f
        val eyeCx = headLeft + headW * 0.674f
        val eyeCy = headTop + headH * 0.330f
        val eyeRx = headW * 0.068f
        val eyeRy = headH * 0.044f
        val open01 = pose.eyeOpen01.coerceIn(0f, 1f)

        rotate(degrees = pose.headAngleDeg, pivot = Offset(headCenterX, headCenterY)) {
            if (open01 > 0.22f) {
                // Crisp sleek alert feline almond eye in live theme color
                val h = eyeRy * (0.35f + 0.65f * open01)
                val p = rig.eyelidPath
                p.reset()
                p.moveTo(eyeCx - eyeRx, eyeCy + h * 0.15f)
                p.quadraticTo(eyeCx, eyeCy - h * 1.15f, eyeCx + eyeRx, eyeCy + h * 0.05f)
                p.quadraticTo(eyeCx, eyeCy + h * 0.95f, eyeCx - eyeRx, eyeCy + h * 0.15f)
                p.close()
                drawPath(path = p, color = lineColor)
            } else {
                // Peaceful curved sleeping/blinking eye seam in live theme color (100% transparent interior)
                val p = rig.eyelidPath
                p.reset()
                p.moveTo(eyeCx - eyeRx * 1.05f, eyeCy - 0.15f * u)
                p.quadraticTo(eyeCx, eyeCy + eyeRy * 1.15f, eyeCx + eyeRx * 0.95f, eyeCy + 0.10f * u)
                drawPath(
                    path = p,
                    color = lineColor,
                    style = Stroke(width = (1.15f * u).coerceIn(1.1f, 2.4f), cap = StrokeCap.Round)
                )
            }
        }
    }

    /**
     * Smoothly skins the real photorealistic torso bitmap along the deforming 4-joint spine
     * (`rump -> waist -> chest -> neckStump`) using a 14×2 GPU triangle mesh.
     */
    private fun drawDeformedTorsoMesh(
        nc: android.graphics.Canvas,
        bitmap: Bitmap,
        verts: FloatArray,
        paint: Paint,
        pose: MutableLeopardPose,
        anchorX: Float,
        groundY: Float,
        u: Float
    ) {
        val hx = anchorX + pose.hipX * u; val hy = groundY + pose.hipY * u
        val wx = anchorX + pose.waistX * u; val wy = groundY + pose.waistY * u
        val cx = anchorX + pose.chestX * u; val cy = groundY + pose.chestY * u
        val nx = anchorX + pose.neckX * u; val ny = groundY + pose.neckY * u

        // Extend slightly behind hip for rounded rump & slightly into neck collar for invisible head overlap
        val backDx = hx - wx
        val backDy = hy - wy
        val backLen = max(0.001f, hypot(backDx, backDy))
        val p0x = hx + (backDx / backLen) * 8.2f * u
        val p0y = hy + (backDy / backLen) * 8.2f * u

        val fwdDx = nx - cx
        val fwdDy = ny - cy
        val fwdLen = max(0.001f, hypot(fwdDx, fwdDy))
        val p3x = nx + (fwdDx / fwdLen) * 3.8f * u
        val p3y = ny + (fwdDy / fwdLen) * 3.8f * u

        val cols = LeopardVectorRig.TORSO_COLS
        val rows = LeopardVectorRig.TORSO_ROWS
        val halfH = 9.4f * u * pose.torsoDepthScale

        var prevNx = 0f
        var prevNy = -1f

        for (c in 0..cols) {
            val t = c.toFloat() / cols.toFloat()
            val mt = 1f - t
            // Smooth cubic Bezier spine centerline from rump -> waist -> chest -> neck
            val sx = mt * mt * mt * p0x + 3f * mt * mt * t * wx + 3f * mt * t * t * cx + t * t * t * p3x
            val sy = mt * mt * mt * p0y + 3f * mt * mt * t * wy + 3f * mt * t * t * cy + t * t * t * p3y

            val dx = 3f * mt * mt * (wx - p0x) + 6f * mt * t * (cx - wx) + 3f * t * t * (p3x - cx)
            val dy = 3f * mt * mt * (wy - p0y) + 6f * mt * t * (cy - wy) + 3f * t * t * (p3y - cy)
            val len = max(0.001f, hypot(dx, dy))

            // Upward perpendicular normal (-Y in Canvas space) with parallel-transport continuity
            var unx = dy / len
            var uny = -dx / len
            if (c == 0) {
                if (uny > 0f) { unx = -unx; uny = -uny }
            } else if (unx * prevNx + uny * prevNy < 0f) {
                unx = -unx; uny = -uny
            }
            prevNx = unx; prevNy = uny

            // Row 0 = dorsal top (+upNormal), Row 1 = spine center, Row 2 = ventral belly (-upNormal)
            for (r in 0..rows) {
                val offset = (1f - r.toFloat()) * halfH
                val vIdx = (r * (cols + 1) + c) * 2
                verts[vIdx] = sx + unx * offset
                verts[vIdx + 1] = sy + uny * offset
            }
        }

        nc.drawBitmapMesh(bitmap, cols, rows, verts, 0, null, 0, paint)
    }

    /**
     * Smoothly skins the straight horizontal real spotted tail bitmap along the 4-point cubic
     * Bezier tail curve (`tail0 -> tail1 -> tail2 -> tail3`) using parallel-transport normals
     * so there is ZERO twisting even on dramatic S-curves!
     */
    private fun drawDeformedTailMesh(
        nc: android.graphics.Canvas,
        bitmap: Bitmap,
        verts: FloatArray,
        paint: Paint,
        p0x: Float, p0y: Float,
        p1x: Float, p1y: Float,
        p2x: Float, p2y: Float,
        p3x: Float, p3y: Float,
        halfHeightPx: Float
    ) {
        val cols = LeopardVectorRig.TAIL_COLS
        val rows = LeopardVectorRig.TAIL_ROWS
        var prevNx = 0f
        var prevNy = -1f

        for (c in 0..cols) {
            val t = c.toFloat() / cols.toFloat()
            val mt = 1f - t
            val sx = mt * mt * mt * p0x + 3f * mt * mt * t * p1x + 3f * mt * t * t * p2x + t * t * t * p3x
            val sy = mt * mt * mt * p0y + 3f * mt * mt * t * p1y + 3f * mt * t * t * p2y + t * t * t * p3y

            val dx = 3f * mt * mt * (p1x - p0x) + 6f * mt * t * (p2x - p1x) + 3f * t * t * (p3x - p2x)
            val dy = 3f * mt * mt * (p1y - p0y) + 6f * mt * t * (p2y - p1y) + 3f * t * t * (p3y - p2y)
            val len = max(0.001f, hypot(dx, dy))

            var unx = dy / len
            var uny = -dx / len
            if (c == 0) {
                if (uny > 0f) { unx = -unx; uny = -uny }
            } else if (unx * prevNx + uny * prevNy < 0f) {
                unx = -unx; uny = -uny
            }
            prevNx = unx; prevNy = uny

            for (r in 0..rows) {
                val offset = (1f - r.toFloat()) * halfHeightPx
                val vIdx = (r * (cols + 1) + c) * 2
                verts[vIdx] = sx + unx * offset
                verts[vIdx + 1] = sy + uny * offset
            }
        }

        nc.drawBitmapMesh(bitmap, cols, rows, verts, 0, null, 0, paint)
    }

    /**
     * Smoothly skins a complete real vertical furry leopard leg bitmap (`hip/shoulder` at top `v=0`
     * down to `padded paw` at bottom `v=1`) along a smooth cubic curve through `j0 -> j1 -> j2 -> j3`,
     * keeping the paw cleanly right-facing and guaranteeing zero mesh pinching or bowtie flips!
     */
    private fun drawDeformedLegMesh(
        nc: android.graphics.Canvas,
        bitmap: Bitmap,
        verts: FloatArray,
        paint: Paint,
        j0x: Float, j0y: Float,
        j1x: Float, j1y: Float,
        j2x: Float, j2y: Float,
        j3x: Float, j3y: Float,
        halfWidthPx: Float
    ) {
        val cols = LeopardVectorRig.LEG_COLS
        val rows = LeopardVectorRig.LEG_ROWS

        // Smooth cubic Bezier centerline passing organically through hip -> knee -> hock -> paw
        // (Slightly pulling control handles toward j1 & j2 keeps anatomical thigh/hock angles crisp!)
        val c1x = j1x * 1.12f - j0x * 0.12f
        val c1y = j1y * 1.06f - j0y * 0.06f
        val c2x = j2x * 1.10f - j3x * 0.10f
        val c2y = j2y * 1.04f - j3y * 0.04f

        var prevRx = 1f
        var prevRy = 0f

        for (r in 0..rows) {
            val t = r.toFloat() / rows.toFloat()
            val mt = 1f - t
            val sx = mt * mt * mt * j0x + 3f * mt * mt * t * c1x + 3f * mt * t * t * c2x + t * t * t * j3x
            val sy = mt * mt * mt * j0y + 3f * mt * mt * t * c1y + 3f * mt * t * t * c2y + t * t * t * j3y

            val dx = 3f * mt * mt * (c1x - j0x) + 6f * mt * t * (c2x - c1x) + 3f * t * t * (j3x - c2x)
            val dy = 3f * mt * mt * (c1y - j0y) + 6f * mt * t * (c2y - c1y) + 3f * t * t * (j3y - c2y)
            val len = max(0.001f, hypot(dx, dy))

            // Rightward perpendicular normal (+X when leg goes downward +Y) so facing-right paw stays right!
            var rx = dy / len
            var ry = -dx / len
            if (r == 0) {
                if (rx < 0f) { rx = -rx; ry = -ry }
            } else if (rx * prevRx + ry * prevRy < 0f) {
                rx = -rx; ry = -ry
            }
            // Gently stabilize standing/running bottom paw rows toward ground plane (skip when outstretched horizontally in sleep)
            if (t > 0.84f && dy > kotlin.math.abs(dx) * 0.45f) {
                val pawBlend = ((t - 0.84f) / 0.16f) * 0.40f
                val bx = rx * (1f - pawBlend) + 1f * pawBlend
                val by = ry * (1f - pawBlend)
                val bLen = max(0.001f, hypot(bx, by))
                rx = bx / bLen
                ry = by / bLen
            }
            prevRx = rx; prevRy = ry

            // Sleek compact athletic cheetah paws
            val pawPadMul = if (t > 0.85f) 1f + ((t - 0.85f) / 0.15f) * 0.06f else 1f
            val rowHalfW = halfWidthPx * pawPadMul

            // Col 0 = left/back of leg (-rx), Col 1 = center, Col 2 = right/front of leg (+rx)
            for (c in 0..cols) {
                val offset = (c.toFloat() - 1f) * rowHalfW
                val vIdx = (r * (cols + 1) + c) * 2
                verts[vIdx] = sx + rx * offset
                verts[vIdx + 1] = sy + ry * offset
            }
        }

        nc.drawBitmapMesh(bitmap, cols, rows, verts, 0, null, 0, paint)
    }

    /** Natural subtle blink (~160ms every 4.6 seconds while sitting alertly). */
    private fun computeNaturalBlink01(clockSec: Float): Float {
        val cycle = clockSec % 4.6f
        return when {
            cycle < 4.42f -> 1f
            cycle < 4.50f -> 1f - ((cycle - 4.42f) / 0.08f)
            else -> ((cycle - 4.50f) / 0.10f).coerceIn(0f, 1f)
        }
    }

    private fun smootherStep01(x: Float): Float {
        val c = min(1f, max(0f, x))
        return c * c * c * (c * (c * 6f - 15f) + 10f)
    }
}
