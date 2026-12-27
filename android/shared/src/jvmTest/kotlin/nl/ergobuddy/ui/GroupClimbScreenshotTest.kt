package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.climb.ClimbRun
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.group.BoardRower
import nl.ergobuddy.group.GameBoard
import nl.ergobuddy.ui.climb.ClimbBuild
import nl.ergobuddy.ui.climb.ClimbPainter
import nl.ergobuddy.ui.climb.ClimbScene
import nl.ergobuddy.ui.climb.Standing
import nl.ergobuddy.ui.climb.Standings
import nl.ergobuddy.ui.game.frame.ClimbGame
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.FrameUi
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.GameFrameScreen
import nl.ergobuddy.ui.game.frame.SoloGameResultScreen
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Bergop of a group of 20: the other rocks on the slope and the standing in place of the tiles. */
@OptIn(ExperimentalComposeUiApi::class)
class GroupClimbScreenshotTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "climb").apply { mkdirs() }
    private val names = listOf("Yara", "Noor", "Milan", "Daan", "Lotte", "Sem", "Fenna", "Tijn", "Roos", "Jesse", "Eva", "Luuk", "Mila", "Finn", "Sara", "Bram", "Lisa", "Stijn", "Anne")

    private fun board(count: Int): GameBoard {
        val rowers = ArrayList<BoardRower>()
        rowers += BoardRower("me", "Jos", "JO", 2, true, 1740, 0, false, true, false, null)
        for (i in 0 until count - 1) rowers += BoardRower("r$i", names[i % names.size], names[i % names.size].take(2).uppercase(), i % 8, false, 2210 - i * 60, 0, false, true, false, null)
        return GameBoard(Game.Climb, 1, null, true, rowers, emptyList())
    }

    private fun shot(name: String, w: Int, h: Int, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(w * 3, h * 3, Density(3f)) { ErgoTheme(1f) { content() } }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 4)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    @Test fun groupOf20() {
        val run = ClimbRun().also { r -> var t = 0L; while (t < 321_000) { t += 40; r.update(t, Effort(95.0, 190.0, 95.0, 20, false)) } }
        val b = board(20)
        val others = ClimbPainter.OtherRocks(19)
        for (i in 0 until 19) others.letters[i] = names[i % names.size].take(2).uppercase()
        for ((i, r) in b.rowers.filter { !it.you }.withIndex()) { others.metres[i] = 1740.0 + (i - 9) * 60.0; others.color[i] = androidx.compose.ui.graphics.Color(0xFFFF9A4A).toArgb() }
        val ui = FrameUi(
            FramePhase.PLAYING, null, 321_000, 279_000, Effort(95.0, 190.0, 95.0, 20, false), spm = 24, heartRate = 166, heartRateZone = 4, splitSec = 122, watts = 196,
            ergLabel = ErgLabel.PM5, ergDot = ConnectionDot.CONNECTED, hrDot = ConnectionDot.CONNECTED,
        )
        val build = GameBuild(create = { ClimbRun() }, intro = {}, scene = { input -> ClimbScene(input, others) })
        shot("groep-20-700x330", 700, 330) {
            Box(Modifier.fillMaxSize()) {
                GameFrameScreen(ui, run, build.scene, now = { 321_000L }, startMs = { 0L }, effort = { ui.effort }, onStop = {}, onUseDemo = {}, onRetry = {})
                Standing(b, ui.spm, ui.heartRate, ui.splitSec, ui.watts)
            }
        }
        val res = FrameResult(GameOutcome(1740, true, 1), 0, false, null, null, saved = false, saveFailed = false)
        shot("groep-uitslag-700x330", 700, 330) {
            SoloGameResultScreen(
                ClimbGame, res,
                GameBuild(create = { ClimbRun() }, intro = {}, scene = build.scene, resultExtra = { info -> Standings(b, expanded = true, result = true); ClimbBuild.build.resultExtra(info) }),
                {}, {}, onAgain = {},
            )
        }
        shot("groep-4-700x330", 700, 330) {
            Box(Modifier.fillMaxSize()) {
                GameFrameScreen(ui, run, build.scene, now = { 321_000L }, startMs = { 0L }, effort = { ui.effort }, onStop = {}, onUseDemo = {}, onRetry = {})
                Standing(board(4), ui.spm, ui.heartRate, ui.splitSec, ui.watts)
            }
        }
    }
}
