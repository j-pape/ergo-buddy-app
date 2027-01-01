package nl.ergobuddy.core.climb

import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.game.Effort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClimbRunTest {
    private fun effort(pct: Double?) = Effort(pct, pct?.let { it * 2 }, pct, 10, false)

    /** Rows [seconds] at [pct] percent of the FTP, with a look every 100 ms like the frame. */
    private fun row(run: ClimbRun, pct: Double, from: Long = 0, seconds: Int = 600): ClimbRun {
        var t = from
        while (t < from + seconds * 1000L) { t += 100; run.update(t, effort(pct)) }
        return run
    }

    @Test fun anEvenEffortReachesTheHeightOfTheTableAfterTenMinutes() {
        for ((pct, metres) in listOf(60.0 to 800.0, 75.0 to 1700.0, 90.0 to 3000.0, 100.0 to 3800.0, 110.0 to 4500.0, 120.0 to 5300.0, 130.0 to 6200.0, 150.0 to 8849.0)) {
            val h = row(ClimbRun(), pct).height
            assertTrue(kotlin.math.abs(h - metres) / metres < 0.05, "$pct %: $h m, expected about $metres")
        }
    }

    @Test fun belowFiftyPercentTheRockStaysAtTheFootAndRollsBack() {
        val run = row(ClimbRun(), 40.0, seconds = 60)
        assertEquals(0.0, run.height)
        assertEquals(0, run.topsReached)
    }

    @Test fun aReachedTopIsASafePointTheRockNeverRollsUnder() {
        val run = row(ClimbRun(), 100.0, seconds = 120)
        val tops = run.topsReached
        assertTrue(tops >= 1)
        val safe = ClimbModel.TOPS[tops - 1].metres.toDouble()
        row(run, 0.0, from = 120_000, seconds = 120)
        assertTrue(run.height >= safe, "${run.height} under $safe")
        assertEquals(tops, run.topsReached)
    }

    @Test fun noDataCountsAsNoEffort() {
        val run = ClimbRun()
        run.update(5_000, Effort(null, null, null, 0, false))
        assertEquals(0.0, run.effort)
        assertEquals(0.0, run.height)
    }

    @Test fun theGameIsOverAfterTenMinutesAndStaysThere() {
        val run = row(ClimbRun(), 100.0)
        assertTrue(run.over)
        val h = run.height
        run.update(700_000, effort(150.0))
        assertEquals(h, run.height, "nothing moves after the end")
        val o = run.outcome(true)
        assertEquals(h.toInt(), o.score)
        assertTrue(o.complete)
    }

    @Test fun theSceneAdvancesTheSameWayAsTheFrameDoes() {
        val a = ClimbRun(); val b = ClimbRun()
        row(a, 90.0, seconds = 100)
        b.update(1, effort(90.0))
        var t = 0L
        while (t < 100_000) { t += 16; b.advanceTo(t) }
        b.advanceTo(100_000)
        assertTrue(kotlin.math.abs(a.height - b.height) < 1.0, "${a.height} against ${b.height}")
    }

    @Test fun theHeightsOfTheElevenTopsAreTheCheckedOnes() {
        assertEquals(listOf(322, 1085, 1345, 1910, 2918, 3715, 4478, 4807, 5895, 6190, 8849), ClimbModel.TOPS.map { it.metres })
        assertEquals(listOf("Vaalserberg", "Snowdon", "Ben Nevis", "Mont Ventoux", "Olympus", "Teide"), ClimbModel.TOPS.take(6).map { it.name })
    }

    @Test fun thePusherPoseHasNoBrokenNumbersAndTheHandsStayOnTheRock() {
        val run = ClimbRun()
        var t = 0L
        while (t < 120_000) {
            t += 16; run.update(t, effort(if ((t / 20_000) % 2 == 0L) 100.0 else 30.0))
            run.updatePose()
            val p = run.pose
            for (i in 0..1) assertFalse(p.ankle[i][1].isNaN() || p.knee[i][0].isNaN() || p.elbow[i][1].isNaN() || p.toe[i][0].isNaN(), "NaN at $t")
            assertFalse(p.head[0].isNaN() || p.hip[0].isNaN() || p.shoulder[1].isNaN())
            assertEquals(-33.0, p.hand[0][0]); assertEquals(-53.0, p.hand[1][1])
        }
    }

    private fun said(run: ClimbRun) = run.spoken(VoiceTemplates.of(Language.DUTCH)).map { it.text }

    @Test fun theCoachSaysPushAtTheStartAndTheTopBeforeTheRollBack() {
        val run = ClimbRun()
        val all = ArrayList<String>()
        var t = 0L
        while (t < 400_000) {
            t += 100
            // 100 % until the first top, then nothing: the rock rolls back after the top
            val pct = if (run.topsReached == 0) 100.0 else 20.0
            run.update(t, effort(pct))
            all += said(run)
        }
        assertEquals("Duwen maar!", all.first())
        val top = all.indexOfFirst { it.startsWith("Je bent op") }
        val back = all.indexOf("De rots rolt terug!")
        assertTrue(top >= 0 && back > top, "the top line first: $all")
        assertEquals("Je bent op de Vaalserberg!", all[top])
    }

    @Test fun theRollBackLineComesAtMostOnceInTwentySecondsAndTheEndLinesOnce() {
        val run = ClimbRun()
        val all = ArrayList<String>()
        var t = 0L
        // calm and not calm in turns of 5 s: the rock rolls back again and again once it is above the foot
        while (t < 600_000) { t += 100; run.update(t, effort(if ((t / 5_000) % 2 == 0L) 110.0 else 10.0)); all += said(run) }
        val times = all.count { it == "De rots rolt terug!" }
        assertTrue(times in 1..30, "$times roll back lines")
        assertEquals(1, all.count { it == "Nog één minuut." })
        assertEquals(1, all.count { it == "Klaar, wat een klim!" })
        assertEquals("Klaar, wat een klim!", all.last())
    }
}
