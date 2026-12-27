package nl.ergobuddy.core.bingo

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The tombola of the rest in Bingo: 32 balls tumbling in a turning drum (docs of the approved design, designs/bingo/definitief). A deterministic simulation with
 * a fixed step, so it looks the same for the same [seed] and costs nothing per frame beyond the arrays made here. One ball carries the drawn value ([TARGET]);
 * from [STEER_FROM_S] on it is steered to the gate at the bottom and leaves the drum there ([exitedAtS]), at the latest at [FORCE_EXIT_S].
 *
 * Units: dp, seconds, the middle of the drum is (0, 0), y points down.
 */
class BingoDrum(val seed: Long) {
    val n = BALLS
    val x = DoubleArray(n); val y = DoubleArray(n)
    val vx = DoubleArray(n); val vy = DoubleArray(n)
    val r = DoubleArray(n)

    /** Depth 0..1: balls above [FRONT] show their number and lie in front, the rest is small and pale. */
    val z = DoubleArray(n)

    /** Which ball is the drawn one. */
    val target: Int

    /** The angle of the drum in rad, and the time of the simulation in seconds. */
    var angle = 0.0; private set
    var time = 0.0; private set

    /** When the drawn ball left the drum, or null while it is inside; then [exitX], [exitY], [exitVx], [exitVy] say where and how fast. */
    var exitedAtS: Double? = null; private set
    var exitX = 0.0; private set
    var exitY = 0.0; private set
    var exitVx = 0.0; private set
    var exitVy = 0.0; private set

    private var rng = seed * 6364136223846793005L + 1442695040888963407L
    private fun rnd(): Double { rng = rng * 6364136223846793005L + 1442695040888963407L; return ((rng ushr 11).toDouble() / (1L shl 53)) }

    init {
        // a loose hexagonal start, then half a second of running in that is not shown
        var k = 0
        var ring = 0
        while (k < n) {
            val count = if (ring == 0) 1 else 6 * ring
            for (i in 0 until count) {
                if (k >= n) break
                val a = 2 * PI * i / count + ring * .4
                x[k] = cos(a) * ring * 24.0; y[k] = sin(a) * ring * 24.0 + 20
                k++
            }
            ring++
        }
        for (i in 0 until n) { r[i] = 10 + rnd() * 3; z[i] = rnd(); vx[i] = (rnd() - .5) * 60; vy[i] = (rnd() - .5) * 60 }
        target = (rnd() * n).toInt().coerceIn(0, n - 1)
        // the drawn ball is one of the numbered front balls, at a random depth within that group, with a size from the same range and the same collisions as
        // the others: it is numbered from the first frame and cannot be picked out; only when it has left the drum does it get emphasis
        z[target] = FRONT + (1.0 - FRONT) * rnd()
        repeat((RUN_IN_S * STEP_HZ).toInt()) { step() }
        time = 0.0
    }

    /** Moves the simulation to [toS] seconds (never back; make a new drum for another draw). */
    fun advanceTo(toS: Double) {
        while (time + DT <= toS) step()
    }

    private val omega: Double get() = if (time < 2.4) OMEGA else max(0.6, OMEGA - 1.0 * (time - 2.4))

    private fun step() {
        val dt = DT
        val w = omega
        angle += w * dt
        val out = exitedAtS != null
        for (i in 0 until n) {
            if (i == target && out) continue
            vy[i] += G * dt
            if (i == target && time >= STEER_FROM_S) steer(i, dt)
            val sp = sqrt(vx[i] * vx[i] + vy[i] * vy[i])
            if (sp > V_MAX) { vx[i] *= V_MAX / sp; vy[i] *= V_MAX / sp }
            x[i] += vx[i] * dt; y[i] += vy[i] * dt
        }
        for (i in 0 until n) {
            if (i == target && out) continue
            wall(i, w)
            paddles(i, w)
        }
        for (i in 0 until n) for (j in i + 1 until n) {
            if (out && (i == target || j == target)) continue
            collide(i, j)
        }
        time += dt
        if (!out) {
            val t = target
            val gx = GATE_X; val gy = GATE_Y
            val d = sqrt((x[t] - gx) * (x[t] - gx) + (y[t] - gy) * (y[t] - gy))
            if (time >= STEER_FROM_S && (d < GATE_R || time >= FORCE_EXIT_S)) {
                exitedAtS = time; exitX = x[t]; exitY = y[t]; exitVx = vx[t]; exitVy = vy[t]
            }
        }
    }

