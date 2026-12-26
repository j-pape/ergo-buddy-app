package nl.ergobuddy.core.race

/**
 * How far [me] is ahead of another rower or a ghost. Positive = ahead. Null where the other is not (yet) known at that place.
 * Always on hard metres and hard time, so that in a broken 2k the gap does not change while somebody rows the easy leg.
 */
data class RaceGap(
    /** The other's hard time at the hard metres I am at, minus mine: how many seconds earlier I was there. */
    val seconds: Double?,
    /** My hard metres minus the other's at the same hard time. */
    val metres: Double?,
) {
    companion object {
        /** [extrapolateMs]: how far past its last point the other may be taken on at its last speed (a live rower; a ghost needs none). */
        fun between(me: RaceTrack, meElapsedMs: Long, other: RaceTrack, extrapolateMs: Long = 0): RaceGap {
            val hard = me.hardMetresAt(meElapsedMs)
            val hardTime = me.hardTimeAt(meElapsedMs)
            val there = other.hardTimeAtHardMetres(hard, extrapolateMs)
            val seconds = there?.let { (it - hardTime) / 1000.0 }
            val metres = other.hardMetresAtHardTime(hardTime, extrapolateMs)?.let { hard - it }
            return RaceGap(seconds, metres)
        }
    }
}
