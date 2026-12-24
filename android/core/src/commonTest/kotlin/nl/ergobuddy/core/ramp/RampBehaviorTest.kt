package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.TargetStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Simulated rowers through the whole runner: warm-up, ramp, end detection, result, cool-down. Capacity C = the step power they can still hold. */
class RampBehaviorTest {
    /** Holds target + 2 W up to [capacity] W, then falls clearly below the step. */
    private fun exhaustedAt(capacity: Int): (Int, Int) -> Double? = { _, target -> if (target <= capacity) target + 2.0 else target - 20.0 }

    private fun runTo(known: Int? = null, estimated: Int = 150, warmPower: Double = 100.0, rower: (Int, Int) -> Double?): Pair<RampTestRunner, SimRower> {
        val runner = newRunner(known, estimated)
        val sim = SimRower(runner)
        sim.warmup(warmPower)
        sim.ramp(powerFor = rower)
        return runner to sim
    }

    @Test fun theSetupComesFromThePeasyOfTheWarmup() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        assertEquals(RampPhase.RAMP, runner.phase)
        val s = runner.setup!!
        assertEquals(100.0, s.peasyW!!, 3.0)
        assertEquals(70, s.startW)
        assertEquals(StepScheme(10, 60), s.scheme)
        assertEquals("Stap 1 · 70 W", runner.workout.blocks.first { it.name.startsWith("Stap") }.name)
    }

    @Test fun exhaustionBelowTheStepEndsTheRampAfterTwentySeconds() {
        val (runner, _) = runTo(rower = exhaustedAt(200))
        assertEquals(RampPhase.COOLDOWN, runner.phase)
        assertEquals(RampEndReason.BELOW_TARGET, runner.info.endReason)
        val r = runner.result!!
        assertNotNull(r.ftpW)
        // best minute is about 200 W: FTP about 150
        assertTrue(r.ftpW!! in 143..155, "ftp ${r.ftpW}")
        assertEquals(RampResultStatus.OK, r.status)
        val cues = runner.drainCues()
        assertTrue(cues.any { it is RampCue.Warning }, "the warning comes before the end")
        assertTrue(cues.indexOfFirst { it is RampCue.Warning } < cues.indexOfFirst { it is RampCue.RampEnded })
        assertTrue(cues.last() is RampCue.CooldownStart)
    }

    @Test fun aSlowFadeEndsAfterTwoMissedSteps() {
        // never more than 7 W under the step: the "below" rule (10 W) stays quiet, only the step means (5 W) notice
        val (runner, sim) = runTo { _, target -> if (target <= 150) target + 2.0 else target - 7.0 }
        assertEquals(RampEndReason.SLOW_FADE, runner.info.endReason)
        val ramp = runner.result!!.rampSec
        assertEquals(0, ramp % 60, "the slow fade rule fires at a step boundary")
        assertTrue(ramp in 600..800, "ramp $ramp s")
        assertTrue(sim.sec > 0)
    }

    @Test fun aSuddenStopEndsAfterEightSecondsWithoutStroke() {
        var stoppedAt = -1
        val (runner, _) = runTo { sec, target ->
            if (target > 140 && stoppedAt < 0) stoppedAt = sec
            if (stoppedAt >= 0) 0.0 else target + 2.0
        }
        assertEquals(RampEndReason.NO_STROKE, runner.info.endReason)
        val ended = runner.result!!.rampSec
        assertTrue(ended - stoppedAt in 8..9, "ended ${ended - stoppedAt} s after the stop")
        assertEquals(RampPhase.COOLDOWN, runner.phase)
    }

    @Test fun aSprintAtTheEndDoesNotInflateTheResult() {
        var below = 0
        val (runner, _) = runTo { _, target ->
            if (target <= 170) target + 2.0 else { below++; if (below in 13..15) 380.0 else target - 18.0 }
        }
        val r = runner.result!!
        assertTrue(r.ftpW!! <= Math_round(0.75 * r.ptargetW!!) + 1, "ftp ${r.ftpW} against Ptarget ${r.ptargetW}")
        assertTrue(r.mmpW!! <= r.ptargetW!! + 1e-9)
    }

    private fun Math_round(x: Double) = kotlin.math.round(x).toInt()

    @Test fun aShortDipThatRecoversNeverEndsTheRamp() {
        var dipped = false
        val (runner, _) = runTo { sec, target ->
            when {
                target in 100..110 && !dipped && runner0(sec) -> target - 20.0
                else -> if (target <= 190) target + 2.0 else target - 20.0
            }
        }
        // the ramp must reach the real exhaustion at 190 W, so the ramp lasted well past the dip
        assertTrue(runner.result!!.rampSec > 600)
        assertEquals(RampEndReason.BELOW_TARGET, runner.info.endReason)
        assertFalse(dipped)
    }

    private fun runner0(sec: Int) = sec % 60 in 20..27 // an 8 s dip inside each step of 100-110 W

    @Test fun aDipOfTwelveSecondsWarnsAndRecoveryClearsTheWarning() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        var sawWarning = false
        var cleared = false
        var n = 0
        // steps 70..: hold, then at 5 min into the ramp dip 20 W for 14 s, then recover
        while (runner.phase == RampPhase.RAMP && n++ < 500) {
            val target = runner.info.stepTargetW!!
            val sec = n
            val p = if (sec in 300..314) target - 20.0 else target + 2.0
            sim.packet(p)
            if (runner.info.warning) sawWarning = true
            if (sawWarning && sec > 314 && !runner.info.warning) cleared = true
            if (sec >= 340) break
        }
        assertTrue(sawWarning, "a 14 s dip shows the warning (after 10 s)")
        assertTrue(cleared, "5 s back at the step clears it")
        assertEquals(RampPhase.RAMP, runner.phase, "and the ramp goes on")
    }

    @Test fun aDipOfEightSecondsGivesNoWarning() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        var warned = false
        var n = 0
        while (n++ < 200) {
            val target = runner.info.stepTargetW!!
            sim.packet(if (n in 100..108) target - 20.0 else target + 2.0)
            if (runner.info.warning) warned = true
        }
        assertFalse(warned)
        assertEquals(RampPhase.RAMP, runner.phase)
    }

    @Test fun inBetweenPowerHoldsTheTimer() {
        // 7 W under: neither below T-10 nor back at T-5: the "below" timer never starts, nothing happens within a step
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        repeat(50) { sim.packet(runner.info.stepTargetW!! - 7.0) }
        assertFalse(runner.info.warning)
        assertEquals(RampPhase.RAMP, runner.phase)
    }

    @Test fun aLostConnectionSuspendsAndLaterResumesWithoutEndingTheRamp() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        repeat(100) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        runner.setLinkConnected(false)
        repeat(7) { sim.silence() }
        assertTrue(runner.info.suspended, "link lost and no packets for 7 s: judging is suspended")
        assertEquals(RampPhase.RAMP, runner.phase)
        runner.setLinkConnected(true)
        repeat(60) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        assertFalse(runner.info.suspended)
        assertEquals(RampPhase.RAMP, runner.phase, "a lost connection of 7 s is not exhaustion")
    }

    @Test fun theButtonEndsTheRampAtOnceAndStartsTheCooldown() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        repeat(500) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        runner.endRamp()
        assertEquals(RampPhase.COOLDOWN, runner.phase)
        assertEquals(RampEndReason.BUTTON, runner.info.endReason)
        val r = runner.result!!
        assertTrue(r.rampSec in 499..501)
        assertNotNull(r.ftpW)
        assertTrue(runner.drainCues().any { it is RampCue.CooldownStart })
    }

    @Test fun theButtonDoesNothingOutsideTheRamp() {
        val runner = newRunner()
        runner.endRamp()
        assertEquals(RampPhase.WARMUP, runner.phase)
    }

    @Test fun theCooldownCanBeEndedAfterFiveMinutesAndTheResultStays() {
        val (runner, sim) = runTo(rower = exhaustedAt(190))
        val ftp = runner.result!!.ftpW
        repeat(200) { sim.packet(90.0) }
        runner.endCooldown()
        assertEquals(RampPhase.COOLDOWN, runner.phase, "not before 5 minutes")
        assertFalse(runner.info.canEndCooldown)
        repeat(110) { sim.packet(90.0) }
        assertTrue(runner.info.canEndCooldown)
        runner.endCooldown()
        assertEquals(RampPhase.DONE, runner.phase)
        assertEquals(ftp, runner.result!!.ftpW)
    }

    @Test fun theCooldownEndsByItselfAfterTenMinutes() {
        val (runner, sim) = runTo(rower = exhaustedAt(190))
        sim.cooldown()
        assertEquals(RampPhase.DONE, runner.phase)
        assertTrue(runner.isFinished)
        assertFalse(runner.aborted)
    }

    @Test fun theRecordHasWarmupStepsAndCooldownAndTheCandidate() {
        val (runner, sim) = runTo(rower = exhaustedAt(190))
        sim.cooldown()
        val st = runner.tick(sim.sec * 1000L)
        val rec = runner.buildRecord(true, 1_000, st)
        assertEquals("ramp-test", rec.workoutId)
        assertEquals(runner.result!!.ftpW, rec.ftpCandidateW)
        val steps = rec.blocks.filter { it.name.startsWith("Stap") }
        assertTrue(steps.size >= 10)
        assertEquals("Stap 1 · 70 W", steps.first().name)
        assertEquals("70 W", steps.first().targetText)
        assertEquals(BlockKind.COOLDOWN, rec.blocks.last().kind)
        assertEquals(BlockKind.WARMUP, rec.blocks.first().kind)
        assertTrue(rec.samples.size > 1000)
        // a retest reads the scheme back from the stored blocks
        val scheme = RampProtocol.schemeFromBlocks(rec.blocks.map { StoredStep(it.index, it.name, it.durationSec, it.targetText.removeSuffix(" W").toIntOrNull()) })
        assertEquals(StepScheme(10, 60), scheme)
    }

    @Test fun theScreenStateShowsTheStepAsABlockWithABand() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        repeat(30) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        val st = runner.tick(sim.sec * 1000L)
        assertEquals("Stap 1 · 70 W", st.block.name)
        assertEquals(65, (st.block.target as nl.ergobuddy.core.workout.Target.Power).minW)
        assertEquals(85, (st.block.target as nl.ergobuddy.core.workout.Target.Power).maxW)
        assertEquals(TargetStatus.IN_RANGE, st.target!!.status)
        assertEquals(0L, st.totalDurationMs, "no fake total")
        assertEquals("Stap 2 · 80 W", st.nextBlock!!.name)
        assertEquals(runner.workout.blocks.size - 2, st.blockIndex, "the view workout ends with the current and the next step")
        assertNull(st.block.spmRange, "no stroke rate target")
    }

    @Test fun anEasierCueComesWhenFarAboveTheStepButNotTooOften() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        repeat(60) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        runner.drainCues()
        repeat(30) { sim.packet(runner.info.stepTargetW!! + 25.0) }
        val easier = runner.drainCues().count { it == RampCue.Easier }
        assertTrue(easier in 1..2, "easier cues: $easier")
    }

    @Test fun everyStepGetsACueAndShortStepsAreOnlySpokenEveryThirdStep() {
        val runner = newRunner(known = 260)
        val sim = SimRower(runner)
        sim.warmup(100.0)
        assertEquals(StepScheme(10, 30), runner.setup!!.scheme)
        sim.ramp(maxSec = 400) { _, target -> target + 2.0 }
        val steps = runner.drainCues().filterIsInstance<RampCue.StepStart>()
        assertTrue(steps.size >= 10)
        assertEquals((1..steps.size).toList(), steps.map { it.step })
        assertEquals(listOf(true, false, false, true, false, false), steps.take(6).map { it.spoken })
        val slow = newRunner()
        val sim2 = SimRower(slow)
        sim2.warmup(100.0)
        sim2.ramp(maxSec = 400) { _, t -> t + 2.0 }
        assertTrue(slow.drainCues().filterIsInstance<RampCue.StepStart>().all { it.spoken })
    }

    @Test fun withShortStepsTheWindowsStillEndTheTest() {
        // 30 s steps: 10 s skipped, 20 s judged; a rower who cannot follow any more is still stopped within about two steps
        val (runner, _) = runTo(known = 250, rower = exhaustedAt(210))
        assertEquals(StepScheme(10, 30), runner.setup!!.scheme)
        assertEquals(RampPhase.COOLDOWN, runner.phase)
        assertTrue(runner.info.endReason == RampEndReason.BELOW_TARGET || runner.info.endReason == RampEndReason.SLOW_FADE)
        val r = runner.result!!
        assertTrue(r.rampSec >= 360)
        assertTrue(r.ftpW!! in 150..175, "ftp ${r.ftpW}")
    }

    @Test fun aRampThatEndsTooEarlyGivesNoResult() {
        val runner = newRunner()
        val sim = SimRower(runner)
        sim.warmup(100.0)
        repeat(120) { sim.packet(runner.info.stepTargetW!! + 2.0) }
        runner.endRamp()
        assertEquals(RampResultStatus.NO_RESULT, runner.result!!.status)
        assertEquals(RampReason.TOO_SHORT, runner.result!!.reasons.single())
        assertNull(runner.buildRecord(true, 0, runner.tick(sim.sec * 1000L)).ftpCandidateW)
    }

    @Test fun withoutPowerInTheWarmupTheStartIsHalfTheEstimatedFtp() {
        val runner = newRunner(estimated = 150)
        val sim = SimRower(runner)
        var guard = 0
        while (runner.phase == RampPhase.WARMUP && guard++ < 900) sim.packet(null)
        assertEquals(70, runner.setup!!.startW)
        assertNull(runner.setup!!.peasyW)
    }

    @Test fun theWarmupHasNoWattTargetsAndTenMinutes() {
        val blocks = RampProtocol.warmupBlocks
        assertTrue(blocks.all { it.target == null })
        assertEquals(RampTestConfig.WARMUP_SEC, blocks.sumOf { it.durationSec })
        assertEquals(2, blocks.count { it.name.startsWith("Versnelling") })
        assertNull(RampProtocol.cooldownBlock.target)
        assertEquals(RampTestConfig.COOLDOWN_SEC, RampProtocol.cooldownBlock.durationSec)
    }
}
