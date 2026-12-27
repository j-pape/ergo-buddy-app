package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.command.CommandMood
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.command.CommandMeterUi
import nl.ergobuddy.ui.command.CommandPlayerUi
import nl.ergobuddy.ui.command.CommandScene
import nl.ergobuddy.ui.command.CommandSceneUi
import nl.ergobuddy.ui.command.ORDER_WIDTH
import nl.ergobuddy.ui.command.measureOrder
import nl.ergobuddy.ui.command.orderStyle
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.LocalFont
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The scene of Commando at 700x330, at the size of an iPhone and of a wide 20:9 phone; PNGs go to `command/`. */
@OptIn(ExperimentalComposeUiApi::class)
class CommandSceneScreenshotTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "command").apply { mkdirs() }

    private val names = listOf("Yara", "Noor", "Milan", "Daan", "Lotte", "Sem", "Fenna", "Tijn", "Saar", "Bram", "Lieke", "Jesse", "Roos", "Thijs", "Eva", "Niels", "Mila", "Gijs", "Maximiliaan")

    private fun players(out: Int) = listOf(CommandPlayerUi("me", "JIJ", true, false)) +
        names.mapIndexed { i, n -> CommandPlayerUi("p$i", n, false, i >= names.size - out) }

    private fun rate(v: Double, from: Double? = null, to: Double? = null) = CommandMeterUi("TEMPO", v, 24.0, "${v.toInt()} /min", from, to)

    private fun power(v: Double, from: Double? = null, to: Double? = null) = CommandMeterUi("KRACHT", v, 192.0, "${v.toInt()} W", from, to)

    private fun order(words: String, players: List<CommandPlayerUi> = emptyList(), used: Int = 2, allowed: Int = 3) = CommandSceneUi(
        CommandMood.ORDER, 0, "BEVEL 7", words, rate(24.0), power(188.0), "JOUW HALEN", strokesAllowed = allowed, strokesUsed = used, players = players,
        footer = if (players.isEmpty()) "" else "Nog ${players.count { !it.out }} van ${players.size} over · wie af is zit in het water bij het badeendje",
    )

    /** The clock of a picture starts at 10 s and runs 320 ms before the state of the picture begins. */
    private val begin = 10_320L

    /** Shows [before] (or [ui]) briefly, then plays [ui] for [atMs] and returns the picture as PNG. */
    private fun render(ui: CommandSceneUi, atMs: Long, w: Int, h: Int, before: CommandSceneUi? = null, reduced: Boolean = false): ByteArray {
        var now = 10_000L
        var shown by mutableStateOf(before ?: ui.copy(sinceMs = now))
        val scene = ImageComposeScene(w * 2, h * 2, Density(2f)) {
            ErgoTheme(1f) {
                Row(Modifier.fillMaxSize()) {
                    CommandScene(shown, { now }, modifier = Modifier.fillMaxHeight().fillMaxWidth(590f / 822f), reducedMotion = reduced)
                }
            }
        }
        try {
            var nanos = 0L
            fun step() {
                now += 40
                nanos += 40_000_000
                scene.render(nanos).close()
            }
            repeat(8) { step(); Thread.sleep(20) }
            val start = now
            shown = ui.copy(sinceMs = start)
            while (now - start < atMs) step()
            nanos += 1_000_000
            return scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
        } finally {
            scene.close()
        }
    }

    private fun shot(name: String, ui: CommandSceneUi, atMs: Long = 700, before: CommandSceneUi? = null, reduced: Boolean = false) {
        for ((size, dims) in listOf("700x330" to (700 to 330), "iphone" to (844 to 390), "wide" to (920 to 414))) {
            val bytes = render(ui, atMs, dims.first, dims.second, before, reduced)
            assertTrue(bytes.size > 10_000)
            File(dir, "$name-$size.png").writeBytes(bytes)
        }
    }

    @Test fun `orders and waiting`() {
        shot("1-wacht", CommandSceneUi(CommandMood.MEASURING, 0, "BEVEL 1", "Roei rustig door", rate(24.0), power(192.0), "JOUW HALEN", note = "nog 6 s tot het eerste bevel", strokesAllowed = 4))
        // the whistle is at the mouth 700 ms before the end of its 9 s
        shot("2-fluitje", CommandSceneUi(CommandMood.MEASURING, 0, "BEVEL 1", "Roei rustig door", rate(24.0), power(192.0), "JOUW HALEN"), atMs = 18_000 - 620 - begin)
        shot("3-roepen", order("Commando: sneller!", used = 0, allowed = 4))
        shot("4-wachten", order("Krachtiger!"), atMs = 2_600)
        shot("5-minder-krachtig", order("Commando: minder krachtig!"))
        shot("6-sneller-en-krachtiger", order("Commando: sneller en krachtiger!", used = 1, allowed = 2))
    }

    @Test fun verdicts() {
        fun verdict(mood: CommandMood, title: String, sub: String, rate: CommandMeterUi, power: CommandMeterUi, footer: String = "", allowed: Int = 3) =
            CommandSceneUi(mood, 0, "BEVEL 9", title, rate, power, "JOUW HALEN", sub = sub, strokesAllowed = allowed, strokesUsed = allowed, footer = footer)
        shot("7-goed-zo", verdict(CommandMood.DONE, "Goed zo!", "Commando: sneller. Dat deed je.", rate(28.0, from = 27.0), power(188.0)), atMs = 1_200)
        shot("8-goed-gehoord", verdict(CommandMood.HEARD, "Goed gehoord!", "Geen commando: je ging gewoon door.", rate(24.0), power(195.0, from = 220.8)), atMs = 400)
        shot(
            "9-gefopt", verdict(CommandMood.FOOLED, "Gefopt!", "Geen commando, maar jij ging krachtiger. Je bent af.", rate(25.0), power(232.0, from = 220.8), "Je hield het 12 bevelen vol.\nRoei rustig door en kijk mee. De anderen gaan verder.", allowed = 0),
            atMs = 1_100,
        )
        shot("9b-niet-gedaan", verdict(CommandMood.MISSED, "Je bent af!", "Het bevel was met commando, maar je deed het niet.", rate(24.0, from = 27.0), power(190.0)), atMs = 1_900)
        shot("9c-gefopt-lang", verdict(CommandMood.FOOLED, "Gefopt!", "Geen commando, maar jij ging sneller en krachtiger. Je bent af.", rate(28.0, from = 27.0), power(232.0, from = 220.8)))
    }

    @Test fun lives() {
        val two = order("Commando: sneller!", used = 0).copy(lives = 2)
        fun gefopt(lives: Int) = CommandSceneUi(
            CommandMood.FOOLED, 0, "BEVEL 9", "Gefopt!", rate(25.0), power(232.0, from = 220.8), "JOUW HALEN",
            sub = "Geen commando, maar jij voerde het uit. Nog $lives levens.", lives = lives,
        )
        // the moment a heart breaks
        shot("13-hartje-breekt", gefopt(2), atMs = 360, before = gefopt(3).copy(mood = CommandMood.ORDER, words = "Krachtiger!", sinceMs = 10_000, sub = ""))
        shot("14-twee-levens", two)
        shot("15-knie", gefopt(1), atMs = 1_000)
        shot("16-groep-een-leven", order("Sneller!", players(6)).copy(lives = 1))
    }

    @Test fun group() {
        shot("10-groep", order("Commando: sneller en krachtiger!", players(9)))
        shot("11-zinken", order("Langzamer!", players(10)), atMs = 480, before = order("Langzamer!", players(8)).copy(sinceMs = 10_000))
        shot("12-rustig-beeld", order("Vol kracht!", players(4)), reduced = true)
    }

    @Test fun `the sergeant and the balloon give no hint whether commando was said`() {
        // only the words may differ: left of the balloon every pixel is the same, at any time
        for (atMs in listOf(80L, 700L, 2_500L)) {
            val a = sergeantPixels(render(order("Commando: sneller!"), atMs, 700, 330))
            val b = sergeantPixels(render(order("Sneller!"), atMs, 700, 330))
            assertContentEquals(a, b, "at $atMs ms")
        }
    }

    /** The pixels of the left 135 of the 590 design units. */
    private fun sergeantPixels(png: ByteArray): ByteArray {
        val bitmap = Bitmap.makeFromImage(Image.makeFromEncoded(png))
        val info = bitmap.imageInfo
        val all = bitmap.readPixels(info, info.minRowBytes, 0, 0)!!
        val row = info.minRowBytes
        val width = (700 * 2 * 590 / 822) * 135 / 590 * info.bytesPerPixel
        val out = ByteArray(width * info.height)
        for (y in 0 until info.height) all.copyInto(out, y * width, y * row, y * row + width)
        return out
    }

    @Test fun `every order fits on two lines of the same size`() {
        val words = listOf("sneller", "langzamer", "krachtiger", "minder krachtig", "sneller en krachtiger", "vol kracht", "stop", "houd vast")
        val all = words.flatMap { w -> listOf("Commando: $w!", w.replaceFirstChar { it.uppercase() } + "!") } + "Roei rustig door"
        var checked = 0
        val scene = ImageComposeScene(100, 100, Density(2f)) {
            ErgoTheme(1f) {
                val measurer = rememberTextMeasurer()
                val font = LocalFont.current
                checked = 0
                for (text in all) {
                    val w = (ORDER_WIDTH * 2).toInt()
                    val layout = measurer.measure(text, orderStyle(font), maxLines = 2, constraints = Constraints(minWidth = w, maxWidth = w))
                    assertTrue(!layout.hasVisualOverflow, text)
                    // no word is broken in two
                    for (line in 0 until layout.lineCount - 1) assertEquals(' ', text[layout.getLineEnd(line) - 1], text)
                    // the scene draws exactly this, at the full size
                    assertEquals(layout.size, measureOrder(measurer, font, text, 2f).size, text)
                    checked++
                }
                val long = measureOrder(measurer, font, "Commando: veel sneller en ook een heel stuk krachtiger dan daarnet!", 2f)
                assertTrue(!long.hasVisualOverflow && long.lineCount <= 3, "long")
            }
        }
        try {
            repeat(5) { scene.render(it * 40_000_000L).close(); Thread.sleep(20) }
        } finally {
            scene.close()
        }
        assertEquals(all.size, checked)
    }
}
