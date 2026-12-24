package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.celebration.CelebrationKind
import nl.ergobuddy.core.celebration.CelebrationPicker
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CelebrationViewModelTest : ViewModelTestBase() {

    private val short = Workout("Kort", listOf(Block("Werk", BlockKind.INTERVAL, BlockDuration.Time(20), Target.Power(100, 200))))

    private class Sink : SessionSink {
        var saved = 0
        override suspend fun save(record: SessionRecord): Long { saved++; return saved.toLong() }
    }

    private fun vm(picker: CelebrationPicker, sink: SessionSink? = null) =
        track(WorkoutViewModel(short, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionSink = sink, celebrationPicker = picker))

    @Test
    fun aCompletedWorkoutStartsOneCelebrationThatCanBeSkipped() = runTest {
        useTestMain()
        val sink = Sink()
        val vm = vm(CelebrationPicker(Random(1)), sink)
        try {
            assertNull(vm.celebration.value)
            advanceTimeBy(5_000)
            val summary = assertNotNull(vm.summary.value)
            assertTrue(summary.completed)
            assertNotNull(vm.celebration.value)
            assertEquals(1, sink.saved, "saving does not wait for the celebration")
            vm.endCelebration()
            assertNull(vm.celebration.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun aStoppedWorkoutIsNotCelebrated() = runTest {
        useTestMain()
        val vm = vm(CelebrationPicker(Random(1)))
        try {
            advanceTimeBy(500)
            vm.confirmStop()
            assertEquals(false, assertNotNull(vm.summary.value).completed)
            assertNull(vm.celebration.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun theSamePickerNeverGivesTheSameCelebrationTwiceInARow() = runTest {
        useTestMain()
        val picker = CelebrationPicker(Random(5))
        var previous: CelebrationKind? = null
        repeat(6) {
            val vm = vm(picker)
            try {
                advanceTimeBy(5_000)
                val k = assertNotNull(vm.celebration.value)
                assertTrue(k != previous, "repeated $k")
                previous = k
            } finally {
                vm.viewModelScope.cancel()
            }
        }
    }

    @Test
    fun theDebugPanelCanPlayEveryCelebration() = runTest {
        useTestMain()
        val vm = vm(CelebrationPicker(Random(1)))
        try {
            for (k in CelebrationKind.entries) {
                vm.debugCelebrate(k)
                assertEquals(k, vm.celebration.value)
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
