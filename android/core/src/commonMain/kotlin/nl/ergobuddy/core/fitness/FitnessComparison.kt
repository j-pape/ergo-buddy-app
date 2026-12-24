package nl.ergobuddy.core.fitness

import nl.ergobuddy.core.profile.roundToMultiple
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** The thresholds of a comparison. The defaults are the method in use; other values are only used to study it (the simulation). */
data class ChangeThresholds(
    val upMinChange: Double = FitnessConfig.UP_MIN_CHANGE,
    val upSeFactor: Double = FitnessConfig.UP_SE_FACTOR,
    val upConsecutive: Int = FitnessConfig.UP_CONSECUTIVE,
    val downMinChange: Double = FitnessConfig.DOWN_MIN_CHANGE,
    val downSeFactor: Double = FitnessConfig.DOWN_SE_FACTOR,
    val downConsecutive: Int = FitnessConfig.DOWN_CONSECUTIVE,
    val baselineCount: Int = FitnessConfig.BASELINE_COUNT,
    val recentCount: Int = FitnessConfig.RECENT_COUNT,
)

/** HR0 of the index; the same for every measurement of one comparison because it is applied at evaluation time. */
fun hr0(restingHr: Int?): Int =
    if (restingHr != null) restingHr + FitnessConfig.HR0_ABOVE_RESTING_BPM else FitnessConfig.HR0_WITHOUT_RESTING_BPM

/** E = W / (HR - HR0): watts per beat above HR0. Null when the heart rate is not above HR0 (nonsense data, e.g. a very high resting value). */
fun fitnessIndex(measurement: FitnessMeasurement, restingHr: Int?): Double? {
    val beats = measurement.avgHeartRate - hr0(restingHr)
    return if (beats > 0) measurement.avgPowerW / beats else null
}

enum class FitnessVerdict { NO_CHANGE, BETTER, LOWER }

/** Why there is no verdict yet. */
enum class NotComparableReason {
    /** Fewer than baseline + recent measurements; `stillNeeded` says how many. */
    TOO_FEW_MEASUREMENTS,
    /** The recent measurements lie within fewer than 10 days. */
    RECENT_TOO_CLOSE_TOGETHER,
    /** The recent measurements are spread over more than 28 days. */
    RECENT_TOO_SPREAD_OUT,
    /** The middles of the two periods are less than 14 days apart. */
    PERIODS_TOO_CLOSE,
    /** The two periods were rowed at too different an intensity. */
    INTENSITY_DIFFERS,
}

sealed interface FitnessComparison {
    /**
     * @property collected usable measurements since the last test or typed in FTP (or machine / heart rate source change)
     * @property needed the number needed for a first comparison
     * @property stillNeeded `needed - collected`, never negative; 0 when a condition on spread or intensity is the reason
     */
    data class NotEnoughData(val reason: NotComparableReason, val collected: Int, val needed: Int) : FitnessComparison {
        val stillNeeded: Int get() = max(0, needed - collected)
    }

    /**
     * @property change relative change of the index, 0.05 = 5 % more watts per beat above HR0
     * @property standardError standard error of [change]
     * @property referenceHr the heart rate both watt values are given at
     */
    data class Compared(
        val verdict: FitnessVerdict,
        val change: Double,
        val standardError: Double,
        val referenceHr: Int,
        val baselineW: Double,
        val recentW: Double,
    ) : FitnessComparison
}

/**
 * Compares the first measurements after the last test or typed in FTP (the baseline; it does not move when more arrive) with the last ones.
 * Pure: the result follows from the stored measurements alone, so nothing about a comparison has to be saved.
 */
object FitnessComparer {
    /**
     * @param measurements all stored measurements, any order
     * @param restingHr resting heart rate of the profile, or null
     * @param sinceMs [TestAdviceState.comparisonSinceMs]; only later measurements are compared (null = all)
     */
    fun compare(
        measurements: List<FitnessMeasurement>,
        restingHr: Int?,
        sinceMs: Long? = null,
        thresholds: ChangeThresholds = ChangeThresholds(),
    ): FitnessComparison {
        val epoch = comparisonMeasurements(measurements, sinceMs, thresholds).filter { fitnessIndex(it, restingHr) != null }
        val latest = compareAll(epoch, restingHr, thresholds)
        if (latest !is Step.Result) return (latest as Step.Missing).data
        val verdict = when {
            latest.direction == FitnessVerdict.NO_CHANGE -> FitnessVerdict.NO_CHANGE
            else -> {
                val inARow = if (latest.direction == FitnessVerdict.BETTER) thresholds.upConsecutive else thresholds.downConsecutive
                val confirmed = (1 until inARow).all { back ->
                    (compareAll(epoch.dropLast(back), restingHr, thresholds) as? Step.Result)?.direction == latest.direction
                }
                if (confirmed) latest.direction else FitnessVerdict.NO_CHANGE
            }
        }
        return latest.compared.copy(verdict = verdict)
    }

