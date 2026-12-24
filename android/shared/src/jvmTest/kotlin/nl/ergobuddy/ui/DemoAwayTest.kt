package nl.ergobuddy.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.group.GroupRunner
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The demo rower waits while the app is out of sight: there is no service that keeps it going, so nothing may be rowed or said unseen. */
@OptIn(ExperimentalCoroutinesApi::class)
class DemoAwayTest : ViewModelTestBase() {
    private class Heard : Speaker {
        var lines = 0
        override fun speak(utterance: Utterance, interrupt: Boolean) { lines++ }
        override fun stop() {}
        override fun release() {}
    }

    @Test
    fun aDemoWorkoutStandsStillWhileAwayAndGoesOnWhereItWas() = runVmTest {
        val voice = Heard()
        val vm = track(WorkoutViewModel(DemoWorkouts.pyramid, voice, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }))
        advanceTimeBy(3_500)
        val before = vm.ui.value.engine
        val said = voice.lines
        assertEquals(RunStatus.RUNNING, before.status)

        vm.setInForeground(false)
        // ten minutes of the demo's time
        advanceTimeBy(30_000)
        assertTrue(vm.ui.value.engine.totalElapsedMs - before.totalElapsedMs <= 2_000, "went on unseen: ${vm.ui.value.engine.totalElapsedMs}")
        assertEquals(said, voice.lines, "nothing is said while away")

        vm.setInForeground(true)
        advanceTimeBy(1_000)
        val after = vm.ui.value.engine
        assertEquals(RunStatus.RUNNING, after.status)
        assertTrue(after.totalElapsedMs - before.totalElapsedMs in 10_000..25_000, "goes on from where it was: ${after.totalElapsedMs - before.totalElapsedMs}")
    }

    @Test
    fun aGroupsClockGoesOnAndTheDemoCatchesUp() = runVmTest {
        val voice = Heard()
        val workout = DemoWorkouts.pyramid
        val runner = GroupRunner(workout, "groep", null) { testScheduler.currentTime }
        val vm = track(WorkoutViewModel(workout, voice, { DemoErgometerSource(it).let { d -> WorkoutSources(d, null, d) } }, runner = runner))
        advanceTimeBy(20_000)
        val said = voice.lines
        vm.setInForeground(false)
        advanceTimeBy(400_000)
        assertEquals(said, voice.lines, "nothing is said while away")
        vm.setInForeground(true)
        advanceTimeBy(2_000)
        val state = vm.ui.value.engine
        assertTrue(state.totalElapsedMs in 420_000..423_000, "where the group is: ${state.totalElapsedMs}")
        assertEquals(RunStatus.RUNNING, state.status)
        // the time away is not rowed: the block that went by is measured, and was not rowed in its target
        assertTrue(state.blockResults[0].fractionInRange!! < 0.2)
    }
}
