package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.workout.TimedSeries

enum class RampEndReason {
    /** "Ik kan niet meer". */
    BUTTON,
    /** Power stayed too far below the step. */
    BELOW_TARGET,
    /** Data kept arriving but there was no stroke. */
    NO_STROKE,
    /** Two steps in a row with a mean below the target. */
    SLOW_FADE,
    /** The link was lost for too long: the ramp stops at the last packet; with a result when it lasted long enough (never described as exhaustion). */
    LINK_LOST,
    /** The link was lost and the ramp was too short for a result: aborted without result. */
    NO_DATA,
}

/** The ramp is over at [endMs] (the time of the rule that fired, on the clock of the samples). */
data class RampEnd(val reason: RampEndReason, val endMs: Long)

/**
 * The ramp itself and the end-of-test rules. Feed it every sample ([onSample]) and the clock between samples ([tick]); it never looks at a clock.
 * Step k (0-based) starts at `startMs + k * stepMs` and has target `setup.targetW(k)`. Power for the rules is the time-weighted mean of the last
 * [RampTestConfig.MEAN_WINDOW_MS]; the first [RampTestConfig.SKIP_STEP_START_MS] of every step are not judged.
 */
class RampDetector(val setup: RampSetup, val startMs: Long) {
    private val stepMs = setup.scheme.stepMs

    /** Power of the whole ramp, for the result. */
    val power = TimedSeries()

    var ended: RampEnd? = null
        private set

    /** The "you are fading" warning is active (below T - 10 W for 10 s, not yet reset). */
    var warning = false
        private set

    /** Packets stopped for a while: nothing is judged until they come back. */
    var suspended = false
        private set

    /**
     * Whether the Bluetooth link is still connected (plain data from the ergometer source). Silence with a connected link means the rower stopped (some machines
     * stop sending then); silence with a lost link is a lost connection, never exhaustion.
     */
    var linkConnected = true

    private var lastPacketMs = startMs
    private var lastStrokeMs = startMs
    private var prevStrokeCount: Int? = null
    private var belowMs = 0L
    private var aboveMs = 0L
    private var lastAssessMs = -1L
    private var evaluatedSteps = 0
    private var missedInRow = 0

    fun stepAt(timeMs: Long): Int = if (timeMs < startMs) 0 else ((timeMs - startMs) / stepMs).toInt()

    fun targetAt(timeMs: Long): Int = setup.targetW(stepAt(timeMs))

    fun stepElapsedMs(timeMs: Long): Long = if (timeMs < startMs) 0 else (timeMs - startMs) % stepMs

    /** Mean power over the last [windowMs] ending at [timeMs]. */
    fun recentPower(timeMs: Long, windowMs: Long): Double? = power.meanOver(timeMs - windowMs, timeMs, RampTestConfig.MAX_HOLD_MS).mean

    /** "Ik kan niet meer": the ramp ends right now. */
    fun endByUser(timeMs: Long): RampEnd = finish(RampEnd(RampEndReason.BUTTON, timeMs))

    fun onSample(timeMs: Long, powerW: Double?, strokeCount: Int?): RampEnd? {
        if (ended != null) return ended
        lastPacketMs = timeMs
        suspended = false
        powerW?.let { power.add(timeMs, it) }
        // a stroke is a change of the stroke counter, or (without a counter) power above zero
        val stroke = if (strokeCount != null) {
            val prev = prevStrokeCount
            prevStrokeCount = strokeCount
            prev != null && strokeCount != prev
        } else (powerW ?: 0.0) > 0.0
        if (stroke) lastStrokeMs = timeMs
        return evaluate(timeMs, hadPacket = true)
    }

    fun tick(timeMs: Long): RampEnd? {
        if (ended != null) return ended
        return evaluate(timeMs, hadPacket = false)
    }

    private fun finish(end: RampEnd): RampEnd { ended = end; return end }

