package nl.ergobuddy.core.profile

import nl.ergobuddy.core.present.roundHalfUpInt

/** The FTP the app works with: the user's own value, or an estimate ([estimated] = true) shown as "geschat". */
data class EffectiveFtp(val value: Int, val estimated: Boolean) {
    init {
        require(value > 0) { "FTP must be positive" }
    }
}

/** Estimated FTP for a user who has not tested yet. Deliberately cautious; the FTP test replaces it. */
object FtpEstimator {
    const val MIN_W = 80
    const val MAX_W = 300
    private const val REFERENCE_WEIGHT_KG = 75.0
    private const val W_PER_KG_DIFFERENCE = 1.0

    /** Base 150 W (woman 120, unknown 140), plus 1 W per kg above 75 kg (minus per kg below), rounded to 5 W and clamped to 80..300. */
    fun estimate(sex: Sex?, weightKg: Double): Int {
        val base = when (sex) {
            Sex.VROUW -> 120.0
            Sex.ONBEKEND -> 140.0
            Sex.MAN -> 150.0
            null -> 140.0
        }
        val raw = base + (weightKg - REFERENCE_WEIGHT_KG) * W_PER_KG_DIFFERENCE
        return roundToMultiple(raw, 5).coerceIn(MIN_W, MAX_W)
    }
}

/** Rounds [x] half up to a multiple of [step]. */
fun roundToMultiple(x: Double, step: Int): Int = roundHalfUpInt(x / step) * step

/** The result of an FTP test (protocol A: 20 minutes all-out). */
data class FtpTestResult(val avgPowerW: Double, val ftpW: Int)

object FtpTest {
    /** The ramp test: since phase 2f the default FTP test. */
    const val RAMP_ID = "ramp-test"

    /** The 20 minute test (protocol A), kept as the second option. */
    const val TWENTY_MIN_ID = "ftp-test-20"

    /** The workout every "FTP-test doen" starts: the ramp test. */
    const val WORKOUT_ID = RAMP_ID

    fun isTest(workoutId: String?): Boolean = workoutId == RAMP_ID || workoutId == TWENTY_MIN_ID

    /** Factor of protocol A (PLAN.md 5.2): FTP = average power of the 20 minutes x 0.95. */
    const val FACTOR = 0.95
    private const val FACTOR_PERCENT = 95 // computed as x * 95 / 100 so that 210 W gives exactly 199.5, not 199.49999

    /** A test block shorter than this (seconds) is not accepted as a result. 18 of the 20 minutes. */
    const val MIN_VALID_SEC = 18 * 60

    /** FTP from the average power of the test block; null if the block was too short or there was no power. */
    fun evaluate(blockDurationSec: Int, avgPowerW: Double?): FtpTestResult? {
        if (avgPowerW == null || avgPowerW <= 0.0) return null
        if (blockDurationSec < MIN_VALID_SEC) return null
        val ftp = roundHalfUpInt(avgPowerW * FACTOR_PERCENT / 100.0)
        if (ftp <= 0) return null
        return FtpTestResult(avgPowerW, ftp)
    }
}
