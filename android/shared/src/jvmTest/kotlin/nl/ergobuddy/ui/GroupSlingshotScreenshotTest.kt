package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.slingshot.SlingshotAttempt
import nl.ergobuddy.core.slingshot.SlingshotEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.group.GroupRoundsUi
import nl.ergobuddy.group.RoundsRow
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.group.GroupSlingshotResult
import nl.ergobuddy.ui.group.RestStandings
import nl.ergobuddy.ui.group.placeLine
import nl.ergobuddy.ui.group.stones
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a group adds to Slingshot (designs/slingshot/definitief): the flight and landing with the others' stones, the rest and the end. */
@OptIn(ExperimentalComposeUiApi::class)
class GroupSlingshotScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group-slingshot").apply { mkdirs() }
    private val names = listOf("Yara", "Noor", "Jij", "Milan", "Daan", "Lotte", "Tijn", "Saar", "Bram", "Lieke", "Sem", "Eva", "Finn", "Julia", "Luuk", "Zoë", "Mees", "Nina", "Thijs", "Pien", "Rosa")

    private fun shot(name: String, width: Int, height: Int, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width * 2, height * 2, Density(2f, 1f)) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { content() } } }
        try {
            val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    /** [count] rowers in the order of their place, "Jij" at [own]; the last without a score. */
    private fun rows(count: Int, own: Int, base: Int = 3_410, step: Int = 40) = (0 until count).map { i ->
        val name = if (i == own) "Jij" else names.filter { it != "Jij" }[i]
        RoundsRow("m$i", name, i + 1, i == own, if (i == count - 1 && count > 6) null else base - i * step, name.take(2).uppercase(), i)
    }

    private fun rounds(count: Int, own: Int) = GroupRoundsUi(4, rows(count, own), rows(count, own, 20_230, 170), rows(count, own, 3_380, 40), final = false)

    @Test fun theStandings() {
        for ((tag, w, h) in listOf(Triple("telefoon", 822, 369), Triple("700x330", 700, 330))) {
            shot("rust-$tag", w, h) { RestStandings(rounds(6, 1), 14, 162, true, {}) {} }
            shot("rust-20-$tag", w, h) { RestStandings(rounds(20, 10), 14, 162, true, {}) {} }
        }
        val own = SlingshotResultUi(SlingshotAttempt(emptyList(), emptyList()), 0, false, null, null, saved = false, saveFailed = false)
        shot("eindstand", 822, 369) { GroupSlingshotResult(rounds(6, 1).copy(final = true), own, {}, {}) }
        shot("eindstand-staand", 411, 820) { GroupSlingshotResult(rounds(6, 1), own, {}, {}) }
    }

    @Test fun theStonesOfAGroup() {
        val engine = SlingshotEngine(null)
        engine.start(0)
        var t = 0L
        var strokes = 0
        val visual = SlingshotVisual()
        while (t < 30_000) {
            t += 1_000
            strokes++
            engine.onSample(WorkoutSample(t, 300.0, 30.0, 160.0, null, strokes)).credits.forEach { visual.pull.onStroke(it.timeMs, 0, it.watts) }
        }
        val state = engine.tick(33_000).state
        val others = GroupRoundsUi(1, rows(6, 1, 3_300, 260), emptyList(), emptyList(), false)
        for ((count, group) in listOf(6 to others, 20 to GroupRoundsUi(1, rows(20, 10, 3_400, 90), emptyList(), emptyList(), false))) {
            val mine = group.ofRound.first { it.you }
            visual.release(1, 30_000, Game.Slingshot.metres(mine.points!!))
            visual.others = stones(group, 1)
            // place and landing points are one source: as many stones lie further as the place says
            assertEquals(mine.place - 1, visual.others.count { it.metres > visual.shotMetres })
            assertEquals(count - if (count > 6) 2 else 1, visual.others.size)
            visual.launch(30_000)
            val ui = SlingshotUi(SlingshotUiPhase.PLAYING, null, state, 160, 4, false, null, ErgLabel.PM5, ConnectionDot.CONNECTED, ConnectionDot.CONNECTED, false, null)
            for ((tag, after) in listOf("vlucht" to 1_200L, "landing" to 4_000L)) {
                shot("$tag-$count", 822, 369) {
                    SlingshotScreen(ui, visual, now = { 30_000 + after }, startMs = { 0 }, onStop = {}, onUseDemo = {}, onRetry = {}, groupPlace = placeLine(group))
                }
            }
        }
    }
}
