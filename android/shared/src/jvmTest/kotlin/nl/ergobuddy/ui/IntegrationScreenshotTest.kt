package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.device.DeviceConnection
import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.device.KnownDevice
import nl.ergobuddy.device.NoDeviceManager
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.storage.DeviceEntity
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.onboarding.ProfileDraft
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

private class FakeDevices(
    scan: ErgConnState,
    results: List<ScannedDevice>,
    conns: Map<String, DeviceConnection>,
) : DeviceManager by NoDeviceManager() {
    override val scanState: StateFlow<ErgConnState> = MutableStateFlow(scan)
    override val scanResults: StateFlow<List<ScannedDevice>> = MutableStateFlow(results)
    override val connections: StateFlow<Map<String, DeviceConnection>> = MutableStateFlow(conns)
}

/** Device screens (05, 16) and the workout detail with device chips, with a fake Bluetooth layer in realistic states. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class IntegrationScreenshotTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "phase-2e").apply { mkdirs() }





    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)
    private val rower = ScannedDevice("00:A0:C6:01", "WaterRower S4", BleDeviceKind.FTMS_ROWER, -48)
    private val strap = ScannedDevice("00:A0:C6:02", "Polar H10 7E2A1C", BleDeviceKind.HEART_RATE, -57)
    private val pm5 = ScannedDevice("00:A0:C6:03", "PM5 432810", BleDeviceKind.PM5, -71)

    private fun devices() = FakeDevices(
        ErgConnState.Scanning, listOf(rower, strap, pm5),
        mapOf(
            rower.address to DeviceConnection(rower.address, "WaterRower S4", BleDeviceKind.FTMS_ROWER, ErgConnState.Connected("WaterRower S4")),
            strap.address to DeviceConnection(strap.address, "Polar H10 7E2A1C", BleDeviceKind.HEART_RATE, ErgConnState.Connecting),
        ),
    )

    private fun shot(name: String, landscape: Boolean, host: TestHost, vm: AppViewModel) {
        val (w, h) = if (landscape) 2400 to 1080 else 1080 to 2400
        val scene = ImageComposeScene(w, h, Density(2f)) { ErgoTheme(1f) { AppContent(vm, host) } }
        try {
            val nanos = scene.settle()
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name${if (landscape) "" else "-staand"}.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000)
        } finally { scene.close() }
        ReferencePhone.shot(ReferencePhone.dir, name, landscape) { AppContent(vm, host) }
    }

    private fun both(name: String, profile: UserProfile?, setup: (AppViewModel) -> Unit) {
        for (landscape in listOf(true, false)) {
            val host = TestHost(devices = devices())
            runBlocking {
                profile?.let { host.data.profile.save(it) }
                host.data.devices.save(DeviceEntity(rower.address, "WaterRower S4", BleDeviceKind.FTMS_ROWER.name, 100))
                host.data.devices.save(DeviceEntity("00:A0:C6:09", "Polar H10 oud", BleDeviceKind.HEART_RATE.name, 50))
            }
            val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
            runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
            setup(vm)
            shot(name, landscape, host, vm)
        }
    }

    @Test fun deviceScreens() {
        both("05-apparaat-koppelen", null) { vm ->
            vm.onboardingDraft { ProfileDraft(name = "Sanne", birthYear = "1986", weightKg = "78", maxHr = "185", restHr = "52", ftpKnown = false) }
            while (vm.onboarding.value.step != OnboardingStep.DEVICES) vm.onboardingNext()
        }
        both("16-apparaten", sanne) { it.openSettings(SettingsPage.DEVICES) }
        both("10c-workout-detail-apparaten", sanne) { it.openWorkoutDetail("drempel-3x8") }
    }
}
