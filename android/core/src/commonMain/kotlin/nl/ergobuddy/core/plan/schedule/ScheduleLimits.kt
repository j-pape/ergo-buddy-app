package nl.ergobuddy.core.plan.schedule

/**
 * The numbers with which a schedule that somebody else made is judged. The values are held to `contracts/schedule-limits.json` (written from our own
 * planner by `ScheduleLimitsTest`) by a test in this module; the website tests its own copy against the same file.
 */
object ScheduleLimits {
    const val MAX_BYTES = 256 * 1024
    const val MAX_WEEKS = 26
    const val MAX_WEEKS_WITH_RACE = 52
    const val MAX_TRAININGS = 182
    const val MAX_OWN_WORKOUTS = 30
    const val MAX_NAME = 80
    const val MAX_DESCRIPTION = 1000
    const val MAX_WEEK_NOTE = 300
    const val MAX_TRAINING_NOTE = 200

    const val WEEK_LOAD_WARN = 375
    const val WEEK_LOAD_ERROR = 600
    const val WEEK_SECONDS_WARN = 27_000
    const val WEEK_SECONDS_ERROR = 72_000
    const val SESSION_SECONDS_WARN = 5_700
    const val SESSION_SECONDS_ERROR = 14_400
    const val SESSIONS_WARN = 6
    const val SESSIONS_ERROR = 7
    const val HARD_WARN = 2
    const val HARD_ERROR = 4

    /** A workout is hard when the work-weighted intensity of its work blocks is at least this fraction of FTP. */
    const val HARD_FROM_INTENSITY = 0.80

    /** The FTP at which the figures of a schedule are judged (distance blocks depend on it). */
    const val REFERENCE_FTP = 200
}
