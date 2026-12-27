package nl.ergobuddy.core.race

/**
 * The rules of the entry of a time in minutes and seconds (the target time of a race): the sum in whole seconds is what is kept, so a carry from the seconds
 * to the minutes (and back) is plain arithmetic. Minutes step by one, seconds by five and to a multiple of five (7:43 goes to 7:45 and to 7:40); every
 * result stays within the [limits] of the distance. Typing a value takes it over as it is: 75 seconds are 1:15.
 */
object TimeEntry {
    const val SECONDS_STEP = 5

    /** A sensible range for a target on [hardMetres] of rowing, in seconds: from 1:20 to 3:30 per 500 m, in multiples of five seconds. */
    fun limits(hardMetres: Int): IntRange {
        val units = hardMetres.coerceAtLeast(500) / 500.0
        val lo = kotlin.math.ceil(units * 80 / SECONDS_STEP).toInt() * SECONDS_STEP
        val hi = (units * 210 / SECONDS_STEP).toInt() * SECONDS_STEP
        return lo..hi
    }

    private fun IntRange.fit(v: Int) = v.coerceIn(first, last)

    fun minuteUp(total: Int, range: IntRange) = range.fit(total + 60)
    fun minuteDown(total: Int, range: IntRange) = range.fit(total - 60)

    /** The next multiple of five seconds above [total]; past 55 the minute goes along. */
    fun secondsUp(total: Int, range: IntRange) = range.fit((total / SECONDS_STEP + 1) * SECONDS_STEP)

    /** The next multiple of five seconds below [total]; below 0 the minute goes back. */
    fun secondsDown(total: Int, range: IntRange) = range.fit(if (total % SECONDS_STEP == 0) total - SECONDS_STEP else total / SECONDS_STEP * SECONDS_STEP)

    /** The minutes typed (the seconds stay). */
    fun typedMinutes(total: Int, minutes: Int, range: IntRange) = range.fit(minutes.coerceAtLeast(0) * 60 + total % 60)

    /** The seconds typed (the minutes stay); more than 59 carry into the minutes. */
    fun typedSeconds(total: Int, seconds: Int, range: IntRange) = range.fit(total / 60 * 60 + seconds.coerceAtLeast(0))

    /** A time to start from when nothing is known: 2:30 per 500 m, in multiples of five seconds, within the limits. */
    fun default(hardMetres: Int, range: IntRange = limits(hardMetres)): Int =
        range.fit((hardMetres.coerceAtLeast(500) / 500.0 * 150 / SECONDS_STEP).toInt() * SECONDS_STEP)
}
