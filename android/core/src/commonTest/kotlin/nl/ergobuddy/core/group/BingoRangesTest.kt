package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BingoRangesTest {
    @Test fun theRangesOfTheLevelsAreWhatTheStartPageShows() {
        // split 2:20-2:45, 2:05-2:25 and 1:50-2:08
        assertEquals(140..165, BingoDraw.splits(BingoLevel.EASY))
        assertEquals(125..145, BingoDraw.splits(BingoLevel.MEDIUM))
        assertEquals(110..128, BingoDraw.splits(BingoLevel.HARD))
        // the owner chose 20 to 30 at all three levels
        for (level in BingoLevel.entries) assertEquals(20..30, BingoDraw.rateRange(level))
    }

    @Test fun everyDrawnTargetLiesInItsLevelsRanges() {
        for (level in BingoLevel.entries) for (seed in 1L..200L) for (t in BingoDraw.targets(level, "g", seed, seed * 1000)) {
            assertTrue(t.splitSec in BingoDraw.splits(level) && t.spm in BingoDraw.rateRange(level), "$level $t")
        }
    }
}
