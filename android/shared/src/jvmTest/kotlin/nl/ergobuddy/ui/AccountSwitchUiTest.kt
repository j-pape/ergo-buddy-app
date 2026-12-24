package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.LocalAccountAvailable
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.app.settingsPages
import nl.ergobuddy.ui.settings.SettingsChips
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Account entry of the settings is only there in a build with the account feature, that is when the host has an account. */
class AccountSwitchUiTest : ViewModelTestBase() {
    private fun settings(host: TestHost): UiHarness {
        runBlocking { host.data.profile.save(UserProfile(name = "Jan", birthYear = 1980, weightKg = 80.0, heightCm = 180, onboardingDone = true)) }
        val vm = track(AppViewModel(host.data, AppEnv(host)))
        vm.openSettings(null)
        return UiHarness { AppContent(vm, host) }.also { it.frames(40) }
    }

    @Test fun withoutTheAccountFeatureThereIsNoAccountEntry() {
        assertFalse(SettingsPage.ACCOUNT in settingsPages(accountAvailable = false))
        val h = settings(TestHost())
        assertNotNull(h.findText("Privacy & data"), "the settings list is shown")
        assertNull(h.findText("Account koppelen"))
        h.close()
    }

    /** In landscape the pages are chips above the content. */
    @Test fun theChipsFollowTheSwitchToo() {
        for (available in listOf(false, true)) {
            val h = UiHarness { CompositionLocalProvider(LocalAccountAvailable provides available) { SettingsChips(SettingsPage.PROFILE, {}) } }
            h.frames(40)
            assertNotNull(h.findText("Privacy & data"))
            assertEquals(available, h.findText("Account koppelen") != null)
            h.close()
        }
    }

    @Test fun withItTheEntryIsThere() {
        assertEquals(SettingsPage.entries, settingsPages(accountAvailable = true))
        val host = TestHost()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        trackScope(scope)
        val api = HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
        host.account = AccountController(host.data, api, DeviceInfo("test", "android", "1"), host::nowMs, scope)
        val h = settings(host)
        assertTrue(h.findText("Account koppelen") != null)
        h.close()
    }
}
