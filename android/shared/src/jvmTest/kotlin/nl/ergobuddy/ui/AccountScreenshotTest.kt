package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.storage.DeviceEntity
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.onboarding.ProfileDraft
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the onboarding and settings screens headless (Compose Desktop) in landscape (2400x1080) and portrait (1080x2400) at density 2, i.e. the
 * CSS pixels of the designs. PNGs go to `ergobuddy.screenshotDir/phase-2b`.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class AccountScreenshotTest : ViewModelTestBase() {
    // many full-screen renders; on a busy machine they take more than the default 90 s
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "phase-2b").apply { mkdirs() }





    private val sanne = UserProfile(
        name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, createdAt = 1, onboardingDone = true,
    )

    private val sanneDraft = ProfileDraft(name = "Sanne", birthYear = "1986", sex = Sex.VROUW, weightKg = "78", maxHr = "185", restHr = "52", ftp = "200", ftpKnown = true)

    private fun render(name: String, landscape: Boolean, host: TestHost, vm: AppViewModel) {
        val (w, h) = if (landscape) 2400 to 1080 else 1080 to 2400
        val scene = ImageComposeScene(w, h, Density(2f)) { ErgoTheme(1f) { AppContent(vm, host) } }
        try {
            val nanos = scene.settle()
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name${if (landscape) "" else "-staand"}.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, "$name rendered ${bytes.size} bytes")
        } finally {
            scene.close()
        }
        ReferencePhone.shot(ReferencePhone.dir, name, landscape) { AppContent(vm, host) }
    }

    private fun both(name: String, profile: UserProfile? = sanne, devices: List<DeviceEntity> = emptyList(), setup: (AppViewModel) -> Unit) {
        for (landscape in listOf(true, false)) {
            val host = TestHost()
            runBlocking {
                profile?.let { host.data.profile.save(it) }
                devices.forEach { host.data.devices.save(it) }
            }
            val vm = track(AppViewModel(host.data, AppEnv(host)))
            runBlocking { while (vm.profile.value.let { it is nl.ergobuddy.ui.app.ProfileLoad.Loading }) Thread.sleep(20) }
            setup(vm)
            render(name, landscape, host, vm)
        }
    }

    private fun onboarding(name: String, step: OnboardingStep, draft: ProfileDraft = sanneDraft) = both(name, profile = null) { vm ->
        vm.onboardingDraft { draft }
        while (vm.onboarding.value.step != step) vm.onboardingNext()
    }

    @Test fun onboardingScreens() {
        onboarding("01-welkom", OnboardingStep.WELCOME)
        onboarding("02-profiel-over-jou", OnboardingStep.ABOUT)
        onboarding("03-profiel-hartslag", OnboardingStep.HEART)
        onboarding("04-profiel-vermogen", OnboardingStep.POWER)
        onboarding("04b-profiel-vermogen-overgeslagen", OnboardingStep.POWER, sanneDraft.copy(ftpKnown = false, ftp = ""))
        onboarding("05-apparaat-koppelen", OnboardingStep.DEVICES)
        onboarding("06-klaar", OnboardingStep.DONE, sanneDraft.copy(ftpKnown = false, ftp = ""))
    }

    @Test fun settingsScreens() {
        val withFtp = sanne.copy(ftpW = 200, ftpTestedAt = 1_794_000_000_000L)
        both("14-profiel", sanne) { it.openSettings(SettingsPage.PROFILE) }
        both("14b-profiel-met-ftp", withFtp) { it.openSettings(SettingsPage.PROFILE) }
        both("14a-instellingen-lijst", sanne) { it.openSettings(null) }
        both("15-zones", withFtp) { it.openSettings(SettingsPage.ZONES) }
        both("16-apparaten", sanne) { it.openSettings(SettingsPage.DEVICES) }
        both("17-privacy-data", sanne) { it.openSettings(SettingsPage.PRIVACY) }
        both("17b-gegevens-wissen-dialoog", sanne) { it.openSettings(SettingsPage.PRIVACY); it.askWipe(true) }
        both("18-over", sanne) { it.openSettings(SettingsPage.ABOUT) }
        both("07-dashboard-placeholder", sanne) { it.open(NavItem.DASHBOARD) }
    }
}
