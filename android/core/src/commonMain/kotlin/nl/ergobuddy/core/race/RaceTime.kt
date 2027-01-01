package nl.ergobuddy.core.race

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.language.decimalText

/**
 * Race times are shown in tenths, cut off (not rounded) like a stopwatch, with the decimal separator of the language; they are compared and stored in milliseconds.
 * Everything that shows a race time (screen, share image, history) goes through here, so no decimal point reaches the user.
 */
object RaceTime {
    /** `7:41,3`; from an hour on `1:02:03,4`. A negative time is shown with a minus sign. */
    fun format(ms: Long, language: Language = Language.CANONICAL): String {
        if (ms < 0) return "-" + format(-ms, language)
        val tenths = ms / 100
        val totalSec = tenths / 10
        val s = decimalText((totalSec % 60) * 10 + tenths % 10, language).padStart(4, '0')
        val m = totalSec / 60 % 60
        val h = totalSec / 3600
        val two = { v: Long -> if (v < 10) "0$v" else "$v" }
        return if (h > 0) "$h:${two(m)}:$s" else "$m:$s"
    }

    /** A difference with its sign, one decimal and the unit: `+0,4 s` or `-1,2 s`. */
    fun signedSeconds(ms: Long, language: Language = Language.CANONICAL): String {
        val tenths = kotlin.math.abs(ms) / 100
        return (if (ms < 0) "-" else "+") + "${decimalText(tenths, language)} s"
    }
}
