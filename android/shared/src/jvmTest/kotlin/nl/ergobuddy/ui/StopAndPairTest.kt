package nl.ergobuddy.ui

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.celebration.CelebrationPicker
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.device.DeviceConnection
import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.device.NoDeviceManager
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.Screen
import nl.ergobuddy.ui.pairing.rowerConnected
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class ConnectedDevices(conns: Map<String, DeviceConnection>) : DeviceManager by NoDeviceManager() {
    override val connections: StateFlow<Map<String, DeviceConnection>> = MutableStateFlow(conns)
}

@OptIn(ExperimentalCoroutinesApi::class)
class StopAndPairTest : ViewModelTestBase() {

    private class Sink : SessionSink {
        val saved = mutableListOf<SessionRecord>()
        override suspend fun save(record: SessionRecord): Long { saved += record; return saved.size.toLong() }
    }

    private fun vm(sink: SessionSink?) = track(WorkoutViewModel(
        DemoWorkouts.pyramid, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } },
        sessionSink = sink, celebrationPicker = CelebrationPicker(Random(1)),
    ))

    @Test
    fun keepingASessionSavesItAsADemoSession() = runVmTest {
        val sink = Sink()
        val vm = vm(sink)
        try {
            advanceTimeBy(5_000)
            vm.confirmStop()
            advanceTimeBy(100)
            assertNotNull(vm.summary.value)
            assertFalse(vm.discarded.value)
            val rec = sink.saved.single()
            assertTrue(rec.source?.demo == true, "rowed on the simulated rower")
            assertFalse(rec.completed)
        } finally { }
    }

    @Test
    fun discardingSavesNothingAndHasNoSummary() = runVmTest {
        val sink = Sink()
        val vm = vm(sink)
        try {
            advanceTimeBy(5_000)
            vm.requestStop()
            vm.stopAndDiscard()
            advanceTimeBy(100)
            assertTrue(vm.discarded.value)
            assertNull(vm.summary.value)
            assertNull(vm.celebration.value)
            assertTrue(sink.saved.isEmpty())
            assertFalse(vm.confirmStop.value)
        } finally { }
    }

    @Test
    fun closingTheScreenInTheMiddleOfAWorkoutKeepsWhatWasRowed() = runVmTest {
        val sink = Sink()
        val vm = vm(sink)
        advanceTimeBy(5_000)
        assertNull(vm.summary.value)
        val onCleared = WorkoutViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }
        onCleared.invoke(vm)
        // clearing a view model also closes its scope (ViewModel.clear does that right after onCleared); the save runs outside that scope and must survive it
        vm.viewModelScope.cancel()
        withRealTimeWait { sink.saved.isNotEmpty() }
        assertEquals(1, sink.saved.size)
        assertFalse(sink.saved.single().completed)
    }

    @Test
    fun aDiscardedSessionIsNotSavedWhenTheScreenCloses() = runVmTest {
        val sink = Sink()
        val vm = vm(sink)
        advanceTimeBy(5_000)
        vm.stopAndDiscard()
        WorkoutViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }.invoke(vm)
        vm.viewModelScope.cancel()
        Thread.sleep(300)
        assertTrue(sink.saved.isEmpty())
    }

    private fun withRealTimeWait(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 3_000
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(20)
    }

    // ---- pairing

    private fun appVm(devices: DeviceManager): AppViewModel {
        val host = TestHost(devices = devices)
        return track(AppViewModel(host.data, AppEnv(host), devices))
    }

    @Test
    fun aWorkoutWithoutAConnectedRowerStartsWithThePairingScreen() = runTest {
        val vm = appVm(NoDeviceManager())
        try {
            vm.startWorkout("duur-45")
            assertEquals(Screen.Pair("duur-45"), vm.screen.value)
            // only a strap connected: still pairing
        } finally { }
    }

    @Test
    fun aStrapAloneDoesNotCount() = runTest {
        val strap = DeviceConnection("S", "Polar", BleDeviceKind.HEART_RATE, ErgConnState.Connected("Polar"))
        assertFalse(rowerConnected(mapOf("S" to strap)))
        val vm = appVm(ConnectedDevices(mapOf("S" to strap)))
        try {
            vm.startWorkout("duur-45")
            assertIs<Screen.Pair>(vm.screen.value)
        } finally { }
    }

    @Test
    fun aConnectedRowerSkipsThePairingScreen() = runTest {
        val rower = DeviceConnection("R", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, ErgConnState.Connected("S4 Comms 00"))
        assertTrue(rowerConnected(mapOf("R" to rower)))
        assertFalse(rowerConnected(mapOf("R" to rower.copy(state = ErgConnState.Connecting))))
        val vm = appVm(ConnectedDevices(mapOf("R" to rower)))
        try {
            vm.startWorkout("duur-45")
            val s = assertIs<Screen.Workout>(vm.screen.value)
            assertFalse(s.demo)
        } finally { }
    }
}
