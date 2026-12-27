package nl.ergobuddy.core.race

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The stretch of the course the race screen shows (metres along the course): at most [MAX_WIDTH_M] wide for a race with a pack close together, wider
 * when the boats are further apart, never past the course. The leader is kept clear of the right edge so that the finish comes into view in time.
 *
 * In a race with others the camera follows the own boat: it stays between [OWN_MIN] and [OWN_MAX] of the width (at the start it is where the start
 * line is), and boats more than [NEAR_M] away do not count for the scale; the screen pins those that fall outside to the edge.
 */
object RaceCamera {
    const val WIDTH_M = 230.0
    const val MAX_WIDTH_M = 600.0
    private const val MARGIN_START_M = 45.0
    private const val MARGIN_END_M = 25.0
    const val NEAR_M = 200.0
    const val OWN_MIN = 0.25
    const val OWN_MAX = 0.9
    private const val NEAR_S = 20.0

    /** [lo] and [hi] in course metres. */
    data class Window(val lo: Double, val hi: Double) {
        val width: Double get() = hi - lo
    }

    fun window(positions: List<Double>, totalMetres: Int, own: Double? = null): Window {
        if (own != null) {
            val near = window(positions.filter { abs(it - own) <= NEAR_M } + own, totalMetres)
            val lo = near.lo.coerceAtMost(max(-MARGIN_START_M, own - OWN_MIN * near.width)).coerceAtLeast(own - OWN_MAX * near.width)
            return Window(lo, lo + near.width)
        }
        val total = totalMetres.toDouble()
        if (positions.isEmpty()) return Window(-MARGIN_START_M, min(total + MARGIN_END_M, WIDTH_M - MARGIN_START_M))
        val first = positions.min()
        val last = positions.max()
        // the pack with a margin on both sides; wider than the usual window only when the boats do not fit in it
        val width = max(WIDTH_M, min(MAX_WIDTH_M, (last - first) / 0.8)).coerceAtMost(total + MARGIN_START_M + MARGIN_END_M)
        var lo = (first + last) / 2 - width * 0.55
        lo = lo.coerceIn(-MARGIN_START_M, max(-MARGIN_START_M, total + MARGIN_END_M - width))
        return Window(lo, lo + width)
    }

    /**
     * The broken 2k as a standing in seconds: the window over "seconds behind the fastest", negated, so that the fastest is on the right. The own
     * boat ([own] seconds behind) stays between [OWN_MIN] and [OWN_MAX]; who is more than 20 s further back than that does not count for the scale.
     */
    fun timeWindow(behind: List<Double>, own: Double): Window {
        val furthest = behind.filter { it <= own + NEAR_S }.maxOrNull() ?: own
        val span = ceil(maxOf(furthest * 1.25 + 1, own * 1.45, 10.0) / 5) * 5
        return Window(-span, span * 0.12)
    }

    /** The marks along the bottom: every 25 m up to a window of 260 m, then every 50 or 100 m. */
    fun tickEvery(window: Window): Int = when {
        window.width <= 260 -> 25
        window.width <= 520 -> 50
        else -> 100
    }
}