    private fun evaluate(t: Long, hadPacket: Boolean): RampEnd? {
        val silent = t - lastPacketMs
        if (silent >= RampTestConfig.NO_PACKETS_SUSPEND_MS) {
            lastAssessMs = -1
            if (linkConnected) {
                // connected but silent: the machine sends nothing while the rower rests; end like "no stroke", at the last packet (silence adds nothing)
                suspended = false
                if (silent >= RampTestConfig.SILENT_CONNECTED_END_MS) return finish(RampEnd(RampEndReason.NO_STROKE, lastPacketMs))
            } else {
                suspended = true
                if (silent >= RampTestConfig.NO_PACKETS_ABORT_MS) return finish(RampEnd(RampEndReason.LINK_LOST, lastPacketMs))
            }
            return null
        }
        suspended = false

        // steps that are complete now: slow fade rule
        while (evaluatedSteps < stepAt(t)) {
            val k = evaluatedSteps
            evaluatedSteps++
            if (missedStep(k)) missedInRow++ else if (stepHadEnoughData(k)) missedInRow = 0
            if (missedInRow >= RampTestConfig.SLOW_FADE_MISSED_IN_A_ROW) return finish(RampEnd(RampEndReason.SLOW_FADE, startMs + evaluatedSteps * stepMs))
        }

        if (t - lastStrokeMs >= RampTestConfig.NO_STROKE_END_MS && silent < RampTestConfig.NO_PACKETS_SUSPEND_MS) return finish(RampEnd(RampEndReason.NO_STROKE, t))

        if (stepElapsedMs(t) < RampTestConfig.SKIP_STEP_START_MS) { lastAssessMs = -1; return null }
        val m = power.meanOver(t - RampTestConfig.MEAN_WINDOW_MS, t, RampTestConfig.MAX_HOLD_MS)
        val mean = m.mean
        if (mean == null || m.coveredMs < RampTestConfig.MIN_MEAN_COVERAGE_MS) { lastAssessMs = -1; return null }
        val dt = if (lastAssessMs < 0) 0L else (t - lastAssessMs).coerceIn(0, RampTestConfig.MAX_ASSESS_DT_MS)
        lastAssessMs = t
        val target = targetAt(t)
        when {
            mean < target - RampTestConfig.BELOW_W -> { belowMs += dt; aboveMs = 0 }
            mean >= target - RampTestConfig.RESET_AT_W -> {
                aboveMs += dt
                if (aboveMs >= RampTestConfig.RESET_AFTER_MS) { belowMs = 0; warning = false }
            }
            else -> aboveMs = 0 // in between: the timer holds
        }
        if (belowMs >= RampTestConfig.WARN_AFTER_MS) warning = true
        if (belowMs >= RampTestConfig.END_AFTER_MS) return finish(RampEnd(RampEndReason.BELOW_TARGET, t))
        return null
    }

    private fun judgedWindow(k: Int): Pair<Long, Long> = (startMs + k * stepMs + RampTestConfig.SKIP_STEP_START_MS) to (startMs + (k + 1) * stepMs)

    private fun stepHadEnoughData(k: Int): Boolean {
        val (from, to) = judgedWindow(k)
        return power.meanOver(from, to, RampTestConfig.MAX_HOLD_MS).coveredMs >= (to - from) * RampTestConfig.SLOW_FADE_MIN_COVERAGE
    }

    private fun missedStep(k: Int): Boolean {
        if (!stepHadEnoughData(k)) return false
        val (from, to) = judgedWindow(k)
        val mean = power.meanOver(from, to, RampTestConfig.MAX_HOLD_MS).mean ?: return false
        val margin = if (setup.scheme.stepW <= RampTestConfig.SMALL_STEP_W) RampTestConfig.SLOW_FADE_SMALL_W else RampTestConfig.SLOW_FADE_BELOW_W
        return mean < setup.targetW(k) - margin
    }
}
