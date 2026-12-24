package nl.ergobuddy.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.settings.AboutPage
import nl.ergobuddy.ui.settings.LibraryEntry
import nl.ergobuddy.ui.settings.Licences
import nl.ergobuddy.ui.settings.LicencesPage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class LicencesTest : ViewModelTestBase() {
    private fun read(path: String) = runBlocking { Res.readBytes(path).decodeToString() }

    @Test
    fun theListAndEveryLicenceTextAreInTheAppResources() {
        val libraries = Licences.parse(read(Licences.LIBRARIES_FILE))
        assertTrue(libraries.size > 100, "the generated list is not empty")
        for (id in libraries.map { it.licence }.distinct()) {
            val text = Licences.texts.firstOrNull { it.id == id }
            assertNotNull(text, "the screen knows the licence $id")
            assertTrue(read(text.file).length > 500, "the text of $id is in the app")
        }
        assertTrue(read(Licences.texts.first { it.id == "Ubuntu-font-1.0" }.file).contains("UBUNTU FONT LICENCE"))
    }

    @Test
    fun theIphoneListHasATextForEveryLicenceAndOnlyTheFontAndTheUsedTextsAreShown() {
        val ios = Licences.parse(read(Licences.LIBRARIES_FILE_IOS))
        assertTrue(ios.size > 100, "the generated iPhone list is not empty")
        assertTrue(ios.none { it.licence == "UNKNOWN" }, "every library has a licence")
        for (id in ios.map { it.licence }.distinct()) {
            val text = Licences.texts.firstOrNull { it.id == id }
            assertNotNull(text, "the screen knows the licence $id")
            assertTrue(read(text.file).length > 100, "the text of $id is in the app")
        }
        val shown = Licences.textsFor(ios).map { it.id }
        assertTrue(listOf("Apache-2.0", "BSD-3-Clause", "Unicode-3.0", "Public-Domain", "Ubuntu-font-1.0").all { it in shown })
        assertTrue("MIT" !in shown, "a text that no library of the list uses is not shown")
        assertTrue(ios.any { it.group == "SQLite" } && ios.any { it.group == "Skia" }, "the native parts are listed")
    }

    @Test
    fun theAndroidScreenKeepsItsThreeTexts() {
        val android = Licences.parse(read(Licences.LIBRARIES_FILE))
        assertEquals(listOf("Apache-2.0", "MIT", "Ubuntu-font-1.0"), Licences.textsFor(android).map { it.id })
        assertTrue(android.none { it.group == "org.jetbrains.skiko" }, "the iPhone list is a separate file")
    }

    @Test
    fun theLibrariesThatTheBuildFilesNameAreInTheList() {
        // the Gradle task checkLicences compares the list with the resolved release classpath; this guards the libraries we chose ourselves
        val ids = Licences.parse(read(Licences.LIBRARIES_FILE)).map { it.group + ":" + it.name }.toSet()
        val catalog = File("../gradle/libs.versions.toml").takeIf { it.exists() }?.readText() ?: return
        val chosen = Regex("""module = "([^"]+)"""").findAll(catalog).map { it.groupValues[1] }
            .filter { !it.contains("junit") && !it.contains("robolectric") && !it.contains("test") && !it.contains("compiler") && !it.contains("fakefilesystem") && !it.contains("darwin") && !it.contains("sqlite-bundled") } // sqlite-bundled is only for the JVM tests: the app uses the sqlite of Android
        for (m in chosen) assertTrue(ids.any { it == m || it.startsWith("$m-") }, "$m is listed")
    }

    @Test
    fun everyLibraryBelongsToAFamilyAndTheFamilyKeepsAllVersionsAndLicences() {
        val libs = listOf(
            LibraryEntry("io.ktor", "ktor-http", "3.6.3", "Apache-2.0"),
            LibraryEntry("io.ktor", "ktor-http-jvm", "3.6.3", "Apache-2.0"),
            LibraryEntry("org.jetbrains.compose.ui", "ui-android", "1.13.0", "Apache-2.0"),
            LibraryEntry("org.jetbrains.compose.material3", "material3", "1.9.0", "Apache-2.0"),
            LibraryEntry("org.new.thing", "thing", "1.0", "MIT"),
        )
        val fams = Licences.families(libs).associateBy { it.name }
        assertEquals(2, fams.getValue("Ktor").artifacts)
        assertEquals(listOf("1.13.0", "1.9.0"), fams.getValue("Compose Multiplatform").versions)
        assertEquals(listOf("MIT"), fams.getValue("org.new.thing").licences, "an unknown group is its own row, not hidden")
    }

    @Test
    fun thePageShowsTheLibrariesAndOpensALicenceText() {
        val h = UiHarness { LicencesPage(false, {}, loadText = { path -> File("src/commonMain/composeResources/$path").readText() }) }
        try {
            h.frames()
            for (name in listOf("Ktor", "Okio", "Room", "Kotlin", "SLF4J")) assertNotNull(h.findText(name), "$name is listed")
            assertNull(h.nodes().firstOrNull { n -> h.texts(n).any { it.startsWith("Apache License, Version 2.0") } }, "texts are closed at first")
            h.click(h.findText("Apache License 2.0")!!)
            assertNotNull(h.nodes().firstOrNull { n -> h.texts(n).any { it.contains("TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION") } })
        } finally { h.scene.close() }
    }

    @Test
    fun theAboutPageOpensThePrivacyStatementTheLicencesAndTheMailAppWithoutAnyPermission() {
        val host = TestHost()
        var licences = 0
        val h = UiHarness { AboutPage("0.2.0", false, {}, {}, { host.openUrl(SITE_URL) }, {}, { host.openUrl(PRIVACY_URL) }, { licences++ }, { host.openUrl(FEEDBACK_URL) }) }
        try {
            h.frames()
            h.click(h.findText("Licenties")!!)
            assertEquals(1, licences)
            h.click(h.findText("Privacyverklaring van ergo-buddy.nl")!!)
            h.click(h.findText("Feedback of een fout melden")!!)
            assertEquals(listOf("https://ergo-buddy.nl/privacy", "mailto:jospape@hotmail.com?subject=Ergo-Buddy"), host.opened)
            assertNull(h.findText("Geen mailapp gevonden. Mail naar jospape@hotmail.com."))
        } finally { h.scene.close() }
    }

    @Test
    fun withoutAMailAppThereIsAMessageWithTheAddress() {
        val host = TestHost().also { it.browserAvailable = false }
        val h = UiHarness { AboutPage("0.2.0", false, {}, {}, { false }, {}, { false }, {}, { host.openUrl(FEEDBACK_URL) }) }
        try {
            h.frames()
            h.click(h.findText("Feedback of een fout melden")!!)
            assertNotNull(h.findText("Geen mailapp gevonden. Mail naar jospape@hotmail.com."))
        } finally { h.scene.close() }
    }
}
