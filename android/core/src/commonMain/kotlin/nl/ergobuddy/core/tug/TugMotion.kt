package nl.ergobuddy.core.tug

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
 * A figure of the tug of war: pure functions from the pull of a stroke, the places of the feet and the height of the rope to the joints. Figure units, origin on
 * the ground under the figure, x forward (towards the mud pit, where it looks), y down (the ground is 0, up is negative). Nothing allocates: the joints go into
 * the array of the caller, x then y ([HEAD] and the other constants are the index of the x).
 */
object TugMotion {
    const val HEAD = 0
    const val SHOULDER = 2
    const val HIP = 4
    const val KNEE_FAR = 6
    const val FOOT_FAR = 8
    const val KNEE_NEAR = 10
    const val FOOT_NEAR = 12
    const val ELBOW = 14
    const val HAND = 16
    const val JOINTS = 18

    const val TORSO = 30.0
    const val NECK = 14.0
    const val HEAD_R = 10.0
    const val THIGH = 22.0
    const val SHIN = 22.0
    const val UPPER = 15.0
    const val FORE = 15.0

    /** Where the two feet stand when nobody moves them: ahead of the hips, the heels braced against the pull. */
    const val STANCE_FAR = 2.0
    const val STANCE_NEAR = 14.0

    /** The height of the rope above the ground: just above the hips of a braced figure. */
    const val ROPE_HEIGHT = 42.0

    /** Share of a stroke in which the rope is jerked in; the rest of the stroke the figure comes back. */
    private const val DRIVE = 0.35

    private fun ease(x: Double): Double {
        val t = x.coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t

    /** How far the figure has pulled at [phase] of a stroke (0 = the drive starts): 0 ready, 1 laid back with the rope in the belly. */
    fun pull(phase: Double): Double {
        val p = phase - floor(phase)
        return if (p < DRIVE) ease(p / DRIVE) else 1 - ease((p - DRIVE) / (1 - DRIVE))
    }

    /** The joint between a and b for bones l1 and l2, written at [at]; [side] picks which way it bends. */
    private fun bend(ax: Double, ay: Double, bx: Double, by: Double, l1: Double, l2: Double, side: Double, out: FloatArray, at: Int) {
        val dx = bx - ax
        val dy = by - ay
        val real = max(1e-6, hypot(dx, dy))
        val d = real.coerceIn(abs(l1 - l2) + 0.1, l1 + l2)
        val ux = dx / real
        val uy = dy / real
        val along = (l1 * l1 - l2 * l2 + d * d) / (2 * d)
        val off = sqrt(max(0.0, l1 * l1 - along * along))
        out[at] = (ax + ux * along - uy * off * side).toFloat()
        out[at + 1] = (ay + uy * along + ux * off * side).toFloat()
    }

    /**
     * All joints into [out] (at least [JOINTS] floats).
     *
     * @param pull 0..1 from [pull]
     * @param strain 0..1, how hard this rower works: more lean
     * @param ease 0..1, stands up straight and lets go of the strain (the winners)
     * @param fall 0..1, tumbles forward into the mud (the losers)
     * @param footFar and [footNear] the places of the feet (x), [liftFar] and [liftNear] how far off the ground (a step)
     * @param ropeHeight the height of the rope above this figure's ground; the hands stay on it
     */
    fun pose(
        pull: Double, strain: Double, ease: Double, fall: Double, footFar: Double, liftFar: Double, footNear: Double, liftNear: Double, ropeHeight: Double, out: FloatArray,
    ) {
        val lean = lerp((22 + 16 * pull + 8 * strain) * PI / 180, 4 * PI / 180, ease)
        var hipX = lerp(-12 - 6 * pull, -2.0, ease) + (footFar - STANCE_FAR + footNear - STANCE_NEAR) * 0.25
        var hipY = lerp(-33 - 2 * pull, -40.0, ease)
        // tumbling: the hips drop and go forward, the back turns over
        hipX = lerp(hipX, 6.0, fall)
        hipY = lerp(hipY, -13.0, fall)
        val back = lerp(lean, -82 * PI / 180, fall)
        val farY = -liftFar
        val nearY = -liftNear
        // both feet stay in reach of the legs: the hips give way, not the feet
        val reachOfLeg = THIGH + SHIN - 0.3
        for (n in 0 until 3) {
            var d = hypot(hipX - footFar, hipY - farY)
            if (d > reachOfLeg) {
                hipX += (footFar - hipX) * (d - reachOfLeg) / d
                hipY += (farY - hipY) * (d - reachOfLeg) / d
            }
            d = hypot(hipX - footNear, hipY - nearY)
            if (d > reachOfLeg) {
                hipX += (footNear - hipX) * (d - reachOfLeg) / d
                hipY += (nearY - hipY) * (d - reachOfLeg) / d
            }
        }
        val shX = hipX - TORSO * sin(back)
        val shY = hipY - TORSO * cos(back)
        val look = back * 0.35
        val headX = shX - NECK * sin(look)
        val headY = shY - NECK * cos(look)
        // the hands on the rope: as far forward as straight arms allow, drawn in to the belly by the pull; in the mud they lie in front
        val handY = lerp(-ropeHeight, -4.0, fall)
        val arm = UPPER + FORE - 0.5
        val dy = handY - shY
        val reach = shX + sqrt(max(0.0, arm * arm - dy * dy))
        val handX = lerp(reach - 12 * pull, shX + 22, max(ease * 0.4, fall))
        out[HEAD] = headX.toFloat(); out[HEAD + 1] = headY.toFloat()
        out[SHOULDER] = shX.toFloat(); out[SHOULDER + 1] = shY.toFloat()
        out[HIP] = hipX.toFloat(); out[HIP + 1] = hipY.toFloat()
        bend(shX, shY, handX, handY, UPPER, FORE, 1.0, out, ELBOW)
        out[HAND] = handX.toFloat(); out[HAND + 1] = handY.toFloat()
        // the knees point up and forward
        bend(hipX, hipY, footFar, farY, THIGH, SHIN, -1.0, out, KNEE_FAR)
        bend(hipX, hipY, footNear, nearY, THIGH, SHIN, -1.0, out, KNEE_NEAR)
        out[FOOT_FAR] = footFar.toFloat(); out[FOOT_FAR + 1] = farY.toFloat()
        out[FOOT_NEAR] = footNear.toFloat(); out[FOOT_NEAR + 1] = nearY.toFloat()
    }
}

/**
 * The stroke of one rower: a new stroke starts the drive at once, between strokes the phase runs on at the rate and stops at the end of the stroke, so that
 * somebody who stops rowing comes to rest.
 */
class TugStroke {
    var phase = 1.0
        private set
    private var strokes = -1

