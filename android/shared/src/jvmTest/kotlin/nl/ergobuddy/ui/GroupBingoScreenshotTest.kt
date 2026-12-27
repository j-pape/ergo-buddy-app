package nl.ergobuddy.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.bingo.BingoAttempt
import nl.ergobuddy.core.bingo.BingoEngine
import nl.ergobuddy.core.bingo.BingoRound
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.BingoTarget
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.group.GroupRoundsUi
import nl.ergobuddy.group.RoundsRow
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.bingo.BingoResultUi
import nl.ergobuddy.ui.bingo.BingoScreen
import nl.ergobuddy.ui.bingo.BingoUi
import nl.ergobuddy.ui.bingo.BingoUiPhase
import nl.ergobuddy.ui.bingo.GroupStanding
import nl.ergobuddy.ui.group.BingoStanding
import nl.ergobuddy.ui.group.GroupBingoResult
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** What a group adds to Bingo (designs/bingo/definitief): the standing in the rest, next to the tombola, and the end. */
@OptIn(ExperimentalComposeUiApi::class)
class GroupBingoScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group-bingo").apply { mkdirs() }
    private val names = listOf("Yara", "Noor", "Milan", "Daan", "Lotte", "Tijn", "Fenna", "Saar", "Bram", "Lieke", "Sem", "Eva", "Finn", "Julia", "Luuk", "Zoë", "Mees", "Nina", "Thijs", "Pien")

    private fun shot(name: String, w: Int, h: Int, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(w * 2, h * 2, Density(2f, 1f)) { ErgoTheme(1f) { content() } }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 4)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    /** [count] rowers in the order of their place, "Jij" at [own]. */
    private fun rows(count: Int, own: Int, base: Int, step: Int) = (0 until count).map { i ->
        val name = if (i == own) "Jij" else names[if (i > own) i - 1 else i]
        RoundsRow("m$i", name, i + 1, i == own, maxOf(0, base - i * step), name.take(2).uppercase(), i)
    }

    private fun rounds(count: Int, own: Int, final: Boolean = false) = GroupRoundsUi(3, rows(count, own, 12, 1), rows(count, own, 39, if (count > 6) 1 else 4), emptyList(), final)

    @Test fun theRest() {
        val go = 100_000L
        val engine = BingoEngine(BingoLevel.MEDIUM, List(5) { BingoTarget(132 - it * 2, 22 + it) }).also { it.start(go) }
        // the rest after round 3 starts at 3 x 120 s + 2 x 30 s
        val rest = go + 420_000
        for ((count, own) in listOf(6 to 0, 20 to 7)) {
            val standing = GroupStanding { compact, round, points, s -> BingoStanding(rounds(count, own), compact, round, points, s) }
            for ((tag, at) in listOf("stand" to 3_000L, "trekking-split-begin" to 8_400L, "trekking-split-midden" to 10_200L, "trekking-split-eind" to 12_900L, "trekking-slagen-begin" to 14_400L, "trekking-slagen-midden" to 16_200L, "trekking-slagen-eind" to 18_900L, "nieuw-doel" to 24_000L)) {
                val t = rest + at
                engine.tick(t)
                val ui = BingoUi(BingoUiPhase.PLAYING, null, engine.state(t), BingoLevel.MEDIUM, 162, 4, 0.7f, ErgLabel.PM5, ConnectionDot.CONNECTED, ConnectionDot.CONNECTED, false, null, 11, 24, null)
                for ((size, w, h) in listOf(Triple("telefoon", 822, 369), Triple("700x330", 700, 330))) {
                    shot("$tag-$count-$size", w, h) { BingoScreen(ui, now = { t }, onStop = {}, onUseDemo = {}, onRetry = {}, standing = standing) }
                }
            }
        }
    }

    @Test fun theEnd() {
        val attempt = BingoAttempt(BingoLevel.MEDIUM, List(5) { BingoTarget(132, 22) }, List(5) { BingoRound(it + 1, 8, 40, 4, if (it == 2) 6 else 3, false) })
        val own = BingoResultUi(attempt, 0, false, null, null, saved = false, saveFailed = false)
        for ((count, at) in listOf(6 to 0, 20 to 7)) {
            shot("eindstand-$count", 822, 369) { GroupBingoResult(BingoLevel.MEDIUM, rounds(count, at, final = true), own, {}, {}) }
            shot("eindstand-$count-staand", 411, 820) { GroupBingoResult(BingoLevel.MEDIUM, rounds(count, at), own, {}, {}) }
        }
    }
}
