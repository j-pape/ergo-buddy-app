package nl.ergobuddy.core.command

import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The engine against a rower whose strokes are given exactly: the rules of the design, one by one. */
class CommandEngineTest {
    private class Forced(private val calls: List<CommandCall>) : CommandSeriesSource {
        override fun call(index: Int) = calls[index - 1]
        override fun restStrokes(index: Int) = 3
    }

    private inner class Row(vararg calls: CommandCall, lives: Int = CommandEngine.LIVES) {
        val engine = CommandEngine(Forced(calls.toList()), startLives = lives)
        var t = 0L
        var count = 0

        init { engine.onSample(WorkoutSample(0, strokeCount = 0)) }

        fun stroke(intervalMs: Long = 2500, powerW: Double = 150.0): CommandJudgment? {
            t += intervalMs
            count++
            return engine.onSample(WorkoutSample(t, powerW = powerW, strokeCount = count)).judgment
        }

        fun wait(ms: Long): CommandJudgment? { t += ms; return engine.tick(t).judgment }

        /** Rows at the normal level until the first order may be given, and gives it. */
        fun toFirstOrder(): CommandCall {
            var guard = 0
            while (engine.nextCall() == null && guard++ < 40) stroke()
            return assertNotNull(engine.issueNext(t))
        }

        /** The stroke to think about, then [n] strokes with [interval] and [power]; the verdict, if one came. */
        fun react(n: Int, interval: Long, power: Double, thinkInterval: Long = 2500, thinkPower: Double = 150.0): CommandJudgment? {
            var verdict = stroke(thinkInterval, thinkPower)
            repeat(n) { if (verdict == null) verdict = stroke(interval, power) }
            return verdict
        }
    }

    private fun call(i: Int, order: CommandOrder, withCommand: Boolean) = CommandCall(i, order, withCommand)

    @Test fun theFirstStrokesAfterALongPauseGiveNoStrokeRate() {
        val row = Row(call(1, CommandOrder.FASTER, true))
        repeat(4) { row.stroke() }
        assertEquals(24.0, row.engine.state().rate!!, 0.01)
        // the machine was quiet for 40 s (or restarted): the interval over the pause is no stroke rate
        row.stroke(40_000)
        assertNull(row.engine.state().rate)
        row.stroke(2500)
        assertNull(row.engine.state().rate)
        row.stroke(2500)
        assertEquals(24.0, row.engine.state().rate!!, 0.01)
    }

    @Test fun theLevelIsMeasuredBeforeTheFirstOrderAndAnOrderAppearsOnlyThen() {
        val row = Row(call(1, CommandOrder.FASTER, true))
        assertNull(row.engine.issueNext(0), "nothing is known yet")
        repeat(7) { row.stroke() }
        assertNull(row.engine.nextCall())
        row.stroke()
        assertNotNull(row.engine.nextCall())
        row.engine.issueNext(row.t)
        val base = row.engine.state().baseline!!
        assertEquals(24.0, base.rate, 0.01)
        assertEquals(150.0, base.powerW, 0.01)
        assertEquals(CommandPhase.ORDER, row.engine.state().phase)
    }

    @Test fun withCommandoFasterIsGoodWhenTwoStrokesInARowAreFasterAndTheFirstStrokeDoesNotCount() {
        val row = Row(call(1, CommandOrder.FASTER, true))
        row.toFirstOrder()
        // 1700 ms is 35 per minute; the stroke to think about is still at the old pace and does not count
        val v = row.react(4, 1700, 150.0)
        assertNotNull(v)
        assertEquals(CommandOutcome.FOLLOWED, v.outcome)
        assertTrue(v.strokes.size <= 3, "judged as soon as two in a row were right: ${v.strokes.size}")
        assertEquals(CommandPhase.MEASURING, row.engine.state().phase)
        assertEquals(1, row.engine.state().good)
    }

    @Test fun withCommandoDoingNothingIsMissedAfterTheWindowAndWithOneLifeTheRowerIsOut() {
        val row = Row(call(1, CommandOrder.STRONGER, true))
        row.toFirstOrder()
        val v = row.react(4, 2500, 150.0)
        assertNotNull(v)
        assertEquals(CommandOutcome.MISSED, v.outcome)
        assertTrue(v.out && row.engine.state().out)
        assertEquals(CommandPhase.OVER, row.engine.state().phase)
    }

