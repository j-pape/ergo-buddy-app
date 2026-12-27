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

    private inner class Row(vararg calls: CommandCall) {
        val engine = CommandEngine(Forced(calls.toList()))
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

    @Test fun withCommandoDoingNothingIsMissedAfterTheWindowAndTheRowerIsOut() {
        val row = Row(call(1, CommandOrder.STRONGER, true))
        row.toFirstOrder()
        val v = row.react(4, 2500, 150.0)
        assertNotNull(v)
        assertEquals(CommandOutcome.MISSED, v.outcome)
        assertTrue(row.engine.state().out)
        assertEquals(CommandPhase.OVER, row.engine.state().phase)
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
        assertTrue(row.engine.state().out)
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
        assertEquals(CommandOutcome.MISSED, run(first = 200.0, second = 150.0), "the last one decides")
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
        assertEquals(CommandOutcome.MISSED, bad.react(4, 2500, 185.0)!!.outcome)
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

    @Test fun theStepOfFasterAndSlowerIsThreeAndInProportionBelowTwenty() {
        assertEquals(3.0, CommandEngine.rateStep(24.0))
        assertEquals(3.0, CommandEngine.rateStep(20.0))
        assertEquals(2.4, CommandEngine.rateStep(16.0), 1e-9)
        val base = CommandBaseline(24.0, 150.0)
        val s = CommandStroke(0, 150.0, 27.0)
        assertTrue(CommandEngine.meets(CommandOrder.FASTER, s, base))
        assertTrue(!CommandEngine.meets(CommandOrder.FASTER, s.copy(rate = 26.9), base))
        assertTrue(CommandEngine.meets(CommandOrder.SLOWER, s.copy(rate = 21.0), base))
        assertTrue(CommandEngine.meets(CommandOrder.STRONGER, s.copy(powerW = 172.5), base))
        assertTrue(!CommandEngine.meets(CommandOrder.STRONGER, s.copy(powerW = 172.0), base))
        assertTrue(CommandEngine.meets(CommandOrder.SOFTER, s.copy(powerW = 127.5), base))
        assertTrue(CommandEngine.meets(CommandOrder.FULL_POWER, s.copy(powerW = 187.5), base))
        assertTrue(!CommandEngine.meets(CommandOrder.FULL_POWER, s.copy(powerW = 180.0), base), "1.15 is not 1.25")
        // "sneller en krachtiger" needs both, in one stroke
        assertTrue(CommandEngine.meets(CommandOrder.FASTER_AND_STRONGER, CommandStroke(0, 175.0, 28.0), base))
        assertTrue(!CommandEngine.meets(CommandOrder.FASTER_AND_STRONGER, CommandStroke(0, 175.0, 25.0), base))
        assertTrue(!CommandEngine.meets(CommandOrder.FASTER_AND_STRONGER, CommandStroke(0, 150.0, 28.0), base))
    }
}
