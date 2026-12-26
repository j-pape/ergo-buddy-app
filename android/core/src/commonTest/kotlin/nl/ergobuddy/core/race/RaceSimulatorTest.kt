package nl.ergobuddy.core.race

import nl.ergobuddy.core.sim.RowerSimulator
import nl.ergobuddy.core.sim.RowingPhysics
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The race engine fed by the simulated rower: noise, a lagging power and strokes, not constant numbers. */
class RaceSimulatorTest {
    private fun race(course: RaceCourse, watts: Double, seed: Int, ghost: RaceTrack? = null): RaceEngine {
        val sim = RowerSimulator(seed = seed)
        sim.targetPowerW = watts
        val engine = RaceEngine(course, ghost)
        // the countdown: the simulated rower is already rowing at the go
        repeat(10) { sim.advance(1.0) }
        engine.start(sim.timeMs)
        var n = 0
        while (engine.tick(sim.timeMs).status == RaceStatus.RUNNING && n++ < 3000) {
            val step = sim.advance(1.0)
            engine.onSample(step.sample)
            engine.tick(sim.timeMs)
        }
        return engine
    }

    @Test fun aSimulatedRowerFinishesCloseToTheFormula() {
        val engine = race(RaceCourse.M2000, 220.0, seed = 3)
        val run = engine.run()
        val ideal = 2000 / RowingPhysics.speedFromPower(220.0) * 1000
        assertEquals(RaceStatus.FINISHED, run.status)
        assertTrue(abs(run.finishMs!! - ideal) < ideal * 0.03, "${run.finishMs} against $ideal")
        assertEquals(20, run.checkpointsMs!!.size)
        assertTrue(run.checkpointsMs!!.zipWithNext().all { (a, b) -> b > a })
    }

    @Test fun theSameRaceAgainstItsOwnGhostIsLevelAtTheEnd() {
        val first = race(RaceCourse.M1000, 250.0, seed = 5).run()
        val ghost = RaceTrack.fromCheckpoints(RaceCourse.M1000, first.checkpointsMs!!)!!
        val again = race(RaceCourse.M1000, 250.0, seed = 5, ghost = ghost)
        assertEquals(first.finishMs, again.run().finishMs)
    }

    @Test fun twentyRowersOfDifferentPowerRankByPower() {
        val course = RaceCourse.M500
        val entries = (0 until 20).map { i ->
            val run = race(course, 150.0 + i * 8, seed = i + 1).run()
            RaceEntry("m$i", i.toLong(), RaceTrack.fromCheckpoints(course, run.checkpointsMs!!)!!)
        }
        val ranked = RaceRanking.rank(entries.shuffled(kotlin.random.Random(9)))
        assertEquals((19 downTo 0).map { "m$it" }, ranked.rows.map { it.id })
        assertTrue(ranked.final)
    }
}
