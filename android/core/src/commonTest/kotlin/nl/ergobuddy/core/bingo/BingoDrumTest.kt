package nl.ergobuddy.core.bingo

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

class BingoDrumTest {
    @Test fun noBallLeavesTheDrumAndTheDrawnBallLeavesInTime() {
        var late = 0
        var forced = 0
        for (seed in 1L..80L) {
            val d = BingoDrum(seed)
            var t = 0.0
            while (t < 6.0) {
                t += 1.0 / 60
                d.advanceTo(t)
                for (i in 0 until d.n) {
                    if (i == d.target && d.exitedAtS != null) continue
                    val dist = sqrt(d.x[i] * d.x[i] + d.y[i] * d.y[i])
                    assertTrue(dist <= BingoDrum.R + 0.5, "seed $seed ball $i outside at ${d.time}: $dist")
                }
            }
            val at = d.exitedAtS
            assertTrue(at != null && at >= BingoDrum.STEER_FROM_S && at <= BingoDrum.FORCE_EXIT_S + 0.02, "seed $seed left at $at")
            if (at > 4.2) late++
            if (at >= BingoDrum.FORCE_EXIT_S - 0.02) forced++
        }
        println("drum: $late of 80 draws later than 4.2 s, $forced of 80 left by force")
        assertTrue(forced <= 10, "$forced of 80 draws had to be forced out at ${BingoDrum.FORCE_EXIT_S} s")
    }

    @Test fun theDrawnBallIsNumberedFromTheFirstFrameAndSpreadLikeTheOtherNumberedBalls() {
        var drawnSmall = 0; var drawnBig = 0; var drawnDeep = 0; var drawnNear = 0; var drawnEarly = 0; var drawnLate = 0
        var otherSmall = 0; var otherBig = 0; var otherDeep = 0; var otherNear = 0; var otherEarly = 0; var otherLate = 0
        val seeds = 400
        for (seed in 1L..seeds.toLong()) {
            val d = BingoDrum(seed)
            val t = d.target
            // numbered = in the front group; the winner always is, from the very first frame
            assertTrue(d.z[t] > BingoDrum.FRONT, "seed $seed: the drawn ball lies among the pale back balls (z ${d.z[t]})")
            assertTrue(d.r[t] in 10.0..13.0, "radius ${d.r[t]}")
            if (d.r[t] < 11.0) drawnSmall++ else if (d.r[t] > 12.0) drawnBig++
            val mid = (1.0 + BingoDrum.FRONT) / 2
            if (d.z[t] < mid) drawnDeep++ else drawnNear++
            // the order of drawing among the numbered balls follows the index: early or late in the order
            if (t < d.n / 2) drawnEarly++ else drawnLate++
            for (i in 0 until d.n) {
                if (i == t || d.z[i] <= BingoDrum.FRONT) continue
                if (d.r[i] < 11.0) otherSmall++ else if (d.r[i] > 12.0) otherBig++
                if (d.z[i] < mid) otherDeep++ else otherNear++
                if (i < d.n / 2) otherEarly++ else otherLate++
            }
        }
        // each spread is about the same for the winner as for the other numbered balls (shares within 12 points of each other)
        fun share(a: Int, b: Int) = a.toDouble() / (a + b)
        assertTrue(kotlin.math.abs(share(drawnSmall, drawnBig) - share(otherSmall, otherBig)) < 0.12, "size: $drawnSmall/$drawnBig against $otherSmall/$otherBig")
        assertTrue(kotlin.math.abs(share(drawnDeep, drawnNear) - share(otherDeep, otherNear)) < 0.12, "depth: $drawnDeep/$drawnNear against $otherDeep/$otherNear")
        assertTrue(kotlin.math.abs(share(drawnEarly, drawnLate) - share(otherEarly, otherLate)) < 0.12, "drawing order: $drawnEarly/$drawnLate against $otherEarly/$otherLate")
    }

    @Test fun theSameSeedGivesTheSameDrum() {
        val a = BingoDrum(7); val b = BingoDrum(7)
        a.advanceTo(3.0); b.advanceTo(3.0)
        for (i in 0 until a.n) assertTrue(a.x[i] == b.x[i] && a.y[i] == b.y[i])
        assertTrue(a.target == b.target)
    }
}