    @Test fun withThreeLivesAMissedOrderCostsOneAndTheGameGoesOn() {
        val row = Row(call(1, CommandOrder.STRONGER, true), lives = 3)
        row.toFirstOrder()
        val v = row.react(4, 2500, 150.0)
        assertNotNull(v)
        assertEquals(CommandOutcome.MISSED, v.outcome)
        assertEquals(2, v.livesLeft)
        assertTrue(!v.out)
        assertTrue(!row.engine.state().out)
        assertEquals(CommandPhase.MEASURING, row.engine.state().phase, "the game goes on at the normal level")
    }

    @Test fun withoutCommandoDoingNothingIsRightAndOnlyAfterTheWholeWindow() {
        val row = Row(call(1, CommandOrder.SLOWER, false))
        row.toFirstOrder()
        row.stroke()
        repeat(3) { assertNull(row.stroke()) }
        val v = row.stroke()
        assertNotNull(v)
        assertEquals(CommandOutcome.IGNORED, v.outcome)
        assertEquals(1, row.engine.state().good)
    }

    @Test fun withoutCommandoTwoStrokesInARowThatMeetTheCriterionPutTheRowerOut() {
        val row = Row(call(1, CommandOrder.STRONGER, false))
        row.toFirstOrder()
        val v = row.react(4, 2500, 190.0)
        assertNotNull(v)
        assertEquals(CommandOutcome.FOOLED, v.outcome)
        assertEquals(0, v.livesLeft)
        assertTrue(v.out)
    }

    @Test fun withoutCommandoOneStrongStrokeIsNotEnough() {
        val row = Row(call(1, CommandOrder.STRONGER, false))
        row.toFirstOrder()
        row.stroke()
        assertNull(row.stroke(powerW = 190.0))
        assertNull(row.stroke(powerW = 150.0))
        assertNull(row.stroke(powerW = 190.0))
        assertEquals(CommandOutcome.IGNORED, row.stroke(powerW = 150.0)!!.outcome)
    }

    @Test fun fromTheSixthCallTheLastStrokeDecidesWithCommando() {
        fun run(first: Double, second: Double): CommandOutcome {
            val calls = (1..5).map { call(it, CommandOrder.STRONGER, true) } + call(6, CommandOrder.FULL_POWER, true)
            val row = Row(*calls.toTypedArray())
            row.toFirstOrder()
            // five good calls first
            repeat(5) {
                val v = row.react(4, 2500, 190.0)
                assertEquals(CommandOutcome.FOLLOWED, v!!.outcome)
                while (row.engine.nextCall() == null) row.stroke()
                row.engine.issueNext(row.t)
            }
            row.stroke()
            row.stroke(powerW = first)
            return row.stroke(powerW = second)!!.outcome
        }
        assertEquals(CommandOutcome.FOLLOWED, run(first = 150.0, second = 200.0), "the earlier stroke does not matter")
        assertEquals(CommandOutcome.FOLLOWED, run(first = 200.0, second = 150.0), "a good first stroke makes a good mean, which is enough too")
        assertEquals(CommandOutcome.MISSED, run(first = 150.0, second = 150.0))
        assertEquals(CommandOutcome.FOLLOWED, run(first = 200.0, second = 200.0))
    }

    @Test fun stopIsGoodWhenNoStrokeFollowsForThreeSecondsAfterTheOneToThinkAbout() {
        val row = Row(call(1, CommandOrder.STOP, true))
        row.toFirstOrder()
        assertNull(row.stroke())
        assertNull(row.wait(2900))
        assertEquals(CommandOutcome.FOLLOWED, row.wait(200)!!.outcome)
    }

    @Test fun stopIsGoodAlsoWhenTheRowerHadAlreadyStoppedAtTheOrder() {
        val row = Row(call(1, CommandOrder.STOP, true))
        row.toFirstOrder()
        assertNull(row.wait(2900))
        assertEquals(CommandOutcome.FOLLOWED, row.wait(200)!!.outcome)
    }

    @Test fun stopIsMissedWhenTheRowerRowsOn() {
        val row = Row(call(1, CommandOrder.STOP, true))
        row.toFirstOrder()
        assertNull(row.stroke())
        assertEquals(CommandOutcome.MISSED, row.stroke()!!.outcome)
    }

