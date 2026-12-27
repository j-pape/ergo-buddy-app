package nl.ergobuddy.core.tug

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TugMatchTest {
    private fun roundOf(effort0: Double, effort1: Double): TugResult {
        val rope = TugRope()
        var t = 0L
        while (true) {
            t += 100
            rope.advance(100, effort0, effort1)
            rope.decision(t)?.let { return it }
        }
    }

    @Test
    fun tenPercentMoreDecidesARoundInAboutTwentySeconds() {
        assertEquals(TugResult(0, 20), roundOf(100.0, 90.0))
        assertEquals(TugResult(1, 20), roundOf(90.0, 100.0))
    }

    @Test
    fun atTheEndOfTheTimeWhoIsAheadWinsAndATieGoesOn() {
        assertEquals(TugResult(0, 60), roundOf(100.0, 99.0))
        val rope = TugRope()
        assertNull(rope.decision(TugRules.ROUND_MS))
        rope.advance(1_000, 101.0, 100.0)
        assertNull(rope.decision(TugRules.ROUND_MS + 5_000))
        assertEquals(TugResult(0, 75), rope.decision(TugRules.ROUND_MS + TugRules.EXTRA_MS))
    }

    @Test
    fun aDecisionFitsOneNumber() {
        for (result in listOf(TugResult(0, 1), TugResult(1, 20), TugResult(1, 450))) {
            val value = TugRules.encode(result)
            assertTrue(value <= 1_000)
            assertEquals(result, TugRules.decode(value))
        }
    }

    @Test
    fun theRoundsFollowFromTheDecisions() {
        assertEquals(TugState(0, true, false, 5_000, 55_000, listOf(0, 0)), TugMatch.state(emptyList(), 5_000))
        val one = listOf(TugResult(0, 20))
        assertEquals(TugState(0, false, false, 1_000, 19_000, listOf(1, 0)), TugMatch.state(one, 21_000))
        assertEquals(TugState(1, true, false, 0, 60_000, listOf(1, 0)), TugMatch.state(one, 40_000))
        val two = one + TugResult(0, 30)
        assertEquals(TugState(1, false, true, 0, 0, listOf(2, 0)), TugMatch.state(two, 70_000))
        val three = listOf(TugResult(0, 20), TugResult(1, 20), TugResult(1, 20))
        assertEquals(TugState(2, false, true, 5_000, 0, listOf(1, 2)), TugMatch.state(three, 105_000))
    }

    @Test
    fun theWordsDoNotFlicker() {
        val lead = TugLead()
        assertEquals(TugLead.Word.LEVEL, lead.update(0, 0.2))
        assertEquals(TugLead.Word.AHEAD, lead.update(1_000, 0.2))
        assertEquals(TugLead.Word.AHEAD, lead.update(2_000, 0.1))
        assertEquals(TugLead.Word.AHEAD, lead.update(2_500, -0.3))
        assertEquals(TugLead.Word.BEHIND, lead.update(3_500, -0.3))
        assertEquals(TugLead.Word.ALMOST_LOSE, lead.update(3_600, -0.8))
    }
}
