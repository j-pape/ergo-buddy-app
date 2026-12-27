package nl.ergobuddy.core.dive

import nl.ergobuddy.core.game.EffortMeter
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the owner found on his WaterRower: the boat reacts slowly and does not sink when he stops. The numbers are what the real meter and the real run make of a stroke stream. */
class DiveFindingsTest {
    private enum class Machine { PM5, WATERROWER }

    /** A rower with a stroke every `60 / rate` s; the power of a stroke arrives with its own counter on a PM5 and with the next one on a WaterRower (one stroke late). */
    private class Rower(val rate: Int, val machine: Machine, val effortOf: (strokeIndex: Int) -> Double?) {
        val period = (60_000.0 / rate).toLong()
        fun powerAt(k: Int): Double? = effortOf(if (machine == Machine.PM5) k else k - 1)?.let { it * 2 } // FTP 200 W

        /** Rows until [endMs] (stops after [stopAfter] strokes when given), feeding [meter] and [run] every 100 ms; [onTick] sees every tick. */
        fun row(run: DiveRun, meter: EffortMeter, endMs: Long, stopAfter: Int = Int.MAX_VALUE, from: Long = 0, startStroke: Int = 0, onTick: (Long, Int) -> Unit = { _, _ -> }) {
            var t = from
            var k = startStroke
            var next = from + period / 2
            while (t < endMs) {
                t += 100
                if (t >= next && k < stopAfter) { k++; next += period }
                meter.onSample(WorkoutSample(t, powerAt(k) ?: 0.0, rate.toDouble(), null, null, k))
                run.update(t, meter.effort(t))
                onTick(t, k)
            }
        }
    }

    /** Seconds from the first harder stroke to 80 % of the new depth (a change from 60 to 90 % of the FTP), and the number of strokes that is. */
    private fun response(rate: Int, machine: Machine, weight: Double): Pair<Double, Double> {
        val change = 10
        val rower = Rower(rate, machine) { k -> if (k < change) 60.0 else 90.0 }
        val run = DiveRun(DiveCourse.of(DiveRoute.REEF))
        val meter = EffortMeter(FtpBasis(200, false), weight)
        var changeAt = -1L
        var reached = -1.0
        val from = run.depth
        rower.row(run, meter, 40_000) { t, k ->
            if (k == change && changeAt < 0) changeAt = t
            if (changeAt >= 0 && reached < 0 && k >= change) {
                // 60 % is depth 75, 90 % is depth 25: 80 % of the way is depth 35
                if (run.depth <= 35f) reached = (t - changeAt) / 1000.0
            }
        }
        return reached to reached / (rower.period / 1000.0)
    }

    @Test fun aClearChangeOfEffortIsDoneWithinTheStrokesAndTheMachinesDelay() {
        for (rate in listOf(18, 22, 28)) {
            val pm5 = response(rate, Machine.PM5, 0.8)
            val wr = response(rate, Machine.WATERROWER, 0.8)
            println("dive after: rate $rate PM5 ${pm5.first} s (${pm5.second} strokes), WaterRower ${wr.first} s (${wr.second} strokes)")
            assertTrue(pm5.first > 0 && pm5.second <= 1.4, "PM5 at $rate: ${pm5.second} strokes")
            // the WaterRower tells the power of a stroke one stroke later: that stroke is part of the time
            assertTrue(wr.first > 0 && wr.second <= 2.3, "WaterRower at $rate: ${wr.second} strokes")
            val before = response(rate, Machine.PM5, 0.4)
            println("dive before: rate $rate PM5 ${before.first} s with the weight of 0.4 (the old speed limit is not in this number)")
        }
    }

    @Test fun aSpreadOfFivePercentBetweenStrokesHardlyMovesTheBoat() {
        val rower = Rower(22, Machine.PM5) { k -> 75.0 + if (k % 2 == 0) 2.5 else -2.5 }
        val run = DiveRun(DiveCourse.of(DiveRoute.REEF))
        val meter = EffortMeter(FtpBasis(200, false), 0.8)
        var lo = 100f
        var hi = 0f
        rower.row(run, meter, 30_000) { t, _ -> if (t > 10_000) { lo = minOf(lo, run.depth); hi = maxOf(hi, run.depth) } }
        assertTrue(hi - lo <= 4f, "the boat moved $lo to $hi")
    }

    @Test fun whenTheRowerStopsTheBoatSinksToTheBedWithinFiveSecondsAndSteersAgainAtOnce() {
        for (machine in Machine.entries) {
            val rower = Rower(22, machine) { 75.0 }
            val run = DiveRun(DiveCourse.of(DiveRoute.REEF))
            val meter = EffortMeter(FtpBasis(200, false), 0.8)
            val lastStroke = 12
            var lastStrokeAt = -1L
            var bedAt = -1L
            rower.row(run, meter, 40_000, stopAfter = lastStroke) { t, k ->
                if (k == lastStroke && lastStrokeAt < 0) lastStrokeAt = t
                if (lastStrokeAt >= 0 && bedAt < 0 && run.depth >= 90f) bedAt = t
            }
            assertTrue(bedAt > 0, "never on the bed ($machine)")
            // the quiet is 1.4 strokes (3.8 s at rate 22) and the effort fades in 2.5 s: the bed lies about 4 to 5 s after that quiet started
            val sinceStop = (bedAt - lastStrokeAt) / 1000.0
            println("dive stop $machine: on the bed ${sinceStop} s after the last stroke")
            assertTrue(sinceStop in 4.0..9.0, "$machine: $sinceStop s")
            // the next stroke: it steers again at once (it starts rising within half a second)
            val before = run.depth
            rower.row(run, meter, 41_000, from = 40_000, startStroke = lastStroke + 40)
            assertTrue(run.depth < before - 1f, "$machine did not rise: $before to ${run.depth}")
        }
    }

    @Test fun beforeTheFirstStrokeAndWhilePowerIsNotKnownTheBoatDoesNotSink() {
        val run = DiveRun(DiveCourse.of(DiveRoute.REEF))
        val meter = EffortMeter(FtpBasis(200, false), 0.8)
        // nothing for 10 s: the boat stays in the middle
        for (t in 100..10_000 step 100) run.update(t.toLong(), meter.effort(t.toLong()))
        assertTrue(abs(run.depth - 50f) < 1f, "depth ${run.depth}")
        // a rower who has not started by 15 s has not started: then the boat sinks
        for (t in 10_100..24_000 step 100) run.update(t.toLong(), meter.effort(t.toLong()))
        assertTrue(run.depth > 85f, "depth ${run.depth}")
    }

    @Test fun lyingOnTheBedCostsNothingOnItsOwn() {
        val run = DiveRun(DiveCourse.of(DiveRoute.REEF))
        val meter = EffortMeter(FtpBasis(200, false), 0.8)
        // the first twenty seconds are open water: a boat on the bed there loses nothing
        for (t in 100..19_000 step 100) run.update(t.toLong(), meter.effort(t.toLong()))
        assertTrue(run.depth > 85f)
        assertEquals(0, run.rocksHit)
        assertEquals(0, run.points)
    }

    @Test fun theBoatIsFasterThanTheRoutesNeed() {
        assertTrue(DiveRun.SUB_RATE >= DiveCourse.MAX_RATE)
    }
}
