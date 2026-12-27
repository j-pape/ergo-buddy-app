package nl.ergobuddy.core.dive

import kotlin.math.abs

/** The two routes of Schatduiken; [id] is what a group knows ("dive:1:reef"). */
enum class DiveRoute(val id: String, val durationS: Int) {
    REEF("reef", 240),
    CAVE("cave", 360),
    ;

    companion object {
        fun of(id: String): DiveRoute? = entries.firstOrNull { it.id == id }
    }
}

/** A rock or a wall: a box in the water. Along the route from [x0] to [x1] (metres of route) and in depth from [d0] to [d1] (0 is the surface, 100 the seabed). */
class DiveRock(val x0: Float, val x1: Float, val d0: Float, val d1: Float)

/** A coin (10 points) or a treasure chest (50 points) at [x] (metres of route) and [depth]. */
class DivePrize(val x: Float, val depth: Float, val chest: Boolean)

/**
 * A fixed route, the same for everybody, so that scores can be compared and a group sails the same one. Rocks are sorted by [DiveRock.x0], prizes by
 * [DivePrize.x]. The first [OPEN_SEA_S] seconds are open water, and in the middle of the route lies a gap of [INTERMISSION_S] seconds without anything
 * (the moment of the standing in a group).
 *
 * A route is drawn from a path of depth that never changes faster than 80 % of what the submarine can do ([MAX_RATE]), with every rock and wall kept at
 * least [CLEARANCE] away from it; a test sails every route in the worst case ([DiveCourseTest]) so that one can never be made that cannot be done.
 * Everything is drawn from a fixed number with integer arithmetic, so a route is the same on every platform; [fingerprint] freezes it in a test.
 */
class DiveCourse(val route: DiveRoute, val rocks: List<DiveRock>, val prizes: List<DivePrize>, private val path: FloatArray) {
    val length: Float get() = route.durationS * SPEED
    val gapFrom: Float get() = length / 2
    val gapTo: Float get() = gapFrom + INTERMISSION_S * SPEED

    /** The depth of the path the route was made around (what a rower who sails the middle of it does). */
    fun pathDepth(x: Float): Float = path[(x / PATH_STEP).toInt().coerceIn(0, path.size - 1)]

    /** A number that changes when the route does. */
    fun fingerprint(): Long {
        var h = 1125899906842597L
        fun mix(v: Float) { h = 31 * h + (v * 100f).toLong() }
        for (r in rocks) { mix(r.x0); mix(r.x1); mix(r.d0); mix(r.d1) }
        for (p in prizes) { mix(p.x); mix(p.depth); mix(if (p.chest) 1f else 0f) }
        return h
    }

    companion object {
        /** Metres of route per second: the submarine sails at a fixed speed (the scene draws a metre as a design unit). */
        const val SPEED = 70f
        const val OPEN_SEA_S = 20
        const val INTERMISSION_S = 10

        /** The room the path keeps from a rock, in depth units. */
        const val CLEARANCE = 13f

        /** The fastest the submarine rises or sinks, in depth units per second (a quarter of the height in 1.5 s). */
        const val MAX_RATE = 16.7f
        const val PATH_STEP = 10f

        /** The half sizes of the submarine, a coin and a chest, as far as they count for touching (the drawings are a little bigger). */
        const val SUB_HALF_X = 26f
        const val SUB_HALF_D = 6f
        const val COIN_HALF_X = 10f
        const val COIN_HALF_D = 3.3f
        const val CHEST_HALF_X = 20f
        const val CHEST_HALF_D = 5f

        /** How much of a rock at each end is only drawing (the drawn rocks are not boxes). */
        const val ROCK_EDGE = 0.12f

        /** The slabs of the cave wall are this wide; they touch each other, so they count whole. */
        const val SLAB = 10f

        fun of(route: DiveRoute): DiveCourse = Maker(route).make()
    }

    private class Maker(private val route: DiveRoute) {
        private var state = when (route) { DiveRoute.REEF -> 0x5EEF1234L; DiveRoute.CAVE -> 0x4CA4E567L }

        private fun next(): Int {
            // a 31 bit linear congruential generator: integer arithmetic only, the same everywhere
            state = (state * 1103515245L + 12345L) and 0x7fffffffL
            return (state shr 8).toInt() and 0xffffff
        }

        private fun below(n: Int): Int = next() % n

