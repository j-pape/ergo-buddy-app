package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.DistanceMeter
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.BlockResult
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.LiveValues
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.StrokeFreshness
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.TargetState
import nl.ergobuddy.core.workout.TargetStatus
import nl.ergobuddy.core.workout.TimedSeries
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutRunner
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.WorkoutState

enum class RampPhase { WARMUP, RAMP, COOLDOWN, DONE }

/** Something the voice may say or the screen may flash; drained with [RampTestRunner.drainCues]. */
sealed interface RampCue {
    /** A new step started. [spoken] is false when the step is skipped by the voice (short steps are announced only every few steps). */
    data class StepStart(val step: Int, val watts: Int, val spoken: Boolean) : RampCue
    data object Warning : RampCue
    data object Easier : RampCue
    data class RampEnded(val reason: RampEndReason) : RampCue
    data object CooldownStart : RampCue
}

/** What the workout screen shows besides the engine state during the ramp test. */
data class RampInfo(
    val phase: RampPhase,
    /** 1-based number of the current step; 0 outside the ramp. */
    val step: Int,
    val stepTargetW: Int?,
    val nextTargetW: Int?,
    val scheme: StepScheme?,
    val warmupRemainingMs: Long,
    val cooldownRemainingMs: Long,
    val canEndCooldown: Boolean,
    val warning: Boolean,
    val easier: Boolean,
    val suspended: Boolean,
    val endReason: RampEndReason?,
    val result: RampResult?,
)

/**
 * The ramp test as a [WorkoutRunner]: warm-up (a fixed workout without targets, run by the normal engine), the open-ended ramp (steps, end detection) and
 * the cool-down (again a fixed workout). Its [WorkoutState]s look like those of any workout, so the workout screen needs only small additions; the ramp
 * steps become blocks of a workout that grows as the test goes on ([workout]). The auto-pause is off during the ramp (the stroke rule replaces it).
 */
