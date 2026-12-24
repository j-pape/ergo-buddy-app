package nl.ergobuddy.device

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.erg.ErgSample
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.erg.HeartRateCapabilities
import nl.ergobuddy.erg.HeartRateReading
import nl.ergobuddy.erg.HeartRateSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.ui.workout.ErgLabel
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class CoScan : ScanPort {
    override val state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val results = MutableStateFlow<List<ScannedDevice>>(emptyList())
    var starts = 0
    var stops = 0
    var refuse = false
    override fun start(timeoutMs: Long) { starts++; if (!refuse) state.value = ErgConnState.Scanning }
    override fun stop() { stops++; state.value = ErgConnState.Idle }
}

private class CoErg(val address: String, val autoConnect: Boolean, override val kind: ErgDeviceKind) : ErgometerSource {
    override val state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val capabilities: StateFlow<ErgCapabilities> = MutableStateFlow(ErgCapabilities.of(kind))
    val flow = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 64)
    override val events: Flow<ErgEvent> = flow
    var connects = 0
    var disconnected = false
    override fun connect() { connects++; if (state.value == ErgConnState.Idle) state.value = ErgConnState.Connecting }
    override fun disconnect() { disconnected = true; state.value = ErgConnState.Idle }
    fun up() { state.value = ErgConnState.Connected("dev") }
}

private class CoHr(val address: String, val autoConnect: Boolean) : HeartRateSource {
    override val state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val capabilities: StateFlow<HeartRateCapabilities> = MutableStateFlow(HeartRateCapabilities(true, false))
    override val readings: Flow<HeartRateReading> = MutableSharedFlow()
    var disconnected = false
    override fun connect() { if (state.value == ErgConnState.Idle) state.value = ErgConnState.Connecting }
    override fun disconnect() { disconnected = true; state.value = ErgConnState.Idle }
}

private class CoFactory : SourceFactory {
    val ergs = ArrayList<CoErg>()
    val hrs = ArrayList<CoHr>()
    override fun ergometer(address: String, name: String, kind: ErgDeviceKind, autoConnect: Boolean) = CoErg(address, autoConnect, kind).also { ergs += it }
    override fun heartRate(address: String, name: String, autoConnect: Boolean) = CoHr(address, autoConnect).also { hrs += it }
}

private class CoManager(val c: ConnectionCoordinator, val store: DeviceStore) : DeviceManager by NoDeviceManager() {
    override fun connect(device: ScannedDevice) = c.connectScanned(device)
    override fun connect(device: KnownDevice, giveUpAfterMs: Long?) = c.connectKnown(device, giveUpAfterMs)
    override fun disconnect(address: String) = c.disconnect(address)
    override fun stopScan() = c.stopScanUnlessResolving()
    override fun keepConnecting() = c.keepConnecting()
    override fun ergometerSource() = c.ergometerSource()
    override fun heartRateSource() = c.heartRateSource()
    override suspend fun knownDevices() = store.all()
}

