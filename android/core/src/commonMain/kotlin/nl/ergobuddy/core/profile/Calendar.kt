package nl.ergobuddy.core.profile

/** A calendar date; [weekday] 1 = Monday .. 7 = Sunday. */
data class CivilDate(val year: Int, val month: Int, val day: Int, val weekday: Int) {
    /** Sortable day number (days since 1970-01-01). */
    val epochDay: Long get() = daysFromCivil(year, month, day)
}

private fun floorDiv(a: Long, b: Long): Long = if (a >= 0) a / b else -((-a + b - 1) / b)

/** Days since 1970-01-01 for a civil date (proleptic Gregorian; the well-known days-from-civil algorithm). */
fun daysFromCivil(y: Int, m: Int, d: Int): Long {
    val yy = (if (m <= 2) y - 1 else y).toLong()
    val era = floorDiv(yy, 400)
    val yoe = yy - era * 400
    val mp = (m + 9) % 12
    val doy = (153 * mp + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097 + doe - 719468
}

/** The local date of an instant, given the UTC offset in minutes that applies at that instant. */
fun civilDateOf(epochMs: Long, utcOffsetMinutes: Int = 0): CivilDate {
    val localMs = epochMs + utcOffsetMinutes * 60_000L
    val days = floorDiv(localMs, 86_400_000L)
    val z = days + 719468
    val era = floorDiv(z, 146097)
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val y = yoe + era * 400
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
    val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
    val year = (y + if (m <= 2) 1 else 0).toInt()
    val weekday = (floorDiv(days + 3, 7).let { days + 3 - it * 7 }).toInt() + 1 // 1970-01-01 was a Thursday
    return CivilDate(year, m, d, weekday)
}

/** Hour of the day 0..23 at the given local time. */
fun hourOfDay(epochMs: Long, utcOffsetMinutes: Int = 0): Int {
    val localMs = epochMs + utcOffsetMinutes * 60_000L
    val msOfDay = localMs - floorDiv(localMs, 86_400_000L) * 86_400_000L
    return (msOfDay / 3_600_000L).toInt()
}

/** Number of the Monday-based week that contains [epochDay] (consecutive integers; weeks start on Monday). */
fun weekIndexOf(epochDay: Long): Long = floorDiv(epochDay + 3, 7)
