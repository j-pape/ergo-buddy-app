package nl.ergobuddy.core.game

import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EffortTest {
    private fun sample(t: Long, count: Int?, power: Double? = 200.0) = WorkoutSample(t, power, 24.0, null, null, count)
    private val ftp200 = FtpBasis(200, estimated = false)

    @Test fun aStrokeIsItsPowerAsAShareOfTheFtp() {
        val m = EffortMeter(ftp200)
        m.onSample(sample(0, 0))
        val s = m.onSample(sample(1000, 1, 250.0)).single()
        assertEquals(250, s.watts)
        assertEquals(125.0, s.percent, 1e-9)
        assertEquals(125.0, m.effort(1000).percent!!, 1e-9)
    }

    @Test fun theEffortIsSmoothedOverTheStrokesWithTheWeightOfTheNewOne() {
        val m = EffortMeter(ftp200, newWeight = 0.4)
        m.onSample(sample(0, 0))
        m.onSample(sample(1000, 1, 200.0))
        m.onSample(sample(3000, 2, 300.0))
        // 0.6 * 100 + 0.4 * 150
        assertEquals(120.0, m.effort(3000).percent!!, 1e-9)
        assertEquals(150.0, m.effort(3000).lastStrokePercent!!, 1e-9)
        assertEquals(240.0, m.effort(3000).watts!!, 1e-9)
    }

    @Test fun withoutStrokesThereIsNoData() {
        val m = EffortMeter(ftp200)
        assertNull(m.effort(0).percent)
        assertEquals(0.0, m.effort(0).percentOrZero)
        m.onSample(sample(0, 0))
        m.onSample(sample(1000, 1))
        assertTrue(m.effort(2000).hasData)
        // no stroke for longer than 6.5 s: the old value is not kept
        assertFalse(m.effort(1000 + 6_501).hasData)
        assertTrue(m.effort(1000 + 6_500).hasData)
    }

    @Test fun powerWithoutAStrokeCounterAndAStrokeWithoutPowerGiveNothing() {
        val m = EffortMeter(ftp200)
        m.onSample(sample(0, null)); m.onSample(sample(1000, null))
        assertNull(m.effort(1000).percent)
        val n = EffortMeter(ftp200)
        n.onSample(sample(0, 0)); n.onSample(sample(1000, 1, null))
        assertNull(n.effort(1000).percent)
    }

    @Test fun aGapOverSeveralStrokesUsesTheMeanOfThePowerAndAGlitchIsCapped() {
        val m = EffortMeter(ftp200)
        m.onSample(sample(0, 0, 100.0))
        val gap = m.onSample(sample(2000, 2, 200.0))
        assertEquals(listOf(150, 150), gap.map { it.watts })
        assertEquals(3, m.onSample(sample(3000, 50, 200.0)).size)
    }

    @Test fun aCounterThatGoesBackStartsOverWithoutACredit() {
        val m = EffortMeter(ftp200)
        m.onSample(sample(0, 10)); m.onSample(sample(1000, 11))
        assertTrue(m.onSample(sample(2000, 0)).isEmpty())
        assertEquals(1, m.onSample(sample(3000, 1)).size)
    }

    @Test fun theSameStrokeCounterGivesTheSameEffortOnEveryMachine() {
        // a PM5 sends its power with the stroke, an FTMS rower and a WaterRower in the packets: for the meter all of them are a counter and a power
        for (power in listOf(120.0, 180.0, 260.0)) {
            val m = EffortMeter(ftp200)
            m.onSample(sample(0, 0))
            m.onSample(sample(1500, 1, power))
            assertEquals(power / 2, m.effort(1500).percent!!, 1e-9)
        }
    }

    @Test fun theFtpOfTheRowerIsTheOwnOneElseTheWorkoutsElseTheProfileGuess() {
        val own = UserProfile(name = "A", birthYear = 1990, weightKg = 70.0, heightCm = 175, ftpW = 210)
        assertEquals(FtpBasis(210, false), FtpBasis.of(own))
        val none = own.copy(ftpW = null, sex = Sex.VROUW)
        val guess = FtpBasis.of(none)
        assertTrue(guess.estimated)
        assertEquals(115, guess.watts)
        // a long steady workout beats the guess: 45 minutes at 160 W is an FTP of 160 W; 25 minutes at 200 W is 190 W
        val long = record(1000, 45 * 60, 160)
        val shorter = record(2000, 25 * 60, 200)
        assertEquals(FtpBasis(190, true), FtpBasis.of(none, listOf(long, shorter)))
    }

    @Test fun onlyRealCompleteWorkoutsOfTwentyMinutesCountForTheEstimate() {
        assertNull(FtpFromWorkouts.estimate(emptyList()))
        assertNull(FtpFromWorkouts.estimate(listOf(record(1, 10 * 60, 300))))
        assertNull(FtpFromWorkouts.estimate(listOf(record(1, 30 * 60, 300).copy(completed = false))))
        assertNull(FtpFromWorkouts.estimate(listOf(record(1, 30 * 60, 300).copy(source = RecordingSource(demo = true)))))
        assertNull(FtpFromWorkouts.estimate(listOf(record(1, 30 * 60, 300).copy(game = GameJson.toRecord(GameSpec("climb", "Bergop", 600), GameOutcome(1, true, 1))))))
        assertNotNull(FtpFromWorkouts.estimate(listOf(record(1, 30 * 60, 300))))
    }

    private fun record(start: Long, durationSec: Int, avg: Int) = SessionRecord(
        "rustig", "Rustig", start, durationSec, null, avg, null, null, null, null, null, false, true, null, emptyList<BlockRecord>(), emptyList(),
    )
}
