package nl.ergobuddy.language

import java.util.Locale
import nl.ergobuddy.core.language.Language

// the JVM target is for tests and screenshots only: the "phone" is the locale the JVM started with
private val startLocale: Locale = Locale.getDefault()

actual fun phoneLanguageTag(): String? = startLocale.toLanguageTag()

internal actual fun setPlatformLocale(language: Language) {
    startLocale // read before the default changes
    Locale.setDefault(Locale.forLanguageTag(language.localeTag))
}
