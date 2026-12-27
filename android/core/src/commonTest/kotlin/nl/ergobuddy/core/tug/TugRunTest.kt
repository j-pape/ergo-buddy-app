package nl.ergobuddy.core.tug

import nl.ergobuddy.core.game.Effort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TugRunTest {
    private fun effort(percent: Double) = Effort(percent, percent * 2, percent, 1, false)

    private fun play(run: TugRun, percent: Double): Long {
        var t = 0L
        while (!run.over && t < run.durationMs) {
            t += 100
            run.update(t, effort(percent))
        }
        return t
    }

    @Test
    fun aStrongerRowerWinsTwoRoundsAgainstTheApp() {
        val teams = SoloTugTeams { TugLevel.NORMAL }
        val run = TugRun(teams)
        play(run, 120.0)
        assertEquals(2, run.view.ownWins)
        assertEquals(0, run.view.otherWins)
        assertEquals(1.0, run.view.advantage)
        val outcome = run.outcome(true)
        assertEquals(2, outcome.score)
        assertEquals(120, run.averageEffort)
        assertEquals(listOf(0, 0), teams.results.map { it.winner })
    }

    @Test
    fun aWeakerRowerLosesAndTheRoundsFollowEachOtherWithThePause() {
        val teams = SoloTugTeams { TugLevel.HARD }
        val run = TugRun(teams)
        val took = play(run, 80.0)
        assertEquals(2, run.view.otherWins)
        assertTrue(took >= teams.results.sumOf { it.seconds } * 1000L + TugRules.PAUSE_MS - 1_000)
    }

    @Test
    fun whatTheOthersDecidedCountsNotThisRope() {
        val given = ArrayList<TugResult>()
        val teams = object : TugTeams {
            override val own = 1
            override val results: List<TugResult> get() = given
            override fun efforts(elapsedMs: Long, mine: Double, advantage: Double) = 50.0 to mine
            override fun propose(round: Int, result: TugResult) = Unit
        }
        val run = TugRun(teams)
        play(run, 200.0).let { }
        assertEquals(0, run.view.ownWins)
        given += TugResult(0, 30)
        run.update(31_000, effort(200.0))
        assertEquals(1, run.view.otherWins)
        assertEquals(-1.0, run.view.advantage)
    }
}
