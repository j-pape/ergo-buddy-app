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

    @Test fun theDrawnBallIsLikeEveryOtherBallInsideTheDrum() {
        // size and depth come from the same random numbers as for the others: it cannot be picked out by its size or by being in front
        var smaller = 0; var bigger = 0; var front = 0
        for (seed in 1L..200L) {
            val d = BingoDrum(seed)
            val t = d.target
            assertTrue(d.r[t] in 10.0..13.0, "radius ${d.r[t]}")
            if (d.r[t] < 11.0) smaller++ else if (d.r[t] > 12.0) bigger++
            if (d.z[t] > BingoDrum.FRONT) front++
        }
        assertTrue(smaller > 30 && bigger > 30, "sizes are spread: $smaller $bigger")
        assertTrue(front in 60..140, "in front in about half of the draws, not always: $front of 200")
    }

    @Test fun theSameSeedGivesTheSameDrum() {
        val a = BingoDrum(7); val b = BingoDrum(7)
        a.advanceTo(3.0); b.advanceTo(3.0)
        for (i in 0 until a.n) assertTrue(a.x[i] == b.x[i] && a.y[i] == b.y[i])
        assertTrue(a.target == b.target)
    }
}
