package nl.ergobuddy.ui

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.erg.ErgSample
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.erg.HeartRateCapabilities
import nl.ergobuddy.erg.HeartRateReading
import nl.ergobuddy.erg.HeartRateSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What a stored session says about its source. Only sessions marked as not a demo are ever synchronised, so a mistake here would make sync silently
 * do nothing, or send demos.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionSourceTest : ViewModelTestBase() {

    private class Rower : ErgometerSource {
        override val kind = ErgDeviceKind.FTMS_ROWER
        override val state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
        override val capabilities = MutableStateFlow(ErgCapabilities.of(ErgDeviceKind.FTMS_ROWER))
        override val events = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 64)
        override fun connect() { state.value = ErgConnState.Connected("S4") }
        override fun disconnect() { state.value = ErgConnState.Idle }

        fun row(second: Int, heartRate: Int? = null) = events.tryEmit(
            ErgEvent.Sample(
                ErgSample(phoneNanos = second * 1_000_000_000L, powerW = 150, strokeRateSpm = 24.0, distanceM = second * 4.0, strokeCount = second, heartRate = heartRate),
            ),
        )
    }

    private class Strap : HeartRateSource {
        override val state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
        override val capabilities = MutableStateFlow(HeartRateCapabilities(sensorContact = true, rrIntervals = false))
        override val readings = MutableSharedFlow<HeartRateReading>(extraBufferCapacity = 64)
        override fun connect() { state.value = ErgConnState.Connected("H10") }
        override fun disconnect() { state.value = ErgConnState.Idle }
    }

    private class Sink : SessionSink {
        val saved = mutableListOf<SessionRecord>()
        override suspend fun save(record: SessionRecord): Long { saved += record; return saved.size.toLong() }
    }

    private fun TestScope.workout(sink: Sink, sources: (CoroutineScope) -> WorkoutSources) = WorkoutViewModel(
        DemoWorkouts.pyramid, SilentSpeaker, sourcesProvider = { sources(it) }, sessionSink = sink,
        demoFactory = { DemoErgometerSource(it, timeScale = 20.0) },
    ).also { track(it); runCurrent() }

    private fun TestScope.stopped(vm: WorkoutViewModel, sink: Sink): RecordingSource? {
        vm.confirmStop()
        runCurrent()
        return sink.saved.single().source
    }

    @Test fun aRowerWithAStrap() = runTest {
        useTestMain()
        val rower = Rower()
        val strap = Strap()
        val sink = Sink()
        val vm = workout(sink) { WorkoutSources(rower, strap, null) }
        // the ticker of the view model never ends by itself: cancel it here, or runTest does not return
        try {
            for (s in 1..5) {
                strap.readings.tryEmit(HeartRateReading(s * 1000L, 130))
                runCurrent()
                rower.row(s, heartRate = 90)
                runCurrent()
            }
            assertEquals(RecordingSource(demo = false, machineKind = "FTMS_ROWER", heartRateSource = "STRAP"), stopped(vm, sink))
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aRowerThatRelaysTheHeartRate() = runTest {
        useTestMain()
        val rower = Rower()
        val sink = Sink()
        val vm = workout(sink) { WorkoutSources(rower, null, null) }
        // the ticker of the view model never ends by itself: cancel it here, or runTest does not return
        try {
            for (s in 1..5) { rower.row(s, heartRate = 120); runCurrent() }
            assertEquals(RecordingSource(demo = false, machineKind = "FTMS_ROWER", heartRateSource = "ERGOMETER"), stopped(vm, sink))
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aRowerWithoutHeartRate() = runTest {
        useTestMain()
        val rower = Rower()
        val sink = Sink()
        val vm = workout(sink) { WorkoutSources(rower, null, null) }
        // the ticker of the view model never ends by itself: cancel it here, or runTest does not return
        try {
            for (s in 1..5) { rower.row(s); runCurrent() }
            assertEquals(RecordingSource(demo = false, machineKind = "FTMS_ROWER", heartRateSource = "NONE"), stopped(vm, sink))
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theDemo() = runTest {
        useTestMain()
        val sink = Sink()
        val vm = workout(sink) { scope -> DemoErgometerSource(scope, timeScale = 20.0).let { WorkoutSources(it, null, it) } }
        // the ticker of the view model never ends by itself: cancel it here, or runTest does not return
        try {
            advanceTimeBy(3_000)
            val source = stopped(vm, sink)
            assertEquals(true, source?.demo)
            assertEquals("DEMO_WATERROWER", source?.machineKind)
        } finally { vm.viewModelScope.cancel() }
    }

    /** Partly rowed on the real machine and partly simulated counts as a demo: simulated values must never be sent as the user's own. */
    @Test fun switchedToTheDemoHalfway() = runTest {
        useTestMain()
        val rower = Rower()
        val sink = Sink()
        val vm = workout(sink) { WorkoutSources(rower, null, null) }
        // the ticker of the view model never ends by itself: cancel it here, or runTest does not return
        try {
            for (s in 1..5) { rower.row(s, heartRate = 120); runCurrent() }
            vm.useDemo()
            advanceTimeBy(3_000)
            assertEquals(true, stopped(vm, sink)?.demo)
        } finally { vm.viewModelScope.cancel() }
    }
}
