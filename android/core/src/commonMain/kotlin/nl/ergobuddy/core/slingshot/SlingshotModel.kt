package nl.ergobuddy.core.slingshot

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The movement of Slingshot as pure functions of time, ported one to one from the MODEL block of the approved prototype
 * (designs/slingshot/definitief/prototype.html in the private design repository). World unit = 1 metre, y is up, 0 = the ground; the screen is the
 * 822 x 369 dp design canvas. Time t = 0 is the moment of release (the end of the 30 s of a round).
 *
 * Nothing here allocates per frame: a [SlingshotFlight] is made once per shot and filled in per frame.
 */
object SlingshotModel {
    const val Z0 = 10.0 // screen dp per world unit: pulling view ...
    const val Z1 = 1.886 // ... and ruler view (350 m over 660 dp)
    const val GYS0 = 316.0 // screen y of the ground line, pulling view
    const val GYS1 = 322.0 // ... and ruler view
    const val FORK_SX0 = 440.0 // screen x of the fork (the 0 m mark), pulling view
    const val FORK_SX1 = 120.0 // ... and ruler view
    const val SCR_CX = 411.0 // camera centre on screen
    const val SAG = .18 // pouch sag per dp of pull
    const val RW = 2.2 // stone radius in world units

    /** Anchors of the bands on the fork and the point where the pouch lets go (world units). */
    // the centres of the two dark tips of the fork (the circles at (38, 14) and (124, 28) of the fork drawing, which is 10 dp per world unit): the prototype
    // has (-4, 12) and (2,8, 9,6), which leaves the bands 12 dp below and 16 dp beside the tips
    const val TIPL_X = -4.2
    const val TIPL_Y = 13.2
    const val TIPR_X = 4.4
    const val TIPR_Y = 11.8
    const val AIM_X = 0.0
    const val AIM_Y = 10.8

    const val CAM_T0 = -0.1 // the zoom-out starts 0,1 s before the release ...
    const val CAM_DUR = 1.9 // ... and takes 1,9 s
    const val CAM_W = 9.0 // the camera follows with a critically damped spring (omega per second)
    const val SX_END = 720.0
    const val FINAL_CX = (SCR_CX - FORK_SX1) / Z1

    /** The ruler of the design runs to 350 m; a longer shot gets a ruler that is just as long as the next whole 50 m past the landing. */
    const val RULER_M = 350

    /** The ruler length for a shot of [d] metres: 350, or longer when the shot goes further. */
    fun rulerFor(d: Double): Int = max(RULER_M, (kotlin.math.ceil((d + 4) / 50) * 50).toInt())

    /** Screen dp per world unit in the ruler view for a ruler of [ruler] metres (350 m over 660 dp, as in the design). */
    fun z1For(ruler: Int): Double = if (ruler == RULER_M) Z1 else 660.0 / ruler

    /** The pull of a round never gets past this many dp behind the fork (the end of the stroke is 358). */
    const val MAX_PULL_PX = 354.0
    const val MIN_JERK_PX = 12.0
    const val JERK_MS = 250L
    const val DOUBLE_MEASURE_MS = 80L
    const val K0 = 2500.0

    fun ease(t: Double): Double = if (t < .5) 2 * t * t else 1 - ((-2 * t + 2) * (-2 * t + 2)) / 2
    fun smoother(x: Double): Double { val t = min(1.0, max(0.0, x)); return t * t * t * (t * (6 * t - 15) + 10) }
    fun lerp(a: Double, b: Double, u: Double): Double = a + (b - a) * u

    /** Pull length in dp (pulling view) for a total force K, and the tension 0..1. */
    fun pxOf(k: Double): Double = 58 + 300 * (1 - exp(-k / K0))
    fun tensionOf(k: Double): Double = 1 - exp(-k / K0)

    /**
     * Where the ring of the previous attempt is drawn: from the pull of the own stone, the difference with the pull of the previous attempt six times
     * bigger (at most 120 dp), so that it is seen. Further back than the stone = the previous attempt was further along at this moment.
     */
    fun ghostRingPx(ownPx: Double, ghostPx: Double): Double = ownPx + max(-120.0, min(120.0, 6 * (ghostPx - ownPx)))

    /** One stroke = one jerk: 0 to 1+ov (0,10 s), back to 1-0,4ov (0,18 s), to 1 (0,25 s), then exactly still. [tau] in seconds. */
    fun jerk(tau: Double, ov: Double): Double {
        if (tau <= 0) return 0.0
        if (tau >= .25) return 1.0
        return when {
            tau <= .10 -> lerp(0.0, 1 + ov, ease(tau / .10))
            tau <= .18 -> lerp(1 + ov, 1 - .4 * ov, ease((tau - .10) / .08))
            else -> lerp(1 - .4 * ov, 1.0, ease((tau - .18) / .07))
        }
    }

    /** The size of the jerk of a stroke of [watts] when the round total is [k]: at least 12 dp, and never past the end of the pull. */
    fun jerkSize(k: Int, watts: Int, fromPx: Double): Double = min(fromPx + max(MIN_JERK_PX, pxOf((k + watts).toDouble()) - pxOf(k.toDouble())), MAX_PULL_PX) - fromPx

