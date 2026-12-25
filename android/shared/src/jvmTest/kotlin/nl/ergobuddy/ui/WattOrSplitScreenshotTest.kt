package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.RestTargets
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.group.ConnectionState
import nl.ergobuddy.group.GroupPreview
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.GroupUiState
import nl.ergobuddy.group.GroupWorkoutRef
import nl.ergobuddy.group.Lobby
import nl.ergobuddy.group.LobbyMember
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.ui.components.PowerDisplayControl
import nl.ergobuddy.ui.components.appInsets
import nl.ergobuddy.ui.group.GroupActions
import nl.ergobuddy.ui.group.GroupChoice
import nl.ergobuddy.ui.group.GroupContext
import nl.ergobuddy.ui.group.GroupPage
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import kotlin.test.Test

/** The workout screen, the group lobby and the rest in both units at the reference phone size, for the owner to look at: `telefoon/eenheid-*`. */
@OptIn(ExperimentalComposeUiApi::class)
class WattOrSplitScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L

    private fun ui(workout: Workout, block: Int, elapsed: Int, watts: Double, spm: Double = 24.0): WorkoutUiState {
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val until = workout.blocks.take(block).sumOf { it.durationSec } + elapsed
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..until) last = engine.onSample(WorkoutSample(t * 1000L, watts, spm, 150.0, distanceM = t * 4.0, strokeCount = t))
        return WorkoutUiState(workout, last)
    }

    private fun shot(name: String, display: PowerDisplay, state: WorkoutUiState) =
        ReferencePhone.shot(ReferencePhone.dir, "eenheid-$name-${display.name.lowercase()}", landscape = true) {
            CompositionLocalProvider(LocalPowerDisplay provides PowerDisplayControl(display)) { WorkoutScreen(state) }
        }

    @Test
    fun theWorkoutScreenInBothUnits() {
        val pyramid = DemoWorkouts.pyramid
        // block 1 of the demo is a power block; block 5 holds a split target
        val splitBlock = pyramid.blocks.indexOfFirst { it.target is Target.Split }
        val rested = RestTargets.apply(pyramid, 200)
        val restBlock = rested.blocks.indexOfFirst { it.kind == BlockKind.REST && it.target != null }
        for (display in PowerDisplay.entries) {
            shot("in-doel", display, ui(pyramid, 1, 152, 218.0))
            shot("te-hard", display, ui(pyramid, 1, 188, 246.0))
            shot("te-rustig", display, ui(pyramid, 1, 100, 190.0))
            shot("split-doel", display, ui(pyramid, splitBlock, 195, RowingPhysics.powerFromSplit(117.0)))
            shot("rust", display, ui(rested, restBlock, 40, 62.0, 16.0))
        }
    }

    private val choices = listOf(GroupChoice("tabata-roeien", "Tabata roeien", 12, GroupWorkoutRef.Library("tabata-roeien")))

    @Test
    fun theLobbyWithAWorkoutNobodyKnowsInBothUnits() {
        val preview = GroupPreview(
            "Zelfgemaakte piramide met heel lange naam voor de dinsdagavondgroep", "Rustig opbouwen en dan weer terug.",
            buildList {
                for ((i, watts) in listOf(150, 180, 210, 240, 210, 180, 150).withIndex()) {
                    add(Block("Blok ${i + 1}", BlockKind.INTERVAL, BlockDuration.Time(180), Target.Power(watts, watts + 20)))
                    if (i < 6) add(Block("Rust", BlockKind.REST, BlockDuration.Time(60)))
                }
            },
            ftpW = 200, ftpEstimated = true,
        )
        val members = listOf(LobbyMember("Mark", "Mark", false, true, true, false, false), LobbyMember("Sanne", "Sanne", true, false, true, false, false))
            .mapIndexed { i, m -> m.copy(letters = listOf("MA", "SA")[i], colour = i) }
        val state = GroupUiState(GroupStep.InLobby(Lobby("23456789", preview.name, 1620, null, false, members, ConnectionState.Online, preview = preview)))
        for (display in PowerDisplay.entries) {
            ReferencePhone.shot(ReferencePhone.dir, "eenheid-wachtruimte-${display.name.lowercase()}", landscape = true) {
                CompositionLocalProvider(LocalPowerDisplay provides PowerDisplayControl(display)) {
                    Surface(Modifier.fillMaxSize(), color = Palette.bg) {
                        Box(Modifier.windowInsetsPadding(appInsets().safeDrawing).padding(horizontal = 16.dp, vertical = 14.dp)) {
                            GroupPage(state, GroupContext("Sanne", true, choices, 1_798_000_000_000) { 60 }, GroupActions(), true)
                        }
                    }
                }
            }
        }
    }

    /** The profile with the FTP and the zones, scrolled to what is below the fold, in both units and both directions. */
    @Test
    fun theProfileAndTheZonesInBothUnits() {
        val profile = nl.ergobuddy.core.profile.UserProfile(
            name = "Thomas", birthYear = 1990, sex = nl.ergobuddy.core.profile.Sex.MAN, weightKg = 81.0, heightCm = 186, maxHr = 190, restHr = 58, ftpW = 230,
            ftpTestedAt = 1_794_000_000_000L, createdAt = 1, onboardingDone = true,
        )
        for (display in PowerDisplay.entries) for (landscape in listOf(false, true)) {
            for ((name, page) in listOf<Pair<String, @androidx.compose.runtime.Composable () -> Unit>>(
                "profiel" to { nl.ergobuddy.ui.settings.ProfilePage(profile, 2026, landscape, {}, {}, {}) },
                "zones" to { nl.ergobuddy.ui.settings.ZonesPage(profile, 2026, landscape, {}, {}) },
            )) {
                ReferencePhone.shot(ReferencePhone.dir, "eenheid-$name-${display.name.lowercase()}", landscape, scroll = if (landscape) 0 else 6) {
                    CompositionLocalProvider(LocalPowerDisplay provides PowerDisplayControl(display)) {
                        Surface(Modifier.fillMaxSize(), color = Palette.bg) {
                            Box(Modifier.windowInsetsPadding(appInsets().safeDrawing).padding(horizontal = 16.dp, vertical = 14.dp)) { page() }
                        }
                    }
                }
            }
        }
    }
}
