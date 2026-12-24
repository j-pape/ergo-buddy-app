package nl.ergobuddy.core.fitness

/** Watts at the reference heart rate at one moment. */
data class TrendPoint(val timeMs: Long, val watts: Double)

/**
 * The data of the trend chart.
 *
 * @property referenceHr the heart rate all watt values are given at
 * @property points one per measured workout of the current series (dots)
 * @property line the calm trend line, one list per unbroken stretch; a longer silence ([FitnessConfig.TREND_GAP_DAYS]) is never bridged
 * @property baselineW / [recentW] the two averages of the comparison, only once there is one
 * @property noRecentMeasurements the newest measurement is older than [FitnessConfig.NO_RECENT_AFTER_DAYS]
 */
data class FitnessTrend(
    val referenceHr: Int?,
    val points: List<TrendPoint>,
    val line: List<List<TrendPoint>>,
    val baselineW: Double?,
    val recentW: Double?,
    val lastMeasurementMs: Long?,
    val noRecentMeasurements: Boolean,
)

object FitnessTrends {
    fun build(
        measurements: List<FitnessMeasurement>,
        restingHr: Int?,
        nowMs: Long,
        sinceMs: Long? = null,
    ): FitnessTrend {
        val series = FitnessComparer.currentSeries(measurements).filter { fitnessIndex(it, restingHr) != null }
        val comparison = FitnessComparer.compare(measurements, restingHr, sinceMs) as? FitnessComparison.Compared
        // right after a test there is nothing after it yet: keep showing the earlier dots at their own reference
        val referenceHr = FitnessComparer.referenceHr(FitnessComparer.comparisonMeasurements(measurements, sinceMs))
            ?: FitnessComparer.referenceHr(series)
        val points = if (referenceHr == null) {
            emptyList()
        } else {
            series.map { TrendPoint(it.timeMs, fitnessIndex(it, restingHr)!! * (referenceHr - hr0(restingHr))) }
        }
        val last = points.lastOrNull()?.timeMs
        return FitnessTrend(
            referenceHr = referenceHr,
            points = points,
            line = stretches(points).filter { it.size > 1 }.map(::smooth),
            baselineW = comparison?.baselineW,
            recentW = comparison?.recentW,
            lastMeasurementMs = last,
            noRecentMeasurements = last != null && nowMs - last > FitnessConfig.NO_RECENT_AFTER_DAYS * FitnessConfig.DAY_MS,
        )
    }

    private fun stretches(points: List<TrendPoint>): List<List<TrendPoint>> {
        val result = mutableListOf<MutableList<TrendPoint>>()
        for (p in points) {
            val current = result.lastOrNull()
            if (current == null || p.timeMs - current.last().timeMs > FitnessConfig.TREND_GAP_DAYS * FitnessConfig.DAY_MS) {
                result += mutableListOf(p)
            } else {
                current += p
            }
        }
        return result
    }

    private fun smooth(stretch: List<TrendPoint>): List<TrendPoint> = stretch.mapIndexed { i, p ->
        val from = maxOf(0, i - FitnessConfig.TREND_POINTS_BEFORE)
        val to = minOf(stretch.size, i + FitnessConfig.TREND_POINTS_AFTER + 1)
        TrendPoint(p.timeMs, stretch.subList(from, to).sumOf { it.watts } / (to - from))
    }
}
