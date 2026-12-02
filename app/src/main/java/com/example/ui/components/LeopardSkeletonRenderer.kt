package com.example.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Mutable pose state representing every joint of a single unified Persian leopard
 * in normalized stage units (`u`), with origin at `(anchorX, groundY)` (+X right, -Y up).
 *
 * Because `SLEEPING`, `SITTING`, `RUNNING`, and every transition frame evaluate into this
 * exact same skeleton, the leopard's proportions, head, tail, and rosette markings remain
 * 100% identical across all states with infinite 60/120fps temporal smoothness.
 */
internal class MutableLeopardPose {
    // Spine chain (pelvis -> lumbar waist -> deep chest -> neck base -> skull)
    var hipX = 0f; var hipY = 0f
    var waistX = 0f; var waistY = 0f
    var chestX = 0f; var chestY = 0f
    var neckX = 0f; var neckY = 0f
    var headX = 0f; var headY = 0f
    var headAngleDeg = 0f

    // Expression & subtle anatomical posture weights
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
 * Reusable pre-allocated scratch buffers and [Path] instances owned by [LeopardStageDriver]
 * so every 60/120fps draw call allocates zero heap objects.
 */
internal class LeopardVectorRig {
    val poseOut = MutableLeopardPose()
    val poseA = MutableLeopardPose()
    val poseMid = MutableLeopardPose()
    val poseB = MutableLeopardPose()

    val bodyPath = Path()
    val limbPath = Path()
    val tailPath = Path()
    val headPath = Path()
    val earPath = Path()
    val eyePath = Path()

    val tailTopX = FloatArray(TAIL_STEPS + 1)
    val tailTopY = FloatArray(TAIL_STEPS + 1)
    val tailBotX = FloatArray(TAIL_STEPS + 1)
    val tailBotY = FloatArray(TAIL_STEPS + 1)

    companion object {
        const val TAIL_STEPS = 14
    }
}

/**
 * Pure analytical pose evaluator & vector renderer for the Persian leopard.
 *
 * Key properties:
 * - Zero bitmap crossfading -> zero ghosting, zero slideshow stutter, zero frame drops.
 * - Quadratic Bezier pose trajectories (`SLEEP <-> SPHINX <-> SIT` and `SIT <-> CROUCH <-> GALLOP`)
 *   give natural weight shift, paw clearance, and feline spring physics.
 * - Parametric Persian leopard rosettes move organically along the deformed spine so the
 *   sleeping, sitting, and sprinting leopard are unmistakably the exact same animal.
 */
internal object LeopardSkeletonRenderer {

    private const val TWO_PI = (2.0 * PI).toFloat()

    // Spine-bound rosette anchors: (t along hip->chest [0..1], lateral normal offset in u, radius in u)
    private val SPINE_ROSETTES = arrayOf(
        floatArrayOf(0.08f, -1.6f, 1.55f),
        floatArrayOf(0.14f, 1.8f, 1.45f),
        floatArrayOf(0.24f, -3.2f, 1.50f),
        floatArrayOf(0.28f, 0.4f, 1.65f),
        floatArrayOf(0.36f, 2.8f, 1.40f),
        floatArrayOf(0.42f, -2.5f, 1.55f),
        floatArrayOf(0.50f, 0.6f, 1.50f),
        floatArrayOf(0.58f, -3.1f, 1.45f),
        floatArrayOf(0.62f, 2.5f, 1.35f),
        floatArrayOf(0.70f, -1.0f, 1.60f),
        floatArrayOf(0.78f, -3.4f, 1.45f),
        floatArrayOf(0.82f, 1.6f, 1.40f),
        floatArrayOf(0.90f, -1.8f, 1.35f),
        floatArrayOf(0.95f, 0.8f, 1.25f)
    )

    /**
     * Evaluates the continuous leopard skeleton pose for the current [LeopardMotionState].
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
                    fillRunningPose(rig.poseB, motion.gallopPhase01, motion.smoothRunRate)
                    blendQuadraticPose(rig.poseA, rig.poseMid, rig.poseB, t, rig.poseOut)
                }
                from == LeopardMood.RUNNING && to == LeopardMood.SITTING -> {
                    fillSittingPose(rig.poseA, breath, clock, blink)
                    fillCrouchMidPose(rig.poseMid, clock)
                    fillRunningPose(rig.poseB, motion.gallopPhase01, motion.smoothRunRate)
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
                LeopardMood.RUNNING -> fillRunningPose(rig.poseOut, motion.gallopPhase01, motion.smoothRunRate)
            }
        }
        return rig.poseOut
    }

    /**
     * Curled, peacefully sleeping Persian leopard facing right with subtle rhythmic breathing.
     */
    private fun fillSleepingPose(out: MutableLeopardPose, breath: Float, clockSec: Float) {
        val ribLift = breath * 1.15f
        val tailPulse = sin(clockSec * 0.9f) * 0.8f

        out.hipX = -18.5f; out.hipY = -8.4f - ribLift * 0.35f
        out.waistX = -5.5f; out.waistY = -12.6f - ribLift
        out.chestX = 9.0f; out.chestY = -11.4f - ribLift * 0.85f
        out.neckX = 17.5f; out.neckY = -9.6f - ribLift * 0.40f
        out.headX = 24.5f; out.headY = -7.2f - ribLift * 0.15f
        out.headAngleDeg = 14f

        out.eyeOpen01 = 0f
        out.earFlatten01 = 0.25f
        out.torsoDepthScale = 1.05f

        // Long tail gracefully curled out behind and sweeping gently forward on the ground
        out.tail0X = out.hipX - 4.5f; out.tail0Y = out.hipY + 1.4f
        out.tail1X = -32.0f; out.tail1Y = -5.5f
        out.tail2X = -35.5f; out.tail2Y = -1.6f
        out.tail3X = -24.5f + tailPulse * 0.5f; out.tail3Y = -1.5f + tailPulse * 0.2f

        // Hind legs folded tightly beneath haunch
        out.nearHindKneeX = -11.5f; out.nearHindKneeY = -7.6f
        out.nearHindHockX = -22.5f; out.nearHindHockY = -3.8f
        out.nearHindPawX = -13.0f; out.nearHindPawY = -1.8f

        out.farHindKneeX = -13.5f; out.farHindKneeY = -6.8f
        out.farHindHockX = -24.0f; out.farHindHockY = -3.2f
        out.farHindPawX = -15.5f; out.farHindPawY = -1.6f

        // Forelegs tucked forward beneath the resting chin
        out.nearForeShoulderX = out.chestX + 1.5f; out.nearForeShoulderY = out.chestY + 2.5f
        out.nearForeElbowX = 11.5f; out.nearForeElbowY = -4.0f
        out.nearForeWristX = 20.5f; out.nearForeWristY = -2.3f
        out.nearForePawX = 27.5f; out.nearForePawY = -1.7f

        out.farForeShoulderX = out.chestX + 3.2f; out.farForeShoulderY = out.chestY + 2.8f
        out.farForeElbowX = 14.0f; out.farForeElbowY = -3.8f
        out.farForeWristX = 23.0f; out.farForeWristY = -2.2f
        out.farForePawX = 30.0f; out.farForePawY = -1.6f
    }

