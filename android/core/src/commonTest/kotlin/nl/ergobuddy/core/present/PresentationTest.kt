package nl.ergobuddy.core.present

import nl.ergobuddy.core.sim.EffortPreset
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.sim.effortPowerFor
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.TargetState
import nl.ergobuddy.core.workout.TargetStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PresentationTest {
    @Test
    fun clockFormats() {
        assertEquals("0:00", formatClock(0))
        assertEquals("0:09", formatClock(9))
        assertEquals("19:08", formatClock(19 * 60 + 8))
        assertEquals("75:00", formatClock(4500))
        assertEquals("0:00", formatClock(-5))
    }

    @Test
    fun elapsedRoundsDownRemainingRoundsUp() {
        assertEquals("0:01", formatElapsed(1999))
        assertEquals("0:02", formatRemaining(1001))
        assertEquals("0:01", formatRemaining(1))
        assertEquals("0:00", formatRemaining(0))
    }

    @Test
    fun splitHasNoDecimalsAndRoundsHalfUp() {
        assertEquals("1:52", formatSplit(112.0))
        assertEquals("1:52", formatSplit(111.5))
        assertEquals("1:51", formatSplit(111.49))
        assertEquals("2:00", formatSplit(119.6))
    }

    private fun state(metric: TargetMetric, value: Double?, lo: Double, hi: Double, status: TargetStatus, raw: Double) =
        TargetState(metric, value, lo, hi, status, if (metric == TargetMetric.SPLIT) -raw else raw, raw)

    @Test
    fun gaugePositionsForPower() {
        val g = gaugeModel(Target.Power(210, 230), state(TargetMetric.POWER, 246.0, 210.0, 230.0, TargetStatus.TOO_HIGH, 16.0))
        assertEquals(0.375, g.fLo, 1e-9)
        assertEquals(0.625, g.fHi, 1e-9)
        assertEquals((246.0 - 180.0) / 80.0, g.fValue!!, 1e-9)
        assertEquals("210", g.loLabel)
        assertEquals("230", g.hiLabel)
        assertEquals("246", g.valueText)
        assertEquals(MetricUnit.WATT, g.unit)
    }

    @Test
    fun gaugeClampsAtTheArcEnds() {
        val far = gaugeModel(Target.Power(210, 230), state(TargetMetric.POWER, 400.0, 210.0, 230.0, TargetStatus.TOO_HIGH, 170.0))
        assertEquals(1.0, far.fValue!!, 0.0)
        val low = gaugeModel(Target.Power(210, 230), state(TargetMetric.POWER, 10.0, 210.0, 230.0, TargetStatus.TOO_LOW, -200.0))
        assertEquals(0.0, low.fValue!!, 0.0)
    }

    @Test
    fun gaugeWithoutValueHasNoBall() {
        val g = gaugeModel(Target.HeartRate(140, 150), state(TargetMetric.HEART_RATE, null, 140.0, 150.0, TargetStatus.NO_DATA, 0.0))
        assertNull(g.fValue)
        assertEquals("–", g.valueText)
    }

    @Test
    fun splitGaugeIsOrientedByEffort() {
        // range 1:50-1:54, 117 s is slower than the range: ball left of the zone (too easy)
        val g = gaugeModel(Target.Split(110, 114), state(TargetMetric.SPLIT, 117.0, 110.0, 114.0, TargetStatus.TOO_LOW, 3.0))
        assertTrue(g.fValue!! < g.fLo)
        assertTrue(g.fLo < g.fHi)
        assertEquals("1:54", g.loLabel) // slowest on the left
        assertEquals("1:50", g.hiLabel) // fastest on the right
        assertEquals("1:57", g.valueText)
        assertEquals(MetricUnit.SEC_PER_500, g.unit)
        val fast = gaugeModel(Target.Split(110, 114), state(TargetMetric.SPLIT, 100.0, 110.0, 114.0, TargetStatus.TOO_HIGH, -10.0))
        assertTrue(fast.fValue!! > fast.fHi)
    }

    @Test
    fun tileSelectionPerTargetType() {
        assertEquals(TileLayout(TileKind.SPLIT, TileKind.SPM, null), tileLayout(Target.Power(1, 2)))
        assertEquals(TileLayout(TileKind.POWER, TileKind.SPM, null), tileLayout(Target.Split(1, 2)))
        assertEquals(TileLayout(TileKind.SPLIT, TileKind.SPM, TileKind.POWER), tileLayout(Target.HeartRate(1, 2)))
        assertEquals(TileLayout(TileKind.SPLIT, TileKind.SPM, null), tileLayout(null))
    }

    @Test
    fun deviationTexts() {
        assertNull(deviationOf(state(TargetMetric.POWER, 220.0, 210.0, 230.0, TargetStatus.IN_RANGE, 0.0)))
        assertEquals(Deviation(DeviationKind.ABOVE, 16), deviationOf(state(TargetMetric.POWER, 246.0, 210.0, 230.0, TargetStatus.TOO_HIGH, 16.0)))
        assertEquals(Deviation(DeviationKind.BELOW, 6), deviationOf(state(TargetMetric.HEART_RATE, 134.0, 140.0, 150.0, TargetStatus.TOO_LOW, -6.0)))
        assertEquals(Deviation(DeviationKind.SLOWER, 3), deviationOf(state(TargetMetric.SPLIT, 117.0, 110.0, 114.0, TargetStatus.TOO_LOW, 3.0)))
        assertEquals(Deviation(DeviationKind.FASTER, 2), deviationOf(state(TargetMetric.SPLIT, 108.0, 110.0, 114.0, TargetStatus.TOO_HIGH, -2.0)))
    }

    @Test
    fun nextBlockInfoFormatsByTargetType() {
        fun b(t: Target?) = Block("Rust", BlockKind.REST, BlockDuration.Time(120), t)
        assertEquals(NextBlockInfo("Rust", "2:00", null, null), nextBlockInfo(b(null)))
        assertEquals(NextBlockInfo("Rust", "2:00", "210–230", MetricUnit.WATT), nextBlockInfo(b(Target.Power(210, 230))))
        assertEquals("1:54–1:50", nextBlockInfo(b(Target.Split(110, 114))).targetText)
        assertEquals("140–150", nextBlockInfo(b(Target.HeartRate(140, 150))).targetText)
    }

    @Test
    fun effortPresetsLandOnTheRightSide() {
        fun blk(t: Target) = Block("x", BlockKind.INTERVAL, BlockDuration.Time(60), t)
        val p = Target.Power(210, 230)
        assertTrue(effortPowerFor(blk(p), EffortPreset.TOO_LOW) < 210)
        assertEquals(220.0, effortPowerFor(blk(p), EffortPreset.IN_RANGE), 0.0)
        assertTrue(effortPowerFor(blk(p), EffortPreset.TOO_HIGH) > 230)
        val s = Target.Split(110, 114)
        val split = { e: EffortPreset -> RowingPhysics.splitFromPower(effortPowerFor(blk(s), e))!! }
        assertTrue(split(EffortPreset.TOO_LOW) > 114)
        assertTrue(split(EffortPreset.IN_RANGE) in 110.0..114.0)
        assertTrue(split(EffortPreset.TOO_HIGH) < 110)
        val h = Target.HeartRate(140, 150)
        assertTrue(effortPowerFor(blk(h), EffortPreset.TOO_LOW) < effortPowerFor(blk(h), EffortPreset.IN_RANGE))
        assertTrue(effortPowerFor(blk(h), EffortPreset.IN_RANGE) < effortPowerFor(blk(h), EffortPreset.TOO_HIGH))
    }
}
