package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals

class BingoRangesTest {
    @Test fun theRangesOfTheLevelsAreWhatTheStartPageShows() {
        // split 2:20-2:45, 2:05-2:25 and 1:50-2:08; tempo 18-22, 20-25 and 21-26
        assertEquals(140..165, BingoDraw.splits(BingoLevel.EASY))
        assertEquals(125..145, BingoDraw.splits(BingoLevel.MEDIUM))
        assertEquals(110..128, BingoDraw.splits(BingoLevel.HARD))
        assertEquals(18..22, BingoDraw.rateRange(BingoLevel.EASY))
        assertEquals(20..25, BingoDraw.rateRange(BingoLevel.MEDIUM))
        assertEquals(21..26, BingoDraw.rateRange(BingoLevel.HARD))
    }

    @Test fun everyDrawnTargetLiesInItsLevelsRanges() {
        for (level in BingoLevel.entries) for (seed in 1L..200L) for (t in BingoDraw.targets(level, "g", seed, seed * 1000)) {
            assert(t.splitSec in BingoDraw.splits(level) && t.spm in BingoDraw.rateRange(level)) { "$level $t" }
        }
    }
}
