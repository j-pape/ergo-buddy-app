package nl.ergobuddy

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * English is off in what reaches everybody (release builds of Android and iPhone) until the English voice is recorded, and on in debug builds and tests.
 * Switching it on for releases (docs/release.md) changes this test in the same pull request.
 */
class EnglishSwitchTest {
    private fun source(path: String): String = listOf("../$path", path, "../../$path").map(::File).firstOrNull { it.isFile }?.readText() ?: error("source not found: $path")

    @Test fun theAndroidReleaseHasEnglishOffAndTheDebugBuildOn() {
        val text = source("app/build.gradle.kts")
        fun default(name: String) = Regex("val $name = .*").find(text)!!.value
        assertTrue(default("englishEnabledRelease").endsWith("== \"true\""), "the release default must be off")
        assertTrue(default("englishEnabledDebug").endsWith("!= \"false\""), "the debug default must be on")
        assertTrue(text.contains("english(englishEnabledRelease)") && text.contains("english(englishEnabledDebug)"))
    }

    @Test fun theIosReleaseHasEnglishOffAndTheDebugBuildOn() {
        val text = source("iosApp/project.yml")
        fun value(config: String) = Regex("$config:\\s+ERGO_ENGLISH_ENABLED: \"(YES|NO)\"").find(text)?.groupValues?.get(1)
        assertEquals("YES", value("Debug"))
        assertEquals("NO", value("Release"))
    }
}