    /**
     * Intermediate sphinx posture between SLEEPING and SITTING so the leopard naturally
     * lifts its head, plants its forepaws, and pushes its chest up before sitting tall.
     */
    private fun fillSphinxMidPose(out: MutableLeopardPose, breath: Float, clockSec: Float) {
        val tailSway = sin(clockSec * 1.4f) * 1.2f

        out.hipX = -17.0f; out.hipY = -9.4f
        out.waistX = -6.5f; out.waistY = -15.0f - breath * 0.4f
        out.chestX = 6.0f; out.chestY = -19.8f - breath * 0.5f
        out.neckX = 13.5f; out.neckY = -24.5f
        out.headX = 20.8f; out.headY = -26.8f
        out.headAngleDeg = 4f

        out.eyeOpen01 = 0.65f
        out.earFlatten01 = 0.08f
        out.torsoDepthScale = 1.02f

        out.tail0X = out.hipX - 4.0f; out.tail0Y = out.hipY + 1.8f
        out.tail1X = -29.5f; out.tail1Y = -7.0f
        out.tail2X = -35.0f; out.tail2Y = -3.0f
        out.tail3X = -38.5f + tailSway; out.tail3Y = -7.5f

        out.nearHindKneeX = -10.0f; out.nearHindKneeY = -9.6f
        out.nearHindHockX = -20.5f; out.nearHindHockY = -4.2f
        out.nearHindPawX = -10.5f; out.nearHindPawY = -1.7f

        out.farHindKneeX = -12.0f; out.farHindKneeY = -8.8f
        out.farHindHockX = -22.0f; out.farHindHockY = -3.8f
        out.farHindPawX = -13.0f; out.farHindPawY = -1.6f

        out.nearForeShoulderX = out.chestX + 1.0f; out.nearForeShoulderY = out.chestY + 2.8f
        out.nearForeElbowX = 7.5f; out.nearForeElbowY = -10.2f
        out.nearForeWristX = 13.5f; out.nearForeWristY = -4.2f
        out.nearForePawX = 18.0f; out.nearForePawY = -1.7f

        out.farForeShoulderX = out.chestX + 2.8f; out.farForeShoulderY = out.chestY + 3.0f
        out.farForeElbowX = 10.2f; out.farForeElbowY = -9.8f
        out.farForeWristX = 16.2f; out.farForeWristY = -4.0f
        out.farForePawX = 21.0f; out.farForePawY = -1.6f
    }

    /**
     * Regal seated Persian leopard facing right with upright chest, folded haunches,
     * gentle breathing, slow tail swish, and occasional natural blink.
     */
    private fun fillSittingPose(
        out: MutableLeopardPose,
        breath: Float,
        clockSec: Float,
        blink01: Float
    ) {
        val chestLift = breath * 0.75f
        val tailSwishX = sin(clockSec * 1.15f) * 2.2f
        val tailSwishY = cos(clockSec * 1.15f) * 1.4f

        out.hipX = -14.5f; out.hipY = -9.8f
        out.waistX = -7.8f; out.waistY = -19.0f - chestLift * 0.4f
        out.chestX = 2.0f; out.chestY = -29.2f - chestLift
        out.neckX = 7.5f; out.neckY = -36.5f - chestLift
        out.headX = 14.0f; out.headY = -40.2f - chestLift * 0.9f
        out.headAngleDeg = -2f

        out.eyeOpen01 = blink01
        out.earFlatten01 = 0f
        out.torsoDepthScale = 1.0f

        // Graceful J-curved resting tail behind haunch with soft living tip sway
        out.tail0X = out.hipX - 4.2f; out.tail0Y = out.hipY + 2.4f
        out.tail1X = -26.5f; out.tail1Y = -5.5f
        out.tail2X = -34.5f + tailSwishX * 0.5f; out.tail2Y = -3.8f + tailSwishY * 0.4f
        out.tail3X = -37.0f + tailSwishX; out.tail3Y = -13.5f + tailSwishY

        // Folded muscular haunch on the ground
        out.nearHindKneeX = -7.2f; out.nearHindKneeY = -12.8f
        out.nearHindHockX = -17.2f; out.nearHindHockY = -4.2f
        out.nearHindPawX = -5.2f; out.nearHindPawY = -1.7f

        out.farHindKneeX = -9.4f; out.farHindKneeY = -11.8f
        out.farHindHockX = -19.2f; out.farHindHockY = -3.8f
        out.farHindPawX = -8.0f; out.farHindPawY = -1.6f

        // Straight, poised upright forelegs supporting the proud chest
        out.nearForeShoulderX = out.chestX + 1.2f; out.nearForeShoulderY = out.chestY + 3.0f
        out.nearForeElbowX = 4.5f; out.nearForeElbowY = -16.8f
        out.nearForeWristX = 7.5f; out.nearForeWristY = -6.2f
        out.nearForePawX = 9.5f; out.nearForePawY = -1.7f

        out.farForeShoulderX = out.chestX + 3.4f; out.farForeShoulderY = out.chestY + 3.2f
        out.farForeElbowX = 7.8f; out.farForeElbowY = -16.5f
        out.farForeWristX = 11.0f; out.farForeWristY = -6.0f
        out.farForePawX = 13.0f; out.farForePawY = -1.6f
    }

