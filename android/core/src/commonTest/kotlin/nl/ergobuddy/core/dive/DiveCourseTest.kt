package nl.ergobuddy.core.dive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiveCourseTest {
    private val reef = DiveCourse.of(DiveRoute.REEF)
    private val cave = DiveCourse.of(DiveRoute.CAVE)

    /**
     * Sails the route in the worst case, with nothing but the limits of rise and sink: the set of depths the submarine can be at is followed along the route
     * (cells of 0.1 depth units, a metre of route at a time), cutting away what touches a rock. With 90 % of the fastest rise and sink there must still be a
     * way through. Returns the narrowest the free set got after the open sea (in depth units).
     */
    private fun narrowestWay(course: DiveCourse): Float {
        val cells = 1001
        var reach = BooleanArray(cells)
        val moved = BooleanArray(cells)
        reach[500] = true
        val reachPerMetre = DiveCourse.MAX_RATE * 0.9f / DiveCourse.SPEED
        val dilate = (reachPerMetre / 0.1f).toInt()
        var narrowest = 100f
        var rockIndex = 0
        val rocks = course.rocks
        val length = course.length.toInt()
        for (x in 0..length) {
            moved.fill(false)
            for (c in 0 until cells) if (reach[c]) {
                val a = (c - dilate).coerceAtLeast(0); val b = (c + dilate).coerceAtMost(cells - 1)
                for (k in a..b) moved[k] = true
            }
            for (c in 0 until cells) {
                val depth = c * 0.1f
                moved[c] = moved[c] && depth >= DiveRun.MIN_DEPTH && depth <= DiveRun.MAX_DEPTH
            }
            while (rockIndex < rocks.size && rocks[rockIndex].x1 < x - DiveCourse.SUB_HALF_X - 100f) rockIndex++
            var i = rockIndex
            while (i < rocks.size && rocks[i].x0 < x + DiveCourse.SUB_HALF_X) {
                val r = rocks[i++]
                val w = if (r.x1 - r.x0 <= DiveCourse.SLAB) 0f else (r.x1 - r.x0) * DiveCourse.ROCK_EDGE
                if (r.x0 + w < x + DiveCourse.SUB_HALF_X && r.x1 - w > x - DiveCourse.SUB_HALF_X) {
                    val from = ((r.d0 - DiveCourse.SUB_HALF_D) / 0.1f).toInt().coerceIn(0, cells - 1)
                    val to = ((r.d1 + DiveCourse.SUB_HALF_D) / 0.1f).toInt().coerceIn(0, cells - 1)
                    for (c in from..to) moved[c] = false
                }
            }
            var count = 0
            for (c in 0 until cells) if (moved[c]) count++
            assertTrue(count > 0, "no way through at $x m of the ${course.route}")
            if (x > DiveCourse.OPEN_SEA_S * DiveCourse.SPEED) narrowest = minOf(narrowest, count * 0.1f)
            reach = moved.copyOf()
        }
        return narrowest
    }

    @Test fun theReefCanBeSailedWithinTheLimitsOfRiseAndSink() {
        assertTrue(narrowestWay(reef) >= 14f)
    }

    @Test fun theCaveCanBeSailedWithinTheLimitsOfRiseAndSink() {
        assertTrue(narrowestWay(cave) >= 10f)
    }

    @Test fun theOpenSeaAndTheGapHaveNoRocks() {
        for (c in listOf(reef, cave)) {
            val open = DiveCourse.OPEN_SEA_S * DiveCourse.SPEED
            assertTrue(c.rocks.none { it.x0 < open + 20f }, "rock in the open sea of ${c.route}")
            assertTrue(c.rocks.none { it.x1 > c.gapFrom && it.x0 < c.gapTo }, "rock in the gap of ${c.route}")
            assertTrue(c.prizes.none { it.x > c.gapFrom && it.x < c.gapTo }, "prize in the gap of ${c.route}")
        }
    }

    @Test fun thereAreCoinsAndChestsAndRocksAndNothingIsInARock() {
        for (c in listOf(reef, cave)) {
            assertTrue(c.rocks.size >= 10, "${c.route} has ${c.rocks.size} rocks")
            assertTrue(c.prizes.count { !it.chest } >= 40, "coins of ${c.route}")
            assertTrue(c.prizes.count { it.chest } >= 4, "chests of ${c.route}")
            for (p in c.prizes) assertTrue(c.rocks.none { r -> p.x > r.x0 && p.x < r.x1 && p.depth > r.d0 && p.depth < r.d1 }, "prize in a rock at ${p.x}")
            assertTrue(c.rocks.zipWithNext().all { (a, b) -> a.x0 <= b.x0 }, "rocks sorted")
            assertTrue(c.prizes.zipWithNext().all { (a, b) -> a.x <= b.x }, "prizes sorted")
            assertTrue(c.prizes.all { it.x < c.length && it.depth in 0f..100f })
        }
    }

    @Test fun theSamePlaceAnywhereAndTheRoutesAreFrozen() {
        assertEquals(reef.fingerprint(), DiveCourse.of(DiveRoute.REEF).fingerprint())
        assertTrue(reef.fingerprint() != cave.fingerprint())
        println("fingerprints reef=${reef.fingerprint()} cave=${cave.fingerprint()} rocks=${reef.rocks.size}/${cave.rocks.size} prizes=${reef.prizes.size}/${cave.prizes.size}")
    }

    @Test fun theRoutesAreTheLengthOfTheirDuration() {
        assertEquals(240 * 70f, reef.length)
        assertEquals(360 * 70f, cave.length)
        assertEquals(DiveRoute.CAVE, DiveRoute.of("cave"))
    }
}
