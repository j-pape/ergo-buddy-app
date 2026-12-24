package nl.ergobuddy.core.sim

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RowerSimulatorTest {
    private fun settle(sim: RowerSimulator, seconds: Int) = repeat(seconds) { sim.advance(1.0) }

    @Test
    fun physicsRoundTrips() {
        for (w in listOf(80.0, 150.0, 200.0, 300.0)) {
            assertEquals(w, RowingPhysics.powerFromSplit(RowingPhysics.splitFromPower(w)!!), 1e-9)
        }
        // 200 W is about 2:00 /500m (Concept2 formula)
        assertEquals(120.5, RowingPhysics.splitFromPower(200.0)!!, 0.5)
        assertNull(RowingPhysics.splitFromPower(0.0))
    }

    @Test
    fun sampleSplitMatchesPower() {
        val sim = RowerSimulator()
        sim.targetPowerW = 220.0
        settle(sim, 30)
        val s = sim.sample()
        val split = nl.ergobuddy.core.profile.Pace.splitFromWatts(s.powerW)!!
        assertEquals(RowingPhysics.splitFromPower(s.powerW!!)!!, split, 1e-9)
        assertEquals(s.powerW!!, 2.80 / cube(split / 500.0), 1e-6)
    }

    private fun cube(x: Double) = x * x * x

    @Test
    fun powerFollowsTheCommandedEffort() {
        val sim = RowerSimulator()
        sim.targetPowerW = 200.0
        settle(sim, 30)
        assertTrue(abs(sim.powerW - 200.0) < 12.0, "power ${sim.powerW}")
        sim.targetPowerW = 120.0
        settle(sim, 30)
        assertTrue(abs(sim.powerW - 120.0) < 8.0, "power ${sim.powerW}")
    }

    @Test
    fun heartRateLagsPower() {
        val sim = RowerSimulator()
        sim.targetPowerW = 220.0
        settle(sim, 5)
        val early = sim.heartRate
        assertTrue(early < sim.steadyHeartRate(220.0) - 20, "hr after 5 s: $early")
        settle(sim, 120)
        assertTrue(abs(sim.heartRate - sim.steadyHeartRate(220.0)) < 5.0, "hr after 125 s: ${sim.heartRate}")
        assertTrue(sim.heartRate > early)
    }

    @Test
    fun strokesFollowTheStrokeRate() {
        val sim = RowerSimulator()
        sim.targetPowerW = 200.0
        sim.targetSpm = 24.0
        settle(sim, 10)
        val strokes = (0 until 60).flatMap { sim.advance(1.0).strokes }
        // 24 spm for 60 s = 24 strokes (+-1)
        assertTrue(strokes.size in 23..25, "strokes ${strokes.size}")
        assertEquals(strokes.map { it.strokeCount }, strokes.indices.map { strokes.first().strokeCount + it })
        assertEquals(24.0, strokes.first().spm, 0.0)
    }

    @Test
    fun distanceIntegratesSpeed() {
        val sim = RowerSimulator()
        sim.targetPowerW = 200.0
        settle(sim, 120)
        // about 4.1 m/s for about two minutes: ~490 m (the first seconds are slower)
        assertTrue(sim.distanceM in 420.0..520.0, "distance ${sim.distanceM}")
    }

    @Test
    fun stoppingGivesNoStrokesAndNoSplit() {
        val sim = RowerSimulator()
        sim.targetPowerW = 200.0
        settle(sim, 20)
        sim.targetPowerW = 0.0
        settle(sim, 40)
        assertEquals(0.0, sim.powerW, 0.0)
        val step = sim.advance(1.0)
        assertTrue(step.strokes.isEmpty())
        assertNull(nl.ergobuddy.core.profile.Pace.splitFromWatts(step.sample.powerW))
        assertEquals(0.0, step.sample.spm!!, 0.0)
        assertNotNull(step.sample.heartRate)
    }

    @Test
    fun sameSeedSameOutput() {
        fun trace(): List<Double> {
            val sim = RowerSimulator(seed = 3)
            sim.targetPowerW = 180.0
            return (0 until 30).map { sim.advance(1.0).sample.powerW!! }
        }
        assertEquals(trace(), trace())
    }
}
