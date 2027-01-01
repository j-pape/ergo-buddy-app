package nl.ergobuddy

import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals

/**
 * `app_name` is duplicated in :app (manifest label) and :shared (Compose Resources); both must stay equal per language. A Dutch phone gets the Dutch
 * name, every other phone the English one: so `res/values` (the fallback) is English and `res/values-nl` Dutch, the other way round from `:shared`.
 */
class StringsSharedTest {
    private fun appName(path: String): String {
        val xml = File(path).readText()
        return Regex("""<string name="app_name">([^<]*)</string>""").find(xml)!!.groupValues[1]
    }

    @Test
    fun appNameIsEqualInAppAndSharedPerLanguage() {
        assertEquals("Ergo-Buddy", appName("src/main/res/values-nl/strings.xml"))
        assertEquals("ErgMate", appName("src/main/res/values/strings.xml"))
        assertEquals(appName("../shared/src/commonMain/composeResources/values/strings.xml"), appName("src/main/res/values-nl/strings.xml"))
        assertEquals(appName("../shared/src/commonMain/composeResources/values-en/strings.xml"), appName("src/main/res/values/strings.xml"))
    }
}
