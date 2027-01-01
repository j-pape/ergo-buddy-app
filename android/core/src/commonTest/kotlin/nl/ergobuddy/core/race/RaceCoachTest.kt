package nl.ergobuddy.core.race

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.race.RaceCue.Kind
import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RaceCoachTest {
    private fun state(course: RaceCourse, tMs: Long, metres: Double, gap: Double? = null, status: RaceStatus = RaceStatus.RUNNING): RaceState {
        val m = metres.coerceIn(0.0, course.totalMetres.toDouble())
        val leg = course.legs.indices.lastOrNull { course.legStart(it) <= m && (m < course.legStart(it + 1) || it == course.legs.lastIndex) } ?: 0
        return RaceState(
            status = status, elapsedMs = tMs, leg = leg, legMetres = m - course.legStart(leg), courseMetres = m, hardMetres = m, remainingMetres = course.totalMetres - m,
            remainingHardMetres = course.totalMetres - m, inEasyLeg = !course.legs[leg].hard, legTimesMs = emptyList(), finishMs = null, scoredMs = null,
            speedMps = null, splitSec = null, powerW = null, spm = null, projectedFinishMs = null, projectedScoredMs = null,
            ghostCourseMetres = null, ghostGap = gap?.let { RaceGap(null, it) }, dataGap = false, longestSilenceMs = 0, machineMetres = null,
        )
    }

    /** What is said, and when (whole seconds), for a rower at a steady [mps] who is looked at every 250 ms. */
    private fun said(course: RaceCourse, mps: Double, ghost: Boolean = false, gapAt: (Double) -> Double? = { null }): List<Pair<Int, RaceCue>> {
        val coach = RaceCoach(course, ghost)
        val out = ArrayList<Pair<Int, RaceCue>>()
        var t = 0L
        while (t * mps / 1000 < course.totalMetres) {
            val m = t * mps / 1000
            for (c in coach.onState(state(course, t, m, gapAt(m)))) out += (t / 1000).toInt() to c
            t += 250
        }
        return out
    }

    private fun kinds(l: List<Pair<Int, RaceCue>>) = l.map { it.second.kind to it.second.metres }

    @Test fun fiveHundredMetres() {
        val l = said(RaceCourse.M500, 500 / 105.0)
        assertEquals(listOf(Kind.RHYTHM, Kind.QUARTER, Kind.HALFWAY), l.map { it.second.kind })
        assertEquals(listOf(15, 26, 52), l.map { it.first })
    }

    @Test fun oneKilometreSaysHalfwayAndTheDistanceInOneSentence() {
        val l = said(RaceCourse.M1000, 1000 / 215.0)
        assertEquals(listOf(Kind.RHYTHM to 0, Kind.QUARTER to 0, Kind.HALFWAY_TO_GO to 500), kinds(l))
    }

    @Test fun twoKilometres() {
        val l = said(RaceCourse.M2000, 2000 / 450.0)
        assertEquals(listOf(Kind.RHYTHM to 0, Kind.QUARTER to 0, Kind.HALFWAY_TO_GO to 1000, Kind.TO_GO to 500), kinds(l))
        assertEquals(listOf(15, 112, 225, 337), l.map { it.first })
    }

    @Test fun sixKilometresCallsEveryKilometre() {
        val l = said(RaceCourse.M6000, 6000 / 1380.0)
        assertEquals(
            listOf(
                Kind.RHYTHM to 0, Kind.TO_GO to 5000, Kind.QUARTER to 0, Kind.TO_GO to 4000, Kind.HALFWAY_TO_GO to 3000, Kind.TO_GO to 2000, Kind.TO_GO to 1000,
                Kind.TO_GO to 500,
            ),
            kinds(l),
        )
    }

    @Test fun brokenTwoKilometreHasNoHalfwayAndSaysTheThreeParts() {
        val l = said(RaceCourse.BROKEN_2000, 2000 / 470.0)
        assertEquals(listOf(Kind.RHYTHM, Kind.QUARTER, Kind.FIRST_HARD_DONE, Kind.HUNDRED_EASY, Kind.HARD_AGAIN), l.map { it.second.kind })
        // the quarter is 500 m along the course, which is inside the first hard part (the course counts its easy part in its 2000 m)
        assertTrue(RaceCourse.BROKEN_2000.legStart(1) > 500)
    }

    @Test fun theFinishAndTheRecordAreSeparateAndOnce() {
        val coach = RaceCoach(RaceCourse.M2000)
        assertNotNull(coach.finish())
        assertNull(coach.finish(), "once")
        assertEquals(RaceCue(Kind.RECORD), RaceCoach.record(true))
        assertNull(RaceCoach.record(false))
    }

    @Test fun aStoppedRaceAndTheTimeBeforeTheGoSayNothing() {
        val coach = RaceCoach(RaceCourse.M2000)
        assertTrue(coach.onState(state(RaceCourse.M2000, 40_000, 500.0, status = RaceStatus.STOPPED)).isEmpty())
        assertTrue(coach.onState(state(RaceCourse.M2000, 0, 0.0, status = RaceStatus.WAITING)).isEmpty())
    }

    @Test fun aBluetoothGapThatSkipsPointsGivesNoBurst() {
        val course = RaceCourse.M2000
        val coach = RaceCoach(course)
        var spoken = 0
        // the first look comes late: the rhythm line (due at 15 s) is too old to say; then a short silence over the quarter: said, less than 25 m late
        spoken += coach.onState(state(course, 60_000, 380.0)).size
        assertEquals(0, spoken, "a stale rhythm line is skipped, not said late")
        spoken += coach.onState(state(course, 70_000, 510.0)).size
        assertEquals(1, spoken, "the quarter")
        // a long silence over halfway and 500 to go: too old, nothing at all and nothing later
        assertTrue(coach.onState(state(course, 400_000, 1600.0)).isEmpty())
        assertTrue(coach.onState(state(course, 401_000, 1604.0)).isEmpty())
    }

    @Test fun aGapThatJumpsOverSeveralPointsSaysOnlyTheMostImportantFreshOne() {
        val course = RaceCourse.M6000
        val coach = RaceCoach(course)
        coach.onState(state(course, 14_000, 60.0))
        // 3010 m: the quarter, 5000 to go and 4000 to go are behind it, only the halfway sentence is fresh
        assertEquals(listOf(RaceCue(Kind.HALFWAY_TO_GO, 3000)), coach.onState(state(course, 700_000, 3010.0)))
    }

    @Test fun twoLinesCloseTogetherDropTheLessImportantOne() {
        val course = RaceCourse.M500
        val coach = RaceCoach(course)
        // the quarter and the rhythm line come due in the same look: only the more important quarter is said
        assertEquals(listOf(RaceCue(Kind.QUARTER)), coach.onState(state(course, 16_000, 130.0)))
        // a cue within the minimum gap after it is dropped, not delayed
        assertTrue(coach.onState(state(course, 17_000, 140.0)).isEmpty())
    }

    private fun ghostRun(gaps: List<Pair<Int, Double>>): List<Pair<Int, Kind>> {
        val course = RaceCourse.M2000
        val coach = RaceCoach(course, ghostLines = true)
        val out = ArrayList<Pair<Int, Kind>>()
        var gapIndex = 0
        var gap = 0.0
        for (s in 20..300) {
            while (gapIndex < gaps.size && gaps[gapIndex].first <= s) { gap = gaps[gapIndex].second; gapIndex++ }
            // 3.5 m/s from 100 m on: far from every distance line
            for (c in coach.onState(state(course, s * 1000L, 100.0 + s * 3.5, gap))) if (c.kind == Kind.OVERTAKE || c.kind == Kind.FALLBACK) out += s to c.kind
        }
        return out
    }

    @Test fun ghostLinesHaveHysteresisAndAMinimumInterval() {
        // behind, then ahead: you pass it; a flutter around level says nothing; later it comes back
        val l = ghostRun(listOf(20 to -6.0, 60 to 1.0, 62 to -1.0, 64 to 2.0, 66 to 4.0, 70 to 1.0, 72 to -2.0, 74 to 2.0, 150 to -5.0))
        assertEquals(listOf(Kind.OVERTAKE, Kind.FALLBACK), l.map { it.second })
        assertEquals(66, l[0].first)
        assertEquals(150, l[1].first)
        // never chattering: two boats side by side, within the band
        assertTrue(ghostRun((20..280).map { it to if (it % 2 == 0) 2.0 else -2.0 }).isEmpty())
    }

    @Test fun noGhostLinesWithoutAGhostFlagAndNotInTheLastStretch() {
        val course = RaceCourse.M2000
        val plain = RaceCoach(course, ghostLines = false)
        plain.onState(state(course, 100_000, 400.0, -8.0))
        assertTrue(plain.onState(state(course, 101_000, 405.0, 8.0)).isEmpty())
        val coach = RaceCoach(course, true)
        coach.onState(state(course, 300_000, 1850.0, -8.0))
        assertTrue(coach.onState(state(course, 305_000, 1910.0, 8.0)).isEmpty(), "within 100 m of the finish")
    }

    @Test fun everySentenceHasAClipAndTheTextsAreTheApprovedOnes() {
        val clips = VoiceTemplates.of(Language.DUTCH).requiredClips().values.toSet()
        fun text(cue: RaceCue) = VoiceTemplates.of(Language.DUTCH).race(cue)!!.text
        val expected = listOf(
            RaceCue(Kind.RHYTHM) to "Zoek je ritme.", RaceCue(Kind.QUARTER) to "Een kwart zit erop!", RaceCue(Kind.HALFWAY) to "Halverwege.",
            RaceCue(Kind.HALFWAY_TO_GO, 500) to "Halverwege, nog vijfhonderd meter.", RaceCue(Kind.HALFWAY_TO_GO, 1000) to "Halverwege, nog duizend meter.",
            RaceCue(Kind.HALFWAY_TO_GO, 3000) to "Halverwege, nog drieduizend meter.", RaceCue(Kind.TO_GO, 5000) to "Nog vijfduizend meter.",
            RaceCue(Kind.TO_GO, 4000) to "Nog vierduizend meter.", RaceCue(Kind.TO_GO, 3000) to "Nog drieduizend meter.", RaceCue(Kind.TO_GO, 2000) to "Nog tweeduizend meter.",
            RaceCue(Kind.TO_GO, 1000) to "Nog duizend meter.", RaceCue(Kind.TO_GO, 500) to "Nog vijfhonderd meter.", RaceCue(Kind.OVERTAKE) to "Je haalt je spook in!",
            RaceCue(Kind.FALLBACK) to "Je spook komt terug.", RaceCue(Kind.FINISH) to "Finish! Roei rustig uit.", RaceCue(Kind.RECORD) to "Nieuw persoonlijk record!",
            RaceCue(Kind.FIRST_HARD_DONE) to "Eerste harde stuk klaar, rustig aan.", RaceCue(Kind.HUNDRED_EASY) to "Nog honderd meter rustig, dan weer hard.",
            RaceCue(Kind.HARD_AGAIN) to "Weer hard!",
        )
        for ((cue, t) in expected) {
            assertEquals(t, text(cue))
            assertTrue(t in clips, "no clip for: $t")
        }
        for (c in RaceCourse.ALL) for ((_, cue) in said(c, c.totalMetres / 400.0, ghost = true)) assertNotNull(VoiceTemplates.of(Language.DUTCH).race(cue))
    }
}
