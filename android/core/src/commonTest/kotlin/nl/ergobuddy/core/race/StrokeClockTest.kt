package nl.ergobuddy.core.race

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrokeClockTest {
    private val rest24 = RowerMotion.restPhase(24.0).toFloat()

    @Test fun aStrokeOfTheCounterRestartsThePhaseAtTheCatchAndItRunsOnAtTheRhythm() {
        val c = StrokeClock()
        c.onSample(0, 0, 24.0)
        c.onSample(2_500, 1, 24.0)
        assertEquals(0f, c.phase(2_500), 0.001f)
        // 24 a minute = 2.5 s a stroke: half a stroke later the phase is a half
        assertEquals(0.5f, c.phase(2_500 + 1_250), 0.01f)
        assertEquals(24f, c.rate(), 0.1f)
        c.onSample(5_000, 2, 24.0)
        assertEquals(0f, c.phase(5_000), 0.001f)
        // the pace is that of the strokes, not that of the rate
        c.onSample(7_000, 3, 24.0)
        c.onSample(9_000, 4, 24.0)
        assertTrue(c.phase(9_000 + 1_000) in 0.4f..0.8f, "faster strokes run faster: ${c.phase(10_000)}")
        assertTrue(c.rate() > 27f)
    }

    @Test fun aLateStrokeGoesOnThroughOneMoreStrokeAndThenSitsStillInThePoseOfTheLogo() {
        val c = StrokeClock()
        c.onSample(0, 0, 24.0)
        c.onSample(2_500, 1, 24.0)
        // a stroke that is a bit late: it keeps rowing
        val late = c.phase(2_500 + 3_000)
        assertEquals(0.2f, late, 0.01f)
        // much too late: it sits still, in the pose of the logo, however long it takes
        assertEquals(rest24, c.phase(2_500 + 3 * 2_500), 0.001f)
        assertEquals(rest24, c.phase(2_500 + 100_000), 0.001f)
        // and a new stroke starts it again at the catch
        c.onSample(120_000, 2, 24.0)
        assertEquals(0f, c.phase(120_000), 0.001f)
    }

    @Test fun withoutACounterItRunsOnTheStrokeRateAndSitsStillWithoutOne() {
        val c = StrokeClock()
        assertEquals(RowerMotion.restPhase(FollowedRhythm.CALM_SPM).toFloat(), c.phase(0), 0.001f)
        c.onSample(1_000, null, 30.0) // 2 s a stroke
        assertEquals(0f, c.phase(1_000), 0.001f)
        assertEquals(0.5f, c.phase(2_000), 0.01f)
        assertEquals(0.25f, c.phase(3_500), 0.01f)
        c.onSample(2_000, null, null)
        assertEquals(RowerMotion.restPhase(FollowedRhythm.CALM_SPM).toFloat(), c.phase(2_100), 0.001f, "no rate: nothing moves")
    }

    @Test fun aCounterMachineBeforeItsFirstStrokeRunsFreelyOnTheRateAndThenFollowsTheStrokes() {
        val c = StrokeClock()
        c.onSample(0, 10, 20.0)
        assertTrue(c.phase(1_000) in 0f..1f)
        c.onSample(3_000, 11, 20.0)
        assertEquals(0f, c.phase(3_000), 0.001f)
    }

    @Test fun theOthersRowCalmlyWhenTheyMoveAndFinishTheirStrokeAndSitStillWhenTheyStandStill() {
        val r = FollowedRhythm()
        var t = 0L
        var m = 0.0
        r.update(t, m)
        repeat(20) { t += 100; r.update(t, m) } // not moving yet: sits in the pose of the logo
        val still = r.phase()
        assertEquals(RowerMotion.restPhase(FollowedRhythm.CALM_SPM).toFloat(), still, 0.001f)
        repeat(60) { t += 100; m += 0.6; r.update(t, m) } // 6 m/s
        val a = r.phase()
        t += 100; m += 0.6; r.update(t, m)
        assertTrue(a != r.phase(), "it moves on")
        assertEquals(FollowedRhythm.CALM_SPM.toFloat(), r.rate(), 0.01f)
        // it stands still: after at most a stroke or two it sits still again, and then nothing changes
        repeat(100) { t += 100; r.update(t, m) }
        val s1 = r.phase()
        repeat(20) { t += 100; r.update(t, m) }
        assertEquals(s1, r.phase(), 0.0001f)
        assertEquals(RowerMotion.restPhase(FollowedRhythm.CALM_SPM).toFloat(), s1 - kotlin.math.floor(s1), 0.001f)
    }
}
