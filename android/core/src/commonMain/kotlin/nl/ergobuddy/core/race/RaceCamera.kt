package nl.ergobuddy.core.race

import kotlin.math.max
import kotlin.math.min

/**
 * The stretch of the course the race screen shows (metres along the course): at most [MAX_WIDTH_M] wide for a race with a pack close together, wider
 * when the boats are further apart, never past the course. The leader is kept clear of the right edge so that the finish comes into view in time.
 */
object RaceCamera {
    const val WIDTH_M = 230.0
    const val MAX_WIDTH_M = 600.0
    private const val MARGIN_START_M = 12.0
    private const val MARGIN_END_M = 25.0

    /** [lo] and [hi] in course metres. */
    data class Window(val lo: Double, val hi: Double) {
        val width: Double get() = hi - lo
    }

    fun window(positions: List<Double>, totalMetres: Int): Window {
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

    /** The marks along the bottom: every 25 m up to a window of 260 m, then every 50 or 100 m. */
    fun tickEvery(window: Window): Int = when {
        window.width <= 260 -> 25
        window.width <= 520 -> 50
        else -> 100
    }
}
