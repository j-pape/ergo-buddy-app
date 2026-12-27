package nl.ergobuddy.core.race

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The movement of the little rower of the logo on his rowing machine: pure functions from the phase of the stroke and the stroke rate to the joints, ported one
 * to one from `roeiertje.js` (movement measured for the commercial, fitted to the limbs of the logo). A box of 100 x 60, x to the right (the racing direction), y
 * down; the rower faces the flywheel on the right. Nothing in here allocates: the joints go into the array the caller gives.
 *
 * Joints in the array, x then y: head, shoulder, elbow, hand, hip, knee, foot, toe ([HEAD] and the other constants are the index of the x).
 */
object RowerMotion {
    const val HEAD = 0
    const val SHOULDER = 2
    const val ELBOW = 4
    const val HAND = 6
    const val HIP = 8
    const val KNEE = 10
    const val FOOT = 12
    const val TOE = 14
    const val JOINTS = 16

    /** Share of the drive in the table below. */
    private const val DRIVE = 0.464

    // one stroke from the catch, every 1/20: legs 0..1, back lean in degrees (negative = forward), arms 0..1 (straight..pulled), handle height 0..1
    private val STROKE = arrayOf(
        doubleArrayOf(0.02, -14.0, 0.00, 0.36), doubleArrayOf(0.09, -11.0, 0.00, 0.38), doubleArrayOf(0.27, -10.0, 0.00, 0.39), doubleArrayOf(0.49, -10.0, 0.00, 0.40),
        doubleArrayOf(0.71, -7.0, 0.00, 0.40), doubleArrayOf(0.89, -1.0, 0.00, 0.40), doubleArrayOf(0.98, 8.0, 0.00, 0.40), doubleArrayOf(0.99, 19.0, 0.08, 0.40),
        doubleArrayOf(1.00, 27.0, 0.65, 0.39), doubleArrayOf(0.99, 31.0, 1.00, 0.37), doubleArrayOf(0.98, 29.0, 1.00, 0.37), doubleArrayOf(0.97, 24.0, 0.85, 0.38),
        doubleArrayOf(0.93, 19.0, 0.55, 0.39), doubleArrayOf(0.89, 11.0, 0.25, 0.40), doubleArrayOf(0.81, 1.0, 0.04, 0.40), doubleArrayOf(0.66, -6.0, 0.00, 0.40),
        doubleArrayOf(0.50, -12.0, 0.00, 0.40), doubleArrayOf(0.29, -13.0, 0.00, 0.39), doubleArrayOf(0.08, -10.0, 0.00, 0.38), doubleArrayOf(0.00, -11.0, 0.00, 0.37),
    )

    // the machine and the limbs, in box units
    const val ANKLE_X = 78.0
    const val ANKLE_Y = 47.0
    const val TOE_X = 82.0
    const val TOE_Y = 48.5
    private const val HEEL_LIFT = 3.0
    private const val SEAT_Y = 44.0
    private const val HIP_CATCH = 62.0
    private const val HIP_FINISH = 36.0
    const val TORSO = 23.5
    private const val NECK = 11.2
    const val UPPER = 12.0
    const val FORE = 12.0
    const val THIGH = 24.0
    const val SHIN = 19.0

    /** Where a rower who stops sits still: the pose of the logo (legs flat, leaning back a little, arms half bent), a place in the table. */
    private const val REST = 0.58

    private fun clamp(x: Double, a: Double, b: Double) = max(a, min(b, x))
    private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
    private fun frac(x: Double) = x - floor(x)

