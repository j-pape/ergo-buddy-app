package nl.ergobuddy.core.workout

import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.ramp.RampEndReason
import nl.ergobuddy.core.ramp.RampPhase
import nl.ergobuddy.core.ramp.SimRower
import nl.ergobuddy.core.ramp.newRunner
import nl.ergobuddy.core.session.SessionRecorder
import nl.ergobuddy.core.session.displayAvgSplitSec
import nl.ergobuddy.core.sim.RowingPhysics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Replays the pattern measured on a WaterRower S4 Comms (about one packet per second): when the rower stops, the stroke counter stops at once, the power keeps
 * its last value for about 10 s and then becomes 0, and the stroke rate stays at its last value. Synthetic packets, no recording is committed.
 */
class StandstillAndSplitTest {
    private val interval = Workout("w", listOf(Block("Tempo", BlockKind.INTERVAL, BlockDuration.Time(600), Target.Power(90, 130))))

    /** The packet of second [t]: rowing until [stopAt] (a stroke every 2.5 s), afterwards the held pattern of the machine. */
    private fun packet(t: Int, stopAt: Int, power: Double = 110.0): WorkoutSample {
        val rowing = t <= stopAt
        val counter = (minOf(t, stopAt) * 2) / 5
        val p = if (rowing || t - stopAt <= 10) power else 0.0
        return WorkoutSample(t * 1000L, p, 24.0, 140.0, t * 4.0, counter)
    }

    @Test
    fun heldPowerAndStrokeRateBecomeNoDataAfterSixAndAHalfSecondsWithoutStroke() {
        val e = WorkoutEngine(interval)
        e.start(0)
        var st = e.tick(0)
        for (t in 1..40) st = e.onSample(packet(t, 40))
        assertEquals(110.0, st.live.powerW!!, 1e-9)
        for (t in 41..46) st = e.onSample(packet(t, 40))
        assertNotNull(st.live.powerW, "6 s after the last stroke the value still counts")
        assertEquals(RunStatus.PAUSED, st.status, "auto-pause already happened at 5 s")
        st = e.onSample(packet(47, 40))
        assertNull(st.live.powerW, "more than 6.5 s without a stroke: no power")
        assertNull(st.live.spm, "the held stroke rate is not shown either")
        assertNull(st.live.splitSec)
        assertEquals(TargetStatus.NO_DATA, st.target!!.status)
    }

    @Test
    fun valuesComeBackWhenTheRowerStartsAgain() {
        val e = WorkoutEngine(interval)
        e.start(0)
        var st = e.tick(0)
        for (t in 1..40) st = e.onSample(packet(t, 40))
        for (t in 41..60) st = e.onSample(packet(t, 40))
        assertNull(st.live.powerW)
        // rowing again: the counter moves from t = 61 on
        var counter = 16
        for (t in 61..70) { if (t % 2 == 1) counter++; st = e.onSample(WorkoutSample(t * 1000L, 120.0, 22.0, strokeCount = counter)) }
        assertEquals(120.0, st.live.powerW!!, 1e-9)
        assertEquals(22.0, st.live.spm!!, 1e-9)
    }

    @Test
    fun autoPauseStillWorksOnTheStrokeCounter() {
        val e = WorkoutEngine(interval)
        e.start(0)
        var st = e.tick(0)
        for (t in 1..40) st = e.onSample(packet(t, 40))
        assertEquals(RunStatus.RUNNING, st.status)
        for (t in 41..47) st = e.onSample(packet(t, 40))
        assertEquals(RunStatus.PAUSED, st.status, "paused although power and stroke rate were still being reported")
    }

    @Test
    fun heldValuesStayOutOfTheAverages() {
        // the clock keeps running (no auto-pause) so the held and the zero values would otherwise land in the average
        val e = WorkoutEngine(interval, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val rec = SessionRecorder(interval)
        e.start(0)
        for (t in 1..50) {
            val s = packet(t, 30)
            rec.onSample(s, e.onSample(s))
        }
        val r = rec.build(false, 0L, 50_000L, emptyList())
        assertEquals(110, r.avgPowerW, "30 s rowing plus the 6 s that still count; the held and zero values are left out")
        assertEquals(Pace.splitSec(110.0), r.avgSplitSec)
        assertEquals(24, r.avgSpm)
    }

    @Test
    fun theRampTestStillEndsOnEightSecondsWithoutAStroke() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        repeat(120) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        assertEquals(RampPhase.RAMP, runner.phase)
        val held = runner.info.stepTargetW!! + 2.0
        var shownAfterSix: Double? = 1.0
        for (i in 1..12) {
            if (runner.phase != RampPhase.RAMP) break
            sim.sec++
            val st = runner.onSample(WorkoutSample(sim.sec * 1000L, if (i <= 10) held else 0.0, 24.0, 140.0, sim.sec * 4.0, sim.strokes))
            if (i == 7) shownAfterSix = st.live.powerW
        }
        assertEquals(RampPhase.COOLDOWN, runner.phase)
        assertEquals(RampEndReason.NO_STROKE, runner.info.endReason)
        assertNull(shownAfterSix, "the held power is not shown after 6.5 s without a stroke")
    }

