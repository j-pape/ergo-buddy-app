package nl.ergobuddy.core.bingo

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

class BingoDrumTest {
    @Test fun noBallLeavesTheDrumAndTheDrawnBallLeavesInTime() {
        var late = 0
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
        }
        assertTrue(late <= 8, "$late of 80 draws needed longer than 4.2 s")
    }

    @Test fun theSameSeedGivesTheSameDrum() {
        val a = BingoDrum(7); val b = BingoDrum(7)
        a.advanceTo(3.0); b.advanceTo(3.0)
        for (i in 0 until a.n) assertTrue(a.x[i] == b.x[i] && a.y[i] == b.y[i])
        assertTrue(a.target == b.target)
    }
}
