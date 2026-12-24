package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.workout.TimedSeries
import kotlin.math.abs

enum class RampResultStatus { OK, LESS_RELIABLE, NO_RESULT }

enum class RampReason { TOO_SHORT, SHORT, LONG, PACTUAL_BELOW_TARGET, DATA_GAP, NO_DATA, LINK_LOST }

/**
 * Outcome of a ramp test. [ftpW] is set unless the status is [RampResultStatus.NO_RESULT]; [needsConfirmation] = more than 20 % from the known FTP.
 * Nothing is saved automatically.
 */
data class RampResult(
    val status: RampResultStatus,
    val reasons: List<RampReason>,
    val rampSec: Int,
    val ptargetW: Double?,
    val pactualW: Double?,
    val mmpW: Double?,
    val ftpW: Int?,
    val needsConfirmation: Boolean,
) {
    val lessReliable: Boolean get() = status == RampResultStatus.LESS_RELIABLE
}

object RampResultCalc {
    /** FTP from the maximal minute power: round(0.75 x MMP). */
    fun ftpFromMmp(mmpW: Double): Int = roundHalfUpInt(mmpW * RampTestConfig.FTP_FACTOR)

    /**
     * Ptarget = target of the last completed step + step size x (seconds in the unfinished step / step length).
     * [rampMs] is the time from the start of the ramp to its end.
     */
    fun ptarget(setup: RampSetup, rampMs: Long): Double {
        val stepMs = setup.scheme.stepMs
        val completed = (rampMs / stepMs).toInt()
        val frac = (rampMs % stepMs).toDouble() / stepMs
        val lastCompleted = setup.startW + (completed - 1) * setup.scheme.stepW
        return lastCompleted + setup.scheme.stepW * frac
    }

    /** The best rolling 60 s average power inside the ramp, and the longest data gap (seconds) inside that window; null when no window qualifies. */
    fun bestMinute(series: TimedSeries, startMs: Long, endMs: Long): Pair<Double, Int>? {
        val seconds = ((endMs - startMs) / 1000).toInt()
        val w = RampTestConfig.BEST_WINDOW_SEC
        if (seconds < w) return null
        // one value per second of the ramp (null = gap)
        val grid = Array(seconds) { sec -> series.valueAt(startMs + sec * 1000L + 500, RampTestConfig.MAX_HOLD_MS) }
        var best: Double? = null
        var bestFrom = 0
        for (from in 0..seconds - w) {
            var sum = 0.0
            var n = 0
            for (i in from until from + w) grid[i]?.let { sum += it; n++ }
            if (n < w * RampTestConfig.BEST_WINDOW_MIN_COVERAGE) continue
            val mean = sum / n
            if (best == null || mean > best) { best = mean; bestFrom = from }
        }
        val b = best ?: return null
        var gap = 0
        var run = 0
        for (i in bestFrom until bestFrom + w) { if (grid[i] == null) { run++; gap = maxOf(gap, run) } else run = 0 }
        return b to gap
    }

    fun compute(setup: RampSetup, startMs: Long, endMs: Long, series: TimedSeries, knownFtpW: Int?): RampResult {
        val rampMs = (endMs - startMs).coerceAtLeast(0)
        val rampSec = (rampMs / 1000).toInt()
        val none = { reason: RampReason -> RampResult(RampResultStatus.NO_RESULT, listOf(reason), rampSec, null, null, null, null, false) }
        if (rampSec < RampTestConfig.MIN_VALID_RAMP_SEC) return none(RampReason.TOO_SHORT)
        val ptarget = ptarget(setup, rampMs)
        val (pactual, gap) = bestMinute(series, startMs, endMs) ?: return none(RampReason.NO_DATA)
        if (gap > RampTestConfig.MAX_GAP_IN_BEST_WINDOW_SEC) return none(RampReason.DATA_GAP)
        val mmp = minOf(ptarget, pactual)
        val ftp = ftpFromMmp(mmp)
        val reasons = buildList {
            if (rampSec < RampTestConfig.LESS_RELIABLE_UNTIL_SEC) add(RampReason.SHORT)
            if (rampSec > RampTestConfig.LESS_RELIABLE_OVER_SEC) add(RampReason.LONG)
            if (pactual < ptarget * (1 - RampTestConfig.PACTUAL_SHORTFALL)) add(RampReason.PACTUAL_BELOW_TARGET)
        }
        return RampResult(
            if (reasons.isEmpty()) RampResultStatus.OK else RampResultStatus.LESS_RELIABLE, reasons, rampSec, ptarget, pactual, mmp, ftp,
            needsConfirmation(ftp, knownFtpW),
        )
    }

    /** More than 20 % away from the known FTP: the user must confirm before saving. */
    fun needsConfirmation(candidateW: Int, knownFtpW: Int?): Boolean = knownFtpW != null && knownFtpW > 0 && abs(candidateW - knownFtpW).toDouble() / knownFtpW > RampTestConfig.CONFIRM_DEVIATION
}
