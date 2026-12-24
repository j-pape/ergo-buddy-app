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

    /** A whole number inside [range] (zone bounds). */
    fun inRange(text: String, range: IntRange): Int? = int(text)?.takeIf { it in range }
}
