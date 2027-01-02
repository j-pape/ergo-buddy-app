package nl.ergobuddy.language

import nl.ergobuddy.core.language.Language
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * The language the app runs in. Compose Resources takes its language from the locale of the platform and has no way to be given another one, so the app
 * sets that locale (the approach of the Compose Multiplatform documentation: `Locale.setDefault` on Android and the JVM, `AppleLanguages` on iOS).
 * The screens follow because the language is a static composition local at the root: changing it recomposes everything, without losing any state.
 *
 * Texts read outside composition go through [appString].
 */
object AppLanguage {
    /** The language in use; Dutch until the app has decided. */
    var current: Language = Language.CANONICAL
        private set

    private var applied = false

    /** From now on the app runs in [language]. */
    fun use(language: Language) {
        current = language
        applied = true
        setPlatformLocale(language)
    }

    /** Sets the locale again where the platform put its own one back (Android does that at every configuration change, a rotation included). */
    fun reapply() {
        if (applied) setPlatformLocale(current)
    }
}

/** A text outside composition (notification, a Bluetooth message), in the language of the app. */
suspend fun appString(resource: StringResource): String {
    AppLanguage.reapply()
    return getString(resource)
}

suspend fun appString(resource: StringResource, vararg args: Any): String {
    AppLanguage.reapply()
    return getString(resource, *args)
}

/** The language of the phone itself (BCP 47), whatever the app runs in; null when it cannot be told. */
expect fun phoneLanguageTag(): String?

/** Makes the platform's locale the one of [language], so that Compose Resources reads its texts. */
internal expect fun setPlatformLocale(language: Language)
