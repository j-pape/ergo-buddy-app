package nl.ergobuddy.core.workout

/** Result of a time-weighted mean: the mean (null without data) and how much of the window had data. */
data class WindowMean(val mean: Double?, val coveredMs: Long)

/**
 * A series of values over time where each value holds until the next one (sample and hold), for at most `maxHold`: longer silence is a gap, not data.
 * Timestamps must not decrease. Used for the ramp test (rolling means, the best minute); pure and deterministic.
 */
class TimedSeries {
    private val times = ArrayList<Long>()
    private val values = ArrayList<Double>()

    val size: Int get() = times.size
    val lastTime: Long? get() = times.lastOrNull()

    fun add(timeMs: Long, value: Double) {
        require(times.isEmpty() || timeMs >= times.last()) { "timestamps must not decrease" }
        times.add(timeMs)
        values.add(value)
    }

    /** Time-weighted mean over [fromMs, toMs): sample i counts from its time until the next sample (or [maxHoldMs]), clipped to the window. */
    fun meanOver(fromMs: Long, toMs: Long, maxHoldMs: Long): WindowMean {
        if (toMs <= fromMs || times.isEmpty()) return WindowMean(null, 0)
        var sum = 0.0
        var covered = 0L
        // binary search would be faster; series are short (hundreds to a few thousand samples) and windows are near the end
        var i = (times.size - 1).coerceAtLeast(0)
        while (i > 0 && times[i] > fromMs) i--
        while (i < times.size) {
            val start = times[i]
            if (start >= toMs) break
            val next = if (i + 1 < times.size) times[i + 1] else Long.MAX_VALUE
            val end = minOf(next, start + maxHoldMs)
            val a = maxOf(start, fromMs)
            val b = minOf(end, toMs)
            if (b > a) { sum += values[i] * (b - a); covered += b - a }
            i++
        }
        return if (covered > 0) WindowMean(sum / covered, covered) else WindowMean(null, 0)
    }

    /** The value in force at [timeMs], or null when the last sample at or before it is older than [maxHoldMs]. */
    fun valueAt(timeMs: Long, maxHoldMs: Long): Double? {
        var i = times.size - 1
        while (i >= 0 && times[i] > timeMs) i--
        if (i < 0) return null
        return if (timeMs - times[i] < maxHoldMs) values[i] else null
    }
}
