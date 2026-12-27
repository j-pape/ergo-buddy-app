package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.climb.ClimbRun
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.ui.climb.ClimbBuild
import nl.ergobuddy.ui.game.frame.ClimbGame
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.FrameUi
import nl.ergobuddy.ui.game.frame.GameFrameScreen
import nl.ergobuddy.ui.game.frame.SoloGamePage
import nl.ergobuddy.ui.game.frame.SoloGameResultScreen
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** The states of Bergop at 700x330 dp, the iPhone size and 200 % text; PNGs go to `climb/`. */
@OptIn(ExperimentalComposeUiApi::class)
class ClimbScreenshotTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "climb").apply { mkdirs() }
    private val build = ClimbBuild.build

    private fun effort(pct: Double) = Effort(pct, pct * 2, pct, 20, estimatedFtp = false)

    /** A run rowed at [pct] percent until [seconds]. */
    private fun rowed(pct: Double, seconds: Int, then: Pair<Double, Int>? = null): ClimbRun {
        val r = ClimbRun()
        var t = 0L
        while (t < seconds * 1000L) { t += 40; r.update(t, effort(pct)) }
        then?.let { (p2, more) -> val end = t + more * 1000L; while (t < end) { t += 40; r.update(t, effort(p2)) } }
        return r
    }

    private fun uiOf(run: ClimbRun, pct: Double, t: Long) = FrameUi(
        FramePhase.PLAYING, null, t, 600_000 - t, effort(pct), spm = 22, heartRate = 164, heartRateZone = 4, heartRateBar = 0.72f, splitSec = 151, watts = 124,
        ergLabel = ErgLabel.PM5, ergDot = ConnectionDot.CONNECTED, hrDot = ConnectionDot.CONNECTED,
    )

    private fun shot(name: String, w: Int, h: Int, fontScale: Float = 1f, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(w * 3, h * 3, Density(3f, fontScale)) { ErgoTheme(1f) { content() } }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 4)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, "$name rendered ${bytes.size} bytes")
        } finally { scene.close() }
    }

    private fun game(run: ClimbRun, pct: Double, t: Long, insets: PaddingValues = PaddingValues(0.dp), ui: FrameUi = uiOf(run, pct, t)): @Composable () -> Unit = {
        GameFrameScreen(ui, run, build.scene, now = { t }, startMs = { 0L }, effort = { ui.effort }, onStop = {}, onUseDemo = {}, onRetry = {}, insets = insets)
    }

    @Test fun states() {
        val begin = rowed(100.0, 20)
        shot("begin-700x330", 700, 330, content = game(begin, 100.0, 20_000))
        val steep = rowed(100.0, 240)
        shot("steil-700x330", 700, 330, content = game(steep, 100.0, 240_000))
        shot("steil-822x369", 822, 369, content = game(steep, 100.0, 240_000))
        shot("steil-2000x900", 667, 300, content = game(steep, 100.0, 240_000))
        // the last minute and the last ten seconds: the accent colour and larger digits
        val late590 = rowed(100.0, 545)
        shot("laatste-minuut-700x330", 700, 330, content = game(late590, 100.0, 545_000))
        val late595 = rowed(100.0, 592)
        shot("laatste-10-s-700x330", 700, 330, content = game(late595, 100.0, 592_000))
        shot("steil-iphone-852x393", 852, 393, content = game(steep, 100.0, 240_000, PaddingValues(start = 59.dp, top = 0.dp, end = 59.dp, bottom = 21.dp)))
        shot("steil-tekst200-700x330", 700, 330, 2f, game(steep, 100.0, 240_000))
        // a top just reached: the flag in the air and the message
        val top = ClimbRun().also { r -> var t = 0L; while (t < 400_000 && r.topsReached < 5) { t += 40; r.update(t, effort(105.0)) }; check(r.topsReached == 5) { "no 5 tops" } }
        shot("top-gehaald-700x330", 700, 330, content = game(top, 105.0, (top.time * 1000).toLong()))
        // too calm after climbing: the rock rolls back, the arrow
        val calm = rowed(100.0, 200, 30.0 to 10)
        shot("te-rustig-700x330", 700, 330, content = game(calm, 30.0, 210_000))
        val late = rowed(130.0, 540)
        shot("laat-700x330", 700, 330, content = game(late, 130.0, 540_000))
    }

    @Test fun startAndResult() {
        val best = GameOutcome(3730, true, 1, JsonObject(mapOf("tops" to JsonPrimitive(6), "avgEffort" to JsonPrimitive(101))))
        shot("start-700x330", 700, 330) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { SoloGamePage(ClimbGame, build, best, true, {}, {}, {}) } }
        shot("start-360x740", 360, 740) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { SoloGamePage(ClimbGame, build, null, false, {}, {}, {}) } }
        val o = GameOutcome(
            3940, true, 1, JsonObject(mapOf("tops" to JsonPrimitive(6), "avgEffort" to JsonPrimitive(102))),
        )
        val result = FrameResult(o, 0, newRecord = true, previous = best, best = best, saved = false, saveFailed = false)
        shot("uitslag-700x330", 700, 330) { SoloGameResultScreen(ClimbGame, result, build, {}, {}, onAgain = {}) }
        shot("uitslag-tekst200-700x330", 700, 330, 2f) { SoloGameResultScreen(ClimbGame, result, build, {}, {}, onAgain = {}) }
    }

    /** The painter allocates nothing worth speaking of and draws a frame in a few milliseconds even on the software renderer. */
    @Test fun aFrameIsCheap() {
        val run = rowed(110.0, 120)
        val scene = ImageComposeScene(700 * 3, 330 * 3, Density(3f)) { ErgoTheme(1f) { game(run, 110.0, 120_000)() } }
        try {
            var nanos = scene.settle()
            repeat(5) { nanos += 16_000_000; scene.render(nanos).close() }
            val t0 = System.nanoTime()
            repeat(30) { nanos += 16_000_000; scene.render(nanos).close() }
            val ms = (System.nanoTime() - t0) / 30 / 1e6
            println("climb frame: $ms ms")
            assertTrue(ms < 150, "a frame took $ms ms")
        } finally { scene.close() }
    }
}
