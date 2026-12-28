package nl.ergobuddy.ui

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.game.GameSpec
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.gnew_climb_title
import nl.ergobuddy.testing.RecordingSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.game.GamePicture
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.SoloGameDef
import nl.ergobuddy.ui.game.frame.SoloGameViewModel
import nl.ergobuddy.ui.workout.SessionInfo
import nl.ergobuddy.ui.workout.WorkoutViewModel
import nl.ergobuddy.usage.UsageEvent
import nl.ergobuddy.usage.UsageRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class TenSecondRun : GameRun {
    override val durationMs = 10_000L
    override val endHoldMs = 200L
    override fun update(elapsedMs: Long, effort: Effort) {}
    override fun outcome(complete: Boolean) = GameOutcome(1, complete, 1, JsonObject(emptyMap()))
    override fun demoEffortPercent(elapsedMs: Long) = 80.0
}

private val CountedDef = SoloGameDef(
    GameSpec("probe", "Probe", 10), GamePicture.CLIMB, Color(0xFFE8F4DC), Res.string.gnew_climb_title, Res.string.gnew_climb_title, "probe", 1, { it.toString() },
    build = GameBuild(create = { TenSecondRun() }, intro = { GameText("x", 15f, 1f) }, scene = { }),
)

private class Recorded : UsageRecorder {
    val events = ArrayList<Pair<UsageEvent, String>>()
    override fun record(event: UsageEvent, item: String) { events += event to item }
}

/** The screens that run a workout or game tell what starts and what finishes; the simulated rower tells nothing. */
@OptIn(ExperimentalCoroutinesApi::class)
class UsageCountingTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L

    private class AsPm5(private val d: DemoErgometerSource) : ErgometerSource by d {
        override val kind: ErgDeviceKind = ErgDeviceKind.PM5
    }

    private fun game(usage: UsageRecorder, demo: Boolean) = track(
        SoloGameViewModel(
            CountedDef, CountedDef.build!!, GameHistory(null, null), FtpBasis(200, false), RecordingSpeaker(),
            sourcesProvider = { scope -> DemoErgometerSource(scope, timeScale = 5.0).let { WorkoutSources(AsPm5(it), null, if (demo) it else null) } }, usage = usage,
        ),
    )

    @Test fun aGameThatRunsToTheEndIsStartedAndFinishedOnce() = runTest {
        useTestMain()
        val usage = Recorded()
        val vm = game(usage, demo = false)
        try {
            var guard = 0
            while (vm.ui.value.result == null && guard++ < 600) advanceTimeBy(1_000)
            assertNotNull(vm.ui.value.result)
            assertEquals(listOf(UsageEvent.GAME_STARTED to "probe", UsageEvent.GAME_FINISHED to "probe"), usage.events)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aStoppedGameIsStartedButNotFinished() = runTest {
        useTestMain()
        val usage = Recorded()
        val vm = game(usage, demo = false)
        try {
            var guard = 0
            while (vm.ui.value.phase != FramePhase.PLAYING && guard++ < 200) advanceTimeBy(100)
            advanceTimeBy(200)
            vm.stop()
            assertEquals(listOf(UsageEvent.GAME_STARTED to "probe"), usage.events)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aGameBeforeTheCountdownHasEndedIsNotCounted() = runTest {
        useTestMain()
        val usage = Recorded()
        val vm = game(usage, demo = false)
        try {
            advanceTimeBy(1_000)
            vm.stop()
            assertTrue(usage.events.isEmpty(), "the clock never ran: ${usage.events}")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theSimulatedRowerCountsNothing() = runTest {
        useTestMain()
        val usage = Recorded()
        val vm = game(usage, demo = true)
        try {
            var guard = 0
            while (vm.ui.value.result == null && guard++ < 600) advanceTimeBy(1_000)
            assertNotNull(vm.ui.value.result)
            assertTrue(usage.events.isEmpty(), "demo: ${usage.events}")
        } finally { vm.viewModelScope.cancel() }
    }

    private fun workout(usage: UsageRecorder, demo: Boolean, workoutId: String? = null) = track(
        WorkoutViewModel(
            DemoWorkouts.pyramid, RecordingSpeaker(),
            { scope -> DemoErgometerSource(scope, timeScale = 200.0).let { d ->
                // the rower rows by itself: as a real machine does, which nobody steers
                d.setEffort(150.0)
                WorkoutSources(AsPm5(d), null, if (demo) d else null)
            } },
            sessionInfo = SessionInfo(workoutId), usage = usage,
        ),
    )

    @Test fun aWorkoutIsCountedByItsLibraryIdAndOwnWorkoutsAsOwn() = runTest {
        useTestMain()
        for ((id, item) in listOf("rustig-duur-30" to "rustig-duur-30", null to "own")) {
            val usage = Recorded()
            val vm = workout(usage, demo = false, workoutId = id)
            try {
                var guard = 0
                while (vm.summary.value == null && guard++ < 2_000) advanceTimeBy(1_000)
                assertNotNull(vm.summary.value)
                assertEquals(listOf(UsageEvent.WORKOUT_STARTED to item, UsageEvent.WORKOUT_FINISHED to item), usage.events)
            } finally { vm.viewModelScope.cancel() }
        }
    }

    @Test fun aStoppedWorkoutIsStartedButNotFinished() = runTest {
        useTestMain()
        val usage = Recorded()
        val vm = workout(usage, demo = false)
        try {
            advanceTimeBy(4_000)
            vm.requestStop()
            vm.confirmStop()
            assertEquals(listOf(UsageEvent.WORKOUT_STARTED to "own"), usage.events)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theDemoWorkoutCountsNothing() = runTest {
        useTestMain()
        val usage = Recorded()
        val vm = workout(usage, demo = true)
        try {
            var guard = 0
            while (vm.summary.value == null && guard++ < 2_000) advanceTimeBy(1_000)
            assertNotNull(vm.summary.value)
            assertTrue(usage.events.isEmpty(), "demo: ${usage.events}")
        } finally { vm.viewModelScope.cancel() }
    }
}
