package nl.ergobuddy.core.race

/**
 * One rower as the ranking needs them. [order] settles ties and must be the same on every phone (the moment they joined, then the id as [id]).
 * [out]: stopped, left or lost for good, so that nothing more is expected of them.
 */
class RaceEntry(val id: String, val order: Long, val track: RaceTrack, val out: Boolean = false)

data class RankedRower(
    val id: String,
    val place: Int,
    val finished: Boolean,
    /** The time that counts (hard legs added up), for who finished. */
    val scoredMs: Long?,
    /** The whole time of who finished, easy legs included. */
    val finishMs: Long?,
    val courseMetres: Double,
    val hardMetres: Double,
    val out: Boolean,
)

data class RaceRanking(val rows: List<RankedRower>, /** False while somebody may still finish. */ val final: Boolean) {
    companion object {
        /**
         * Finishers by the time that counts, then the others by hard metres covered (rounded to whole decimetres, as [RaceWire] does), and then, whatever the order of [entries], by [RaceEntry.order] and
         * id: every phone with the same data gets the same list. Who finished in the same time to the millisecond shares the place (1, 2, 2, 4);
         * the same time on the screen (in tenths) can still be two places.
         */
        fun rank(entries: List<RaceEntry>): RaceRanking {
            val rows = entries.map { e ->
                val t = e.track
                val scored = t.scoredMs
                // on the whole decimetres a group message carries, for everybody, the own track included
                val courseDm = RaceWire.dm(t.lastCourseMetres)
                val hardDm = RaceWire.hardDm(t.course, courseDm)
                Triple(e, scored, RankedRower(e.id, 0, scored != null, scored, t.finishMs, courseDm / 10.0, hardDm / 10.0, e.out))
            }
            val sorted = rows.sortedWith(
                compareBy<Triple<RaceEntry, Long?, RankedRower>> { it.second == null }
                    .thenBy { it.second ?: 0L }
                    .thenByDescending { if (it.second == null) RaceWire.dm(it.third.hardMetres) else 0 }
                    .thenBy { it.first.order }
                    .thenBy { it.first.id },
            )
            val ranked = sorted.mapIndexed { i, r ->
                val scored = r.second
                r.third.copy(place = if (scored == null) i + 1 else 1 + sorted.indexOfFirst { it.second == scored })
            }
            return RaceRanking(ranked, entries.all { it.track.isFinished || it.out })
        }
    }
}
