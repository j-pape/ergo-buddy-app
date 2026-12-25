package nl.ergobuddy.core.sim

import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target

/** Where to push the simulated rower relative to a block's target (for the demo's automatic mode and the debug panel). */
enum class EffortPreset { TOO_LOW, IN_RANGE, TOO_HIGH }

/**
 * The power (W) that makes the simulated rower land in, below or above the target of [block]. Split targets use the pace formula; heart rate targets use the
 * simulator's steady-state heart rate (the heart rate follows slowly, so it takes a while to arrive). Blocks without target get a calm default.
 */
fun effortPowerFor(block: Block, preset: EffortPreset): Double {
    return when (val t = block.target) {
        is Target.Power -> pick(preset, t.minW - 35.0, (t.minW + t.maxW) / 2.0, t.maxW + 35.0)
        is Target.Split -> {
            val easy = RowingPhysics.powerFromSplit(t.slowestSec + 6.0)
            val mid = RowingPhysics.powerFromSplit((t.fastestSec + t.slowestSec) / 2.0)
            val hard = RowingPhysics.powerFromSplit(t.fastestSec - 6.0)
            pick(preset, easy, mid, hard)
        }
        is Target.HeartRate -> {
            fun powerForHr(hr: Double) = ((hr - 85.0) / 0.4).coerceAtLeast(40.0)
            pick(preset, powerForHr(t.minBpm - 14.0), powerForHr((t.minBpm + t.maxBpm) / 2.0), powerForHr(t.maxBpm + 14.0))
        }
        is Target.StrokeRate -> 80.0 + ((t.minSpm + t.maxSpm) / 2.0 - 14.0) * 10.0
        // a distance block without target (a time trial) is rowed at the power it was estimated with
        null -> if (block.kind == BlockKind.REST) 60.0 else if (block.distanceM != null) block.estimateW.toDouble() else 120.0
    }
}

/** The stroke rate the simulated rower takes for a block with a stroke rate target; null = let it follow from the power. */
fun effortSpmFor(block: Block, preset: EffortPreset): Double? {
    val t = block.target as? Target.StrokeRate ?: return effortSpmForRange(block, preset)
    return when (preset) {
        EffortPreset.TOO_LOW -> t.minSpm - 3.0
        EffortPreset.IN_RANGE -> (t.minSpm + t.maxSpm) / 2.0
        EffortPreset.TOO_HIGH -> t.maxSpm + 3.0
    }
}

/** A block with a stroke rate range next to its main target: the simulated rower rows in, below or above that range. */
private fun effortSpmForRange(block: Block, preset: EffortPreset): Double? {
    val r = block.spmRange ?: return null
    return when (preset) {
        EffortPreset.TOO_LOW -> r.first - 3.0
        EffortPreset.IN_RANGE -> (r.first + r.last) / 2.0
        EffortPreset.TOO_HIGH -> r.last + 3.0
    }
}

/** How far the demo's stroke rate wanders around a stroke rate it was given for a range (not for a main stroke rate target, which must stay exact). */
const val DEMO_SPM_VARIATION = 0.7

private fun pick(p: EffortPreset, low: Double, mid: Double, high: Double) = when (p) {
    EffortPreset.TOO_LOW -> low
    EffortPreset.IN_RANGE -> mid
    EffortPreset.TOO_HIGH -> high
}.coerceAtLeast(40.0)
