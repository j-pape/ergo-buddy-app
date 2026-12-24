package nl.ergobuddy.core.workout.library

/**
 * The duration filter of the library. The "at most" options are cumulative (45 minutes includes everything shorter); [OVER_60] is the rest.
 * For distance workouts the estimated time from the user's FTP is used.
 */
enum class DurationFilter(val maxSec: Int?) {
    ALL(null), UP_TO_30(30 * 60), UP_TO_45(45 * 60), UP_TO_60(60 * 60), OVER_60(null);

    fun accepts(totalSec: Int): Boolean = when (this) {
        ALL -> true
        OVER_60 -> totalSec > 60 * 60
        else -> totalSec <= maxSec!!
    }
}
