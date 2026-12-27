package nl.ergobuddy.core.command

/**
 * Where a value stands on a meter of Commando: -1 at the bottom, 0 the normal of the rower in the middle, 1 at the top. The rate is measured in strokes per
 * minute around the normal, the power as a share of it; both thresholds of the orders lie well inside the bar.
 */
object CommandMeters {
    /** Strokes per minute from the middle to an end. */
    const val RATE_SPAN = 7.0

    /** The share of the normal power from the middle to an end. */
    const val POWER_SPAN = 0.42

    fun rate(value: Double?, normal: Double?): Float? =
        if (value == null || normal == null) null else ((value - normal) / RATE_SPAN).coerceIn(-1.0, 1.0).toFloat()

    fun power(value: Double?, normal: Double?): Float? =
        if (value == null || normal == null || normal <= 0.0) null else ((value / normal - 1.0) / POWER_SPAN).coerceIn(-1.0, 1.0).toFloat()
}
