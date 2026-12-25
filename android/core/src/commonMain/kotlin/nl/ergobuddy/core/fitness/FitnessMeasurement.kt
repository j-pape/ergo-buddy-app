package nl.ergobuddy.core.fitness

import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.TimedSeries
import kotlin.math.abs

/** Where the heart rate of a workout came from. [ERGOMETER] = relayed by the rowing machine (which got it from a strap paired to it). */
enum class HeartRateSource { STRAP, ERGOMETER, NONE }

/** One sample of a workout; [tSec] is the workout clock (it stands still during a pause). A missing value is null. */
data class FitnessSample(val tSec: Int, val powerW: Double?, val heartRate: Double?, val spm: Double? = null)

/**
 * A block as it was rowed: [startSec] (inclusive) to [endSec] (exclusive) on the workout clock. [paused]: the clock was stopped at least once inside
 * the block (automatic pause, manual pause); the clock itself cannot show this, so the caller has to say it.
 */
data class FitnessBlock(val kind: BlockKind, val startSec: Int, val endSec: Int, val paused: Boolean = false)

/**
 * Everything needed to measure one workout.
 *
 * @property machine stable identifier of the rowing machine (kind or address); measurements of different machines are never compared
 * @property ftpW the FTP the workout was done with
 * @property ftpTest the workout was an FTP test; needed because the steps of the ramp test are ordinary interval blocks
 */
data class FitnessWorkout(
    val startedAtMs: Long,
    val machine: String,
    val heartRateSource: HeartRateSource,
    val demo: Boolean,
    val ftpW: Int,
    val maxHr: Int?,
    val restingHr: Int?,
    val blocks: List<FitnessBlock>,
    val samples: List<FitnessSample>,
    val ftpTest: Boolean = false,
)

/** One measurement: the means of the measured window of one block. The index is computed later, from these raw values. */
data class FitnessMeasurement(
    val timeMs: Long,
    val machine: String,
    val heartRateSource: HeartRateSource,
    val avgPowerW: Double,
    val avgHeartRate: Double,
    val avgSpm: Double?,
    /** The FTP at the time of the workout, for the intensity condition. */
    val ftpW: Int,
    val blockIndex: Int = 0,
) {
    val ftpFraction: Double get() = avgPowerW / ftpW
}

/** Why a whole workout cannot give a measurement. */
enum class WorkoutRejection { DEMO, TEST_WORKOUT, NO_HEART_RATE_SOURCE, NO_MAX_HEART_RATE, NO_FTP }

/** Why a block does not count (the first failing rule in this order), for the honest text at the chart. */
enum class BlockRejection {
    /** Warm-up, rest, cool-down or test block. */
    NOT_A_WORK_BLOCK,
    TOO_SHORT,
    NOT_ENOUGH_WARMUP,
    HARD_EFFORT_BEFORE,
    PAUSED,
    HEART_RATE_GAPS,
    POWER_GAPS,
    UNEVEN_POWER,
    POWER_TOO_LOW,
    POWER_TOO_HIGH,
    HEART_RATE_TOO_LOW,
    HEART_RATE_TOO_HIGH,
}

/** The verdict on one block; [rejection] null = this block was used. */
data class BlockOutcome(val blockIndex: Int, val rejection: BlockRejection?)

/**
 * @property measurement the measurement of the first qualifying block, or null
 * @property workoutRejection set when no block was looked at
 * @property blocks the verdicts up to and including the used block (later blocks are not judged)
 */
data class MeasurementResult(
    val measurement: FitnessMeasurement?,
    val workoutRejection: WorkoutRejection?,
    val blocks: List<BlockOutcome>,
)

