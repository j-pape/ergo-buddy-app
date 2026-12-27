package nl.ergobuddy.core.group

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BingoDrawTest {
    private fun games(level: BingoLevel) = (0L until 2_000L).map { BingoDraw.targets(level, "group", it, 1_800_000_000_000 + it) }

    private fun pairs(level: BingoLevel) = BingoDraw.splits(level).flatMap { split -> BingoDraw.rates(level, split).map { BingoTarget(split, it) } }

    @Test
    fun everyPhoneDrawsTheSameFromTheSameStart() {
        assertEquals(BingoDraw.targets(BingoLevel.EASY, "g1", 3, 1_000), BingoDraw.targets(BingoLevel.EASY, "g1", 3, 1_000))
    }

    @Test
    fun noSplitTwiceInAGameAndEveryRoundIsAtLeastThreeSecondsFromTheOneBefore() {
        BingoLevel.entries.forEach { level ->
            games(level).forEach { game ->
                assertEquals(BingoDraw.ROUNDS, game.size)
                assertEquals(BingoDraw.ROUNDS, game.map { it.splitSec }.toSet().size, "$level $game")
                assertTrue(game.zipWithNext().all { (a, b) -> abs(a.splitSec - b.splitSec) >= BingoDraw.MIN_STEP_S }, "$level $game")
            }
        }
    }

    @Test
    fun everySecondOfALevelAndEveryRateThatGoesWithItCanComeUp() {
        BingoLevel.entries.forEach { level ->
            assertEquals(pairs(level).toSet(), games(level).flatten().toSet(), level.id)
            assertTrue(BingoDraw.splits(level).all { BingoDraw.rates(level, it).size in 2..3 }, level.id)
            assertTrue(pairs(level).all { it.spm in BingoDraw.MIN_SPM..BingoDraw.MAX_SPM }, level.id)
        }
    }

    /** The work of one stroke, watts of the split (Concept2) times the seconds of a stroke: no pair asks for an odd way of rowing. */
    @Test
    fun everyPairAsksForANormalStrokeForItsLevel() {
        // the rate follows the split, so the work per stroke stays in a narrow band within a level: about 240, 350 and 510 J
        val joules = mapOf(BingoLevel.EASY to 200.0..285.0, BingoLevel.MEDIUM to 300.0..390.0, BingoLevel.HARD to 440.0..570.0)
        BingoLevel.entries.forEach { level ->
            pairs(level).forEach { (split, spm) ->
                val pace = split / 500.0
                val work = 2.8 / (pace * pace * pace) * 60 / spm
                assertTrue(work in joules.getValue(level), "$level $split at $spm: $work J")
            }
        }
    }

    @Test
    fun everyRateFromTwentyToThirtyCanComeUpAtEveryLevelAndNeverAFastSplitWithALowRate() {
        assertEquals(20, BingoDraw.MIN_SPM)
        assertEquals(30, BingoDraw.MAX_SPM)
        BingoLevel.entries.forEach { level ->
            assertEquals((20..30).toSet(), pairs(level).map { it.spm }.toSet(), level.id)
            assertEquals((20..30).toSet(), games(level).flatten().map { it.spm }.toSet(), "drawn: ${level.id}")
            // the slowest split goes with 20 (or 21), the fastest with 30 (or 29)
            val slow = BingoDraw.splits(level).last
            val fast = BingoDraw.splits(level).first
            assertEquals(listOf(20, 21), BingoDraw.rates(level, slow), level.id)
            assertEquals(listOf(29, 30), BingoDraw.rates(level, fast), level.id)
        }
    }

    @Test
    fun theGameHasANewIdentityBecauseTheDrawChanged() {
        BingoLevel.entries.forEach { assertEquals("bingo:2:${it.id}", Game.Bingo(it).plan.game) }
    }

    @Test
    fun anotherGroupOrAnotherStartIsAnotherGame() {
        val one = BingoDraw.targets(BingoLevel.MEDIUM, "g1", 3, 1_000)
        val others = listOf(
            BingoDraw.targets(BingoLevel.MEDIUM, "g2", 3, 1_000),
            BingoDraw.targets(BingoLevel.MEDIUM, "g1", 4, 1_000),
            BingoDraw.targets(BingoLevel.MEDIUM, "g1", 3, 2_000),
        )
        assertTrue(others.all { it != one })
    }

    @Test
    fun theStarterChoosesOneOfThreeLevels() {
        assertEquals(listOf("easy", "medium", "hard"), BingoLevel.entries.map { it.id })
        assertEquals(BingoLevel.HARD, BingoLevel.of("hard"))
        assertEquals(null, BingoLevel.of("extreme"))
    }
}
