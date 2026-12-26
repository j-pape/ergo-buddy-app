package nl.ergobuddy.core.race

/** One part of a course; only hard legs count for the result (a broken 2k has an easy leg in the middle). */
data class RaceLeg(val metres: Int, val hard: Boolean) {
    init {
        require(metres > 0) { "A leg needs a length" }
    }
}

/**
 * A distance to race. The ids are part of the group contract and of what is stored: `500`, `1000`, `2000`, `6000` and `broken-2000`.
 *
 * "Course metres" count along the whole course (the easy leg included); "hard metres" skip the easy legs, and are what rowers are compared on.
 */
class RaceCourse private constructor(val id: String, val legs: List<RaceLeg>) {
    val totalMetres: Int = legs.sumOf { it.metres }
    val hardMetres: Int = legs.filter { it.hard }.sumOf { it.metres }

    /** The broken 2k: its time is the sum of its hard legs. */
    val isBroken: Boolean get() = legs.any { !it.hard }

    /** Course metres at which [leg] starts; `legs.size` gives the end of the course. */
    fun legStart(leg: Int): Int = legs.take(leg).sumOf { it.metres }

    /** Course metres of [metresInLeg] metres into [leg]. */
    fun courseMetres(leg: Int, metresInLeg: Double): Double = legStart(leg) + metresInLeg.coerceIn(0.0, legs[leg].metres.toDouble())

    /** The leg a point at [courseMetres] is in; a point exactly between two legs belongs to the next one, the end of the course to the last. */
    fun legAt(courseMetres: Double): Int {
        var start = 0
        for ((i, leg) in legs.withIndex()) {
            val end = start + leg.metres
            if (courseMetres < end) return i
            start = end
        }
        return legs.lastIndex
    }

    /** Hard metres covered when [courseMetres] are covered. */
    fun hardMetresAt(courseMetres: Double): Double {
        var start = 0
        var hard = 0.0
        for (leg in legs) {
            if (courseMetres <= start) break
            if (leg.hard) hard += minOf(courseMetres - start, leg.metres.toDouble())
            start += leg.metres
        }
        return hard
    }

    /** The first course metres at which [hardMetres] hard metres have been covered (the start of an easy leg, not its end). */
    fun courseMetresAtHard(hardMetres: Double): Double {
        var start = 0
        var hard = 0.0
        for (leg in legs) {
            if (leg.hard) {
                if (hardMetres <= hard + leg.metres) return start + (hardMetres - hard).coerceAtLeast(0.0)
                hard += leg.metres
            }
            start += leg.metres
        }
        return totalMetres.toDouble()
    }

    /** The time that counts: the sum of the hard legs of [legTimesMs] (all legs, in order). */
    fun scoredMs(legTimesMs: List<Long>): Long {
        require(legTimesMs.size == legs.size) { "A time for every leg" }
        return legs.indices.filter { legs[it].hard }.sumOf { legTimesMs[it] }
    }

    /** The same on every phone: lets a start message say which course it is. */
    val fingerprint: Long
        get() {
            var h = 0x811C9DC5L
            for (v in legs.flatMap { listOf(it.metres.toLong(), if (it.hard) 1L else 0L) }) h = ((h xor v) * 0x01000193L) and 0xFFFFFFFFL
            return h
        }

    override fun equals(other: Any?) = other is RaceCourse && other.id == id
    override fun hashCode() = id.hashCode()
    override fun toString() = "RaceCourse($id)"

    companion object {
        val M500 = RaceCourse("500", listOf(RaceLeg(500, true)))
        val M1000 = RaceCourse("1000", listOf(RaceLeg(1000, true)))
        val M2000 = RaceCourse("2000", listOf(RaceLeg(2000, true)))
        val M6000 = RaceCourse("6000", listOf(RaceLeg(6000, true)))

        /** 1000 m hard, 500 m easy, 500 m hard; only the two hard parts count. */
        val BROKEN_2000 = RaceCourse("broken-2000", listOf(RaceLeg(1000, true), RaceLeg(500, false), RaceLeg(500, true)))

        /** In the order of the menu. */
        val ALL: List<RaceCourse> = listOf(M500, M1000, M2000, M6000, BROKEN_2000)

        fun byId(id: String): RaceCourse? = ALL.firstOrNull { it.id == id }
    }
}
