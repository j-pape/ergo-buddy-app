package nl.ergobuddy.core.race

import kotlin.math.max
import kotlin.math.min

/** Where a rower was at [elapsedMs] after the go: [metres] into [leg]. This is what travels between phones and what is stored. */
data class RacePoint(val elapsedMs: Long, val leg: Int, val metres: Double)

/**
 * The way a rower went along a course: points of (time, place), with straight lines between them (the engine's distance is piecewise linear, so a
 * point at every sample is exact). Used for the own race, for the ghost and for every other rower of a group.
 *
 * - Points may come in any order and more than once; one that contradicts its neighbours (back in time or distance) is refused.
 * - Past the last point a position can be extrapolated with the last speed, for a limited time and never beyond the end of the leg it is in.
 * - Everything that compares rowers uses **hard metres** and **hard time** (elapsed minus the time spent in easy legs), so that a broken 2k is
 *   compared on the same hard metres; for the other courses those are just metres and time.
 */
class RaceTrack(val course: RaceCourse) {
    private val times = arrayListOf(0L)
    private val cums = arrayListOf(0.0)
    /** Milliseconds spent in easy legs before point i. */
    private val easy = arrayListOf(0.0)

    val size: Int get() = times.size - 1

    /** The points, without the implicit start. */
    val points: List<RacePoint>
        get() = (1 until times.size).map { i ->
            val leg = course.legAt(cums[i].let { if (it >= course.totalMetres) course.totalMetres - 1e-9 else it })
            RacePoint(times[i], leg, cums[i] - course.legStart(leg))
        }

    val lastElapsedMs: Long get() = times.last()
    val lastCourseMetres: Double get() = cums.last()
    val isFinished: Boolean get() = cums.last() >= course.totalMetres - EPS

    /** Takes in a point; false when it was refused (outside the course, or contradicting what is known). */
    fun add(p: RacePoint): Boolean {
        if (p.elapsedMs <= 0 || p.leg !in course.legs.indices || p.metres < 0.0 || p.metres.isNaN()) return false
        val cum = course.courseMetres(p.leg, p.metres)
        val at = lowerBound(times, p.elapsedMs)
        if (at < times.size && times[at] == p.elapsedMs) {
            if (cum <= cums[at] + EPS) return false
            if (at + 1 < times.size && cum > cums[at + 1] + EPS) return false
            cums[at] = cum
            rebuildEasy(at)
            return true
        }
        if (cum < cums[at - 1] - EPS) return false
        if (at < times.size && cum > cums[at] + EPS) return false
        times.add(at, p.elapsedMs)
        cums.add(at, max(cum, cums[at - 1]))
        easy.add(at, 0.0)
        rebuildEasy(at)
        return true
    }

    private fun rebuildEasy(from: Int) {
        for (i in max(from, 1) until times.size) easy[i] = easy[i - 1] + easyIn(times[i - 1], cums[i - 1], times[i], cums[i])
    }

    /** Time spent in easy legs between two points. */
    private fun easyIn(t0: Long, c0: Double, t1: Long, c1: Double): Double {
        if (t1 <= t0) return 0.0
        if (c1 <= c0 + EPS) return if (course.legs[course.legAt(c0)].hard) 0.0 else (t1 - t0).toDouble()
        var start = 0
        var sum = 0.0
        for (leg in course.legs) {
            val end = start + leg.metres
            if (!leg.hard) {
                val overlap = min(c1, end.toDouble()) - max(c0, start.toDouble())
                if (overlap > 0) sum += overlap / (c1 - c0) * (t1 - t0)
            }
            start = end
        }
        return sum
    }

    // ---- queries

    /** Speed at the end of the known points (metres per second): over the last second or more; 0 without movement. */
    fun endSpeedMps(): Double {
        val last = times.size - 1
        if (last < 1) return 0.0
        var ref = last - 1
        while (ref > 0 && times[last] - times[ref] < 1000) ref--
        val dt = times[last] - times[ref]
        if (dt <= 0) return 0.0
        return min(MAX_SPEED_MPS, ((cums[last] - cums[ref]) / dt * 1000).coerceAtLeast(0.0))
    }

    private fun segment(t: Long): Int = (upperBound(times, t) - 1).coerceIn(0, times.size - 1)

