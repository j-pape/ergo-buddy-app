package nl.ergobuddy.core.race

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RaceCourseTest {
    @Test fun theIdsAreTheOnesOfTheContract() {
        assertEquals(listOf("500", "1000", "2000", "6000", "broken-2000"), RaceCourse.ALL.map { it.id })
        for (c in RaceCourse.ALL) assertEquals(c, RaceCourse.byId(c.id))
        assertNull(RaceCourse.byId("1500"))
    }

    @Test fun theBrokenTwoKilometreHasTwoHardLegsAndAnEasyOne() {
        val c = RaceCourse.BROKEN_2000
        assertEquals(listOf(RaceLeg(1000, true), RaceLeg(500, false), RaceLeg(500, true)), c.legs)
        assertEquals(2000, c.totalMetres)
        assertEquals(1500, c.hardMetres)
        assertTrue(c.isBroken)
        assertTrue(RaceCourse.ALL.filter { it != c }.none { it.isBroken })
    }

    @Test fun hardMetresSkipTheEasyLeg() {
        val c = RaceCourse.BROKEN_2000
        assertEquals(500.0, c.hardMetresAt(500.0))
        assertEquals(1000.0, c.hardMetresAt(1250.0))
        assertEquals(1000.0, c.hardMetresAt(1500.0))
        assertEquals(1250.0, c.hardMetresAt(1750.0))
        assertEquals(1500.0, c.hardMetresAt(2000.0))
        // the first place at which that many hard metres are covered: the start of the easy leg, not its end
        assertEquals(1000.0, c.courseMetresAtHard(1000.0))
        assertEquals(1750.0, c.courseMetresAtHard(1250.0))
        assertEquals(2000.0, c.courseMetresAtHard(1500.0))
    }

    @Test fun aPointBetweenTwoLegsIsInTheNextOne() {
        val c = RaceCourse.BROKEN_2000
        assertEquals(0, c.legAt(999.9))
        assertEquals(1, c.legAt(1000.0))
        assertEquals(2, c.legAt(1500.0))
        assertEquals(2, c.legAt(2000.0))
    }

    @Test fun onlyTheHardLegsCount() {
        assertEquals(60_000 + 25_000L, RaceCourse.BROKEN_2000.scoredMs(listOf(60_000, 99_000, 25_000)))
        assertEquals(450_000L, RaceCourse.M2000.scoredMs(listOf(450_000)))
    }

    @Test fun everyCourseHasItsOwnFingerprint() {
        assertEquals(RaceCourse.ALL.size, RaceCourse.ALL.map { it.fingerprint }.toSet().size)
        assertNotEquals(RaceCourse.M2000.fingerprint, RaceCourse.BROKEN_2000.fingerprint)
    }

    @Test fun timesAreShownInTenthsCutOff() {
        assertEquals("7:41,3", RaceTime.format(461_399))
        assertEquals("0:09,9", RaceTime.format(9_999))
        assertEquals("1:02:03,4", RaceTime.format(3_723_456))
        assertEquals("+1,4 s", RaceTime.signedSeconds(1_450))
        assertEquals("-0,3 s", RaceTime.signedSeconds(-300))
        // no decimal point anywhere, Dutch readers do not use one
        for (ms in listOf(0L, 100, 59_999, 461_300, 3_599_900, 7_200_100)) assertTrue('.' !in RaceTime.format(ms) && '.' !in RaceTime.signedSeconds(ms), "$ms")
    }
}