    @Test
    fun aSlowRowerAtSixteenSpmNeverFlickersToADash() {
        // 16 spm = a stroke every 3.75 s, packets every 1.3 s: the counter stands still for up to 3.9 s between two packets that show a change
        val e = WorkoutEngine(interval, EngineConfig(waitForFirstStroke = false))
        e.start(0)
        var k = 0
        var st = e.tick(0)
        var dashes = 0
        var paused = 0
        while (k * 1300L <= 120_000L) {
            val time = k * 1300L
            st = e.onSample(WorkoutSample(time, 105.0, 16.0, 140.0, strokeCount = (time / 3750L).toInt()))
            if (k > 5) { if (st.live.powerW == null || st.live.spm == null) dashes++; if (st.status == RunStatus.PAUSED) paused++ }
            k++
        }
        assertEquals(0, dashes, "values flickered to a dash")
        assertEquals(0, paused, "auto-pause fired")
    }

    // ---- split from watts

    @Test
    fun theLiveSplitIsTheSplitOfTheSmoothedPowerNotTheMeanOfSplits() {
        val e = WorkoutEngine(interval)
        e.start(0)
        var st = e.tick(0)
        // alternate 100 W and 300 W: the mean power is 200 W; the mean of the two splits would be a different, slower number
        for (t in 1..20) st = e.onSample(WorkoutSample(t * 1000L, if (t % 2 == 0) 300.0 else 100.0, 24.0, strokeCount = t))
        val p = st.live.powerW!!
        assertEquals(RowingPhysics.splitFromPower(p)!!, st.live.splitSec!!, 1e-9)
        val meanOfSplits = (RowingPhysics.splitFromPower(100.0)!! + RowingPhysics.splitFromPower(300.0)!!) / 2
        assertTrue(meanOfSplits - st.live.splitSec!! > 2.0, "not the mean of per-sample splits")
    }

    @Test
    fun noPowerMeansNoSplit() {
        val e = WorkoutEngine(interval)
        e.start(0)
        var st = e.tick(0)
        for (t in 1..10) st = e.onSample(WorkoutSample(t * 1000L, null, 24.0, strokeCount = t))
        assertNull(st.live.splitSec)
    }

    @Test
    fun theMachinesOwnSplitIsNeverUsed() {
        val s = nl.ergobuddy.core.erg.ErgSample(phoneNanos = 5_000_000_000L, paceSec500 = 131.0, powerW = 110, strokeRateSpm = 24.0, strokeCount = 3).toWorkoutSample()
        val e = WorkoutEngine(interval, EngineConfig(waitForFirstStroke = false))
        e.start(0)
        val st = e.onSample(s)
        assertEquals(RowingPhysics.splitFromPower(110.0)!!, st.live.splitSec!!, 1e-9) // ~2:25, not the machine's 2:11
    }

    @Test
    fun aSplitTargetIsJudgedOnThePower() {
        val w = Workout("s", listOf(Block("Tempo", BlockKind.INTERVAL, BlockDuration.Time(600), Target.Split(110, 114))))
        val e = WorkoutEngine(w, EngineConfig(waitForFirstStroke = false))
        e.start(0)
        var st = e.tick(0)
        for (t in 1..10) st = e.onSample(WorkoutSample(t * 1000L, 250.0, 22.0, strokeCount = t)) // ~1:52
        assertEquals(TargetStatus.IN_RANGE, st.target!!.status)
        for (t in 11..25) st = e.onSample(WorkoutSample(t * 1000L, 150.0, 20.0, strokeCount = t)) // ~2:12: too easy
        assertEquals(TargetStatus.TOO_LOW, st.target!!.status)
    }

    @Test
    fun anOldSessionShowsTheSplitOfItsAveragePower() {
        val e = WorkoutEngine(interval, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val rec = SessionRecorder(interval)
        e.start(0)
        for (t in 1..20) { val s = packet(t, 20); rec.onSample(s, e.onSample(s)) }
        val old = rec.build(true, 0L, 20_000L, emptyList()).copy(avgSplitSec = 131) // stored from the machine's own split before this rule
        assertEquals(Pace.splitSec(110.0), old.displayAvgSplitSec)
        assertNull(old.copy(avgPowerW = null).displayAvgSplitSec, "no power, no split; the stored value is no fallback")
    }

    @Test
    fun libraryZoneSplitsMatchTheFormulaThatTheLiveValueUses() {
        // the split bounds of a zone come from Pace.splitSec(watts); the live value comes from the same conversion
        for (w in listOf(100.0, 150.0, 200.0, 250.0)) {
            assertEquals(Pace.splitSec(w)!!, kotlin.math.round(Pace.splitFromWatts(w)!!).toInt())
        }
    }
}
