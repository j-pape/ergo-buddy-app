package nl.ergobuddy.core.bingo

import nl.ergobuddy.core.language.Language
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

    @Test fun aStreakGivesBingoDubbeleTripleAndThenBingoOnEveryHitUntilItBreaks() {
        val c = BingoCoach()
        var t = 10_000L
        val said = (1..6).map { streak -> c.onHit(streak, 0, t).also { t += 2_000 } }
        assertEquals(
            listOf(BingoCue.BINGO, BingoCue.DOUBLE_BINGO, BingoCue.TRIPLE_BINGO, BingoCue.BINGO, BingoCue.BINGO, BingoCue.BINGO).map { listOf(it) },
            said,
        )
    }

    @Test fun aMissAndThenAHitStartsAgainWithBingo() {
        val c = BingoCoach()
        assertEquals(listOf(BingoCue.BINGO), c.onHit(1, 0, 10_000))
        assertEquals(listOf(BingoCue.DOUBLE_BINGO), c.onHit(2, 0, 14_000))
        // a miss breaks the streak (no line for a miss); the next hit is the first of a new one
        assertEquals(listOf(BingoCue.BINGO), c.onHit(1, 0, 20_000))
        assertTrue(c.onHit(0, 0, 21_000).isEmpty())
    }

    @Test fun atThirtyStrokesAMinuteEveryHitGetsItsLineAndNothingIsQueued() {
        val c = BingoCoach()
        // a hit every 2 s: the longest clip of a hit is 1.0 s, so each fits before the next; and a hit whose line cannot start in time is dropped
        var t = 5_000L
        val said = ArrayList<BingoCue>()
        for (streak in 1..30) { said += c.onHit(streak, 0, t); t += 2_000 }
        assertEquals(30, said.size)
        // never two lines closer than the clip of the first one plus the margin: (the coach would have dropped it)
        var last = Long.MIN_VALUE
        var lastCue: BingoCue? = null
        t = 5_000L
        val c2 = BingoCoach()
        for (streak in 1..30) {
            val cue = c2.onHit(streak, 0, t).firstOrNull()
            if (cue != null) {
                lastCue?.let { assertTrue(t - last >= BingoCoach.clipMs(it), "queued: $it then $cue after ${t - last} ms") }
                last = t; lastCue = cue
            }
            t += 2_000
        }
        // too fast for the clip (a hit 600 ms after a "Dubbele bingo!"): dropped
        val d = BingoCoach()
        assertEquals(listOf(BingoCue.DOUBLE_BINGO), d.onHit(2, 0, 10_000))
        assertTrue(d.onHit(3, 0, 10_600).isEmpty())
        // the clock lines of the longest clips are heard: after "Ronde klaar" (2.5 s) a hit is not squeezed in behind it
        val e = BingoCoach()
        assertEquals(listOf(BingoCue.ROUND_DONE), e.onState(state(BingoPhase.REST, 1, 1_000), 1_000))
        assertTrue(e.onHit(1, 0, 3_000).isEmpty(), "still speaking")
        assertEquals(listOf(BingoCue.BINGO), e.onHit(1, 0, 3_700))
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
        val clips = VoiceTemplates.of(Language.DUTCH).requiredClips().values.toSet()
        val expected = mapOf(
            BingoCue.NEW_DRAW to "Nieuwe trekking!", BingoCue.BINGO to "Bingo!", BingoCue.DOUBLE_BINGO to "Dubbele bingo!", BingoCue.TRIPLE_BINGO to "Triple bingo!", BingoCue.THIRTY_SECONDS to "Nog dertig seconden.",
            BingoCue.ROUND_DONE to "Ronde klaar, volgende trekking straks.", BingoCue.DONE to "Klaar, goed gespeeld!",
        )
        for ((cue, text) in expected) { assertEquals(text, VoiceTemplates.of(Language.DUTCH).bingo(cue).text); assertTrue(text in clips) }
    }
}
