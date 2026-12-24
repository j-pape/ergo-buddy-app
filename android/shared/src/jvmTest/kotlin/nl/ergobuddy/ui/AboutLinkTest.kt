package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import nl.ergobuddy.ui.theme.ErgoTheme
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.settings.AboutPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class AboutLinkTest : ViewModelTestBase() {
    private val disclosure = "De stem van de coach is door AI gemaakt, het is geen echte persoon."

    @Test
    fun theSiteRowOpensExactlyTheOwnersSiteThroughTheHost() {
        val host = TestHost()
        val h = UiHarness { AboutPage("0.1.0", false, {}, {}, { host.openUrl(SITE_URL) }, {}) }
        try {
            h.frames()
            assertNotNull(h.findText("Jos Pape"), "the maker is named")
            h.click(h.findText("jospape.nl")!!)
            assertEquals(listOf("https://jospape.nl"), host.opened)
            assertNull(h.findText("Geen browser gevonden om de website te openen."))
        } finally { h.scene.close() }
    }

    /** On the reference phone inside the app shell (menu, settings chips, system bars): the line is on screen without scrolling. */
    @Test
    fun theSyntheticVoiceIsDisclosedWithoutScrollingOnThePhone() {
        for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 1.15f)) {
            val host = TestHost()
            runBlocking { host.data.profile.save(UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, createdAt = 1, onboardingDone = true)) }
            val vm = track(AppViewModel(host.data, AppEnv(host)))
            runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
            vm.openSettings(SettingsPage.ABOUT)
            val (w, h) = if (landscape) ReferencePhone.LONG to ReferencePhone.SHORT else ReferencePhone.SHORT to ReferencePhone.LONG
            val scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, fontScale)) {
                ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) { AppContent(vm, host) } }
            }
            try {
                scene.settle()
                val nodes = ArrayList<SemanticsNode>()
                fun walk(n: SemanticsNode) { nodes += n; n.children.forEach(::walk) }
                scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
                val where = "landscape=$landscape font=$fontScale"
                val line = nodes.firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == disclosure } == true }
                assertNotNull(line, "the disclosure is on the About page ($where)")
                // boundsInRoot is cut off at the edge of the scrolling page, so a line below the fold is lower than its own size
                assertTrue(line.boundsInRoot.height >= line.size.height, "below the fold ($where): ${line.boundsInRoot} of ${line.size}")
            } finally { scene.close() }
        }
    }

    @Test
    fun withoutABrowserThereIsAMessageAndNoCrash() {
        val host = TestHost().also { it.browserAvailable = false }
        val h = UiHarness { AboutPage("0.1.0", false, {}, {}, { host.openUrl(SITE_URL) }, {}) }
        try {
            h.frames()
            h.click(h.findText("jospape.nl")!!)
            assertNotNull(h.findText("Geen browser gevonden om de website te openen."))
        } finally { h.scene.close() }
    }
}
