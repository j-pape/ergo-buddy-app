package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import nl.ergobuddy.account.AccountUiState
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.NavShell
import nl.ergobuddy.ui.app.OnboardingState
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.onboarding.OnboardingActions
import nl.ergobuddy.ui.onboarding.OnboardingScreen
import nl.ergobuddy.ui.settings.SettingsChips
import nl.ergobuddy.ui.account.AccountActions
import nl.ergobuddy.ui.account.AccountPage
import nl.ergobuddy.ui.app.LocalAccountAvailable
import nl.ergobuddy.ui.app.LocalAccountLinked
import nl.ergobuddy.ui.settings.PrivacyPage
import nl.ergobuddy.ui.settings.ProfilePage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What the app says about where the data is, for a linked and a not linked phone. The pictures are for approving the texts. */
class LinkedTextsTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "linked-texts")
    private val profile = UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 180, ftpW = 200, maxHr = 185, onboardingDone = true)

    @Composable
    private fun App(linked: Boolean, content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalAccountAvailable provides true, LocalAccountLinked provides linked, content = content)

    @Composable
    private fun Privacy(landscape: Boolean, wipe: Boolean = false, onStatement: () -> Boolean = { true }) =
        PrivacyPage(landscape, wipe, true, {}, {}, {}, {}, {}, {}, onStatement = onStatement)

    @Test fun aLinkedPhoneNeverSaysThatEverythingStaysOnIt() {
        val h = UiHarness { App(true) { Privacy(false) } }
        h.frames(10)
        assertNotNull(h.findText("Trainingen en favorieten"))
        assertNotNull(h.findText("Naam en persoonsgegevens"))
        assertNull(h.findText("Alle metingen en schema’s"))
        h.close()
        val unlinked = UiHarness { App(false) { Privacy(false) } }
        unlinked.frames(10)
        assertNotNull(unlinked.findText("Alle metingen en schema’s"))
        assertNull(unlinked.findText("Ook op ergo-buddy.nl"))
        unlinked.close()
    }

    @Test fun theStatementOfTheWebsiteOpensInTheBrowser() {
        val host = TestHost()
        val h = UiHarness { App(false) { AccountPage(AccountUiState(), AccountActions({}, {}, {}, {}, { host.openUrl(PRIVACY_URL) }), false, { 60 }, {}) } }
        h.frames(10)
        h.click(h.findText("Privacyverklaring van ergo-buddy.nl")!!)
        assertEquals(listOf("https://ergo-buddy.nl/privacy"), host.opened.toList())
        h.close()
    }

    /** A settings page as the app shows it. */
    @Composable
    private fun Shell(page: SettingsPage, content: @Composable (landscape: Boolean) -> Unit) = NavShell(NavItem.SETTINGS, {}) { landscape ->
        if (landscape) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { SettingsChips(page, {}); content(true) }
        else Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) { content(false) }
    }

    @Test fun pictures() {
        val linkedStatus = AccountStatus(AccountStatus.State.LINKED, "Sanne de Vries", true, 1_797_845_400_000)
        for (linked in listOf(false, true)) for (landscape in listOf(true, false)) {
            val state = if (linked) "gekoppeld" else "niet-gekoppeld"
            fun shot(name: String, page: SettingsPage, scroll: Int = 0, content: @Composable (Boolean) -> Unit) =
                ReferencePhone.shot(dir, "$name-$state", landscape, scroll = scroll) { App(linked) { Shell(page, content) } }
            shot("privacy", SettingsPage.PRIVACY) { Privacy(it) }
            shot("privacy-onder", SettingsPage.PRIVACY, scroll = 3) { Privacy(it) }
            // the footer is longer now: the end of the page at 200 % text
            if (!landscape) ReferencePhone.shot(dir, "privacy-onder-200-$state", false, fontScale = 2f, scroll = 12) { App(linked) { Shell(SettingsPage.PRIVACY) { Privacy(it) } } }
            shot("wissen", SettingsPage.PRIVACY) { Privacy(it, wipe = true) }
            shot("profiel", SettingsPage.PROFILE) { ProfilePage(profile, 2026, it, {}, {}, {}) }
            val account = if (linked) AccountUiState(linkedStatus) else AccountUiState()
            shot("account", SettingsPage.ACCOUNT) { AccountPage(account, AccountActions({}, {}, {}, {}), it, { 60 }, {}) }
            shot("account-onder", SettingsPage.ACCOUNT, scroll = 3) { AccountPage(account, AccountActions({}, {}, {}, {}), it, { 60 }, {}) }
        }
        for (landscape in listOf(true, false)) {
            ReferencePhone.shot(dir, "onboarding-welkom", landscape) {
                App(false) { OnboardingScreen(OnboardingState(), 2026, OnboardingActions()) }
            }
        }
    }
}