    fun advance(dtSeconds: Double, newStrokes: Int, rate: Int) {
        phase = if (strokes >= 0 && newStrokes != strokes) {
            0.0
        } else {
            // without a rate what was started is still finished
            min(1.0, phase + dtSeconds * (if (rate > 0) rate / 60.0 else 0.5))
        }
        strokes = newStrokes
    }
}

/**
 * Where the feet of one rower stand on the grass, along the rope. A foot that stands does not move. When the body goes backwards (the team wins rope) the feet
 * step after it, one at a time; when the body is pulled forwards past what the legs can brace, the heels are dragged along ([slipping], for the dust).
 *
 * @property forward +1 when this rower looks to the right, -1 to the left
 */
class TugFooting(private val forward: Double) {
    private val foot = DoubleArray(2)
    private val from = DoubleArray(2)
    private val swing = doubleArrayOf(1.0, 1.0)
    private var scale = 1.0
    private var placed = false
    var slipping = false
        private set

    private fun home(i: Int) = if (i == 0) TugMotion.STANCE_FAR else TugMotion.STANCE_NEAR

    /** [body] is the place of the body along the rope (screen units), [unit] the screen units of one figure unit. */
    fun advance(dtSeconds: Double, body: Double, unit: Double) {
        if (!placed || unit != scale) {
            scale = unit
            place(body)
            placed = true
            return
        }
        slipping = false
        for (i in 0 until 2) if (swing[i] < 1) swing[i] = min(1.0, swing[i] + dtSeconds / STEP_SECONDS)
        for (i in 0 until 2) {
            if (swing[i] < 1) continue
            val ahead = forward * (foot[i] - body) / unit - home(i)
            // pulled forwards: the body gets ahead of its heels, which are dragged along
            if (ahead < -SLIP) {
                foot[i] = body + forward * (home(i) - SLIP) * unit
                slipping = true
            } else if (ahead > STEP && swing[1 - i] >= 1) {
                from[i] = foot[i]
                foot[i] = body + forward * home(i) * unit
                swing[i] = 0.0
            }
        }
    }

    /** Puts both feet where they stand braced under [body], at once: the start of a round, or without motion. */
    fun place(body: Double) {
        for (i in 0 until 2) {
            foot[i] = body + forward * home(i) * scale
            swing[i] = 1.0
        }
        slipping = false
    }

    /** The place of foot [i] (0 far, 1 near) relative to the body, in figure units, forward positive. */
    fun footAt(i: Int, body: Double): Double {
        val t = swing[i] * swing[i] * (3 - 2 * swing[i])
        val x = if (swing[i] >= 1) foot[i] else from[i] + (foot[i] - from[i]) * t
        return forward * (x - body) / scale
    }

    /** How far foot [i] is off the ground, in figure units. */
    fun lift(i: Int): Double = if (swing[i] >= 1) 0.0 else sin(PI * swing[i]) * STEP_HEIGHT

    /** The place of foot [i] on the grass (screen units). */
    fun world(i: Int): Double = foot[i]

    private companion object {
        const val STEP = 6.0
        const val SLIP = 7.0
        const val STEP_SECONDS = 0.28
        const val STEP_HEIGHT = 8.0
    }
}
