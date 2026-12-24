package nl.ergobuddy.core.group

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * One ping exchange, all monotonic milliseconds: sent ([t0], own clock), received by the reference ([t1]), answered ([t2], reference clock) and the
 * answer received ([t3], own clock).
 */
data class PingSample(val t0: Long, val t1: Long, val t2: Long, val t3: Long) {
    val roundTripMs: Long get() = (t3 - t0) - (t2 - t1)
    /** Reference clock minus own clock, exact if both directions took equally long; off by at most half the round trip. */
    val offsetMs: Double get() = ((t1 - t0) + (t2 - t3)) / 2.0
}

/** @property offsetMs reference minus own clock at [atLocalMs]; [errorBoundMs] half the best round trip (the worst possible asymmetry) */
data class ClockEstimate(val atLocalMs: Long, val offsetMs: Double, val errorBoundMs: Long, val drift: Double) {
    fun offsetAt(localMs: Long): Double = offsetMs + drift * (localMs - atLocalMs)
}

/** Estimates the offset (and drift) of the own clock against the reference from ping exchanges. Pure. */
class ClockSync {
    private val samples = ArrayList<PingSample>()
    private val history = ArrayList<Pair<Long, Double>>()
    private var drift = 0.0

    var estimate: ClockEstimate? = null
        private set

    val isOk: Boolean
        get() = samples.size >= GroupConfig.MIN_SAMPLES_FOR_OK && (estimate?.errorBoundMs ?: Long.MAX_VALUE) <= GroupConfig.MAX_OK_ERROR_MS

    fun add(sample: PingSample) {
        if (sample.roundTripMs < 0 || sample.t3 < sample.t0) return
        samples += sample
        samples.removeAll { sample.t3 - it.t3 > GroupConfig.SAMPLE_WINDOW_MS }
        while (samples.size > GroupConfig.MAX_SAMPLES) samples.removeAt(0)
        val now = sample.t3
        val best = samples.sortedBy { it.roundTripMs }.take(GroupConfig.BEST_SAMPLES)
        val offset = median(best.map { it.offsetMs + drift * (now - it.t3) })
        estimate = ClockEstimate(now, offset, (best.first().roundTripMs + 1) / 2, drift)
    }

    /** Call once when a burst is complete: the result becomes a point of the drift line. */
    fun endBurst() {
        val current = estimate ?: return
        history.removeAll { current.atLocalMs - it.first > GroupConfig.DRIFT_WINDOW_MS }
        history += current.atLocalMs to current.offsetMs
        if (current.atLocalMs - history.first().first >= GroupConfig.DRIFT_MIN_SPAN_MS) {
            val meanT = history.sumOf { it.first.toDouble() } / history.size
            val meanO = history.sumOf { it.second } / history.size
            val spread = history.sumOf { (it.first - meanT) * (it.first - meanT) }
            if (spread > 0) {
                drift = (history.sumOf { (it.first - meanT) * (it.second - meanO) } / spread).coerceIn(-GroupConfig.MAX_DRIFT, GroupConfig.MAX_DRIFT)
                estimate = current.copy(drift = drift)
            }
        }
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}

/**
 * The shared clock as the app uses it: the own monotonic clock plus a correction that follows the estimate slowly (at most 20 ms per second), stands
 * still around block changes, and jumps only when it is more than 250 ms off outside those moments. The first estimate is taken over at once.
 */
class SharedClock {
    private var offset = 0.0
    private var lastLocalMs = 0L
    var isSet = false
        private set
    var jumps = 0
        private set

    fun sharedAt(localMs: Long): Long = localMs + offset.roundToLong()

    fun localAt(sharedMs: Long): Long = sharedMs - offset.roundToLong()

    /**
     * Moves the correction towards [estimate]; call often (every tick). [frozen] = a countdown or block change is near: nothing moves.
     */
    fun update(localMs: Long, estimate: ClockEstimate?, frozen: Boolean) {
        val dt = max(0L, localMs - lastLocalMs)
        lastLocalMs = localMs
        if (estimate == null) return
        val diff = estimate.offsetAt(localMs) - offset
        when {
            !isSet -> {
                offset += diff
                isSet = true
            }
            frozen -> Unit
            abs(diff) > GroupConfig.JUMP_ABOVE_MS -> {
                offset += diff
                jumps++
            }
            else -> {
                val step = GroupConfig.SLEW_PER_MS * dt
                offset += diff.coerceIn(-step, step)
            }
        }
    }
}

/** Decides when to send pings: a burst at the start, every two minutes, and before every block change. */
class ResyncPlanner {
    private var lastBurstAt: Long? = null
    private var sent = 0
    private var nextPingAt = 0L

    /** @return true when a ping must be sent now; [burstDone] is set on the tick of the last ping of a burst. */
    fun pingDue(localMs: Long, msToNextBoundary: Long?): Boolean {
        val last = lastBurstAt
        if (sent == 0) {
            val beforeBlock = msToNextBoundary != null && msToNextBoundary <= GroupConfig.BURST_BEFORE_BLOCK_MS &&
                msToNextBoundary > GroupConfig.FREEZE_BEFORE_MS
            val due = last == null || localMs - last >= GroupConfig.BURST_EVERY_MS ||
                (beforeBlock && localMs - last >= GroupConfig.MIN_BURST_GAP_MS)
            if (!due) return false
            lastBurstAt = localMs
            nextPingAt = localMs
        }
        if (localMs < nextPingAt) return false
        sent++
        nextPingAt = localMs + GroupConfig.PING_SPACING_MS
        burstDone = sent == GroupConfig.PINGS_PER_BURST
        if (burstDone) sent = 0
        return true
    }

    var burstDone = false
        private set
}
