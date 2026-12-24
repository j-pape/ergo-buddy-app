package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Silence during the ramp: a rower who stopped (link connected) versus a lost connection, and the clock across a reconnect. */
class RampLinkTest {
    private fun ramping(seconds: Int): Pair<RampTestRunner, SimRower> {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        repeat(seconds) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        return runner to sim
    }

    @Test fun aLostLinkBeforeSixMinutesAbortsWithoutResult() {
        val (runner, sim) = ramping(200)
        runner.setLinkConnected(false)
        repeat(16) { sim.silence() }
        assertEquals(RampPhase.DONE, runner.phase)
        assertTrue(runner.aborted)
        assertEquals(RampResultStatus.NO_RESULT, runner.result!!.status)
        assertEquals(listOf(RampReason.NO_DATA), runner.result!!.reasons)
        assertNull(runner.buildRecord(false, 0, runner.tick(sim.sec * 1000L)).ftpCandidateW)
        assertTrue(runner.drainCues().any { it == RampCue.RampEnded(RampEndReason.NO_DATA) })
    }

    @Test fun aLostLinkAfterSixMinutesGivesALessReliableResultUpToTheLastPacket() {
        val (runner, sim) = ramping(500)
        runner.setLinkConnected(false)
        repeat(16) { sim.silence() }
        assertEquals(RampPhase.DONE, runner.phase, "no cool-down without a connection")
        assertFalse(runner.aborted)
        val r = runner.result!!
        assertEquals(RampResultStatus.LESS_RELIABLE, r.status)
        assertTrue(RampReason.LINK_LOST in r.reasons)
        assertNotNull(r.ftpW)
        assertEquals(500, r.rampSec, "computed up to the last packet: the silence adds nothing to Ptarget")
        assertEquals(RampEndReason.LINK_LOST, runner.info.endReason)
        assertEquals(r.ftpW, runner.buildRecord(true, 0, runner.tick(sim.sec * 1000L)).ftpCandidateW)
        assertTrue(runner.drainCues().any { it == RampCue.RampEnded(RampEndReason.LINK_LOST) })
    }

    @Test fun exactlyAtTheMinimumASixMinuteRampStillGivesAResult() {
        val (runner, sim) = ramping(360)
        runner.setLinkConnected(false)
        repeat(16) { sim.silence() }
        assertEquals(RampResultStatus.LESS_RELIABLE, runner.result!!.status)
    }

    @Test fun aLostLinkThatComesBackWithinFifteenSecondsDoesNotEndTheRamp() {
        val (runner, sim) = ramping(300)
        runner.setLinkConnected(false)
        repeat(12) { sim.silence() }
        assertTrue(runner.info.suspended)
        runner.setLinkConnected(true)
        repeat(30) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        assertEquals(RampPhase.RAMP, runner.phase)
        assertFalse(runner.info.suspended)
    }

    @Test fun powerNeverCountsAsLowDuringSilence() {
        val (runner, sim) = ramping(100)
        runner.setLinkConnected(false)
        repeat(14) { sim.silence() }
        assertEquals(RampPhase.RAMP, runner.phase, "14 s with a lost link: nothing is judged, nothing ends")
    }

    @Test fun aConnectedLinkThatStaysSilentEndsTheRampNormallyAtTheLastPacket() {
        // some machines send nothing when the rower stops, while Bluetooth stays connected
        val (runner, sim) = ramping(500)
        repeat(9) { sim.silence() }
        assertEquals(RampPhase.RAMP, runner.phase, "not yet after 9 s")
        sim.silence()
        assertEquals(RampPhase.COOLDOWN, runner.phase, "after 10 s of silence the rower has stopped")
        assertEquals(RampEndReason.NO_STROKE, runner.info.endReason)
        val r = runner.result!!
        assertEquals(500, r.rampSec, "the end time is the last packet")
        assertNotNull(r.ftpW)
        assertFalse(RampReason.LINK_LOST in r.reasons)
        assertFalse(runner.aborted)
        assertTrue(runner.drainCues().any { it is RampCue.CooldownStart })
    }

    @Test fun nineSecondsOfSilenceOnAConnectedLinkAreFine() {
        val (runner, sim) = ramping(300)
        repeat(9) { sim.silence() }
        repeat(20) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        assertEquals(RampPhase.RAMP, runner.phase)
    }

    @Test fun aReconnectKeepsTheClockAndTheRampGoesOn() {
        // after a reconnect the samples keep coming on the same monotonic clock (receipt time): the ramp simply continues with the same steps
        val (runner, sim) = ramping(200)
        val stepBefore = runner.info.step
        runner.setLinkConnected(false)
        repeat(8) { sim.silence() }
        runner.setLinkConnected(true)
        repeat(100) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        assertEquals(RampPhase.RAMP, runner.phase)
        assertTrue(runner.info.step > stepBefore)
        assertEquals((200 + 8 + 100) / 60 + 1, runner.info.step, "the step clock ran on during the gap")
    }

    @Test fun aSampleOlderThanTheLastOneIsIgnoredInsteadOfBreakingTheSeries() {
        val (runner, sim) = ramping(50)
        runner.onSample(WorkoutSample((sim.sec - 5) * 1000L, 500.0, 24.0, 140.0, 0.0, sim.strokes + 1))
        repeat(20) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        assertEquals(RampPhase.RAMP, runner.phase)
    }
}
