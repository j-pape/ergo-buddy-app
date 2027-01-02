package nl.ergobuddy.language

import androidx.compose.ui.ExperimentalComposeUiApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.language.LanguageChoice
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanCatalog
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.storage.toStored
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.AppContent
import nl.ergobuddy.ui.TestHost
import nl.ergobuddy.ui.UiHarness
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.Screen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The update from 0.7.4, the last version that was Dutch only: such an installation has a profile, sessions and a plan, and no stored language. It must
 * stay Dutch on any phone and keep its data, whatever is chosen afterwards.
 */
@OptIn(ExperimentalComposeUiApi::class)
class UpgradeFrom074Test : ViewModelTestBase() {
    private val profile = UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 180, ftpW = 200, createdAt = 1, onboardingDone = true)

    /** The data folder as 0.7.4 leaves it. */
    private fun installationOf074(phone: String): TestHost = TestHost().also { host ->
        host.phoneLanguageTag = phone
        runBlocking {
            host.data.profile.save(profile)
            host.data.sessions.save(
                SessionRecord("duurtraining-3x10", "Duurtraining 3×10", host.now - 3_600_000, 2400, 8500, 180, 150, 125, 24, 80, 200, false, true, null, emptyList(), emptyList()),
            )
            val plan = PlanProgress(PlanCatalog.forFtp(200)).start(PlanRequest(PlanGoal.FASTER_2K, 8, 3, 45, Level.ONCE_OR_TWICE, 20_801, listOf(1, 4, 6)), ftpW = 200)
            host.data.plans.save(plan.toStored(1))
        }
    }

    private fun start(host: TestHost): AppViewModel = track(AppViewModel(host.data, AppEnv(host), host.devices)).also { vm ->
        runBlocking { withTimeout(10_000) { vm.languageChoice.first { it != null }; vm.profile.first { it != ProfileLoad.Loading } } }
    }

    private fun export(host: TestHost) = runBlocking { host.data.exportJson(host.now, "0.8.0") }

    @Test
    fun anExistingRowerStaysDutchAndKeepsEverythingInEveryLanguage() {
        for (phone in listOf("nl-NL", "en-US", "de-DE")) {
            val host = installationOf074(phone)
            assertNull(host.data.languageMarker())
            val before = export(host)
            assertTrue("Sanne" in before && "Duurtraining 3×10" in before)

            val vm = start(host)
            assertEquals(LanguageChoice.DUTCH, vm.languageChoice.value, phone)
            assertEquals(Language.DUTCH, vm.language.value, phone)
            assertEquals("Sanne", (vm.profile.value as ProfileLoad.Loaded).profile.name)
            assertEquals(before, export(host), "the first start changes nothing ($phone)")

            vm.setLanguage(LanguageChoice.ENGLISH)
            assertEquals(Language.ENGLISH, vm.language.value)
            assertEquals(before, export(host), "stored and exported data stay as they were in English ($phone)")
            vm.setLanguage(LanguageChoice.DUTCH)
            assertEquals(Language.DUTCH, vm.language.value)
            assertEquals(before, export(host))
            assertEquals(Language.DUTCH, start(host).language.value, "and after a restart")
        }
    }

    @Test
    fun theLanguageCannotBeChangedFromAWorkout() {
        val host = installationOf074("en-GB")
        val vm = start(host)
        vm.setLanguage(LanguageChoice.ENGLISH)
        vm.startWorkout(null)
        assertTrue(vm.screen.value is Screen.Workout, "${vm.screen.value}")
        val ui = UiHarness(width = 2400, height = 1100) { AppContent(vm, host) }
        try {
            ui.frames()
            for (text in listOf("Settings", "Language", "Instellingen", "Taal", "Nederlands")) assertNull(ui.findText(text), text)
        } finally { ui.close() }
    }
}
