package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.WorkoutRoute
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The foreground service, the wake lock and the hidden system bars belong to the workout screen: whichever way it is left, `onWorkoutActive(false)` is the
 * last call. (On a real phone the service kept running 47 minutes after "Weggooien".)
 */
@OptIn(ExperimentalComposeUiApi::class)
class WorkoutActiveTest : ViewModelTestBase() {
    private fun vm() = track(WorkoutViewModel(DemoWorkouts.pyramid, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }))

    private class Screen(val host: TestHost, val vm: WorkoutViewModel) {
        var shown by mutableStateOf(true)
        /** Changes whatever the content reads, like a configuration change that recomposes without leaving. */
        var recompositions by mutableStateOf(0)
        val scene = ImageComposeScene(ReferencePhone.LONG, ReferencePhone.SHORT, Density(ReferencePhone.DENSITY)) {
            ErgoTheme(1f) {
                CompositionLocalProvider(LocalAppInsets provides ReferencePhone.landscapeInsets.toAppInsets()) {
                    if (recompositions >= 0 && shown) WorkoutRoute(vm, host, onExit = { shown = false })
                }
            }
        }
        var nanos = 0L
        fun settle(steps: Int = 3) { nanos = scene.settle(nanos, steps = steps, stepMs = 300, pauseMs = 20) }
        private var closed = false
        fun close() { if (!closed) { closed = true; scene.close() } }
    }

    private fun screen(body: (Screen) -> Unit) {
        val s = Screen(TestHost(), vm())
        try { s.settle(); assertEquals(listOf(true), s.host.activeCalls.distinct(), "active while the workout screen is shown"); body(s) } finally { s.close() }
    }

    private fun assertEnded(s: Screen) {
        assertFalse(s.shown, "the screen was left")
        assertFalse(s.host.activeCalls.last(), "last call must be onWorkoutActive(false): ${s.host.activeCalls}")
    }

    @Test fun discardingEndsTheWorkoutMode() = screen { s ->
        s.vm.requestStop(); s.settle()
        s.vm.stopAndDiscard(); s.settle(5)
        assertEnded(s)
        // the view model stays in the store of the activity, but nothing of it is still running
        assertTrue(s.vm.viewModelScope.coroutineContext[Job]!!.children.none { it.isActive }, "jobs left after discarding")
    }

    @Test fun backBeforeTheSummaryEndsTheWorkoutMode() = screen { s ->
        s.shown = false; s.settle()
        assertEnded(s)
    }

    @Test fun leavingAfterTheSummaryEndsItAndItStaysEnded() = screen { s ->
        s.vm.confirmStop(); s.settle()
        assertFalse(s.host.activeCalls.last(), "the summary is not a workout screen: ${s.host.activeCalls}")
        s.shown = false; s.settle()
        assertEnded(s)
    }

    @Test fun theSummaryStaysLyingDownUntilThePhoneIsPickedUp() = screen { s ->
        assertEquals(listOf("landscape"), s.host.orientationCalls)
        s.vm.confirmStop(); s.settle()
        assertEquals(listOf("landscape", "until upright"), s.host.orientationCalls, "no jump to portrait by itself")
        s.shown = false; s.settle()
        assertEquals("free", s.host.orientationCalls.last(), "leaving gives the screen back")
    }

    @Test fun recompositionAloneDoesNotEndTheWorkoutMode() = screen { s ->
        val before = s.host.activeCalls.size
        s.recompositions++; s.settle()
        s.recompositions++; s.settle()
        assertEquals(before, s.host.activeCalls.size, "a recomposition (rotation with the activity handling the change) must not touch the service: ${s.host.activeCalls}")
    }

    @Test fun anExceptionLeavingTheCompositionEndsItToo() = screen { s ->
        // closing the scene while the workout screen is shown (the activity is destroyed) disposes the screen
        s.close()
        assertFalse(s.host.activeCalls.last(), "disposed with the scene: ${s.host.activeCalls}")
    }
}
