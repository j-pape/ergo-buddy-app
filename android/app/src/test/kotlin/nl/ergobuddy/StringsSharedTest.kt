package nl.ergobuddy

import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals

/**
 * `app_name` is duplicated in :app (manifest label) and :shared (Compose Resources); both must stay equal per language. A Dutch phone gets the Dutch
 * name, every other phone the English one: so `res/values` (the fallback) is English and `res/values-nl` Dutch, the other way round from `:shared`.
 */
class StringsSharedTest {
    private fun appName(path: String, key: String = "app_name"): String {
        val xml = File(path).readText()
        return Regex("""<string name="$key"[^>]*>([^<]*)</string>""").find(xml)!!.groupValues[1]
    }

    @Test
    fun theNameOfABuildWithoutEnglishIsTheDutchOne() {
        assertEquals("Ergo-Buddy", appName("src/main/res/values/strings.xml", "app_name_dutch"))
        assertEquals("Ergo-Buddy test", appName("src/debug/res/values/strings.xml", "app_name_dutch"))
    }

    @Test
    fun appNameIsEqualInAppAndSharedPerLanguage() {
        assertEquals("Ergo-Buddy", appName("src/main/res/values-nl/strings.xml"))
        assertEquals("ErgMate", appName("src/main/res/values/strings.xml"))
        assertEquals(appName("../shared/src/commonMain/composeResources/values/strings.xml"), appName("src/main/res/values-nl/strings.xml"))
        assertEquals(appName("../shared/src/commonMain/composeResources/values-en/strings.xml"), appName("src/main/res/values/strings.xml"))
    }

    /** A Dutch name in `values-nl` wins from a debug build's own name in `values`, so the debug build needs both. */
    @Test
    fun theDebugBuildHasItsOwnNameInBothLanguages() {
        assertEquals("Ergo-Buddy test", appName("src/debug/res/values-nl/strings.xml"))
        assertEquals("ErgMate test", appName("src/debug/res/values/strings.xml"))
    }
}
