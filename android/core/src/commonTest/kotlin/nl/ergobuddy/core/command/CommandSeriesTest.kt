package nl.ergobuddy.core.command

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CommandSeriesTest {
    @Test fun theSameSeedGivesTheSameSeriesAndAnotherSeedAnotherOne() {
        val a = CommandSeries(42)
        val b = CommandSeries(42)
        assertEquals((1..60).map { a.call(it) }, (1..60).map { b.call(it) })
        assertNotEquals((1..30).map { a.call(it) }, (1..30).map { CommandSeries(43).call(it) })
        // asking in another order gives the same calls
        val c = CommandSeries(42)
        assertEquals(a.call(40), c.call(40))
        assertEquals(a.call(3), c.call(3))
    }

    @Test fun stopAndHoldOnlyComeWithCommandAndNoOrderTwiceInARow() {
        for (seed in 1L..200L) {
            val s = CommandSeries(seed)
            val calls = (1..80).map { s.call(it) }
            assertTrue(calls.filter { !it.withCommand }.none { it.order.onlyWithCommand }, "seed $seed")
            assertTrue(calls.zipWithNext().none { (x, y) -> x.order == y.order }, "seed $seed")
        }
    }

    @Test fun theShareWithoutCommandRisesFromThirtyToFiftyPercent() {
        assertEquals(0.3, CommandSeries.shareWithoutCommand(1), 1e-9)
        assertEquals(0.5, CommandSeries.shareWithoutCommand(20), 1e-9)
        assertEquals(0.5, CommandSeries.shareWithoutCommand(60), 1e-9)
        val seeds = 1L..2000L
        val early = seeds.flatMap { s -> (1..3).map { CommandSeries(s).call(it) } }
        val late = seeds.flatMap { s -> (25..27).map { CommandSeries(s).call(it) } }
        val earlyShare = early.count { !it.withCommand } / early.size.toDouble()
        val lateShare = late.count { !it.withCommand } / late.size.toDouble()
        assertTrue(earlyShare in 0.25..0.36, "early $earlyShare")
        assertTrue(lateShare in 0.44..0.56, "late $lateShare")
    }

    @Test fun theCombinedOrderComesMoreOftenFromTheFifteenthCall() {
        val seeds = 1L..2000L
        fun share(range: IntRange) = seeds.flatMap { s -> range.map { CommandSeries(s).call(it) } }.let { l -> l.count { it.order == CommandOrder.FASTER_AND_STRONGER } / l.size.toDouble() }
        assertTrue(share(15..20) > 1.6 * share(6..11), "${share(15..20)} against ${share(6..11)}")
    }

    @Test fun theWindowsShrinkFromFourToThreeToTwoStrokesAndHoldKeepsFour() {
        assertEquals(listOf(4, 4, 3, 3, 3, 2, 2, 2), (1..8).map { CommandSeries.windowStrokes(it, CommandOrder.FASTER) })
        assertEquals(4, CommandSeries.windowStrokes(9, CommandOrder.HOLD))
        for (i in 1..20) assertTrue(CommandSeries(7).restStrokes(i) in 3..5)
    }
}
