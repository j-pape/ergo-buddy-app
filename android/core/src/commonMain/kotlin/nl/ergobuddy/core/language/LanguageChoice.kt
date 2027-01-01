package nl.ergobuddy.core.language

/** What the rower chose under Settings, Language. A setting of this device: it is not exported and not synced. */
enum class LanguageChoice {
    /** The language of the phone: Dutch on a Dutch phone, English on every other. */
    PHONE,
    DUTCH,
    ENGLISH;

    /** The language to show on a phone whose own language is [phoneTag] (BCP 47, `nl-BE`; null when it cannot be told). */
    fun language(phoneTag: String?): Language = when (this) {
        PHONE -> if (phoneTag?.substringBefore('-')?.substringBefore('_')?.lowercase() == Language.DUTCH.tag) Language.DUTCH else Language.ENGLISH
        DUTCH -> Language.DUTCH
        ENGLISH -> Language.ENGLISH
    }

    companion object {
        /** Null when nothing (readable) was stored. */
        fun parse(stored: String?): LanguageChoice? = entries.firstOrNull { it.name == stored?.trim() }

        /**
         * The choice the first time a version with languages starts: who already has a profile has been using the app in Dutch and keeps it until they
         * choose themselves; a new install follows the phone.
         */
        fun atFirstStart(hasProfile: Boolean): LanguageChoice = if (hasProfile) DUTCH else PHONE
    }
}
