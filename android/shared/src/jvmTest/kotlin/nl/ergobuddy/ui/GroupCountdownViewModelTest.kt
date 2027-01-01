package nl.ergobuddy.ui

import nl.ergobuddy.core.language.Language
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import nl.ergobuddy.core.bingo.BingoHistory
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.slingshot.SlingshotHistory
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.erg.ErgSample
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.testing.RecordingSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.bingo.BingoViewModel
import nl.ergobuddy.ui.game.frame.SoloGameViewModel
import nl.ergobuddy.ui.race.RaceViewModel
import nl.ergobuddy.ui.slingshot.SlingshotViewModel
import kotlin.test.Test
import kotlin.test.assertEquals

/** The countdown of the four game screens in a group, with a machine that sends next to nothing: the number follows the shared start. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupCountdownViewModelTest : ViewModelTestBase() {
    /** A real machine that sends a sample at each of [atMs] and nothing else. */
    private class Sparse(private val scope: CoroutineScope, private val atMs: List<Long>, private val now: () -> Long) : ErgometerSource {
        override val kind = ErgDeviceKind.FTMS_ROWER
        override val state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
        override val capabilities = MutableStateFlow(ErgCapabilities.of(ErgDeviceKind.FTMS_ROWER))
        override val events = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 16)
        override fun connect() {
            state.value = ErgConnState.Connected("test")
            scope.launch {
                for (at in atMs) {
                    delay((at - now()).coerceAtLeast(0))
                    events.emit(ErgEvent.Sample(ErgSample(phoneNanos = (now() + 1) * 1_000_000, distanceM = 0.0)))
                }
            }
        }
        override fun disconnect() {}
    }

    private fun TestScope.countsDown(samples: List<Long>, make: (Speaker, suspend (CoroutineScope) -> WorkoutSources, () -> Long?) -> Pair<ViewModel, () -> Int?>) {
        val speaker = RecordingSpeaker()
        // the scheduler is shared by the runs of one test: everything counts from the start of this one
        val began = currentTime
        val goAt = began + 8_000
        val (vm, shown) = make(speaker, { scope -> WorkoutSources(Sparse(scope, samples.map { began + it }) { currentTime }, null, null) }, { goAt - currentTime })
        try {
            // past the first look, then halfway every second of the countdown
            advanceTimeBy(500)
            for (second in 7 downTo 1) {
                advanceTimeBy(goAt - second * 1000 + 500 - currentTime)
                runCurrent()
                assertEquals(second, shown(), "at $currentTime ms with samples at $samples")
            }
            advanceTimeBy(2_000)
            assertEquals(null, shown())
            assertEquals((3 downTo 1).map { VoiceTemplates.of(Language.DUTCH).countdown(it).text }, speaker.said.filter { s -> (1..3).any { VoiceTemplates.of(Language.DUTCH).countdown(it).text == s } })
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    /** One sample and then silence for longer than the countdown; a sample every three seconds; and a machine that sends nothing at all. */
    private val rhythms = listOf(listOf(100L), listOf(100L, 3_100, 6_100), emptyList())

    @Test fun everyGameWithEveryRhythm() {
        for (samples in rhythms) {
            runVmTest {
                countsDown(samples) { speaker, sources, startsIn ->
                    val vm = track(RaceViewModel(RaceCourse.M500, null, RaceOpponent(RaceOpponent.NONE), emptyMap(), speaker, sources, startsInMs = startsIn, timeSource = testScheduler.timeSource))
                    vm to { vm.ui.value.countdownSec }
                }
            }
            runVmTest {
                countsDown(samples) { speaker, sources, startsIn ->
                    val vm = track(BingoViewModel(BingoLevel.entries.first(), BingoHistory(null, null), speaker, sources, startsInMs = startsIn, timeSource = testScheduler.timeSource))
                    vm to { vm.ui.value.countdownSec }
                }
            }
            runVmTest {
                countsDown(samples) { speaker, sources, startsIn ->
                    val vm = track(SlingshotViewModel(SlingshotHistory(null, null), speaker, sources, startsInMs = startsIn, timeSource = testScheduler.timeSource))
                    vm to { vm.ui.value.countdownSec }
                }
            }
            runVmTest {
                countsDown(samples) { speaker, sources, startsIn ->
                    val vm = track(SoloGameViewModel(ProbeDef, ProbeDef.build!!, GameHistory(null, null), FtpBasis(200, false), speaker, sources, startsInMs = startsIn, timeSource = testScheduler.timeSource))
                    vm to { vm.ui.value.countdownSec }
                }
            }
        }
    }

    @Test fun aSoloCountdownRunsOnWhileTheMachineIsSilent() = runVmTest {
        val speaker = RecordingSpeaker()
        val vm = track(RaceViewModel(RaceCourse.M500, null, RaceOpponent(RaceOpponent.NONE), emptyMap(), speaker, { scope -> WorkoutSources(Sparse(scope, listOf(100L)) { currentTime }, null, null) }, timeSource = testScheduler.timeSource))
        try {
            advanceTimeBy(5_600)
            assertEquals(5, vm.ui.value.countdownSec)
            advanceTimeBy(6_000)
            assertEquals(null, vm.ui.value.countdownSec)
            assertEquals(3, speaker.said.count { s -> (1..3).any { VoiceTemplates.of(Language.DUTCH).countdown(it).text == s } })
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