class RampTestRunner(
    private val knownFtpW: Int?,
    private val estimatedFtpW: Int,
    private val previousScheme: StepScheme? = null,
    private val zones: HeartRateZones = HeartRateZones(),
) : WorkoutRunner {
    var phase = RampPhase.WARMUP
        private set

    private val warm = WorkoutEngine(RampProtocol.warmup, EngineConfig(zones = zones))
    private var cool: WorkoutEngine? = null
    private var warmState: WorkoutState? = null
    private var coolState: WorkoutState? = null
    private var warmDoneMs = 0L

    private val peasySeries = TimedSeries()
    var setup: RampSetup? = null
        private set
    private var detector: RampDetector? = null
    private var rampStartMs = 0L
    private var rampEnd: RampEnd? = null
    private var clockMs = 0L
    var result: RampResult? = null
        private set

    private class Acc {
        var powerSum = 0.0; var powerN = 0; var hrSum = 0.0; var hrN = 0
        var measuredMs = 0L; var inRangeMs = 0L; var elapsedMs = 0L
        fun add(ws: WorkoutSample) { ws.powerW?.let { powerSum += it; powerN++ }; ws.heartRate?.let { hrSum += it; hrN++ } }
        val avgPower get() = if (powerN > 0) roundHalfUpInt(powerSum / powerN) else null
        val avgHr get() = if (hrN > 0) roundHalfUpInt(hrSum / hrN) else null
    }
    private val warmAcc = List(RampProtocol.warmupBlocks.size) { Acc() }
    private val stepAcc = ArrayList<Acc>()
    private val coolAcc = Acc()

    private val fresh = StrokeFreshness()
    private var rawPowerW: Double? = null
    private val livePower = TimedSeries()
    private val liveSpm = TimedSeries()
    private val liveHr = TimedSeries()
    private val meter = DistanceMeter()
    private var distanceM = 0.0
    private var meteredToMs: Long? = null

    private val points = ArrayList<SamplePoint>()
    private var lastPointSec = -1
    private var powerAll = Acc()
    private var spmSum = 0.0; private var spmN = 0

    private val cues = ArrayList<RampCue>()
    private var lastStepCued = -1
    private var lastEasierCueMs = -1_000_000_000_000L
    private var warningCued = false
    private var lastSampleAtMs = 0L

    // ---- WorkoutRunner

    override val workout: Workout get() = viewWorkout()

    override fun start(nowMs: Long): WorkoutState {
        clockMs = nowMs
        warmState = warm.start(nowMs)
        return state()
    }

    /**
     * The state of the ergometer link as plain data: connected or not. Needed to tell a rower who stopped (silent but connected) from a lost connection.
     * Defaults to connected.
     */
    fun setLinkConnected(connected: Boolean) {
        linkConnected = connected
        detector?.linkConnected = connected
    }

    private var linkConnected = true
    private var lastSampleTimeMs = Long.MIN_VALUE

    override fun onSample(rawSample: WorkoutSample): WorkoutState {
        // samples come on one monotonic clock (receipt time), also across a reconnect; a sample that is older than the last one is dropped, not processed
        if (rawSample.timeMs < lastSampleTimeMs) return state()
        val sample = fresh.clean(rawSample) // display and averages never see the values the machine repeats after the last stroke
        rawPowerW = rawSample.powerW // the end detector judges the raw stream (it has its own no-stroke rule)
        lastSampleTimeMs = sample.timeMs
        clockMs = maxOf(clockMs, sample.timeMs)
        lastSampleAtMs = sample.timeMs
        when (phase) {
            RampPhase.WARMUP -> {
                trackLive(sample)
                val st = warm.onSample(sample)
                warmState = st
                warmAcc.getOrNull(st.blockIndex)?.add(sample)
                if (st.status == RunStatus.RUNNING) sample.powerW?.let { peasySeries.add(st.totalElapsedMs, it) }
                if (st.status == RunStatus.FINISHED) beginRamp(sample.timeMs, sample) else powerAll.add(sample)
            }
            RampPhase.RAMP -> rampSample(sample, tracked = false)
            RampPhase.COOLDOWN -> {
                trackLive(sample)
                val st = cool!!.onSample(sample)
                coolState = st
                coolAcc.add(sample)
                coolAcc.elapsedMs = st.totalElapsedMs
                if (st.status == RunStatus.FINISHED) phase = RampPhase.DONE
                powerAll.add(sample)
            }
            RampPhase.DONE -> {}
        }
        return state().also { recordPoint(it) }
    }

    override fun tick(nowMs: Long): WorkoutState {
        clockMs = maxOf(clockMs, nowMs)
        when (phase) {
            RampPhase.WARMUP -> {
                val st = warm.tick(nowMs)
                warmState = st
                if (st.status == RunStatus.FINISHED) beginRamp(nowMs, null)
            }
            RampPhase.RAMP -> afterRamp(nowMs, detector!!.tick(nowMs))
            RampPhase.COOLDOWN -> {
                val st = cool!!.tick(nowMs)
                coolState = st
                coolAcc.elapsedMs = st.totalElapsedMs
                if (st.status == RunStatus.FINISHED) phase = RampPhase.DONE
            }
            RampPhase.DONE -> {}
        }
        return state()
    }

    // ---- ramp

    private fun beginRamp(t: Long, first: WorkoutSample?) {
        warmDoneMs = warmState?.totalElapsedMs ?: RampTestConfig.WARMUP_SEC * 1000L
        val s = RampSetup.compute(RampSetup.peasyOf(peasySeries), knownFtpW, estimatedFtpW, previousScheme)
        setup = s
        detector = RampDetector(s, t).also { it.linkConnected = linkConnected }
        rampStartMs = t
        phase = RampPhase.RAMP
        enterStep(0)
        if (first != null) rampSample(first, tracked = true)
    }

    private fun enterStep(step: Int) {
        val s = setup!!
        while (stepAcc.size <= step) stepAcc.add(Acc())
        lastStepCued = step
        val spoken = s.scheme.stepSec >= RampTestConfig.SPEAK_ALL_STEPS_FROM_SEC || step % RampTestConfig.SPEAK_EVERY_N_FAST_STEPS == 0
        cues.add(RampCue.StepStart(step + 1, s.targetW(step), spoken))
    }

    private fun rampSample(ws: WorkoutSample, tracked: Boolean) {
        val d = detector!!
        val t = ws.timeMs
        val k = d.stepAt(t)
        while (stepAcc.size <= k) stepAcc.add(Acc())
        val acc = stepAcc[k]
        acc.add(ws)
        if (!tracked) { powerAll.add(ws); trackLive(ws) }
        val end = d.onSample(t, rawPowerW, ws.strokeCount)
        // time on target of the step: the 4 s mean inside the band
        val dt = if (lastRampSampleMs > 0) (t - lastRampSampleMs).coerceIn(0, RampTestConfig.MAX_ASSESS_DT_MS) else 0L
        lastRampSampleMs = t
        acc.measuredMs += dt
        val mean = livePower.meanOver(t - SMOOTHING_MS, t + 1, RampTestConfig.MAX_HOLD_MS).mean
        val target = d.targetAt(t)
        if (mean != null && mean >= target - RampTestConfig.BAND_BELOW_W && mean <= target + RampTestConfig.EASIER_CUE_ABOVE_W) acc.inRangeMs += dt
        afterRamp(t, end)
    }

    private var lastRampSampleMs = 0L

    private fun afterRamp(t: Long, end: RampEnd?) {
        val d = detector!!
        val upTo = end?.endMs ?: t
        val current = d.stepAt(upTo)
        if (end == null && current > lastStepCued) enterStep(current)
        if (end == null) {
            if (d.warning && !warningCued) { warningCued = true; cues.add(RampCue.Warning) }
            if (!d.warning) warningCued = false
            val recent = d.recentPower(t, RampTestConfig.EASIER_MEAN_WINDOW_MS)
            if (recent != null && recent > d.targetAt(t) + RampTestConfig.EASIER_CUE_ABOVE_W && t - lastEasierCueMs >= RampTestConfig.EASIER_CUE_MIN_GAP_MS) {
                lastEasierCueMs = t
                cues.add(RampCue.Easier)
            }
        } else endRamp(end)
    }

    /** "Ik kan niet meer": ends the ramp now and goes to the cool-down. */
    fun endRamp(): WorkoutState {
        val d = detector
        if (phase == RampPhase.RAMP && d != null) endRamp(d.endByUser(clockMs))
        return state()
    }

    private fun endRamp(end: RampEnd) {
        val s = setup!!
        if (end.reason == RampEndReason.LINK_LOST) {
            // the connection was lost: with a ramp of at least the minimum up to the last packet there is a result (less reliable, the FTP may be higher), else none
            val r = RampResultCalc.compute(s, rampStartMs, end.endMs, detector!!.power, knownFtpW)
            if (r.status == RampResultStatus.NO_RESULT) {
                result = RampResult(RampResultStatus.NO_RESULT, listOf(RampReason.NO_DATA), r.rampSec, null, null, null, null, false)
                rampEnd = RampEnd(RampEndReason.NO_DATA, end.endMs)
            } else {
                result = r.copy(status = RampResultStatus.LESS_RELIABLE, reasons = r.reasons + RampReason.LINK_LOST)
                rampEnd = end
            }
            cues.add(RampCue.RampEnded(rampEnd!!.reason))
            phase = RampPhase.DONE // no cool-down without a connection
            return
        }
        rampEnd = end
        result = RampResultCalc.compute(s, rampStartMs, end.endMs, detector!!.power, knownFtpW)
        cues.add(RampCue.RampEnded(end.reason))
        cues.add(RampCue.CooldownStart)
        cool = WorkoutEngine(RampProtocol.cooldown, EngineConfig(zones = zones)).also { coolState = it.start(end.endMs) }
        phase = RampPhase.COOLDOWN
    }

    /** The cool-down may be ended after 5 minutes; the result still counts. */
    fun endCooldown(): WorkoutState {
        if (phase == RampPhase.COOLDOWN && (coolState?.totalElapsedMs ?: 0) >= RampTestConfig.COOLDOWN_ENDABLE_AFTER_SEC * 1000L) phase = RampPhase.DONE
        return state()
    }

    fun drainCues(): List<RampCue> = cues.toList().also { cues.clear() }

    /** The test is over (cool-down done or ended, or aborted). */
    val isFinished: Boolean get() = phase == RampPhase.DONE

    /** True when the test was aborted because the connection was lost before there was enough ramp for a result. */
    val aborted: Boolean get() = rampEnd?.reason == RampEndReason.NO_DATA

    // ---- state for the screen

    val info: RampInfo
        get() {
            val d = detector
            val s = setup
            val step = if (phase == RampPhase.RAMP && d != null) d.stepAt(clockMs) else -1
            val coolMs = coolState?.totalElapsedMs ?: 0
            val easier = phase == RampPhase.RAMP && d != null && (d.recentPower(clockMs, RampTestConfig.EASIER_MEAN_WINDOW_MS)?.let { it > d.targetAt(clockMs) + RampTestConfig.EASIER_CUE_ABOVE_W } ?: false)
            return RampInfo(
                phase = phase,
                step = if (step >= 0) step + 1 else 0,
                stepTargetW = if (step >= 0 && s != null) s.targetW(step) else null,
                nextTargetW = if (step >= 0 && s != null) s.targetW(step + 1) else null,
                scheme = s?.scheme,
                warmupRemainingMs = if (phase == RampPhase.WARMUP) (RampTestConfig.WARMUP_SEC * 1000L - (warmState?.totalElapsedMs ?: 0)).coerceAtLeast(0) else 0,
                cooldownRemainingMs = if (phase == RampPhase.COOLDOWN) (RampTestConfig.COOLDOWN_SEC * 1000L - coolMs).coerceAtLeast(0) else 0,
                canEndCooldown = phase == RampPhase.COOLDOWN && coolMs >= RampTestConfig.COOLDOWN_ENDABLE_AFTER_SEC * 1000L,
                warning = phase == RampPhase.RAMP && (d?.warning ?: false),
                easier = easier,
                suspended = phase == RampPhase.RAMP && (d?.suspended ?: false),
                endReason = rampEnd?.reason,
                result = result,
            )
        }

    private fun stepBlock(step: Int): Block {
        val s = setup!!
        val t = s.targetW(step)
        return Block(RampProtocol.stepName(step + 1, t), BlockKind.INTERVAL, BlockDuration.Time(s.scheme.stepSec), Target.Power((t - RampTestConfig.BAND_BELOW_W).coerceAtLeast(0), t + RampTestConfig.EASIER_CUE_ABOVE_W))
    }

    private fun stepsStarted(): Int = if (setup == null) 0 else stepAcc.size.coerceAtLeast(1)

    private fun viewWorkout(): Workout {
        val blocks = ArrayList<Block>(RampProtocol.warmupBlocks)
        if (setup != null) {
            for (k in 0 until stepsStarted()) blocks.add(stepBlock(k))
            if (phase == RampPhase.RAMP) blocks.add(stepBlock(stepsStarted()))
            if (phase == RampPhase.COOLDOWN || phase == RampPhase.DONE && cool != null) blocks.add(RampProtocol.cooldownBlock)
        }
        return Workout(RampProtocol.NAME, blocks)
    }

    private fun trackLive(ws: WorkoutSample) {
        val t = ws.timeMs
        ws.powerW?.let { livePower.add(t, it) }
        ws.spm?.let { liveSpm.add(t, it); spmSum += it; spmN++ }
        ws.heartRate?.let { liveHr.add(t, it) }
        // distance from watts (the machine's distance is not used): the previous value up to now, then hold the new one
        meteredToMs?.let { distanceM += meter.metres(it, t, fresh.freshUntilMs) }
        meteredToMs = t
        ws.powerW?.let { meter.hold(t, it) }
    }

    private fun live(t: Long): LiveValues {
        fun m(s: TimedSeries) = s.meanOver(t - SMOOTHING_MS, t + 1, RampTestConfig.MAX_HOLD_MS).mean
        val power = if (fresh.isStale(t)) null else m(livePower)
        return LiveValues(power, Pace.splitFromWatts(power), if (fresh.isStale(t)) null else m(liveSpm), m(liveHr), if (meter.hasData) distanceM else null)
    }

    private fun state(): WorkoutState {
        val view = viewWorkout()
        return when (phase) {
            RampPhase.WARMUP -> warmState!!.let { it.copy(blockResults = warmResults(it)) }
            RampPhase.RAMP -> rampState(view)
            RampPhase.COOLDOWN, RampPhase.DONE -> {
                val c = coolState
                if (c == null) rampState(view) else {
                    val rampMs = ((rampEnd?.endMs ?: rampStartMs) - rampStartMs).coerceAtLeast(0)
                    c.copy(
                        blockIndex = view.blocks.size - 1,
                        nextBlock = null,
                        totalElapsedMs = warmDoneMs + rampMs + c.totalElapsedMs,
                        blockResults = results(view),
                    )
                }
            }
        }
    }

    private fun warmResults(st: WorkoutState) = st.blockResults

    private fun results(view: Workout): List<BlockResult> = view.blocks.indices.map { i ->
        val warmN = RampProtocol.warmupBlocks.size
        when {
            i < warmN -> BlockResult(i, 0, 0)
            i - warmN < stepAcc.size -> stepAcc[i - warmN].let { BlockResult(i, it.measuredMs, it.inRangeMs) }
            else -> BlockResult(i, 0, 0)
        }
    }

    private fun rampState(view: Workout): WorkoutState {
        val d = detector ?: return warmState!!
        val t = if (phase == RampPhase.RAMP) clockMs else (rampEnd?.endMs ?: clockMs)
        val step = d.stepAt(t)
        val block = stepBlock(step)
        val next = stepBlock(step + 1)
        val stepMs = setup!!.scheme.stepMs
        val elapsed = d.stepElapsedMs(t)
        val lv = live(t)
        val target = d.targetAt(t)
        val lo = (target - RampTestConfig.BAND_BELOW_W).coerceAtLeast(0).toDouble()
        val hi = (target + RampTestConfig.EASIER_CUE_ABOVE_W).toDouble()
        val v = lv.powerW
        val status = when {
            v == null -> TargetStatus.NO_DATA
            v < lo -> TargetStatus.TOO_LOW
            v > hi -> TargetStatus.TOO_HIGH
            else -> TargetStatus.IN_RANGE
        }
        val dev = when { v == null -> 0.0; v < lo -> v - lo; v > hi -> v - hi; else -> 0.0 }
        return WorkoutState(
            status = RunStatus.RUNNING,
            blockIndex = RampProtocol.warmupBlocks.size + step,
            block = block,
            nextBlock = next,
            blockElapsedMs = elapsed,
            blockRemainingMs = stepMs - elapsed,
            totalElapsedMs = warmDoneMs + (t - rampStartMs),
            totalRemainingMs = 0,
            totalDurationMs = 0,
            live = lv,
            target = TargetState(TargetMetric.POWER, v, lo, hi, status, dev, dev),
            spm = null,
            hrZone = lv.heartRate?.let { zones.zoneOf(it) },
            blockResults = results(view),
        )
    }

    private fun recordPoint(st: WorkoutState) {
        val sec = (st.totalElapsedMs / 1000).toInt()
        if (sec <= lastPointSec || (phase == RampPhase.WARMUP && st.status != RunStatus.RUNNING)) return
        lastPointSec = sec
        val lv = st.live
        points += SamplePoint(sec, lv.powerW?.let(::roundHalfUpInt), lv.heartRate?.let(::roundHalfUpInt), lv.spm?.let(::roundHalfUpInt), lv.splitSec?.let(::roundHalfUpInt))
    }

    // ---- what is stored

    override fun buildRecord(completed: Boolean, startedAtMs: Long, state: WorkoutState): SessionRecord {
        val blocks = ArrayList<BlockRecord>()
        val warmN = RampProtocol.warmupBlocks.size
        RampProtocol.warmupBlocks.forEachIndexed { i, b ->
            val rowed = if (phase != RampPhase.WARMUP) b.durationSec else minOf(b.durationSec, (warmState?.let { if (it.blockIndex == i) it.blockElapsedMs / 1000 else if (it.blockIndex > i) b.durationSec.toLong() else 0L } ?: 0L).toInt())
            if (rowed > 0) blocks += BlockRecord(i, b.name, b.kind, "", rowed, null, warmAcc[i].avgPower, warmAcc[i].avgHr)
        }
        val s = setup
        if (s != null) for (k in 0 until stepAcc.size) {
            val acc = stepAcc[k]
            val full = s.scheme.stepSec
            val rowed = if (k == stepAcc.size - 1 && rampEnd != null) (((rampEnd!!.endMs - rampStartMs) - k * s.scheme.stepMs) / 1000).toInt().coerceIn(0, full) else full
            if (rowed > 0 || k == 0) blocks += BlockRecord(
                warmN + k, RampProtocol.stepName(k + 1, s.targetW(k)), BlockKind.INTERVAL, "${s.targetW(k)} W", rowed,
                if (acc.measuredMs > 0) roundHalfUpInt(acc.inRangeMs * 100.0 / acc.measuredMs) else null, acc.avgPower, acc.avgHr,
            )
        }
        if (cool != null && (coolState?.totalElapsedMs ?: 0) > 0) {
            blocks += BlockRecord(warmN + stepAcc.size, RampProtocol.cooldownBlock.name, BlockKind.COOLDOWN, "", ((coolState?.totalElapsedMs ?: 0) / 1000).toInt(), null, coolAcc.avgPower, coolAcc.avgHr)
        }
        val r = result
        val inTarget = run {
            val measured = stepAcc.sumOf { it.measuredMs }
            if (measured > 0) roundHalfUpInt(stepAcc.sumOf { it.inRangeMs } * 100.0 / measured) else null
        }
        return SessionRecord(
            workoutId = RampProtocol.WORKOUT_ID,
            workoutName = RampProtocol.NAME,
            startedAtMs = startedAtMs,
            durationSec = (state.totalElapsedMs / 1000).toInt(),
            distanceM = if (meter.hasData) roundHalfUpInt(distanceM) else null,
            avgPowerW = powerAll.avgPower,
            avgHeartRate = powerAll.avgHr,
            avgSplitSec = powerAll.avgPower?.let { Pace.splitSec(it.toDouble()) },
            avgSpm = if (spmN > 0) roundHalfUpInt(spmSum / spmN) else null,
            timeInTargetPct = inTarget,
            ftpUsedW = knownFtpW ?: estimatedFtpW,
            ftpEstimated = knownFtpW == null,
            completed = completed,
            ftpCandidateW = r?.ftpW?.takeIf { r.status != RampResultStatus.NO_RESULT },
            blocks = blocks,
            samples = points.toList(),
        )
    }

    private companion object {
        /** Smoothing of the live values on the screen. */
        const val SMOOTHING_MS = 4_000L
    }
}
