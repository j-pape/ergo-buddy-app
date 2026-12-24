package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.device.DeviceConnection
import nl.ergobuddy.device.DeviceMatch
import nl.ergobuddy.device.KnownDevice
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.toDot
import nl.ergobuddy.ui.devices.RowStatus
import nl.ergobuddy.ui.devices.SEARCH_HINT_AFTER_MS
import nl.ergobuddy.ui.devices.SearchPhase
import nl.ergobuddy.ui.devices.buildDeviceRows
import nl.ergobuddy.ui.devices.searchPhase
import nl.ergobuddy.ui.devices.sectionsOf
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.device.NoDeviceManager
import nl.ergobuddy.storage.DeviceEntity
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.SettingsPage
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The device search: its phases, the merge with devices known to the phone, matching a remembered strap by name, and screenshots of every state. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class DeviceSearchTest : ViewModelTestBase() {
    private companion object {
        const val STEP_MS = 250L
    }

    private val rower = ScannedDevice("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, -52)
    private val strap = ScannedDevice("BB:02", "HRM600:123456", BleDeviceKind.HEART_RATE, -60)

    // ---- phases

    @Test
    fun searchPhases() {
        fun phase(scan: ErgConnState, missing: Boolean = false, elapsed: Long = 0, found: Int = 0, done: Boolean = false) = searchPhase(scan, missing, elapsed, found, done)
        assertEquals(SearchPhase.IDLE, phase(ErgConnState.Idle))
        assertEquals(SearchPhase.SEARCHING, phase(ErgConnState.Scanning, elapsed = 3_000))
        assertEquals(SearchPhase.SEARCHING, phase(ErgConnState.Scanning, elapsed = SEARCH_HINT_AFTER_MS - 1))
        assertEquals(SearchPhase.SEARCHING_HINT, phase(ErgConnState.Scanning, elapsed = SEARCH_HINT_AFTER_MS))
        // the hint goes away as soon as something is found, the search goes on
        assertEquals(SearchPhase.SEARCHING, phase(ErgConnState.Scanning, elapsed = 20_000, found = 1))
        assertEquals(SearchPhase.DONE_FOUND, phase(ErgConnState.Idle, found = 2, done = true))
        assertEquals(SearchPhase.DONE_NOTHING, phase(ErgConnState.Idle, found = 0, done = true))
        assertEquals(SearchPhase.TOO_FREQUENT, phase(ErgConnState.ScanTooFrequent(12)))
        assertEquals(SearchPhase.BLUETOOTH_OFF, phase(ErgConnState.BluetoothOff))
        assertEquals(SearchPhase.NO_PERMISSION, phase(ErgConnState.Idle, missing = true))
        assertEquals(SearchPhase.NO_PERMISSION, phase(ErgConnState.NoPermission))
        assertEquals(SearchPhase.FAILED, phase(ErgConnState.Failed("x")))
        assertEquals(ConnectionDot.LOST, ErgConnState.ScanTooFrequent(5).toDot())
    }

    // ---- rows and sections

    @Test
    fun phoneKnownDevicesMergeWithoutDuplicates() {
        val bondedRower = ScannedDevice("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, ScannedDevice.NO_RSSI) // also in the scan
        val bondedStrap = ScannedDevice("CC:09", "HRM600:123456", BleDeviceKind.HEART_RATE, ScannedDevice.NO_RSSI) // the strap seen earlier under another address
        val bondedOther = ScannedDevice("DD:04", "PM5 4300", BleDeviceKind.PM5, ScannedDevice.NO_RSSI)
        val known = listOf(KnownDevice("BB:02", "HRM600:123456", BleDeviceKind.HEART_RATE, 10))
        val rows = buildDeviceRows(emptyMap(), known, listOf(rower), listOf(bondedRower, bondedStrap, bondedOther, bondedOther))
        assertEquals(listOf("AA:01", "BB:02", "DD:04"), rows.map { it.address }.sorted())
        assertEquals(RowStatus.PHONE_KNOWN, rows.single { it.address == "DD:04" }.status)
        assertEquals(RowStatus.NEARBY, rows.single { it.address == "AA:01" }.status)
        // a phone-known row can be connected through a KnownDevice
        assertEquals("DD:04", rows.single { it.address == "DD:04" }.known!!.address)
    }

    @Test
    fun sections() {
        val conns = mapOf("BB:02" to DeviceConnection("BB:02", "HRM600:123456", BleDeviceKind.HEART_RATE, ErgConnState.Connecting))
        val known = listOf(KnownDevice("BB:02", "HRM600:123456", BleDeviceKind.HEART_RATE, 10))
        val s = sectionsOf(buildDeviceRows(conns, known, listOf(rower, strap), listOf(ScannedDevice("DD:04", "PM5 4300", BleDeviceKind.PM5, ScannedDevice.NO_RSSI))))
        assertEquals(listOf("AA:01"), s.found.map { it.address })
        assertEquals(listOf("BB:02"), s.paired.map { it.address })
        assertEquals(listOf("DD:04"), s.phoneKnown.map { it.address })
        // no remembered or connected device: the paired section is empty (its heading is hidden)
        assertTrue(sectionsOf(buildDeviceRows(emptyMap(), emptyList(), listOf(rower))).paired.isEmpty())
    }

    @Test
    fun lostRowCarriesTheReason() {
        val conns = mapOf("AA:01" to DeviceConnection("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, ErgConnState.Failed("niet gevonden")))
        assertEquals("niet gevonden", buildDeviceRows(conns, emptyList(), listOf(rower)).single().detail)
    }

    // ---- finding a remembered device again

    @Test
    fun rememberedDeviceIsFoundByAddressOrByName() {
        val known = KnownDevice("OLD:01", "HRM600:123456", BleDeviceKind.HEART_RATE, 1)
        assertEquals(strap.copy(address = "OLD:01"), DeviceMatch.find(known, listOf(strap.copy(address = "OLD:01"))))
        // the strap now advertises with another (random) address: same name, same kind
        assertEquals(strap, DeviceMatch.find(known, listOf(rower, strap)))
        // another strap, or the same name but another kind, is not it
        assertNull(DeviceMatch.find(known, listOf(strap.copy(name = "HRM600:999999"))))
        assertNull(DeviceMatch.find(known, listOf(strap.copy(kind = BleDeviceKind.PM5))))
        assertNull(DeviceMatch.find(known, listOf(strap.copy(name = null))))
    }

    // ---- screenshots of every state, inside the normal app shell (background, margins, navigation), portrait and landscape

    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "fix-device-search").apply { mkdirs() }

    private class FakeDevices : DeviceManager by NoDeviceManager() {
        override val scanState = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
        override val scanResults = MutableStateFlow<List<ScannedDevice>>(emptyList())
        override val connections = MutableStateFlow<Map<String, DeviceConnection>>(emptyMap())
        var phoneKnown: List<ScannedDevice> = emptyList()
        var missing: List<String> = emptyList()
        override fun missingPermissions() = missing
        override fun phoneKnownDevices() = phoneKnown
    }

    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)

    private inner class Scenario(val scene: ImageComposeScene, val devices: FakeDevices, val landscape: Boolean, private val time: TestCoroutineScheduler) {
        private var nanos = 0L
        /** [ms] on the screen's own (virtual) clock: the search timer that brings the hint after 8 s runs on it, so nobody has to wait for it. */
        fun frames(ms: Long) {
            var left = ms
            while (left > 0) {
                time.advanceTimeBy(STEP_MS)
                time.runCurrent()
                scene.render(nanos).close()
                nanos += STEP_MS * 1_000_000
                left -= STEP_MS
                // the database answers from another thread
                Thread.sleep(10)
            }
        }
        fun snap(name: String) {
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name${if (landscape) "" else "-staand"}.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000)
        }
    }

    private fun scenario(rememberedStrap: Boolean = true, setup: (FakeDevices) -> Unit = {}, steps: Scenario.() -> Unit) {
        for (landscape in listOf(true, false)) {
            val devices = FakeDevices().also(setup)
            val host = TestHost(devices = devices)
            runBlocking {
                host.data.profile.save(sanne)
                if (rememberedStrap) host.data.devices.save(DeviceEntity("BB:02", "HRM600:123456", BleDeviceKind.HEART_RATE.name, 10))
            }
            val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
            try {
                runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
                vm.openSettings(SettingsPage.DEVICES)
                val (w, h) = if (landscape) 2400 to 1080 else 1080 to 2400
                val time = TestCoroutineScheduler()
                val scene = ImageComposeScene(w, h, Density(2f), coroutineContext = StandardTestDispatcher(time)) { ErgoTheme(1f) { AppContent(vm, host) } }
                try { Scenario(scene, devices, landscape, time).steps() } finally { scene.close() }
            } finally { vm.viewModelScope.cancel() }
        }
    }


    @Test
    fun screenshotsOfAllStates() {
        val strapConnected = DeviceConnection("BB:02", "HRM600:123456", BleDeviceKind.HEART_RATE, ErgConnState.Connected("HRM600:123456"))
        val bonded = ScannedDevice("DD:04", "PM5 430012345", BleDeviceKind.PM5, ScannedDevice.NO_RSSI)
        // searching, then the hint after 8 s, then devices appear while the search goes on
        scenario(setup = { it.scanState.value = ErgConnState.Scanning }) {
            frames(1_500); snap("1-zoeken")
            frames(8_000); snap("2-zoeken-hint")
            devices.connections.value = mapOf("BB:02" to strapConnected)
            devices.scanResults.value = listOf(rower, strap)
            frames(1_200); snap("3-gevonden")
        }
        // the search ends without a result
        scenario(setup = { it.scanState.value = ErgConnState.Scanning }) {
            frames(1_000)
            devices.scanState.value = ErgConnState.Idle
            frames(1_200); snap("5-niets-gevonden")
        }
        // connecting to a found rower, and the phone knows a PM5 as well
        scenario(rememberedStrap = false, setup = { it.phoneKnown = listOf(bonded); it.scanResults.value = listOf(rower, strap) }) {
            devices.connections.value = mapOf("AA:01" to DeviceConnection("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, ErgConnState.Connecting))
            frames(1_500); snap("4-verbinden")
        }
        scenario(setup = { it.scanState.value = ErgConnState.ScanTooFrequent(17) }) { frames(1_200); snap("6-te-vaak") }
        scenario(setup = { it.scanState.value = ErgConnState.BluetoothOff }) { frames(1_200); snap("7-bluetooth-uit") }
        scenario(setup = { it.scanState.value = ErgConnState.NoPermission; it.missing = listOf("android.permission.BLUETOOTH_SCAN") }) { frames(1_200); snap("8-geen-toestemming") }
        scenario(rememberedStrap = false, setup = { it.scanResults.value = listOf(rower) }) {
            devices.connections.value = mapOf("AA:01" to DeviceConnection("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, ErgConnState.Failed("Niet in de buurt gevonden. Zorg dat het apparaat aan staat en wakker is (roei een paar slagen) en probeer opnieuw.")))
            frames(1_200); snap("9-mislukt-verbinden")
        }
    }
}