/** The connection logic with the real asynchronous timing (virtual time): resolving a remembered device, roles, cancelling, give-up. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionCoordinatorTest : ViewModelTestBase() {

    private val rowerKnown = KnownDevice("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, 5)
    private val strapKnown = KnownDevice("OLD:07", "HRM600:123456", BleDeviceKind.HEART_RATE, 4)
    private val rowerSeen = ScannedDevice("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, -50)
    private val strapSeen = ScannedDevice("NEW:07", "HRM600:123456", BleDeviceKind.HEART_RATE, -60)

    private class Rig(scope: TestScope) {
        val scan = CoScan()
        val factory = CoFactory()
        val store = InMemoryDeviceStore()
        val coordinator = ConnectionCoordinator(scope.backgroundScope, scan, factory, store, { "niet gevonden" }, clock = { 99 }, resolveMs = 10_000)
        val manager = CoManager(coordinator, store)
    }

    @Test
    fun aRememberedDeviceHasASourceAtOnceAndNeverTurnsIntoTheDemo() = runTest {
        val r = Rig(this)
        r.store.save(rowerKnown)
        val sources = WorkoutSourceProvider(r.manager).create(backgroundScope, forceDemo = false)
        // the real asynchronous timing: the resolve scan has just started, nothing is found yet
        assertNull(sources.demo)
        assertEquals(ErgDeviceKind.FTMS_ROWER, sources.ergometer.kind)
        assertEquals(ErgConnState.Connecting, sources.ergometer.state.value)
        assertEquals(1, r.scan.starts)
        assertTrue(r.factory.ergs.isEmpty())
        // the rower wakes up 3 s later: the real source is attached behind the same object and its events arrive through it
        val events = ArrayList<ErgEvent>()
        val job = launchCollect(sources.ergometer.events, events)
        advanceTimeBy(3_000)
        r.scan.results.value = listOf(rowerSeen)
        runCurrent()
        val real = r.factory.ergs.single()
        assertFalse(real.autoConnect)
        real.up()
        runCurrent()
        assertEquals(ErgConnState.Connected("dev"), sources.ergometer.state.value)
        real.flow.tryEmit(ErgEvent.Sample(ErgSample(phoneNanos = 1)))
        runCurrent()
        assertEquals(1, events.size)
        job.cancel()
    }

    private fun TestScope.launchCollect(flow: Flow<ErgEvent>, into: MutableList<ErgEvent>) = backgroundScope.launchUndispatched { flow.collect { into.add(it) } }

    @Test
    fun notSeenWithinTenSecondsConnectsWithAutoConnect() = runTest {
        val r = Rig(this)
        r.store.save(rowerKnown)
        WorkoutSourceProvider(r.manager).create(backgroundScope, forceDemo = false)
        advanceTimeBy(9_999)
        assertTrue(r.factory.ergs.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertTrue(r.factory.ergs.single().autoConnect)
        assertEquals("AA:01", r.factory.ergs.single().address)
    }

    @Test
    fun theWorkoutBannerStillComesAfterTenSecondsOnARealDevice() = runTest {
        useTestMain()
        val r = Rig(this)
        r.store.save(rowerKnown)
        val workout = Workout("w", listOf(Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(600), Target.Power(100, 140))))
        val provider = WorkoutSourceProvider(r.manager)
        val vm = track(WorkoutViewModel(workout, SilentSpeaker, sourcesProvider = { scope -> provider.create(scope, false) }))
        try {
            advanceTimeBy(1_000)
            assertEquals(ErgLabel.WATERROWER, vm.ui.value.ergLabel)
            assertEquals(ConnectionDot.SEARCHING, vm.ui.value.ergDot)
            assertFalse(vm.notFound.value)
            advanceTimeBy(10_500)
            assertTrue(vm.notFound.value) // "Waterrower niet gevonden" with the retry and demo choices
            // retrying searches again through the same object (disconnect + connect on the slot)
            vm.retrySearch()
            runCurrent()
            assertFalse(vm.notFound.value)
            assertTrue(r.scan.starts >= 2)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun aStrapWithAChangedAddressIsFoundByName() = runTest {
        val r = Rig(this)
        r.store.save(strapKnown)
        r.coordinator.connectKnown(strapKnown, null)
        r.scan.results.value = listOf(strapSeen)
        runCurrent()
        assertEquals("NEW:07", r.factory.hrs.single().address)
        assertFalse(r.factory.hrs.single().autoConnect)
        // the stored address was replaced
        assertEquals(listOf("NEW:07"), r.store.all().map { it.address })
        assertEquals(setOf("NEW:07"), r.coordinator.connections.value.keys)
    }

    @Test
    fun disconnectOrForgetCancelsAPendingResolve() = runTest {
        val r = Rig(this)
        r.store.save(rowerKnown)
        r.coordinator.connectKnown(rowerKnown, null)
        advanceTimeBy(2_000)
        r.store.forget("AA:01") // "Vergeet"
        r.coordinator.disconnect("AA:01")
        r.scan.results.value = listOf(rowerSeen)
        advanceTimeBy(20_000)
        runCurrent()
        assertTrue(r.factory.ergs.isEmpty(), "a forgotten device must not be connected afterwards")
        assertTrue(r.store.all().isEmpty(), "and not saved again")
        assertNull(r.coordinator.ergometerSource())
        assertTrue(r.coordinator.connections.value.isEmpty())
    }

    @Test
    fun connectingAnotherDeviceOfTheSameRoleCancelsTheFirstResolve() = runTest {
        val r = Rig(this)
        val other = KnownDevice("BB:02", "PM5 430012345", BleDeviceKind.PM5, 1)
        r.coordinator.connectKnown(rowerKnown, null)
        advanceTimeBy(1_000)
        r.coordinator.connectKnown(other, null)
        r.scan.results.value = listOf(rowerSeen, ScannedDevice("BB:02", "PM5 430012345", BleDeviceKind.PM5, -40))
        runCurrent()
        assertEquals(listOf("BB:02"), r.factory.ergs.map { it.address })
        advanceTimeBy(30_000)
        assertEquals(1, r.factory.ergs.size)
    }

    @Test
    fun aSecondTapDoesNotStartASecondResolve() = runTest {
        val r = Rig(this)
        r.coordinator.connectKnown(rowerKnown, 45_000)
        advanceTimeBy(1_000)
        r.coordinator.connectKnown(rowerKnown, 45_000)
        assertEquals(1, r.scan.starts)
        r.scan.results.value = listOf(rowerSeen)
        runCurrent()
        assertEquals(1, r.factory.ergs.size)
        r.coordinator.connectKnown(rowerKnown, 45_000) // connecting already: still nothing new
        assertEquals(1, r.factory.ergs.size)
    }

    @Test
    fun aRowerAndAStrapResolveTogetherWithoutStoppingEachOthersScan() = runTest {
        val r = Rig(this)
        r.coordinator.connectKnown(rowerKnown, null)
        r.coordinator.connectKnown(strapKnown, null)
        advanceTimeBy(1_000)
        // the rower shows up; the strap is still being looked for
        r.scan.results.value = listOf(rowerSeen)
        runCurrent()
        assertEquals(1, r.factory.ergs.size)
        assertEquals(0, r.scan.stops, "the scan must go on for the strap")
        // leaving the devices screen must not end the resolve either
        r.coordinator.stopScanUnlessResolving()
        assertEquals(0, r.scan.stops)
        r.scan.results.value = listOf(rowerSeen, strapSeen)
        runCurrent()
        assertEquals(1, r.factory.hrs.size)
        assertEquals(1, r.scan.stops, "stopped once nothing is pending any more")
    }

    @Test
    fun theGiveUpTimerBelongsToTheSlotAndAWorkoutCancelsIt() = runTest {
        val r = Rig(this)
        r.coordinator.connectKnown(rowerKnown, 45_000) // from Settings
        advanceTimeBy(10_001) // not seen: autoConnect
        runCurrent()
        assertTrue(r.factory.ergs.single().autoConnect)
        // a workout takes the connection over: it waits for ever
        r.coordinator.keepConnecting()
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(ErgConnState.Connecting, r.coordinator.ergometerSource()!!.state.value)
        assertFalse(r.factory.ergs.single().disconnected)
    }

    @Test
    fun withoutAWorkoutTheSettingsWaitGivesUpWithAMessage() = runTest {
        val r = Rig(this)
        r.coordinator.connectKnown(rowerKnown, 45_000)
        advanceTimeBy(10_001)
        runCurrent()
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(ErgConnState.Failed("niet gevonden"), r.coordinator.ergometerSource()!!.state.value)
        assertTrue(r.factory.ergs.single().disconnected)
        // a new tap starts again
        r.coordinator.connectKnown(rowerKnown, 45_000)
        runCurrent()
        assertEquals(ErgConnState.Connecting, r.coordinator.ergometerSource()!!.state.value)
    }

    @Test
    fun aDeviceThatConnectsInTimeIsNotGivenUpOn() = runTest {
        val r = Rig(this)
        r.coordinator.connectKnown(rowerKnown, 45_000)
        advanceTimeBy(10_001)
        runCurrent()
        r.factory.ergs.single().up()
        advanceTimeBy(100_000)
        runCurrent()
        assertTrue(r.coordinator.ergometerSource()!!.state.value is ErgConnState.Connected)
    }

    @Test
    fun theProviderBringsBackTheStrapWhenTheRowerIsAlreadyConnected() = runTest {
        val r = Rig(this)
        r.store.save(rowerKnown)
        r.store.save(strapKnown)
        r.coordinator.connectScanned(rowerSeen) // connected from Settings earlier
        runCurrent()
        assertNull(r.coordinator.heartRateSource())
        val sources = WorkoutSourceProvider(r.manager).create(backgroundScope, forceDemo = false)
        assertNull(sources.demo)
        assertNotNull(sources.heartRate, "the remembered strap is connected too")
        assertEquals(ErgConnState.Connecting, sources.heartRate!!.state.value)
    }

    @Test
    fun aScannedDeviceConnectsAtOnce() = runTest {
        val r = Rig(this)
        r.coordinator.connectScanned(rowerSeen)
        assertEquals(1, r.factory.ergs.size) // synchronous, no waiting
        assertFalse(r.factory.ergs.single().autoConnect)
        assertEquals(0, r.scan.starts)
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchUndispatched(block: suspend () -> Unit) =
    this.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { block() }
