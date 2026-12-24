package nl.ergobuddy.device

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.erg.ErgSample
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.erg.HeartRateCapabilities
import nl.ergobuddy.erg.HeartRateReading
import nl.ergobuddy.erg.HeartRateSource
import nl.ergobuddy.erg.toDot
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.ui.workout.ErgLabel
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeErg(override val kind: ErgDeviceKind = ErgDeviceKind.FTMS_ROWER) : ErgometerSource {
    override val state = MutableStateFlow<ErgConnState>(ErgConnState.Connecting)
    override val capabilities: StateFlow<ErgCapabilities> = MutableStateFlow(ErgCapabilities.of(kind))
    val flow = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 64)
    override val events: Flow<ErgEvent> = flow
    var connects = 0
    override fun connect() { connects++ }
    override fun disconnect() {}
}

private class FakeHr : HeartRateSource {
    override val state = MutableStateFlow<ErgConnState>(ErgConnState.Connected("Strap"))
    override val capabilities: StateFlow<HeartRateCapabilities> = MutableStateFlow(HeartRateCapabilities(true, false))
    val flow = MutableSharedFlow<HeartRateReading>(extraBufferCapacity = 64)
    override val readings: Flow<HeartRateReading> = flow
    override fun connect() {}
    override fun disconnect() {}
}

@OptIn(ExperimentalCoroutinesApi::class)
class RealSourcesTest : ViewModelTestBase() {

    private val workout = Workout("w", listOf(Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(600), Target.HeartRate(140, 150))))

    private fun sample(tMs: Long, count: Int, hr: Int? = null) =
        ErgEvent.Sample(ErgSample(phoneNanos = tMs * 1_000_000, powerW = 160, strokeRateSpm = 20.0, paceSec500 = 120.0, heartRate = hr, strokeCount = count))

    @Test
    fun strapHeartRateWinsAndConnectionDotsFollowTheSources() = runTest {
        useTestMain()
        val erg = FakeErg()
        val hr = FakeHr()
        val vm = track(WorkoutViewModel(workout, SilentSpeaker, { WorkoutSources(erg, hr, null) }))
        try {
            advanceTimeBy(100)
            assertEquals(1, erg.connects)
            assertEquals(ErgLabel.WATERROWER, vm.ui.value.ergLabel)
            assertEquals(ConnectionDot.SEARCHING, vm.ui.value.ergDot)
            assertEquals(false, vm.debug.value.demoControls)
            erg.state.value = ErgConnState.Connected("S4 Comms")
            for (t in 1..12) {
                hr.flow.tryEmit(HeartRateReading(timeMs = t * 1000L, bpm = 146))
                erg.flow.tryEmit(sample(t * 1000L, t, hr = 120)) // the ergometer says 120, the strap 146
                advanceTimeBy(1) // let the collectors run, like real time would
            }
            advanceTimeBy(100)
            val st = vm.ui.value
            assertEquals(ConnectionDot.CONNECTED, st.ergDot)
            assertEquals(ConnectionDot.CONNECTED, st.hrDot)
            assertEquals(RunStatus.RUNNING, st.engine.status)
            assertEquals(146.0, st.engine.live.heartRate!!, 0.5)

            // connection lost: dot turns red, and with no more strokes the engine pauses by itself
            erg.state.value = ErgConnState.Lost("weg")
            advanceTimeBy(100)
            assertEquals(ConnectionDot.LOST, vm.ui.value.ergDot)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun withoutStrapTheErgometerHeartRateIsUsed() = runTest {
        useTestMain()
        val erg = FakeErg()
        val vm = track(WorkoutViewModel(workout, SilentSpeaker, { WorkoutSources(erg, null, null) }))
        try {
            advanceTimeBy(100)
            assertNull(vm.ui.value.hrDot)
            for (t in 1..12) erg.flow.tryEmit(sample(t * 1000L, t, hr = 120))
            advanceTimeBy(100)
            assertEquals(120.0, vm.ui.value.engine.live.heartRate!!, 0.5)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun sourceSelection() {
        val rower = KnownDevice("AA", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, 1)
        val strap = KnownDevice("BB", "Strap", BleDeviceKind.HEART_RATE, 2)
        assertEquals(SourceChoice.DEMO, SourceSelection.choose(true, true, listOf(rower)))
        assertEquals(SourceChoice.CONNECTED_DEVICE, SourceSelection.choose(false, true, emptyList()))
        assertEquals(SourceChoice.REMEMBERED_DEVICE, SourceSelection.choose(false, false, listOf(strap, rower)))
        assertEquals(SourceChoice.DEMO, SourceSelection.choose(false, false, listOf(strap)))
        assertEquals(SourceChoice.DEMO, SourceSelection.choose(false, false, emptyList()))
    }

    @Test
    fun connectionStatesMapToDots() {
        assertEquals(ConnectionDot.CONNECTED, ErgConnState.Connected("x").toDot())
        assertEquals(ConnectionDot.SEARCHING, ErgConnState.Reconnecting(1, 5).toDot())
        assertEquals(ConnectionDot.SEARCHING, ErgConnState.Connecting.toDot())
        assertEquals(ConnectionDot.LOST, ErgConnState.Lost("x").toDot())
        assertEquals(ConnectionDot.LOST, ErgConnState.BluetoothOff.toDot())
    }

    @Test
    fun providerUsesTheConnectedErgometerOtherwiseTheDemo() = runTest {
        val erg = FakeErg()
        val manager = object : DeviceManager by NoDeviceManager() {
            override fun ergometerSource(): ErgometerSource = erg
        }
        val sources = WorkoutSourceProvider(manager).create(backgroundScope, forceDemo = false)
        assertTrue(sources.ergometer === erg)
        assertNull(sources.demo)
        val demo = WorkoutSourceProvider(manager).create(backgroundScope, forceDemo = true)
        assertTrue(demo.demo != null)
        val none = WorkoutSourceProvider(NoDeviceManager()).create(backgroundScope, forceDemo = false)
        assertTrue(none.demo != null)
    }

    @Test
    fun providerConnectsTheRememberedErgometer() = runTest {
        val connected = mutableListOf<String>()
        val rower = KnownDevice("AA", "S4 Comms", BleDeviceKind.FTMS_ROWER, 5)
        val strap = KnownDevice("BB", "Strap", BleDeviceKind.HEART_RATE, 4)
        val erg = FakeErg()
        val manager = object : DeviceManager by NoDeviceManager() {
            override suspend fun knownDevices() = listOf(rower, strap)
            override fun connect(device: KnownDevice, giveUpAfterMs: Long?) { connected.add(device.address) }
            override fun ergometerSource(): ErgometerSource? = if ("AA" in connected) erg else null
        }
        val sources = WorkoutSourceProvider(manager).create(backgroundScope, forceDemo = false)
        assertEquals(listOf("AA", "BB"), connected)
        assertTrue(sources.ergometer === erg)
    }
}
