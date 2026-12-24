package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.workout.TimedSeries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RampSetupTest {
    @Test fun startIsThreeQuartersOfPeasyRoundedDown() {
        val s = RampSetup.compute(peasyW = 123.0, knownFtpW = null, estimatedFtpW = 150)
        assertEquals(90, s.startW) // 92.25 -> 90
        assertEquals(StepScheme(10, 60), s.scheme) // guess 123 / 0.65 = 189
        assertEquals(123.0 / 0.65, s.guessW, 1e-9)
    }

    @Test fun knownFtpCapsTheStartAtHalfOfIt() {
        // 0.75 x 200 = 150 but 0.5 x 180 = 90
        assertEquals(90, RampSetup.compute(200.0, 180, 150).startW)
        // 0.75 x 100 = 75 < 0.5 x 300 = 150
        assertEquals(70, RampSetup.compute(100.0, 300, 150).startW)
    }

    @Test fun startIsClamped() {
        assertEquals(30, RampSetup.compute(30.0, null, 150).startW)
        assertEquals(200, RampSetup.compute(400.0, null, 150).startW)
        assertEquals(200, RampSetup.compute(null, 900, 150).startW)
        assertEquals(30, RampSetup.compute(null, null, 40).startW)
    }

    @Test fun withoutPeasyHalfTheKnownOrEstimatedFtp() {
        assertEquals(100, RampSetup.compute(null, 200, 150).startW)
        assertEquals(70, RampSetup.compute(null, null, 150).startW) // 75 -> 70
        assertEquals(StepScheme(10, 60), RampSetup.compute(null, null, 150).scheme)
        assertNull(RampSetup.compute(null, null, 150).peasyW)
    }

    @Test fun anUnusableLowPeasyIsIgnored() {
        assertNull(RampSetup.compute(5.0, null, 150).peasyW)
        assertEquals(70, RampSetup.compute(5.0, null, 150).startW)
    }

    @Test fun schemeFollowsTheGuess() {
        assertEquals(StepScheme(5, 60), StepScheme.forGuess(99.9))
        assertEquals(StepScheme(10, 60), StepScheme.forGuess(100.0))
        assertEquals(StepScheme(10, 60), StepScheme.forGuess(239.9))
        assertEquals(StepScheme(10, 30), StepScheme.forGuess(240.0))
        assertEquals(StepScheme(10, 30), RampSetup.compute(150.0, 260, 150).scheme, "known FTP is the guess")
        assertEquals(StepScheme(5, 60), RampSetup.compute(50.0, null, 150).scheme, "50 / 0.65 = 77")
    }

    @Test fun aRetestReusesTheStoredScheme() {
        val prev = StepScheme(5, 90)
        assertEquals(prev, RampSetup.compute(120.0, 220, 150, prev).scheme)
    }

    @Test fun targetsRiseByTheStep() {
        val s = RampSetup.compute(123.0, null, 150)
        assertEquals(listOf(90, 100, 110), (0..2).map { s.targetW(it) })
    }

    @Test fun peasyIsTheMeanOfSixToEightMinutes() {
        val series = TimedSeries()
        for (t in 0..600) series.add(t * 1000L, if (t in 360 until 480) 120.0 else 60.0)
        assertEquals(120.0, RampSetup.peasyOf(series)!!, 1e-9)
    }

    @Test fun peasyNeedsEnoughData() {
        val series = TimedSeries()
        for (t in 360..400) series.add(t * 1000L, 120.0) // 40 s only
        assertNull(RampSetup.peasyOf(series))
        assertNull(RampSetup.peasyOf(TimedSeries()))
    }

    @Test fun schemeFromStoredBlocks() {
        val blocks = listOf(StoredStep(7, "Stap 1 · 90 W", 60, 90), StoredStep(8, "Stap 2 · 100 W", 60, 100), StoredStep(9, "Stap 3 · 110 W", 25, 110))
        assertEquals(StepScheme(10, 60), RampProtocol.schemeFromBlocks(blocks))
        assertNull(RampProtocol.schemeFromBlocks(blocks.take(1)))
        assertNull(RampProtocol.schemeFromBlocks(listOf(StoredStep(0, "Trap 1 · 80 W", 60, 80), StoredStep(1, "Trap 2 · 95 W", 60, 95))), "the old experimental ramp is not a scheme")
    }
}

