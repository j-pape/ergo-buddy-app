package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.tug.TugRound
import nl.ergobuddy.ui.tug.TugRowerUi
import nl.ergobuddy.ui.tug.TugScene
import nl.ergobuddy.ui.tug.TugSceneUi
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** The scene of the tug of war, played for a few seconds, at 700x330 and at the size of an iPhone; PNGs go to `tug/`. */
@OptIn(ExperimentalComposeUiApi::class)
class TugSceneScreenshotTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "tug").apply { mkdirs() }
    private val blue = Color(0xFF2B6EF2)
    private val orange = Color(0xFFFF7A2B)

    private val leftNames = listOf("Sanne", "Noor", "Milan", "Sem", "Fenna", "Tijn", "Saar", "Bram", "Lieke", "Jesse")
    private val rightNames = listOf("Yara", "Daan", "Lotte", "Roos", "Thijs", "Eva", "Niels", "Mila", "Gijs", "Pien")

    private fun rowers(left: Int, right: Int, strokes: (Int) -> Int) =
        (0 until left).map { TugRowerUi("l$it", leftNames[it], 0, it == 0, 100 + it % 3 * 5, strokes(it), 24, false) } +
            (0 until right).map { TugRowerUi("r$it", rightNames[it], 1, false, 96 + it % 4 * 4, strokes(it + 10), 26, false) }

    /** Plays [seconds] of a round in which the rope goes from [from] to [rope], then the state [round] for [since] ms, and writes the picture. */
    private fun shot(
        name: String, left: Int, right: Int, rope: Float, lead: Int, round: TugRound = TugRound.PULLING, since: Long = 5_000, from: Float = 0f, seconds: Double = 3.0,
        reduced: Boolean = false,
    ) {
        for ((size, dims) in listOf("700x330" to (700 to 330), "iphone" to (844 to 390))) {
            val (w, h) = dims
            var now = 1_000L
            fun ui(t: Double, state: TugRound, sinceMs: Long): TugSceneUi {
                val at = (t / seconds).coerceAtMost(1.0).toFloat()
                return TugSceneUi(
                    rowers(left, right) { i -> ((t + i * 0.37) / (2.4 + i % 3 * 0.1)).toInt() }, from + (rope - from) * at, state, sinceMs, blue, orange, lead,
                    "BLAUW WINT", "ORANJE WINT",
                )
            }
            var shown by mutableStateOf(ui(0.0, TugRound.COUNTDOWN, 0))
            val scene = ImageComposeScene(w * 2, h * 2, Density(2f)) {
                ErgoTheme(1f) {
                    Row(Modifier.fillMaxSize()) {
                        TugScene(shown, { now }, Modifier.fillMaxHeight().fillMaxWidth(590f / 822f), reducedMotion = reduced)
                    }
                }
            }
            try {
                var nanos = 0L
                fun step(state: TugRound, t: Double, sinceMs: Long) {
                    now += 40
                    nanos += 40_000_000
                    shown = ui(t, state, sinceMs)
                    scene.render(nanos).close()
                }
                repeat(10) { step(TugRound.COUNTDOWN, 0.0, 0); Thread.sleep(20) }
                var t = 0.0
                while (t < seconds) { t += 0.04; step(TugRound.PULLING, t, (t * 1000).toLong()) }
                if (round != TugRound.PULLING) {
                    var ms = 0L
                    while (ms < since) { ms += 40; step(round, t, ms) }
                }
                nanos += 40_000_000
                val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                assertTrue(bytes.size > 10_000)
                File(dir, "$name-$size.png").writeBytes(bytes)
            } finally {
                scene.close()
            }
        }
    }

    @Test fun `ahead behind level and almost`() {
        shot("1-voor", 3, 2, -0.45f, -1)
        shot("2-achter", 3, 2, 0.45f, 1)
        shot("3-gelijk", 3, 3, 0f, 0)
        shot("4-bijna", 3, 1, -0.85f, -1)
    }

    @Test fun `won and lost`() {
        shot("5-gewonnen", 3, 2, -1f, -1, TugRound.WON_LEFT, 1_500)
        shot("6-verloren", 3, 3, 1f, 1, TugRound.WON_RIGHT, 1_500)
        shot("5b-vallen", 3, 3, -1f, -1, TugRound.WON_LEFT, 400)
    }

    @Test fun `ten against ten and one against the app`() {
        shot("7-tien", 10, 10, -0.2f, -1)
        shot("7b-tien-achter", 10, 10, 0.7f, 1)
        shot("8-solo", 1, 1, 0.1f, 0)
        shot("9-rustig-beeld", 5, 5, 0.3f, 1, reduced = true)
    }
}
