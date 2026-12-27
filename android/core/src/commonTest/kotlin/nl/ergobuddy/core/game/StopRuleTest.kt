package nl.ergobuddy.core.game

import nl.ergobuddy.core.climb.ClimbRun
import nl.ergobuddy.core.tug.SoloTugTeams
import nl.ergobuddy.core.tug.TugLevel
import nl.ergobuddy.core.tug.TugRun
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What stopping does, the same in every game that steers by effort. */
class StopRuleTest {
    /** A rower with a stroke every [period] ms at [pct] percent until [stopAt]; the strokes then stop. */
    private fun effortAt(t: Long, pct: Double, stopAt: Long, period: Long = 2_500): Effort {
        val last = minOf(t, stopAt)
        val strokes = (last / period).toInt()
        val ago = last % period + (t - last)
        return Effort(pct, pct * 2, pct, strokes, false, ago)
    }

    @Test fun theEffortHoldsForOneAndAHalfStrokesFadesInTwoAndAHalfSecondsAndComesBackAtOnce() {
        val rule = StopRule()
        val stopAt = 20_000L
        var fullUntil = -1L
        var zeroAt = -1L
        var t = 0L
        while (t < 40_000) {
            t += 100
            val e = effortAt(t, 90.0, stopAt)
            rule.follow(t, e)
            if (t > stopAt && rule.remaining(t) >= 1.0) fullUntil = t
            if (t > stopAt && zeroAt < 0 && rule.remaining(t) <= 0.0) zeroAt = t
        }
        val allowed = rule.allowedMs
        assertTrue(allowed in 3_500.0..4_000.0, "allowed $allowed")
        assertTrue(fullUntil - stopAt <= allowed + 300, "full until ${fullUntil - stopAt}")
        assertTrue(zeroAt - stopAt in 5_800L..6_600L, "zero after ${zeroAt - stopAt}")
        // a stroke: back at once
        val back = Effort(90.0, 180.0, 90.0, 40, false, 0)
        rule.follow(41_000, back)
        assertEquals(1.0, rule.remaining(41_000))
        assertEquals(90.0, rule.percent(41_000, back), 1e-9)
    }

    @Test fun anUnknownPowerIsNotStoppingAndTheLastEffortIsKept() {
        val rule = StopRule()
        rule.follow(5_000, Effort(80.0, 160.0, 80.0, 3, false, 100))
        // the meter says "no data" for a moment while strokes keep coming: the last effort stays
        val e = Effort(null, null, null, 4, false, 0)
        rule.follow(7_500, e)
        assertEquals(80.0, rule.percent(7_500, e), 1e-9)
    }

    @Test fun bergopRollsBackAfterTheQuietAndTheRockStaysAtTheSafePoint() {
        val run = ClimbRun()
        var t = 0L
        val stopAt = 180_000L
        var topHeight = 0.0
        var onTheTop = -1L
        while (t < 260_000) {
            t += 100
            run.update(t, effortAt(t, 100.0, stopAt))
            if (t == stopAt) topHeight = nl.ergobuddy.core.climb.ClimbModel.TOPS[run.topsReached - 1].metres.toDouble()
            if (t > stopAt && onTheTop < 0 && run.height <= topHeight + 1.0) onTheTop = t
        }
        println("bergop: back on the last top ${(onTheTop - stopAt) / 1000.0} s after the last stroke")
        assertTrue(onTheTop > 0 && onTheTop - stopAt in 3_500L..60_000L, "${onTheTop - stopAt}")
        assertTrue(run.height >= topHeight - 1.0, "the rock never goes under the safe point")
    }

    @Test fun aTeamThatStopsLosesTheRoundAfterTheQuietAndTheFadeAtALimitedSpeed() {
        // alone against Normaal at level 100: the rope stands still for 8 s; the rower stops after 12 s
        val run = TugRun(SoloTugTeams { TugLevel.NORMAL })
        var t = 0L
        val stopAt = 12_000L
        var lostAt = -1L
        while (t < 90_000 && lostAt < 0) {
            t += 100
            run.update(t, effortAt(t, 100.0, stopAt))
            if (!run.view.state.pulling && run.view.advantage < 0) lostAt = t
        }
        println("tug: stopped at 12 s, round lost ${(lostAt - stopAt) / 1000.0} s after the last stroke")
        assertTrue(lostAt > 0, "never lost")
        assertTrue(lostAt - stopAt >= 8_000, "lost after ${lostAt - stopAt}")
    }
}
