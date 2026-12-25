package nl.ergobuddy.core.workout

import nl.ergobuddy.core.profile.roundToMultiple
import nl.ergobuddy.core.workout.library.TargetSpec

/**
 * The power that stands in for a heart rate target when a rower has no heart rate: a range of percent of the user's own FTP that goes with the zone
 * or the percentage of maximum heart rate. One table for the whole app. It is not the estimate of a workout's duration and load: those use the midpoints
 * in `ExchangeWorkout.kt` and the plan catalogue, which stay as they are (the website holds the same figures).
 */
object HeartRateStandIn {
    /** Percent of FTP per heart rate zone 1..5 (index 0..4). */
    val ZONE_PCT: List<IntRange> = listOf(45..55, 55..75, 76..88, 92..102, 106..118)

    /** The narrowest stand-in range for a percentage of maximum heart rate, in percent of FTP: a narrow heart rate range is not a narrow power range. */
    const val MIN_WIDTH_PCT = 10

    private const val WATT_STEP = 5

    /** The stand-in power for [spec] at [ftpW], rounded to 5 W; null for a target that is not a heart rate target. */
    fun power(spec: TargetSpec?, ftpW: Int): Target.Power? {
        val pct = when (spec) {
            is TargetSpec.HeartRateZone -> ZONE_PCT[spec.minZone - 1].first.toDouble() to ZONE_PCT[spec.maxZone - 1].last.toDouble()
            // the midpoint formula of the estimates, for both ends; with a minimum width
            is TargetSpec.HeartRatePctMax -> {
                val lo = pctOfFtp(spec.minPct)
                val hi = pctOfFtp(spec.maxPct)
                if (hi - lo >= MIN_WIDTH_PCT) lo to hi else ((lo + hi) / 2 - MIN_WIDTH_PCT / 2.0) to ((lo + hi) / 2 + MIN_WIDTH_PCT / 2.0)
            }
            else -> return null
        }
        val lo = roundToStep(ftpW * pct.first / 100.0)
        val hi = maxOf(roundToStep(ftpW * pct.second / 100.0), lo + WATT_STEP)
        return Target.Power(lo, hi)
    }

    /** Percent of FTP for a heart rate of [pctMax] percent of maximum: the formula behind the estimates of the website. */
    private fun pctOfFtp(pctMax: Int): Double = maxOf(30.0, 50 + (pctMax - 60) * 5 / 3.0)

    private fun roundToStep(w: Double): Int = roundToMultiple(w, WATT_STEP).coerceAtLeast(WATT_STEP)
}
