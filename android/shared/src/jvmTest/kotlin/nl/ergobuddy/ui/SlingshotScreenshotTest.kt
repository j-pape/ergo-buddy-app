package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.slingshot.RoundScore
import nl.ergobuddy.core.slingshot.SlingshotAttempt
import nl.ergobuddy.core.slingshot.SlingshotConfig
import nl.ergobuddy.core.slingshot.SlingshotEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.slingshot.SlingshotPage
import nl.ergobuddy.ui.slingshot.SlingshotResultScreen
import nl.ergobuddy.ui.slingshot.SlingshotResultUi
import nl.ergobuddy.ui.slingshot.SlingshotScreen
import nl.ergobuddy.ui.slingshot.SlingshotUi
import nl.ergobuddy.ui.slingshot.SlingshotUiPhase
import nl.ergobuddy.ui.slingshot.SlingshotVisual
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** The states of the Slingshot screens at 700x330 dp and the design size, and at 200 % text; PNGs go to `slingshot/` to be put next to the designs. */
@OptIn(ExperimentalComposeUiApi::class)
class SlingshotScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "slingshot").apply { mkdirs() }
    private val go = 100_000L

    /** A previous game with the round totals of the design (round 5: 331 m). */
    private val previous = SlingshotAttempt(
        List(5) { i -> RoundScore(i + 1, if (i == 4) 3310 else 3000 + i * 20, 14, false) },
        List(5) { i -> val k = if (i == 4) 3310 else 3000 + i * 20; List(30) { s -> k * (s + 1) / 30 } },
    )

    private class Sim(val previous: SlingshotAttempt?, val go: Long) {
        val engine = SlingshotEngine(previous)
        val visual = SlingshotVisual().also { it.ghost = previous }
        var now = go - 3000
        private var strokes = 0
        init { engine.start(go) }

        /** Rows until [to] with a stroke every 2 s at [watts]. */
        fun row(to: Long, watts: Double = 280.0, rowing: Boolean = true) {
            while (now < to) {
                now = minOf(to, now + 250)
                if (rowing && (now - go) % 2000 == 0L) strokes++
                val u = engine.onSample(WorkoutSample(now, if (rowing) watts else 60.0, if (rowing) 24.0 else 0.0, 163.0, null, strokes))
                var k = u.state.total - u.credits.sumOf { it.watts }
                for (c in u.credits) { visual.pull.onStroke(c.timeMs, k, c.watts); k += c.watts }
                for (r in u.roundsEnded) visual.release(r.round, go + (r.round - 1) * SlingshotConfig.CYCLE_MS + SlingshotConfig.ROUND_MS, r.metres)
            }
            engine.tick(now).let { u -> for (r in u.roundsEnded) visual.release(r.round, go + (r.round - 1) * SlingshotConfig.CYCLE_MS + SlingshotConfig.ROUND_MS, r.metres) }
        }

        fun ui(phase: SlingshotUiPhase = SlingshotUiPhase.PLAYING, countdown: Int? = null, notFound: Boolean = false): SlingshotUi {
            val st = engine.state(now)
            val prevRound = previous?.rounds?.getOrNull(visual.shotRound - 1)?.metres
            return SlingshotUi(phase, countdown, st, 163, 4, previous != null, prevRound, ErgLabel.PM5, ConnectionDot.CONNECTED, ConnectionDot.CONNECTED, notFound, null, heartRateBar = 0.72f)
        }
    }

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

    private fun screen(sim: Sim, ui: SlingshotUi): @Composable () -> Unit = {
        SlingshotScreen(ui, sim.visual, now = { sim.now }, startMs = { go }, onStop = {}, onUseDemo = {}, onRetry = {})
    }

    private fun both(name: String, sim: Sim, ui: SlingshotUi, fontScale: Float = 1f) {
        shot("$name-700x330", 700, 330, fontScale, screen(sim, ui))
        shot("$name-822x369", 822, 369, fontScale, screen(sim, ui))
    }

    @Test fun pullingStates() {
        val c = Sim(previous, go)
        both("aftellen", c, c.ui(SlingshotUiPhase.COUNTDOWN, countdown = 2))
        // round 5 with 19 s left, a little behind the ghost
        val s5 = Sim(previous, go)
        s5.row(go + 4 * 50_000L + 11_000, watts = 200.0)
        s5.visual.pull.at(s5.now)
        val st5 = s5.engine.state(s5.now)
        assertTrue(kotlin.math.abs(s5.visual.pull.px - nl.ergobuddy.core.slingshot.SlingshotModel.pxOf(st5.total.toDouble())) < 12.0 * st5.strokes, "pull ${s5.visual.pull.px} total ${st5.total} strokes ${st5.strokes}")
        both("trekken-5", s5, s5.ui())
        // an iPhone in landscape: the notch on one side, the home indicator below; the sky and the ground still run to the edges
        shot("trekken-5-iphone-852x393", 852, 393) {
            SlingshotScreen(s5.ui(), s5.visual, now = { s5.now }, startMs = { go }, onStop = {}, onUseDemo = {}, onRetry = {}, insets = androidx.compose.foundation.layout.PaddingValues(start = 59.dp, top = 0.dp, end = 59.dp, bottom = 21.dp))
        }
        both("trekken-5-tekst200", s5, s5.ui(), fontScale = 2f)
        // round 1, no ghost, nearly at the end of the pull, and in the hold
        val s1 = Sim(null, go)
        s1.row(go + 25_000, watts = 330.0)
        both("trekken-1-zonder-spook", s1, s1.ui())
        s1.row(go + 28_600, watts = 330.0)
        both("vasthouden", s1, s1.ui())
        val nf = Sim(null, go)
        both("niet-gevonden", nf, nf.ui(SlingshotUiPhase.COUNTDOWN, countdown = 8, notFound = true))
    }

    @Test fun flightLandingAndRest() {
        val s = Sim(previous, go)
        s.row(go + 4 * 50_000L + 30_000, watts = 210.0)
        s.row(go + 4 * 50_000L + 30_200, rowing = false)
        both("los", s, s.ui())
        s.row(go + 4 * 50_000L + 31_000, rowing = false)
        both("vlucht", s, s.ui())
        s.row(go + 4 * 50_000L + 33_000, rowing = false)
        both("landing", s, s.ui())
        both("landing-tekst200", s, s.ui(), fontScale = 2f)
        s.row(go + 4 * 50_000L + 47_500, rowing = false)
        both("rust-aftellen", s, s.ui())
    }

    private val finished = SlingshotAttempt(
        List(5) { i -> RoundScore(i + 1, 3000 + (i % 5) * 120 + if (i == 4) 160 else 0, 14, false) },
        List(5) { List(30) { 0 } },
    )

    @Test fun startPageAndResult() {
        shot("start-700x330", 700, 330) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { SlingshotPage(previous, true, {}, {}) } }
        shot("start-staand", 380, 780) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { SlingshotPage(null, false, {}, {}) } }
        val result = SlingshotResultUi(finished, 0, newRecord = true, previous = previous, best = previous, saved = false, saveFailed = false)
        shot("eind-solo-700x330", 700, 330) { SlingshotResultScreen(result, {}, {}, onAgain = {}) }
        shot("eind-solo-iphone-852x393", 852, 393) { androidx.compose.foundation.layout.Box(Modifier.padding(start = 59.dp, end = 59.dp, bottom = 21.dp)) { SlingshotResultScreen(result, {}, {}, onAgain = {}) } }
        shot("eind-solo-822x369", 822, 369) { SlingshotResultScreen(result, {}, {}, onAgain = {}) }
        shot("eind-solo-tekst200", 700, 330, 2f) { SlingshotResultScreen(result, {}, {}, onAgain = {}) }
        val stopped = SlingshotResultUi(SlingshotAttempt(finished.rounds.take(4), finished.curves.take(4)), 0, newRecord = false, previous = previous, best = previous, saved = false, saveFailed = false)
        shot("gestopt-700x330", 700, 330) { SlingshotResultScreen(stopped, {}, {}) }
    }
}