    /** Metres along the course at [elapsedMs]; after the last point, up to [extrapolateMs] on with the last speed (not beyond its leg). */
    fun courseMetresAt(elapsedMs: Long, extrapolateMs: Long = 0): Double {
        if (elapsedMs <= 0) return 0.0
        val i = segment(elapsedMs)
        if (i < times.size - 1) {
            val span = times[i + 1] - times[i]
            return if (span <= 0) cums[i] else cums[i] + (cums[i + 1] - cums[i]) * (elapsedMs - times[i]) / span
        }
        if (isFinished || elapsedMs == times[i]) return cums[i]
        val dt = min(elapsedMs - times[i], min(extrapolateMs, MAX_EXTRAPOLATE_MS)).coerceAtLeast(0)
        if (dt == 0L) return cums[i]
        val legEnd = course.legStart(course.legAt(cums[i]) + 1).toDouble()
        return min(cums[i] + endSpeedMps() * dt / 1000.0, legEnd)
    }

    fun hardMetresAt(elapsedMs: Long, extrapolateMs: Long = 0): Double = course.hardMetresAt(courseMetresAt(elapsedMs, extrapolateMs))

    /** Milliseconds spent in easy legs by [elapsedMs]. */
    fun easyMsAt(elapsedMs: Long, extrapolateMs: Long = 0): Long {
        if (elapsedMs <= 0) return 0
        val i = segment(elapsedMs)
        if (i < times.size - 1) {
            val c = courseMetresAt(elapsedMs)
            return (easy[i] + easyIn(times[i], cums[i], elapsedMs, c)).toLong()
        }
        if (isFinished || elapsedMs <= times[i]) return easy[i].toLong()
        val c = courseMetresAt(elapsedMs, extrapolateMs)
        return (easy[i] + easyIn(times[i], cums[i], elapsedMs, c)).toLong()
    }

    /** Elapsed time minus the time in easy legs: what a rower has "used" of the hard parts. */
    fun hardTimeAt(elapsedMs: Long, extrapolateMs: Long = 0): Long = elapsedMs - easyMsAt(elapsedMs, extrapolateMs)

    /** The first moment [courseMetres] were reached; null when not (yet) reached and not within [extrapolateMs] at the last speed. */
    fun elapsedAtCourseMetres(courseMetres: Double, extrapolateMs: Long = 0): Long? {
        if (courseMetres <= 0.0) return 0
        val last = times.size - 1
        if (courseMetres <= cums[last] + EPS) {
            val j = lowerBound(cums, courseMetres - EPS).coerceAtLeast(1)
            val c0 = cums[j - 1]
            val c1 = cums[j]
            if (c1 - c0 <= EPS) return times[j]
            return (times[j - 1] + (times[j] - times[j - 1]) * ((courseMetres - c0) / (c1 - c0)).coerceIn(0.0, 1.0)).toLong()
        }
        if (isFinished) return null
        val v = endSpeedMps()
        if (v <= 0.0) return null
        val dt = ((courseMetres - cums[last]) / v * 1000).toLong()
        return if (dt <= min(extrapolateMs, MAX_EXTRAPOLATE_MS)) times[last] + dt else null
    }

    fun elapsedAtHardMetres(hardMetres: Double, extrapolateMs: Long = 0): Long? =
        if (hardMetres > course.hardMetres + EPS) null else elapsedAtCourseMetres(course.courseMetresAtHard(hardMetres), extrapolateMs)

    /** The hard time at which [hardMetres] hard metres were covered. */
    fun hardTimeAtHardMetres(hardMetres: Double, extrapolateMs: Long = 0): Long? =
        elapsedAtHardMetres(hardMetres, extrapolateMs)?.let { hardTimeAt(it, extrapolateMs) }

