package nl.ergobuddy.core.workout

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.sim.RowingPhysics

/**
 * What a block is for; drives wording and (later) screen styling, not the engine's timing.
 * [TEST] is an all-out test block (FTP test): it has no target, so there is no "too hard" status; the result is the average power.
 */
enum class BlockKind { WARMUP, INTERVAL, REST, COOLDOWN, FREE, TEST }

/** How long a block lasts: a fixed time, or a distance (which the rower covers in as long as it takes). */
sealed interface BlockDuration {
    /** A block of fixed duration in whole seconds. */
    data class Time(val seconds: Int) : BlockDuration {
        init {
            require(seconds > 0) { "Block duration must be positive" }
        }
    }

    /**
     * A block that ends when [meters] have been rowed (distance computed from watts, see [DistanceMeter]).
     * [estimateW] is the power used to estimate how long it takes (from the user's FTP); null = derive it from the block's target.
     */
    data class Distance(val meters: Int, val estimateW: Int? = null) : BlockDuration {
        init {
            require(meters > 0) { "Block distance must be positive" }
            require(estimateW == null || estimateW > 0) { "Estimate power must be positive" }
        }
    }
}

/** Power used to estimate the time of a distance block that has neither an estimate nor a usable target. */
private const val DEFAULT_ESTIMATE_W = 150

/** The metric a [Target] is about. */
enum class TargetMetric { POWER, HEART_RATE, SPLIT, STROKE_RATE }

/**
 * What the rower should hold during a block. Always a range: [metric] value inside the range = on target.
 * "Effort orientation": for [Power], [HeartRate] and [StrokeRate] a higher value is harder; for [Split] a *lower* number of seconds is harder.
 */
sealed interface Target {
    val metric: TargetMetric

    /** Power range in watts. */
    data class Power(val minW: Int, val maxW: Int) : Target {
        init {
            require(minW in 0..maxW) { "Invalid power range $minW..$maxW" }
        }
        override val metric get() = TargetMetric.POWER
    }

    /** Heart rate range in beats per minute. */
    data class HeartRate(val minBpm: Int, val maxBpm: Int) : Target {
        init {
            require(minBpm in 0..maxBpm) { "Invalid heart rate range $minBpm..$maxBpm" }
        }
        override val metric get() = TargetMetric.HEART_RATE
    }

    /** Stroke rate range in strokes per minute as the main target (the power is then free). */
    data class StrokeRate(val minSpm: Int, val maxSpm: Int) : Target {
        init {
            require(minSpm in 1..maxSpm) { "Invalid stroke rate range $minSpm..$maxSpm" }
        }
        override val metric get() = TargetMetric.STROKE_RATE
    }

    /** Split per 500 m in seconds: [fastestSec] is the lower bound (hardest), [slowestSec] the upper bound (easiest). */
    data class Split(val fastestSec: Int, val slowestSec: Int) : Target {
        init {
            require(fastestSec in 1..slowestSec) { "Invalid split range $fastestSec..$slowestSec" }
        }
        override val metric get() = TargetMetric.SPLIT
    }
}

/**
 * One block of a workout; [target] and [spmRange] are optional (a rest block usually has neither).
 * [shortCues] marks a block of a fast interval series (15 to 60 s): the coach then only says what is needed to keep up.
 */
data class Block(
    val name: String,
    val kind: BlockKind,
    val duration: BlockDuration,
    val target: Target? = null,
    val spmRange: IntRange? = null,
    val shortCues: Boolean = false,
    /**
     * For a heart rate block: the power that stands in for the target when the rower has no heart rate (see [HeartRateStandIn]); null for every other block.
     * The engine uses it when [EngineConfig.heartRateStandIn] is on and decides per block when.
     */
    val heartRateStandIn: Target.Power? = null,
) {
    /** Distance of a distance block in metres; null for a time-based block. */
    val distanceM: Int? get() = (duration as? BlockDuration.Distance)?.meters

    /** Duration in seconds: exact for a time-based block, an estimate for a distance block. */
    val durationSec: Int
        get() = when (duration) {
            is BlockDuration.Time -> duration.seconds
            is BlockDuration.Distance -> roundHalfUpInt(duration.meters / RowingPhysics.speedFromPower(estimateW.toDouble()))
        }

    /** The power a distance block is estimated with. */
    val estimateW: Int
        get() = (duration as? BlockDuration.Distance)?.estimateW ?: when (val t = target) {
            is Target.Power -> ((t.minW + t.maxW) / 2).coerceAtLeast(1)
            is Target.Split -> roundHalfUpInt(RowingPhysics.powerFromSplit((t.fastestSec + t.slowestSec) / 2.0))
            else -> DEFAULT_ESTIMATE_W
        }
}

/** A named sequence of blocks. */
data class Workout(val name: String, val blocks: List<Block>) {
    init {
        require(blocks.isNotEmpty()) { "A workout needs at least one block" }
    }

    /** Sum of the block durations; an estimate when [isDurationEstimated]. */
    val totalDurationSec: Int get() = blocks.sumOf { it.durationSec }

    /** True when a distance block makes the total time depend on how fast the rower is. */
    val isDurationEstimated: Boolean get() = blocks.any { it.distanceM != null }
}
