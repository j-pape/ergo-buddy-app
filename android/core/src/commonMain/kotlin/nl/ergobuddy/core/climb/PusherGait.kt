package nl.ergobuddy.core.climb

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The boulder pusher of Bergop, ported from `duwer.js` of the design: where the feet are and the pose of all joints, in the frame of the slope (x uphill along
 * the ground, y away from the ground is negative, (0,0) where the boulder rests). Nothing here allocates once the objects are made, so the screen can ask for a
 * pose every frame. `s` is the distance the boulder rolled, in the same units as the frame: planted feet are fixed to the ground, a point at world position w
 * is drawn at x = w - s.
 */
object Pusher {
    const val DRIVE = 0.4
    private const val R = 34.0
    private const val THIGH = 26.0
    private const val SHIN = 26.0
    private const val TORSO = 30.0
    private const val UPPER = 16.0
    private const val FORE = 16.0
    private const val HEAD = 11.0
    private const val ANKLE = 4.0
    private val HANDS = arrayOf(doubleArrayOf(-33.0, -42.2), doubleArrayOf(-28.2, -53.0))
    private const val LAND = -66.0

    private fun clamp(x: Double, a: Double, b: Double) = max(a, min(b, x))
    private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
    fun ease(x: Double): Double { val c = clamp(x, 0.0, 1.0); return c * c * (3 - 2 * c) }

    /** One foot: planted at world position [w], or in the air from [from] to [to] (relative to the boulder), [p] 0..1 through the swing. */
    class Foot {
        var w = 0.0
        var air = false
        var from = 0.0
        var to = 0.0
        var p = 0.0
        var dur = 1.0
        var high = 0.0
    }

    class Gait(s: Double = 0.0) {
        val feet = arrayOf(Foot(), Foot())
        var stepped = -1
        var back = false
        init { reset(s) }
        fun reset(s: Double) { feet[0].w = s - 96; feet[0].air = false; feet[1].w = s - 68; feet[1].air = false; stepped = -1; back = false }
    }

    /** All joints of one pose; filled by [pose]. */
    class Pose {
        val head = DoubleArray(2)
        val shoulder = DoubleArray(2)
        val hip = DoubleArray(2)
        val elbow = arrayOf(DoubleArray(2), DoubleArray(2))
        val hand = arrayOf(DoubleArray(2), DoubleArray(2))
        val knee = arrayOf(DoubleArray(2), DoubleArray(2))
        val ankle = arrayOf(DoubleArray(2), DoubleArray(2))
        val toe = arrayOf(DoubleArray(2), DoubleArray(2))
        val digging = BooleanArray(2)
    }

    private fun footX(f: Foot, s: Double): Double = if (!f.air) f.w - s else lerp(f.from, f.to, ease(f.p))
    private fun footLift(f: Foot): Double = if (!f.air) 0.0 else sin(PI * clamp(f.p, 0.0, 1.0)) * f.high

    /**
     * The next state of the feet. [stroke] is the number of the stroke, [phase] 0..1 in it, [dt] seconds, [braced] he is holding the boulder instead of walking it
     * up. Only one foot is ever in the air; a planted foot keeps its world position.
     */
    fun step(g: Gait, s: Double, stroke: Int, phase: Double, dt: Double, braced: Boolean) {
        for (f in g.feet) if (f.air) f.p += dt / f.dur
        for (f in g.feet) if (f.air && f.p >= 1) { f.w = s + f.to; f.air = false }
        if (g.feet[0].air || g.feet[1].air) return
        val a0 = g.feet[0].w - s; val a1 = g.feet[1].w - s
        val rear = if (a0 <= a1) 0 else 1; val front = 1 - rear
        val atRear = if (rear == 0) a0 else a1; val atFront = if (front == 0) a0 else a1
        fun lift(i: Int, from: Double, to: Double, dur: Double, high: Double) { val f = g.feet[i]; f.air = true; f.from = from; f.to = to; f.p = 0.0; f.dur = dur; f.high = high }
        if (atRear < -114) { lift(rear, atRear, LAND, 0.26, 9.0); g.back = false } // left far behind: catch up at once
        else if (atFront > -56) { lift(front, atFront, clamp(atRear - 17, -112.0, -80.0), 0.34, 5.0); g.back = true } // the boulder comes back: a small step down
        else if (braced) { if (atFront - atRear < 30) lift(rear, atRear, clamp(atFront - 40, -110.0, -90.0), 0.34, 5.0) } // feet apart to hold it
        else if (g.stepped != stroke && phase > DRIVE + 0.04 && phase < 0.8 && atRear < LAND - 1) { lift(rear, atRear, LAND, 0.82, 11.0); g.stepped = stroke; g.back = false }
    }

    /** The joint between a and b for bones l1 and l2 into [out]; [forward] picks the solution with the larger x, else the one with the larger y. */
    private fun bend(ax: Double, ay: Double, bx: Double, by: Double, l1: Double, l2: Double, forward: Boolean, out: DoubleArray) {
        val dx = bx - ax; val dy = by - ay
        val real = hypot(dx, dy).let { if (it == 0.0) 1.0 else it }
        val d = clamp(real, kotlin.math.abs(l1 - l2) + 0.1, l1 + l2)
        val ux = dx / real; val uy = dy / real
        val along = (l1 * l1 - l2 * l2 + d * d) / (2 * d)
        val off = sqrt(max(0.0, l1 * l1 - along * along))
        val o1x = ax + ux * along - uy * off; val o1y = ay + uy * along + ux * off
        val o2x = ax + ux * along + uy * off; val o2y = ay + uy * along - ux * off
        val first = if (forward) o1x > o2x else o1y > o2y
        // `pick(one, two)` of the design returns one when it is the larger, else two
        if (first) { out[0] = o1x; out[1] = o1y } else { out[0] = o2x; out[1] = o2y }
    }