    /** How a shot flies: lands at distance [d] (m). The launch direction is the line from the pouch to the aim point. */
    class Shot(px0: Double, val d: Double) {
        val px = px0
        val pX: Double = -px0 / 10
        val pY: Double = (90 - SAG * (px0 - 8)) / 10
        val length: Double = hypot(AIM_X - pX, AIM_Y - pY)
        val dirX: Double = (AIM_X - pX) / length
        val dirY: Double = (AIM_Y - pY) / length
        val th: Double = atan2(dirY, dirX)
        val flightS: Double = 2.1 * sqrt(d / 340)
        val vx: Double = d / flightS
        val vy: Double = vx * tan(th)
        val hA: Double = AIM_Y - RW
        val g: Double = 2 * (hA + vy * flightS) / (flightS * flightS)
        val v0: Double = hypot(vx, vy)
        val om: Double = v0 / length

        /** The end of the snap: the stone passes the aim point. */
        val te: Double = PI / (2 * om)

        /** The moment of the landing. */
        val landingT: Double get() = te + flightS
    }

    enum class StonePhase { SNAP, AIR, BOUNCE, REST }

    /** A stone's centre in world coordinates, its velocity and phase. Mutable, so that a frame does not allocate. */
    class Stone {
        var x = 0.0
        var y = 0.0
        var vx = 0.0
        var vy = 0.0
        var phase = StonePhase.SNAP
    }

    /** The stone at [t] seconds after the release (before it: in the pouch, at rest). */
    fun stoneAt(s: Shot, t: Double, reduced: Boolean, out: Stone): Stone {
        if (t <= 0) { out.x = s.pX; out.y = s.pY; out.vx = 0.0; out.vy = 0.0; out.phase = StonePhase.SNAP; return out }
        if (t < s.te) {
            val sd = s.length * (1 - cos(s.om * t)); val v = s.length * s.om * sin(s.om * t)
            out.x = s.pX + s.dirX * sd; out.y = s.pY + s.dirY * sd; out.vx = s.dirX * v; out.vy = s.dirY * v; out.phase = StonePhase.SNAP
            return out
        }
        val a = t - s.te
        if (a < s.flightS) {
            out.x = AIM_X + s.vx * a; out.y = RW + s.hA + s.vy * a - s.g * a * a / 2; out.vx = s.vx; out.vy = s.vy - s.g * a; out.phase = StonePhase.AIR
            return out
        }
        val u = a - s.flightS
        val roll = if (reduced) 0.0 else 4 * (1 - exp(-u / .25))
        val hop = if (reduced) 0.0 else if (u < .34) 6 * sin(PI * u / .34) else if (u < .54) 2.4 * sin(PI * (u - .34) / .2) else 0.0
        out.x = s.d + roll; out.y = RW + hop; out.vx = 0.0; out.vy = 0.0; out.phase = if (u < .54) StonePhase.BOUNCE else StonePhase.REST
        return out
    }

    fun zoomAt(t: Double, z1: Double = Z1): Double {
        val sz = smoother((t - CAM_T0) / CAM_DUR)
        return exp(lerp(ln(Z0), ln(z1), sz))
    }

    /** What the camera sees at one moment; [k] = 1 is the pulling view, 0 the ruler view, [rs] the stone radius on screen. */
    class Camera {
        var z = Z0
        var cx = (SCR_CX - FORK_SX0) / Z0
        var gy = GYS0
        var k = 1.0
        var rs = 22.0
    }

    /**
     * The camera follows the stone of one shot with a critically damped spring, tabulated once at 480 steps per second (the prototype does the same).
     * [sx0] is the screen x of the stone in the pulling view.
     */
    class Flight(val shot: Shot, val reduced: Boolean) {
        /** The length of the ruler in the end view, in metres, and the zoom of that view. */
        val rulerMetres: Int = rulerFor(shot.d)
        private val z1 = z1For(rulerMetres)
        private val finalCx = (SCR_CX - FORK_SX1) / z1
        private val sx0 = FORK_SX0 + Z0 * (-shot.px / 10)
        private val dt = 1.0 / 480
        private val t0 = -1.5
        private val n = (6 / dt).roundToInt()
        private val table = DoubleArray(n + 1)
        private val probe = Stone()

        init {
            val cx0 = (SCR_CX - FORK_SX0) / Z0
            var cx = cx0; var v = 0.0
            for (i in 0..n) {
                val t = t0 + i * dt
                table[i] = cx
                var target = cx0
                if (t > 0) {
                    val z = zoomAt(t, z1); val xs = stoneAt(shot, t, false, probe).x; val sxT = lerp(sx0, SX_END, smoother(t / 2.0))
                    val follow = xs - (sxT - SCR_CX) / z
                    target = lerp(follow, finalCx, smoother((t - 1.6) / 1.0))
                }
                val a = CAM_W * CAM_W * (target - cx) - 2 * CAM_W * v
                v += a * dt; cx += v * dt
            }
        }

        /** The camera at [t] (seconds after the release), written into [out]. */
        fun camera(t: Double, out: Camera): Camera {
            val z = zoomAt(t, z1)
            val k = (ln(z) - ln(z1)) / (ln(Z0) - ln(z1))
            var cx = (SCR_CX - FORK_SX0) / Z0
            if (t > 0) {
                val f = (t - t0) / dt; val i = min(n - 1, f.toInt())
                cx = lerp(table[i], table[i + 1], f - i)
            }
            out.z = z; out.cx = cx; out.gy = lerp(GYS1, GYS0, k); out.k = k; out.rs = 14 + 8 * k
            return out
        }
    }

    fun screenX(cam: Camera, wx: Double): Double = SCR_CX + cam.z * (wx - cam.cx)
    fun screenY(cam: Camera, wy: Double): Double = cam.gy - cam.z * (wy - RW) - cam.rs
}
