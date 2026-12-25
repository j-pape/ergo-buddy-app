package nl.ergobuddy.ui

import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.Screen
import nl.ergobuddy.ui.app.SettingsPage
import kotlin.test.Test
import kotlin.test.assertEquals

/** Tapping the menu item of the tab you are on goes to the main screen of that tab, from every page and detail screen. */
class TabRetapTest : ViewModelTestBase() {
    private val host = TestHost()

    private fun model(): AppViewModel {
        runBlocking { host.data.profile.save(UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 184, ftpW = 200, createdAt = 1, onboardingDone = true)) }
        return track(AppViewModel(host.data, AppEnv(host)))
    }

    @Test fun everySettingsPageGoesBackToTheList() {
        val vm = model()
        for (page in SettingsPage.entries) {
            vm.openSettings(page)
            vm.open(NavItem.SETTINGS)
            assertEquals(Screen.Tab(NavItem.SETTINGS), vm.screen.value, page.name)
        }
    }

    @Test fun theDetailPagesOfSettingsToo() {
        val vm = model()
        vm.openLicences()
        vm.open(NavItem.SETTINGS)
        assertEquals(Screen.Tab(NavItem.SETTINGS), vm.screen.value)
        vm.openImport()
        vm.open(NavItem.SETTINGS)
        assertEquals(Screen.Tab(NavItem.SETTINGS), vm.screen.value)
    }

    @Test fun comingFromAnotherTabItStartsAtTheListAsBefore() {
        val vm = model()
        vm.openSettings(SettingsPage.PROFILE)
        vm.open(NavItem.DASHBOARD)
        vm.open(NavItem.SETTINGS)
        assertEquals(Screen.Tab(NavItem.SETTINGS), vm.screen.value)
    }

    @Test fun theOtherTabsGoBackToTheirMainScreenFromTheirDetails() {
        val vm = model()
        vm.openWorkoutDetail("duur-45")
        assertEquals(Screen.Tab(NavItem.WORKOUTS, null, "duur-45"), vm.screen.value)
        vm.open(NavItem.WORKOUTS)
        assertEquals(Screen.Tab(NavItem.WORKOUTS), vm.screen.value)
        vm.openSession(7)
        assertEquals(NavItem.HISTORY, (vm.screen.value as Screen.Tab).item)
        vm.open(NavItem.HISTORY)
        assertEquals(Screen.Tab(NavItem.HISTORY), vm.screen.value)
        vm.open(NavItem.SCHEMA)
        vm.open(NavItem.SCHEMA)
        assertEquals(Screen.Tab(NavItem.SCHEMA), vm.screen.value)
    }

    @Test fun turningThePhoneKeepsThePage() {
        val vm = model()
        vm.openSettings(SettingsPage.PRIVACY)
        // the screens of both orientations are built from the same state; a turn does not call open()
        for (landscape in listOf(false, true, false)) {
            val h = UiHarness(width = if (landscape) 2400 else 1200, height = if (landscape) 1200 else 2400) { nl.ergobuddy.ui.AppContent(vm, host) }
            h.frames(10)
            h.close()
            assertEquals(Screen.Tab(NavItem.SETTINGS, SettingsPage.PRIVACY), vm.screen.value)
        }
    }
}
