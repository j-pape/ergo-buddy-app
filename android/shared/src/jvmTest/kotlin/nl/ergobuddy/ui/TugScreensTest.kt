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
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.group.LiveVerdict
import nl.ergobuddy.core.tug.TugResult
import nl.ergobuddy.core.tug.TugRules
import nl.ergobuddy.core.tug.TugRun
import nl.ergobuddy.group.BoardRower
import nl.ergobuddy.group.GameBoard
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.group.BoardTugTeams
import nl.ergobuddy.ui.group.GroupTugResult
import nl.ergobuddy.ui.group.TugTeamsCard
import nl.ergobuddy.ui.group.tugOrder
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.FrameUi
import nl.ergobuddy.ui.game.frame.GameFrameScreen
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.tug.TugFigures
import nl.ergobuddy.ui.tug.TugRowerUi
import nl.ergobuddy.ui.tug.TugScreenScene
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Touwtrekken with 20 rowers (designs/nieuwe-games/touwtrekken): the match, between two rounds, the teams and the end. */
@OptIn(ExperimentalComposeUiApi::class)
class TugScreensTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "tug").apply { mkdirs() }
    private val names = listOf("Jij", "Yara", "Noor", "Milan", "Daan", "Lotte", "Tijn", "Fenna", "Saar", "Bram", "Lieke", "Sem", "Eva", "Finn", "Julia", "Luuk", "Zoë", "Mees", "Nina", "Thijs")

    private fun rowers(count: Int) = (0 until count).map {
        BoardRower("m$it", names[it], names[it].take(2).uppercase(), it, it == 0, 95 + (it * 7) % 20, 100, false, false, false, it % 2)
    }

    private fun board(count: Int, decided: List<TugResult>) = GameBoard(
        Game.Tug, 1, "g|1|2", true, rowers(count), decided.mapIndexed { i, r -> LiveVerdict(i, TugRules.encode(r), null) },
    )

    private fun shot(name: String, w: Int, h: Int, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(w * 2, h * 2, Density(2f, 1f)) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { content() } } }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 4)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    @Test fun theMatch() {
        for (count in listOf(5, 20)) {
            for ((tag, decided, until) in listOf(Triple("trekken", emptyList<TugResult>(), 8_000L), Triple("ronde", listOf(TugResult(0, 20)), 26_000L))) {
                var given = emptyList<TugResult>()
                val board = { board(count, given) }
                val teams = BoardTugTeams(board, 0) { _, _ -> }
                val run = TugRun(teams)
                var t = 0L
                while (t < until) {
                    t += 200
                    if (t >= 20_000) given = decided
                    run.update(t, Effort(118.0, 236.0, 118.0, (t / 2_400).toInt(), false))
                }
                val figures = TugFigures { _, engine ->
                    tugOrder(board().rowers, 0).map { TugRowerUi(it.id, it.letters!!, it.team!!, it.you, if (it.you) engine.view.ownEffort else it.value, 3, 24, false) }
                }
                val ui = FrameUi(phase = FramePhase.PLAYING, elapsedMs = t, spm = 25, heartRate = 168, heartRateZone = 5, heartRateBar = 0.9f, splitSec = 124, watts = 196)
                for ((size, w, h) in listOf(Triple("telefoon", 822, 369), Triple("700x330", 700, 330), Triple("iphone", 844, 390))) {
                    shot("$tag-$count-$size", w, h) {
                        GameFrameScreen(
                            ui, run, { TugScreenScene(it, 0, figures, solo = false) }, now = { until }, startMs = { 0L }, effort = { Effort(118.0, 236.0, 118.0, 12, false) },
                            onStop = {}, onUseDemo = {}, onRetry = {}, onToggleVoice = {}, insets = PaddingValues(0.dp),
                        )
                    }
                }
            }
        }
    }

    @Test fun theTeamsAndTheEnd() {
        val decided = listOf(TugResult(0, 48), TugResult(0, 48))
        val result = FrameResult(GameOutcome(2, true, 1, buildJsonObject { put("effort", 105); put("teamEffort", 102) }), 0, false, null, null, false, false)
        for (count in listOf(5, 20)) {
            shot("teams-$count", 411, 900) { Box(Modifier.padding(16.dp)) { TugTeamsCard(board(count, emptyList()), {}, { _, _ -> }) } }
            shot("einde-$count", 822, 369) { GroupTugResult(board(count, decided), 0, result, true, {}, {}, {}) }
            shot("einde-$count-staand", 411, 820) { GroupTugResult(board(count, decided), 0, result, false, {}, {}, {}) }
        }
        assertEquals(listOf("m0", "m2", "m4", "m1", "m3"), tugOrder(rowers(5), 0).map { it.id })
    }
}
