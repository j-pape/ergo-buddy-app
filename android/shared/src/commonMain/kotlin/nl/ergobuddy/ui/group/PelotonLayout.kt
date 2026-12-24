package nl.ergobuddy.ui.group

/** Where one dot goes on the line: [x] in the same unit as the width, [lane] 0 (upper) or 1. */
data class DotPlace(val x: Float, val lane: Int)

/** More dots than this and they take turns over two lanes. */
const val ONE_LANE_UP_TO = 6

/**
 * Puts the dots on the line without one covering another. [positions] are 0..1 and rising (as the presenter gives them). With more than
 * [ONE_LANE_UP_TO] they alternate between two lanes; within a lane they are pushed apart to at least [gap] and kept inside [width]. The
 * order from left to right stays the order of the standing, also between the lanes.
 */
fun pelotonLayout(positions: List<Double>, width: Float, dot: Float, gap: Float): List<DotPlace> {
    val lanes = if (positions.size > ONE_LANE_UP_TO) 2 else 1
    val x = FloatArray(positions.size) { (dot / 2 + positions[it] * (width - dot)).toFloat() }
    if (positions.isNotEmpty()) {
        val perLane = (positions.size + lanes - 1) / lanes
        val space = if (perLane > 1) minOf(gap, (width - dot) / (perLane - 1)) else gap
        // forwards: nobody left of somebody behind them (also across the lanes), nor closer than the space to the one before in the own lane
        for (i in 1 until x.size) {
            x[i] = maxOf(x[i], x[i - 1])
            if (i >= lanes) x[i] = maxOf(x[i], x[i - lanes] + space)
        }
        // backwards: nobody past the end of the line
        for (i in x.indices.reversed()) {
            x[i] = minOf(x[i], width - dot / 2, if (i < x.lastIndex) x[i + 1] else width)
            if (i + lanes <= x.lastIndex) x[i] = minOf(x[i], x[i + lanes] - space)
        }
    }
    return positions.indices.map { DotPlace(x[it], it % lanes) }
}
