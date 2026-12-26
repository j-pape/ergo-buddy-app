package nl.ergobuddy.core.race

import kotlin.math.floor

/**
 * The one conversion between a [RacePoint] and what a group message carries: the **distance along the course in whole decimetres**, the leg, and the
 * time in milliseconds. [RacePoint.metres] counts within the leg, the message counts along the course.
 *
 * Every phone ranks on these rounded distances, also for its own position, so two rowers who stopped within 10 cm of each other come out in the same
 * order on every phone.
 */
object RaceWire {
    /** Whole decimetres, rounded to the nearest (half up). */
    fun dm(courseMetres: Double): Int = floor(courseMetres * 10 + 0.5).toInt()

    /** What goes into the message for [point]. */
    fun distanceDm(course: RaceCourse, point: RacePoint): Int = dm(course.courseMetres(point.leg, point.metres))

    /** The point a received message stands for; null when the numbers do not fit the course (a leg that is not there, a distance outside that leg). */
    fun point(course: RaceCourse, leg: Int, distanceDm: Int, elapsedMs: Long): RacePoint? {
        if (leg !in course.legs.indices || elapsedMs < 0) return null
        val start = course.legStart(leg) * 10
        val end = course.legStart(leg + 1) * 10
        if (distanceDm !in start..end) return null
        return RacePoint(elapsedMs, leg, (distanceDm - start) / 10.0)
    }

    /** Hard metres for ranking: from the rounded distance, in whole decimetres. */
    fun hardDm(course: RaceCourse, courseDm: Int): Int = dm(course.hardMetresAt(courseDm / 10.0))
}
