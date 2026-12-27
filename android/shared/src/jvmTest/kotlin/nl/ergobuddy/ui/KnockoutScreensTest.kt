package nl.ergobuddy.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.group.KnockoutMeasure
import nl.ergobuddy.core.group.LiveVerdict
import nl.ergobuddy.core.group.MemberId
import nl.ergobuddy.core.knockout.KnockoutRun
import nl.ergobuddy.group.BoardRower
import nl.ergobuddy.group.GameBoard
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.FrameUi
import nl.ergobuddy.ui.game.frame.GameFrameScreen
import nl.ergobuddy.ui.group.BoardKnockoutField
import nl.ergobuddy.ui.group.GroupKnockoutResult
import nl.ergobuddy.ui.knockout.KnockoutScene
import nl.ergobuddy.ui.knockout.KnockoutSetup
import nl.ergobuddy.ui.knockout.LaneWho
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Afvalrace with 6 and 20 rowers (designs/nieuwe-games/afvalrace): the lanes, somebody who fell, and the end. */
@OptIn(ExperimentalComposeUiApi::class)
class KnockoutScreensTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "knockout").apply { mkdirs() }
    private val names = listOf("Jij", "Yara", "Noor", "Milan", "Daan", "Lotte", "Tijn", "Fenna", "Saar", "Bram", "Lieke", "Sem", "Eva", "Finn", "Julia", "Luuk", "Zoë", "Mees", "Nina", "Thijs")

    private fun rowers(count: Int) = (0 until count).map {
        BoardRower("m$it", names[it], names[it].take(2).uppercase(), it, it == 0, if (it == 0) 0 else 72 + (it * 13) % 40, 0, false, false, false, null)
    }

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

    @Test fun theRace() {
        for (count in listOf(6, 20)) {
            var verdicts = emptyList<LiveVerdict>()
            val board = { GameBoard(Game.Knockout(KnockoutMeasure.FTP), 1, "g|1|2", true, rowers(count), verdicts) }
            val field = BoardKnockoutField(board) { step, minute, id -> if (step == verdicts.size) verdicts = verdicts + LiveVerdict(step, minute, MemberId(id)) }
            val run = KnockoutRun(field, watts = false, solo = false)
            var t = 0L
            fun until(end: Long, percent: Double) {
                while (t < end) {
                    t += 500
                    run.update(t, Effort(percent, percent * 2, percent, (t / 2_400).toInt(), false))
                }
            }
            val who = { id: String -> val r = board().rowers.first { it.id == id }; LaneWho(if (r.you) "JIJ" else r.name, if (r.you) "JIJ" else r.letters!!, r.colour!!, r.you) }
            for ((tag, end, percent) in listOf(Triple("veilig", 40_000L, 118.0), Triple("zinken", 65_000L, 118.0), Triple("gevaar", 172_000L, 74.0), Triple("uit", 250_000L, 40.0))) {
                until(end, percent)
                val ui = FrameUi(phase = FramePhase.PLAYING, elapsedMs = t, spm = 23, heartRate = 168, heartRateZone = 5, heartRateBar = 0.9f, splitSec = 131, watts = 168)
                for ((size, w, h) in listOf(Triple("700x330", 700, 330), Triple("2000x900", 667, 300), Triple("iphone", 844, 390))) {
                    shot("$tag-$count-$size", w, h) {
                        GameFrameScreen(
                            ui, run, { input -> KnockoutScene(input, false, who) }, tile = { nl.ergobuddy.ui.knockout.KnockoutTile(it, false) }, now = { t }, startMs = { 0L }, effort = { Effort(percent, 168.0, percent, 12, false) },
                            onStop = {}, onUseDemo = {}, onRetry = {}, onToggleVoice = {}, insets = PaddingValues(0.dp),
                        )
                    }
                }
            }
            assertTrue(verdicts.size >= 4, "$count: ${verdicts.size} fell")
            assertEquals(verdicts.map { it.target }.distinct().size, verdicts.size)
            val result = FrameResult(GameOutcome(4, true, 1, buildJsonObject { put("effort", 98); put("finale", 104) }), 0, false, null, null, false, false)
            shot("einde-$count", 822, 369) { GroupKnockoutResult(board(), false, result, true, {}, {}, {}) }
            shot("einde-$count-staand", 411, 820) { GroupKnockoutResult(board(), false, result, false, {}, {}, {}) }
        }
        shot("keuze", 700, 360) { KnockoutSetup() }
    }
}
