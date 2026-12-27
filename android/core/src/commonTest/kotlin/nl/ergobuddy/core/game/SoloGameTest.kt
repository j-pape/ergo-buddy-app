package nl.ergobuddy.core.game

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoloGameTest {
    private val spec = GameSpec("climb", "Bergop", 600, version = 1, rules = 2)

    private fun outcome(score: Int, complete: Boolean = true, rules: Int = 2, demo: Boolean = false) =
        GameOutcome(score, complete, rules, JsonObject(mapOf("tops" to JsonPrimitive(3))), demo)

    private fun session(start: Long, o: GameOutcome): nl.ergobuddy.core.session.SessionRecord {
        val r = GameRecorder()
        r.onSample(WorkoutSample(0, 200.0, 24.0, 140.0, null, 1), 0)
        return r.build(spec, o, start, 600, RecordingSource(demo = o.demo))!!
    }

    @Test fun theOutcomeSurvivesTheStoredJsonWithTheDetailOfTheGame() {
        val rec = GameJson.toRecord(spec, outcome(3940))
        assertEquals("climb", rec.type)
        val back = GameJson.from(rec, spec)!!
        assertEquals(3940, back.score)
        assertTrue(back.complete)
        assertEquals(2, back.rules)
        assertEquals(JsonPrimitive(3), back.detail["tops"])
    }

    @Test fun aReservedNameInTheDetailIsRefused() {
        val bad = GameOutcome(1, true, 2, JsonObject(mapOf("score" to JsonPrimitive(9))))
        assertFailsWith<IllegalArgumentException> { GameJson.toRecord(spec, bad) }
    }

    @Test fun anotherTypeAnotherVersionOrDamagedTextGivesNothing() {
        val rec = GameJson.toRecord(spec, outcome(1))
        assertNull(GameJson.from(rec.copy(type = "dive"), spec))
        assertNull(GameJson.from(rec.copy(version = 2), spec))
        assertNull(GameJson.from(rec.copy(json = "{"), spec))
        assertNull(GameJson.from(null, spec))
    }

    @Test fun aGameWithoutRulesIsRulesOne() {
        val rec = GameRecord("climb", 1, "{\"type\":\"climb\",\"v\":1,\"complete\":true,\"score\":5}")
        assertEquals(1, GameJson.from(rec, spec)!!.rules)
    }

    @Test fun thePreviousAndTheBestCountOnlyCompleteGamesOfTheCurrentRulesNotOnTheDemo() {
        val sessions = listOf(
            session(1000, outcome(3000)),
            session(2000, outcome(3500)),
            session(3000, outcome(9000, demo = true)),
            session(4000, outcome(8000, complete = false)),
            session(5000, outcome(7000, rules = 1)),
        )
        val h = GameHistory.of(sessions, spec)
        assertEquals(3500, h.previous!!.score)
        assertEquals(3500, h.best!!.score)
        assertTrue(GameHistory.isNewBest(outcome(3600), h.best, spec))
        assertTrue(!GameHistory.isNewBest(outcome(3500), h.best, spec))
        assertTrue(!GameHistory.isNewBest(outcome(9999, demo = true), h.best, spec))
        assertTrue(!GameHistory.isNewBest(outcome(9999, complete = false), h.best, spec))
    }

    @Test fun theRecorderMakesOneBlockAndTheAverages() {
        val r = GameRecorder()
        r.onSample(WorkoutSample(0, 100.0, 20.0, 120.0, null, 1), 0)
        r.onSample(WorkoutSample(1000, 200.0, 30.0, 140.0, null, 2), 1000)
        r.onSample(WorkoutSample(-5, 999.0, 99.0, 99.0, null, 2), -5)
        val s = assertNotNull(r.build(spec, outcome(10), 5L, 600, null))
        assertEquals(150, s.avgPowerW)
        assertEquals(25, s.avgSpm)
        assertEquals(130, s.avgHeartRate)
        assertEquals(1, s.blocks.size)
        assertEquals("climb", s.workoutId)
        assertNull(GameRecorder().build(spec, outcome(1), 0, 600, null))
    }

    @Test fun theBestAndThePreviousGameAreKeptPerOption() {
        fun with(option: String, score: Int) = GameOutcome(score, true, spec.rules, kotlinx.serialization.json.JsonObject(mapOf("option" to kotlinx.serialization.json.JsonPrimitive(option))))
        val sessions = listOf(session(1000, with("reef", 300)), session(2000, with("cave", 900)), session(3000, with("reef", 500)), session(4000, with("cave", 700)))
        val reef = GameHistory.of(sessions, spec, "reef")
        assertEquals(500, reef.best!!.score)
        assertEquals(500, reef.previous!!.score)
        val cave = GameHistory.of(sessions, spec, "cave")
        assertEquals(900, cave.best!!.score)
        assertEquals(700, cave.previous!!.score)
        assertEquals("cave", cave.best!!.option)
        // without an option everything counts, as before
        assertEquals(900, GameHistory.of(sessions, spec).best!!.score)
        assertEquals(null, GameHistory.of(sessions, spec, "other").best)
    }
}
