package nl.ergobuddy.core.bingo

import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BingoCoachTest {
    private val roundMs = 120_000L
    private val restMs = 30_000L
    private val cycle = roundMs + restMs

    private fun state(phase: BingoPhase, round: Int, inPhase: Long): BingoState {
        val length = if (phase == BingoPhase.ROUND) roundMs else restMs
        return BingoState(phase, round, inPhase, length - inPhase, null, 0, 0, 0, 0, null, null, null, null, false, emptyList())
    }

    private fun game(skip: (Long) -> Boolean = { false }): List<Pair<Int, BingoCue>> {
        val coach = BingoCoach()
        val out = ArrayList<Pair<Int, BingoCue>>()
        var t = 0L
        while (t < 5 * cycle - restMs + 12_000) {
            val round = (t / cycle).toInt() + 1
            val into = t % cycle
            val st = when {
                round > 5 || (round == 5 && into >= roundMs) -> state(BingoPhase.FINISHED, 5, t - (4 * cycle + roundMs))
                into < roundMs -> state(BingoPhase.ROUND, round, into)
                else -> state(BingoPhase.REST, round, into - roundMs)
            }
            if (!skip(t)) for (c in coach.onState(st, t)) out += (t / 1000).toInt() to c
            t += 250
        }
        return out
    }

    @Test fun theClockLinesOfAWholeGame() {
        val l = game()
        // round 1: thirty seconds left at 90 s; the round is done at 120 s, the draw starts 8 s into the rest
        assertEquals(listOf(90 to BingoCue.THIRTY_SECONDS, 120 to BingoCue.ROUND_DONE, 128 to BingoCue.NEW_DRAW), l.take(3))
        assertEquals(5, l.count { it.second == BingoCue.THIRTY_SECONDS })
        assertEquals(4, l.count { it.second == BingoCue.ROUND_DONE })
        assertEquals(4, l.count { it.second == BingoCue.NEW_DRAW })
        assertEquals(listOf(BingoCue.DONE), l.takeLast(1).map { it.second })
        assertEquals(1, l.count { it.second == BingoCue.DONE })
        // "Ronde klaar" is short and over long before the draw: both fit in the rest of 30 s
        assertTrue(BingoCoach.DRAW_AT_MS >= 8_000)
    }

    @Test fun aGapGivesNoBurstAndNoLateLine() {
        val l = game(skip = { it in (85_000L..160_000L) })
        // the thirty seconds (90 s), the round done (120 s) and the draw (128 s) are all inside the gap: nothing is said afterwards
        assertTrue(l.none { it.first in 85..175 }, "$l")
    }

    @Test fun bingoAndDoubleBingoThenSilentUntilTheStreakBreaks() {
        val c = BingoCoach()
        assertEquals(listOf(BingoCue.BINGO), c.onHit(1, 0, 10_000))
        assertEquals(listOf(BingoCue.DOUBLE_BINGO), c.onHit(2, 0, 14_000))
        assertTrue(c.onHit(3, 0, 18_000).isEmpty())
        assertTrue(c.onHit(4, 0, 22_000).isEmpty())
        // broken, and a new streak: Bingo! again
        assertEquals(listOf(BingoCue.BINGO), c.onHit(1, 0, 40_000))
    }

    @Test fun aHitComesPromptlyOrNotAtAllAndAClockLineGoesFirst() {
        val c = BingoCoach()
        assertTrue(c.onHit(1, 2_000, 10_000).isEmpty(), "too late")
        // a clock line was just said: the hit's line is dropped, not delayed
        val said = c.onState(state(BingoPhase.ROUND, 1, 90_000), 90_000)
        assertEquals(listOf(BingoCue.THIRTY_SECONDS), said)
        assertTrue(c.onHit(1, 0, 90_300).isEmpty())
        assertEquals(listOf(BingoCue.BINGO), c.onHit(1, 0, 92_000))
    }

    @Test fun aClockLineIsNotLostBehindABingoSaidJustBefore() {
        val c = BingoCoach()
        assertEquals(listOf(BingoCue.BINGO), c.onHit(1, 0, 89_500))
        assertEquals(listOf(BingoCue.THIRTY_SECONDS), c.onState(state(BingoPhase.ROUND, 1, 90_000), 90_000))
    }

    @Test fun theTextsAreTheApprovedOnesAndAllHaveClips() {
        val clips = VoiceTemplates.requiredClips().values.toSet()
        val expected = mapOf(
            BingoCue.NEW_DRAW to "Nieuwe trekking!", BingoCue.BINGO to "Bingo!", BingoCue.DOUBLE_BINGO to "Dubbele bingo!", BingoCue.THIRTY_SECONDS to "Nog dertig seconden.",
            BingoCue.ROUND_DONE to "Ronde klaar, volgende trekking straks.", BingoCue.DONE to "Klaar, goed gespeeld!",
        )
        for ((cue, text) in expected) { assertEquals(text, VoiceTemplates.bingo(cue).text); assertTrue(text in clips) }
    }
}
