package nl.ergobuddy.core.ramp

/**
 * Every number of the ramp test protocol in one place. Times are in milliseconds or seconds as the name says.
 * The protocol itself (warm-up, step scheme, FTP = 0.75 x best minute) comes from research; the end-detection thresholds are our own design and are
 * meant to be tuned after real rowing sessions.
 */
object RampTestConfig {
    // ---- warm-up
    const val WARMUP_SEC = 600
    /** Peasy (the easy steady power) is the average power of this window of the warm-up. */
    const val PEASY_FROM_SEC = 360
    const val PEASY_TO_SEC = 480
    /** At least this much data inside the window, else Peasy is "not usable". */
    const val PEASY_MIN_COVERAGE_MS = 60_000L
    const val PEASY_MIN_W = 20.0

    // ---- setup
    const val START_FRACTION_OF_PEASY = 0.75
    const val START_FRACTION_OF_KNOWN_FTP = 0.50
    /** Without a usable Peasy: this fraction of the known or estimated FTP. */
    const val FALLBACK_START_FRACTION_OF_FTP = 0.50
    /** FTP guess from Peasy: Peasy / 0.65. */
    const val PEASY_FRACTION_OF_FTP = 0.65
    const val START_ROUND_DOWN_W = 10
    const val START_MIN_W = 30
    const val START_MAX_W = 200
    /** Guess below this: 5 W per 60 s. */
    const val SMALL_STEP_BELOW_GUESS_W = 100
    /** Guess from this: 10 W per 30 s; in between 10 W per 60 s. */
    const val FAST_STEP_FROM_GUESS_W = 240
    const val SMALL_STEP_W = 5
    const val NORMAL_STEP_W = 10
    const val SLOW_STEP_SEC = 60
    const val FAST_STEP_SEC = 30

    // ---- the ramp: display band and cues
    /** The gauge band of a step is [T - BAND_BELOW_W, T + EASIER_CUE_ABOVE_W]; above it the "easier" cue is given. */
    const val BAND_BELOW_W = 5
    const val EASIER_CUE_ABOVE_W = 15
    const val EASIER_MEAN_WINDOW_MS = 5_000L
    const val EASIER_CUE_MIN_GAP_MS = 20_000L

    // ---- end detection
    /** Power used for the rules is the time-weighted mean over this window. */
    const val MEAN_WINDOW_MS = 15_000L
    /** The first part of each step is not judged (the rower is still adjusting). */
    const val SKIP_STEP_START_MS = 10_000L
    /** A sample is held for at most this long when weighting by time; beyond it there is a gap. */
    const val MAX_HOLD_MS = 3_000L
    /** An assessment needs at least this much data in the window. */
    const val MIN_MEAN_COVERAGE_MS = 5_000L
    /** Longest time step used to accumulate a timer (a long call gap does not count as time below target). */
    const val MAX_ASSESS_DT_MS = 2_000L
    const val BELOW_W = 10
    const val WARN_AFTER_MS = 10_000L
    const val END_AFTER_MS = 20_000L
    /** The "below" timer resets after this long at or above T - RESET_AT_W. */
    const val RESET_AT_W = 5
    const val RESET_AFTER_MS = 5_000L
    /** Data keeps arriving but no stroke for this long: exhausted. */
    const val NO_STROKE_END_MS = 8_000L
    /** Slow fade: the mean of a step (after its first part) below T - this = missed (T - SLOW_FADE_SMALL_W for 5 W steps). */
    const val SLOW_FADE_BELOW_W = 5
    const val SLOW_FADE_SMALL_W = 3
    const val SLOW_FADE_MISSED_IN_A_ROW = 2
    /** A step evaluation needs data for at least this fraction of the judged part of the step. */
    const val SLOW_FADE_MIN_COVERAGE = 0.5
    /** No packets: assessment is suspended after this long, and the test is aborted (no result) after the second time. */
    const val NO_PACKETS_SUSPEND_MS = 5_000L
    /** Link lost and silent for this long: the ramp stops (with a result when it had lasted at least the minimum, else without). */
    const val NO_PACKETS_ABORT_MS = 15_000L
    /** Link still connected but silent for this long (some machines stop sending when the rower stops): the rower has stopped, the ramp ends normally at the last packet. */
    const val SILENT_CONNECTED_END_MS = 10_000L

    // ---- result
    const val BEST_WINDOW_SEC = 60
    /** A window needs data for this fraction of its seconds to be considered at all. */
    const val BEST_WINDOW_MIN_COVERAGE = 0.5
    const val MAX_GAP_IN_BEST_WINDOW_SEC = 5
    const val FTP_FACTOR = 0.75
    /** A ramp shorter than this gives no result. */
    const val MIN_VALID_RAMP_SEC = 6 * 60
    /** A ramp shorter than this (or longer than [LESS_RELIABLE_OVER_SEC]) is marked less reliable. */
    const val LESS_RELIABLE_UNTIL_SEC = 8 * 60
    const val LESS_RELIABLE_OVER_SEC = 25 * 60
    /** Pactual more than this fraction below Ptarget: less reliable. */
    const val PACTUAL_SHORTFALL = 0.05
    /** A result more than this fraction away from a known FTP needs a confirmation before saving. */
    const val CONFIRM_DEVIATION = 0.20

    // ---- cool-down
    const val COOLDOWN_SEC = 600
    const val COOLDOWN_ENDABLE_AFTER_SEC = 300

    // ---- voice (the step cue must not pile up at short steps)
    /** With steps shorter than this, the step cue is only spoken every [SPEAK_EVERY_N_FAST_STEPS] steps. */
    const val SPEAK_ALL_STEPS_FROM_SEC = 60
    const val SPEAK_EVERY_N_FAST_STEPS = 3
}
