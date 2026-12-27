package nl.ergobuddy.core.tug

import nl.ergobuddy.core.game.Effort
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A round is not decided in its first seconds: the effort of a rower has to build up, and the rope stands still until three strokes are in. */
class TugWarmupTest {
    /** Seconds until the first round is decided for a rower at [pct] percent who starts the round with a smoothed effort of [rest]; null when it is still open after [limit] seconds. */
    private fun decidedAfter(pct: Double, level: TugLevel, rest: Double, limit: Int = 90): Int? {
        val run = TugRun(SoloTugTeams { level })
        var smooth = rest
        var strokes = 20
        var nextStroke = 1_250L
        var t = 0L
        while (t < limit * 1000L) {
            t += 100
            if (t >= nextStroke) { smooth = 0.6 * smooth + 0.4 * pct; strokes++; nextStroke += 2_500 }
            run.update(t, Effort(smooth, smooth * 2, pct, strokes, false))
            if (!run.view.state.pulling) return (t / 1000).toInt()
        }
        return null
    }

    @Test fun noRoundIsDecidedInTheFirstTenSecondsForARowerBetween95And105Percent() {
        for (level in TugLevel.entries) for (pct in listOf(95.0, 100.0, 105.0)) for (rest in listOf(30.0, 60.0)) {
            val d = decidedAfter(pct, level, rest)
            assertTrue(d == null || d >= 12, "$level at $pct from $rest was decided after $d s")
        }
    }

    @Test fun anEvenRowerAgainstNormalIsNotDecidedQuickly() {
        val d = decidedAfter(100.0, TugLevel.NORMAL, 60.0, limit = 50)
        assertNull(d, "100 percent against normal is an open fight")
    }

    @Test fun theSimulatedRowerGivesAFairFightOnEveryLevel() {
        for (level in TugLevel.entries) {
            val run = TugRun(SoloTugTeams { level })
            val pct = run.demoEffortPercent(0)
            val d = decidedAfter(pct, level, 60.0)
            // it may win, or be open for the first minute: it is never beaten in the first twenty seconds
            assertTrue(d == null || d >= 20, "the demo rower on $level was decided after $d s")
        }
        assertNotNull(decidedAfter(105.0, TugLevel.EASY, 60.0))
    }
}
