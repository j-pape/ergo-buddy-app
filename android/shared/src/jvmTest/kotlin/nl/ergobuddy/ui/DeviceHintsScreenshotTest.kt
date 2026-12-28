package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.devices.NothingFoundCard
import nl.ergobuddy.ui.devices.SearchHint
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The two search cards with the machine tips (PM5, RP3): readable in portrait and landscape, also with a large font. */
@OptIn(ExperimentalComposeUiApi::class)
class DeviceHintsScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 600_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "apparaten-tips").apply { mkdirs() }
    private val rp3 = "RP3: laat de USB-kabel aangesloten op een tablet, telefoon of powerbank. Zonder stroom is de RP3 niet te vinden."
    private val pm5 = "Concept2 PM5: druk op Menu en dan op Aansluiten (Connect). Kies hier het nummer dat op je monitor staat."

    @Test fun theMachineTipsStayReadable() {
        for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 1.3f)) {
            val tag = (if (landscape) "liggend" else "staand") + if (fontScale > 1f) "-130procent" else ""
            // the page scrolls, so the scene is tall enough for both cards: it shows how long they get at the width of the phone
            val (wDp, hDp) = if (landscape) 822 to 700 else 369 to 1100
            val h = UiHarness((wDp * 3.25f).toInt(), (hDp * 3.25f).toInt(), fontScale, 3.25f) {
                Column(Modifier.padding(16.dp)) {
                    SearchHint()
                    Spacer(Modifier.height(12.dp))
                    NothingFoundCard()
                }
            }
            try {
                h.frames()
                val bytes = h.scene.render(h.scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                File(dir, "tips-$tag.png").writeBytes(bytes)
                assertTrue(bytes.size > 5_000, tag)
                for (text in listOf(rp3, pm5)) {
                    // the hint and the card both show it, the whole text inside the screen
                    val nodes = h.nodes().filter { n -> h.texts(n).any { it == text } }
                    assertTrue(nodes.size == 2, "$tag: the tip is on both cards")
                    for (n in nodes) assertTrue(n.boundsInRoot.left >= 0f && n.boundsInRoot.right <= wDp * 3.25f, "$tag: inside the width")
                }
                assertNotNull(h.findText("Niets gevonden"))
            } finally { h.close() }
        }
    }
}
