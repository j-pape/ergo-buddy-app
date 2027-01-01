package nl.ergobuddy.core.language

/** A language the app shows and speaks. [tag] is its BCP 47 language tag, [decimalSeparator] what stands before the decimals of a number. */
enum class Language(val tag: String, val decimalSeparator: Char) {
    DUTCH("nl", ',');

    companion object {
        /** The language the content is stored, synced, exported and sent to other phones in. It does not follow the language of the app. */
        val CANONICAL = DUTCH
    }
}

/** A number with one decimal, given in [tenths] (not negative), as [language] writes it: `69` is `6,9`. */
fun decimalText(tenths: Long, language: Language): String = "${tenths / 10}${language.decimalSeparator}${tenths % 10}"
