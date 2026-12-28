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

    @Test fun theShareWithoutCommandRisesFromFivePercentToFiftyPercentAtTheFifteenthCall() {
        assertEquals(0.05, CommandSeries.shareWithoutCommand(1), 1e-9)
        assertEquals(0.50, CommandSeries.shareWithoutCommand(15), 1e-9)
        assertEquals(0.50, CommandSeries.shareWithoutCommand(60), 1e-9)
        assertTrue(CommandSeries.shareWithoutCommand(8) in 0.26..0.29)
        val rises = (1..15).map { CommandSeries.shareWithoutCommand(it) }
        assertTrue(rises.zipWithNext().all { (a, b) -> b > a })
    }

    @Test fun neverThreeWithoutCommandoInARow() {
        for (seed in 1L..3000L) {
            val s = CommandSeries(seed)
            val flags = (1..80).map { s.call(it).withCommand }
            for (i in 2 until flags.size) assertTrue(flags[i] || flags[i - 1] || flags[i - 2], "seed $seed calls ${i - 1} to ${i + 1}")
        }
    }

    @Test fun theShareThatIsReallyMetPerStretchOfTheGame() {
        val seeds = 1L..6000L
        fun share(range: IntRange): Double {
            var without = 0
            var all = 0
            for (seed in seeds) { val s = CommandSeries(seed); for (i in range) { all++; if (!s.call(i).withCommand) without++ } }
            return without.toDouble() / all
        }
        val first = share(1..5); val second = share(6..10); val third = share(11..15); val rest = share(16..40)
        fun r(x: Double) = kotlin.math.round(x * 1000) / 1000.0
        println("SHARE WITHOUT COMMANDO: calls 1-5 ${r(first)}, 6-10 ${r(second)}, 11-15 ${r(third)}, 16-40 ${r(rest)}")
        // the share that is really met follows the ramp: 5 % at the first call, then up to 50 % and flat
        assertTrue(rest in 0.49..0.51, "$rest")
        assertTrue(third in 0.38..0.50, "$third")
        assertTrue(second in 0.18..0.32, "$second")
        assertTrue(first in 0.04..0.16, "$first")
        val firstOnly = seeds.count { !CommandSeries(it).call(1).withCommand } / seeds.count().toDouble()
        assertTrue(firstOnly in 0.04..0.06, "$firstOnly")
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

    @Test fun theDrawnChanceGivesTheWantedShareWithAtMostTwoInARow() {
        assertEquals(0.618, CommandSeries.drawnChance(0.5), 0.001)
        assertEquals(0.05, CommandSeries.drawnChance(0.05), 0.004)
        // the share of the chain with at most two in a row: (p + p^2) / (1 + p + p^2)
        for (t in listOf(0.05, 0.2, 0.35, 0.5)) {
            val p = CommandSeries.drawnChance(t)
            assertEquals(t, (p + p * p) / (1 + p + p * p), 1e-9)
        }
    }

    @Test fun theSeriesChangedSoTheGroupIdentityIsCommandThree() {
        assertEquals("command:3", nl.ergobuddy.core.group.Game.Command.plan.game)
    }
}
