package nl.ergobuddy.core.language

/**
 * A language the app shows. [tag] is its BCP 47 language tag, [localeTag] the locale the app runs in while it shows it, [decimalSeparator] what stands
 * before the decimals of a number and [thousandsSeparator] what stands between the thousands.
 */
enum class Language(val tag: String, val localeTag: String, val decimalSeparator: Char, val thousandsSeparator: Char) {
    DUTCH("nl", "nl-NL", ',', '.'),
    /** British English. */
    ENGLISH("en", "en-GB", '.', ',');

    companion object {
        /** The language the content is stored, synced, exported and sent to other phones in. It does not follow the language of the app. */
        val CANONICAL = DUTCH
    }
}

/** A whole number with its thousands separated as [language] writes them: `3940` is `3.940`. A negative number gets a minus sign. */
fun wholeNumberText(n: Int, language: Language): String {
    val digits = n.toLong().let { if (it < 0) -it else it }.toString()
    val out = StringBuilder(if (n < 0) "−" else "")
    for (i in digits.indices) {
        if (i > 0 && (digits.length - i) % 3 == 0) out.append(language.thousandsSeparator)
        out.append(digits[i])
    }
    return out.toString()
}

/** The place in a ranking as it goes into a sentence: Dutch has the number only (the sentence says `2e`), English says `1st`, `2nd`, `3rd`, `11th`, `21st`. */
fun ordinalText(n: Int, language: Language): String = when (language) {
    Language.DUTCH -> "$n"
    Language.ENGLISH -> "$n" + when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }
}

/** A number with one decimal, given in [tenths] (not negative), as [language] writes it: `69` is `6,9`. */
fun decimalText(tenths: Long, language: Language): String = "${tenths / 10}${language.decimalSeparator}${tenths % 10}"