class RampResultTest {
    private val setup = RampSetup(200, StepScheme(10, 60), 150.0, 250.0)

    private fun series(from: Int, to: Int, power: (Int) -> Double?): TimedSeries {
        val ts = TimedSeries()
        for (t in from..to) power(t)?.let { ts.add(t * 1000L, it) }
        return ts
    }

    @Test fun theRequiredCase() {
        // Ptarget 264.2 (7 steps done, 42 % of the 8th), Pactual 261 -> MMP 261 -> FTP round(0.75 x 261) = 196
        assertEquals(264.2, RampResultCalc.ptarget(setup, 7 * 60_000L + 25_200L), 1e-9)
        val r = RampResultCalc.compute(setup, 0, 445_200, series(0, 446) { 261.0 }, null)
        assertEquals(261.0, r.pactualW!!, 1e-9)
        assertEquals(261.0, r.mmpW!!, 1e-9)
        assertEquals(196, r.ftpW)
        assertEquals(196, RampResultCalc.ftpFromMmp(minOf(264.2, 261.0)))
    }

    @Test fun ptargetAtAndBetweenSteps() {
        val s = RampSetup(90, StepScheme(10, 60), 120.0, 190.0)
        assertEquals(100.0, RampResultCalc.ptarget(s, 120_000), 1e-9) // two steps done (90, 100), nothing of the third
        assertEquals(105.0, RampResultCalc.ptarget(s, 150_000), 1e-9)
        val fast = RampSetup(90, StepScheme(10, 30), 120.0, 250.0)
        assertEquals(105.0, RampResultCalc.ptarget(fast, 75_000), 1e-9)
    }

    @Test fun mmpIsTheLowerOfTheTwo() {
        // the rower sprinted: Pactual far above Ptarget -> Ptarget decides
        val sprint = series(0, 600) { if (it > 540) 400.0 else 150.0 + it * 0.2 }
        val r = RampResultCalc.compute(setup, 0, 600_000, sprint, null)
        assertEquals(r.ptargetW!!, r.mmpW!!, 1e-9)
    }

    @Test fun bestMinuteIsTheBestRollingAverage() {
        val ts = series(0, 400) { if (it in 200 until 260) 300.0 else 100.0 }
        val (best, gap) = RampResultCalc.bestMinute(ts, 0, 400_000)!!
        assertEquals(300.0, best, 1e-9)
        assertEquals(0, gap)
    }

    @Test fun lessThanSixMinutesGivesNoResult() {
        val r = RampResultCalc.compute(setup, 0, 359_000, series(0, 360) { 200.0 }, null)
        assertEquals(RampResultStatus.NO_RESULT, r.status)
        assertEquals(listOf(RampReason.TOO_SHORT), r.reasons)
        assertNull(r.ftpW)
        assertFalse(r.needsConfirmation)
    }

    @Test fun sixToEightMinutesIsLessReliable() {
        val r = RampResultCalc.compute(setup, 0, 420_000, series(0, 421) { 240.0 }, null)
        assertEquals(RampResultStatus.LESS_RELIABLE, r.status)
        assertTrue(RampReason.SHORT in r.reasons)
        assertNotNull(r.ftpW)
    }

    @Test fun exactlySixAndExactlyEightMinutes() {
        assertEquals(RampResultStatus.LESS_RELIABLE, RampResultCalc.compute(setup, 0, 360_000, series(0, 361) { 240.0 }, null).status)
        assertEquals(RampResultStatus.NO_RESULT, RampResultCalc.compute(setup, 0, 359_999, series(0, 361) { 240.0 }, null).status)
        val eight = RampResultCalc.compute(RampSetup(100, StepScheme(10, 60), 100.0, 150.0), 0, 480_000, series(0, 481) { 160.0 }, null)
        assertFalse(RampReason.SHORT in eight.reasons)
    }

