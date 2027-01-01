package nl.ergobuddy.language

import nl.ergobuddy.core.language.Language
import platform.Foundation.NSLocale
import platform.Foundation.NSUserDefaults
import platform.Foundation.preferredLanguages

private const val APPLE_LANGUAGES = "AppleLanguages"

/** The language tag the app itself wrote to `AppleLanguages`, to tell it from one that iOS put there (Settings, the app, Preferred Language). */
private const val WRITTEN = "ergoBuddyLanguageTag"

private fun preferred(): String? = NSLocale.preferredLanguages.firstOrNull() as? String

actual fun phoneLanguageTag(): String? {
    val defaults = NSUserDefaults.standardUserDefaults
    val now = preferred()
    val written = defaults.stringForKey(WRITTEN)
    if (written == null || written != now) return now
    // what is preferred now is the app's own override: without it for a moment iOS tells the phone's own language (an app may not read the global list itself)
    defaults.removeObjectForKey(APPLE_LANGUAGES)
    return preferred().also { defaults.setObject(listOf(written), APPLE_LANGUAGES) }
}

internal actual fun setPlatformLocale(language: Language) {
    // nothing to write while iOS already prefers this language: a choice made in the iOS settings of the app is then left alone
    if (preferred()?.substringBefore('-') == language.tag) return
    val defaults = NSUserDefaults.standardUserDefaults
    defaults.setObject(listOf(language.localeTag), APPLE_LANGUAGES)
    defaults.setObject(language.localeTag, WRITTEN)
}