    @Test fun holdIsJudgedOverTheWholeWindowAndOneStrokeOffDoesNotSpoilIt() {
        val ok = Row(call(1, CommandOrder.HOLD, true))
        ok.toFirstOrder()
        assertEquals(CommandOutcome.FOLLOWED, ok.react(4, 2500, 152.0)!!.outcome)
        val slightlyOff = Row(call(1, CommandOrder.HOLD, true))
        slightlyOff.toFirstOrder()
        slightlyOff.stroke()
        slightlyOff.stroke(powerW = 150.0)
        slightlyOff.stroke(powerW = 165.0)
        slightlyOff.stroke(powerW = 150.0)
        assertEquals(CommandOutcome.FOLLOWED, slightlyOff.stroke(powerW = 150.0)!!.outcome)
        val bad = Row(call(1, CommandOrder.HOLD, true))
        bad.toFirstOrder()
        assertEquals(CommandOutcome.MISSED, bad.react(4, 2500, 220.0)!!.outcome)
    }

    @Test fun noStrokeForEightSecondsIsStoppingAndWrongWithOrWithoutCommando() {
        for (withCommand in listOf(true, false)) {
            val row = Row(call(1, CommandOrder.SOFTER, withCommand))
            row.toFirstOrder()
            row.stroke()
            assertNull(row.wait(7900))
            assertEquals(CommandOutcome.MISSED, row.wait(200)!!.outcome, "with commando: $withCommand")
        }
    }

    @Test fun theSafetyNetEndsAnOrderAfterTwentySeconds() {
        val slow = Row(call(1, CommandOrder.FASTER, true))
        slow.toFirstOrder()
        // strokes every 6 s are never 8 s apart, and never faster: after 20 s it is over
        assertNull(slow.stroke(6000))
        assertNull(slow.stroke(6000))
        assertNull(slow.stroke(6000))
        assertEquals(CommandOutcome.MISSED, slow.stroke(3000)?.outcome ?: slow.wait(10)!!.outcome)
        val without = Row(call(1, CommandOrder.FASTER, false))
        without.toFirstOrder()
        repeat(3) { without.stroke(6000) }
        assertEquals(CommandOutcome.IGNORED, without.stroke(3000)?.outcome ?: without.wait(10)!!.outcome)
    }

    @Test fun aStrokeCounterThatJumpsDoesNotCountAsAStrokeAndSpoilsTheRateForAWhile() {
        val row = Row(call(1, CommandOrder.FASTER, true))
        row.toFirstOrder()
        row.stroke()
        row.count += 1 // a stroke was missed: the counter jumps by two
        row.t += 1000
        row.count++
        assertNull(row.engine.onSample(WorkoutSample(row.t, powerW = 150.0, strokeCount = row.count)).judgment)
        assertNull(row.engine.state().rate, "no rate right after a gap")
    }

    @Test fun doingIsRightEarlyAndBeingFooledNeedsAClearChange() {
        val base = CommandBaseline(24.0, 150.0)
        val s = CommandStroke(0, 150.0, 24.0)
        // doing: rate 1 stroke per minute, power 8 %, "Vol kracht" 12 %, from the edge
        assertTrue(CommandEngine.meets(CommandOrder.FASTER, s.copy(rate = 25.0), base))
        assertTrue(!CommandEngine.meets(CommandOrder.FASTER, s.copy(rate = 24.9), base))
        assertTrue(CommandEngine.meets(CommandOrder.SLOWER, s.copy(rate = 23.0), base))
        assertTrue(CommandEngine.meets(CommandOrder.STRONGER, s.copy(powerW = 162.5), base))
        assertTrue(!CommandEngine.meets(CommandOrder.STRONGER, s.copy(powerW = 161.5), base))
        assertTrue(CommandEngine.meets(CommandOrder.SOFTER, s.copy(powerW = 138.0), base))
        assertTrue(CommandEngine.meets(CommandOrder.FULL_POWER, s.copy(powerW = 168.5), base))
        assertTrue(!CommandEngine.meets(CommandOrder.FULL_POWER, s.copy(powerW = 167.5), base))
        // being fooled: rate 5.5, power 25 %, "Vol kracht" 35 %, and exactly at the edge is not being fooled
        assertTrue(!CommandEngine.meets(CommandOrder.FASTER, s.copy(rate = 29.5), base, fooled = true))
        assertTrue(CommandEngine.meets(CommandOrder.FASTER, s.copy(rate = 29.6), base, fooled = true))
        assertTrue(!CommandEngine.meets(CommandOrder.STRONGER, s.copy(powerW = 187.5), base, fooled = true))
        assertTrue(CommandEngine.meets(CommandOrder.STRONGER, s.copy(powerW = 188.0), base, fooled = true))
        assertTrue(!CommandEngine.meets(CommandOrder.FULL_POWER, s.copy(powerW = 202.5), base, fooled = true))
        assertTrue(CommandEngine.meets(CommandOrder.FULL_POWER, s.copy(powerW = 203.0), base, fooled = true))
        assertTrue(!CommandEngine.meets(CommandOrder.SLOWER, s.copy(rate = 18.5), base, fooled = true))
        assertTrue(CommandEngine.meets(CommandOrder.SLOWER, s.copy(rate = 18.4), base, fooled = true))
        // the combined order: doing needs both the right way and one of them clearly; being fooled needs both clearly
        assertTrue(CommandEngine.meets(CommandOrder.FASTER_AND_STRONGER, CommandStroke(0, 156.0, 25.5), base))
        assertTrue(CommandEngine.meets(CommandOrder.FASTER_AND_STRONGER, CommandStroke(0, 166.0, 24.6), base))
        assertTrue(!CommandEngine.meets(CommandOrder.FASTER_AND_STRONGER, CommandStroke(0, 140.0, 28.0), base), "power went the wrong way")
        assertTrue(!CommandEngine.meets(CommandOrder.FASTER_AND_STRONGER, CommandStroke(0, 156.0, 25.0), base, fooled = true))
        assertTrue(CommandEngine.meets(CommandOrder.FASTER_AND_STRONGER, CommandStroke(0, 190.0, 30.0), base, fooled = true))
    }

