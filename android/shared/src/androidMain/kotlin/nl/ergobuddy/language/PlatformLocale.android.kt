package nl.ergobuddy.language

import android.content.res.Resources
import java.util.Locale
import nl.ergobuddy.core.language.Language

// the system's own configuration: Locale.setDefault of this process does not change it
actual fun phoneLanguageTag(): String? = Resources.getSystem().configuration.locales.get(0)?.toLanguageTag()

internal actual fun setPlatformLocale(language: Language) {
    // LocaleList.getDefault(), which Compose reads, follows this
    if (Locale.getDefault().toLanguageTag() != language.localeTag) Locale.setDefault(Locale.forLanguageTag(language.localeTag))
}
