package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.PickedFile
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.Screen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A new phone or a reinstall: the export comes back from the first screen, without the introduction. */
class FirstInstallTest : ViewModelTestBase() {
    private val profile = UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 180, ftpW = 200, onboardingDone = true)

    private fun export(withProfile: Boolean): String = runBlocking {
        val old = TestHost()
        if (withProfile) old.data.profile.save(profile)
        old.data.favorites.set("duur-45", true, 1)
        old.data.exportJson(1, "0.2.0")
    }

    private class Phone(val host: TestHost, val vm: AppViewModel, val h: UiHarness) {
        fun click(text: String) {
            val end = System.currentTimeMillis() + 10_000
            while (h.findText(text) == null) { check(System.currentTimeMillis() < end) { Thread.getAllStackTraces().forEach { (t, st) -> if (st.any { "nl.ergobuddy" in it.className || "room" in it.className }) println("THREAD ${t.name}: " + st.take(18).joinToString(" | ")) }; "no \"$text\" on the screen, but: " + h.nodes().flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } } }; h.frames(4) }
            h.click(h.findText(text)!!)
        }
    }

    private fun phone(file: PickedFile?): Phone {
        val host = TestHost()
        host.importFile = file
        val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
        // a store of its own, as each activity has: the test scene would hand one harness the view models of the one before
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        trackCloseable(AutoCloseable { owner.viewModelStore.clear() })
        val h = UiHarness { CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { AppContent(vm, host) } }
        h.frames(20)
        return Phone(host, vm, h)
    }

    @Test fun anExportWithAProfileSkipsTheIntroduction() {
        val p = phone(PickedFile("ergo-buddy-2026-12-23.json", export(withProfile = true)))
        p.click("Ik heb een export")
        p.click("Kies bestand")
        p.click("Importeren")
        // the result stays on the screen, also though the profile is there now
        p.click("Klaar")
        p.h.frames(20)
        assertFalse(p.vm.onboarding.value.importing)
        assertEquals("Sanne", (p.vm.profile.value as ProfileLoad.Loaded).profile.name)
        assertEquals(Screen.Tab(NavItem.DASHBOARD), p.vm.screen.value)
        assertNull(p.h.findText("Aan de slag"))
        assertEquals(setOf("duur-45"), runBlocking { p.host.data.favorites.ids() })
        p.h.close()
    }

    @Test fun anExportWithoutAProfileLeadsBackToTheFirstScreen() {
        val p = phone(PickedFile("", export(withProfile = false)))
        p.click("Ik heb een export")
        p.click("Kies bestand")
        p.h.frames(10)
        assertNotNull(p.h.findText("Gekozen bestand"), "a file without a name gets a neutral one")
        p.click("Importeren")
        p.click("Klaar")
        p.h.frames(20)
        assertNotNull(p.h.findText("Aan de slag"))
        p.h.close()
    }

    /** To look at: the import as reached from the first screen, on the reference phone. */
    @Test fun picturesOfTheImport() {
        val host = TestHost()
        val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
        while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20)
        vm.onboardingImport(true)
        val dir = java.io.File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "first-install")
        for (landscape in listOf(true, false)) ReferencePhone.shot(dir, "import-vanaf-welkom", landscape) { AppContent(vm, host) }
    }

    @Test fun closingTheImportLeadsBack() {
        val p = phone(null)
        p.click("Ik heb een export")
        p.click("Terug")
        p.h.frames(10)
        assertNotNull(p.h.findText("Aan de slag"))
        p.h.close()
    }
}
