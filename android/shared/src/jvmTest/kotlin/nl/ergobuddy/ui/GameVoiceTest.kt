package nl.ergobuddy.ui

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.bingo.BingoHistory
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.testing.RecordingSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.bingo.BingoUiPhase
import nl.ergobuddy.ui.bingo.BingoViewModel
import nl.ergobuddy.ui.race.RacePhase
import nl.ergobuddy.ui.race.RaceViewModel
import nl.ergobuddy.ui.slingshot.SlingshotUiPhase
import nl.ergobuddy.core.slingshot.SlingshotCoach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The coach's last lines are really spoken when the result comes, in order and not cut off; and the voice button silences a game. */
@OptIn(ExperimentalCoroutinesApi::class)
class GameVoiceTest : ViewModelTestBase() {
    /** The simulated rower as a PM5, so that a race on it counts as a real one (a record is possible). */
    private class AsPm5(private val d: DemoErgometerSource) : ErgometerSource by d {
        override val kind: ErgDeviceKind = ErgDeviceKind.PM5
    }

    // 5 times faster than real: a look every 100 ms of test time is half a second of the game, so no moment is looked at too late for its line
    private fun demoSources(scope: kotlinx.coroutines.CoroutineScope) = DemoErgometerSource(scope, timeScale = 5.0).let { WorkoutSources(it, null, it) }

    @Test fun theFinishAndTheRecordLineAreSpokenInOrderAndNothingStopsThem() = runTest {
        useTestMain()
        val speaker = RecordingSpeaker()
        val vm = track(
            RaceViewModel(
                RaceCourse.M500, null, RaceOpponent(RaceOpponent.NONE), emptyMap(), speaker,
                sourcesProvider = { scope -> DemoErgometerSource(scope, timeScale = 5.0).let { it.setEffort(230.0, 24.0); WorkoutSources(AsPm5(it), null, null) } },
            ),
        )
        try {
            var guard = 0
            while (vm.ui.value.result == null && guard++ < 600) advanceTimeBy(1_000)
            val result = assertNotNull(vm.ui.value.result, "the race did not finish")
            assertTrue(result.newRecord, "the first time on a course is a record")
            val finish = speaker.events.indexOf("Finish! Roei rustig uit.")
            val record = speaker.events.indexOf("Nieuw persoonlijk record!")
            assertTrue(finish >= 0 && record > finish, "finish, then the record: ${speaker.events}")
            assertTrue(speaker.events.drop(finish).none { it == RecordingSpeaker.STOP }, "nothing stops them: ${speaker.events}")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aStoppedRaceSaysNeitherTheFinishNorTheRecord() = runTest {
        useTestMain()
        val speaker = RecordingSpeaker()
        val vm = track(RaceViewModel(RaceCourse.M2000, null, RaceOpponent(RaceOpponent.NONE), emptyMap(), speaker, sourcesProvider = { scope -> demoSources(scope) }))
        try {
            var guard = 0
            while (vm.ui.value.phase != RacePhase.RACING && guard++ < 100) advanceTimeBy(500)
            advanceTimeBy(3_000)
            vm.stop()
            assertNotNull(vm.ui.value.result)
            assertTrue(speaker.said.none { it.startsWith("Finish") || it.contains("record") }, "${speaker.events}")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theBingoClosingLineIsSpokenWhenTheResultComes() = runTest {
        useTestMain()
        val speaker = RecordingSpeaker()
        val vm = track(BingoViewModel(BingoLevel.EASY, BingoHistory(null, null), speaker, sourcesProvider = { scope -> demoSources(scope) }))
        try {
            var guard = 0
            while (vm.ui.value.result == null && guard++ < 2_000) advanceTimeBy(1_000)
            assertNotNull(vm.ui.value.result, "the game did not finish")
            assertEquals("Klaar, goed gespeeld!", speaker.said.last())
            val at = speaker.events.indexOf("Klaar, goed gespeeld!")
            assertTrue(speaker.events.drop(at).none { it == RecordingSpeaker.STOP }, "nothing stops it: ${speaker.events.takeLast(5)}")
            // the clock lines of the game came along
            assertEquals(5, speaker.said.count { it == "Nog dertig seconden." }, speaker.said.joinToString(" | "))
            assertEquals(4, speaker.said.count { it == "Nieuwe trekking!" })
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theVoiceButtonSilencesTheBingoCoachAndTheCountdownAndStopsTheSpeaker() = runTest {
        useTestMain()
        val speaker = RecordingSpeaker()
        val vm = track(BingoViewModel(BingoLevel.EASY, BingoHistory(null, null), speaker, sourcesProvider = { scope -> demoSources(scope) }))
        try {
            var guard = 0
            while (vm.ui.value.phase == BingoUiPhase.WAITING && guard++ < 100) advanceTimeBy(100)
            vm.toggleVoice()
            assertEquals(false, vm.ui.value.voiceOn)
            assertEquals(RecordingSpeaker.STOP, speaker.events.last(), "what is being said stops at once")
            advanceTimeBy(60_000)
            assertTrue(speaker.said.isEmpty(), "silent: ${speaker.said}")
            vm.toggleVoice()
            assertEquals(true, vm.ui.value.voiceOn)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theVoiceButtonSilencesTheRaceCoach() = runTest {
        useTestMain()
        val speaker = RecordingSpeaker()
        val vm = track(RaceViewModel(RaceCourse.M500, null, RaceOpponent(RaceOpponent.NONE), emptyMap(), speaker, sourcesProvider = { scope -> demoSources(scope) }))
        try {
            var guard = 0
            while (vm.ui.value.phase == RacePhase.WAITING && guard++ < 100) advanceTimeBy(100)
            vm.toggleVoice()
            advanceTimeBy(30_000)
            assertTrue(speaker.said.isEmpty(), "silent: ${speaker.said}")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theSlingshotVoiceButtonSilencesItToo() = runTest {
        useTestMain()
        val speaker = RecordingSpeaker()
        val vm = track(
            nl.ergobuddy.ui.slingshot.SlingshotViewModel(
                nl.ergobuddy.core.slingshot.SlingshotHistory(null, null), speaker, sourcesProvider = { scope -> demoSources(scope) },
            ),
        )
        try {
            var guard = 0
            while (vm.ui.value.phase == SlingshotUiPhase.WAITING && guard++ < 100) advanceTimeBy(100)
            vm.toggleVoice()
            advanceTimeBy(40_000)
            assertTrue(speaker.said.isEmpty(), "silent: ${speaker.said}")
            assertEquals(false, vm.ui.value.voiceOn)
            assertTrue(SlingshotCoach.TEN_MS > 0)
        } finally { vm.viewModelScope.cancel() }
    }
}
