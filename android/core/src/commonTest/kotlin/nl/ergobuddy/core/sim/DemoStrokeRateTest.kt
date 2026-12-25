package nl.ergobuddy.core.sim

import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The demo rower follows the stroke rate range of a block (a light workout has 16 to 18, the power alone would give about 14). */
class DemoStrokeRateTest {
    private val light = Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(600), Target.Power(100, 120), spmRange = 16..18)

    @Test fun aRangeNextToTheTargetIsFollowed() {
        assertEquals(17.0, effortSpmFor(light, EffortPreset.IN_RANGE))
        assertEquals(13.0, effortSpmFor(light, EffortPreset.TOO_LOW))
        assertEquals(21.0, effortSpmFor(light, EffortPreset.TOO_HIGH))
    }

    @Test fun aBlockWithoutAnyStrokeRateLeavesItToThePower() {
        assertNull(effortSpmFor(light.copy(spmRange = null), EffortPreset.IN_RANGE))
    }

    @Test fun aMainStrokeRateTargetStaysExact() {
        val b = light.copy(target = Target.StrokeRate(20, 22), spmRange = null)
        assertEquals(21.0, effortSpmFor(b, EffortPreset.IN_RANGE))
    }

    @Test fun theStrokeRateWandersAroundWhatItWasGiven() {
        val sim = RowerSimulator()
        sim.targetPowerW = 110.0
        sim.targetSpm = 17.0
        sim.spmVariation = DEMO_SPM_VARIATION
        val seen = HashSet<Int>()
        repeat(120) { sim.advance(1.0); seen += (sim.sample().spm!! * 10).toInt() }
        assertTrue(seen.size > 3, "it varies: $seen")
        assertTrue(seen.all { it in 160..180 }, "and stays inside 16 to 18: $seen")
        // without variation it is exactly the target
        val still = RowerSimulator().apply { targetPowerW = 110.0; targetSpm = 17.0 }
        repeat(20) { still.advance(1.0); assertEquals(17.0, still.sample().spm) }
    }
}
