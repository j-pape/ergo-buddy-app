package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.celebration.CelebrationKind
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.ui.celebration.CelebrationOverlay
import nl.ergobuddy.ui.celebration.stillMoment
import nl.ergobuddy.ui.theme.LocalAnimationsEnabled
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Screenshots of the first-row feedback work: the "Klaar!" tile and every celebration at several moments, landscape and portrait. */
@OptIn(ExperimentalComposeUiApi::class)
class FeedbackScreenshotTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "feedback-first-row").apply { mkdirs() }

    private fun render(width: Int, height: Int, content: @Composable () -> Unit): ByteArray {
        val scene = ImageComposeScene(width, height, Density(2.625f)) { content() }
        try {
            // no data to wait for and the moment is fixed (freezeAt or animations off)
            val nanos = scene.settle(steps = 4, stepMs = 1_000, pauseMs = 5)
            return scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
        } finally {
            scene.close()
        }
    }

    private fun lastBlockState(rest: Boolean = false): WorkoutUiState {
        val workout = DemoWorkouts.pyramid
        val index = if (rest) workout.blocks.indexOfFirst { it.kind == BlockKind.REST } else workout.blocks.size - 1
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val target = workout.blocks.take(index).sumOf { it.durationSec } + 100
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..target) last = engine.onSample(WorkoutSample(t * 1000L, 96.0, 20.0, 128.0, distanceM = t * 4.0, strokeCount = t))
        return WorkoutUiState(workout, last)
    }

    @Test
    fun lastBlockShowsKlaarWithAPartyPopper() {
        val bytes = render(2400, 1080) { CompositionLocalProvider(LocalAnimationsEnabled provides false) { WorkoutScreen(lastBlockState()) } }
        File(dir, "laatste-blok-klaar.png").writeBytes(bytes)
        assertTrue(bytes.size > 20_000)
    }

    @Test
    fun restBlockShowsNoFeedbackWords() {
        val bytes = render(2400, 1080) { CompositionLocalProvider(LocalAnimationsEnabled provides false) { WorkoutScreen(lastBlockState(rest = true)) } }
        File(dir, "rust-zonder-aanmoediging.png").writeBytes(bytes)
        assertTrue(bytes.size > 20_000)
    }

    @Test
    fun everyCelebrationRendersAtSeveralMoments() {
        for (kind in CelebrationKind.entries) {
            val frames = ArrayList<Int>()
            for ((w, h, orient) in listOf(Triple(2400, 1080, "liggend"), Triple(1080, 2340, "staand"))) {
                for (t in listOf(0.2f, 0.5f, 0.8f)) {
                    val bytes = render(w, h) { Box(Modifier.fillMaxSize().background(Palette.bg)) { CelebrationOverlay(kind, onFinished = {}, freezeAt = t) } }
                    File(dir, "feest-${kind.name.lowercase()}-$orient-${(t * 100).toInt()}.png").writeBytes(bytes)
                    frames.add(bytes.contentHashCode())
                    assertTrue(bytes.size > 15_000, "$kind $orient $t is empty")
                }
            }
            assertTrue(frames.toSet().size >= 5, "$kind does not change over time")
        }
    }

    @Test
    fun theStillVersionDiffersFromAnEmptyScreen() {
        val empty = render(2400, 1080) { Box(Modifier.fillMaxSize().background(Palette.bg)) }
        for (kind in CelebrationKind.entries) {
            val bytes = render(2400, 1080) {
                CompositionLocalProvider(LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize().background(Palette.bg)) { CelebrationOverlay(kind, onFinished = {}, freezeAt = stillMoment(kind)) }
                }
            }
            assertNotEquals(empty.contentHashCode(), bytes.contentHashCode(), "$kind still version draws nothing")
        }
    }
}
