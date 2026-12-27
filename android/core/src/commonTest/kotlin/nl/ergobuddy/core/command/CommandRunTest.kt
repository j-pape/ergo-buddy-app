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

    @Test fun aWronglyFollowedOrderCostsALifeAndTheCoachSaysGefoptButNotJeBentAf() {
        // find a seed whose first order is without commando, then do the order anyway
        val seed = (1L..200L).first { !CommandSeries(it).call(1).withCommand && CommandSeries(it).call(1).order == CommandOrder.STRONGER }
        val r = Rower(seed)
        r.tick()
        r.toOrder()
        assertEquals(1, r.run.call!!.index)
        repeat(8) { if (r.run.reaction == null) r.row(percent = 120.0) }
        assertTrue(!r.run.over, "one mistake is no end")
        assertEquals(2, r.run.lives)
        assertEquals(0, r.run.good)
        assertTrue("Gefopt!" in r.said)
        assertTrue("Je bent af!" !in r.said)
        // a rower who answers every order with a hard stroke makes three mistakes soon: only then "Je bent af!", once
        var guard = 0
        while (!r.run.over && guard++ < 600) r.row(percent = 130.0)
        assertTrue(r.run.over)
        assertEquals(0, r.run.lives)
        assertEquals("Je bent af!", r.said.last())
        assertEquals(1, r.said.count { it == "Je bent af!" })
        val o = r.run.outcome(true)
        assertTrue((o.detail["fell"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() >= 3)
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


/** The demo rower plays the game: it follows the orders (rate and power), now and then makes the mistake, and the spoken lines come at the right moments. */
class CommandDemoTest {
    private class Said(val atMs: Long, val text: String, val urgent: Boolean)

    private class Play(seed: Long, demoMistakes: Boolean = true) {
        val run = CommandRun(seed, 200, demoMistakes)
        val said = ArrayList<Said>()
        var t = 0L
        private var strokes = 0
        private var nextStroke = 2000L
        private var lastStrokeAt = 0L
        private var percent = 75.0

        fun tick() {
            val ago = if (strokes == 0) null else t - lastStrokeAt
            run.update(t, Effort(percent, percent * 2, percent, strokes, false, ago))
            val lines = run.spoken()
            val urgent = run.interruptsSpeech
            lines.forEach { said += Said(t, it.text, urgent) }
        }

        /** Plays until the rower is out or [limitMs] is over; the number of orders done right. */
        fun play(limitMs: Long = 30 * 60_000L): Int {
            tick()
            while (!run.over && t < limitMs) {
                t += 100
                val want = run.demoEffortPercent(t)
                val spm = run.demoSpm(t)
                if (want > 0.0 && t >= nextStroke) {
                    percent = want
                    strokes++
                    lastStrokeAt = t
                    nextStroke = t + (60_000.0 / spm).toLong()
                }
                if (want <= 0.0 && t >= nextStroke) nextStroke = t + 100
                tick()
            }
            return run.good
        }
    }

    @Test fun theDemoRowerFollowsTheOrdersAndFallsInTheEndOnAMistake() {
        val results = (1L..40L).map { Play(it).also { p -> p.play() }.run.good }
        assertTrue(results.all { it >= 0 })
        assertTrue(results.count { it >= 4 } >= 30, "most games get past the first orders: $results")
        assertTrue(results.count { it >= 120 } == 0, "the mistake comes in the end: $results")
        // it is a game: the demo is not out at the very first order
        assertTrue(results.count { it == 0 } <= 3, "too many at once: $results")
    }

    @Test fun aRowerWhoDoesEverythingRightMakesItToTheFortiethOrderAndTheGameEndsThere() {
        val p = Play(5, demoMistakes = false)
        p.play(limitMs = 60 * 60_000L)
        assertTrue(p.run.over && p.run.madeIt, "made it")
        assertEquals(CommandEngine.MAX_ORDERS, p.run.good)
        assertEquals(3, p.run.lives)
        val o = p.run.outcome(true)
        assertEquals(CommandEngine.MAX_ORDERS, o.score)
        assertEquals("true", (o.detail["madeIt"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertTrue("Je bent af!" !in p.said.map { it.text })
    }

    @Test fun anOrderIsUrgentAndNeverCloseBehindAReactionOrBeforeItsOwnVerdict() {
        for (seed in 1L..15L) {
            val p = Play(seed)
            p.play()
            val lines = p.said
            assertTrue(lines.isNotEmpty())
            for ((i, l) in lines.withIndex()) {
                val isOrder = l.text.contains("!") && l.text !in setOf("Goed zo!", "Goed gehoord!", "Gefopt!", "Je bent af!")
                assertEquals(isOrder, l.urgent, "urgent only for orders: ${l.text}")
                if (!isOrder || i == 0) continue
                // an order does not start within 4 s of what was said before it (a reaction of about a second is long over)
                assertTrue(l.atMs - lines[i - 1].atMs >= 4_000, "seed $seed: '${lines[i - 1].text}' then '${l.text}' after ${l.atMs - lines[i - 1].atMs} ms")
                val after = lines.getOrNull(i + 1) ?: continue
                // and its own verdict comes after it has been heard (an order is about 1.5 s)
                assertTrue(after.atMs - l.atMs >= 2_500, "seed $seed: '${l.text}' then '${after.text}' after ${after.atMs - l.atMs} ms")
            }
        }
    }
}

private object VoiceTexts {
    fun line(c: CommandCall): String = nl.ergobuddy.core.voice.VoiceTemplates.commandOrderLine(CommandRun.word(c.order), c.withCommand)!!
}
