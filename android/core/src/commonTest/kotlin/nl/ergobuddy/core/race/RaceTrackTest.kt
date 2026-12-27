package nl.ergobuddy.core.race

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RaceTrackTest {
    private fun near(expected: Double, actual: Double?, tolerance: Double = 1e-6, what: String = "") =
        assertTrue(actual != null && abs(expected - actual) <= tolerance, "$what expected $expected but was $actual")

    /** 2000 m at exactly 5 m/s: 400 s. */
    private fun straight(): RaceTrack = RaceTrack(RaceCourse.M2000).also { t -> for (s in 1..400) t.add(RacePoint(s * 1000L, 0, s * 5.0)) }

    @Test fun positionsAreInterpolatedBetweenPoints() {
        val t = straight()
        near(2.5, t.courseMetresAt(500))
        near(1000.0, t.courseMetresAt(200_000))
        near(1003.5, t.courseMetresAt(200_700))
        assertEquals(2000.0, t.courseMetresAt(900_000))
        assertTrue(t.isFinished)
        assertEquals(400_000L, t.finishMs)
        assertEquals(400_000L, t.scoredMs)
    }

    @Test fun pastTheLastPointItIsTakenOnAtTheLastSpeedForAWhile() {
        val t = RaceTrack(RaceCourse.M2000)
        for (s in 1..10) t.add(RacePoint(s * 1000L, 0, s * 5.0))
        near(50.0, t.courseMetresAt(10_000))
        near(50.0, t.courseMetresAt(11_000), what = "not asked to extrapolate")
        near(55.0, t.courseMetresAt(11_000, extrapolateMs = 2_000))
        near(65.0, t.courseMetresAt(13_000, extrapolateMs = 10_000), what = "capped at 3 s")
        near(65.0, t.courseMetresAt(60_000, extrapolateMs = 60_000), what = "and then held")
        assertNull(t.elapsedAtCourseMetres(500.0, extrapolateMs = 2_000))
        assertEquals(12_000L, t.elapsedAtCourseMetres(60.0, extrapolateMs = 2_000))
    }

    @Test fun anExtrapolatedBoatStopsAtTheEndOfItsLeg() {
        val t = RaceTrack(RaceCourse.BROKEN_2000)
        for (s in 1..198) t.add(RacePoint(s * 1000L, 0, s * 5.0))
        near(1000.0, t.courseMetresAt(205_000, extrapolateMs = 3_000))
    }

    @Test fun pointsMayComeInAnyOrderAndTwice() {
        val t = RaceTrack(RaceCourse.M500)
        assertTrue(t.add(RacePoint(30_000, 0, 150.0)))
        assertTrue(t.add(RacePoint(10_000, 0, 50.0)))
        assertTrue(t.add(RacePoint(20_000, 0, 100.0)))
        assertFalse(t.add(RacePoint(20_000, 0, 100.0)))
        assertEquals(listOf(10_000L, 20_000L, 30_000L), t.points.map { it.elapsedMs })
        near(75.0, t.courseMetresAt(15_000))
    }

    @Test fun aPointThatContradictsItsNeighboursIsRefused() {
        val t = RaceTrack(RaceCourse.M500)
        t.add(RacePoint(10_000, 0, 50.0))
        t.add(RacePoint(30_000, 0, 150.0))
        assertFalse(t.add(RacePoint(20_000, 0, 40.0)), "behind the earlier one")
        assertFalse(t.add(RacePoint(20_000, 0, 160.0)), "past the later one")
        assertFalse(t.add(RacePoint(20_000, 3, 10.0)), "no such leg")
        assertFalse(t.add(RacePoint(-5, 0, 10.0)))
        assertEquals(2, t.size)
    }

    @Test fun theLegEndsAreExact() {
        val t = RaceTrack(RaceCourse.BROKEN_2000)
        t.add(RacePoint(100_000, 0, 500.0))
        t.add(RacePoint(200_000, 0, 1000.0))
        t.add(RacePoint(260_000, 1, 300.0))
        t.add(RacePoint(300_000, 1, 500.0))
        t.add(RacePoint(350_000, 2, 250.0))
        t.add(RacePoint(400_000, 2, 500.0))
        assertEquals(listOf(200_000L, 100_000L, 100_000L), t.legTimesMs())
        assertEquals(400_000L, t.finishMs)
        assertEquals(300_000L, t.scoredMs)
    }

    @Test fun hardTimeSkipsTheEasyLegSoRowersAreComparedOnTheSameHardMetres() {
        // hard at 5 m/s, easy at 2.5 m/s: 200 s, 200 s, then 100 s
        val t = RaceTrack(RaceCourse.BROKEN_2000)
        t.add(RacePoint(200_000, 0, 1000.0))
        t.add(RacePoint(400_000, 1, 500.0))
        t.add(RacePoint(500_000, 2, 500.0))
        assertEquals(200_000L, t.hardTimeAt(300_000), "half way the easy leg the hard time stands still")
        assertEquals(200_000L, t.hardTimeAt(400_000))
        assertEquals(300_000L, t.hardTimeAt(500_000))
        assertEquals(100_000L, t.hardTimeAt(100_000))
        near(1000.0, t.hardMetresAt(300_000))
        near(1250.0, t.hardMetresAt(450_000))
        assertEquals(200_000L, t.hardTimeAtHardMetres(1000.0))
        assertEquals(250_000L, t.hardTimeAtHardMetres(1250.0))
        near(1000.0, t.hardMetresAtHardTime(200_000), what = "the first moment of that hard time")
        near(1250.0, t.hardMetresAtHardTime(250_000))
        near(1500.0, t.hardMetresAtHardTime(900_000), what = "finished before that: the whole")
    }

    @Test fun twoRowersAreComparedOnHardMetres() {
        val course = RaceCourse.BROKEN_2000
        fun row(hardSpeed: Double, easySpeed: Double): RaceTrack {
            val t = RaceTrack(course)
            var at = 0L
            for ((i, leg) in course.legs.withIndex()) {
                at += (leg.metres / (if (leg.hard) hardSpeed else easySpeed) * 1000).toLong()
                t.add(RacePoint(at, i, leg.metres.toDouble()))
            }
            return t
        }
        val me = row(5.0, 2.0)
        val other = row(4.5, 4.5)
        // 250 s: I have rowed 1000 hard metres in 200 s and am 50 s into the easy leg
        val gap = RaceGap.between(me, 250_000, other)
        // the other needed 1000/4.5 = 222.2 s for those 1000 hard metres; I needed 200 s
        near(22.2, gap.seconds, 0.05, "seconds")
        near(1000.0 - 4.5 * 200, gap.metres, 0.05, "metres")
        // in the easy leg the gap does not change
        val later = RaceGap.between(me, 400_000, other)
        near(gap.seconds!!, later.seconds, 0.05)
    }

    @Test fun aGapIsUnknownWhereTheOtherHasNotBeenYet() {
        val me = straight()
        val other = RaceTrack(RaceCourse.M2000).also { it.add(RacePoint(10_000, 0, 40.0)) }
        val gap = RaceGap.between(me, 100_000, other)
        assertNull(gap.seconds)
        val near = RaceGap.between(me, 9_000, other, extrapolateMs = 3_000)
        assertNotNull(near.seconds)
    }

    @Test fun checkpointsMakeAGhostThatRowsTheSameRace() {
        val t = straight()
        val checkpoints = t.checkpointsMs()!!
        assertEquals(20, checkpoints.size)
        assertEquals(20_000L, checkpoints.first())
        assertEquals(400_000L, checkpoints.last())
        val ghost = RaceTrack.fromCheckpoints(RaceCourse.M2000, checkpoints)!!
        assertEquals(400_000L, ghost.finishMs)
        near(t.courseMetresAt(123_456), ghost.courseMetresAt(123_456), 1e-6)
        assertNull(RaceTrack.fromCheckpoints(RaceCourse.M2000, checkpoints.drop(1)))
        assertNull(RaceTrack(RaceCourse.M500).checkpointsMs(), "no checkpoints before the end")
    }

    @Test fun aTargetTimeIsAGhostAtConstantPace() {
        val g = RaceTrack.constantPace(RaceCourse.M2000, 480_000)!!
        assertEquals(480_000L, g.finishMs)
        near(1000.0, g.courseMetresAt(240_000), 0.01)
        val b = RaceTrack.constantPace(RaceCourse.BROKEN_2000, 360_000)!!
        assertEquals(360_000L, b.scoredMs, "the hard legs add up to the target")
        assertTrue(b.finishMs!! > 360_000, "the easy leg comes on top")
        assertEquals(listOf(1, 2, 3).size, b.legTimesMs().size)
        assertNull(RaceTrack.constantPace(RaceCourse.M500, 0))
    }

    @Test fun aFinalOfAnEarlierLegThatComesLateMakesTheHardTimeExact() {
        // the broken 2k; leg 1 ended at 180 s, but that message came after the points of the easy leg
        val course = RaceCourse.BROKEN_2000
        val t = RaceTrack(course)
        t.add(RacePoint(100_000, 0, 500.0))
        t.add(RacePoint(260_000, 1, 300.0)) // the end of leg 1 is now interpolated: at 200 s
        t.add(RacePoint(400_000, 1, 500.0))
        assertEquals(200_000L, t.legEndMs(0), "interpolated")
        assertEquals(200_000L, t.hardTimeAt(260_000), "hard time, still interpolated")
        // now the final of leg 1 arrives, and one of the easy leg too (also late)
        assertTrue(t.add(RacePoint(180_000, 0, 1000.0)))
        assertEquals(180_000L, t.legEndMs(0), "exact now")
        assertEquals(180_000L, t.hardTimeAt(260_000))
        assertEquals(180_000L, t.hardTimeAt(400_000))
        t.add(RacePoint(430_000, 2, 100.0))
        t.add(RacePoint(450_000, 2, 500.0))
        assertEquals(listOf(180_000L, 220_000L, 50_000L), t.legTimesMs())
        assertEquals(230_000L, t.scoredMs)
        // the easy time is exactly that of the easy leg
        assertEquals(220_000L, t.easyMsAt(450_000))
    }

    @Test fun theSameWholeInAnyOrderGivesTheSameTrack() {
        val course = RaceCourse.BROKEN_2000
        val points = listOf(
            RacePoint(60_000, 0, 330.0), RacePoint(180_000, 0, 1000.0), RacePoint(250_000, 1, 200.0), RacePoint(400_000, 1, 500.0),
            RacePoint(430_000, 2, 100.0), RacePoint(450_000, 2, 500.0),
        )
        val inOrder = RaceTrack(course).also { t -> points.forEach { t.add(it) } }
        for (seed in 1..8) {
            val shuffled = RaceTrack(course).also { t -> points.shuffled(kotlin.random.Random(seed)).forEach { t.add(it) } }
            assertEquals(inOrder.legTimesMs(), shuffled.legTimesMs(), "seed $seed")
            assertEquals(inOrder.scoredMs, shuffled.scoredMs)
            assertEquals(inOrder.hardTimeAt(300_000), shuffled.hardTimeAt(300_000))
        }
    }
}