/** Turns a workout into at most one measurement, following fixed inclusion rules. Pure and deterministic. */
object FitnessMeasurer {
    fun measure(workout: FitnessWorkout): MeasurementResult {
        workoutRejection(workout)?.let { return MeasurementResult(null, it, emptyList()) }
        val power = series(workout.samples) { it.powerW }
        val heart = series(workout.samples) { it.heartRate }
        val spm = series(workout.samples) { it.spm }
        val outcomes = mutableListOf<BlockOutcome>()
        var warmupSec = 0
        var hardBefore = false
        for ((i, block) in workout.blocks.withIndex()) {
            val from = (block.startSec + FitnessConfig.WINDOW_FROM_SEC) * 1000L
            val to = minOf(block.startSec + FitnessConfig.WINDOW_TO_SEC, block.endSec) * 1000L
            val p = power.meanOver(from, to, FitnessConfig.MAX_HOLD_MS)
            val h = heart.meanOver(from, to, FitnessConfig.MAX_HOLD_MS)
            val rejection = when {
                block.kind != BlockKind.INTERVAL && block.kind != BlockKind.FREE -> BlockRejection.NOT_A_WORK_BLOCK
                block.endSec - block.startSec < FitnessConfig.MIN_BLOCK_SEC -> BlockRejection.TOO_SHORT
                warmupSec < FitnessConfig.MIN_WARMUP_SEC -> BlockRejection.NOT_ENOUGH_WARMUP
                hardBefore -> BlockRejection.HARD_EFFORT_BEFORE
                block.paused -> BlockRejection.PAUSED
                h.coveredMs < FitnessConfig.MIN_HR_COVERAGE * (to - from) -> BlockRejection.HEART_RATE_GAPS
                p.coveredMs < FitnessConfig.MIN_POWER_COVERAGE * (to - from) -> BlockRejection.POWER_GAPS
                !isEven(power, from, to, p.mean!!) -> BlockRejection.UNEVEN_POWER
                else -> intensityRejection(p.mean, h.mean!!, workout.ftpW, workout.maxHr!!)
            }
            outcomes += BlockOutcome(i, rejection)
            if (rejection == null) {
                val measurement = FitnessMeasurement(
                    timeMs = workout.startedAtMs,
                    machine = workout.machine,
                    heartRateSource = workout.heartRateSource,
                    avgPowerW = p.mean!!,
                    avgHeartRate = h.mean!!,
                    avgSpm = spm.meanOver(from, to, FitnessConfig.MAX_HOLD_MS).mean,
                    ftpW = workout.ftpW,
                    blockIndex = i,
                )
                return MeasurementResult(measurement, null, outcomes)
            }
            warmupSec += warmupContribution(block, power)
            val whole = power.meanOver(block.startSec * 1000L, block.endSec * 1000L, FitnessConfig.MAX_HOLD_MS).mean
            if (whole != null && whole >= FitnessConfig.HARD_EFFORT_FTP_FRACTION * workout.ftpW) hardBefore = true
        }
        return MeasurementResult(null, null, outcomes)
    }

    /**
     * What a finished block adds to the warm-up of the blocks after it: a warm-up block its length (as it always did), a rest nothing, any other block
     * the seconds in which was rowed (a pause, a part missed by joining a group late or standing still does not count).
     */
    private fun warmupContribution(block: FitnessBlock, power: TimedSeries): Int = when (block.kind) {
        BlockKind.WARMUP -> block.endSec - block.startSec
        BlockKind.REST -> 0
        else -> (block.startSec until block.endSec).count { t ->
            val w = power.valueAt(t * 1000L, FitnessConfig.MAX_HOLD_MS)
            w != null && w > FitnessConfig.ROWING_MIN_POWER_W
        }
    }

    /** The intensity rules on the means of a window; null = inside all bounds. */
    fun intensityRejection(avgPowerW: Double, avgHeartRate: Double, ftpW: Int, maxHr: Int): BlockRejection? = when {
        avgPowerW < FitnessConfig.MIN_FTP_FRACTION * ftpW -> BlockRejection.POWER_TOO_LOW
        avgPowerW > FitnessConfig.MAX_FTP_FRACTION * ftpW -> BlockRejection.POWER_TOO_HIGH
        avgHeartRate < FitnessConfig.MIN_MAX_HR_FRACTION * maxHr -> BlockRejection.HEART_RATE_TOO_LOW
        avgHeartRate > FitnessConfig.MAX_MAX_HR_FRACTION * maxHr -> BlockRejection.HEART_RATE_TOO_HIGH
        else -> null
    }

    private fun workoutRejection(w: FitnessWorkout): WorkoutRejection? = when {
        w.demo -> WorkoutRejection.DEMO
        w.ftpTest || w.blocks.any { it.kind == BlockKind.TEST } -> WorkoutRejection.TEST_WORKOUT
        w.heartRateSource == HeartRateSource.NONE -> WorkoutRejection.NO_HEART_RATE_SOURCE
        w.maxHr == null -> WorkoutRejection.NO_MAX_HEART_RATE
        w.ftpW <= 0 -> WorkoutRejection.NO_FTP
        else -> null
    }

    private fun series(samples: List<FitnessSample>, value: (FitnessSample) -> Double?): TimedSeries {
        val series = TimedSeries()
        for (s in samples.sortedBy { it.tSec }) value(s)?.let { series.add(s.tSec * 1000L, it) }
        return series
    }

    private fun isEven(power: TimedSeries, fromMs: Long, toMs: Long, mean: Double): Boolean {
        val stretch = FitnessConfig.EVEN_STRETCH_SEC * 1000L
        var start = fromMs
        while (start + stretch <= toMs) {
            val part = power.meanOver(start, start + stretch, FitnessConfig.MAX_HOLD_MS).mean ?: return false
            if (abs(part - mean) > FitnessConfig.MAX_POWER_DEVIATION * mean) return false
            start += stretch
        }
        return true
    }
}
