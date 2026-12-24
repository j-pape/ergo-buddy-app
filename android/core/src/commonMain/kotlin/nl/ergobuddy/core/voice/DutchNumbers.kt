package nl.ergobuddy.core.voice

/** Dutch number words for speech (0..999); larger numbers fall back to digits. */
object DutchNumbers {
    private val small = listOf(
        "nul", "één", "twee", "drie", "vier", "vijf", "zes", "zeven", "acht", "negen", "tien",
        "elf", "twaalf", "dertien", "veertien", "vijftien", "zestien", "zeventien", "achttien", "negentien",
    )
    private val tens = listOf("", "", "twintig", "dertig", "veertig", "vijftig", "zestig", "zeventig", "tachtig", "negentig")

    fun words(n: Int): String = when {
        n < 0 || n > 999 -> n.toString()
        n < 20 -> small[n]
        n < 100 -> {
            val u = n % 10
            if (u == 0) tens[n / 10] else unitsBefore(u) + tens[n / 10]
        }
        else -> {
            val h = n / 100
            val rest = n % 100
            val hundreds = (if (h == 1) "" else small[h]) + "honderd"
            when {
                rest == 0 -> hundreds
                rest < 20 -> hundreds + (if (rest == 1) "een" else small[rest])
                else -> hundreds + words(rest)
            }
        }
    }

    /** "eenentwintig", "tweeëntwintig", "drieëntwintig", "vierentwintig". */
    private fun unitsBefore(u: Int): String = when (u) {
        1 -> "eenen"
        2 -> "tweeën"
        3 -> "drieën"
        else -> small[u] + "en"
    }
}