    @Test fun overTwentyFiveMinutesIsLessReliable() {
        val s = RampSetup(40, StepScheme(5, 60), 60.0, 90.0)
        val long = RampResultCalc.compute(s, 0, 26 * 60_000L, series(0, 26 * 60 + 1) { 100.0 }, null)
        assertTrue(RampReason.LONG in long.reasons)
        val ok = RampResultCalc.compute(s, 0, 25 * 60_000L, series(0, 25 * 60 + 1) { 100.0 }, null)
        assertFalse(RampReason.LONG in ok.reasons)
    }

    @Test fun pactualMoreThanFivePercentBelowPtargetIsLessReliable() {
        // 10 min ramp: Ptarget 200+90 = 290; the rower averaged 250 in the best minute
        val r = RampResultCalc.compute(setup, 0, 600_000, series(0, 601) { 250.0 }, null)
        assertEquals(RampResultStatus.LESS_RELIABLE, r.status)
        assertTrue(RampReason.PACTUAL_BELOW_TARGET in r.reasons)
        val close = RampResultCalc.compute(setup, 0, 600_000, series(0, 601) { 280.0 }, null)
        assertEquals(RampResultStatus.OK, close.status)
    }

    @Test fun aDataGapOverFiveSecondsInTheBestMinuteGivesNoResult() {
        val gappy = series(0, 600) { if (it in 300..310) null else 250.0 }
        // every window has the gap only if it covers 300..310; the best window avoids it, so the result is fine
        assertEquals(RampResultStatus.LESS_RELIABLE, RampResultCalc.compute(setup, 0, 600_000, gappy, null).status)
        // data only in the stretches around gaps of 8 s: every minute contains a gap
        val everyMinute = series(0, 600) { if (it % 40 in 0..7) null else 250.0 }
        val r = RampResultCalc.compute(setup, 0, 600_000, everyMinute, null)
        assertEquals(RampResultStatus.NO_RESULT, r.status)
        assertEquals(listOf(RampReason.DATA_GAP), r.reasons)
    }

    @Test fun moreThanTwentyPercentFromTheKnownFtpNeedsConfirmation() {
        assertTrue(RampResultCalc.needsConfirmation(150, 200))
        assertFalse(RampResultCalc.needsConfirmation(160, 200)) // exactly 20 %
        assertTrue(RampResultCalc.needsConfirmation(241, 200))
        assertFalse(RampResultCalc.needsConfirmation(240, 200))
        assertFalse(RampResultCalc.needsConfirmation(100, null))
        val r = RampResultCalc.compute(setup, 0, 600_000, series(0, 601) { 280.0 }, 150)
        assertTrue(r.needsConfirmation) // 0.75 x 280 = 210 vs 150
    }
}

class TimedSeriesTest {
    @Test fun weightsByTime() {
        val ts = TimedSeries()
        ts.add(0, 100.0); ts.add(1000, 200.0); ts.add(4000, 300.0)
        // 0-1000: 100, 1000-3000: 200 (held 2 s, max hold 2 s), 3000-4000: gap, 4000-: 300
        val m = ts.meanOver(0, 5000, 2000)
        assertEquals(100.0 * 1000 + 200.0 * 2000 + 300.0 * 1000, m.mean!! * m.coveredMs, 1e-6)
        assertEquals(4000, m.coveredMs)
    }

    @Test fun emptyAndBackwards() {
        assertNull(TimedSeries().meanOver(0, 1000, 1000).mean)
        assertFailsWith<IllegalArgumentException> { TimedSeries().apply { add(5, 1.0); add(4, 1.0) } }
    }

    @Test fun valueAtRespectsTheHold() {
        val ts = TimedSeries()
        ts.add(1000, 50.0)
        assertEquals(50.0, ts.valueAt(2500, 2000))
        assertNull(ts.valueAt(3500, 2000))
        assertNull(ts.valueAt(500, 2000))
    }
}
