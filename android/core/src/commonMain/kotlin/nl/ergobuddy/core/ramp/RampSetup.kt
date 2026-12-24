package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.workout.TimedSeries
import kotlin.math.floor

/** Step size in watts and step length in seconds. */
data class StepScheme(val stepW: Int, val stepSec: Int) {
    init {
        require(stepW > 0 && stepSec > 0) { "Invalid step scheme $stepW W per $stepSec s" }
    }

    val stepMs: Long get() = stepSec * 1000L

    companion object {
        /** The scheme for an FTP guess: below 100 W 5 W per 60 s, 100-239 W 10 W per 60 s, from 240 W 10 W per 30 s. */
        fun forGuess(guessW: Double): StepScheme = when {
            guessW < RampTestConfig.SMALL_STEP_BELOW_GUESS_W -> StepScheme(RampTestConfig.SMALL_STEP_W, RampTestConfig.SLOW_STEP_SEC)
            guessW < RampTestConfig.FAST_STEP_FROM_GUESS_W -> StepScheme(RampTestConfig.NORMAL_STEP_W, RampTestConfig.SLOW_STEP_SEC)
            else -> StepScheme(RampTestConfig.NORMAL_STEP_W, RampTestConfig.FAST_STEP_SEC)
        }
    }
}

/** Where the ramp starts and how it climbs. [peasyW] is null when the warm-up gave no usable value. */
data class RampSetup(val startW: Int, val scheme: StepScheme, val peasyW: Double?, val guessW: Double) {
    fun targetW(step: Int): Int = startW + step * scheme.stepW

    companion object {
        private fun roundDown(w: Double): Int = (floor(w / RampTestConfig.START_ROUND_DOWN_W) * RampTestConfig.START_ROUND_DOWN_W).toInt()

        private fun clampStart(w: Int) = w.coerceIn(RampTestConfig.START_MIN_W, RampTestConfig.START_MAX_W)

        /**
         * Start power and step scheme at the end of the warm-up. guess = known FTP, else Peasy / 0.65 (else the estimated FTP).
         * start = 0.75 x Peasy, or 0.50 x known FTP if that is lower; rounded down to 10 W and clamped to 30..200 W.
         * Without a usable Peasy: 50 % of the known or estimated FTP. A [previousScheme] (retest) replaces the scheme from the guess.
         */
        fun compute(peasyW: Double?, knownFtpW: Int?, estimatedFtpW: Int, previousScheme: StepScheme? = null): RampSetup {
            val peasy = peasyW?.takeIf { it >= RampTestConfig.PEASY_MIN_W }
            val guess = knownFtpW?.toDouble() ?: peasy?.let { it / RampTestConfig.PEASY_FRACTION_OF_FTP } ?: estimatedFtpW.toDouble()
            val scheme = previousScheme ?: StepScheme.forGuess(guess)
            val start = if (peasy == null) {
                roundDown((knownFtpW ?: estimatedFtpW) * RampTestConfig.FALLBACK_START_FRACTION_OF_FTP)
            } else {
                val fromPeasy = peasy * RampTestConfig.START_FRACTION_OF_PEASY
                val fromFtp = knownFtpW?.let { it * RampTestConfig.START_FRACTION_OF_KNOWN_FTP }
                roundDown(if (fromFtp != null) minOf(fromPeasy, fromFtp) else fromPeasy)
            }
            return RampSetup(clampStart(start), scheme, peasy, guess)
        }

        /** Peasy from the warm-up power series (timestamps = warm-up time in ms): the mean of 6:00-8:00, null with too little data. */
        fun peasyOf(series: TimedSeries): Double? {
            val m = series.meanOver(RampTestConfig.PEASY_FROM_SEC * 1000L, RampTestConfig.PEASY_TO_SEC * 1000L, RampTestConfig.MAX_HOLD_MS)
            return m.mean?.takeIf { m.coveredMs >= RampTestConfig.PEASY_MIN_COVERAGE_MS && it >= RampTestConfig.PEASY_MIN_W }
        }
    }
}
