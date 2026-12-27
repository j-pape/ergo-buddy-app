package nl.ergobuddy.ui

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.race.RaceTrack
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.race.RacePhase
import nl.ergobuddy.ui.race.RaceViewModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RaceViewModelTest : ViewModelTestBase() {
    private class Sink : SessionSink {
        val saved = ArrayList<SessionRecord>()
        override suspend fun save(record: SessionRecord): Long { saved += record; return saved.size.toLong() }
    }

    private fun vm(course: RaceCourse, ghost: RaceTrack?, opponent: RaceOpponent, sink: Sink?) = track(
        RaceViewModel(
            course, ghost, opponent, emptyMap(), SilentSpeaker,
            sourcesProvider = { scope -> DemoErgometerSource(scope, timeScale = 20.0).let { WorkoutSources(it, null, it) } }, sessionSink = sink,
        ),
    )

    @Test fun aRaceOnTheDemoRowerRunsFromTheCountdownToTheResultAndIsSavedOnRequest() = runTest {
        useTestMain()
        val sink = Sink()
        val ghost = RaceTrack.constantPace(RaceCourse.M500, 110_000)
        val vm = vm(RaceCourse.M500, ghost, RaceOpponent(RaceOpponent.TARGET, 110_000), sink)
        try {
            var wait = 0
            while (vm.ui.value.phase == RacePhase.WAITING && wait++ < 50) advanceTimeBy(50)
            assertEquals(RacePhase.COUNTDOWN, vm.ui.value.phase)
            // ten simulated seconds of countdown at 20x is half a second, then about two minutes of race
            var guard = 0
            while (vm.ui.value.result == null && guard++ < 200) advanceTimeBy(1_000)
            val result = assertNotNull(vm.ui.value.result, "the race did not finish")
            assertTrue(result.game.complete)
            assertNotNull(result.scoredMs)
            // the simulated rower never makes a record, and nothing is stored before the user says so
            assertTrue(sink.saved.isEmpty())
            vm.save()
            advanceTimeBy(100)
            assertEquals(1, sink.saved.size)
            val record = sink.saved.single()
            assertEquals("race-500", record.workoutId)
            assertEquals(true, record.source?.demo)
            assertNull(record.timeInTargetPct)
            assertEquals("race", record.game?.type)
            assertEquals(result.scoredMs, RaceGame.from(record.game)!!.scoredMs)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test fun stoppingEarlyGivesAStoppedResultThatIsNotKeptUnlessSaved() = runTest {
        useTestMain()
        val sink = Sink()
        val vm = vm(RaceCourse.M2000, null, RaceOpponent(RaceOpponent.NONE), sink)
        try {
            advanceTimeBy(5_000)
            assertEquals(RacePhase.RACING, vm.ui.value.phase)
            // nobody to race against: no ghost in the state, so no second lane
            assertEquals(false, vm.ui.value.ghostPresent)
            assertNull(vm.ui.value.race.ghostCourseMetres)
            assertNull(vm.ui.value.race.ghostGap)
            vm.stop()
            val result = assertNotNull(vm.ui.value.result)
            assertEquals(false, result.game.complete)
            assertNull(result.scoredMs)
            assertTrue(!result.newRecord)
            assertTrue(sink.saved.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
