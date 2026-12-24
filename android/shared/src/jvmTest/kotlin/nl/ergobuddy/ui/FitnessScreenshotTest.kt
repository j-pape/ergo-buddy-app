package nl.ergobuddy.ui

import kotlinx.coroutines.runBlocking
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import kotlin.test.Test
import kotlin.test.assertTrue

/** The fitness screens (designs 17-21) on the reference phone, through the whole app and with data as it would be stored. */
class FitnessScreenshotTest : ViewModelTestBase() {

    private fun shots(name: String, waitSuggestion: Boolean, tab: Boolean, planned: Boolean = false, data: TestHost.() -> Unit) {
        for (landscape in listOf(false, true)) {
            val host = TestHost()
            runBlocking { host.data.profile.save(fitnessProfile) }
            host.data()
            val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
            fun await(condition: () -> Boolean) = runBlocking {
                var tries = 0
                while (!condition()) { check(++tries < 500) { "timeout: $name ${vm.fitness.state.value}" }; Thread.sleep(20) }
            }
            await { vm.fitness.state.value.loaded && (!waitSuggestion || vm.fitness.state.value.suggestion != null) }
            if (planned) { vm.fitness.planTest(); await { vm.fitness.state.value.testPlanned } }
            if (tab) { vm.open(NavItem.HISTORY); vm.fitness.selectHistoryTab(1) }
            ReferencePhone.shot(ReferencePhone.dir, name, landscape) { AppContent(vm, host) }
            assertTrue(vm.fitness.state.value.loaded)
        }
    }

    @Test
    fun theMessageUpAndDown() {
        shots("conditie-bericht-omhoog", waitSuggestion = true, tab = false) { history(laterHeart = 130) }
        shots("conditie-bericht-omlaag", waitSuggestion = true, tab = false) { history(laterHeart = 152) }
    }

    @Test
    fun theTrendWithData() {
        shots("conditie-trend", waitSuggestion = false, tab = true) { history(laterHeart = 139) }
        shots("conditie-test-gepland", waitSuggestion = false, tab = true, planned = true) { history(laterHeart = 139) }
    }

    @Test
    fun theHonestStates() {
        shots("conditie-leeg", waitSuggestion = false, tab = true) {}
        shots("conditie-begin", waitSuggestion = false, tab = true) {
            row(10.0, source = null)
            row(6.0, workMin = 37, name = "Lange duur", source = null)
            row(2.0, heart = 118, source = null)
        }
        shots("conditie-oud", waitSuggestion = false, tab = true) {
            listOf(80, 77, 73, 70, 66).forEach { row(it.toDouble()) }
        }
        shots("dashboard-test-gepland", waitSuggestion = false, tab = false, planned = true) { row(10.0) }
    }
}
