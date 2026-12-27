package nl.ergobuddy.core.race

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Where in its stroke the rower is, from 0 (the catch) to 1 (the next catch), for the little rower in the lane. Pure: the owner gives it the samples
 * ([onSample]) and asks for the phase at any time of the same clock ([phase]). When the rower sits still the phase is that of the pose of the logo
 * ([RowerMotion.restPhase]), so a still rower is drawn as one.
 *
 * - With a stroke counter the phase restarts at 0 at every stroke that is counted, and runs on at the pace of the last strokes (the mean of the last intervals,
 *   the stroke rate of the machine is the starting value). When the next stroke is late it goes on through one more stroke and then sits still.
 * - Without a counter (a machine that does not give one) it runs on the stroke rate of the machine, and sits still without one.
 */
class StrokeClock {
    private var lastCount: Int? = null
    private var catchAtMs: Long? = null
    private var intervalMs: Double? = null

    // without a counter: the stroke rate and the moment it began to run
    private var spm: Double? = null
    private var runFromMs: Long? = null
    private var lastSampleMs: Long = 0
    private var sawCounter = false
    private var firstSampleMs: Long? = null

    /** A sample of the machine: [strokeCount] is the cumulative counter if there is one, [spmNow] the stroke rate if there is one. */
    fun onSample(timeMs: Long, strokeCount: Int?, spmNow: Double?) {
        lastSampleMs = timeMs
        if (firstSampleMs == null) firstSampleMs = timeMs
        spm = spmNow?.takeIf { it > 0.0 }
        if (strokeCount != null) {
            sawCounter = true
            val last = lastCount
            lastCount = strokeCount
            if (last != null && strokeCount > last) {
                val previous = catchAtMs
                if (previous != null && timeMs > previous) {
                    val gap = (timeMs - previous).toDouble() / (strokeCount - last)
                    if (gap in MIN_INTERVAL_MS..MAX_INTERVAL_MS) intervalMs = intervalMs?.let { it * 0.6 + gap * 0.4 } ?: gap
                }
                catchAtMs = timeMs
            }
        } else if (spm != null) {
            if (runFromMs == null) runFromMs = timeMs
        } else runFromMs = null
    }

    /** How long a stroke takes now: the measured interval, else from the stroke rate, else null. */
    private fun periodMs(): Double? {
        val own = intervalMs
        val fromRate = spm?.let { 60_000.0 / it }
        // a counted stroke without an interval or a rate yet (the first stroke of a WaterRower): the figure starts at a calm rate at once
        val calm = if (catchAtMs != null) 60_000.0 / FollowedRhythm.CALM_SPM else null
        return (own ?: fromRate ?: calm)?.let { min(MAX_INTERVAL_MS, max(MIN_INTERVAL_MS, it)) }
    }

    /** The stroke rate of the figure now, strokes a minute: that of the last strokes, or of the machine, or a calm one. */
    fun rate(): Float = periodMs()?.let { (60_000.0 / it).toFloat() } ?: FollowedRhythm.CALM_SPM.toFloat()

    private fun rest(): Float = RowerMotion.restPhase(rate().toDouble()).toFloat()

    /** The phase at [nowMs] (a time of the same clock as the samples); the pose of the logo's rest when the rower sits still. */
    fun phase(nowMs: Long): Float {
        val period = periodMs() ?: return rest()
        if (sawCounter) {
            val at = catchAtMs
            if (at == null) return if (spm != null) running(nowMs, period, firstSampleMs ?: lastSampleMs) else rest()
            val cycles = (nowMs - at).toDouble() / period
            // the strokes stopped: it finishes the stroke it is in and one more, and then sits still
            if (cycles >= 1.0 + RowerMotion.restPhase(rate().toDouble())) return rest()
            return (cycles - floor(cycles)).toFloat()
        }
        val from = runFromMs ?: return rest()
        if (spm == null || nowMs - lastSampleMs > MAX_INTERVAL_MS) return rest()
        return running(nowMs, period, from)
    }

    private fun running(nowMs: Long, period: Double, from: Long): Float {
        val cycles = (nowMs - from).toDouble() / period
        return (cycles - floor(cycles)).toFloat()
    }

    companion object {
        const val MIN_INTERVAL_MS = 1_200.0
        const val MAX_INTERVAL_MS = 6_000.0
    }
}

/**
 * The rhythm of a rower of whom only the places along the course are known (the others in a group; the ghost): [update] gets the metres at the time of a
 * frame. It rows when it moves along, at a calm [CALM_SPM] (nothing about the others' real rate is sent), and when it stands still it finishes its stroke and
 * sits still, in the pose of the logo. The clock is the one of the commercial ([RowerMotion.Clock]).
 */
class FollowedRhythm {
    private var lastMetres: Double? = null
    private var lastMs: Long = 0
    private var speed = 0.0
    private var moving = false
    private val clock = RowerMotion.Clock(CALM_SPM)

    fun update(nowMs: Long, metres: Double) {
        val before = lastMetres
        if (before != null && nowMs > lastMs) {
            val dt = (nowMs - lastMs) / 1000.0
            val v = (metres - before) / dt
            // smoothed, so that a message that comes in a burst does not make it stutter
            val k = min(1.0, dt / 1.5)
            speed = speed * (1 - k) + v * k
            moving = if (moving) speed > MOVING_MPS * 0.5 else speed > MOVING_MPS
            clock.advance(min(dt, 0.25), CALM_SPM, stop = !moving)
        }
        lastMetres = metres
        lastMs = nowMs
    }

    /** For a standing in time, where nobody's place along the course says anything: everybody rows. */
    fun rowing(nowMs: Long) {
        if (nowMs > lastMs && lastMs != 0L) clock.advance(min((nowMs - lastMs) / 1000.0, 0.25), CALM_SPM, stop = false)
        lastMs = nowMs
    }

    fun phase(): Float = (clock.phase - floor(clock.phase)).toFloat()
    fun rate(): Float = clock.rate.toFloat()

    companion object {
        /** A calm rate, used for everybody of whom the real one is not known. */
        const val CALM_SPM = 22.0

        /** Faster than this along the course counts as rowing. */
        const val MOVING_MPS = 0.6
    }
}
