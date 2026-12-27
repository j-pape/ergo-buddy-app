package nl.ergobuddy.core.slingshot

import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlingshotGameTest {
    private fun attempt(total: Int, demo: Boolean = false, interrupted: Boolean = false, rounds: Int = 10) = SlingshotAttempt(
        List(rounds) { i -> RoundScore(i + 1, total, 10, interrupted && i == 3) }, List(rounds) { List(30) { s -> total * (s + 1) / 30 } }, demo,
    )

    @Test fun anAttemptSurvivesTheStoredRecord() {
        val a = attempt(3000, interrupted = true)
        val back = SlingshotGameJson.from(SlingshotGameJson.toRecord(a))
        assertEquals(a, back)
        assertEquals(30_000, back!!.total)
        assertTrue(back.interrupted)
    }

    @Test fun theRecordIsAPlainGameRecordThatTheStoreCanParse() {
        val record = SlingshotGameJson.toRecord(attempt(3000))
        assertEquals("slingshot", record.type)
        assertEquals(1, record.version)
        assertNotNull(GameRecord.parse(record.json))
        assertTrue(record.json.length < GameRecord.MAX_CHARS)
    }

    @Test fun anotherTypeANewerVersionOrADamagedRecordIsNotASlingshotGame() {
        assertNull(SlingshotGameJson.from(null))
        assertNull(SlingshotGameJson.from(GameRecord("race", 1, "{}")))
        assertNull(SlingshotGameJson.from(GameRecord("slingshot", 2, SlingshotGameJson.toRecord(attempt(1)).json)))
        assertNull(SlingshotGameJson.from(GameRecord("slingshot", 1, "{\"type\":\"slingshot\",\"v\":1,\"rounds\":[{\"points\":\"x\"}],\"curves\":[]}")))
        assertNull(SlingshotGameJson.from(GameRecord("slingshot", 1, "not json")))
    }

    @Test fun theRecorderMakesASessionWithTheRoundsAsBlocks() {
        val rec = SlingshotRecorder()
        for (s in 0..40) rec.onSample(WorkoutSample(s * 1000L, 150.0, 24.0, 140.0, null, s / 2), s * 1000L, pulling = s < 30)
        val a = attempt(2000)
        val session = rec.build(a, 1_000_000L, 480, RecordingSource(demo = false))!!
        assertEquals("slingshot", session.workoutId)
        assertEquals(19, session.blocks.size) // 10 rounds and 9 rests
        assertEquals(150, session.avgPowerW)
        assertEquals(140, session.avgHeartRate)
        assertTrue(session.completed)
        assertEquals(a, SlingshotGameJson.of(session))
        assertNull(session.timeInTargetPct)
        assertNull(session.ftpCandidateW)
    }

    @Test fun nothingRowedMakesNoSession() {
        assertNull(SlingshotRecorder().build(SlingshotAttempt(emptyList(), emptyList()), 0, 0, null))
    }

    @Test fun theHistoryTakesThePreviousCompleteGameAndTheBestThatCounts() {
        val rec = SlingshotRecorder()
        fun session(start: Long, a: SlingshotAttempt, demo: Boolean = false) = rec.build(a, start, 480, RecordingSource(demo = demo))!!
        val sessions = listOf(
            session(1000, attempt(3000)),
            session(2000, attempt(3500, interrupted = true)), // the previous attempt, but not a record
            session(3000, attempt(4000, demo = true), demo = true), // never counts
            session(4000, attempt(2000, rounds = 3)), // not complete
        )
        val h = SlingshotHistory.of(sessions)
        assertEquals(35_000, h.previous!!.total)
        assertEquals(30_000, h.best!!.total)
        assertFalse(h.previous!!.demo)
    }
}
