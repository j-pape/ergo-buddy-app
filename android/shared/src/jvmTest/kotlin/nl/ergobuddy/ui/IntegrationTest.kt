package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.device.ChipLabel
import nl.ergobuddy.device.DeviceChip
import nl.ergobuddy.device.DeviceConnection
import nl.ergobuddy.device.KnownDevice
import nl.ergobuddy.device.RepositoryDeviceStore
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.device.deviceChips
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.Screen
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.app.backTarget
import nl.ergobuddy.ui.devices.RowStatus
import nl.ergobuddy.ui.devices.buildDeviceRows
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeErg(override val kind: ErgDeviceKind = ErgDeviceKind.FTMS_ROWER) : ErgometerSource {
    val st = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val state: StateFlow<ErgConnState> = st.asStateFlow()
    override val capabilities: StateFlow<ErgCapabilities> = MutableStateFlow(ErgCapabilities.of(kind))
    override val events = emptyFlow<ErgEvent>()
    var connects = 0
    var disconnects = 0
    override fun connect() { connects++; st.value = ErgConnState.Connecting }
    override fun disconnect() { disconnects++; st.value = ErgConnState.Idle }
}

class BackAndRowsTest : ViewModelTestBase() {
    @Test fun backGoesToThePreviousScreen() {
        assertNull(backTarget(Screen.Tab(NavItem.DASHBOARD), true))
        assertEquals(Screen.Tab(NavItem.DASHBOARD), backTarget(Screen.Tab(NavItem.HISTORY), false))
        assertEquals(Screen.Tab(NavItem.WORKOUTS), backTarget(Screen.Tab(NavItem.WORKOUTS, null, "duur-45"), true))
        assertEquals(Screen.Tab(NavItem.HISTORY), backTarget(Screen.Tab(NavItem.HISTORY, null, "3"), false))
        assertEquals(Screen.Tab(NavItem.SETTINGS), backTarget(Screen.Tab(NavItem.SETTINGS, SettingsPage.ZONES), false), "portrait: back to the settings list")
        assertEquals(Screen.Tab(NavItem.DASHBOARD), backTarget(Screen.Tab(NavItem.SETTINGS, SettingsPage.ZONES), true), "landscape has no list")
        assertEquals(Screen.Tab(NavItem.DASHBOARD), backTarget(Screen.Tab(NavItem.SETTINGS), false))
        assertEquals(Screen.Tab(NavItem.SCHEMA), backTarget(Screen.Wizard(changing = true), true))
        assertEquals(Screen.Tab(NavItem.DASHBOARD), backTarget(Screen.Wizard(), true))
        assertNull(backTarget(Screen.Workout(1, null), true), "the workout screen asks for the stop confirmation itself")
    }

    private val rower = ScannedDevice("AA:01", "S4 Comms", BleDeviceKind.FTMS_ROWER, -50)
    private val strap = ScannedDevice("AA:02", "Polar H10", BleDeviceKind.HEART_RATE, -60)
    private val other = ScannedDevice("AA:03", null, BleDeviceKind.PM5, -80)

    @Test fun rowsAreOrderedConnectedFirstAndMergeKnownWithScanned() {
        val known = listOf(KnownDevice("AA:01", "WaterRower", BleDeviceKind.FTMS_ROWER, 5), KnownDevice("AA:09", "Oude band", BleDeviceKind.HEART_RATE, 1))
        val conns = mapOf("AA:02" to DeviceConnection("AA:02", "Polar H10", BleDeviceKind.HEART_RATE, ErgConnState.Connected("Polar H10")))
        val rows = buildDeviceRows(conns, known, listOf(rower, strap, other))
        assertEquals(listOf("AA:02", "AA:01", "AA:03", "AA:09"), rows.map { it.address })
        assertEquals(listOf(RowStatus.CONNECTED, RowStatus.NEARBY, RowStatus.NEARBY, RowStatus.KNOWN), rows.map { it.status })
        assertEquals("WaterRower", rows[1].name, "the remembered name wins")
        assertEquals("AA:03", rows[2].name, "an unnamed device shows its address")
        assertTrue(rows[1].remembered && !rows[2].remembered)
    }

    @Test fun connectionStatesMapToRowStatus() {
        fun status(s: ErgConnState) = buildDeviceRows(mapOf("AA:01" to DeviceConnection("AA:01", "x", BleDeviceKind.FTMS_ROWER, s)), emptyList(), listOf(rower)).single().status
        assertEquals(RowStatus.CONNECTING, status(ErgConnState.Connecting))
        assertEquals(RowStatus.CONNECTING, status(ErgConnState.Reconnecting(1, 5)))
        assertEquals(RowStatus.LOST, status(ErgConnState.Lost("weg")))
        assertEquals(RowStatus.LOST, status(ErgConnState.Failed("mis")))
        assertEquals(RowStatus.CONNECTED, status(ErgConnState.Connected("x")))
    }

    @Test fun aConnectionWithoutScanOrStoreStillShows() {
        val rows = buildDeviceRows(mapOf("AA:07" to DeviceConnection("AA:07", "PM5 432810", BleDeviceKind.PM5, ErgConnState.Connecting)), emptyList(), emptyList())
        assertEquals("PM5 432810", rows.single().name)
    }

