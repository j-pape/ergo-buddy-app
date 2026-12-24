package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.celebration.CelebrationKind
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.celebration.CelebrationOverlay
import nl.ergobuddy.ui.celebration.PopperIcon
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.LocalAnimationsEnabled
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

/** The party popper shoots in the last three seconds only, and not while the workout stands still or the system animations are off. */
@OptIn(ExperimentalComposeUiApi::class)
class FinalPopsTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "popper").apply { mkdirs() }

    private fun state(target: Target, remainingMs: Long, status: RunStatus? = null): WorkoutUiState {
        val workout = Workout("Duur", listOf(Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(600), target, 18..20)))
        val engine = WorkoutEngine(workout, EngineConfig(paced = true))
        engine.start(0)
        for (t in 1..((600_000 - remainingMs) / 1000).toInt()) engine.onSample(WorkoutSample(t * 1000L, 160.0, 19.0, 126.0, strokeCount = t))
        val last = engine.tick(600_000 - remainingMs)
        return WorkoutUiState(workout, if (status == null) last else last.copy(status = status))
    }

    /** The screen a moment after it came up: the shots are as far along as the time left says. */
    private fun render(state: WorkoutUiState, width: Int = 822, height: Int = 369, animated: Boolean = true, name: String? = null): ByteArray {
        val scene = ImageComposeScene(width * 2, height * 2, Density(2f)) {
            ErgoTheme(1f) { CompositionLocalProvider(LocalAnimationsEnabled provides animated) { WorkoutScreen(state) } }
        }
        try {
            var nanos = 0L
            repeat(4) { scene.render(nanos); nanos += 16_000_000; Thread.sleep(20) }
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            if (name != null) File(dir, "$name.png").writeBytes(bytes)
            return bytes
        } finally {
            scene.close()
        }
    }

    private val heart = Target.HeartRate(120, 132)
    private val power = Target.Power(150, 170)

    @Test
    fun itShootsInTheLastThreeSecondsOnly() {
        for ((width, height) in listOf(822 to 369, 890 to 400)) {
            for (remaining in listOf(2500L, 1500L, 500L)) {
                for ((label, target) in listOf("watt-ernaast" to heart, "breed" to power)) {
                    val state = state(target, remaining)
                    val shot = render(state, width, height, name = "nog-${remaining / 1000}-5s-$label-$width")
                    assertFalse(shot.contentEquals(render(state, width, height, animated = false)), "$remaining $label: nothing flies")
                }
            }
        }
    }

    @Test
    fun itStandsStillOtherwise() {
        // before the last three seconds, in a pause, and at the very end (nothing is left in the air for the celebration)
        for (state in listOf(state(heart, 5_000), state(heart, 2_500, RunStatus.PAUSED), state(heart, 100))) {
            assertContentEquals(render(state, animated = false), render(state))
        }
        render(state(heart, 5_000), name = "nog-5s-stil-822")
        render(state(heart, 2_500), animated = false, name = "animaties-uit-822")
    }

    /** For a closer look: the popper large, and the celebration with two of them. */
    @Test
    fun pictures() {
        fun picture(name: String, w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
            val scene = ImageComposeScene(w, h, Density(2f)) { ErgoTheme(1f) { content() } }
            try {
                val nanos = scene.settle(steps = 4, stepMs = 100, pauseMs = 10)
                scene.render(nanos).use { img -> File(dir, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes }) }
            } finally {
                scene.close()
            }
        }
        picture("popper-groot", 640, 640) {
            Box(Modifier.fillMaxSize().background(Palette.card), contentAlignment = Alignment.Center) { PopperIcon(Modifier.size(256.dp)) }
        }
        for (t in listOf(0.2f, 0.4f)) picture("feestje-poppers-${(t * 100).toInt()}", 1644, 738) {
            Box(Modifier.fillMaxSize().background(Palette.bg)) { CelebrationOverlay(CelebrationKind.PARTY_POPPERS, onFinished = {}, freezeAt = t) }
        }
    }
}
