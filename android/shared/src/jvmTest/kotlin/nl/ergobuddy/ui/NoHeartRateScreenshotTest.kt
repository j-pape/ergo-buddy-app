package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.ui.components.PowerDisplayControl
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** The last block of Pyramide 4×4 without a heart rate, in split and in watts, on the reference phone and on a small one (landscape). */
@OptIn(ExperimentalComposeUiApi::class)
class NoHeartRateScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "zonder-hartslag").apply { mkdirs() }

    private fun state(withHeartRate: Boolean): WorkoutUiState {
        val workout = WorkoutLibrary.pyramide4x4.resolve(ResolveContext(EffectiveFtp(200, false), HeartRateZones(maxHr = 185)))
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val until = workout.blocks.dropLast(2).sumOf { it.durationSec } + 120
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..until) last = engine.onSample(WorkoutSample(t * 1000L, 160.0, 19.0, if (withHeartRate) 140.0 else null, strokeCount = t))
        return WorkoutUiState(workout, last)
    }

    private fun render(name: String, ui: WorkoutUiState, display: PowerDisplay, width: Int, height: Int, density: Float) {
        val scene = ImageComposeScene(width, height, Density(density)) {
            CompositionLocalProvider(LocalPowerDisplay provides PowerDisplayControl(display)) { WorkoutScreen(ui) }
        }
        try {
            val nanos = scene.settle(pauseMs = 10)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000)
        } finally {
            scene.close()
        }
    }

    @Test fun theLastBlockWithoutAHeartRate() {
        val noHr = state(false)
        assertTrue(noHr.engine.onStandIn)
        for (display in PowerDisplay.entries) {
            val name = display.name.lowercase()
            render("zonder-hartslag-$name-referentie", noHr, display, 2400, 1080, 2.625f)
            render("zonder-hartslag-$name-klein", noHr, display, 1280, 600, 2f)
            render("zonder-hartslag-$name-klein-groter-lettertype", noHr, display, 1280, 600, 3f)
        }
        // with heart rate nothing of this is there
        val withHr = state(true)
        assertTrue(!withHr.engine.onStandIn)
        render("met-hartslag-klein", withHr, PowerDisplay.SPLIT, 1280, 600, 2f)
    }
}
