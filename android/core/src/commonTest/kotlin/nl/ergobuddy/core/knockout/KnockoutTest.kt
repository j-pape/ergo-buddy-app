package nl.ergobuddy.core.knockout

import nl.ergobuddy.core.game.Effort
import kotlin.test.Test
import kotlin.test.assertEquals

class KnockoutTest {
    private fun effort(percent: Double) = Effort(percent, percent * 2, percent, 1, false)

    @Test
    fun alwaysTwoLeftForTheFinalAndAtMostTenMinutes() {
        assertEquals(emptyList(), KnockoutRules.fallsPerMinute(2))
        assertEquals(listOf(1, 1, 1, 1), KnockoutRules.fallsPerMinute(6))
        assertEquals(listOf(2, 2, 1, 1, 1, 1, 1, 1, 1), KnockoutRules.fallsPerMinute(13))
        assertEquals(List(9) { 2 }, KnockoutRules.fallsPerMinute(20))
        for (players in 2..20) {
            assertEquals(players - 2, KnockoutRules.fallsPerMinute(players).sum(), "$players")
            assertEquals(true, KnockoutRules.minutes(players) <= 10)
        }
    }

    private fun play(run: KnockoutRun, percent: (Long) -> Double) {
        var t = 0L
        while (!run.over && t < run.durationMs) {
            t += 500
            run.update(t, effort(percent(t)))
        }
    }

    @Test
    fun aloneTheStrongestOutlastsTheApp() {
        val field = SoloKnockoutField { null }
        val run = KnockoutRun(field, watts = false, solo = true)
        play(run) { 200.0 }
        assertEquals(1, run.view.place)
        assertEquals(9, field.falls.size)
        assertEquals("app0", field.falls.first().id)
        assertEquals(9, run.view.minutes)
        assertEquals(9, run.outcome(true).score)
    }

    @Test
    fun whoDoesNothingFallsFirstAsTenth() {
        val run = KnockoutRun(SoloKnockoutField { null }, watts = false, solo = true)
        var t = 0L
        while (run.view.place == null && t < run.durationMs) {
            t += 500
            run.update(t, effort(0.0))
        }
        assertEquals(10, run.view.place)
        assertEquals(1, run.outcome(true).score)
    }

    @Test
    fun whoIsGoneFallsBeforeTheLowest() {
        val given = ArrayList<Fall>()
        val field = object : KnockoutField {
            override val own = "a"
            override fun racers(elapsedMs: Long, mine: Int) = listOf(Racer("a", mine), Racer("b", 10), Racer("c", 150, gone = true))
            override val falls: List<Fall> get() = given
            override fun propose(fall: Fall) { if (fall.step == given.size) given += fall }
        }
        val run = KnockoutRun(field, watts = false, solo = false)
        play(run) { 100.0 }
        assertEquals(listOf("c", "b"), given.map { it.id })
        assertEquals(1, run.view.place)
    }
}
