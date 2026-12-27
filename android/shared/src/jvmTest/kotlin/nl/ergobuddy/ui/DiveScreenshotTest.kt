package nl.ergobuddy.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.dive.DiveCourse
import nl.ergobuddy.core.dive.DiveRoute
import nl.ergobuddy.core.dive.DiveRun
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.ui.game.dive.DiveBuild
import nl.ergobuddy.ui.game.dive.diveRun
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.FrameUi
import nl.ergobuddy.ui.game.frame.GameFrameScreen
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.ErgLabel
import nl.ergobuddy.erg.ConnectionDot
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.ui.game.frame.DiveGame
import nl.ergobuddy.ui.game.frame.SoloGamePage
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Pictures of Schatduiken at 700 x 330 and iPhone size, with a rower who sails the middle of the path (so that coins are taken) and one who hits a rock. */
@OptIn(ExperimentalComposeUiApi::class)
class DiveScreenshotTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "dive").apply { mkdirs() }

    private fun effort(depth: Float) = (105.0 - depth / 100.0 * 60.0).let { Effort(it, it * 2, it, 30, false) }

    /** A run that has been sailed to [ms] following the path of the course (or the hand of [pick]). */
    private fun sailed(route: DiveRoute, ms: Long, pick: (DiveRun, Long) -> Float): DiveRun {
        val run = diveRun(route)
        var t = 0L
        while (t < ms) { t += 100; run.update(t, effort(pick(run, t))) }
        return run
    }

    private fun shot(name: String, w: Int, h: Int, run: DiveRun, ms: Long, insets: PaddingValues = PaddingValues(0.dp)) {
        val ui = FrameUi(
            FramePhase.PLAYING, null, ms, run.durationMs - ms, effort(run.depth), spm = 24, heartRate = 150, heartRateZone = 3, heartRateBar = 0.5f, splitSec = 125, watts = 170,
            ergLabel = ErgLabel.PM5, ergDot = ConnectionDot.CONNECTED, hrDot = ConnectionDot.CONNECTED,
        )
        val scene = ImageComposeScene(w * 3, h * 3, Density(3f, 1f)) {
            ErgoTheme(1f) { GameFrameScreen(ui, run, DiveBuild.scene, now = { ms }, startMs = { 0L }, effort = { ui.effort }, onStop = {}, onUseDemo = {}, onRetry = {}, insets = insets) }
        }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 4)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000)
        } finally { scene.close() }
    }

    private fun page(name: String, w: Int, h: Int, landscape: Boolean) {
        val scene = ImageComposeScene(w * 3, h * 3, Density(3f, 1f)) {
            ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { SoloGamePage(DiveGame, DiveBuild, null, landscape, {}, {}, {}, bestFor = { o -> GameOutcome(if (o == "cave") 1240 else 560, true, 1) }) } }
        }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 4)
            File(dir, "$name.png").writeBytes(scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } })
        } finally { scene.close() }
    }

    @Test fun groupOf20() {
        val names = listOf("Yara", "Noor", "Milan", "Daan", "Lotte", "Sem", "Fenna", "Tijn", "Saar", "Bram", "Eva", "Luuk", "Mila", "Jens", "Roos", "Finn", "Lisa", "Thijs", "Anna")
        val rowers = names.mapIndexed { i, n ->
            nl.ergobuddy.group.BoardRower("m$i", n, n.take(2).uppercase(), i, false, 25 + (i * 17) % 60, 400 - i * 17, false, false, false, null)
        } + nl.ergobuddy.group.BoardRower("me", "Jij", null, null, true, 50, 180, false, false, false, null)
        val board = nl.ergobuddy.group.GameBoard(nl.ergobuddy.core.group.Game.Dive(nl.ergobuddy.core.group.DiveRoute.REEF), 1, "g|1|0", false, rowers, emptyList())
        val course = DiveCourse.of(DiveRoute.REEF)
        val run = sailed(DiveRoute.REEF, 45_000) { r, t -> course.pathDepth(r.distance(t) + 120f) }
        val ui = FrameUi(
            FramePhase.PLAYING, null, 45_000, run.durationMs - 45_000, effort(run.depth), spm = 24, heartRate = 150, heartRateZone = 3, heartRateBar = 0.5f, splitSec = 125, watts = 170,
            ergLabel = ErgLabel.PM5, ergDot = ConnectionDot.CONNECTED, hrDot = ConnectionDot.CONNECTED,
        )
        for ((n, w, h) in listOf(Triple("group20-700x330", 700, 330), Triple("group20-iphone", 844, 390))) {
            val scene = ImageComposeScene(w * 3, h * 3, Density(3f, 1f)) {
                ErgoTheme(1f) {
                    Box(Modifier.fillMaxSize()) {
                        GameFrameScreen(ui, run, DiveBuild.scene, now = { 45_000L }, startMs = { 0L }, effort = { ui.effort }, onStop = {}, onUseDemo = {}, onRetry = {})
                        nl.ergobuddy.ui.group.DiveOthers(board, 24, 150, 125)
                    }
                }
            }
            try {
                var nanos = scene.settle()
                nanos = scene.settle(nanos, steps = 4)
                File(dir, "$n.png").writeBytes(scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } })
            } finally { scene.close() }
        }
    }

    @Test fun startPage() {
        page("start-700x330", 700, 330, true)
        page("start-360x740", 360, 740, false)
    }

    @Test fun pictures() {
        val course = DiveCourse.of(DiveRoute.REEF)
        val follow = { r: DiveRun, t: Long -> course.pathDepth(r.distance(t) + 120f) }
        val reefRun = sailed(DiveRoute.REEF, 45_000, follow)
        for ((n, w, h) in listOf(Triple("reef-700x330", 700, 330), Triple("reef-2000x900", 667, 300), Triple("reef-iphone", 844, 390))) shot(n, w, h, reefRun, 45_000, if (w == 844) PaddingValues(start = 47.dp, top = 0.dp, end = 47.dp, bottom = 21.dp) else PaddingValues(0.dp))
        // right at a rock: dive into the first one
        val rock = course.rocks.first()
        val hitMs = ((rock.x0 + 30f) / DiveCourse.SPEED * 1000).toLong() + 100
        val hitRun = sailed(DiveRoute.REEF, hitMs) { _, t -> if (t < 14_000) 60f else (rock.d0 + rock.d1) / 2 }
        shot("reef-rock-700x330", 700, 330, hitRun, hitMs)
        val caveCourse = DiveCourse.of(DiveRoute.CAVE)
        val caveRun = sailed(DiveRoute.CAVE, 100_000) { r, t -> caveCourse.pathDepth(r.distance(t) + 120f) }
        shot("cave-700x330", 700, 330, caveRun, 100_000)
        shot("cave-iphone", 844, 390, caveRun, 100_000, PaddingValues(start = 47.dp, top = 0.dp, end = 47.dp, bottom = 21.dp))
    }
}
