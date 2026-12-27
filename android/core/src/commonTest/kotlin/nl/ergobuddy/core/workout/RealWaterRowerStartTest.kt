package nl.ergobuddy.core.workout

import nl.ergobuddy.core.game.EffortMeter
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceEngine
import nl.ergobuddy.core.slingshot.SlingshotEngine
import kotlin.test.Test
import kotlin.test.assertTrue

/** The start of a real WaterRower session through the engines: nothing is lost in the first strokes any more. */
class RealWaterRowerStartTest {
    private val samples = RealWaterRowerStart.samples()
    private val firstCount = samples.first { (it.strokeCount ?: 0) >= 1 }

    // the rower starts pulling at the go; the first count shows up in the packet about a second and a half later
    private val go = firstCount.timeMs - 1_500

    private fun sec(ms: Long) = (ms - go) / 1000.0

    @Test fun theEffortRisesFromTheFirstStrokeInsteadOfStayingAtZeroForEightSeconds() {
        val fresh = StrokeFreshness()
        val meter = EffortMeter(FtpBasis(200, false))
        val at = HashMap<Int, Double?>()
        for (s in samples) {
            meter.onSample(fresh.clean(s))
            val t = sec(s.timeMs).toInt()
            at[t] = meter.effort(s.timeMs).percent
        }
        println("EFFORT " + at.entries.sortedBy { it.key }.filter { it.key in 0..30 }.map { "${it.key}s:${it.value?.toInt()}" })
        val early = at[5] ?: 0.0
        assertTrue(early > 20.0, "after the second stroke the effort is more than 20 %: $early")
        assertTrue((at[12] ?: 0.0) > 55.0, "${at[12]}")
        // and it never overshoots: the estimate of the first strokes stays under what the machine says at its first real power
        assertTrue(at.filterKeys { it <= 9 }.values.all { (it ?: 0.0) <= 100.0 }, "$at")
    }

    @Test fun slingshotCountsTheFirstTwoStrokesAndFeelsTheFirstPull() {
        val engine = SlingshotEngine()
        engine.start(go)
        val credits = ArrayList<Pair<Double, Int>>()
        var firstJerk: Double? = null
        for (s in samples) if (s.timeMs >= go) {
            val u = engine.onSample(s)
            for (c in u.credits) { if (firstJerk == null) firstJerk = sec(c.timeMs); credits += sec(c.timeMs) to c.watts }
        }
        val total30 = engine.roundScores.first().total
        println("SLINGSHOT credits=$credits total at 30 s=$total30")
        assertTrue(firstJerk != null && firstJerk < 2.0, "the first pull is felt at the count: $firstJerk")
        // before: 2,061 W after 30 s (the first two strokes counted for 0)
        assertTrue(total30 >= 2_250, "total $total30")
    }

    @Test fun theBoatMovesFromTheFirstStrokesNeverBackwardsAndNotFasterThanTheMachine() {
        val engine = RaceEngine(RaceCourse.M2000)
        engine.start(go)
        var before = 0.0
        val at = HashMap<Int, Double>()
        var machineAt10 = 0.0
        for (s in samples) if (s.timeMs >= go) {
            engine.tick(s.timeMs - 1)
            val st = engine.onSample(s)
            assertTrue(st.courseMetres >= before - 1e-9, "backwards at ${sec(s.timeMs)}: ${st.courseMetres} after $before")
            before = st.courseMetres
            at[sec(s.timeMs).toInt()] = st.courseMetres
            if (sec(s.timeMs).toInt() == 10) machineAt10 = st.machineMetres ?: 0.0
        }
        println("RACE metres " + at.entries.sortedBy { it.key }.filter { it.key in 0..40 }.map { "${it.key}s:${kotlin.math.round(it.value).toInt()}" } + " machine at 10 s: $machineAt10")
        assertTrue((at[10] ?: 0.0) > 15.0, "metres at 10 s: ${at[10]} (before: 4.6)")
        assertTrue((at[30] ?: 0.0) < 140.0)
    }

    /** What a machine that gives its power from the first stroke would have given for the same rowing: the first real power from the first count on. */
    private fun pm5Like(): List<WorkoutSample> {
        val firstPower = samples.first { (it.powerW ?: 0.0) > 0.0 }.powerW!!
        return samples.map { if ((it.strokeCount ?: 0) >= 1 && (it.powerW ?: 0.0) <= 0.0 && it.timeMs < samples.first { x -> (x.powerW ?: 0.0) > 0.0 }.timeMs) it.copy(powerW = firstPower) else it }
    }

    private fun raceMetresAt(list: List<WorkoutSample>, seconds: Int): Double {
        val engine = RaceEngine(RaceCourse.M2000)
        engine.start(go)
        var metres = 0.0
        for (s in list) if (s.timeMs >= go && sec(s.timeMs) <= seconds) { engine.tick(s.timeMs - 1); metres = engine.onSample(s).courseMetres }
        return metres
    }

    @Test fun theRaceIsAsFairAsOneOnAMachineWithPowerFromTheFirstStroke() {
        val after = raceMetresAt(samples, 39)
        val ideal = raceMetresAt(pm5Like(), 39)
        val speed = 4.4 // m/s at this effort
        println("RACE FAIRNESS at 39 s: before 130 m (measured with the old code), after ${kotlin.math.round(after).toInt()} m, power from the first stroke ${kotlin.math.round(ideal).toInt()} m; seconds on 500 m / 2000 m: before ${kotlin.math.round((ideal - 130.0) / speed * 10) / 10.0}, after ${kotlin.math.round((ideal - after) / speed * 10) / 10.0}")
        assertTrue(kotlin.math.abs(ideal - after) < 12.0, "after $after against $ideal")
        assertTrue(after > 130.0, "better than the old 130 m")
    }
}