    /** Periodic Catmull-Rom through column [c] of the table at position [u] (0..1). */
    private fun curve(c: Int, u: Double): Double {
        val n = STROKE.size
        val x = frac(u) * n
        val i = floor(x).toInt()
        val t = x - i
        val p0 = STROKE[(i - 1 + n) % n][c]
        val p1 = STROKE[i % n][c]
        val p2 = STROKE[(i + 1) % n][c]
        val p3 = STROKE[(i + 2) % n][c]
        return 0.5 * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (3 * p1 - p0 - 3 * p2 + p3) * t * t * t)
    }

    /** Share of the drive in one stroke at [rate] strokes a minute: 1:2 at 20, nearly 1:1 at 32. */
    fun driveShare(rate: Double): Double = clamp(1.0 / 3.0 + (rate - 20.0) / 12.0 * (0.475 - 1.0 / 3.0), 0.30, 0.48)

    /** From the time within the stroke (0..1, 0 = the catch) to the position in the table. */
    private fun strokePosition(phase: Double, rate: Double): Double {
        val p = frac(phase)
        val d = driveShare(rate)
        return if (p < d) p / d * DRIVE else DRIVE + (p - d) / (1 - d) * (1 - DRIVE)
    }

    /** The joint between a and b for bones of length l1 and l2, written to [out] at [at]; [side] -1 bends it upwards (the knee), +1 downwards (the elbow). a is left of b. */
    private fun bend(ax: Double, ay: Double, bx: Double, by: Double, l1: Double, l2: Double, side: Double, out: FloatArray, at: Int) {
        val dx = bx - ax
        val dy = by - ay
        val real = hypot(dx, dy)
        val d = clamp(real, abs(l1 - l2) + 0.1, l1 + l2)
        val ux = dx / real
        val uy = dy / real
        val along = (l1 * l1 - l2 * l2 + d * d) / (2 * d)
        val off = sqrt(max(0.0, l1 * l1 - along * along))
        out[at] = (ax + ux * along - uy * off * side).toFloat()
        out[at + 1] = (ay + uy * along + ux * off * side).toFloat()
    }

    /** All joints at time [phase] of a stroke at [rate] into [out] (at least [JOINTS] floats). Pure: the same input gives the same figure. */
    fun pose(phase: Double, rate: Double, out: FloatArray) = poseAt(strokePosition(phase, rate), out)

    private fun poseAt(u: Double, out: FloatArray) {
        val legs = clamp(curve(0, u), 0.0, 1.0)
        val back = curve(1, u)
        val lean = back * PI / 180
        val arms = clamp(curve(2, u), 0.0, 1.0)
        val high = curve(3, u)
        val hipX = lerp(HIP_CATCH, HIP_FINISH, legs)
        val hipY = SEAT_Y
        val shX = hipX - TORSO * sin(lean)
        val shY = hipY - TORSO * cos(lean)
        val look = (8 - back * 0.7) * PI / 180 // the head a little more upright than the back
        val headX = shX + NECK * sin(look)
        val headY = shY - NECK * cos(look)
        // near the catch the heel comes off the foot plate (the toes stay): that keeps the knees high
        val lift = clamp((hipX - 50) / (HIP_CATCH - 50), 0.0, 1.0)
        val footX = ANKLE_X
        val footY = ANKLE_Y - HEEL_LIFT * lift
        val handY = SEAT_Y - (high + 0.1) * TORSO
        // arms straight: the handle goes where the shoulder takes it; pulled: just in front of the body
        val dyh = handY - shY
        val straight = shX + sqrt(max(0.0, (UPPER + FORE) * (UPPER + FORE) - dyh * dyh))
        val handX = lerp(straight, shX + 8.5, arms)
        out[HEAD] = headX.toFloat(); out[HEAD + 1] = headY.toFloat()
        out[SHOULDER] = shX.toFloat(); out[SHOULDER + 1] = shY.toFloat()
        bend(shX, shY, handX, handY, UPPER, FORE, 1.0, out, ELBOW)
        out[HAND] = handX.toFloat(); out[HAND + 1] = handY.toFloat()
        out[HIP] = hipX.toFloat(); out[HIP + 1] = hipY.toFloat()
        bend(hipX, hipY, footX, footY, THIGH, SHIN, -1.0, out, KNEE)
        out[FOOT] = footX.toFloat(); out[FOOT + 1] = footY.toFloat()
        out[TOE] = TOE_X.toFloat(); out[TOE + 1] = TOE_Y.toFloat()
    }

    /** The little surge forward of the whole figure within a stroke, -0.5..0.5 (times 3 box units); it averages to nothing, so the distance stays true: drawing only. */
    fun surge(phase: Double, rate: Double): Double {
        val p = frac(phase)
        val d = driveShare(rate)
        fun ease(x: Double) = x * x * (3 - 2 * x)
        return if (p < d) -0.5 + ease(p / d) else 0.5 - ease((p - d) / (1 - d))
    }

    /** The phase at which a stopping rower comes to rest, at this rate. */
    fun restPhase(rate: Double): Double {
        val d = driveShare(rate)
        return d + (REST - DRIVE) / (1 - DRIVE) * (1 - d)
    }

    /**
     * The clock of one rower: a phase that runs on with the time. The [rate] is taken over at each catch, so that a stroke never changes speed halfway. With
     * `stop` the stroke is finished and then the figure sits still in the pose of the logo.
     */
    class Clock(var rate: Double = 22.0) {
        var phase = restPhase(22.0)
        var still = true

        /** One step of [dtSeconds]; [newRate] is for the next stroke. */
        fun advance(dtSeconds: Double, newRate: Double, stop: Boolean) {
            if (still && stop) return
            val next = phase + dtSeconds * rate / 60.0
            val rest = restPhase(rate)
            val newStroke = floor(next) > floor(phase)
            val passed = floor(next - rest) > floor(phase - rest)
            if (stop && passed) {
                phase = floor(next - rest) + rest
                still = true
                return
            }
            phase = next
            if (newStroke) rate = newRate
            still = false
        }
    }
}
