package nl.ergobuddy.core.workout

import nl.ergobuddy.core.sim.RowingPhysics
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * One counted stroke. [watts] is what it is worth now; null when nothing is known yet (the machine said 0 W and there is nothing to estimate from).
 * [estimated] is true while the power of the machine was not known when it was counted: [watts] is then an estimate from the machine's own distance, and a
 * [StrokeCorrection] follows when the first real power has come.
 */
class FedStroke(val id: Int, val timeMs: Long, val watts: Int?, val estimated: Boolean)

/** A stroke that was counted earlier is worth [watts] now (an estimate that became known, or the final value once the first real power has come). */
class StrokeCorrection(val id: Int, val timeMs: Long, val watts: Int, val final: Boolean)

/** What one sample did: the strokes it counted and the corrections it brought. */
class StrokeStep(val strokes: List<FedStroke>, val corrections: List<StrokeCorrection>) {
    companion object { val NONE = StrokeStep(emptyList(), emptyList()) }
}

/**
 * The one place that turns the samples of a machine into counted strokes with a power: for the effort of the games, for Slingshot, for Race and for Bingo.
 *
 * Every stroke is a step of the stroke counter (a counter that goes back starts over; a jump of more than one is spread over the strokes, at most
 * [maxPerPacket], with the mean of the power before and after, as before). The power of a stroke is the power of the sample.
 *
 * A WaterRower reports 0 W (and no stroke rate) for its first strokes, until it has enough of them to work out a power (measured: two strokes, about 8 s),
 * and again after a rest. A counted stroke with 0 W is therefore "power not known yet", not 0 W:
 * 1. at once it gets an estimate from the machine's own distance, when the machine has a power field at all: the speed over the last packets, brought to our
 *    formula by [calibration], as power (so that something moves and counts straight away);
 * 2. with the first real power the strokes that were unknown get that power at most (an estimate that was lower stays): once, [StrokeCorrection.final].
 * A machine that never has a power field (null) behaves as before: such strokes are not credited at all.
 */
class StrokeFeed(private val maxPerPacket: Int = 3, private val staleMs: Long = StrokeFreshness.DEFAULT_STALE_MS) {
    private var lastCount: Int? = null
    private var lastPower: Int? = null
    private var sawPowerField = false
    private var nextId = 0
    private var lastChangeMs = Long.MIN_VALUE

    private var prevDistance: Double? = null
    private var prevDistanceMs = 0L
    private var machineSpeed: Double? = null

    /** The ratio between the speed of our formula and the speed of the machine's distance, learned from the real powers; a first value from a recording. */
    var calibration = DEFAULT_CALIBRATION
        private set
    private var calibrated = false

    private class Pending(val id: Int, val timeMs: Long, var watts: Int?)

    private val pending = ArrayList<Pending>(MAX_PENDING)

    /** True while the strokes counted last still have no real power (the machine says 0 W). */
    val unknown: Boolean get() = pending.isNotEmpty()

    /** Registers [s] (in the order they come, samples from before a start are simply not given) and returns what it counted and corrected. */
    fun onSample(s: WorkoutSample): StrokeStep {
        updateSpeed(s)
        val raw = s.powerW?.let { floor(it + 0.5).toInt() }
        if (raw != null) sawPowerField = true
        val real = raw != null && raw > 0
        if (real) learn(raw!!)
        var strokes: List<FedStroke> = emptyList()
        val corrections = ArrayList<StrokeCorrection>(2)
        val count = s.strokeCount
        if (count != null) {
            val previous = lastCount
            lastCount = count
            if (previous != null && count < previous) pending.clear() // a new row on the device: the new value is the base
            if (previous != null && count > previous) {
                lastChangeMs = s.timeMs
                val d = min(count - previous, maxPerPacket)
                val list = ArrayList<FedStroke>(d)
                repeat(d) {
                    val id = nextId++
                    if (real) {
                        val each = if (d == 1) raw!! else mean(lastPower ?: raw!!, raw)
                        list += FedStroke(id, s.timeMs, each, false)
                    } else {
                        val estimate = estimate()
                        list += FedStroke(id, s.timeMs, estimate, true)
                        if (pending.size >= MAX_PENDING) pending.removeAt(0)
                        pending += Pending(id, s.timeMs, estimate)
                    }
                }
                strokes = list
            }
        }
        if (real) {
            // the strokes of this very packet were counted with the real power: only older unknown ones are corrected
            val newIds = strokes.filter { !it.estimated }.map { it.id }.toSet()
            for (p in pending) if (p.id !in newIds) {
                val final = min(p.watts ?: raw!!, raw!!)
                corrections += StrokeCorrection(p.id, p.timeMs, final, final = true)
            }
            pending.clear()
            lastPower = raw
        } else if (pending.isNotEmpty()) {
            // an estimate that was not possible at the count (the distance only grows in the next packet) is there now
            val e = estimate()
            if (e != null) for (p in pending) if (p.watts == null) {
                p.watts = e
                corrections += StrokeCorrection(p.id, p.timeMs, e, final = false)
            }
        }
        return if (strokes.isEmpty() && corrections.isEmpty()) StrokeStep.NONE else StrokeStep(strokes, corrections)
    }

    /**
     * The power to work with for [s] where only the power of the moment counts (the metres of Race): the real power, or while it is not known yet the
     * estimate, as long as the rower is still rowing (the counter moved lately). Everything else comes back as it was.
     */
    fun heldPower(s: WorkoutSample): Double? {
        val raw = s.powerW
        if (raw != null && raw > 0.0) return raw
        if (!sawPowerField || raw == null) return raw
        if (s.timeMs - lastChangeMs > staleMs) return raw
        return estimate()?.toDouble() ?: raw
    }

    private fun updateSpeed(s: WorkoutSample) {
        val d = s.distanceM ?: return
        val before = prevDistance
        if (before != null && s.timeMs > prevDistanceMs && d >= before) {
            val v = (d - before) / ((s.timeMs - prevDistanceMs) / 1000.0)
            machineSpeed = machineSpeed?.let { 0.5 * it + 0.5 * v } ?: v
        } else if (before != null && d < before) machineSpeed = null
        prevDistance = d
        prevDistanceMs = s.timeMs
    }

    /** Learns the ratio of the speed of our formula to the speed of the machine's distance while the power is real. */
    private fun learn(watts: Int) {
        val v = machineSpeed ?: return
        if (v < 1.0) return
        val observed = (RowingPhysics.speedFromPower(watts.toDouble()) / v).coerceIn(0.5, 1.3)
        calibration = if (calibrated) 0.8 * calibration + 0.2 * observed else observed
        calibrated = true
    }

    private fun estimate(): Int? {
        if (!sawPowerField) return null
        val v = machineSpeed ?: return null
        if (v < MIN_SPEED_MPS) return null
        return max(MIN_ESTIMATE_W, floor(RowingPhysics.powerFromSpeed(v * calibration) + 0.5).toInt())
    }

    private fun mean(a: Int, b: Int) = (a + b + 1) / 2

    companion object {
        /** From the recording of a WaterRower S4: our formula gives about this part of the speed that its distance shows. */
        const val DEFAULT_CALIBRATION = 0.86
        const val MIN_SPEED_MPS = 1.0
        const val MIN_ESTIMATE_W = 20
        private const val MAX_PENDING = 4
    }
}
