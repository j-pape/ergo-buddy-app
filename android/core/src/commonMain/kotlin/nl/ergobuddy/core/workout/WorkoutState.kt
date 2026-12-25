package nl.ergobuddy.core.workout

import kotlin.math.ceil

/** One reading from the ergometer and/or heart rate band. Every metric is nullable: a missing value is "no data", never a made-up one. */
data class WorkoutSample(
    /** Monotonic time in milliseconds (phone clock). Only differences matter. */
    val timeMs: Long,
    val powerW: Double? = null,
    val spm: Double? = null,
    val heartRate: Double? = null,
    val distanceM: Double? = null,
    /** Cumulative stroke counter of the device. An increase is a stroke. */
    val strokeCount: Int? = null,
)

enum class RunStatus {
    /** Created or started but no stroke seen yet: the clock has not started. */
    WAITING,
    RUNNING,
    /** Auto-paused: no activity for the configured time. The clocks are stopped. */
    PAUSED,
    FINISHED,
}

/** Whether the smoothed value is inside, below or above the range. Oriented by EFFORT: TOO_LOW = too easy, TOO_HIGH = too hard (for split: slower = TOO_LOW). */
enum class TargetStatus { IN_RANGE, TOO_LOW, TOO_HIGH, NO_DATA }

/**
 * Compliance of the target metric (or of SPM).
 *
 * @property value smoothed value in the unit of the metric (W, bpm, s/500m, spm); null without data
 * @property deviation effort oriented distance to the range: 0 when in range, negative = too easy, positive = too hard (also for split: slower = negative)
 * @property rawDeviation the same distance in plain metric units: positive = numerically above the range (for split: slower = positive, e.g. +3 s)
 */
data class TargetState(
    val metric: TargetMetric?,
    val value: Double?,
    val min: Double,
    val max: Double,
    val status: TargetStatus,
    val deviation: Double,
    val rawDeviation: Double,
)

/** Time on target per block, for the workout summary. */
data class BlockResult(
    val blockIndex: Int,
    val measuredMs: Long,
    val inRangeMs: Long,
    /** Workout clock spent in the block. */
    val elapsedMs: Long = 0,
    /** Metres rowed in the block, computed from watts. */
    val distanceM: Double = 0.0,
    /** Of the block, what went by in a group workout before this phone took part; it is in none of the figures above. */
    val missedMs: Long = 0,
    /** Of the measured time, how long the block was held against the power that stands in for a heart rate target (the rower had no heart rate). */
    val standInMs: Long = 0,
    /** That stand-in target, set when [standInMs] is above zero. */
    val standInTarget: Target.Power? = null,
) {
    /**
     * Which target the block counts as having had, for the record: the stand-in when more than half of the measured time was held against it, else the
     * planned (heart rate) target. A block with both has one time on target: the time in range under whichever target applied at each moment.
     */
    val standInDominant: Boolean get() = standInTarget != null && standInMs * 2 > measuredMs

    /** Fraction 0..1 of the measured time that was in range; null if nothing was measured. */
    val fractionInRange: Double? get() = if (measuredMs > 0) inRangeMs.toDouble() / measuredMs else null
}

/** Smoothed live values (rolling average over the smoothing window). */
data class LiveValues(
    val powerW: Double?,
    val splitSec: Double?,
    val spm: Double?,
    val heartRate: Double?,
    /** Metres rowed in the whole session, computed from watts (never the machine's distance); null before there was any power. */
    val distanceM: Double?,
)

data class WorkoutState(
    val status: RunStatus,
    /** Index of the current block; the last block when finished. */
    val blockIndex: Int,
    val block: Block,
    val nextBlock: Block?,
    val blockElapsedMs: Long,
    val blockRemainingMs: Long,
    val totalElapsedMs: Long,
    val totalRemainingMs: Long,
    val totalDurationMs: Long,
    val live: LiveValues,
    /** Compliance for the block's target; null when the block has no target. */
    val target: TargetState?,
    /** Compliance for the block's SPM range; null when the block has none. */
    val spm: TargetState?,
    /** Heart rate zone 1..5 of the smoothed heart rate; null without heart rate. */
    val hrZone: Int?,
    val blockResults: List<BlockResult>,
    /** Metres rowed in a distance block; null for a time-based block. */
    val blockDistanceM: Double? = null,
    /** Length of a distance block in metres; null for a time-based block. */
    val blockTargetM: Int? = null,
    /** True when [totalRemainingMs] and [totalDurationMs] are estimates (a distance block is still part of the workout). */
    val totalEstimated: Boolean = false,
    /** The block is a heart rate block held against the power that stands in for it (the rower has no heart rate): [block] and [target] already say so. */
    val onStandIn: Boolean = false,
) {
    /** Remaining seconds of the block, rounded up (what a countdown shows). */
    val blockRemainingSecCeil: Int get() = ((blockRemainingMs + 999) / 1000).toInt()
    /** Whole metres left in a distance block, rounded up (what the big countdown shows); null for a time-based block. */
    val blockRemainingM: Int? get() = blockTargetM?.let { ceil(it - (blockDistanceM ?: 0.0) - 1e-6).toInt().coerceIn(0, it) }

    /** Fraction 0..1 of the current block that is done (by metres in a distance block, by time otherwise). */
    val blockFraction: Float
        get() {
            val target = blockTargetM
            if (target != null) return ((blockDistanceM ?: 0.0) / target).toFloat().coerceIn(0f, 1f)
            val total = blockElapsedMs + blockRemainingMs
            return if (total > 0) blockElapsedMs.toFloat() / total else 0f
        }

    val isFinished: Boolean get() = status == RunStatus.FINISHED
}
