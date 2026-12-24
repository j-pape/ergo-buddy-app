package nl.ergobuddy.core.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkoutEngineTest {
    private fun time(vararg blocks: Block) = Workout("t", blocks.toList())
    private fun block(sec: Int, target: Target? = null, spm: IntRange? = null, kind: BlockKind = BlockKind.INTERVAL) =
        Block("b$sec", kind, BlockDuration.Time(sec), target, spm)

    /** Drives an engine with one sample per second; a stroke every 2 s unless [rowing] is false. */
    private class Driver(val engine: WorkoutEngine) {
        var t = 0L
        var strokes = 0
        var last: WorkoutState = engine.start(0)

        fun second(power: Double? = 200.0, split: Double? = null, spm: Double? = 24.0, hr: Double? = null, rowing: Boolean = true): WorkoutState {
            t += 1000
            if (rowing && (t / 1000) % 2 == 0L) strokes++
            // the split is derived from power, so a requested split is fed as the power that gives it
            val w = if (split != null) nl.ergobuddy.core.sim.RowingPhysics.powerFromSplit(split) else power
            last = engine.onSample(WorkoutSample(t, w, spm, hr, strokeCount = strokes))
            return last
        }

        fun seconds(n: Int, power: Double? = 200.0, split: Double? = null, spm: Double? = 24.0, hr: Double? = null, rowing: Boolean = true): WorkoutState {
            repeat(n) { second(power, split, spm, hr, rowing) }
            return last
        }
    }

    @Test
    fun clockWaitsForFirstStroke() {
        val e = WorkoutEngine(time(block(60)))
        val d = Driver(e)
        d.second(rowing = false)
        assertEquals(RunStatus.WAITING, d.last.status)
        assertEquals(0, d.last.totalElapsedMs)
        d.second(rowing = true) // counter 0 -> 1 at t=2 s? first sample has counter 0, second has 1
        assertEquals(RunStatus.RUNNING, d.last.status)
    }

    @Test
    fun elapsedAndRemainingTimes() {
        val d = Driver(WorkoutEngine(time(block(60), block(30))))
        val s = d.seconds(20)
        assertEquals(RunStatus.RUNNING, s.status)
        assertEquals(0, s.blockIndex)
        // the clock starts at the first stroke (t=2 s)
        assertEquals(18_000, s.totalElapsedMs)
        assertEquals(18_000, s.blockElapsedMs)
        assertEquals(42_000, s.blockRemainingMs)
        assertEquals(90_000, s.totalDurationMs)
        assertEquals(72_000, s.totalRemainingMs)
        assertEquals(42, s.blockRemainingSecCeil)
    }

    @Test
    fun blockTransitionsAtExactBoundary() {
        val d = Driver(WorkoutEngine(time(block(10), block(10))))
        d.seconds(11) // clock starts at t=2 s, so elapsed 9 s at t=11
        assertEquals(0, d.last.blockIndex)
        assertEquals(1000, d.last.blockRemainingMs)
        val s = d.second() // elapsed 10 s exactly
        assertEquals(1, s.blockIndex)
        assertEquals(0, s.blockElapsedMs)
        assertEquals(10_000, s.blockRemainingMs)
        assertNull(s.nextBlock)
    }

    @Test
    fun transitionIsExactEvenWithASparseTick() {
        val e = WorkoutEngine(time(block(10), block(10)), EngineConfig(autoPauseMs = 1_000_000))
        val d = Driver(e)
        d.seconds(3) // running since t=2 s, elapsed 1 s
        // one sample far later: the boundary at elapsed 10 s is crossed in between and the block follows the total time
        val s = e.onSample(WorkoutSample(d.t + 12_000, powerW = 200.0, strokeCount = d.strokes))
        assertEquals(1, s.blockIndex)
        assertEquals(13_000, s.totalElapsedMs)
        assertEquals(3_000, s.blockElapsedMs)
    }

    @Test
    fun workoutFinishesAtTotalDuration() {
        val d = Driver(WorkoutEngine(time(block(5), block(5))))
        val s = d.seconds(30)
        assertEquals(RunStatus.FINISHED, s.status)
        assertTrue(s.isFinished)
        assertEquals(10_000, s.totalElapsedMs)
        assertEquals(0, s.totalRemainingMs)
        assertEquals(0, s.blockRemainingMs)
        assertEquals(1, s.blockIndex)
        // finished stays finished
        assertEquals(RunStatus.FINISHED, d.second().status)
        assertEquals(10_000, d.last.totalElapsedMs)
    }

    @Test
    fun powerStatusInRangeTooLowTooHigh() {
        val d = Driver(WorkoutEngine(time(block(600, Target.Power(210, 230)))))
        var s = d.seconds(10, power = 220.0)
        assertEquals(TargetStatus.IN_RANGE, s.target!!.status)
        assertEquals(0.0, s.target!!.deviation, 0.0)

        s = d.seconds(10, power = 246.0)
        assertEquals(TargetStatus.TOO_HIGH, s.target!!.status)
        assertEquals(16.0, s.target!!.deviation, 1e-9)
        assertEquals(16.0, s.target!!.rawDeviation, 1e-9)

        s = d.seconds(10, power = 190.0)
        assertEquals(TargetStatus.TOO_LOW, s.target!!.status)
        assertEquals(-20.0, s.target!!.deviation, 1e-9)
    }

    @Test
    fun heartRateStatusAndDeviation() {
        val d = Driver(WorkoutEngine(time(block(600, Target.HeartRate(140, 150)))))
        val s = d.seconds(10, hr = 134.0)
        assertEquals(TargetStatus.TOO_LOW, s.target!!.status)
        assertEquals(-6.0, s.target!!.deviation, 1e-9)
        assertEquals(3, s.hrZone)
    }

    @Test
    fun splitIsOrientedByEffort() {
        val d = Driver(WorkoutEngine(time(block(600, Target.Split(110, 114)))))
        // slower than the range (117 s): too easy = TOO_LOW, effort deviation negative, raw deviation +3 s
        var s = d.seconds(10, split = 117.0)
        assertEquals(TargetStatus.TOO_LOW, s.target!!.status)
        assertEquals(-3.0, s.target!!.deviation, 1e-9)
        assertEquals(3.0, s.target!!.rawDeviation, 1e-9)
        // faster than the range (107 s): too hard = TOO_HIGH
        s = d.seconds(10, split = 107.0)
        assertEquals(TargetStatus.TOO_HIGH, s.target!!.status)
        assertEquals(3.0, s.target!!.deviation, 1e-9)
        assertEquals(-3.0, s.target!!.rawDeviation, 1e-9)
        s = d.seconds(10, split = 112.0)
        assertEquals(TargetStatus.IN_RANGE, s.target!!.status)
    }

    @Test
    fun noDataWhenMetricMissing() {
        val d = Driver(WorkoutEngine(time(block(600, Target.HeartRate(140, 150)))))
        val s = d.seconds(10, hr = null)
        assertEquals(TargetStatus.NO_DATA, s.target!!.status)
        assertNull(s.target!!.value)
        assertNull(s.hrZone)
    }

    @Test
    fun blockWithoutTargetHasNoTargetState() {
        val d = Driver(WorkoutEngine(time(block(60, kind = BlockKind.REST))))
        val s = d.seconds(5)
        assertNull(s.target)
        assertNull(s.spm)
    }

    @Test
    fun spmStatusAgainstRange() {
        val d = Driver(WorkoutEngine(time(block(600, Target.Power(100, 300), spm = 24..26))))
        var s = d.seconds(10, spm = 25.0)
        assertEquals(TargetStatus.IN_RANGE, s.spm!!.status)
        s = d.seconds(10, spm = 28.0)
        assertEquals(TargetStatus.TOO_HIGH, s.spm!!.status)
        assertEquals(2.0, s.spm!!.deviation, 1e-9)
        s = d.seconds(10, spm = 20.0)
        assertEquals(TargetStatus.TOO_LOW, s.spm!!.status)
        assertEquals(-4.0, s.spm!!.deviation, 1e-9)
    }

    @Test
    fun smoothingAveragesAShortWindow() {
        val d = Driver(WorkoutEngine(time(block(600, Target.Power(200, 220)))))
        d.seconds(10, power = 210.0)
        // one spike does not flip the status: window mean of 4 values (210, 210, 210, 300) = 232.5 would, so check the exact smoothing instead
        val s = d.second(power = 240.0)
        // window (4 s): samples at t-3..t exclusive of t-4 -> 210, 210, 210, 240 -> 217.5
        assertEquals(217.5, s.live.powerW!!, 1e-9)
        assertEquals(TargetStatus.IN_RANGE, s.target!!.status)
    }

    @Test
    fun hysteresisKeepsStatusNearTheEdge() {
        val d = Driver(WorkoutEngine(time(block(600, Target.Power(210, 230)))))
        d.seconds(10, power = 225.0)
        // just above the upper bound, within the 3 W hysteresis: stay IN_RANGE
        var s = d.seconds(10, power = 232.0)
        assertEquals(TargetStatus.IN_RANGE, s.target!!.status)
        // clearly above: leaves the range
        s = d.seconds(10, power = 236.0)
        assertEquals(TargetStatus.TOO_HIGH, s.target!!.status)
        // dropping back to just above the bound: still TOO_HIGH until inside the range
        s = d.seconds(10, power = 231.0)
        assertEquals(TargetStatus.TOO_HIGH, s.target!!.status)
        s = d.seconds(10, power = 229.0)
        assertEquals(TargetStatus.IN_RANGE, s.target!!.status)
    }

    @Test
    fun valueHoveringAtTheEdgeDoesNotFlicker() {
        val d = Driver(WorkoutEngine(time(block(600, Target.Power(210, 230)))))
        d.seconds(10, power = 228.0)
        val seen = HashSet<TargetStatus>()
        repeat(20) { i -> seen.add(d.second(power = if (i % 2 == 0) 231.0 else 229.0).target!!.status) }
        assertEquals(setOf(TargetStatus.IN_RANGE), seen)
    }

    @Test
    fun autoPauseAfterFiveSecondsWithoutStrokes() {
        val d = Driver(WorkoutEngine(time(block(600))))
        d.seconds(10) // running, elapsed 8 s
        assertEquals(8_000, d.last.totalElapsedMs)
        // stop rowing: strokes stop; last stroke at t=10 s
        d.seconds(4, rowing = false)
        assertEquals(RunStatus.RUNNING, d.last.status)
        d.second(rowing = false) // t=15 s: exactly 5 s after the last stroke
        assertEquals(RunStatus.RUNNING, d.last.status)
        d.second(rowing = false) // t=16 s
        assertEquals(RunStatus.PAUSED, d.last.status)
        // the clock stopped at the moment of pausing: last stroke 10 s + 5 s = 15 s, started at 2 s -> 13 s
        assertEquals(13_000, d.last.totalElapsedMs)
        d.seconds(10, rowing = false)
        assertEquals(13_000, d.last.totalElapsedMs)
        assertEquals(RunStatus.PAUSED, d.last.status)
    }

    @Test
    fun resumesOnNextStroke() {
        val d = Driver(WorkoutEngine(time(block(600))))
        d.seconds(10)
        d.seconds(10, rowing = false)
        assertEquals(RunStatus.PAUSED, d.last.status)
        val frozen = d.last.totalElapsedMs
        d.seconds(2) // strokes at the even seconds resume it
        assertEquals(RunStatus.RUNNING, d.last.status)
        val before = d.last.totalElapsedMs
        assertEquals(frozen, before)
        d.seconds(5)
        assertEquals(before + 5_000, d.last.totalElapsedMs)
    }

    @Test
    fun tickPausesWhenNoSamplesArrive() {
        val e = WorkoutEngine(time(block(600)))
        val d = Driver(e)
        d.seconds(10)
        val s = e.tick(d.t + 20_000)
        assertEquals(RunStatus.PAUSED, s.status)
        assertEquals(13_000, s.totalElapsedMs)
    }

    @Test
    fun autoPauseIsConfigurable() {
        val d = Driver(WorkoutEngine(time(block(600)), EngineConfig(autoPauseMs = 2_000)))
        d.seconds(10)
        d.seconds(4, rowing = false)
        assertEquals(RunStatus.PAUSED, d.last.status)
    }

    @Test
    fun devicesWithoutStrokeCounterUsePower() {
        val e = WorkoutEngine(time(block(600)), EngineConfig(waitForFirstStroke = true))
        var s = e.onSample(WorkoutSample(0, powerW = 0.0))
        assertEquals(RunStatus.WAITING, s.status)
        s = e.onSample(WorkoutSample(1000, powerW = 100.0))
        assertEquals(RunStatus.RUNNING, s.status)
        s = e.onSample(WorkoutSample(7000, powerW = 0.0))
        assertEquals(RunStatus.PAUSED, s.status)
    }

    @Test
    fun clockCanRunFromStartWithoutWaiting() {
        val e = WorkoutEngine(time(block(600)), EngineConfig(waitForFirstStroke = false))
        e.start(0)
        val s = e.tick(3000)
        assertEquals(RunStatus.RUNNING, s.status)
        assertEquals(3000, s.totalElapsedMs)
    }

    @Test
    fun timeOnTargetIsMeasuredPerBlock() {
        val d = Driver(WorkoutEngine(time(block(20, Target.Power(200, 220)), block(10, kind = BlockKind.REST))))
        d.seconds(12, power = 210.0) // clock starts at 2 s: 10 s elapsed, all in range
        d.seconds(10, power = 260.0) // 10 s too high
        val r = d.last.blockResults
        assertEquals(20_000, r[0].measuredMs)
        val fraction = r[0].fractionInRange!!
        assertTrue(fraction in 0.45..0.6, "fraction $fraction")
        assertNull(r[1].fractionInRange)
    }

    @Test
    fun heartRateZoneFromSmoothedHeartRate() {
        val d = Driver(WorkoutEngine(time(block(600))))
        val s = d.seconds(10, hr = 170.0)
        assertEquals(5, s.hrZone)
        assertNotNull(s.live.heartRate)
    }

    @Test
    fun newBlockStartsWithoutTheOldStatus() {
        val d = Driver(WorkoutEngine(time(block(10, Target.Power(100, 120)), block(100, Target.Power(200, 220)))))
        d.seconds(8, power = 110.0)
        assertEquals(TargetStatus.IN_RANGE, d.last.target!!.status)
        d.seconds(5, power = 110.0) // now in block 2 with the old power: way too low
        assertEquals(1, d.last.blockIndex)
        assertEquals(TargetStatus.TOO_LOW, d.last.target!!.status)
    }

    @Test
    fun restBlockNeverAutoPauses() {
        val d = Driver(WorkoutEngine(time(block(10), block(30, kind = BlockKind.REST), block(60))))
        d.seconds(12) // clock started at 2 s; at t=12 s elapsed 10 s: the rest has just begun
        assertEquals(1, d.last.blockIndex)
        d.seconds(20, rowing = false) // no strokes for 20 s during rest
        assertEquals(RunStatus.RUNNING, d.last.status)
        assertEquals(1, d.last.blockIndex)
        assertEquals(10_000, d.last.blockRemainingMs)
    }

    @Test
    fun graceAfterRestIsMeasuredFromBlockStart() {
        val e = WorkoutEngine(time(block(10), block(30, kind = BlockKind.REST), block(60)))
        val d = Driver(e)
        d.seconds(12)
        d.seconds(30, rowing = false) // t=42 s: rest ended exactly at t=42 s
        assertEquals(2, d.last.blockIndex)
        assertEquals(RunStatus.RUNNING, d.last.status)
        d.seconds(5, rowing = false) // t=47 s: exactly 5 s after the block start
        assertEquals(RunStatus.RUNNING, d.last.status)
        d.second(rowing = false)
        assertEquals(RunStatus.PAUSED, d.last.status)
        assertEquals(45_000, d.last.totalElapsedMs)
    }

    @Test
    fun restEndsAndFinishesEvenWithoutAnyStrokes() {
        val e = WorkoutEngine(time(block(10), block(20, kind = BlockKind.REST)))
        val d = Driver(e)
        d.seconds(12)
        val s = e.tick(d.t + 60_000)
        assertEquals(RunStatus.FINISHED, s.status)
        assertEquals(30_000, s.totalElapsedMs)
    }
}
