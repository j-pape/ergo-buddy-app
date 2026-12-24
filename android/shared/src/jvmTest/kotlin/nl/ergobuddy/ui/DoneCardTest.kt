package nl.ergobuddy.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineRunner
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.CANNON_TAG
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** "Straks Klaar!" in the last block: the confetti cannon stays beside the word, also in the narrow box next to the Watt tile. */
@OptIn(ExperimentalComposeUiApi::class)
class DoneCardTest : ViewModelTestBase() {
    @Test
    fun theCannonDoesNotCoverTheWord() {
        for ((name, target) in listOf("watt" to Target.Power(150, 170), "hartslag" to Target.HeartRate(120, 132), "split" to Target.Split(130, 140))) {
            val workout = Workout("w", listOf(Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(600), target, 18..20)))
            val state = EngineRunner(workout).start(0)
            for ((width, height) in listOf(822 to 369, 890 to 400, 851 to 393)) {
                val ui = UiHarness(width * 2, height * 2) { ErgoTheme(1f) { WorkoutScreen(WorkoutUiState(workout, state)) } }
                try {
                    ui.frames()
                    val word = assertNotNull(ui.nodes().firstOrNull { n -> ui.texts(n).any { "Klaar!" in it } })
                    val cannon = assertNotNull(ui.nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == CANNON_TAG })
                    assertTrue(word.boundsInRoot.right <= cannon.boundsInRoot.left, "$name $width: ${word.boundsInRoot} ${cannon.boundsInRoot}")
                    val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group").apply { mkdirs() }
                    ui.scene.render(10_000_000_000).use { img -> File(dir, "klaar-$name-$width.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes }) }
                } finally {
                    ui.close()
                }
            }
        }
    }
}