    private fun steer(i: Int, dt: Double) {
        val k = min(1.0, (time - STEER_FROM_S) / .8) * STEER_G
        var dx = GATE_X - x[i]; var dy = GATE_Y - y[i]
        val d = max(1.0, sqrt(dx * dx + dy * dy))
        dx /= d; dy /= d
        vx[i] += dx * k * dt; vy[i] += dy * k * dt
        // damping, so that it does not swing past the gate
        vx[i] *= 1 - 1.5 * dt; vy[i] *= 1 - 1.5 * dt
    }

    private fun wall(i: Int, w: Double) {
        val d = sqrt(x[i] * x[i] + y[i] * y[i])
        val lim = R - r[i]
        if (d <= lim || d == 0.0) return
        val nx = x[i] / d; val ny = y[i] / d
        x[i] = nx * lim; y[i] = ny * lim
        val vn = vx[i] * nx + vy[i] * ny
        if (vn > 0) { vx[i] -= (1 + E) * vn * nx; vy[i] -= (1 + E) * vn * ny }
        // the wall drags along with the turning drum
        val tx = -ny * w * R; val ty = nx * w * R
        vx[i] += (tx - vx[i]) * DRAG; vy[i] += (ty - vy[i]) * DRAG
    }

    private fun paddles(i: Int, w: Double) {
        for (p in 0 until 3) {
            val a = angle + p * 2 * PI / 3
            val ax = cos(a) * (R - PADDLE); val ay = sin(a) * (R - PADDLE)
            val bx = cos(a) * R; val by = sin(a) * R
            val ex = bx - ax; val ey = by - ay
            val t = (((x[i] - ax) * ex + (y[i] - ay) * ey) / (ex * ex + ey * ey)).coerceIn(0.0, 1.0)
            val cx = ax + ex * t; val cy = ay + ey * t
            var dx = x[i] - cx; var dy = y[i] - cy
            val d = sqrt(dx * dx + dy * dy)
            val lim = r[i] + 2.5
            if (d >= lim || d == 0.0) continue
            dx /= d; dy /= d
            x[i] = cx + dx * lim; y[i] = cy + dy * lim
            // the speed of the paddle at that place
            val px = -cy * w; val py = cx * w
            val rel = (vx[i] - px) * dx + (vy[i] - py) * dy
            if (rel < 0) { vx[i] -= (1 + E) * rel * dx; vy[i] -= (1 + E) * rel * dy }
        }
    }

    private fun collide(i: Int, j: Int) {
        var dx = x[j] - x[i]; var dy = y[j] - y[i]
        val lim = r[i] + r[j]
        val d2 = dx * dx + dy * dy
        if (d2 >= lim * lim || d2 == 0.0) return
        val d = sqrt(d2)
        dx /= d; dy /= d
        val push = (lim - d) / 2
        x[i] -= dx * push; y[i] -= dy * push; x[j] += dx * push; y[j] += dy * push
        val rel = (vx[j] - vx[i]) * dx + (vy[j] - vy[i]) * dy
        if (rel < 0) {
            val imp = -(1 + E) * rel / 2
            vx[i] -= imp * dx; vy[i] -= imp * dy; vx[j] += imp * dx; vy[j] += imp * dy
        }
    }

    companion object {
        const val BALLS = 32
        const val R = 108.0
        const val PADDLE = 40.0
        const val STEP_HZ = 120.0
        const val DT = 1.0 / STEP_HZ
        const val G = 1100.0
        const val E = 0.55
        const val DRAG = 0.015

        /** The turning speed of the drum: slow enough (omega squared times the radius below gravity) that the paddles lift the balls and they fall back. */
        const val OMEGA = 1.7
        const val V_MAX = 850.0
        const val RUN_IN_S = 0.5
        const val STEER_FROM_S = 2.2
        const val FORCE_EXIT_S = 4.9
        const val GATE_R = 44.0

        /** How hard the drawn ball is pushed to the gate: it keeps colliding with the others, so it has to be strong enough to work its way there. */
        const val STEER_G = 6000.0
        const val FRONT = 0.45

        /** The gate in the wall at the bottom of the drum (100 degrees, y down). */
        val GATE_X = cos(100.0 * PI / 180) * R
        val GATE_Y = sin(100.0 * PI / 180) * R
    }
}
