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
import nl.ergobuddy.core.sim.EffortPreset
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.TargetStatus
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.ui.workout.SessionInfo
import nl.ergobuddy.ui.workout.WorkoutViewModel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutViewModelTest : ViewModelTestBase() {

    @Test
    fun demoWorkoutRunsAndFollowsTheTargetsInAutoMode() = runTest {
        useTestMain()
        val vm = track(WorkoutViewModel(DemoWorkouts.pyramid, SilentSpeaker, { scope -> DemoErgometerSource(scope, timeScale = 20.0).let { WorkoutSources(it, null, it) } }))
        try {
            // 60 simulated seconds at 20x = 3 s real
            advanceTimeBy(3_500)
            var st = vm.ui.value.engine
            assertEquals(RunStatus.RUNNING, st.status)
            assertEquals(0, st.blockIndex)
            assertTrue(st.totalElapsedMs in 45_000..62_000, "elapsed ${st.totalElapsedMs}")
            assertEquals(ConnectionDot.CONNECTED, vm.ui.value.ergDot)
            assertEquals(ConnectionDot.CONNECTED, vm.ui.value.hrDot)

            // into the first interval (block 1, starts at 300 s) and in the zone
            advanceTimeBy(17_000)
            st = vm.ui.value.engine
            assertEquals(1, st.blockIndex, "elapsed ${st.totalElapsedMs}")

            // push the rower too hard through the debug presets
            vm.debugPreset(EffortPreset.TOO_HIGH)
            advanceTimeBy(1_500)
            assertEquals(TargetStatus.TOO_HIGH, vm.ui.value.engine.target!!.status)
            assertEquals(false, vm.debug.value.auto)

            // back to automatic: in range again
            vm.debugAuto()
            advanceTimeBy(1_500)
            assertEquals(TargetStatus.IN_RANGE, vm.ui.value.engine.target!!.status)

            // stopping asks for confirmation and then ends with a summary
            assertNull(vm.summary.value)
            vm.requestStop()
            assertTrue(vm.confirmStop.value)
            vm.confirmStop()
            val summary = assertNotNull(vm.summary.value)
            assertEquals(false, summary.completed)
            assertNotNull(summary.avgPowerW)
            assertNotNull(summary.avgHeartRate)
            assertEquals(DemoWorkouts.pyramid.blocks.size, summary.blockResults.size)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun voiceToggleIsReflectedInTheState() = runTest {
        useTestMain()
        val vm = track(WorkoutViewModel(DemoWorkouts.pyramid, SilentSpeaker, { scope -> DemoErgometerSource(scope, timeScale = 20.0).let { WorkoutSources(it, null, it) } }))
        try {
            assertTrue(vm.ui.value.voiceOn)
            vm.toggleVoice()
            assertEquals(false, vm.ui.value.voiceOn)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private class RecordingSink : SessionSink {
        val saved = mutableListOf<SessionRecord>()
        override suspend fun save(record: SessionRecord): Long { saved += record; return saved.size.toLong() }
    }

    @Test
    fun stoppedWorkoutIsSavedWithBlocksAndSamples() = runTest {
        useTestMain()
        val sink = RecordingSink()
        val ftp = EffectiveFtp(200, estimated = true)
        val vm = track(WorkoutViewModel(
            DemoWorkouts.pyramid, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } },
            sessionSink = sink, sessionInfo = SessionInfo("pyramide-4x4", ftp), wallClockMs = { 1_234_000L },
        ))
        try {
            advanceTimeBy(20_000)
            assertTrue(sink.saved.isEmpty(), "nothing is saved while the workout runs")
            vm.confirmStop()
            advanceTimeBy(100)
            val rec = sink.saved.single()
            assertEquals("pyramide-4x4", rec.workoutId)
            assertEquals("Pyramide 4×4", rec.workoutName)
            assertEquals(1_234_000L, rec.startedAtMs)
            assertEquals(false, rec.completed)
            assertEquals(200, rec.ftpUsedW)
            assertTrue(rec.ftpEstimated)
            assertTrue(rec.blocks.size >= 2, "rowed blocks: ${rec.blocks.size}")
            assertTrue(rec.samples.size > 100, "samples: ${rec.samples.size}")
            assertNotNull(rec.avgPowerW)
            assertNull(rec.ftpCandidateW)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun aWorkoutRowedInEnglishIsStoredInDutch() = runTest {
        useTestMain()
        val sink = RecordingSink()
        nl.ergobuddy.language.AppLanguage.use(nl.ergobuddy.core.language.Language.ENGLISH)
        val vm = track(WorkoutViewModel(
            DemoWorkouts.pyramid, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } },
            sessionSink = sink, sessionInfo = SessionInfo("pyramide-4x4", EffectiveFtp(200, estimated = true)),
        ))
        try {
            advanceTimeBy(20_000)
            vm.confirmStop()
            advanceTimeBy(100)
            val rec = sink.saved.single()
            assertEquals("Pyramide 4×4", rec.workoutName)
            assertEquals(DemoWorkouts.pyramid.blocks.take(rec.blocks.size).map { it.name }, rec.blocks.map { it.name })
        } finally {
            vm.viewModelScope.cancel()
            nl.ergobuddy.language.AppLanguage.use(nl.ergobuddy.core.language.Language.DUTCH)
        }
    }

    @Test
    fun stoppingBeforeAnythingWasRowedSavesNothing() = runTest {
        useTestMain()
        val sink = RecordingSink()
        val vm = track(WorkoutViewModel(DemoWorkouts.pyramid, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionSink = sink))
        try {
            vm.confirmStop()
            advanceTimeBy(100)
            assertTrue(sink.saved.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun aFinishedFtpTestOffersAndStoresACandidate() = runTest {
        useTestMain()
        val sink = RecordingSink()
        val workout = nl.ergobuddy.core.workout.library.WorkoutLibrary.ftpTest20.resolve(
            nl.ergobuddy.core.workout.library.ResolveContext(EffectiveFtp(200, false), nl.ergobuddy.core.workout.HeartRateZones(185)),
        )
        val vm = track(WorkoutViewModel(workout, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionSink = sink, sessionInfo = SessionInfo("ftp-test-20", EffectiveFtp(200, false))))
        try {
            advanceTimeBy(400_000)
            val summary = assertNotNull(vm.summary.value)
            assertTrue(summary.completed)
            val candidate = assertNotNull(summary.ftpCandidateW, "a completed test gives a candidate")
            assertTrue(candidate in 60..400, "candidate $candidate")
            assertEquals(candidate, sink.saved.single().ftpCandidateW)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun theWholeRampTestRunsOnTheDemoRowerAndOffersAResult() = runTest {
        useTestMain()
        val sink = RecordingSink()
        val ftp = EffectiveFtp(150, estimated = true)
        val runner = nl.ergobuddy.core.ramp.RampTestRunner(null, 150)
        val vm = track(WorkoutViewModel(
            runner.workout, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } },
            sessionSink = sink, sessionInfo = SessionInfo("ramp-test", ftp), runner = runner,
        ))
        try {
            // warm-up 10 min and the ramp up to the demo rower's capacity: at 20x about a minute and a half
            var guard = 0
            while (runner.phase != nl.ergobuddy.core.ramp.RampPhase.COOLDOWN && guard++ < 400) advanceTimeBy(1_000)
            assertEquals(nl.ergobuddy.core.ramp.RampPhase.COOLDOWN, runner.phase, "the demo rower reaches exhaustion")
            assertEquals(nl.ergobuddy.core.ramp.RampEndReason.BELOW_TARGET, vm.ui.value.ramp!!.endReason)
            val r = runner.result!!
            assertTrue(r.ftpW!! in 120..160, "ftp ${r.ftpW}")
            // the cool-down can be ended after 5 minutes
            guard = 0
            while (!vm.ui.value.ramp!!.canEndCooldown && guard++ < 100) advanceTimeBy(1_000)
            vm.endCooldown()
            advanceTimeBy(100)
            val summary = assertNotNull(vm.summary.value)
            assertTrue(summary.completed)
            assertEquals(r.ftpW, summary.ftpCandidateW)
            assertEquals(r.ftpW, summary.rampResult?.ftpW)
            val rec = sink.saved.single()
            assertEquals("ramp-test", rec.workoutId)
            assertEquals(r.ftpW, rec.ftpCandidateW)
            assertTrue(rec.blocks.any { it.name.startsWith("Stap 1") })
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun theButtonEndsTheRampInTheViewModel() = runTest {
        useTestMain()
        val runner = nl.ergobuddy.core.ramp.RampTestRunner(null, 150)
        val vm = track(WorkoutViewModel(runner.workout, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, runner = runner))
        try {
            var guard = 0
            while (runner.phase != nl.ergobuddy.core.ramp.RampPhase.RAMP && guard++ < 400) advanceTimeBy(1_000)
            guard = 0
            while ((vm.ui.value.ramp?.step ?: 0) < 4 && guard++ < 100) advanceTimeBy(1_000)
            vm.endRamp()
            assertEquals(nl.ergobuddy.core.ramp.RampPhase.COOLDOWN, vm.ui.value.ramp!!.phase)
            assertEquals(nl.ergobuddy.core.ramp.RampEndReason.BUTTON, vm.ui.value.ramp!!.endReason)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private class CapturingSpeaker : nl.ergobuddy.speech.Speaker {
        val said = mutableListOf<String>()
        override fun speak(utterance: nl.ergobuddy.core.voice.Utterance, interrupt: Boolean) { said += utterance.text }
        override fun stop() = Unit
        override fun release() = Unit
    }

    @Test
    fun warmupAndCooldownGetTheNormalAnnouncementsAndTheRampItsOwnCues() = runTest {
        useTestMain()
        val speaker = CapturingSpeaker()
        val runner = nl.ergobuddy.core.ramp.RampTestRunner(null, 150)
        val vm = track(WorkoutViewModel(runner.workout, speaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, runner = runner))
        try {
            var guard = 0
            while (runner.phase != nl.ergobuddy.core.ramp.RampPhase.COOLDOWN && guard++ < 400) advanceTimeBy(1_000)
            val sofar = speaker.said.toList()
            assertTrue(sofar.any { it.startsWith("Blok") && "Versnelling" in it }, "the 15 s pickups are announced: $sofar")
            assertTrue(sofar.any { it.startsWith("Blok één") }, "the warm-up starts with the normal block announcement: $sofar")
            assertTrue(sofar.any { it.startsWith("Stap één") }, "the ramp has its own cue: $sofar")
            assertTrue(sofar.none { it.startsWith("Blok") && it.contains("Stap") }, "no block announcement for the ramp steps")
            assertTrue(sofar.any { it == "Roei nu rustig uit." })
            guard = 0
            while (vm.ui.value.ramp!!.cooldownRemainingMs > 60_000 && guard++ < 200) advanceTimeBy(1_000)
            val cool = speaker.said.drop(sofar.size)
            assertTrue(cool.any { it.startsWith("Halverwege") || it.contains("helft") }, "cool-down halfway announcement: $cool")
            assertTrue(cool.none { it.startsWith("Blok") }, "the cool-down start is said by the ramp cue, not as a block: $cool")
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
