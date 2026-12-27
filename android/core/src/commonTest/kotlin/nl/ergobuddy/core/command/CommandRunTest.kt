package nl.ergobuddy.core.command

import nl.ergobuddy.core.game.Effort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The run of the frame around the engine: orders, verdicts and the coach, with strokes given the way the frame gives them. */
class CommandRunTest {
    private class Rower(seed: Long) {
        val run = CommandRun(seed, 200)
        var t = 0L
        var strokes = 0
        var lastStrokeAt = 0L
        val said = ArrayList<String>()

        /** Rows one stroke after [interval] with [percent] of the FTP, and lets the frame tick every 100 ms on the way. */
        fun stroke(interval: Long = 2500, percent: Double = 75.0) {
            val end = t + interval
            while (t + 100 < end) { t += 100; tick() }
            t = end
            strokes++
            lastStrokeAt = t
            tick()
        }

        /** Rows normally until an order is on. */
        fun toOrder() { var guard = 0; while (run.call == null && guard++ < 40) row() }

        fun tick() {
            val ago = if (strokes == 0) null else t - lastStrokeAt
            run.update(t, Effort(75.0, 150.0, lastPercent, strokes, false, ago))
            run.spoken().forEach { said += it.text }
        }

        var lastPercent = 75.0
        fun row(interval: Long = 2500, percent: Double = 75.0) { lastPercent = percent; stroke(interval, percent) }
    }

    @Test fun theCoachMeasuresFirstThenGivesTheFirstOrderAndSaysIt() {
        val r = Rower(1)
        r.tick()
        repeat(12) { r.row() }
        assertEquals("We meten je normale tempo. Roei rustig door.", r.said.first())
        val call = assertNotNull(r.run.call)
        assertEquals(1, call.index)
        val expected = VoiceTexts.line(call)
        assertEquals(expected, r.said.last())
    }

    @Test fun aWronglyFollowedOrderPutsTheRowerOutAndTheGameIsOver() {
        // find a seed whose first order is without commando, then do the order anyway
        val seed = (1L..200L).first { !CommandSeries(it).call(1).withCommand && CommandSeries(it).call(1).order == CommandOrder.STRONGER }
        val r = Rower(seed)
        r.tick()
        r.toOrder()
        assertEquals(1, r.run.call!!.index)
        repeat(8) { if (!r.run.over) r.row(percent = 110.0) }
        assertTrue(r.run.over)
        assertEquals(0, r.run.good)
        assertTrue("Gefopt!" in r.said)
        assertEquals("Je bent af!", r.said.last())
        val o = r.run.outcome(true)
        assertEquals(0, o.score)
        assertEquals(1, (o.detail["fell"] as kotlinx.serialization.json.JsonPrimitive).content.toInt())
    }

    @Test fun anOrderWithCommandoThatIsDoneCountsAndTheNextOneComesAfterTheReaction() {
        val seed = (1L..400L).first { CommandSeries(it).call(1).withCommand && CommandSeries(it).call(1).order == CommandOrder.STRONGER }
        val r = Rower(seed)
        r.tick()
        r.toOrder()
        assertEquals(1, r.run.call!!.index)
        repeat(6) { if (r.run.good == 0) r.row(percent = 110.0) }
        assertEquals(1, r.run.good)
        assertTrue("Goed zo!" in r.said)
        assertNull(r.run.call, "the reaction first")
        repeat(14) { r.row() }
        assertTrue(r.run.reached >= 2, "then the next order came: ${r.said}")
    }

    @Test fun theSameSeedGivesTheSameSeriesOnEveryPhone() {
        fun firstOrders(seed: Long): List<String> {
            val r = Rower(seed)
            r.tick()
            repeat(12) { r.row() }
            return r.said.filter { it != "We meten je normale tempo. Roei rustig door." }
        }
        assertEquals(firstOrders(77), firstOrders(77))
    }

    @Test fun anOrderThatWasGivenIsTimedFromTheMomentItAppearsAndTheScreenKnowsIt() {
        val r = Rower(3)
        r.tick()
        repeat(12) { r.row() }
        val c = assertNotNull(r.run.call)
        assertTrue(r.run.issuedAtMs > 0)
        assertEquals(CommandSeries.windowStrokes(c.index, c.order), r.run.engine.state().strokesAllowed)
    }
}

private object VoiceTexts {
    fun line(c: CommandCall): String = nl.ergobuddy.core.voice.VoiceTemplates.commandOrderLine(CommandRun.word(c.order), c.withCommand)!!
}
