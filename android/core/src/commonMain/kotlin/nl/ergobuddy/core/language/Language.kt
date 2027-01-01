package nl.ergobuddy.core.language

/** A language the app shows and speaks. [tag] is its BCP 47 language tag. */
enum class Language(val tag: String) {
    DUTCH("nl");

    companion object {
        /** The language the content is stored, synced, exported and sent to other phones in. It does not follow the language of the app. */
        val CANONICAL = DUTCH
    }
}
