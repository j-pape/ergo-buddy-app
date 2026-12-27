package nl.ergobuddy.core.group

/** Every number of group workouts in one place. */
object GroupConfig {
    const val MAX_MEMBERS = 20
    /** Removals remembered per group. */
    const val MAX_REMOVALS = 40
    /** Members a group gives letters to over its life: those in it and those removed. */
    const val MAX_LETTERS = MAX_MEMBERS + MAX_REMOVALS
    const val MAX_BLOCKS = 200

    // ---- race
    /** Legs of a course, and the longest course, that a progress message can say. */
    const val MAX_LEGS = 8
    const val MAX_COURSE_DM = 100_000

    // ---- games in rounds
    const val MAX_ROUNDS = 16
    const val MAX_POINTS = 1_000_000
    const val MAX_STREAK = 1_000

    /** Live games: the largest figure, the decisions of one game and what one can say; how often a figure goes out at most. */
    const val MAX_VALUE = 100_000
    const val MAX_STEPS = 100
    const val MAX_VERDICT_VALUE = 1_000
    const val LIVE_EVERY_MS = 1_000L
    /** How long the starter has to be quiet before somebody else may decide in their place (relay and app alike). */
    const val REFEREE_AWAY_MS = 10_000L

    /**
     * The relay passes on this many places or running points of one member at once, and then one per so many milliseconds; a finished leg or round
     * always gets through.
     */
    const val PROGRESS_BURST = 5
    const val PROGRESS_EVERY_MS = 400L
    /** An unfinished leg or round with nothing newer for this long is repeated too: its sender stopped, and whoever missed it would never know. */
    const val REPEAT_STILL_AFTER_MS = 5_000L

    // ---- clock
    const val PINGS_PER_BURST = 8
    const val PING_SPACING_MS = 250L
    const val BURST_EVERY_MS = 120_000L
    /** Also a burst this long before every block change, so that the correction has time to take effect before the freeze. */
    const val BURST_BEFORE_BLOCK_MS = 40_000L
    const val MIN_BURST_GAP_MS = 30_000L
    const val SAMPLE_WINDOW_MS = 300_000L
    const val MAX_SAMPLES = 32
    /** Of the recent samples, this many with the lowest round trip decide the offset (their median). */
    const val BEST_SAMPLES = 8
    const val MIN_SAMPLES_FOR_OK = 4
    const val MAX_OK_ERROR_MS = 500L
    const val DRIFT_WINDOW_MS = 900_000L
    const val DRIFT_MIN_SPAN_MS = 300_000L
    const val MAX_DRIFT = 100e-6
    /** Correction speed: at most 20 ms per second. */
    const val SLEW_PER_MS = 0.02
    /** Above this the clock jumps once instead of creeping. */
    const val JUMP_ABOVE_MS = 250L
    /** No correction from this long before a block change (covers the spoken countdown) ... */
    const val FREEZE_BEFORE_MS = 5_000L
    /** ... until this long after it. */
    const val FREEZE_AFTER_MS = 1_000L

    // ---- start and countdown
    const val DEFAULT_START_LEAD_MS = 10_000L
    const val MIN_START_LEAD_MS = 4_000L
    /** A spoken cue is handed to the audio system when it is at most this far ahead (so at least 1 s ahead with a tick of up to 1 s). */
    const val CUE_HORIZON_MS = 2_000L
    /** A cue that is already this late is not spoken. */
    const val CUE_MAX_LATE_MS = 50L

    // ---- connection
    const val LOBBY_HEARTBEAT_MS = 3_000L
    const val REPORT_EVERY_MS = 2_000L
    /** After the end a phone keeps repeating its own results for this long, so that everyone ends with the same data. */
    const val RESEND_AFTER_END_MS = 60_000L
    /** Without any message: shown faded with a clock. */
    const val STALE_AFTER_MS = 5_000L
    /** Without any message: shown as gone. */
    const val GONE_AFTER_MS = 20_000L

    // ---- score
    /** A sample status is held for at most this long; beyond it there is no data. */
    const val MAX_HOLD_MS = 3_000L
    /** "Samen weg": the first part of a block, at most a quarter of it. */
    const val TOGETHER_MS = 20_000L
    const val TOGETHER_MAX_FRACTION = 0.25
    /** Work blocks shorter than this have no live race, no block winner and no spoken line. */
    const val MIN_RACE_BLOCK_MS = 60_000L
    /** Someone who joins inside a block takes a place in it only with at least this much own time. */
    const val MIN_LATE_MS = 30_000L
    const val MIN_USABLE_FRACTION = 0.8

    // ---- view
    const val SCALE_MARGIN_PCT = 3.0
    const val SCALE_MIN_SPAN_PCT = 14.0
    /** Time constant of the slowly moving scale. */
    const val SCALE_TIME_MS = 5_000.0
    /** Minimum distance between dots as a share of the line: up to [MANY_MEMBERS] people, and with more. */
    const val SPACING_FEW = 0.077
    const val SPACING_MANY = 0.043
    const val MANY_MEMBERS = 8
    const val ARROW_MS = 2_000L
    const val BLOCK_RESULT_MS = 3_000L
    /** The spoken line waits this long at most for the others' final results. */
    const val COACH_WAIT_MS = 2_000L
    /** Rests up to this long show no list. */
    const val SHORT_REST_MS = 15_000L
    /** Above this many people the rest list is shortened to the top, you and your neighbours. */
    const val FULL_LIST_MAX = 12
}
