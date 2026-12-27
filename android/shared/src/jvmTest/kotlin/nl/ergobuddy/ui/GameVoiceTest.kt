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

    /** A whole game of Slingshot at [effortW] on a machine that is no demo (so the view model does not change the effort), [hold] as in a group. */
    private suspend fun kotlinx.coroutines.test.TestScope.slingshotGame(effortW: Double, hold: Long = 0, report: ((Int, Int, Int, Boolean) -> Unit)? = null): Pair<RecordingSpeaker, nl.ergobuddy.ui.slingshot.SlingshotViewModel> {
        val speaker = RecordingSpeaker()
        val vm = track(
            nl.ergobuddy.ui.slingshot.SlingshotViewModel(
                nl.ergobuddy.core.slingshot.SlingshotHistory(null, null), speaker,
                sourcesProvider = { scope -> DemoErgometerSource(scope, timeScale = 5.0).let { it.setEffort(effortW, 24.0); WorkoutSources(AsPm5(it), null, null) } },
                report = report, releaseHoldMs = hold,
            ),
        )
        var guard = 0
        while (vm.ui.value.result == null && guard++ < 3_000) advanceTimeBy(1_000)
        assertNotNull(vm.ui.value.result, "the game did not finish")
        return speaker to vm
    }

    @Test fun theSlingshotClosingLineIsHeardAfterTheLastShotAndNothingCutsItOff() = runTest {
        useTestMain()
        val (speaker, vm) = slingshotGame(220.0)
        try {
            assertEquals("Klaar, goed geschoten!", speaker.said.last(), speaker.said.joinToString(" | "))
            val at = speaker.events.indexOf("Klaar, goed geschoten!")
            assertTrue(speaker.events.drop(at).none { it == RecordingSpeaker.STOP }, "nothing stops it: ${speaker.events.takeLast(5)}")
            assertEquals(5, speaker.said.count { it == "Los!" })
            assertEquals(5, speaker.said.count { it == "Trek de katapult strak!" })
            assertEquals(5, speaker.said.count { it == "Nog tien seconden, alles eruit!" })
            assertEquals(1, speaker.said.count { it == "Nog één ronde." })
            assertEquals(3, speaker.said.count { it == "Rust even uit." })
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theSlingshotClosingLineIsHeardAfterAVeryFarLastShotToo() = runTest {
        useTestMain()
        // 900 W a stroke is a shot of about a thousand metres: it lands late, the closing line still comes and is not cut off by the result
        val (speaker, vm) = slingshotGame(900.0)
        try {
            assertTrue(vm.ui.value.result!!.attempt.metres > 4_000, "a far game: ${vm.ui.value.result!!.attempt.metres} m")
            assertEquals("Klaar, goed geschoten!", speaker.said.last(), speaker.said.joinToString(" | "))
            val at = speaker.events.indexOf("Klaar, goed geschoten!")
            assertTrue(speaker.events.drop(at).none { it == RecordingSpeaker.STOP }, "nothing stops it: ${speaker.events.takeLast(5)}")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theSlingshotClosingLineIsHeardInAGroupWithTheReleaseHeldForTheOthers() = runTest {
        useTestMain()
        val reported = ArrayList<List<Any>>()
        val (speaker, vm) = slingshotGame(500.0, hold = 1_500, report = { r, p, s, o -> reported += listOf(r, p, s, o) })
        try {
            assertEquals("Klaar, goed geschoten!", speaker.said.last(), speaker.said.joinToString(" | "))
            val at = speaker.events.indexOf("Klaar, goed geschoten!")
            assertTrue(speaker.events.drop(at).none { it == RecordingSpeaker.STOP }, "nothing stops it: ${speaker.events.takeLast(5)}")
            assertEquals(5, reported.count { it[3] == true }, "the figures of every round go to the group once as final")
        } finally { vm.viewModelScope.cancel() }
    }
}
