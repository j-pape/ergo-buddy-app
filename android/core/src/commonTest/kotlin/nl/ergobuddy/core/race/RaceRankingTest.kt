package nl.ergobuddy.core.race

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RaceRankingTest {
    private val course = RaceCourse.M2000

    private fun finisher(id: String, order: Long, ms: Long) =
        RaceEntry(id, order, RaceTrack(course).also { it.add(RacePoint(ms / 2, 0, 1000.0)); it.add(RacePoint(ms, 0, 2000.0)) })

    private fun stopped(id: String, order: Long, metres: Double, out: Boolean = true) =
        RaceEntry(id, order, RaceTrack(course).also { it.add(RacePoint(100_000, 0, metres)) }, out)

    private val entries = listOf(
        finisher("c", 3, 461_300), finisher("a", 1, 455_000), stopped("e", 5, 800.0), stopped("d", 4, 1500.0), finisher("b", 2, 461_300),
    )

    @Test fun finishersByTimeThenTheOthersByMetres() {
        val r = RaceRanking.rank(entries)
        assertEquals(listOf("a", "b", "c", "d", "e"), r.rows.map { it.id })
        // b and c finished in the same time: one place, in the order of joining
        assertEquals(listOf(1, 2, 2, 4, 5), r.rows.map { it.place })
        assertEquals(listOf(true, true, true, false, false), r.rows.map { it.finished })
        assertTrue(r.final)
    }

    @Test fun everyOrderOfTheEntriesGivesTheSameList() {
        val expected = RaceRanking.rank(entries).rows.map { it.id }
        val permutations = listOf(entries.reversed(), entries.shuffled(kotlin.random.Random(1)), entries.shuffled(kotlin.random.Random(2)), entries.sortedBy { it.id })
        for (p in permutations) assertEquals(expected, RaceRanking.rank(p).rows.map { it.id })
    }

    @Test fun equalTimesAreSettledByTheOrderAndThenTheId() {
        val tie = listOf(finisher("z", 1, 400_000), finisher("y", 1, 400_000), finisher("x", 0, 400_000))
        assertEquals(listOf("x", "y", "z"), RaceRanking.rank(tie).rows.map { it.id })
        // the same time to the millisecond is the same place
        assertEquals(listOf(1, 1, 1), RaceRanking.rank(tie).rows.map { it.place })
        assertEquals(listOf(1, 2, 2, 4, 5), RaceRanking.rank(listOf(finisher("a", 1, 455_000), finisher("b", 2, 461_300), finisher("c", 3, 461_300), finisher("d", 4, 470_000), finisher("e", 5, 480_000))).rows.map { it.place })
    }

    @Test fun theExactMillisecondsDecideEvenWhenTheTenthsAreTheSame() {
        val r = RaceRanking.rank(listOf(finisher("late", 1, 461_390), finisher("early", 2, 461_310)))
        assertEquals(listOf("early", "late"), r.rows.map { it.id })
        assertEquals(RaceTime.format(461_390), RaceTime.format(461_310))
    }

    @Test fun itIsNotFinalWhileSomebodyMayStillFinish() {
        val racing = RaceEntry("r", 9, RaceTrack(course).also { it.add(RacePoint(100_000, 0, 600.0)) })
        val r = RaceRanking.rank(listOf(finisher("a", 1, 450_000), racing))
        assertFalse(r.final)
        assertEquals(listOf("a", "r"), r.rows.map { it.id })
        assertTrue(RaceRanking.rank(listOf(finisher("a", 1, 450_000), RaceEntry("r", 9, racing.track, out = true))).final)
    }

    @Test fun inABrokenRaceTheHardTimeRanksAndTheHardMetresOrderTheOthers() {
        val broken = RaceCourse.BROKEN_2000
        fun row(id: String, order: Long, hard1: Long, easy: Long, hard2: Long): RaceEntry {
            val t = RaceTrack(broken)
            t.add(RacePoint(hard1, 0, 1000.0)); t.add(RacePoint(hard1 + easy, 1, 500.0)); t.add(RacePoint(hard1 + easy + hard2, 2, 500.0))
            return RaceEntry(id, order, t)
        }
        // "slowEasy" lost a minute in the easy leg and still wins on hard time
        val r = RaceRanking.rank(listOf(row("steady", 1, 200_000, 100_000, 100_000), row("slowEasy", 2, 190_000, 160_000, 100_000)))
        assertEquals(listOf("slowEasy", "steady"), r.rows.map { it.id })
        assertEquals(290_000L, r.rows[0].scoredMs)
        assertEquals(450_000L, r.rows[0].finishMs)
        // two who stopped: 1250 hard metres (in the last leg) against 1000 hard metres (the easy leg done)
        val a = RaceEntry("a", 1, RaceTrack(broken).also { it.add(RacePoint(300_000, 1, 500.0)); it.add(RacePoint(330_000, 2, 0.0001)) }, true)
        val b = RaceEntry("b", 2, RaceTrack(broken).also { it.add(RacePoint(200_000, 0, 1000.0)); it.add(RacePoint(280_000, 2, 250.0)) }, true)
        assertEquals(listOf("b", "a"), RaceRanking.rank(listOf(a, b)).rows.map { it.id })
    }

    @Test fun twoWhoStoppedWithinTenCentimetresAreOrderedTheSameOnEveryPhone() {
        // one phone has the exact metres of its own track, the other what was sent: whole decimetres
        fun exact(id: String, order: Long, metres: Double) = RaceEntry(id, order, RaceTrack(course).also { it.add(RacePoint(100_000, 0, metres)) }, true)
        fun sent(id: String, order: Long, metres: Double): RaceEntry {
            val dm = RaceWire.dm(metres)
            val p = RaceWire.point(course, 0, dm, 100_000)!!
            return RaceEntry(id, order, RaceTrack(course).also { it.add(p) }, true)
        }
        // 1000.04 m and 1000.01 m are the same 1000.0 m once sent: the order then comes from the order of joining
        val onMine = RaceRanking.rank(listOf(exact("a", 2, 1000.04), exact("b", 1, 1000.01)))
        val onTheirs = RaceRanking.rank(listOf(sent("a", 2, 1000.04), sent("b", 1, 1000.01)))
        val mixed = RaceRanking.rank(listOf(exact("a", 2, 1000.04), sent("b", 1, 1000.01)))
        assertEquals(listOf("b", "a"), onMine.rows.map { it.id })
        assertEquals(onMine.rows.map { it.id }, onTheirs.rows.map { it.id })
        assertEquals(onMine.rows.map { it.id }, mixed.rows.map { it.id })
        // a real difference of a decimetre still counts
        assertEquals(listOf("a", "b"), RaceRanking.rank(listOf(exact("a", 2, 1000.2), exact("b", 1, 1000.0))).rows.map { it.id })
    }

    @Test fun theWireConversionRoundTripsAndRefusesWhatDoesNotFit() {
        val c = RaceCourse.BROKEN_2000
        val p = RacePoint(123_456, 2, 250.0)
        assertEquals(17_500, RaceWire.distanceDm(c, p))
        assertEquals(p, RaceWire.point(c, 2, 17_500, 123_456))
        assertEquals(RacePoint(5, 1, 0.0), RaceWire.point(c, 1, 10_000, 5), "the start of a leg")
        assertEquals(null, RaceWire.point(c, 1, 9_999, 5), "before the leg")
        assertEquals(null, RaceWire.point(c, 3, 0, 5), "no such leg")
        assertEquals(10_000, RaceWire.hardDm(c, 10_000))
        assertEquals(10_000, RaceWire.hardDm(c, 14_999), "the easy leg adds no hard metres")
        assertEquals(10_001, RaceWire.hardDm(c, 15_001))
    }
}