    @Test fun chipsFollowTheSourceSelection() {
        val k = KnownDevice("AA:01", "WaterRower", BleDeviceKind.FTMS_ROWER, 5)
        val h = KnownDevice("AA:02", "Polar", BleDeviceKind.HEART_RATE, 4)
        assertEquals(listOf(DeviceChip(ChipLabel.DEMO, true)), deviceChips(emptyMap(), emptyList()))
        assertEquals(listOf(DeviceChip(ChipLabel.DEMO, true)), deviceChips(emptyMap(), listOf(h)), "a strap alone does not leave the demo")
        assertEquals(listOf(DeviceChip(ChipLabel.WATERROWER, false), DeviceChip(ChipLabel.STRAP, false)), deviceChips(emptyMap(), listOf(k, h)))
        val conns = mapOf(
            "AA:03" to DeviceConnection("AA:03", "PM5", BleDeviceKind.PM5, ErgConnState.Connected("PM5")),
            "AA:02" to DeviceConnection("AA:02", "Polar", BleDeviceKind.HEART_RATE, ErgConnState.Connecting),
        )
        assertEquals(listOf(DeviceChip(ChipLabel.PM5, true), DeviceChip(ChipLabel.STRAP, false)), deviceChips(conns, listOf(k, h)))
    }

    @Test fun theDeviceStoreRoundTripsThroughTheDatabase() = runBlocking {
        val host = TestHost()
        val store = RepositoryDeviceStore(host.data.devices)
        store.save(KnownDevice("AA:01", "WaterRower", BleDeviceKind.FTMS_ROWER, 10))
        store.save(KnownDevice("AA:02", "Polar", BleDeviceKind.HEART_RATE, 20))
        store.save(KnownDevice("AA:01", "WaterRower S4", BleDeviceKind.FTMS_ROWER, 30))
        assertEquals(listOf("AA:01" to "WaterRower S4", "AA:02" to "Polar"), store.all().map { it.address to it.name })
        store.forget("AA:01")
        assertEquals(listOf("AA:02"), store.all().map { it.address })
        host.data.devices.save(nl.ergobuddy.storage.DeviceEntity("AA:99", "oud formaat", "ERGOMETER", 1))
        assertEquals(listOf("AA:02"), store.all().map { it.address }, "rows with an unknown kind (older test data) are ignored")
        Unit
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutDeviceFlowTest : ViewModelTestBase() {

    private class FailingSink : SessionSink { override suspend fun save(record: SessionRecord): Long = error("disk full") }

    @Test fun aDeviceThatIsNotFoundShowsTheBannerAndRetryRestartsTheSearch() = runTest {
        useTestMain()
        val erg = FakeErg()
        val vm = track(WorkoutViewModel(DemoWorkouts.pyramid, SilentSpeaker, sourcesProvider = { WorkoutSources(erg, null, null) }, notFoundAfterMs = 10_000))
        try {
            advanceTimeBy(9_000)
            assertFalse(vm.notFound.value)
            advanceTimeBy(2_000)
            assertTrue(vm.notFound.value, "not connected after 10 s")
            assertEquals(1, erg.connects)
            vm.retrySearch()
            assertFalse(vm.notFound.value)
            assertEquals(2, erg.connects)
            advanceTimeBy(11_000)
            assertTrue(vm.notFound.value, "and again after another 10 s")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun connectingInTimeNeverShowsTheBanner() = runTest {
        useTestMain()
        val erg = FakeErg()
        val vm = track(WorkoutViewModel(DemoWorkouts.pyramid, SilentSpeaker, sourcesProvider = { WorkoutSources(erg, null, null) }, notFoundAfterMs = 10_000))
        try {
            advanceTimeBy(5_000)
            erg.st.value = ErgConnState.Connected("S4")
            advanceTimeBy(20_000)
            assertFalse(vm.notFound.value)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun useDemoSwitchesToTheSimulatedRower() = runTest {
        useTestMain()
        val erg = FakeErg()
        val vm = track(WorkoutViewModel(
            DemoWorkouts.pyramid, SilentSpeaker, sourcesProvider = { WorkoutSources(erg, null, null) }, notFoundAfterMs = 1_000,
            demoFactory = { DemoErgometerSource(it, timeScale = 20.0) },
        ))
        try {
            advanceTimeBy(1_500)
            assertTrue(vm.notFound.value)
            vm.useDemo()
            assertFalse(vm.notFound.value)
            assertEquals(1, erg.disconnects)
            advanceTimeBy(3_500)
            assertEquals(nl.ergobuddy.core.workout.RunStatus.RUNNING, vm.ui.value.engine.status)
            assertEquals(nl.ergobuddy.ui.workout.ErgLabel.DEMO, vm.ui.value.ergLabel)
            assertTrue(vm.debug.value.demoControls)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aFailedSaveIsReported() = runTest {
        useTestMain()
        val vm = track(WorkoutViewModel(DemoWorkouts.pyramid, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionSink = FailingSink()))
        try {
            advanceTimeBy(20_000)
            vm.confirmStop()
            advanceTimeBy(100)
            assertTrue(vm.saveFailed.value)
            assertTrue(vm.summary.value != null, "the summary still shows")
        } finally { vm.viewModelScope.cancel() }
    }
}