    /**
     * Sleek four-legged coiled crouch / stride transition stance between SITTING and RUNNING.
     * Ensures the leopard lowers smoothly onto all four paws, coils its hindquarter springs,
     * and launches into (or decelerates smoothly out of) the gallop without ever teleporting.
     */
    private fun fillCrouchMidPose(out: MutableLeopardPose, clockSec: Float) {
        val tailBalance = sin(clockSec * 2.2f) * 1.4f

        out.hipX = -17.5f; out.hipY = -18.5f
        out.waistX = -3.5f; out.waistY = -20.8f
        out.chestX = 11.5f; out.chestY = -20.2f
        out.neckX = 20.0f; out.neckY = -23.6f
        out.headX = 27.6f; out.headY = -25.4f
        out.headAngleDeg = 4f

        out.eyeOpen01 = 1f
        out.earFlatten01 = 0.28f
        out.torsoDepthScale = 0.94f

        // Counterbalance tail trailing back & curving upward
        out.tail0X = out.hipX - 4.0f; out.tail0Y = out.hipY + 0.5f
        out.tail1X = -30.0f; out.tail1Y = -16.5f
        out.tail2X = -41.0f; out.tail2Y = -14.0f + tailBalance * 0.5f
        out.tail3X = -48.5f; out.tail3Y = -19.0f + tailBalance

        // Spring-loaded hind legs planted firmly behind
        out.nearHindKneeX = -11.5f; out.nearHindKneeY = -12.0f
        out.nearHindHockX = -21.5f; out.nearHindHockY = -7.6f
        out.nearHindPawX = -18.0f; out.nearHindPawY = -1.7f

        out.farHindKneeX = -14.5f; out.farHindKneeY = -12.2f
        out.farHindHockX = -24.8f; out.farHindHockY = -7.8f
        out.farHindPawX = -22.2f; out.farHindPawY = -1.6f

        // Forelegs striding forward poised to sprint / absorb landing momentum
        out.nearForeShoulderX = out.chestX + 0.5f; out.nearForeShoulderY = out.chestY + 2.8f
        out.nearForeElbowX = 10.5f; out.nearForeElbowY = -11.8f
        out.nearForeWristX = 16.0f; out.nearForeWristY = -5.8f
        out.nearForePawX = 19.2f; out.nearForePawY = -1.7f

        out.farForeShoulderX = out.chestX + 2.4f; out.farForeShoulderY = out.chestY + 2.8f
        out.farForeElbowX = 14.5f; out.farForeElbowY = -11.5f
        out.farForeWristX = 21.5f; out.farForeWristY = -5.6f
        out.farForePawX = 25.0f; out.farForePawY = -1.6f
    }

    /**
     * Continuous analytical Muybridge rotary feline gallop evaluated at any [phase01] ∈ [0, 1).
     *
     * Biomechanical phase map:
     * - `phase ≈ 0.00`: Extended airborne leap (spine stretched flat, forelegs reaching forward, hind legs thrust back).
     * - `phase ≈ 0.30..0.45`: Forepaw strike & vault (chest dips/pivots over planted forelegs).
     * - `phase ≈ 0.50`: Gathered suspension (lumbar spine arches high, forelegs & hind legs cross underneath).
     * - `phase ≈ 0.80..0.95`: Hindpaw plant & explosive rear drive into the next leap.
     */
    private fun fillRunningPose(
        out: MutableLeopardPose,
        phase01: Float,
        runRate: Float
    ) {
        val p = ((phase01 % 1f) + 1f) % 1f
        val theta = p * TWO_PI
        val speedNorm = ((runRate - 0.95f) / (2.65f - 0.95f)).coerceIn(0f, 1f)

        // Core feline spinal wave: +1 = full extended stretch, -1 = full gathered coil
        val stretch = cos(theta)
        val gather = -stretch
        val pitchWave = sin(theta) // +1 = front dipping onto strike, -1 = rear driving

        // Vertical buoyancy (two brief suspension peaks per stride: extended & gathered)
        val suspensionLift = (cos(theta * 2f) * 0.5f + 0.5f) * (2.6f + speedNorm * 1.4f)
        val baseBodyY = -23.2f - suspensionLift

        // Spine flexing & extending horizontally (true cheetah/leopard spring-back!)
        val halfSpine = 15.8f + stretch * (3.8f + speedNorm * 1.2f)
        out.hipX = -halfSpine - 1.2f
        out.hipY = baseBodyY + 1.8f + pitchWave * 3.0f - gather * 1.2f

        out.chestX = halfSpine - 1.0f
        out.chestY = baseBodyY + 1.2f - pitchWave * 2.8f

        // Lumbar spine arches high when gathered, flattens sleekly when stretched
        out.waistX = (out.hipX + out.chestX) * 0.5f
        out.waistY = (out.hipY + out.chestY) * 0.5f - (1.8f + gather * 5.2f)

        // Neck & head stay remarkably stabilized like real sprinting big cats chasing prey
        out.neckX = out.chestX + 8.6f + stretch * 1.1f
        out.neckY = out.chestY - 3.0f - pitchWave * 0.8f
        out.headX = out.neckX + 7.6f + stretch * 0.5f
        out.headY = out.neckY - 1.5f + pitchWave * 0.5f
        out.headAngleDeg = 2.5f + pitchWave * 2.5f

        out.eyeOpen01 = 1f
        out.earFlatten01 = 0.55f + speedNorm * 0.25f
        out.torsoDepthScale = 0.90f

        // Dynamic counterbalance tail whips smoothly in counter-phase to hind drive
        val tailWave1 = sin(theta - 0.85f)
        val tailWave2 = sin(theta - 1.85f)
        out.tail0X = out.hipX - 4.0f
        out.tail0Y = out.hipY + 0.4f
        out.tail1X = out.hipX - 15.5f - stretch * 1.5f
        out.tail1Y = out.hipY - 1.5f + tailWave1 * 4.5f
        out.tail2X = out.hipX - 28.0f - stretch * 2.0f
        out.tail2Y = out.hipY - 2.5f + tailWave2 * 7.2f
        out.tail3X = out.hipX - 38.5f - stretch * 1.8f
        out.tail3Y = out.hipY - 4.0f + sin(theta - 2.65f) * 9.0f

        // Rotary gallop lead/trail offsets (~13% of stride cycle between near & far legs)
        val leadLag = 0.13f * TWO_PI

        // --- HIND LEGS (extended back at theta=0, driven far forward under belly at theta=PI) ---
        solveRunningHindLeg(
            hipX = out.hipX,
            hipY = out.hipY,
            angle = theta,
            xOffset = 0f,
            speedNorm = speedNorm,
            outKnee = { x, y -> out.nearHindKneeX = x; out.nearHindKneeY = y },
            outHock = { x, y -> out.nearHindHockX = x; out.nearHindHockY = y },
            outPaw = { x, y -> out.nearHindPawX = x; out.nearHindPawY = y }
        )
        solveRunningHindLeg(
            hipX = out.hipX,
            hipY = out.hipY,
            angle = theta - leadLag,
            xOffset = -1.8f,
            speedNorm = speedNorm,
            outKnee = { x, y -> out.farHindKneeX = x; out.farHindKneeY = y },
            outHock = { x, y -> out.farHindHockX = x; out.farHindHockY = y },
            outPaw = { x, y -> out.farHindPawX = x; out.farHindPawY = y }
        )

        // --- FORE LEGS (reaching far forward at theta=0, tucked back under chest at theta=PI) ---
        out.nearForeShoulderX = out.chestX - 0.4f
        out.nearForeShoulderY = out.chestY + 2.4f
        solveRunningForeLeg(
            shoulderX = out.nearForeShoulderX,
            shoulderY = out.nearForeShoulderY,
            angle = theta,
            speedNorm = speedNorm,
            outElbow = { x, y -> out.nearForeElbowX = x; out.nearForeElbowY = y },
            outWrist = { x, y -> out.nearForeWristX = x; out.nearForeWristY = y },
            outPaw = { x, y -> out.nearForePawX = x; out.nearForePawY = y }
        )

        out.farForeShoulderX = out.chestX + 1.8f
        out.farForeShoulderY = out.chestY + 2.4f
        solveRunningForeLeg(
            shoulderX = out.farForeShoulderX,
            shoulderY = out.farForeShoulderY,
            angle = theta - leadLag,
            speedNorm = speedNorm,
            outElbow = { x, y -> out.farForeElbowX = x; out.farForeElbowY = y },
            outWrist = { x, y -> out.farForeWristX = x; out.farForeWristY = y },
            outPaw = { x, y -> out.farForePawX = x; out.farForePawY = y }
        )
    }

