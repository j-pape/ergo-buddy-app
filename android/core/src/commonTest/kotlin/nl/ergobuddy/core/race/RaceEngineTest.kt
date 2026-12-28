package nl.ergobuddy.core.race

import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RaceEngineTest {
    private val go = 10_000L

    /** A rower who gives a sample every second with a stroke every two seconds; [power] may depend on the state (the easy leg). */
    private class Rower(val engine: RaceEngine, var t: Long, val power: (RaceState) -> Double) {
        var strokes = 0
        var state: RaceState = engine.tick(t)
        fun second(distance: Double? = null) {
            t += 1000
            if ((t / 1000) % 2 == 0L) strokes++
            state = engine.onSample(WorkoutSample(t, power(state), 24.0, null, distance, strokes))
            state = engine.tick(t)
        }
        fun until(max: Int = 3000, stop: (RaceState) -> Boolean) {
            var n = 0
            while (!stop(state) && n++ < max) second()
        }
    }

    private fun rower(course: RaceCourse, watts: Double, ghost: RaceTrack? = null, from: Long = 0): Rower {
        val engine = RaceEngine(course, ghost)
        engine.start(go)
        return Rower(engine, go + from) { watts }
    }

    private fun speed(w: Double) = RowingPhysics.speedFromPower(w)

    @Test fun aSteadyRowerFinishesAtTheExactMoment() {
        val r = rower(RaceCourse.M2000, 200.0)
        r.until { it.status == RaceStatus.FINISHED }
        // the boat stands still until the first sample, one second after the go
        val expected = 1000 + 2000 / speed(200.0) * 1000
        assertEquals(RaceStatus.FINISHED, r.state.status)
        assertTrue(abs(r.state.finishMs!! - expected) < 3, "${r.state.finishMs} against $expected")
        assertEquals(r.state.finishMs, r.state.scoredMs)
        assertEquals(2000.0, r.state.courseMetres)
        assertEquals(0.0, r.state.remainingMetres)
        assertEquals(r.state.finishMs, r.engine.track.finishMs)
    }

    @Test fun theFinishIsFoundInsideTheSampleIntervalNotAtTheNextSample() {
        val r = rower(RaceCourse.M500, 200.0)
        r.until { it.status == RaceStatus.FINISHED }
        val finish = r.state.finishMs!!
        assertTrue(finish % 1000 != 0L, "$finish is not on a whole second")
        assertTrue(finish < r.t - go, "the finish is before the sample that showed it")
    }

    @Test fun samplesFromBeforeTheGoCountForNothing() {
        val engine = RaceEngine(RaceCourse.M500)
        // somebody is rowing hard during the countdown
        var strokes = 0
        for (s in 1..8) {
            if (s % 2 == 0) strokes++
            assertEquals(RaceStatus.WAITING, engine.onSample(WorkoutSample(go - 9000 + s * 1000L, 400.0, 30.0, null, null, strokes)).status)
        }
        engine.start(go)
        val r = Rower(engine, go) { 200.0 }
        r.strokes = strokes
        r.until { it.status == RaceStatus.FINISHED }
        val expected = 1000 + 500 / speed(200.0) * 1000
        assertTrue(abs(r.state.finishMs!! - expected) < 3, "no flying start: ${r.state.finishMs} against $expected")
    }

    @Test fun aMachineThatRestartsInTheRaceKeepsTheRaceAndItsLoggedDistanceGoingOn() {
        val a = rower(RaceCourse.M500, 200.0)
        val b = rower(RaceCourse.M500, 200.0)
        var metres = 0.0
        var last = 0.0
        repeat(400) { i ->
            // the machine loses its power after 60 s, is silent for 30 s and counts from 0 again
            val silent = i in 60..89
            metres = if (i < 60) i * 3.0 else (i - 90) * 3.0
            if (!silent) {
                if (a.state.status != RaceStatus.FINISHED) a.second(distance = metres)
                a.state.machineMetres?.let { assertTrue(it >= last, "never back: $it after $last"); last = it }
            } else if (a.state.status != RaceStatus.FINISHED) { a.t += 1000; a.state = a.engine.tick(a.t) }
            if (b.state.status != RaceStatus.FINISHED) {
                if (silent) { b.t += 1000; b.state = b.engine.tick(b.t) } else b.second(distance = null)
            }
        }
        assertEquals(b.state.finishMs, a.state.finishMs)
        assertTrue(a.state.machineMetres!! > 170.0, "went on from where it was: ${a.state.machineMetres}")
    }

    @Test fun theMachinesOwnDistanceIsNeverUsedOnlyLogged() {
        val a = rower(RaceCourse.M500, 200.0)
        val b = rower(RaceCourse.M500, 200.0)
        repeat(400) { i ->
            if (a.state.status != RaceStatus.FINISHED) a.second(distance = 5000.0 + i * 99.0)
            if (b.state.status != RaceStatus.FINISHED) b.second(distance = null)
        }
        assertEquals(a.state.finishMs, b.state.finishMs)
        assertNotNull(a.state.machineMetres)
        assertTrue(a.state.machineMetres!! > 99.0, "counted from the first sample: ${a.state.machineMetres}")
        assertNull(b.state.machineMetres)
        assertEquals(a.state.machineMetres, a.engine.run().machineMetres)
    }

    @Test fun aSilenceOfFiveSecondsIsAGapAndFourPointNineIsNot() {
        val ok = rower(RaceCourse.M1000, 200.0)
        repeat(10) { ok.second() }
        ok.t += 3900 // 4.9 s without a sample
        ok.second()
        assertFalse(ok.state.dataGap)
        val gap = rower(RaceCourse.M1000, 200.0)
        repeat(10) { gap.second() }
        gap.t += 4000 // 5 s
        gap.second()
        assertTrue(gap.state.dataGap)
        assertTrue(gap.state.longestSilenceMs >= 5000)
        gap.until { it.status == RaceStatus.FINISHED }
        assertTrue(gap.engine.run().dataGap, "it stays, also at the finish")
    }

    @Test fun aSilenceIsSeenByTheClockAlreadyAndAtTheStart() {
        val r = rower(RaceCourse.M1000, 200.0)
        val s = r.engine.tick(go + 5_000)
        assertTrue(s.dataGap, "nothing at all for 5 s after the go")
        val quiet = rower(RaceCourse.M1000, 200.0)
        repeat(5) { quiet.second() }
        assertFalse(quiet.engine.tick(go + 5_000 + 4_999).dataGap)
        assertTrue(quiet.engine.tick(go + 5_000 + 5_000).dataGap)
    }

    @Test fun aBoatThatIsNotPulledStopsAfterTheHoldInsteadOfCoasting() {
        val r = rower(RaceCourse.M2000, 200.0)
        repeat(60) { r.second() }
        val at = r.state.courseMetres
        val later = r.engine.tick(r.t + 30_000)
        // power is believed for 4 s after the last sample: not the 6.5 s of a workout
        assertEquals(at + speed(200.0) * 4, later.courseMetres, 0.6)
    }

    @Test fun theBrokenTwoKilometreScoresOnlyTheHardLegs() {
        val r = Rower(RaceEngine(RaceCourse.BROKEN_2000).also { it.start(go) }, go) { s -> if (s.leg == 1) 80.0 else 250.0 }
        r.until { it.status == RaceStatus.FINISHED }
        val s = r.state
        assertEquals(3, s.legTimesMs.size)
        assertEquals(s.legTimesMs[0] + s.legTimesMs[2], s.scoredMs)
        assertEquals(s.legTimesMs.sum(), s.finishMs)
        assertTrue(s.legTimesMs[1] > s.legTimesMs[2], "the easy 500 m take longer than the hard 500 m: ${s.legTimesMs}")
        assertTrue(abs(s.legTimesMs[0] - (1000 + 1000 / speed(250.0) * 1000)) < 3)
        // the rower changes power a sample after the leg began: within a second of the ideal
        assertTrue(abs(s.legTimesMs[1] - 500 / speed(80.0) * 1000) < 1200, "${s.legTimesMs[1]}")
        assertEquals(listOf(true, false, true), RaceCourse.BROKEN_2000.legs.map { it.hard })
    }

    @Test fun theStateKnowsTheEasyLegAndTheHardMetres() {
        val r = Rower(RaceEngine(RaceCourse.BROKEN_2000).also { it.start(go) }, go) { s -> if (s.leg == 1) 80.0 else 250.0 }
        r.until { it.leg == 1 && it.legMetres > 100 }
        assertTrue(r.state.inEasyLeg)
        assertEquals(1000.0, r.state.hardMetres)
        assertEquals(500.0, r.state.remainingHardMetres)
        assertTrue(r.state.remainingMetres in 800.0..900.0, "${r.state.remainingMetres}")
    }

    @Test fun stoppingKeepsWhereTheRowerWasAndGivesNoTime() {
        val r = rower(RaceCourse.M2000, 200.0)
        repeat(60) { r.second() }
        val s = r.engine.stop(r.t)
        assertEquals(RaceStatus.STOPPED, s.status)
        assertNull(s.finishMs)
        assertNull(s.scoredMs)
        val run = r.engine.run()
        assertNull(run.checkpointsMs)
        assertTrue(run.courseMetres in 200.0..300.0, "${run.courseMetres}")
        // nothing changes after that
        assertEquals(run.courseMetres, r.engine.tick(r.t + 60_000).courseMetres)
    }

    @Test fun theGhostGapIsInSecondsAndMetresOnTheSameHardMetres() {
        val ghost = RaceTrack.constantPace(RaceCourse.M2000, 480_000)!!
        val r = rower(RaceCourse.M2000, 300.0, ghost)
        r.until { it.courseMetres >= 1000.0 }
        val s = r.state
        // 300 W is about 5.45 m/s: well ahead of 4.17 m/s
        assertTrue(s.ghostGap!!.seconds!! > 20, "${s.ghostGap}")
        assertTrue(s.ghostGap!!.metres!! > 100, "${s.ghostGap}")
        assertEquals(ghost.courseMetresAt(s.elapsedMs), s.ghostCourseMetres!!, 1e-6)
        val noGhost = rower(RaceCourse.M2000, 300.0)
        noGhost.second()
        assertNull(noGhost.state.ghostGap)
        assertNull(noGhost.state.ghostCourseMetres)
    }

    @Test fun theProjectionIsCloseToTheEndOfASteadyRace() {
        val r = rower(RaceCourse.M2000, 200.0)
        r.until { it.courseMetres >= 500.0 }
        val projected = r.state.projectedFinishMs!!
        r.until { it.status == RaceStatus.FINISHED }
        assertTrue(abs(projected - r.state.finishMs!!) < 2500, "projected $projected, finish ${r.state.finishMs}")
        assertNull(r.state.projectedFinishMs, "none once it is over")
    }

    @Test fun theProjectionOfTheBrokenTwoKilometreCountsOnlyHardTime() {
        val r = Rower(RaceEngine(RaceCourse.BROKEN_2000).also { it.start(go) }, go) { s -> if (s.leg == 1) 80.0 else 250.0 }
        r.until { it.courseMetres >= 600.0 }
        val projected = r.state.projectedScoredMs!!
        r.until { it.status == RaceStatus.FINISHED }
        assertTrue(abs(projected - r.state.scoredMs!!) < 4000, "projected $projected, scored ${r.state.scoredMs}")
    }

    @Test fun theTrackHoldsTheCheckpointsOfAFinishedRace() {
        val r = rower(RaceCourse.M1000, 220.0)
        assertNull(r.engine.run().checkpointsMs)
        r.until { it.status == RaceStatus.FINISHED }
        val run = r.engine.run()
        assertEquals(10, run.checkpointsMs!!.size)
        assertEquals(run.finishMs, run.checkpointsMs!!.last())
        val ghost = RaceTrack.fromCheckpoints(RaceCourse.M1000, run.checkpointsMs!!)!!
        // racing the same race again: no gap at the end
        val again = rower(RaceCourse.M1000, 220.0, ghost)
        again.until { it.courseMetres >= 900.0 }
        assertTrue(abs(again.state.ghostGap!!.seconds!!) < 0.2, "${again.state.ghostGap}")
    }

    @Test fun nothingHappensBeforeTheGo() {
        val engine = RaceEngine(RaceCourse.M500)
        val s = engine.tick(5_000)
        assertEquals(RaceStatus.WAITING, s.status)
        assertEquals(0L, s.elapsedMs)
        assertFalse(s.dataGap)
        assertNull(s.projectedFinishMs)
    }

    /** Easy paddling at 14 strokes a minute (4.3 s between strokes) with a WaterRower that reports every 2 s: the boat must not stutter. */
    @Test fun theEasyLegIsNotCutByTheShortHoldOfTheHardLegs() {
        val engine = RaceEngine(RaceCourse.BROKEN_2000)
        engine.start(go)
        var t = go
        var state = engine.tick(t)
        while (state.status == RaceStatus.RUNNING && t < go + 2_000_000) {
            t += 2000
            val watts = if (state.leg == 1) 70.0 else 260.0
            // hard: a stroke every 2 s; easy: every 4.3 s
            val strokes = if (state.leg == 1) ((t - go) / 4300).toInt() + 1000 else ((t - go) / 2000).toInt()
            state = engine.onSample(WorkoutSample(t, watts, if (state.leg == 1) 14.0 else 30.0, null, null, strokes))
            state = engine.tick(t)
        }
        assertEquals(RaceStatus.FINISHED, state.status)
        val ideal = 500 / speed(70.0) * 1000
        // within one sample of the ideal (the power is changed a sample late); a hold of 4 s would add many seconds of standing still
        assertTrue(abs(state.legTimesMs[1] - ideal) < 4000, "easy leg ${state.legTimesMs[1]} against $ideal")
    }
}
