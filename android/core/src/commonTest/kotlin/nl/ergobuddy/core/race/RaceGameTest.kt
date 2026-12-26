package nl.ergobuddy.core.race

import nl.ergobuddy.core.session.GameRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RaceGameTest {
    private fun game(course: String = "2000", ms: Long? = 461_300, gap: Boolean = false, complete: Boolean = ms != null) = RaceGame(
        course, complete, gap, ms, ms, if (ms != null) listOf(ms) else emptyList(), if (ms != null) listOf(ms / 2, ms) else emptyList(),
        stoppedDm = if (complete) null else 9_000, machineMetres = 2001.5, opponent = RaceOpponent(RaceOpponent.TARGET, 480_000),
    )

    @Test fun aRaceIsWrittenAsTypeAndVersionWithItsOwnFields() {
        val record = game().toRecord()
        assertEquals("race", record.type)
        assertEquals(1, record.version)
        assertEquals(record, GameRecord.parse(record.json))
        assertTrue("\"type\":\"race\"" in record.json && "\"v\":1" in record.json)
        // no compliance and no target anywhere
        assertFalse("inTarget" in record.json || "compliance" in record.json || "target\"" in record.json.replace("\"kind\":\"target\"", ""))
    }

    @Test fun itRoundTripsWithAGroupResult() {
        val g = game().copy(group = RaceGroupResult(2, 3, listOf(RaceGroupRow("Yara", 1, true, 450_000, 2000.0), RaceGroupRow("Daan", 3, false, null, 1200.5))))
        assertEquals(g, RaceGame.from(g.toRecord()))
        assertEquals(game(ms = null), RaceGame.from(game(ms = null).toRecord()))
    }

    @Test fun anotherTypeAVersionFromTheFutureOrDamageIsNoRace() {
        assertNull(RaceGame.from(null))
        assertNull(RaceGame.from(GameRecord("slingshot", 1, """{"type":"slingshot","v":1}""")))
        assertNull(RaceGame.from(GameRecord("race", 2, """{"type":"race","v":2,"course":"2000"}""")))
        assertNull(RaceGame.from(GameRecord("race", 1, """{"type":"race","v":1,"course":"1234","complete":true,"dataGap":false,"legMs":[],"checkpointsMs":[]}""")))
        assertNull(RaceGame.from(GameRecord("race", 1, """{"type":"race","v":1,"course":"2000"}""")))
    }

    @Test fun onlyAFullRaceWithoutAGapOnARealRowerCanBeARecord() {
        assertTrue(RaceRecords.counts(game(), demo = false))
        assertFalse(RaceRecords.counts(game(), demo = true))
        assertFalse(RaceRecords.counts(game(gap = true), demo = false))
        assertFalse(RaceRecords.counts(game(ms = null), demo = false))
    }

    @Test fun theBestTimeIsPerCourseAndTheEarlierOneKeepsAnEqualTime() {
        fun item(key: String, at: Long, g: RaceGame, demo: Boolean = false) = RaceRecordItem(key, at, g, demo)
        val bests = RaceRecords.bests(
            listOf(
                item("c", 3, game(ms = 450_000)), item("a", 1, game(ms = 450_000)), item("b", 2, game(ms = 455_000)), item("d", 4, game(ms = 400_000), demo = true),
                item("e", 5, game("500", 100_000)), item("f", 6, game("500", 90_000, gap = true)),
            ),
        )
        assertEquals(setOf("2000", "500"), bests.keys)
        assertEquals("a", bests["2000"]!!.key)
        assertEquals(1L, bests["2000"]!!.startedAtMs)
        assertEquals(100_000L, bests["500"]!!.scoredMs)
        assertTrue(RaceRecords.isNewBest(bests, game(ms = 449_999), demo = false))
        assertFalse(RaceRecords.isNewBest(bests, game(ms = 450_000), demo = false))
        assertFalse(RaceRecords.isNewBest(bests, game(ms = 400_000), demo = true))
        assertTrue(RaceRecords.isNewBest(emptyMap(), game(), demo = false), "the first one counts")
        assertFalse(RaceRecords.isNewBest(emptyMap(), game(ms = null), demo = false))
    }
}