    /**
     * Analytical 3-segment feline hind leg kinematics (`hip -> knee -> hock -> paw`).
     * Guarantees knee always points forward, hock points back, and paw stays cleanly at or above ground.
     */
    private inline fun solveRunningHindLeg(
        hipX: Float,
        hipY: Float,
        angle: Float,
        xOffset: Float,
        speedNorm: Float,
        outKnee: (Float, Float) -> Unit,
        outHock: (Float, Float) -> Unit,
        outPaw: (Float, Float) -> Unit
    ) {
        val c = cos(angle) // +1 = stretched backward push-off; -1 = tucked forward under belly
        val s = sin(angle) // -1 = ground plant & drive; +1 = swing recovery aloft
        val strideAmp = 16.5f + speedNorm * 3.0f

        // Paw sweeps smoothly from far forward (+15u ahead of hip) to far behind (-19u behind hip)
        val pawX = hipX + xOffset - c * strideAmp - 2.0f
        // Ground contact occurs around s < 0 (theta in [PI, 2PI] -> phase 0.55..0.98)
        val lift = max(0f, s) * 7.8f + max(0f, c) * 4.5f
        val pawY = (-1.6f - lift).coerceAtMost(-1.4f)

        // Anatomical feline thigh (hip -> stifle/knee pointing forward)
        val kneeX = hipX + xOffset + 4.8f - c * 7.6f
        val kneeY = (hipY + 8.4f + s * 1.4f).coerceAtMost(pawY - 3.0f)

        // Anatomical feline hock (ankle pointing backward between knee and paw)
        val hockX = (kneeX * 0.42f + pawX * 0.58f) - 4.6f - max(0f, -c) * 2.2f
        val hockY = (kneeY * 0.45f + pawY * 0.55f) - 1.0f

        outKnee(kneeX, kneeY)
        outHock(hockX, hockY)
        outPaw(pawX, pawY)
    }

    /**
     * Analytical 3-segment feline fore leg kinematics (`shoulder -> elbow -> wrist -> paw`).
     * Guarantees elbow points backward and paw smoothly reaches, strikes, vaults, and tucks.
     */
    private inline fun solveRunningForeLeg(
        shoulderX: Float,
        shoulderY: Float,
        angle: Float,
        speedNorm: Float,
        outElbow: (Float, Float) -> Unit,
        outWrist: (Float, Float) -> Unit,
        outPaw: (Float, Float) -> Unit
    ) {
        val c = cos(angle) // +1 = reaching far forward; -1 = swept back beneath ribs
        val s = sin(angle) // +1 = ground stance & vault (phase 0.25..0.48); -1 = airborne reach/tuck
        val strideAmp = 15.8f + speedNorm * 2.8f

        val pawX = shoulderX + c * strideAmp + 1.8f
        // Ground contact during s > 0 (theta in [0, PI] -> front strike & push)
        val lift = max(0f, -s) * 8.2f + max(0f, -c) * 3.8f
        val pawY = (-1.6f - lift).coerceAtMost(-1.4f)

        // Upper arm swings from shoulder to elbow (always slightly behind shoulder-to-paw line)
        val elbowX = shoulderX - 2.6f + c * 6.4f
        val elbowY = (shoulderY + 8.8f - s * 1.5f).coerceAtMost(pawY - 3.2f)

        // Forearm & flexing wrist (bends neatly during airborne tuck!)
        val tuckFlex = max(0f, -c) * 3.2f
        val wristX = elbowX * 0.34f + pawX * 0.66f + 1.8f + tuckFlex * 0.4f
        val wristY = elbowY * 0.32f + pawY * 0.68f - tuckFlex * 0.75f

        outElbow(elbowX, elbowY)
        outWrist(wristX, wristY)
        outPaw(pawX, pawY)
    }

    /**
     * Quadratic Bezier pose interpolation: `B(t) = (1-t)^2 * A + 2(1-t)t * Mid + t^2 * B`.
     * Produces curved, physically believable weight transfer between resting, sitting, and running.
     */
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
        out.nearHindPawY = q(a.nearHindPawY, mid.nearHindPawY, b.nearHindPawY).coerceAtMost(-1.4f)

        out.farHindKneeX = q(a.farHindKneeX, mid.farHindKneeX, b.farHindKneeX)
        out.farHindKneeY = q(a.farHindKneeY, mid.farHindKneeY, b.farHindKneeY)
        out.farHindHockX = q(a.farHindHockX, mid.farHindHockX, b.farHindHockX)
        out.farHindHockY = q(a.farHindHockY, mid.farHindHockY, b.farHindHockY)
        out.farHindPawX = q(a.farHindPawX, mid.farHindPawX, b.farHindPawX)
        out.farHindPawY = q(a.farHindPawY, mid.farHindPawY, b.farHindPawY).coerceAtMost(-1.4f)

        out.nearForeShoulderX = q(a.nearForeShoulderX, mid.nearForeShoulderX, b.nearForeShoulderX)
        out.nearForeShoulderY = q(a.nearForeShoulderY, mid.nearForeShoulderY, b.nearForeShoulderY)
        out.nearForeElbowX = q(a.nearForeElbowX, mid.nearForeElbowX, b.nearForeElbowX)
        out.nearForeElbowY = q(a.nearForeElbowY, mid.nearForeElbowY, b.nearForeElbowY)
        out.nearForeWristX = q(a.nearForeWristX, mid.nearForeWristX, b.nearForeWristX)
        out.nearForeWristY = q(a.nearForeWristY, mid.nearForeWristY, b.nearForeWristY)
        out.nearForePawX = q(a.nearForePawX, mid.nearForePawX, b.nearForePawX)
        out.nearForePawY = q(a.nearForePawY, mid.nearForePawY, b.nearForePawY).coerceAtMost(-1.4f)