    /** The hard metres covered at the moment the hard time was [hardTimeMs]; the total when the track has finished before that; null when not known (yet). */
    fun hardMetresAtHardTime(hardTimeMs: Long, extrapolateMs: Long = 0): Double? {
        if (hardTimeMs <= 0) return 0.0
        val upper = times.last() + if (isFinished) 0 else min(extrapolateMs, MAX_EXTRAPOLATE_MS)
        if (hardTimeAt(upper, extrapolateMs) < hardTimeMs) return if (isFinished) course.hardMetres.toDouble() else null
        var lo = 0L
        var hi = upper
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (hardTimeAt(mid, extrapolateMs) >= hardTimeMs) hi = mid else lo = mid + 1
        }
        return hardMetresAt(lo, extrapolateMs)
    }

    /** When leg [leg] was completed; null before. */
    fun legEndMs(leg: Int): Long? = if (leg !in course.legs.indices) null else {
        val end = course.legStart(leg + 1).toDouble()
        if (cums.last() >= end - EPS) elapsedAtCourseMetres(end) else null
    }

    /** The durations of the legs completed so far. */
    fun legTimesMs(): List<Long> {
        val out = ArrayList<Long>()
        var before = 0L
        for (leg in course.legs.indices) {
            val end = legEndMs(leg) ?: break
            out += end - before
            before = end
        }
        return out
    }

    val finishMs: Long? get() = if (isFinished) legEndMs(course.legs.lastIndex) else null

    /** The time that counts (the hard legs added up); null until the end of the course. */
    val scoredMs: Long? get() = if (isFinished) course.scoredMs(legTimesMs()) else null

    /** The time over each stretch of [everyMetres] (a split per 500 m); null until the end. */
    fun splitsMs(everyMetres: Int = 500): List<Long>? {
        if (!isFinished) return null
        var before = 0L
        return (1..course.totalMetres / everyMetres).map { k ->
            val at = elapsedAtCourseMetres(k * everyMetres.toDouble())!!
            (at - before).also { before = at }
        }
    }

    /** Times at every [everyMetres] along the course, for a ghost; null until the end. */
    fun checkpointsMs(everyMetres: Int = CHECKPOINT_METRES): List<Long>? {
        if (!isFinished) return null
        return (1..course.totalMetres / everyMetres).map { k -> elapsedAtCourseMetres(k * everyMetres.toDouble())!! }
    }

    companion object {
        const val CHECKPOINT_METRES = 100
        /** Past the last point nobody is shown further on than this: after that the rower is shown where they were last heard. */
        const val MAX_EXTRAPOLATE_MS = 3_000L
        private const val MAX_SPEED_MPS = 8.0
        private const val EPS = 1e-6

        /** A ghost from the times at every [CHECKPOINT_METRES] along the course, the last one being the finish (a stored race). */
        fun fromCheckpoints(course: RaceCourse, checkpointsMs: List<Long>): RaceTrack? {
            if (checkpointsMs.size != course.totalMetres / CHECKPOINT_METRES) return null
            val track = RaceTrack(course)
            for ((i, t) in checkpointsMs.withIndex()) {
                val cum = (i + 1) * CHECKPOINT_METRES.toDouble()
                val leg = course.legAt(if (cum >= course.totalMetres) cum - 1e-9 else cum)
                if (!track.add(RacePoint(t, leg, cum - course.legStart(leg)))) return null
            }
            return track
        }

        /** A ghost that rows every leg at its own constant speed (the leg durations are known). */
        fun fromLegTimes(course: RaceCourse, legTimesMs: List<Long>): RaceTrack? {
            if (legTimesMs.size != course.legs.size) return null
            val track = RaceTrack(course)
            var t = 0L
            for ((i, leg) in course.legs.withIndex()) {
                t += legTimesMs[i]
                if (!track.add(RacePoint(t, i, leg.metres.toDouble()))) return null
            }
            return track
        }

        /** The ghost of a target time: the hard legs at one constant speed that adds up to [scoredMs], an easy leg at [EASY_SPEED_FRACTION] of it. */
        fun constantPace(course: RaceCourse, scoredMs: Long): RaceTrack? {
            if (scoredMs <= 0) return null
            val hardSpeed = course.hardMetres * 1000.0 / scoredMs
            val legTimes = course.legs.map { leg -> (leg.metres * 1000.0 / (if (leg.hard) hardSpeed else hardSpeed * EASY_SPEED_FRACTION)).toLong() }
            val correction = scoredMs - course.scoredMs(legTimes)
            val first = course.legs.indexOfFirst { it.hard }
            return fromLegTimes(course, legTimes.mapIndexed { i, t -> if (i == first) t + correction else t })
        }

        /** How much slower than the hard legs an easy leg is taken to be, where nothing better is known. */
        const val EASY_SPEED_FRACTION = 0.7

        private fun lowerBound(list: List<Long>, value: Long): Int {
            var lo = 0
            var hi = list.size
            while (lo < hi) { val mid = (lo + hi) / 2; if (list[mid] < value) lo = mid + 1 else hi = mid }
            return lo
        }

        private fun lowerBound(list: List<Double>, value: Double): Int {
            var lo = 0
            var hi = list.size
            while (lo < hi) { val mid = (lo + hi) / 2; if (list[mid] < value) lo = mid + 1 else hi = mid }
            return lo
        }

        private fun upperBound(list: List<Long>, value: Long): Int {
            var lo = 0
            var hi = list.size
            while (lo < hi) { val mid = (lo + hi) / 2; if (list[mid] <= value) lo = mid + 1 else hi = mid }
            return lo
        }
    }
}
