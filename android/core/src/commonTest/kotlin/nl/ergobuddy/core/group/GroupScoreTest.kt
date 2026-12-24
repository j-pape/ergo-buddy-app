package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GroupScoreTest {
    private fun tracked(from: Long, to: Long, status: (Long) -> RowingStatus): ScoreTracker {
        val tracker = ScoreTracker(testWorkout)
        for (t in from..to step 1_000) tracker.observe(t, status(t))
        return tracker
    }

    @Test
    fun onlyScoredBlocksCountAndTheShareIsByTime() {
        val tracker = tracked(0, 700_000, { if (it < 120_000) RowingStatus.IN_TARGET else RowingStatus.OFF_TARGET })
        assertEquals(listOf(1, 3, 5), tracker.measuredBlocks)
        val first = tracker.score(1, 1)!!
        assertEquals(240_000, first.elapsedMs)
        assertEquals(240_000, first.usableMs)
        assertEquals(60_000, first.inTargetMs)
        assertEquals(true, first.final)
    }

    @Test
    fun standstillCountsAgainstYouAndSilenceIsNoData() {
        val still = tracked(60_000, 300_000, { if (it < 180_000) RowingStatus.IN_TARGET else RowingStatus.STANDSTILL }).score(1, 1)!!
        assertEquals(240_000, still.usableMs)
        assertEquals(120_000, still.inTargetMs)

        val tracker = ScoreTracker(testWorkout)
        tracker.observe(60_000, RowingStatus.IN_TARGET)
        tracker.observe(300_000, RowingStatus.IN_TARGET)
        val gap = tracker.score(1, 1)!!
        assertEquals(240_000, gap.elapsedMs)
        assertEquals(GroupConfig.MAX_HOLD_MS, gap.usableMs, "a status is held for 3 s only")
    }

    @Test
    fun anEarlyEndMakesTheCutBlockFinal() {
        val tracker = tracked(60_000, 100_000, { RowingStatus.IN_TARGET })
        assertEquals(false, tracker.score(1, 1)!!.final)
        assertEquals(true, tracker.score(1, 1, endPositionMs = 100_000)!!.final)
        assertNull(tracker.score(3, 1))
    }

    private fun ranks(list: List<Standing>) = list.map { it.id.value to it.rank }

    @Test
    fun equalPercentagesAreDecidedByTheExactRatioThenShared() {
        val d = data(
            // all four show 90 %
            "a" to listOf(score(1, 216_000)),
            "b" to listOf(score(1, 216_001)),
            // the same ratio as "a" over less time
            "c" to listOf(score(1, 180_000, usable = 200_000, elapsed = 240_000)),
            "e" to listOf(score(1, 100_000)),
        )
        val result = Standings.block(d, 1)
        assertEquals(listOf("b" to 1, "a" to 2, "c" to 2, "e" to 4), ranks(result))
        assertEquals(listOf(90, 90, 90), result.take(3).map { it.percent })
    }

    @Test
    fun tooLittleDataLeavingAndJoiningLateGiveNoPlace() {
        val blockStart = START + 60_000
        val d = data(
            "a" to listOf(score(1, 100_000)),
            "gap" to listOf(score(1, 100_000, usable = 191_000, elapsed = 240_000)),
            "ok" to listOf(score(1, 60_000, usable = 192_000, elapsed = 240_000)),
            "gone" to listOf(score(1, 200_000)),
            "new" to listOf(score(1, 20_000, usable = 20_000)),
            "late" to listOf(score(1, 40_000, usable = 40_000)),
            joined = mapOf("new" to blockStart + 220_000, "late" to blockStart + 200_000),
            left = mapOf("gone" to blockStart + 100_000),
        )
        val result = Standings.block(d, 1).associateBy { it.id.value }
        assertEquals(1, result.getValue("late").rank, "40 s of own time, all of it in target")
        assertEquals(true, result.getValue("late").late)
        assertEquals(NoRank.NOT_ENOUGH_DATA, result.getValue("gap").noRank)
        assertEquals(NoRank.LEFT, result.getValue("gone").noRank)
        assertEquals(NoRank.JUST_JOINED, result.getValue("new").noRank)
        assertEquals(3, result.getValue("ok").rank)
    }

    @Test
    fun overallIsWeightedByTimeAndLateJoinersCountOverTheirOwnTime() {
        val d = data(
            // a: all of the two long blocks, nothing of the short one
            "a" to listOf(score(1, 240_000), score(3, 240_000), score(5, 0, usable = 30_000)),
            "b" to listOf(score(1, 0), score(3, 240_000), score(5, 30_000, usable = 30_000)),
            "late" to listOf(score(3, 200_000), score(5, 30_000, usable = 30_000)),
            joined = mapOf("late" to START + 420_000),
        )
        val result = Standings.overall(d).associateBy { it.id.value }
        assertEquals(94, result.getValue("a").percent)
        assertEquals(53, result.getValue("b").percent)
        assertEquals(85, result.getValue("late").percent)
        assertEquals(2, result.getValue("late").rank)
        assertEquals(100, Standings.overall(d, upTo = 1).first { it.id.value == "a" }.percent)
    }

    @Test
    fun theSameDataGivesTheSameRankingInAnyOrder() {
        val d = data("x" to listOf(score(1, 5_000)), "y" to listOf(score(1, 5_000)), "z" to listOf(score(1, 90_000)))
        val reversed = d.copy(participants = d.participants.reversed())
        assertEquals(Standings.block(d, 1), Standings.block(reversed, 1))
        assertEquals(Standings.overall(d), Standings.overall(reversed))
    }
}
