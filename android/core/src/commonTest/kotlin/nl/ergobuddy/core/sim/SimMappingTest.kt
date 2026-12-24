package nl.ergobuddy.core.sim

import nl.ergobuddy.core.workout.toWorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals

class SimMappingTest {
    @Test
    fun simulatedSampleRoundTripsThroughTheErgLayer() {
        val sim = RowerSimulator()
        sim.targetPowerW = 200.0
        repeat(20) { sim.advance(1.0) }
        val ws = sim.sample()
        val erg = ws.toErgSample()
        assertEquals(ws.timeMs * 1_000_000, erg.phoneNanos)
        val back = erg.toWorkoutSample()
        assertEquals(ws.timeMs, back.timeMs)
        assertEquals(ws.powerW!!, back.powerW!!, 0.5)
        assertEquals(ws.strokeCount, back.strokeCount)
    }

    @Test
    fun heartRateFromABandOverridesTheDevice() {
        val erg = RowerSimulator().sample().toErgSample()
        assertEquals(151.0, erg.toWorkoutSample(heartRateOverride = 151).heartRate)
    }

    @Test
    fun strokeMapping() {
        val sim = RowerSimulator()
        sim.targetPowerW = 200.0
        val strokes = (0 until 10).flatMap { sim.advance(1.0).strokes }
        val s = strokes.first().toErgStroke()
        assertEquals(strokes.first().strokeCount, s.strokeCount)
        assertEquals(strokes.first().timeMs * 1_000_000, s.phoneNanos)
    }
}
