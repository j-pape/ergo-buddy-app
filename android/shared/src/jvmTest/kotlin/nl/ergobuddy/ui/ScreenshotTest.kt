package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the workout screen headless (Compose Desktop, software) for the design states and writes PNGs to the directory in the system property
 * `ergobuddy.screenshotDir`, so they can be compared with the design.
 */
@OptIn(ExperimentalComposeUiApi::class)
class ScreenshotTest : ViewModelTestBase() {
    private data class Fixture(val name: String, val block: Int, val elapsedInBlock: Int, val power: Double, val split: Double?, val spm: Double, val hr: Double)

    private fun state(f: Fixture): WorkoutUiState {
        val workout = DemoWorkouts.pyramid
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val target = workout.blocks.take(f.block).sumOf { it.durationSec } + f.elapsedInBlock
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..target) {
            // the split is derived from the power: a split target is fed as the power that gives the fixture's split
            val power = if (workout.blocks[f.block].target is nl.ergobuddy.core.workout.Target.Split) nl.ergobuddy.core.sim.RowingPhysics.powerFromSplit(f.split!!) else f.power
            last = engine.onSample(WorkoutSample(t * 1000L, power, f.spm, f.hr, distanceM = t * 4.0, strokeCount = t))
        }
        return WorkoutUiState(workout, last)
    }

    private val fixtures = listOf(
        Fixture("watt-inrange", 1, 152, 218.0, 112.0, 25.0, 164.0),
        Fixture("hr-low", 7, 130, 165.0, 122.0, 20.0, 134.0),
        Fixture("watt-high", 1, 188, 246.0, 107.0, 28.0, 171.0),
        Fixture("split-slow", 5, 195, 181.0, 117.0, 22.0, 152.0),
        Fixture("no-target-rest", 2, 40, 62.0, 150.0, 16.0, 128.0),
    )

    private fun render(ui: WorkoutUiState, width: Int, height: Int): ByteArray {
        val scene = ImageComposeScene(width, height, Density(2.625f)) { WorkoutScreen(ui) }
        try {
            val nanos = scene.settle(pauseMs = 10)
            return scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
        } finally {
            scene.close()
        }
    }

    @Test
    fun rendersDesignStates() {
        val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots").apply { mkdirs() }
        for (f in fixtures) {
            val bytes = render(state(f), 2400, 1080)
            File(dir, "${f.name}.png").writeBytes(bytes)
            assertTrue(bytes.size > 20_000, "${f.name} rendered ${bytes.size} bytes")
        }
    }

    @Test
    fun rendersDeviceDots() {
        val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "phase-2e").apply { mkdirs() }
        val base = state(fixtures[0])
        val variants = mapOf(
            "workout-waterrower-hr-zoekt" to base.copy(ergLabel = nl.ergobuddy.ui.workout.ErgLabel.WATERROWER, ergDot = nl.ergobuddy.erg.ConnectionDot.CONNECTED, hrDot = nl.ergobuddy.erg.ConnectionDot.SEARCHING),
            "workout-pm5-kwijt" to base.copy(ergLabel = nl.ergobuddy.ui.workout.ErgLabel.PM5, ergDot = nl.ergobuddy.erg.ConnectionDot.LOST, hrDot = null),
        )
        for ((name, ui) in variants) {
            val bytes = render(ui, 2400, 1080)
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 20_000)
        }
    }
}