    private fun turnPoint(fromX: Double, fromY: Double, ax: Double, ay: Double, bx: Double, by: Double, len: Double, goal: Double, cheer: Double, out: DoubleArray) {
        val at = atan2(by - ay, bx - ax)
        val to = at + atan2(sin(goal - at), cos(goal - at)) * cheer
        out[0] = fromX + len * cos(to); out[1] = fromY + len * sin(to)
    }

    private val tmpA = DoubleArray(2)
    private val tmpB = DoubleArray(2)

    /**
     * All joints into [out]. [slope] degrees, [brace] 0..1 (holding the boulder), [cheer] 0..1 (the near arm in the air). Leg i belongs to foot i of the gait,
     * arm 1 is the near arm. Not thread safe (one shared scratch): called from the main thread only.
     */
    fun pose(g: Gait, s: Double, phase: Double, slope: Double, brace: Double, cheer: Double, out: Pose) {
        val drive = if (phase < DRIVE) ease(phase / DRIVE) else 1 - ease((phase - DRIVE) / (1 - DRIVE))
        val push = drive * (1 - brace)
        val x0 = footX(g.feet[0], s); val x1 = footX(g.feet[1], s)
        out.ankle[0][0] = x0; out.ankle[0][1] = -ANKLE - footLift(g.feet[0])
        out.ankle[1][0] = x1; out.ankle[1][1] = -ANKLE - footLift(g.feet[1])
        val middle = (x0 + x1) / 2
        var hx = lerp(-78 + 8 * push + (middle + 82) * 0.25, -72.0, brace)
        var hy = lerp(-38 - 4 * push, -30.0, brace)
        val lean = (lerp(46 - 9 * push, 42.0, brace) - 0.4 * slope) * PI / 180
        val rx = 0.0; val ry = -R
        var sx = 0.0; var sy = 0.0
        val h1x = HANDS[1][0]; val h1y = HANDS[1][1]
        for (i in 0 until 6) {
            for (k in 0..1) {
                val ax = out.ankle[k][0]; val ay = out.ankle[k][1]
                val d = hypot(hx - ax, hy - ay); val far = THIGH + SHIN - 0.4
                if (d > far) { val t = (d - far) / d; hx = lerp(hx, ax, t); hy = lerp(hy, ay, t) }
            }
            sx = hx + TORSO * cos(lean); sy = hy - TORSO * sin(lean)
            val max = UPPER + FORE - 0.6
            var away = hypot(h1x - sx, h1y - sy) - max
            if (away > 0) {
                val to = atan2(h1y - hy, h1x - hx)
                val at = -lean + atan2(sin(to + lean), cos(to + lean)) * clamp(away / 10, 0.0, 1.0)
                sx = hx + TORSO * cos(at); sy = hy + TORSO * sin(at)
                away = hypot(h1x - sx, h1y - sy) - max
                if (away > 0) hx += away
            }
            val clear = hypot(sx - rx, sy - ry) - (R + lerp(12.0, 7.0, brace))
            if (clear < 0) hx += clear
        }
        out.hip[0] = hx; out.hip[1] = hy; out.shoulder[0] = sx; out.shoulder[1] = sy
        val bob = sin(phase * PI * 2) * 1.4 * (1 - brace)
        val up = lean + lerp(0.55, 0.25, brace)
        var headX = sx + 14 * cos(up); var headY = sy - 14 * sin(up) + bob
        val hd = hypot(headX - rx, headY - ry); val need = R + HEAD + 1
        if (hd < need) { headX = rx + (headX - rx) * need / hd; headY = ry + (headY - ry) * need / hd }
        out.head[0] = headX; out.head[1] = headY
        for (i in 0..1) {
            val hx2 = HANDS[i][0]; val hy2 = HANDS[i][1]
            bend(sx, sy, hx2, hy2, UPPER, FORE, false, out.elbow[i])
            out.hand[i][0] = hx2; out.hand[i][1] = hy2
            if (i == 1 && cheer > 0) { // both bones turn to straight up, keeping their length
                val ex = out.elbow[1][0]; val ey = out.elbow[1][1]
                turnPoint(sx, sy, sx, sy, ex, ey, UPPER, -2.2, cheer, tmpA)
                turnPoint(tmpA[0], tmpA[1], ex, ey, hx2, hy2, FORE, -1.75, cheer, tmpB)
                out.elbow[1][0] = tmpA[0]; out.elbow[1][1] = tmpA[1]; out.hand[1][0] = tmpB[0]; out.hand[1][1] = tmpB[1]
            }
        }
        for (i in 0..1) {
            val f = g.feet[i]
            bend(hx, hy, out.ankle[i][0], out.ankle[i][1], THIGH, SHIN, true, out.knee[i])
            // flat along the slope; toes down while swinging; heel dug in (toes up) when braced or stepping back
            val toeAngle = if (f.air) (if (g.back) -0.35 else 0.45) * sin(PI * f.p) else -0.4 * max(brace, if (g.back) 1.0 else 0.0)
            out.toe[i][0] = out.ankle[i][0] + 11 * cos(toeAngle); out.toe[i][1] = out.ankle[i][1] + 3 + 11 * sin(toeAngle)
            out.digging[i] = !f.air && (brace > 0.5 || g.back)
        }
    }
}