    /** The series of the newest measurement: the unbroken run with the same machine and heart rate source. Series are never mixed. */
    fun currentSeries(measurements: List<FitnessMeasurement>): List<FitnessMeasurement> {
        val sorted = measurements.sortedBy { it.timeMs }
        val last = sorted.lastOrNull() ?: return emptyList()
        return sorted.takeLastWhile { it.machine == last.machine && it.heartRateSource == last.heartRateSource }
    }

    /**
     * The measurements that take part in the comparison: the current series after [sinceMs], without those whose stroke rate is far from normal
     * (normal = median of the first baseline-size stroke rates).
     */
    fun comparisonMeasurements(
        measurements: List<FitnessMeasurement>,
        sinceMs: Long? = null,
        thresholds: ChangeThresholds = ChangeThresholds(),
    ): List<FitnessMeasurement> {
        val series = currentSeries(measurements).filter { sinceMs == null || it.timeMs > sinceMs }
        val rates = series.mapNotNull { it.avgSpm }.take(thresholds.baselineCount)
        if (rates.isEmpty()) return series
        val normal = median(rates)
        return series.filter { it.avgSpm == null || abs(it.avgSpm - normal) <= FitnessConfig.MAX_SPM_DIFFERENCE }
    }

    /** The heart rate the screens compare at: the mean of the baseline, rounded to 5 bpm. Null without measurements. */
    fun referenceHr(comparisonMeasurements: List<FitnessMeasurement>, baselineCount: Int = FitnessConfig.BASELINE_COUNT): Int? {
        val base = comparisonMeasurements.take(baselineCount)
        if (base.isEmpty()) return null
        return roundToMultiple(base.sumOf { it.avgHeartRate } / base.size, FitnessConfig.REFERENCE_HR_ROUND_BPM)
    }

    private sealed interface Step {
        data class Missing(val data: FitnessComparison.NotEnoughData) : Step
        data class Result(val compared: FitnessComparison.Compared, val direction: FitnessVerdict) : Step
    }

    private fun compareAll(epoch: List<FitnessMeasurement>, restingHr: Int?, t: ChangeThresholds): Step {
        val needed = t.baselineCount + t.recentCount
        fun missing(reason: NotComparableReason) = Step.Missing(FitnessComparison.NotEnoughData(reason, epoch.size, needed))
        if (epoch.size < needed) return missing(NotComparableReason.TOO_FEW_MEASUREMENTS)
        val base = epoch.take(t.baselineCount)
        val recent = epoch.takeLast(t.recentCount)
        val span = recent.last().timeMs - recent.first().timeMs
        if (span < FitnessConfig.RECENT_MIN_SPAN_DAYS * FitnessConfig.DAY_MS) return missing(NotComparableReason.RECENT_TOO_CLOSE_TOGETHER)
        if (span > FitnessConfig.RECENT_MAX_SPAN_DAYS * FitnessConfig.DAY_MS) return missing(NotComparableReason.RECENT_TOO_SPREAD_OUT)
        val distance = median(recent.map { it.timeMs.toDouble() }) - median(base.map { it.timeMs.toDouble() })
        if (distance < FitnessConfig.MIN_MIDDLE_DISTANCE_DAYS * FitnessConfig.DAY_MS) return missing(NotComparableReason.PERIODS_TOO_CLOSE)
        val intensity = abs(recent.sumOf { it.ftpFraction } / recent.size - base.sumOf { it.ftpFraction } / base.size)
        if (intensity > FitnessConfig.MAX_INTENSITY_DIFFERENCE) return missing(NotComparableReason.INTENSITY_DIFFERS)

        val b = base.map { fitnessIndex(it, restingHr)!! }
        val r = recent.map { fitnessIndex(it, restingHr)!! }
        val meanB = b.average()
        val meanR = r.average()
        val change = meanR / meanB - 1
        val se = sqrt(variance(b) / b.size + variance(r) / r.size) / meanB
        val direction = when {
            change >= max(t.upMinChange, t.upSeFactor * se) -> FitnessVerdict.BETTER
            -change >= max(t.downMinChange, t.downSeFactor * se) -> FitnessVerdict.LOWER
            else -> FitnessVerdict.NO_CHANGE
        }
        val refHr = referenceHr(epoch, t.baselineCount)!!
        val beats = refHr - hr0(restingHr)
        return Step.Result(
            FitnessComparison.Compared(FitnessVerdict.NO_CHANGE, change, se, refHr, meanB * beats, meanR * beats),
            direction,
        )
    }

    private fun variance(x: List<Double>): Double {
        if (x.size < 2) return 0.0
        val mean = x.average()
        return x.sumOf { (it - mean) * (it - mean) } / (x.size - 1)
    }

    private fun median(x: List<Double>): Double {
        val s = x.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}