        out.farForeShoulderX = q(a.farForeShoulderX, mid.farForeShoulderX, b.farForeShoulderX)
        out.farForeShoulderY = q(a.farForeShoulderY, mid.farForeShoulderY, b.farForeShoulderY)
        out.farForeElbowX = q(a.farForeElbowX, mid.farForeElbowX, b.farForeElbowX)
        out.farForeElbowY = q(a.farForeElbowY, mid.farForeElbowY, b.farForeElbowY)
        out.farForeWristX = q(a.farForeWristX, mid.farForeWristX, b.farForeWristX)
        out.farForeWristY = q(a.farForeWristY, mid.farForeWristY, b.farForeWristY)
        out.farForePawX = q(a.farForePawX, mid.farForePawX, b.farForePawX)
        out.farForePawY = q(a.farForePawY, mid.farForePawY, b.farForePawY).coerceAtMost(-1.4f)
    }

    /**
     * Draws the sculpted vector Persian leopard onto [DrawScope] with zero heap allocations.
     */
    fun DrawScope.drawLeopard(
        pose: MutableLeopardPose,
        rig: LeopardVectorRig,
        anchorX: Float,
        groundY: Float,
        u: Float,
        lineColor: Color,
        surfaceColor: Color,
        isDark: Boolean
    ) {
        val strokeW = (1.65f * u).coerceIn(1.6f, 3.6f)
        val bodyFill = blendColor(surfaceColor, lineColor, if (isDark) 0.24f else 0.16f)
        val farLimbFill = blendColor(surfaceColor, lineColor, if (isDark) 0.14f else 0.09f)
        val farStrokeColor = lineColor.copy(alpha = 0.62f)
        val spotColor = lineColor.copy(alpha = if (isDark) 0.42f else 0.36f)

        // 1. Far-side limbs (drawn behind torso for crisp 3D depth)
        drawArticulatedLeg(
            path = rig.limbPath,
            j0x = anchorX + pose.hipX * u, j0y = groundY + pose.hipY * u,
            j1x = anchorX + pose.farHindKneeX * u, j1y = groundY + pose.farHindKneeY * u,
            j2x = anchorX + pose.farHindHockX * u, j2y = groundY + pose.farHindHockY * u,
            j3x = anchorX + pose.farHindPawX * u, j3y = groundY + pose.farHindPawY * u,
            r0 = 4.6f * u, r1 = 3.1f * u, r2 = 2.0f * u, r3 = 1.75f * u,
            fillColor = farLimbFill,
            strokeColor = farStrokeColor,
            strokeW = strokeW * 0.88f,
            u = u
        )
        drawArticulatedLeg(
            path = rig.limbPath,
            j0x = anchorX + pose.farForeShoulderX * u, j0y = groundY + pose.farForeShoulderY * u,
            j1x = anchorX + pose.farForeElbowX * u, j1y = groundY + pose.farForeElbowY * u,
            j2x = anchorX + pose.farForeWristX * u, j2y = groundY + pose.farForeWristY * u,
            j3x = anchorX + pose.farForePawX * u, j3y = groundY + pose.farForePawY * u,
            r0 = 4.0f * u, r1 = 2.7f * u, r2 = 1.95f * u, r3 = 1.75f * u,
            fillColor = farLimbFill,
            strokeColor = farStrokeColor,
            strokeW = strokeW * 0.88f,
            u = u
        )

        // 2. Long tapered Persian leopard tail (zero per-frame FloatArray allocations)
        drawTaperedTail(
            pose = pose,
            rig = rig,
            anchorX = anchorX,
            groundY = groundY,
            u = u,
            fillColor = bodyFill,
            strokeColor = lineColor,
            tipAccentColor = spotColor,
            strokeW = strokeW * 0.92f
        )

        // 3. Sculpted muscular torso & neck silhouette
        drawSculptedTorso(
            pose = pose,
            path = rig.bodyPath,
            anchorX = anchorX,
            groundY = groundY,
            u = u,
            fillColor = bodyFill,
            strokeColor = lineColor,
            strokeW = strokeW
        )

        // 4. Parametric Persian leopard rosettes (bound directly to the deforming spine!)
        drawSpineRosettes(
            pose = pose,
            anchorX = anchorX,
            groundY = groundY,
            u = u,
            spotColor = spotColor,
            strokeW = strokeW * 0.62f
        )

        // 5. Near-side muscular legs (drawn over torso edge with clean silhouette integration)
        drawArticulatedLeg(
            path = rig.limbPath,
            j0x = anchorX + pose.hipX * u, j0y = groundY + pose.hipY * u,
            j1x = anchorX + pose.nearHindKneeX * u, j1y = groundY + pose.nearHindKneeY * u,
            j2x = anchorX + pose.nearHindHockX * u, j2y = groundY + pose.nearHindHockY * u,
            j3x = anchorX + pose.nearHindPawX * u, j3y = groundY + pose.nearHindPawY * u,
            r0 = 4.9f * u, r1 = 3.25f * u, r2 = 2.1f * u, r3 = 1.85f * u,
            fillColor = bodyFill,
            strokeColor = lineColor,
            strokeW = strokeW,
            u = u
        )
        drawArticulatedLeg(
            path = rig.limbPath,
            j0x = anchorX + pose.nearForeShoulderX * u, j0y = groundY + pose.nearForeShoulderY * u,
            j1x = anchorX + pose.nearForeElbowX * u, j1y = groundY + pose.nearForeElbowY * u,
            j2x = anchorX + pose.nearForeWristX * u, j2y = groundY + pose.nearForeWristY * u,
            j3x = anchorX + pose.nearForePawX * u, j3y = groundY + pose.nearForePawY * u,
            r0 = 4.2f * u, r1 = 2.85f * u, r2 = 2.0f * u, r3 = 1.85f * u,
            fillColor = bodyFill,
            strokeColor = lineColor,
            strokeW = strokeW,
            u = u
        )

        // 6. Sculpted Persian leopard head, rounded ears, opening/closing eye & snout
        drawLeopardHead(
            pose = pose,
            rig = rig,
            anchorX = anchorX,
            groundY = groundY,
            u = u,
            fillColor = bodyFill,
            strokeColor = lineColor,
            surfaceColor = surfaceColor,
            strokeW = strokeW
        )
    }

