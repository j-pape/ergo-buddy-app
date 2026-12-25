package nl.ergobuddy.core.fitness

/**
 * Every number of fitness tracking (heart rate against power) in one place.
 * Each constant says whether it comes **from a source** (the research advice) or is **our own
 * assumption** (an interpretation or a gap we filled), or that it is from our simulation or a product decision. No source is a study on rowers that
 * confirms the method: all of them are starting values.
 */
object FitnessConfig {
    // ---- index E = W / (HR - HR0)
    /** HR0 = resting heart rate + this. From a source. */
    const val HR0_ABOVE_RESTING_BPM = 20
    /** HR0 without a known resting heart rate. From a source. */
    const val HR0_WITHOUT_RESTING_BPM = 80

    // ---- which block counts
    /** A work block must have been rowed at least this long. From a source. */
    const val MIN_BLOCK_SEC = 6 * 60
    /** Measured window starts this long after the block start ("minute 3" read as 3:00). From a source; the reading is our own assumption. */
    const val WINDOW_FROM_SEC = 3 * 60
    /** Measured window ends at most this long after the block start. From a source. */
    const val WINDOW_TO_SEC = 10 * 60
    /** Mean power of the window as a share of FTP. From a source. */
    const val MIN_FTP_FRACTION = 0.60
    const val MAX_FTP_FRACTION = 0.95
    /** Mean heart rate of the window as a share of the maximum heart rate. From a source. */
    const val MIN_MAX_HR_FRACTION = 0.70
    const val MAX_MAX_HR_FRACTION = 0.90
    /** Share of the window with heart rate data. From a source. */
    const val MIN_HR_COVERAGE = 0.95
    /** Share of the window with power data. Our own assumption (same as heart rate). */
    const val MIN_POWER_COVERAGE = 0.95
    /** A sample is held for at most this long (the WaterRower reports about every 1.2 s). Our own assumption. */
    const val MAX_HOLD_MS = 3_000L
    /** Evenness: every full stretch of this length ... From a source. */
    const val EVEN_STRETCH_SEC = 30
    /** ... has a mean power within this share of the window mean. From a source; "variation" read this way is our own assumption. */
    const val MAX_POWER_DEVIATION = 0.10
    /**
     * Rowing before the block: the planned (stored) duration of warm-up blocks, plus the seconds actually rowed in every other earlier block that is not
     * a rest (a group workout leaves its warm-up out). From a source; counting rowed work blocks as warm-up is our own assumption.
     */
    const val MIN_WARMUP_SEC = 5 * 60
    /** A second counts as rowed when the power held at that moment (see [MAX_HOLD_MS]) is above this. Our own assumption. */
    const val ROWING_MIN_POWER_W = 20.0
    /** No earlier block with a mean power at or above this share of FTP. From a source. */
    const val HARD_EFFORT_FTP_FRACTION = 1.00

    // ---- comparison
    /** Stroke rate may differ this much from "normal" (median of the first measurements of the comparison). From a source; "normal" is our own. */
    const val MAX_SPM_DIFFERENCE = 4.0
    /** The baseline: the first measurements after the last test (or typed in FTP). From a source. */
    const val BASELINE_COUNT = 6
    /** The recent period: the last measurements. From a source. */
    const val RECENT_COUNT = 5
    /** The recent measurements are spread over at least / at most this many days. From a source. */
    const val RECENT_MIN_SPAN_DAYS = 10
    const val RECENT_MAX_SPAN_DAYS = 28
    /** The middles (median times) of both periods are at least this far apart. From a source; "middle" = median time is our own. */
    const val MIN_MIDDLE_DISTANCE_DAYS = 14
    /** Mean intensity of both periods may differ this much (share of FTP). From a source. */
    const val MAX_INTENSITY_DIFFERENCE = 0.10

    // ---- thresholds
    // Stricter than the research advice (5 % / 2 SE / 2 up, 6 % / 2.5 SE / 3 down): from our own simulation, because of too many false alarms
    // Deliberately stricter: better to miss a small change than to report one that is not there.
    /** Up: change of at least max(this, factor x standard error), this many workouts in a row. From our simulation. */
    const val UP_MIN_CHANGE = 0.10
    const val UP_SE_FACTOR = 3.0
    const val UP_CONSECUTIVE = 3
    /** Down. From our simulation. */
    const val DOWN_MIN_CHANGE = 0.10
    const val DOWN_SE_FACTOR = 3.0
    const val DOWN_CONSECUTIVE = 4

    // ---- test suggestion
    /** Days without a new suggestion after "Niet nu": an FTP test is suggested at most once per two months, so that it never nags. */
    const val DAYS_QUIET_AFTER_NOT_NOW = 61

    // ---- screens
    /** The heart rate of "watts at the same heart rate" is rounded to this. Our own assumption (design: "±150 bpm"). */
    const val REFERENCE_HR_ROUND_BPM = 5
    /** The trend line is a running mean of this many points before ... Our own assumption (the approved design does this). */
    const val TREND_POINTS_BEFORE = 2
    /** ... and after each point. */
    const val TREND_POINTS_AFTER = 1
    /** A longer silence breaks the trend line. Our own assumption (design: 3 weeks). */
    const val TREND_GAP_DAYS = 21
    /** "No recent measurements" when the last one is older. Our own assumption (the 28 days of the recent period). */
    const val NO_RECENT_AFTER_DAYS = 28

    const val DAY_MS = 24L * 60 * 60 * 1000
}
