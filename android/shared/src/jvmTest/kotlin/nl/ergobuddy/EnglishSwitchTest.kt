package nl.ergobuddy

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * English is on in every build of Android and iPhone, the release builds that reach everybody included. Switching it off for releases (docs/release.md)
 * changes this test in the same pull request.
 */
class EnglishSwitchTest {
    private fun source(path: String): String = listOf("../$path", path, "../../$path").map(::File).firstOrNull { it.isFile }?.readText() ?: error("source not found: $path")

    @Test fun theAndroidBuildsHaveEnglishOn() {
        val text = source("app/build.gradle.kts")
        fun default(name: String) = Regex("val $name = .*").find(text)!!.value
        assertTrue(default("englishEnabledRelease").endsWith("!= \"false\""), "the release default must be on")
        assertTrue(default("englishEnabledDebug").endsWith("!= \"false\""), "the debug default must be on")
        assertTrue(text.contains("english(englishEnabledRelease)") && text.contains("english(englishEnabledDebug)"))
    }

    @Test fun theIosBuildsHaveEnglishOn() {
        val text = source("iosApp/project.yml")
        fun value(config: String) = Regex("$config:\\s+ERGO_ENGLISH_ENABLED: \"(YES|NO)\"").find(text)?.groupValues?.get(1)
        assertEquals("YES", value("Debug"))
        assertEquals("YES", value("Release"))
    }
}