        fun make(): DiveCourse {
            val length = route.durationS * SPEED
            val n = (length / PATH_STEP).toInt() + 2
            val cave = route == DiveRoute.CAVE
            val lo = if (cave) 36f else 30f
            val hi = if (cave) 64f else 70f
            val maxSlope = MAX_RATE / SPEED * 0.8f
            val path = FloatArray(n)
            var d = 50f
            var slope = 0f
            for (i in 0 until n) {
                val calm = i * PATH_STEP < OPEN_SEA_S * SPEED
                if (i % 12 == 0) slope = ((below(2001) - 1000) / 1000f) * maxSlope * (if (calm) 0.3f else 1f)
                d += slope * PATH_STEP
                if (d < lo) { d = lo; slope = abs(slope) }
                if (d > hi) { d = hi; slope = -abs(slope) }
                path[i] = d
            }
            fun lowest(x0: Float, x1: Float): Float {
                var m = 100f
                var i = ((x0 - SUB_HALF_X) / PATH_STEP).toInt().coerceIn(0, n - 1)
                val end = ((x1 + SUB_HALF_X) / PATH_STEP).toInt().coerceIn(0, n - 1)
                while (i <= end) { if (path[i] < m) m = path[i]; i++ }
                return m
            }
            fun highest(x0: Float, x1: Float): Float {
                var m = 0f
                var i = ((x0 - SUB_HALF_X) / PATH_STEP).toInt().coerceIn(0, n - 1)
                val end = ((x1 + SUB_HALF_X) / PATH_STEP).toInt().coerceIn(0, n - 1)
                while (i <= end) { if (path[i] > m) m = path[i]; i++ }
                return m
            }
            val open = OPEN_SEA_S * SPEED
            val gapFrom = length / 2
            val gapTo = gapFrom + INTERMISSION_S * SPEED
            val rocks = ArrayList<DiveRock>()
            if (cave) {
                // the walls: slabs of 10 m whose inner edge follows the path with a room that changes smoothly (knots every 120 m) and gets narrower along the
                // route; the scene draws them as one flowing wall
                val knots = (length / 120f).toInt() + 3
                val extraTop = FloatArray(knots) { below(100) / 100f }
                val extraBottom = FloatArray(knots) { below(100) / 100f }
                fun knotAt(a: FloatArray, x: Float): Float {
                    val k = (x / 120f).toInt()
                    val f = x / 120f - k
                    return a[k] * (1 - f) + a[k + 1] * f
                }
                var x = open + 60f
                while (x < length - 60f) {
                    if (x + 10f > gapFrom && x < gapTo) { x += 10f; continue }
                    val widest = 16f - 8f * (x / length)
                    val top = lowest(x, x + 10f) - CLEARANCE - 6f - widest * knotAt(extraTop, x)
                    val bottom = highest(x, x + 10f) + CLEARANCE + 6f + widest * knotAt(extraBottom, x)
                    if (top > 3f) rocks += DiveRock(x, x + 10f, 0f, top)
                    if (bottom < 97f) rocks += DiveRock(x, x + 10f, bottom, 100f)
                    x += 10f
                }
            }
            val prizes = ArrayList<DivePrize>()
            var x = open + 150f
            while (x < length - 100f) {
                val inGap = x + 150f > gapFrom && x < gapTo
                val roll = below(100)
                if (!inGap) {
                    if (roll < 26 && !cave) {
                        val top = below(2) == 0
                        val w = 50f + below(30)
                        if (top) {
                            val h = (lowest(x, x + w) - CLEARANCE - 3f).coerceAtMost(55f)
                            if (h > 14f) rocks += DiveRock(x, x + w, 0f, h)
                        } else {
                            val h = (100f - highest(x, x + w) - CLEARANCE - 3f).coerceAtMost(55f)
                            if (h > 14f) rocks += DiveRock(x, x + w, 100f - h, 100f)
                        }
                    } else if (roll < 80) {
                        val off = (below(31) - 15).toFloat()
                        for (j in 0 until 3) {
                            val px = x + j * 34f
                            prizes += DivePrize(px, (path[(px / PATH_STEP).toInt()] + off).coerceIn(10f, 90f), false)
                        }
                    } else {
                        prizes += DivePrize(x, (path[(x / PATH_STEP).toInt()] + (below(21) - 10)).coerceIn(10f, 90f), true)
                    }
                }
                x += 150f
            }
            // a few coins on the path itself right after the open sea, so that the first strokes already have something to follow
            for (j in 0 until 5) prizes += DivePrize(open + 20f + j * 34f, path[((open + 20f + j * 34f) / PATH_STEP).toInt()], false)
            val sorted = rocks.sortedBy { it.x0 }
            // no prize inside or right at a rock
            val free = prizes.filter { p ->
                sorted.none { r ->
                    p.x + CHEST_HALF_X > r.x0 - 4f && p.x - CHEST_HALF_X < r.x1 + 4f && p.depth + CHEST_HALF_D + 4f > r.d0 && p.depth - CHEST_HALF_D - 4f < r.d1
                }
            }.sortedBy { it.x }
            return DiveCourse(route, sorted, free, path)
        }
    }
}
