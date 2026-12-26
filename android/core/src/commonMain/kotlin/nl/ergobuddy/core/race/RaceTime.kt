package nl.ergobuddy.core.race

/** Race times are shown in tenths, cut off (not rounded) like a stopwatch; they are compared and stored in milliseconds. */
object RaceTime {
    /** `7:41.3`; from an hour on `1:02:03.4`. A negative time is shown with a minus sign. */
    fun format(ms: Long): String {
        if (ms < 0) return "-" + format(-ms)
        val tenths = ms / 100
        val t = tenths % 10
        val totalSec = tenths / 10
        val s = totalSec % 60
        val m = totalSec / 60 % 60
        val h = totalSec / 3600
        val two = { v: Long -> if (v < 10) "0$v" else "$v" }
        return if (h > 0) "$h:${two(m)}:${two(s)}.$t" else "$m:${two(s)}.$t"
    }

    /** A difference with its sign and one decimal: `+1.4` or `-0.3` (seconds). */
    fun signedSeconds(ms: Long): String {
        val tenths = kotlin.math.abs(ms) / 100
        return (if (ms < 0) "-" else "+") + "${tenths / 10}.${tenths % 10}"
    }
}
