package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.ramp.RampPhase
import nl.ergobuddy.core.ramp.RampTestRunner
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.ErgLabel
import nl.ergobuddy.ui.workout.SummaryScreen
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutSummary
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Screenshots of the ramp test: warm-up, ramp, warning, cool-down and the result (phase 2f). */
@OptIn(ExperimentalComposeUiApi::class)
class RampScreenshotTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "phase-2f").apply { mkdirs() }
    private val zones = HeartRateZones(185)

    private class Rower(val runner: RampTestRunner) {
        var sec = 0
        var strokes = 0
        fun packet(power: Double) {
            sec++; strokes++
            runner.onSample(WorkoutSample(sec * 1000L, power, 24.0, 120.0 + power / 6, sec * 4.0, strokes))
        }
    }

    private fun ui(r: Rower) = WorkoutUiState(
        r.runner.workout, r.runner.tick(r.sec * 1000L), zones, ErgLabel.DEMO, ConnectionDot.CONNECTED, ConnectionDot.CONNECTED, true, r.runner.info,
    )

    private fun shot(name: String, w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
        val scene = ImageComposeScene(w, h, Density(2.625f)) { ErgoTheme(1f) { content() } }
        try {
            val nanos = scene.settle(pauseMs = 10)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 20_000, "$name ${bytes.size}")
        } finally { scene.close() }
    }

    @Test
    fun rampTestScreens() {
        val runner = RampTestRunner(null, 150, null, zones).also { it.start(0) }
        val r = Rower(runner)
        while (r.sec < 440) r.packet(if (r.sec in 488..503) 160.0 else 100.0)
        shot("1-opwarmen", 2400, 1080) { WorkoutScreen(ui(r)) }
        while (runner.phase == RampPhase.WARMUP) r.packet(100.0)
        val start = r.sec
        while (r.sec - start < 6 * 60 + 25) r.packet(runner.info.stepTargetW!! + 3.0)
        shot("2-ramp-stap-7", 2400, 1080) { WorkoutScreen(ui(r)) }
        // a dip of 19 s (the warning follows after 10 s below the step): the warning shows
        repeat(19) { r.packet(runner.info.stepTargetW!! - 22.0) }
        shot("3-ramp-waarschuwing", 2400, 1080) { WorkoutScreen(ui(r)) }
        repeat(30) { r.packet(runner.info.stepTargetW!! + 3.0) }
        r.runner.endRamp()
        repeat(60) { r.packet(90.0) }
        shot("4-cooldown", 2400, 1080) { WorkoutScreen(ui(r)) }
        repeat(260) { r.packet(90.0) }
        shot("5-cooldown-afronden", 2400, 1080) { WorkoutScreen(ui(r)) }
        r.runner.endCooldown()
        val st = r.runner.tick(r.sec * 1000L)
        val summary = WorkoutSummary(r.runner.workout, true, st.totalElapsedMs, 120.0, 140.0, st.blockResults, r.runner.result?.ftpW, r.runner.result, r.runner.info.endReason)
        shot("6-resultaat", 2400, 1080) { SummaryScreen(summary, {}, {}, false, 180) }
        shot("6-resultaat-staand", 1080, 2400) { SummaryScreen(summary, {}, {}, false, 180) }
    }
}
