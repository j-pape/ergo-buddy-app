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

/** Who an FTP test suits best. */
enum class FtpTestAudience { BEGINNERS, GOOD_ROWERS, PROS }

/** The result of an FTP test (protocol A: 20 minutes all-out; the 2 x 8 minute test gives the mean of its two blocks). */
data class FtpTestResult(val avgPowerW: Double, val ftpW: Int)

object FtpTest {
    /** The ramp test: since phase 2f the default FTP test. */
    const val RAMP_ID = "ramp-test"

    /** The 20 minute test (protocol A), kept as the second option. */
    const val TWENTY_MIN_ID = "ftp-test-20"

    /** The 2 x 8 minute test: two all-out blocks of 8 minutes with an easy ten minutes between them. */
    const val EIGHT_MIN_ID = "ftp-test-8"

    /** The workout every "FTP-test doen" starts: the ramp test. */
    const val WORKOUT_ID = RAMP_ID

    /** The three tests in the order the app offers them: the ramp test first, as the default. */
    val CHOICE = listOf(RAMP_ID, EIGHT_MIN_ID, TWENTY_MIN_ID)

    /** Who a test suits best: beginners the ramp test, good rowers the 2 x 8 minute test, pros the 20 minute test; null for any other workout. */
    fun audience(workoutId: String?): FtpTestAudience? = when (workoutId) {
        RAMP_ID -> FtpTestAudience.BEGINNERS
        EIGHT_MIN_ID -> FtpTestAudience.GOOD_ROWERS
        TWENTY_MIN_ID -> FtpTestAudience.PROS
        else -> null
    }

    fun isTest(workoutId: String?): Boolean = workoutId == RAMP_ID || workoutId == TWENTY_MIN_ID || workoutId == EIGHT_MIN_ID

    /** Factor of protocol A: FTP = average power of the 20 minutes x 0.95. */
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

/**
 * The 2 x 8 minute FTP test: FTP = the mean of the average powers of the two blocks x 0.90. The factors come from cycling, so for rowing the result is an estimate.
 * Both blocks must be valid: at least 90 percent of the 8 minutes with power; with one block missing or too short there is no result (never a guess from one block).
 */
object FtpTest8 {
    /** Planned length of a test block, seconds. */
    const val BLOCK_SEC = 8 * 60

    /** A block shorter than this (seconds) is not accepted: 90 percent of 8 minutes. */
    const val MIN_VALID_SEC = 432

    /** Factor of the test: FTP = mean of the two block averages x 0.90. */
    const val FACTOR = 0.90
    private const val FACTOR_PERCENT = 90 // computed as x * 90 / 100, as in [FtpTest.evaluate]

    /** One test block as it was rowed: its length in seconds and its average power (null without power). */
    data class Block(val durationSec: Int, val avgPowerW: Double?) {
        /** The block counts: long enough, with power. */
        val valid: Boolean get() = durationSec >= MIN_VALID_SEC && avgPowerW != null && avgPowerW > 0.0
    }

    /** FTP from the two blocks; null unless both are valid. [FtpTestResult.avgPowerW] is the mean of the two averages. */
    fun evaluate(first: Block, second: Block?): FtpTestResult? {
        if (second == null || !first.valid || !second.valid) return null
        val mean = (first.avgPowerW!! + second.avgPowerW!!) / 2.0
        val ftp = roundHalfUpInt(mean * FACTOR_PERCENT / 100.0)
        if (ftp <= 0) return null
        return FtpTestResult(mean, ftp)
    }

    /**
     * How the second block compares with the first in whole percent of power: negative = lower, positive = higher, 0 = about equal (it rounds to nothing). Null when a
     * block has no power.
     */
    fun comparison(first: Double?, second: Double?): Int? {
        if (first == null || second == null || first <= 0.0) return null
        return roundHalfUpInt((second - first) * 100.0 / first)
    }
}
