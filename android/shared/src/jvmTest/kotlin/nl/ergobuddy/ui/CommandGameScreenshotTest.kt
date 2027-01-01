package nl.ergobuddy.ui

import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.language.Language
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.command.CommandOrder
import nl.ergobuddy.core.command.CommandRun
import nl.ergobuddy.core.command.CommandSeries
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.ui.game.command.CommandBuild
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.FrameUi
import nl.ergobuddy.ui.game.frame.GameFrameScreen
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Commando on the frame: the run drives the scene; pictures of an order, of "Goed zo!" and of "Gefopt!" at 700 x 330 and iPhone size. */
@OptIn(ExperimentalComposeUiApi::class)
class CommandGameScreenshotTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "command").apply { mkdirs() }

    private class Rower(seed: Long) {
        val run = CommandRun(seed, 200)
        var t = 0L
        var strokes = 0
        var lastAt = 0L
        var percent = 75.0
        fun tick() = run.update(t, Effort(percent, percent * 2, percent, strokes, false, if (strokes == 0) null else t - lastAt))
        fun stroke(percent: Double = 75.0, interval: Long = 2500) {
            val end = t + interval
            while (t + 100 < end) { t += 100; tick(); run.spoken(VoiceTemplates.of(Language.DUTCH)) }
            t = end; strokes++; lastAt = t; this.percent = percent; tick(); run.spoken(VoiceTemplates.of(Language.DUTCH))
        }
        fun toOrder() { tick(); var g = 0; while (run.call == null && g++ < 40) stroke() }
    }

    private fun shot(name: String, w: Int, h: Int, r: Rower, insets: PaddingValues = PaddingValues(0.dp)) {
        val ui = FrameUi(
            FramePhase.PLAYING, null, r.t, 600_000, Effort(r.percent, r.percent * 2, r.percent, r.strokes, false, 0), spm = 24, heartRate = 150, heartRateZone = 3, heartRateBar = 0.5f,
            splitSec = 125, watts = 170, ergLabel = ErgLabel.PM5, ergDot = ConnectionDot.CONNECTED, hrDot = ConnectionDot.CONNECTED,
        )
        val scene = ImageComposeScene(w * 3, h * 3, Density(3f, 1f)) {
            ErgoTheme(1f) { GameFrameScreen(ui, r.run, CommandBuild.scene, now = { r.t }, startMs = { 0L }, effort = { ui.effort }, onStop = {}, onUseDemo = {}, onRetry = {}, insets = insets) }
        }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 8)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000)
        } finally { scene.close() }
    }

    @Test fun pictures() {
        val iphone = PaddingValues(start = 47.dp, top = 0.dp, end = 47.dp, bottom = 21.dp)
        // an order with commando, done: first the order, then "Goed zo!"
        val seed = (1L..500L).first { CommandSeries(it).call(1).withCommand && CommandSeries(it).call(1).order == CommandOrder.STRONGER }
        val a = Rower(seed)
        a.toOrder()
        assertNotNull(a.run.call)
        shot("order-700x330", 700, 330, a)
        shot("order-iphone", 844, 390, a, iphone)
        // the wide screen of a 20:9 phone, with room for its camera on the left
        val wide = PaddingValues(start = 40.dp)
        shot("order-wide", 920, 414, a, wide)
        var g = 0
        while (a.run.reaction == null && g++ < 6) a.stroke(110.0)
        shot("goed-zo-700x330", 700, 330, a)
        // an order without commando, done anyway: "Gefopt!"
        val seed2 = (1L..100_000L).first { !CommandSeries(it).call(1).withCommand && CommandSeries(it).call(1).order == CommandOrder.STRONGER }
        val b = Rower(seed2)
        b.toOrder()
        shot("order-zonder-700x330", 700, 330, b)
        g = 0
        while (b.run.reaction == null && g++ < 6) b.stroke(110.0)
        shot("gefopt-700x330", 700, 330, b)
        shot("gefopt-iphone", 844, 390, b, iphone)
        shot("gefopt-wide", 920, 414, b, wide)
    }
}
