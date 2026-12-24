package nl.ergobuddy.core.workout.library

/**
 * The duration filter of the library. The four options are ranges that do not overlap, so every workout is in exactly one of them: up to and including
 * 30 minutes, more than 30 up to and including 45, more than 45 up to and including 60, and more than 60. [ALL] shows everything (no filter).
 * For distance workouts the estimated time from the user's FTP is used. Nothing stores these values: the choice only lives while the app is open.
 */
enum class DurationFilter(private val overSec: Int?, private val upToSec: Int?) {
    ALL(null, null),
    UP_TO_30(null, 30 * 60),
    FROM_30_TO_45(30 * 60, 45 * 60),
    FROM_45_TO_60(45 * 60, 60 * 60),
    OVER_60(60 * 60, null);

    /** Whether a workout of [totalSec] seconds is in this range; the lower end is excluded, the upper end included. */
    fun accepts(totalSec: Int): Boolean = (overSec == null || totalSec > overSec) && (upToSec == null || totalSec <= upToSec)

    companion object {
        /** The options that are a range, as the chips show them after "Alle". */
        val RANGES: List<DurationFilter> = entries.filter { it != ALL }
    }
}
