package nl.ergobuddy.core.race

import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RaceSessionTest {
    private fun row(course: RaceCourse, watts: Double): Pair<RaceEngine, RaceRecorder> {
        val engine = RaceEngine(course)
        val recorder = RaceRecorder(course)
        engine.start(10_000)
        var t = 10_000L
        var strokes = 0
        var state = engine.tick(t)
        while (state.status == RaceStatus.RUNNING && t < 3_000_000) {
            t += 1000
            if ((t / 1000) % 2 == 0L) strokes++
            val w = if (state.inEasyLeg) watts * 0.4 else watts
            val s = WorkoutSample(t, w, 24.0, 150.0, null, strokes)
            state = engine.onSample(s)
            recorder.onSample(s, engine)
            state = engine.tick(t)
        }
        return engine to recorder
    }

    private fun game(engine: RaceEngine) = engine.run().let { r ->
        RaceGame(r.courseId, true, r.dataGap, r.finishMs, r.scoredMs, r.legTimesMs, r.checkpointsMs.orEmpty())
    }

    @Test fun aRaceIsAnOrdinarySessionWithNoTargetAndNoCompliance() {
        val (engine, recorder) = row(RaceCourse.M2000, 230.0)
        val record = recorder.build(engine, 1_798_000_000_000, RecordingSource(demo = false, machineKind = "PM5", heartRateSource = RecordingSource.STRAP), game(engine))!!
        assertEquals("race-2000", record.workoutId)
        assertEquals("Race 2 km", record.workoutName)
        assertNull(record.timeInTargetPct)
        assertNull(record.ftpCandidateW)
        assertNull(record.ftpUsedW)
        assertTrue(record.completed)
        assertEquals(1, record.blocks.size)
        val block = record.blocks.single()
        assertEquals(BlockKind.INTERVAL, block.kind)
        assertEquals("", block.targetText)
        assertNull(block.inTargetPct)
        assertTrue(record.distanceM!! in 1990..2010, "${record.distanceM}")
        assertTrue(record.samples.isNotEmpty())
        assertEquals("race", record.game!!.type)
        assertEquals(RaceGame.from(record.game)!!.scoredMs, engine.run().scoredMs)
    }

    @Test fun theBrokenTwoKilometreHasHardLegsAsIntervalsAndTheEasyLegAsRest() {
        val (engine, recorder) = row(RaceCourse.BROKEN_2000, 250.0)
        val record = recorder.build(engine, 1, null, game(engine))!!
        assertEquals("Broken 2k", record.workoutName)
        assertEquals(listOf(BlockKind.INTERVAL, BlockKind.REST, BlockKind.INTERVAL), record.blocks.map { it.kind })
        assertTrue(record.blocks.all { it.targetText.isEmpty() && it.inTargetPct == null })
        assertEquals(listOf("race-broken-2000"), listOf(record.workoutId))
    }

    @Test fun nothingRowedGivesNoRecord() {
        val engine = RaceEngine(RaceCourse.M500)
        assertNull(RaceRecorder(RaceCourse.M500).build(engine, 1, null, game(engine)))
    }

    @Test fun theNamesAreTheOnesTheWebsiteShows() {
        assertEquals(listOf("Race 500 m", "Race 1 km", "Race 2 km", "Race 6 km", "Broken 2k"), RaceCourse.ALL.map { RaceNames.sessionName(it) })
        assertTrue(RaceNames.isRace("race-broken-2000") && RaceNames.isRace("race-500"))
        assertTrue(!RaceNames.isRace("race-1234") && !RaceNames.isRace("duur-45") && !RaceNames.isRace(null))
    }

    @Test fun theTargetSuggestionIsAShareOfTheFtpToTheSecond() {
        // 115 % of 200 W is 230 W: 7:40 over 2 km, split 1:55
        assertEquals(230, RaceTargets.suggestedWatts(RaceCourse.M2000, 200))
        assertEquals(460_000L, RaceTargets.suggestedMs(RaceCourse.M2000, 200))
        assertEquals(115, RaceTargets.splitSec(RaceCourse.M2000, 460_000))
        assertEquals(230, RaceTargets.watts(RaceCourse.M2000, 460_000))
        assertEquals(listOf(170, 130, 115, 100, 110), RaceCourse.ALL.map { RaceTargets.percentOfFtp(it) })
        assertNull(RaceTargets.suggestedMs(RaceCourse.M2000, null))
        assertNull(RaceTargets.suggestedMs(RaceCourse.M2000, 0))
        // the broken 2k counts its 1500 hard metres
        assertEquals(RaceTargets.msAtWatts(RaceCourse.BROKEN_2000, 220), RaceTargets.suggestedMs(RaceCourse.BROKEN_2000, 200))
    }

    @Test fun theGapTrendIsMetresPerTenSecondsOverTheLastSeconds() {
        val t = GapTrend()
        assertNull(t.metresPer10s())
        for (s in 0..12) t.add(s * 1000L, 5.0 + s * 0.03)
        val trend = t.metresPer10s()
        assertNotNull(trend)
        assertEquals(0.3, trend, 0.05)
        val losing = GapTrend()
        for (s in 0..12) losing.add(s * 1000L, 5.0 - s * 0.05)
        assertTrue(losing.metresPer10s()!! < -0.4)
    }

    @Test fun theCameraKeepsThePackInViewAndNeverShowsPastTheCourse() {
        val w = RaceCamera.window(listOf(1210.0, 1200.0), 2000)
        assertEquals(RaceCamera.WIDTH_M, w.width, 1e-9)
        assertTrue(w.lo < 1200 && w.hi > 1210)
        // a short race shows all of it
        val short = RaceCamera.window(listOf(10.0), 500)
        assertTrue(short.lo <= 0 && short.hi >= 180)
        // at the end the window stops at the finish with room to spare
        val end = RaceCamera.window(listOf(1990.0, 1985.0), 2000)
        assertTrue(end.hi <= 2025.0 + 1e-9 && end.hi >= 2000)
        // boats far apart widen it, up to a limit
        val wide = RaceCamera.window(listOf(1000.0, 1300.0), 2000)
        assertTrue(wide.width > RaceCamera.WIDTH_M && wide.lo < 1000 && wide.hi > 1300)
        assertEquals(RaceCamera.MAX_WIDTH_M, RaceCamera.window(listOf(500.0, 1500.0), 2000).width, 1e-9)
        assertEquals(25, RaceCamera.tickEvery(w))
    }

    @Test
    fun withOthersTheCameraFollowsTheOwnBoatWhoeverStoppedOrRanAway() {
        for (own in listOf(60.0, 300.0, 760.0, 1400.0, 1990.0)) {
            val others = listOf(own, 0.0, own - 700, own + 900, own - 30, own + 15).map { it.coerceIn(0.0, 2000.0) }
            val w = RaceCamera.window(others, 2000, own = own)
            val at = (own - w.lo) / w.width
            assertTrue(at in 0.25 - 1e-9..0.9 + 1e-9, "own at $own shows at $at of $w")
            assertTrue(w.width <= RaceCamera.MAX_WIDTH_M, "$w")
        }
        // who is far away does not widen the view
        assertEquals(RaceCamera.WIDTH_M, RaceCamera.window(listOf(1500.0, 1490.0, 760.0), 2000, own = 1500.0).width, 1e-9)
    }

    @Test
    fun inSecondsTheOwnBoatStaysInViewToo() {
        for ((own, others) in listOf(0.0 to listOf(0.0, 2.0, 300.0), 12.0 to listOf(0.0, 4.0, 12.0, 400.0), 90.0 to listOf(0.0, 90.0, 91.0))) {
            val w = RaceCamera.timeWindow(others, own)
            val at = (-own - w.lo) / w.width
            assertTrue(at in 0.25..0.9, "own $own s behind shows at $at of $w")
        }
    }
}
