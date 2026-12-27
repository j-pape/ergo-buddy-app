package nl.ergobuddy.core.slingshot

import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlingshotEngineTest {
    private val go = 100_000L

    private fun sample(t: Long, count: Int?, power: Double? = 150.0, spm: Double? = 24.0, hr: Double? = null) = WorkoutSample(t, power, spm, hr, null, count)

    /** A rower with a sample every second and a stroke every two seconds, from [from] on. */
    private fun row(engine: SlingshotEngine, from: Long, to: Long, watts: Double = 150.0, counter: IntArray = intArrayOf(0)): List<SlingshotUpdate> {
        val out = ArrayList<SlingshotUpdate>()
        var t = from
        while (t <= to) {
            if ((t - go) % 2000 == 0L) counter[0]++
            out += engine.onSample(sample(t, counter[0], watts))
            t += 1000
        }
        return out
    }

    @Test fun aSteadyRowerScoresTheWattsOfEveryStrokeAdded() {
        val e = SlingshotEngine()
        e.start(go)
        val counter = intArrayOf(0)
        row(e, go - 3000, go - 1000, counter = counter)
        row(e, go, go + 29_999, counter = counter)
        // the round ends at 30 s: strokes at 0, 2, ... 28 s (15 strokes) of 150 W
        val end = e.tick(go + 30_000)
        assertEquals(1, end.roundsEnded.size)
        assertEquals(RoundScore(1, 15 * 150, 15, false), end.roundsEnded[0])
        assertEquals(225, end.roundsEnded[0].metres)
    }

    @Test fun theDistanceIsCutOffNotRounded() {
        assertEquals(343, SlingshotConfig.metres(3436))
        assertEquals(0, SlingshotConfig.metres(9))
        assertEquals(10, SlingshotConfig.metres(109))
    }

    @Test fun theGameDistanceIsTheSumOfTheTotalsDividedAndNotTheSumOfTheDistances() {
        val rounds = listOf(RoundScore(1, 1005, 10, false), RoundScore(2, 1005, 10, false))
        val a = SlingshotAttempt(rounds, emptyList())
        assertEquals(2010, a.total)
        assertEquals(201, a.metres)
        assertEquals(200, rounds.sumOf { it.metres })
    }

    @Test fun aStrokeReportedInTheRestIsNotCredited() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go + 1000, 1))
        val u = e.onSample(sample(go + 31_000, 2))
        assertEquals(emptyList(), u.credits)
        assertEquals(0, u.roundsEnded.single().total)
        assertEquals(SlingshotPhase.REST, u.state.phase)
    }

    @Test fun aStrokeReportedAtTheLastMillisecondCountsAndAtTheEndDoesNot() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go, 0))
        val inside = e.onSample(sample(go + 29_999, 1, power = 200.0))
        assertEquals(1, inside.credits.size)
        val outside = e.onSample(sample(go + 30_000, 2, power = 200.0))
        assertEquals(emptyList(), outside.credits)
        assertEquals(200, outside.roundsEnded.single().total)
    }

    @Test fun aGapOfTheCounterUsesTheMeanOfThePowerBeforeAndAfter() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go, 0, power = 100.0))
        val u = e.onSample(sample(go + 2000, 2, power = 200.0))
        assertEquals(listOf(150, 150), u.credits.map { it.watts })
        assertEquals(300, u.state.total)
        assertEquals(2, u.state.strokes)
    }

    @Test fun aSingleStrokeCreditsTheWattsOfThatPacket() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go, 0, power = 100.0))
        val u = e.onSample(sample(go + 1000, 1, power = 180.0))
        assertEquals(listOf(180), u.credits.map { it.watts })
        assertEquals(180, u.state.lastStrokeWatts)
    }

    @Test fun aJumpOfTheCounterCreditsAtMostThreeStrokes() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go, 10, power = 100.0))
        val u = e.onSample(sample(go + 1000, 20, power = 100.0))
        assertEquals(3, u.credits.size)
        assertEquals(300, u.state.total)
    }

    @Test fun aCounterThatGoesBackStartsOverWithoutCredit() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go, 50))
        val back = e.onSample(sample(go + 1000, 0))
        assertEquals(emptyList(), back.credits)
        val next = e.onSample(sample(go + 2000, 1))
        assertEquals(1, next.credits.size)
    }

    @Test fun withoutPowerAStrokeEarnsNothingAndNothingIsMadeUp() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go, 0, power = null))
        val u = e.onSample(sample(go + 1000, 1, power = null))
        assertEquals(emptyList(), u.credits)
        assertEquals(0, u.state.total)
    }

    @Test fun aSilenceOfFiveSecondsMarksTheRoundAndStillCounts() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go + 1000, 0))
        e.onSample(sample(go + 2000, 1))
        val after = e.onSample(sample(go + 7000, 2))
        assertTrue(after.state.interrupted)
        assertEquals(300, after.state.total)
        val end = e.tick(go + 30_000)
        assertEquals(RoundScore(1, 300, 2, true), end.roundsEnded.single())
    }

    @Test fun aSilenceOfJustUnderFiveSecondsIsFine() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go + 1000, 0))
        e.onSample(sample(go + 5999, 1))
        assertFalse(e.state(go + 6000).interrupted)
    }

    @Test fun aSilenceAtTheEndOfTheRoundMarksItToo() {
        val e = SlingshotEngine()
        e.start(go)
        row(e, go, go + 24_000)
        val end = e.tick(go + 30_000)
        assertTrue(end.roundsEnded.single().interrupted)
    }

    @Test fun aRoundWithoutAnySampleIsInterrupted() {
        val e = SlingshotEngine()
        e.start(go)
        val end = e.tick(go + 30_000)
        assertEquals(RoundScore(1, 0, 0, true), end.roundsEnded.single())
    }

    @Test fun theRoundsFollowEachOtherEveryFiftySeconds() {
        val e = SlingshotEngine()
        e.start(go)
        assertEquals(SlingshotPhase.WAITING, e.state(go - 1).phase)
        val pull1 = e.tick(go).state
        assertEquals(SlingshotPhase.PULLING, pull1.phase)
        assertEquals(1, pull1.round)
        assertEquals(30_000, pull1.msLeftInPhase)
        val rest1 = e.tick(go + 30_000).state
        assertEquals(SlingshotPhase.REST, rest1.phase)
        assertEquals(20_000, rest1.msLeftInPhase)
        assertEquals(1, rest1.round)
        val pull2 = e.tick(go + 50_000).state
        assertEquals(SlingshotPhase.PULLING, pull2.phase)
        assertEquals(2, pull2.round)
        val last = e.tick(go + 4 * 50_000 + 29_999).state
        assertEquals(5, last.round)
        assertEquals(SlingshotPhase.PULLING, last.phase)
        val finished = e.tick(go + 4 * 50_000 + 30_000)
        assertEquals(SlingshotPhase.FINISHED, finished.state.phase)
        assertEquals(5, finished.state.finished.size)
        assertEquals(listOf(5), finished.roundsEnded.map { it.round })
    }

    @Test fun aLateTickClosesEveryRoundThatPassedAndReportsEachOnce() {
        val e = SlingshotEngine()
        e.start(go)
        val late = e.tick(go + 3 * 50_000 + 5000)
        assertEquals(listOf(1, 2, 3), late.roundsEnded.map { it.round })
        assertEquals(4, late.state.round)
        assertEquals(emptyList(), e.tick(go + 3 * 50_000 + 6000).roundsEnded)
    }

    @Test fun theCounterKeepsRunningThroughTheRestSoOnlyNewStrokesCount() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go + 1000, 0))
        e.onSample(sample(go + 40_000, 7)) // rested: seven strokes in the rest, none of them credited
        val u = e.onSample(sample(go + 51_000, 8, power = 120.0))
        assertEquals(listOf(120), u.credits.map { it.watts })
        assertEquals(120, u.state.total)
    }

    @Test fun theLiveValuesAreTheLastOnesReported() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go + 1000, 0, spm = 23.6, hr = 141.2))
        val u = e.onSample(sample(go + 2000, 0, spm = null, hr = null))
        assertEquals(24, u.state.spm)
        assertEquals(141, u.state.heartRate)
    }

    @Test fun theCurveHoldsTheTotalAtTheEndOfEverySecond() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go, 0, power = 100.0))
        e.onSample(sample(go + 2500, 1, power = 100.0))
        e.onSample(sample(go + 4500, 2, power = 100.0))
        e.tick(go + 30_000)
        val curve = e.attempt().curves.single()
        assertEquals(30, curve.size)
        assertEquals(listOf(0, 0, 100, 100, 200), curve.take(5))
        assertEquals(200, curve.last())
    }

    @Test fun theGhostSaysAheadOrBehindWithoutNumbers() {
        val ghostRound = RoundScore(1, 300, 3, false)
        val ghost = SlingshotAttempt(listOf(ghostRound), listOf(List(30) { s -> if (s < 10) 0 else 300 }))
        val e = SlingshotEngine(ghost)
        e.start(go)
        assertNull(e.tick(go + 500).state.ahead) // both nothing yet
        e.onSample(sample(go, 0, power = 100.0))
        e.onSample(sample(go + 1000, 1, power = 100.0))
        assertEquals(true, e.tick(go + 2000).state.ahead)  // 100 against 0
        e.onSample(sample(go + 11_000, 1, power = 100.0))
        assertEquals(false, e.tick(go + 12_000).state.ahead) // 100 against 300
        e.onSample(sample(go + 13_000, 4, power = 150.0))
        assertEquals(true, e.tick(go + 14_000).state.ahead) // 100 + 450 against 300
    }

    @Test fun withoutAGhostThereIsNothingToCompare() {
        val e = SlingshotEngine()
        e.start(go)
        e.onSample(sample(go + 1000, 0))
        assertNull(e.onSample(sample(go + 2000, 1)).state.ahead)
    }

    @Test fun stoppingLeavesAnIncompleteAttemptThatIsNeverARecord() {
        val e = SlingshotEngine()
        e.start(go)
        row(e, go, go + 29_999)
        e.stop(go + 35_000)
        val a = e.attempt()
        assertEquals(1, a.rounds.size)
        assertFalse(a.complete)
        assertFalse(SlingshotRecords.countsAsRecord(a))
        assertEquals(SlingshotPhase.FINISHED, e.state(go + 40_000).phase)
    }

    private fun attempt(totals: List<Int>, demo: Boolean = false, interrupted: Boolean = false) =
        SlingshotAttempt(totals.mapIndexed { i, t -> RoundScore(i + 1, t, 10, interrupted && i == 0) }, emptyList(), demo)

    @Test fun recordsNeverCountTheDemoAnInterruptionOrAnUnfinishedGame() {
        val best = attempt(List(SlingshotConfig.ROUNDS) { 1000 })
        assertTrue(SlingshotRecords.isNewBest(attempt(List(SlingshotConfig.ROUNDS) { 1100 }), best))
        assertFalse(SlingshotRecords.isNewBest(attempt(List(SlingshotConfig.ROUNDS) { 1100 }, demo = true), best))
        assertFalse(SlingshotRecords.isNewBest(attempt(List(SlingshotConfig.ROUNDS) { 1100 }, interrupted = true), best))
        assertFalse(SlingshotRecords.isNewBest(attempt(List(3) { 5000 }), best))
        assertFalse(SlingshotRecords.isNewBest(attempt(List(SlingshotConfig.ROUNDS) { 900 }), best))
        assertTrue(SlingshotRecords.isNewBest(attempt(List(SlingshotConfig.ROUNDS) { 900 }), null))
    }

    @Test fun thePreviousAttemptMayBeInterruptedButNeverTheDemo() {
        assertTrue(SlingshotRecords.isPreviousAttempt(attempt(List(SlingshotConfig.ROUNDS) { 1000 }, interrupted = true)))
        assertFalse(SlingshotRecords.isPreviousAttempt(attempt(List(SlingshotConfig.ROUNDS) { 1000 }, demo = true)))
        assertFalse(SlingshotRecords.isPreviousAttempt(attempt(List(2) { 1000 })))
    }

    @Test fun theGroupLayerGetsTheFiguresOfTheRoundAndTheFinalOnce() {
        val calls = ArrayList<List<Any>>()
        val e = SlingshotEngine(report = { round, points, streak, over -> calls += listOf(round, points, streak, over) })
        e.start(go)
        e.onSample(sample(go, 0, power = 100.0))
        e.onSample(sample(go + 1000, 1, power = 100.0))
        e.onSample(sample(go + 3000, 2, power = 200.0))
        e.onSample(sample(go + 31_000, 3, power = 200.0)) // in the rest: not for the round
        e.tick(go + 60_000)
        assertEquals(listOf(0, 100, 0, false), calls.first())
        assertEquals(listOf(0, 300, 0, true), calls.first { it[3] == true && it[0] == 0 })
        assertEquals(1, calls.count { it[0] == 0 && it[3] == true })
    }

    @Test fun theScheduleIsTheOneOfTheGroupGame() {
        assertEquals(5, SlingshotConfig.ROUNDS)
        assertEquals("slingshot:2", nl.ergobuddy.core.group.Game.Slingshot.plan.game)
        assertEquals(2, SlingshotConfig.RULES_VERSION)
        assertEquals(30_000L, SlingshotConfig.ROUND_MS)
        assertEquals(20_000L, SlingshotConfig.REST_MS)
        assertEquals(343, SlingshotConfig.metres(3436))
    }

    @Test fun aGameOfTheFirstRulesIsNeverAPreviousAttemptOrARecordButStillAdds() {
        val old = SlingshotAttempt(List(10) { RoundScore(it + 1, 3000, 14, false) }, emptyList(), rules = 1)
        assertFalse(old.complete)
        assertFalse(SlingshotRecords.countsAsRecord(old))
        assertFalse(SlingshotRecords.isPreviousAttempt(old))
        assertFalse(SlingshotRecords.isNewBest(old, null))
        assertEquals(3000, old.metres, "it can still be shown")
    }

    @Test fun theWholeGameIsFiveRoundsWithTheSameFixedTimesForSoloAndGroup() {
        val e = SlingshotEngine()
        e.start(go)
        val end = e.tick(go + 4 * SlingshotConfig.CYCLE_MS + SlingshotConfig.ROUND_MS)
        assertEquals(SlingshotPhase.FINISHED, end.state.phase)
        assertTrue(e.attempt().complete)
        assertEquals(230_000L, 4 * SlingshotConfig.CYCLE_MS + SlingshotConfig.ROUND_MS)
    }
}