    /**
     * Draws a continuous, smooth tapered organic torso wrapping around `hip -> waist -> chest -> neck`.
     */
    private fun DrawScope.drawSculptedTorso(
        pose: MutableLeopardPose,
        path: Path,
        anchorX: Float,
        groundY: Float,
        u: Float,
        fillColor: Color,
        strokeColor: Color,
        strokeW: Float
    ) {
        val hx = anchorX + pose.hipX * u; val hy = groundY + pose.hipY * u
        val wx = anchorX + pose.waistX * u; val wy = groundY + pose.waistY * u
        val cx = anchorX + pose.chestX * u; val cy = groundY + pose.chestY * u
        val nx = anchorX + pose.neckX * u; val ny = groundY + pose.neckY * u

        // Compute smooth upward-pointing perpendicular normals at each spine station
        val (hNx, hNy) = upNormal(hx, hy, wx, wy)
        val (wNx, wNy) = upNormal(hx, hy, cx, cy)
        val (cNx, cNy) = upNormal(wx, wy, nx, ny)
        val (nNx, nNy) = upNormal(cx, cy, nx, ny)

        val d = pose.torsoDepthScale
        // Dorsal (back) thickness & ventral (belly/chest) thickness in px
        val hipUp = 6.2f * u * d; val hipDn = 5.4f * u * d
        val waistUp = 4.8f * u * d; val waistDn = 4.2f * u * d
        val chestUp = 6.0f * u * d; val chestDn = 6.6f * u * d
        val neckUp = 4.0f * u; val neckDn = 4.2f * u

        // Dorsal contour points (from rump over lumbar to shoulder & neck top)
        val rumpBackX = hx - hNy * 5.2f * u
        val rumpBackY = hy + hNx * 5.2f * u
        val dHipX = hx + hNx * hipUp; val dHipY = hy + hNy * hipUp
        val dWaistX = wx + wNx * waistUp; val dWaistY = wy + wNy * waistUp
        val dChestX = cx + cNx * chestUp; val dChestY = cy + cNy * chestUp
        val dNeckX = nx + nNx * neckUp; val dNeckY = ny + nNy * neckUp

        // Ventral contour points (from throat under barrel chest & tucked waist to haunch bottom)
        val vNeckX = nx - nNx * neckDn; val vNeckY = ny - nNy * neckDn
        val vChestX = cx - cNx * chestDn; val vChestY = cy - cNy * chestDn
        val vWaistX = wx - wNx * waistDn; val vWaistY = wy - wNy * waistDn
        val vHipX = hx - hNx * hipDn; val vHipY = hy - hNy * hipDn

        path.reset()
        path.moveTo(rumpBackX, rumpBackY)
        // Rounded rump -> dorsal spine -> neck crest
        path.quadraticTo(
            rumpBackX + hNx * hipUp * 0.9f,
            rumpBackY + hNy * hipUp * 0.9f,
            dHipX,
            dHipY
        )
        path.cubicTo(
            lerp(dHipX, dWaistX, 0.55f), lerp(dHipY, dWaistY, 0.55f),
            lerp(dWaistX, dChestX, 0.25f), lerp(dWaistY, dChestY, 0.25f),
            dWaistX, dWaistY
        )
        path.cubicTo(
            lerp(dWaistX, dChestX, 0.65f), lerp(dWaistY, dChestY, 0.65f),
            lerp(dChestX, dNeckX, 0.15f), lerp(dChestY, dNeckY, 0.15f),
            dChestX, dChestY
        )
        path.quadraticTo(
            lerp(dChestX, dNeckX, 0.55f), lerp(dChestY, dNeckY, 0.55f),
            dNeckX, dNeckY
        )
        // Smooth cap across neck-to-head junction
        path.quadraticTo(
            nx + (cx - wx) * 0.12f,
            ny + (cy - wy) * 0.12f,
            vNeckX,
            vNeckY
        )
        // Throat -> deep muscular chest -> athletic tucked waist -> rounded haunch underside
        path.quadraticTo(
            lerp(vNeckX, vChestX, 0.55f), lerp(vNeckY, vChestY, 0.55f),
            vChestX, vChestY
        )
        path.cubicTo(
            lerp(vChestX, vWaistX, 0.55f), lerp(vChestY, vWaistY, 0.55f),
            lerp(vWaistX, vHipX, 0.20f), lerp(vWaistY, vHipY, 0.20f),
            vWaistX, vWaistY
        )
        path.cubicTo(
            lerp(vWaistX, vHipX, 0.65f), lerp(vWaistY, vHipY, 0.65f),
            vHipX, vHipY,
            vHipX, vHipY
        )
        path.quadraticTo(
            rumpBackX - hNx * hipDn * 0.85f,
            rumpBackY - hNy * hipDn * 0.85f,
            rumpBackX,
            rumpBackY
        )
        path.close()

        drawPath(path = path, color = fillColor, style = Fill)
        drawPath(
            path = path,
            color = strokeColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    /**
     * Draws a smooth muscular 3-segment feline limb with tapered organic contours and rounded paw.
     */
    private fun DrawScope.drawArticulatedLeg(
        path: Path,
        j0x: Float, j0y: Float,
        j1x: Float, j1y: Float,
        j2x: Float, j2y: Float,
        j3x: Float, j3y: Float,
        r0: Float, r1: Float, r2: Float, r3: Float,
        fillColor: Color,
        strokeColor: Color,
        strokeW: Float,
        u: Float
    ) {
        val (n0x, n0y) = leftNormal(j0x, j0y, j1x, j1y)
        val (n1x, n1y) = leftNormal(j0x, j0y, j2x, j2y)
        val (n2x, n2y) = leftNormal(j1x, j1y, j3x, j3y)
        val (n3x, n3y) = leftNormal(j2x, j2y, j3x, j3y)

        // Forward toe protrusion for unmistakable padded feline paw silhouette
        val pawToeX = j3x + 2.7f * u
        val pawToeY = j3y + 0.35f * u

        path.reset()
        path.moveTo(j0x + n0x * r0, j0y + n0y * r0)
        path.quadraticTo(
            lerp(j0x + n0x * r0, j1x + n1x * r1, 0.55f),
            lerp(j0y + n0y * r0, j1y + n1y * r1, 0.55f),
            j1x + n1x * r1,
            j1y + n1y * r1
        )
        path.quadraticTo(
            lerp(j1x + n1x * r1, j2x + n2x * r2, 0.55f),
            lerp(j1y + n1y * r1, j2y + n2y * r2, 0.55f),
            j2x + n2x * r2,
            j2y + n2y * r2
        )
        path.lineTo(j3x + n3x * r3, j3y + n3y * r3)

        // Rounded feline paw pad curving slightly forward (+X)
        path.cubicTo(
            pawToeX + 1.1f * u, j3y - 1.2f * u,
            pawToeX + 1.2f * u, pawToeY + 1.6f * u,
            j3x - 0.8f * u, j3y + 1.5f * u
        )
        path.lineTo(j3x - n3x * r3, j3y - n3y * r3)

        path.lineTo(j2x - n2x * r2, j2y - n2y * r2)
        path.quadraticTo(
            lerp(j2x - n2x * r2, j1x - n1x * r1, 0.55f),
            lerp(j2y - n2y * r2, j1y - n1y * r1, 0.55f),
            j1x - n1x * r1,
            j1y - n1y * r1
        )
        path.quadraticTo(
            lerp(j1x - n1x * r1, j0x - n0x * r0, 0.55f),
            lerp(j1y - n1y * r1, j0y - n0y * r0, 0.55f),
            j0x - n0x * r0,
            j0y - n0y * r0
        )
        path.close()

        drawPath(path = path, color = fillColor, style = Fill)
        drawPath(
            path = path,
            color = strokeColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    /**
     * Draws the long, flowing, tapered Persian leopard tail using pre-allocated rail arrays
     * in [rig] (zero per-frame heap allocations).
     */
    private fun DrawScope.drawTaperedTail(
        pose: MutableLeopardPose,
        rig: LeopardVectorRig,
        anchorX: Float,
        groundY: Float,
        u: Float,
        fillColor: Color,
        strokeColor: Color,
        tipAccentColor: Color,
        strokeW: Float
    ) {
        val p0x = anchorX + pose.tail0X * u; val p0y = groundY + pose.tail0Y * u
        val p1x = anchorX + pose.tail1X * u; val p1y = groundY + pose.tail1Y * u
        val p2x = anchorX + pose.tail2X * u; val p2y = groundY + pose.tail2Y * u
        val p3x = anchorX + pose.tail3X * u; val p3y = groundY + pose.tail3Y * u

        val steps = LeopardVectorRig.TAIL_STEPS
        val topX = rig.tailTopX
        val topY = rig.tailTopY
        val botX = rig.tailBotX
        val botY = rig.tailBotY

        for (i in 0..steps) {
            val t = i.toFloat() / steps.toFloat()
            val mt = 1f - t
            val cx = mt * mt * mt * p0x + 3f * mt * mt * t * p1x + 3f * mt * t * t * p2x + t * t * t * p3x
            val cy = mt * mt * mt * p0y + 3f * mt * mt * t * p1y + 3f * mt * t * t * p2y + t * t * t * p3y

            // Analytical cubic Bezier derivative for exact normal along the tail
            val dx = 3f * mt * mt * (p1x - p0x) + 6f * mt * t * (p2x - p1x) + 3f * t * t * (p3x - p2x)
            val dy = 3f * mt * mt * (p1y - p0y) + 6f * mt * t * (p2y - p1y) + 3f * t * t * (p3y - p2y)
            val len = max(0.001f, hypot(dx, dy))
            val nx = -dy / len
            val ny = dx / len

            // Persian leopard tail: plush at base, softly tapered, slightly full near the tip
            val halfW = (2.25f - t * 0.72f + sin(t * PI.toFloat()) * 0.25f) * u
            topX[i] = cx + nx * halfW
            topY[i] = cy + ny * halfW
            botX[i] = cx - nx * halfW
            botY[i] = cy - ny * halfW
        }

        val path = rig.tailPath
        path.reset()
        path.moveTo(topX[0], topY[0])
        for (i in 1..steps) {
            path.lineTo(topX[i], topY[i])
        }
        // Rounded plush tail tip
        path.quadraticTo(
            p3x + (topX[steps] - topX[steps - 1]) * 0.9f,
            p3y + (topY[steps] - topY[steps - 1]) * 0.9f,
            botX[steps],
            botY[steps]
        )
        for (i in steps - 1 downTo 0) {
            path.lineTo(botX[i], botY[i])
        }
        path.close()

        drawPath(path = path, color = fillColor, style = Fill)
        drawPath(
            path = path,
            color = strokeColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Characteristic Persian leopard dark tail rings & tip accent
        for (ring in 1..3) {
            val idx = (steps * (0.45f + ring * 0.16f)).toInt().coerceIn(2, steps - 1)
            val rx = (topX[idx] + botX[idx]) * 0.5f
            val ry = (topY[idx] + botY[idx]) * 0.5f
            drawCircle(
                color = tipAccentColor,
                radius = (1.15f - ring * 0.10f) * u,
                center = Offset(rx, ry)
            )
        }
    }

    /**
     * Draws the signature Persian leopard rosettes anchored parametrically along the spine
     * so every spot flows naturally as the spine curls, sits, or stretches into a full gallop.
     */
    private fun DrawScope.drawSpineRosettes(
        pose: MutableLeopardPose,
        anchorX: Float,
        groundY: Float,
        u: Float,
        spotColor: Color,
        strokeW: Float
    ) {
        val hx = anchorX + pose.hipX * u; val hy = groundY + pose.hipY * u
        val wx = anchorX + pose.waistX * u; val wy = groundY + pose.waistY * u
        val cx = anchorX + pose.chestX * u; val cy = groundY + pose.chestY * u

        for (i in SPINE_ROSETTES.indices) {
            val spec = SPINE_ROSETTES[i]
            val t = spec[0]
            val latU = spec[1] * pose.torsoDepthScale
            val r = spec[2] * u

            val mt = 1f - t
            val sx = mt * mt * hx + 2f * mt * t * wx + t * t * cx
            val sy = mt * mt * hy + 2f * mt * t * wy + t * t * cy
            val tx = 2f * mt * (wx - hx) + 2f * t * (cx - wx)
            val ty = 2f * mt * (wy - hy) + 2f * t * (cy - wy)
            val len = max(0.001f, hypot(tx, ty))
            // Upward perpendicular normal
            var nx = ty / len
            var ny = -tx / len
            if (ny > 0f) {
                nx = -nx
                ny = -ny
            }

            val rx = sx + nx * latU * u
            val ry = sy + ny * latU * u

            // Authentic leopard rosette: open broken ring + soft inner dot
            drawArc(
                color = spotColor,
                startAngle = (i * 53f) % 360f,
                sweepAngle = 250f,
                useCenter = false,
                topLeft = Offset(rx - r, ry - r * 0.85f),
                size = Size(r * 2f, r * 1.7f),
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            if (i % 2 == 0) {
                drawCircle(
                    color = spotColor.copy(alpha = spotColor.alpha * 0.55f),
                    radius = r * 0.34f,
                    center = Offset(rx, ry)
                )
            }
        }
    }

    /**
     * Draws the iconic sculpted big-cat head (broad cranium, distinct muzzle bridge,
     * rounded Persian leopard ears, smooth opening/closing eye, nose, and whiskers).
     */
    private fun DrawScope.drawLeopardHead(
        pose: MutableLeopardPose,
        rig: LeopardVectorRig,
        anchorX: Float,
        groundY: Float,
        u: Float,
        fillColor: Color,
        strokeColor: Color,
        surfaceColor: Color,
        strokeW: Float
    ) {
        val hx = anchorX + pose.headX * u
        val hy = groundY + pose.headY * u
        val earFlat = pose.earFlatten01

        rotate(degrees = pose.headAngleDeg, pivot = Offset(hx, hy)) {
            // 1. Far rounded feline ear (behind crown)
            val earPath = rig.earPath
            val farEarTilt = earFlat * 2.2f * u
            earPath.reset()
            earPath.moveTo(hx - 0.5f * u, hy - 4.4f * u)
            earPath.quadraticTo(
                hx + 1.2f * u - farEarTilt, hy - 8.8f * u + earFlat * 1.5f * u,
                hx + 3.2f * u - farEarTilt * 0.4f, hy - 4.5f * u
            )
            earPath.close()
            drawPath(path = earPath, color = fillColor, style = Fill)
            drawPath(
                path = earPath,
                color = strokeColor.copy(alpha = 0.78f),
                style = Stroke(width = strokeW * 0.88f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 2. Sculpted big-cat skull & strong square leopard muzzle
            val headPath = rig.headPath
            headPath.reset()
            headPath.moveTo(hx - 6.8f * u, hy - 2.0f * u) // back of skull / neck junction
            headPath.cubicTo(
                hx - 5.5f * u, hy - 6.4f * u,
                hx + 0.5f * u, hy - 6.6f * u,
                hx + 4.4f * u, hy - 3.6f * u // brow ridge
            )
            headPath.lineTo(hx + 9.2f * u, hy - 1.6f * u) // strong feline nose bridge
            headPath.quadraticTo(
                hx + 10.6f * u, hy + 0.1f * u,
                hx + 9.4f * u, hy + 2.3f * u // square leopard snout front
            )
            headPath.quadraticTo(
                hx + 7.4f * u, hy + 3.8f * u,
                hx + 3.6f * u, hy + 3.6f * u // lower jaw / chin
            )
            headPath.cubicTo(
                hx - 0.8f * u, hy + 4.4f * u,
                hx - 5.6f * u, hy + 3.4f * u,
                hx - 6.8f * u, hy - 2.0f * u
            )
            headPath.close()

            drawPath(path = headPath, color = fillColor, style = Fill)
            drawPath(
                path = headPath,
                color = strokeColor,
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 3. Near rounded feline ear (flattens back sleekly when sprinting!)
            val nearEarBack = earFlat * 2.8f * u
            earPath.reset()
            earPath.moveTo(hx - 4.4f * u, hy - 4.2f * u)
            earPath.quadraticTo(
                hx - 3.6f * u - nearEarBack, hy - 9.4f * u + earFlat * 1.9f * u,
                hx - 0.6f * u - nearEarBack * 0.35f, hy - 5.0f * u
            )
            earPath.close()
            drawPath(path = earPath, color = fillColor, style = Fill)
            drawPath(
                path = earPath,
                color = strokeColor,
                style = Stroke(width = strokeW * 0.92f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 4. Feline nose pad
            drawCircle(
                color = strokeColor,
                radius = 1.15f * u,
                center = Offset(hx + 9.4f * u, hy - 0.8f * u)
            )

            // 5. Expressive eye (smoothly transitions from peaceful closed sleeping arc to alert feline eye)
            val eyeX = hx + 3.5f * u
            val eyeY = hy - 1.5f * u
            val eyeOpen = pose.eyeOpen01.coerceIn(0f, 1f)
            if (eyeOpen < 0.22f) {
                val eyePath = rig.eyePath
                eyePath.reset()
                eyePath.moveTo(eyeX - 1.45f * u, eyeY)
                eyePath.quadraticTo(eyeX, eyeY + 1.1f * u, eyeX + 1.45f * u, eyeY - 0.1f * u)
                drawPath(
                    path = eyePath,
                    color = strokeColor,
                    style = Stroke(width = strokeW * 0.80f, cap = StrokeCap.Round)
                )
            } else {
                val eyeH = (1.35f * eyeOpen).coerceAtLeast(0.45f) * u
                drawOval(
                    color = strokeColor,
                    topLeft = Offset(eyeX - 1.35f * u, eyeY - eyeH * 0.65f),
                    size = Size(2.7f * u, eyeH * 1.3f)
                )
                // Crisp glint inside alert eye
                if (eyeOpen > 0.55f) {
                    drawCircle(
                        color = surfaceColor,
                        radius = 0.42f * u,
                        center = Offset(eyeX + 0.45f * u, eyeY - 0.25f * u)
                    )
                }
            }

            // 6. Subtle cheek & muzzle whiskers
            val whiskerColor = strokeColor.copy(alpha = 0.42f)
            drawLine(
                color = whiskerColor,
                start = Offset(hx + 7.2f * u, hy + 1.1f * u),
                end = Offset(hx + 11.4f * u, hy + 1.8f * u),
                strokeWidth = strokeW * 0.48f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = whiskerColor,
                start = Offset(hx + 6.9f * u, hy + 2.0f * u),
                end = Offset(hx + 10.6f * u, hy + 3.4f * u),
                strokeWidth = strokeW * 0.45f,
                cap = StrokeCap.Round
            )
        }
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

    private fun upNormal(x1: Float, y1: Float, x2: Float, y2: Float): Pair<Float, Float> {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = max(0.001f, hypot(dx, dy))
        var nx = dy / len
        var ny = -dx / len
        // Ensure normal consistently points UP (-Y in Canvas space)
        if (ny > 0f) {
            nx = -nx
            ny = -ny
        }
        return nx to ny
    }

    private fun leftNormal(x1: Float, y1: Float, x2: Float, y2: Float): Pair<Float, Float> {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = max(0.001f, hypot(dx, dy))
        return (-dy / len) to (dx / len)
    }

    private fun blendColor(bg: Color, fg: Color, fraction: Float): Color {
        val f = fraction.coerceIn(0f, 1f)
        val inv = 1f - f
        return Color(
            red = bg.red * inv + fg.red * f,
            green = bg.green * inv + fg.green * f,
            blue = bg.blue * inv + fg.blue * f,
            alpha = 1f
        )
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smootherStep01(x: Float): Float {
        val c = min(1f, max(0f, x))
        return c * c * c * (c * (c * 6f - 15f) + 10f)
    }
}
