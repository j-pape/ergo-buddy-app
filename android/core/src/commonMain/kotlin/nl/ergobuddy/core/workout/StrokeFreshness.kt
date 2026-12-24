package nl.ergobuddy.core.workout

/**
 * Detects values that the machine keeps repeating after the rower stopped.
 *
 * Measured on a WaterRower S4 Comms: after the last stroke the packets keep coming, the power stays at its last value for about 10 s
 * and the stroke rate stays at its last value indefinitely, while the stroke counter stops at once. So the stroke counter is the truth:
 * once it has not moved for [staleMs] (6.5 s: at 16 spm and one packet per 1.0-1.3 s the counter can legitimately stand still for almost 5 s), power and stroke rate are "no data" (a dash on screen, kept out of averages).
 * Without a stroke counter nothing is ever stale (there is nothing to compare with).
 */
class StrokeFreshness(private val staleMs: Long = DEFAULT_STALE_MS) {
    private var lastCount: Int? = null
    private var lastChangeMs = 0L

    /** Registers the stroke counter of a sample taken at [timeMs] (a counter that moves in any direction counts as a stroke). */
    fun onSample(timeMs: Long, strokeCount: Int?) {
        if (strokeCount == null) return
        if (lastCount == null || strokeCount != lastCount) lastChangeMs = timeMs
        lastCount = strokeCount
    }

    /** True when a counter is known and it has not moved for more than [staleMs] before [nowMs]. */
    fun isStale(nowMs: Long): Boolean = lastCount != null && nowMs - lastChangeMs > staleMs

    /** The last moment the current values are still valid; null without a stroke counter (nothing goes stale then). */
    val freshUntilMs: Long? get() = if (lastCount == null) null else lastChangeMs + staleMs

    /** Registers [s] and returns it without power and stroke rate when they are stale. */
    fun clean(s: WorkoutSample): WorkoutSample {
        onSample(s.timeMs, s.strokeCount)
        return if (isStale(s.timeMs)) s.copy(powerW = null, spm = null) else s
    }

    companion object {
        const val DEFAULT_STALE_MS = 6_500L
    }
}
