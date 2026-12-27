package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BingoDrawTest {
    private fun games(level: BingoLevel) = (0L until 500L).map { BingoDraw.targets(level, "group", it, 1_800_000_000_000 + it) }

    @Test
    fun everyPhoneDrawsTheSameFromTheSameStart() {
        assertEquals(BingoDraw.targets(BingoLevel.EASY, "g1", 3, 1_000), BingoDraw.targets(BingoLevel.EASY, "g1", 3, 1_000))
    }

    @Test
    fun aGameHasFiveRoundsAndNeverTheSameTargetTwiceInARow() {
        BingoLevel.entries.forEach { level ->
            games(level).forEach { game ->
                assertEquals(BingoDraw.ROUNDS, game.size)
                assertTrue(game.zipWithNext().none { (a, b) -> a == b }, "$level $game")
                assertTrue(BingoDraw.table(level).containsAll(game))
            }
        }
    }

    @Test
    fun everyTargetOfALevelCanComeUpAndNoneIsTooFastForAWaterRower() {
        BingoLevel.entries.forEach { level ->
            assertEquals(BingoDraw.table(level).toSet(), games(level).flatten().toSet(), level.id)
            assertTrue(BingoDraw.table(level).all { it.spm in 18..BingoDraw.MAX_SPM }, level.id)
        }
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
