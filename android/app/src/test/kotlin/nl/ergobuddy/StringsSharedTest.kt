package nl.ergobuddy

import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals

/** `app_name` is duplicated in :app (manifest label) and :shared (Compose Resources); both must stay equal. */
class StringsSharedTest {
    private fun appName(path: String): String {
        val xml = File(path).readText()
        return Regex("""<string name="app_name">([^<]*)</string>""").find(xml)!!.groupValues[1]
    }

    @Test
    fun appNameIsEqualInAppAndShared() {
        assertEquals(
            appName("../shared/src/commonMain/composeResources/values/strings.xml"),
            appName("src/main/res/values/strings.xml"),
        )
    }
}
