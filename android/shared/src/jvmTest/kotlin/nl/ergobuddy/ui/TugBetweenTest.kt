package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.group.LiveVerdict
import nl.ergobuddy.core.tug.SoloTugTeams
import nl.ergobuddy.core.tug.TugLevel
import nl.ergobuddy.core.tug.TugResult
import nl.ergobuddy.core.tug.TugRules
import nl.ergobuddy.core.tug.TugRun
import nl.ergobuddy.group.BoardRower
import nl.ergobuddy.group.GameBoard
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.FrameUi
import nl.ergobuddy.ui.game.frame.GameFrameScreen
import nl.ergobuddy.ui.group.BoardTugTeams
import nl.ergobuddy.ui.group.tugOrder
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.tug.TugFigures
import nl.ergobuddy.ui.tug.TugRowerUi
import nl.ergobuddy.ui.tug.TugScreenScene
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Between the rounds of Touwtrekken: the result card, the clock, 3 2 1, "Neem de spanning op", "Trek!" and the end; solo and as a team, on three phone sizes. */
@OptIn(ExperimentalComposeUiApi::class)
class TugBetweenTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "tug-pauze").apply { mkdirs() }
    private val strong = Effort(150.0, 300.0, 150.0, 12, false)

    private fun shot(name: String, w: Int, h: Int, density: Float, content: @Composable () -> Unit) {
        val scene = ImageComposeScene((w * density).toInt(), (h * density).toInt(), Density(density, 1f)) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { content() } } }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 4)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    private val sizes = listOf(Triple("2000x900", 667, 300), Triple("700x330", 700, 330), Triple("iphone", 852, 393))

    private fun frame(run: TugRun, t: Long, w: Int, h: Int, figures: TugFigures, solo: Boolean, ownTeam: Int, insets: PaddingValues): @Composable () -> Unit = {
        val ui = FrameUi(phase = FramePhase.PLAYING, elapsedMs = t, spm = 24, heartRate = 150, heartRateZone = 4, heartRateBar = 0.6f, splitSec = 124, watts = 196)
        GameFrameScreen(
            ui, run, { TugScreenScene(it, ownTeam, figures, solo) }, now = { t }, startMs = { 0L }, effort = { strong }, onStop = {}, onUseDemo = {}, onRetry = {}, insets = insets,
        )
    }

    private val soloFigures = TugFigures { _, run ->
        listOf(TugRowerUi("you", "JIJ", 0, true, run.view.ownEffort, 3, 24, false), TugRowerUi("app", "APP", 1, false, 100, 0, 24, false))
    }

    @Test fun soloBetweenTheRounds() {
        val run = TugRun(SoloTugTeams { TugLevel.EASY })
        var t = 0L
        val at = linkedMapOf(
            "gewonnen" to 0L, "ring" to 0L, "321" to 0L, "spanning" to 0L, "trek" to 0L, "einde" to 0L,
        )
        // row hard against the easy team: round 1 is won, 20 s of rest, round 2 starts, and so on until the match is over
        var roundEnd = -1L
        var round2Start = -1L
        while (t < 200_000 && at["einde"] == 0L) {
            t += 100
            run.update(t, strong)
            val st = run.view.state
            if (!st.pulling && !st.over && st.round == 0) {
                if (roundEnd < 0) roundEnd = t
                if (at["gewonnen"] == 0L && t - roundEnd >= 300) at["gewonnen"] = t
                if (at["ring"] == 0L && st.leftMs <= 12_000) at["ring"] = t
                if (at["321"] == 0L && st.leftMs <= 2_000) at["321"] = t
            }
            if (st.pulling && st.round == 1) {
                if (round2Start < 0) round2Start = t
                if (at["spanning"] == 0L && t - round2Start >= 3_000) at["spanning"] = t
                if (at["trek"] == 0L && t - round2Start >= TugRules.WARM_MS + 300) at["trek"] = t
            }
            if (st.over) at["einde"] = t
        }
        assertTrue(at.values.all { it > 0 }, "not all states were reached: $at")
        // the run has to be at those times: replay it per state
        for ((state, time) in at) for ((size, w, h) in sizes) {
            val r = TugRun(SoloTugTeams { TugLevel.EASY })
            var u = 0L
            while (u < time) { u += 100; r.update(u, strong) }
            val insets = if (size == "iphone") PaddingValues(start = 59.dp, top = 0.dp, end = 59.dp, bottom = 21.dp) else PaddingValues(0.dp)
            shot("solo-$state-$size", w, h, if (size == "2000x900") 3f else 2f, frame(r, time, w, h, soloFigures, true, 0, insets))
        }
    }

    private fun rowers() = (0 until 6).map { BoardRower("m$it", "Naam$it", "N$it", it, it == 0, 100, 100, false, false, false, it % 2) }

    @Test fun teamBetweenTheRoundsWonAndLost() {
        for ((tag, own) in listOf("blauw" to 0, "oranje" to 1)) {
            // blue won round 1 after 40 s
            val decided = listOf(TugResult(0, 40))
            val board = { GameBoard(Game.Tug, 1, "g|1|2", true, rowers().map { it.copy(you = it.id == "m$own") }, decided.mapIndexed { i, r -> LiveVerdict(i, TugRules.encode(r), null) }) }
            val figures = TugFigures { _, engine -> tugOrder(board().rowers, own).map { TugRowerUi(it.id, it.letters!!, it.team!!, it.you, if (it.you) engine.view.ownEffort else it.value, 3, 24, false) } }
            for ((state, time) in listOf("gewonnen" to 40_500L, "ring" to 49_000L, "321" to 58_000L)) for ((size, w, h) in sizes) {
                val run = TugRun(BoardTugTeams(board, own) { _, _ -> })
                var u = 0L
                while (u < time) { u += 100; run.update(u, strong) }
                val insets = if (size == "iphone") PaddingValues(start = 59.dp, top = 0.dp, end = 59.dp, bottom = 21.dp) else PaddingValues(0.dp)
                shot("team-$tag-$state-$size", w, h, if (size == "2000x900") 3f else 2f, frame(run, time, w, h, figures, false, own, insets))
            }
        }
    }
}