    @Test fun theBandsAreNeverNarrowerThanTheOwnSpreadOfTheRower() {
        val steady = CommandBands(CommandBaseline(24.0, 150.0, rateSpread = 0.3, powerSpread = 0.04))
        assertEquals(CommandEngine.DO_POWER, steady.doPower)
        assertEquals(CommandEngine.FOOL_POWER, steady.foolPower)
        val wild = CommandBands(CommandBaseline(24.0, 150.0, rateSpread = 3.0, powerSpread = 0.25))
        val f = kotlin.math.sqrt(1.0 + 1.0 / CommandEngine.BASELINE_STROKES) // one stroke, and the error of the normal level
        assertEquals(0.25 * CommandEngine.K_FOOL * f, wild.foolPower, 1e-9)
        assertEquals(3.0 * CommandEngine.K_FOOL * f, wild.foolRate, 1e-9)
        assertTrue(wild.holdPower >= 0.25 * CommandEngine.K_FOOL)
        // a mean of four strokes spreads half as much: narrower, but still never below the fixed band
        assertTrue(CommandBands(CommandBaseline(24.0, 150.0, powerSpread = 0.25), strokes = 4).foolPower >= CommandEngine.FOOL_POWER)
    }

    @Test fun threeMistakesEndTheGameAndAGoodOrderBetweenDoesNotGiveALifeBack() {
        val row = Row(call(1, CommandOrder.STRONGER, true), call(2, CommandOrder.STRONGER, true), call(3, CommandOrder.STRONGER, false), call(4, CommandOrder.STRONGER, true), lives = 3)
        row.toFirstOrder()
        assertEquals(2, row.react(4, 2500, 150.0)!!.livesLeft)
        var guard = 0
        while (row.engine.nextCall() == null && guard++ < 40) row.stroke()
        row.engine.issueNext(row.t)
        // a good one in between: done right, still two lives
        val good = row.react(4, 2500, 190.0)!!
        assertEquals(CommandOutcome.FOLLOWED, good.outcome)
        assertEquals(2, good.livesLeft)
        guard = 0
        while (row.engine.nextCall() == null && guard++ < 40) row.stroke()
        row.engine.issueNext(row.t)
        val second = row.react(4, 2500, 200.0)!!
        assertEquals(CommandOutcome.FOOLED, second.outcome)
        assertEquals(1, second.livesLeft)
        guard = 0
        while (row.engine.nextCall() == null && guard++ < 40) row.stroke()
        row.engine.issueNext(row.t)
        val third = row.react(4, 2500, 150.0)!!
        assertEquals(CommandOutcome.MISSED, third.outcome)
        assertEquals(0, third.livesLeft)
        assertTrue(third.out)
        assertTrue(row.engine.state().out)
        assertEquals(CommandPhase.OVER, row.engine.state().phase)
    }
}
