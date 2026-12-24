package nl.ergobuddy.core.profile

/** The accepted ranges of the profile fields: one place for the onboarding and the edit dialogs. */
object ProfileLimits {
    val WEIGHT_KG = 30.0..250.0
    val HEIGHT_CM = 100..230
    val MAX_HR = 120..230
    val REST_HR = 30..120
    val FTP_W = 40..800

    /** Allowed birth years in [currentYear]: 8 to 100 years old. */
    fun birthYears(currentYear: Int): IntRange = (currentYear - 100)..(currentYear - 8)
}

/**
 * Turns the text of an input field into a value, or null when it is not acceptable. Parsing is identical for validating and for saving (surrounding
 * spaces are ignored, a decimal comma is accepted), so a text that passes here can never fail when it is stored: use the returned value, not the text.
 */
object ProfileInput {
    fun int(text: String): Int? = text.trim().toIntOrNull()

    fun decimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

    fun birthYear(text: String, currentYear: Int): Int? = int(text)?.takeIf { it in ProfileLimits.birthYears(currentYear) }

    fun weightKg(text: String): Double? = decimal(text)?.takeIf { it in ProfileLimits.WEIGHT_KG }

    fun heightCm(text: String): Int? = int(text)?.takeIf { it in ProfileLimits.HEIGHT_CM }

    fun maxHr(text: String): Int? = int(text)?.takeIf { it in ProfileLimits.MAX_HR }

    /** Resting heart rate; must stay below [maxHr] when that is known. */
    fun restHr(text: String, maxHr: Int?): Int? = int(text)?.takeIf { it in ProfileLimits.REST_HR && (maxHr == null || it < maxHr) }

    fun ftpW(text: String): Int? = int(text)?.takeIf { it in ProfileLimits.FTP_W }

    /** Seconds per 500 m from `m:ss` (`2:05`) or plain seconds (`125`); null for anything else. */
    fun splitSeconds(text: String): Int? {
        val t = text.trim()
        val colon = t.indexOf(':')
        if (colon < 0) return t.takeIf { it.isNotEmpty() && it.all(Char::isDigit) && it.length <= 4 }?.toIntOrNull()?.takeIf { it > 0 }
        val minutes = t.substring(0, colon).takeIf { it.isNotEmpty() && it.length <= 2 && it.all(Char::isDigit) }?.toInt() ?: return null
        val seconds = t.substring(colon + 1).takeIf { it.length == 2 && it.all(Char::isDigit) }?.toInt()?.takeIf { it < 60 } ?: return null
        return (minutes * 60 + seconds).takeIf { it > 0 }
    }

    /**
     * An FTP typed as a split: converted to watts (the FTP is always stored in watts) and checked against the same limits as a typed number of watts.
     * Null when the text is no split or the power is outside [ProfileLimits.FTP_W].
     */
    fun ftpFromSplit(text: String): Int? = splitSeconds(text)?.let { Pace.watts(it.toDouble()) }?.takeIf { it in ProfileLimits.FTP_W }

    /** A whole number inside [range] (zone bounds). */
    fun inRange(text: String, range: IntRange): Int? = int(text)?.takeIf { it in range }
}
