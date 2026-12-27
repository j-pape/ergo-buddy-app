package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.ui.app.RaceOpponentChoice
import nl.ergobuddy.ui.app.RaceSetup
import nl.ergobuddy.ui.components.MinutesSeconds
import nl.ergobuddy.ui.race.RacePage
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The entry of a time in minutes and seconds: the buttons, the carry, the limits, what a screen reader says, and the pictures on the Race page. */
@OptIn(ExperimentalComposeUiApi::class)
class MinutesSecondsTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "time-entry").apply { mkdirs() }

    private var total = 7 * 60 + 43
    private fun harness(range: IntRange = 320..840) = UiHarness(width = 720, height = 900, density = 2f) {
        var t by remember { mutableStateOf(total) }
        Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { MinutesSeconds(t, range, { t = it; total = it }) }
    }

    private fun UiHarness.byDescription(text: String): SemanticsNode =
        assertNotNull(nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { d -> d == text } == true }, "no '$text'")

    @Test fun theButtonsStepAndCarryAndASplitStaysInTheLimits() {
        total = 7 * 60 + 43
        val h = harness()
        h.frames(8)
        h.click(h.byDescription("Vijf seconden erbij")); assertEquals(7 * 60 + 45, total)
        h.click(h.byDescription("Vijf seconden erbij")); assertEquals(7 * 60 + 50, total)
        h.click(h.byDescription("Vijf seconden erbij")); assertEquals(7 * 60 + 55, total)
        h.click(h.byDescription("Vijf seconden erbij")); assertEquals(8 * 60, total, "past 55 the minute goes along")
        h.click(h.byDescription("Vijf seconden eraf")); assertEquals(7 * 60 + 55, total, "below 0 it goes back")
        h.click(h.byDescription("Eén minuut erbij")); assertEquals(8 * 60 + 55, total)
        h.click(h.byDescription("Eén minuut eraf")); h.click(h.byDescription("Eén minuut eraf")); assertEquals(6 * 60 + 55, total)
        h.close()
    }

    @Test fun aScreenReaderHearsTheValuesAndTheActions() {
        total = 7 * 60 + 5
        val h = harness()
        h.frames(8)
        h.byDescription("Minuten, 7"); h.byDescription("Seconden, 5")
        h.byDescription("Eén minuut erbij"); h.byDescription("Eén minuut eraf"); h.byDescription("Vijf seconden erbij"); h.byDescription("Vijf seconden eraf")
        h.close()
    }

    @Test fun tappingANumberOpensAFieldForIt() {
        total = 7 * 60 + 5
        val h = harness()
        h.frames(8)
        h.click(h.byDescription("Minuten, 7"))
        assertTrue(h.nodes().any { it.config.getOrNull(SemanticsProperties.EditableText) != null }, "a text field to type in")
        h.close()
    }

    private fun shot(name: String, w: Int, h: Int, fontScale: Float, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(w * 2, h * 2, Density(2f, fontScale)) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { content() } } }
        try {
            var nanos = scene.settle(); nanos = scene.settle(nanos, steps = 4)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    @Test fun pictures() {
        // a target time chosen on the Race page, with an FTP (the suggestion and its badge), without one (the default), and a time stepped to
        val withFtp = RaceSetup(RaceCourse.M2000, RaceOpponentChoice.TARGET)
        val stepped = withFtp.copy(targetMs = 7 * 60_000L + 40_000)
        for ((label, setup, ftp) in listOf(Triple("ftp", withFtp, 200), Triple("zonder-ftp", RaceSetup(RaceCourse.M2000, RaceOpponentChoice.TARGET), null), Triple("ingesteld", stepped, 200))) {
            for ((w, h, landscape) in listOf(Triple(360, 740, false), Triple(740, 360, true))) for (fs in listOf(1f, 2f)) {
                shot("race-$label-${if (landscape) "liggend" else "staand"}${if (fs > 1f) "-200" else ""}", w, h, fs) {
                    RacePage(setup, emptyMap(), ftp, landscape, { 0 }, {}, {}, {}, onGroup = {}, groupLinked = false)
                }
            }
        }
        // the page at 200 % text, scrolled down to the entry (portrait and landscape)
        for (landscape in listOf(false, true)) ReferencePhone.shot(dir, "race-ftp-200-bij-de-invoer${if (landscape) "-liggend" else ""}", landscape, fontScale = 2f, scroll = if (landscape) 3 else 4) {
            Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { RacePage(withFtp, emptyMap(), 200, landscape, { 0 }, {}, {}, {}, onGroup = {}, groupLinked = false) }
        }
        shot("losse-invoer-360", 360, 300, 1f) { Box(Modifier.padding(8.dp)) { MinutesSeconds(7 * 60 + 40, 320..840, {}) } }
        shot("losse-invoer-200", 360, 420, 2f) { Box(Modifier.padding(8.dp)) { MinutesSeconds(7 * 60 + 40, 320..840, {}) } }
    }
}
