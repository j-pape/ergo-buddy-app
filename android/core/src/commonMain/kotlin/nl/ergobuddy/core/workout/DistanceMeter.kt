package nl.ergobuddy.core.workout

import nl.ergobuddy.core.sim.RowingPhysics
import kotlin.math.ceil

/**
 * Turns power into distance with the Concept2 formula, so every device gives the same metres and they match the split. The distance the machine
 * reports is never used. Each power value holds until the next one, for at most `holdMs` (a longer silence is a gap, not rowing) and never past
 * `freshUntilMs` (the machine keeps repeating the last value after the rower stopped, see [StrokeFreshness]).
 */
class DistanceMeter(private val holdMs: Long = StrokeFreshness.DEFAULT_STALE_MS) {
    private var powerW = 0.0
    private var heldAtMs = 0L

    /** True once any power has been seen. */
    var hasData = false
        private set

    fun hold(timeMs: Long, watts: Double) {
        powerW = watts
        heldAtMs = timeMs
        hasData = true
    }

    private fun speed(): Double = if (hasData) RowingPhysics.speedFromPower(powerW) else 0.0

    private fun validUntil(freshUntilMs: Long?): Long = minOf(heldAtMs + holdMs, freshUntilMs ?: Long.MAX_VALUE)

    /** Metres covered between [fromMs] and [toMs]. */
    fun metres(fromMs: Long, toMs: Long, freshUntilMs: Long?): Double =
        speed() * (minOf(toMs, validUntil(freshUntilMs)) - fromMs).coerceAtLeast(0) / 1000.0

    /** The moment at which [metres] more are covered, counting from [fromMs]; null if that does not happen with the value held now. */
    fun timeToCover(metres: Double, fromMs: Long, freshUntilMs: Long?): Long? {
        val v = speed()
        if (v <= 0.0) return null
        val t = fromMs + ceil(metres / v * 1000.0 - 1e-6).toLong().coerceAtLeast(0)
        return t.takeIf { it <= validUntil(freshUntilMs) }
    }
}
