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

    /** The decisions of a group are shared; each phone has its own rower and its own strokes. */
    private class SharedTeams(override val own: Int, private val shared: MutableList<TugResult>, private val other: Double) : TugTeams {
        override val results: List<TugResult> get() = shared
        override fun efforts(elapsedMs: Long, mine: Double, advantage: Double) = if (own == 0) mine to other else other to mine
        override fun propose(round: Int, result: TugResult) { if (round == shared.size) shared += result }
    }

    @Test fun everyPhoneOfAGroupStartsTheRopeAtTheSameMomentWhateverItsRowersStrokes() {
        val shared = ArrayList<TugResult>()
        // phone A rows at once and hard, phone B has not made a stroke for 20 s: the same rope start
        val a = TugRun(SharedTeams(0, shared, 100.0))
        val b = TugRun(SharedTeams(1, shared, 100.0))
        var t = 0L
        var movedA = -1L
        var movedB = -1L
        while (t < 15_000) {
            t += 100
            a.update(t, Effort(130.0, 260.0, 130.0, 40 + (t / 2500).toInt(), false))
            b.update(t, Effort(null, null, null, 0, false))
            if (movedA < 0 && a.view.advantage != 0.0) movedA = t
            if (movedB < 0 && b.view.advantage != 0.0) movedB = t
            if (t < TugRules.WARM_MS) {
                assertTrue(a.view.advantage == 0.0 && b.view.advantage == 0.0, "the rope moved at $t")
                assertTrue(a.view.warmLeftMs == b.view.warmLeftMs && a.view.warmLeftMs > 0, "the same wait at $t")
            }
        }
        assertTrue(movedA > TugRules.WARM_MS && movedB > TugRules.WARM_MS, "after the wait: $movedA and $movedB")
        // both ropes are mirror images: the same rope, from the two sides
        assertTrue(kotlin.math.abs(a.view.advantage + b.view.advantage) < 1e-9, "${a.view.advantage} and ${b.view.advantage}")
        assertTrue(a.view.warmLeftMs == 0L && b.view.warmLeftMs == 0L)
    }

    @Test fun theCoachSaysTheRecordedTrekWhenTheRopeStartsAndNotBefore() {
        val run = TugRun(SoloTugTeams { TugLevel.NORMAL })
        var t = 0L
        var first: Long? = null
        while (t < 15_000) {
            t += 100
            run.update(t, Effort(100.0, 200.0, 100.0, 30 + (t / 2500).toInt(), false))
            if (run.spoken().any { it.text == "Trek!" } && first == null) first = t
        }
        val at = assertNotNull(first, "no Trek!")
        assertTrue(at >= TugRules.WARM_MS, "Trek! was said at $at, before the rope moved")
    }
}
