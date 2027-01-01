package nl.ergobuddy.core.slingshot

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SlingshotCoachTest {
    private fun state(phase: SlingshotPhase, round: Int, inPhase: Long, finished: List<RoundScore> = emptyList()): SlingshotState {
        val length = if (phase == SlingshotPhase.PULLING) SlingshotConfig.ROUND_MS else SlingshotConfig.REST_MS
        return SlingshotState(phase, round, inPhase, length - inPhase, 0, 0, null, null, null, null, false, finished)
    }

    /** The whole game looked at every 250 ms; each shot lands [metres] far. Returns (second of the game, cue). */
    private fun game(metres: Int = 300, hold: Long = 0, skip: (Long) -> Boolean = { false }): List<Pair<Int, SlingshotCue>> {
        val coach = SlingshotCoach(releaseHoldMs = hold)
        val out = ArrayList<Pair<Int, SlingshotCue>>()
        val done = ArrayList<RoundScore>()
        var t = 0L
        val end = SlingshotConfig.CYCLE_MS * SlingshotConfig.ROUNDS - SlingshotConfig.REST_MS + 12_000
        while (t < end) {
            val cycle = SlingshotConfig.CYCLE_MS
            val round = (t / cycle).toInt() + 1
            val into = t % cycle
            val st = when {
                round > SlingshotConfig.ROUNDS -> state(SlingshotPhase.FINISHED, SlingshotConfig.ROUNDS, t - (SlingshotConfig.ROUNDS - 1) * cycle - SlingshotConfig.ROUND_MS, done)
                into < SlingshotConfig.ROUND_MS -> state(SlingshotPhase.PULLING, round, into, done)
                else -> {
                    if (done.size < round) done += RoundScore(round, metres * 10, 10, false)
                    state(if (round == SlingshotConfig.ROUNDS) SlingshotPhase.FINISHED else SlingshotPhase.REST, round, into - SlingshotConfig.ROUND_MS, done)
                }
            }
            if (!skip(t)) for (c in coach.onState(st, t)) out += (t / 1000).toInt() to c
            t += 250
        }
        return out
    }

    @Test fun everyRoundHasItsLinesInOrderAndTheLastRoundHasTheClosingLine() {
        val l = game()
        val perRound = listOf(SlingshotCue.ROUND_START, SlingshotCue.TEN_SECONDS, SlingshotCue.SHOT)
        // round 1: start at 0, ten seconds at 20, the shot at 30, then the rest line after the landing
        assertEquals(listOf(0 to SlingshotCue.ROUND_START, 20 to SlingshotCue.TEN_SECONDS, 30 to SlingshotCue.SHOT), l.take(3))
        assertEquals(SlingshotCue.REST, l[3].second)
        assertTrue(l[3].first in 33..38, "after the landing: ${l[3]}")
        // round 4: the rest before the last round says so instead
        val r9rest = l.filter { it.first in (3 * 50 + 30)..(3 * 50 + 49) }.map { it.second }
        assertEquals(listOf(SlingshotCue.SHOT, SlingshotCue.LAST_ROUND_NEXT), r9rest)
        // the end: the shot and the closing line, no rest line
        val tail = l.filter { it.first >= 4 * 50 + 30 }.map { it.second }
        assertEquals(listOf(SlingshotCue.SHOT, SlingshotCue.DONE), tail)
        assertEquals(5, l.count { it.second == SlingshotCue.ROUND_START })
        assertEquals(5, l.count { it.second == SlingshotCue.SHOT })
        assertEquals(5, l.count { it.second == SlingshotCue.TEN_SECONDS })
        assertEquals(3, l.count { it.second == SlingshotCue.REST })
        assertEquals(1, l.count { it.second == SlingshotCue.LAST_ROUND_NEXT })
        assertEquals(1, l.count { it.second == SlingshotCue.DONE })
        assertTrue(perRound.all { c -> l.any { it.second == c } })
    }

    @Test fun aFarShotWaitsLongerForTheRestLineAndAGroupHoldMovesTheShot() {
        val near = game(150).first { it.second == SlingshotCue.REST }.first
        val far = game(900).first { it.second == SlingshotCue.REST }.first
        assertTrue(far > near)
        val held = game(300, hold = 1_500)
        assertEquals(31, held.first { it.second == SlingshotCue.SHOT }.first)
        // the line of the rest comes before the next round's start in every case
        assertTrue(game(2000, hold = 1_500).first { it.second == SlingshotCue.REST }.first < 48)
    }

    @Test fun aBluetoothGapGivesNoBurstAndNoLateLines() {
        // nothing is looked at from 16 s into round 3 to 16 s into the rest after it: the ten seconds, the shot and the rest line are gone, silently
        val cycle = SlingshotConfig.CYCLE_MS
        val from = 2 * cycle + 16_000
        val to = 2 * cycle + 46_000
        val l = game(skip = { it in from..to })
        val inGap = l.filter { it.first in (2 * 50 + 16)..(2 * 50 + 46) }
        assertTrue(inGap.isEmpty(), "$inGap")
        // and the game goes on with the next round start
        assertTrue(l.any { it.first == 3 * 50 && it.second == SlingshotCue.ROUND_START })
    }

    @Test fun theTextsAreTheApprovedOnesAndAllHaveClips() {
        val clips = VoiceTemplates.of(Language.DUTCH).requiredClips().values.toSet()
        val expected = mapOf(
            SlingshotCue.ROUND_START to "Trek de katapult strak!", SlingshotCue.TEN_SECONDS to "Nog tien seconden, alles eruit!", SlingshotCue.SHOT to "Los!",
            SlingshotCue.REST to "Rust even uit.", SlingshotCue.LAST_ROUND_NEXT to "Nog één ronde.", SlingshotCue.DONE to "Klaar, goed geschoten!",
        )
        for ((cue, text) in expected) { assertEquals(text, VoiceTemplates.of(Language.DUTCH).slingshot(cue).text); assertTrue(text in clips) }
    }
}
