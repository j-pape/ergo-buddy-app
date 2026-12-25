package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.group.GroupInitials
import nl.ergobuddy.group.ConnectionState
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.GroupUiState
import nl.ergobuddy.group.Lobby
import nl.ergobuddy.group.LobbyMember
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.group.GroupActions
import nl.ergobuddy.ui.group.GroupContext
import nl.ergobuddy.ui.group.GroupPage
import nl.ergobuddy.ui.settings.SettingsList
import nl.ergobuddy.ui.share.AppLink
import nl.ergobuddy.ui.share.AppQr
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import nl.ergobuddy.ui.share.ShareAppPage
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Passing the app on: Instellingen > Deel de app and the entry in the waiting room of a group, on two phone sizes, both ways round and at 200 % text. */
@OptIn(ExperimentalComposeUiApi::class)
class ShareAppScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 600_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "deel-de-app").apply { mkdirs() }

    /** A phone of [wDp] x [hDp] dp (portrait; swapped when [landscape]). */
    private data class Phone(val name: String, val wDp: Int, val hDp: Int, val density: Float)

    private val phones = listOf(Phone("referentie", 369, 822, 3.25f), Phone("klein", 320, 568, 3f))

    private fun harness(p: Phone, landscape: Boolean, fontScale: Float, content: @androidx.compose.runtime.Composable () -> Unit): UiHarness {
        val w = if (landscape) p.hDp else p.wDp
        val h = if (landscape) p.wDp else p.hDp
        return UiHarness((w * p.density).toInt(), (h * p.density).toInt(), fontScale, p.density) {
            Surface(Modifier.fillMaxSize(), color = Palette.bg) { Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { content() } }
        }
    }

    private fun UiHarness.png(name: String) {
        val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
        File(dir, "$name.png").writeBytes(bytes)
        assertTrue(bytes.size > 5_000, name)
    }

    private fun tag(landscape: Boolean, fontScale: Float) = (if (landscape) "liggend" else "staand") + if (fontScale > 1.5f) "-200procent" else ""

    private val choices = emptyList<nl.ergobuddy.ui.group.GroupChoice>()

    private fun members(count: Int): List<LobbyMember> {
        val names = listOf("Mark", "Sanne", "Annemarie-Louise", "Tom", "Eva", "Jos")
        val taken = LinkedHashSet<String>()
        return (0 until count).map { i ->
            val letters = GroupInitials.assign(names[i % names.size], i + 1, taken).also(taken::add)
            LobbyMember("m$i", names[i % names.size], self = i == 0, starter = i == 0, rowerConnected = i % 3 != 2, left = false, away = false, letters = letters, colour = i)
        }
    }

    private fun lobby(starter: Boolean, count: Int) = GroupUiState(
        GroupStep.InLobby(Lobby("23456789", "Pyramide 4×4", 1920, null, starter, members(count).mapIndexed { i, m -> m.copy(self = i == 0, starter = starter && i == 0) }, ConnectionState.Online)),
    )

    @Test fun theSettingsListHasTheRowAndItOpensThePage() {
        var opened: SettingsPage? = null
        val h = harness(phones[0], false, 1f) { SettingsList("Sanne") { opened = it } }
        try {
            h.frames()
            h.click(assertNotNull(h.findText("Deel de app")))
            assertEquals(SettingsPage.SHARE, opened)
        } finally { h.close() }
    }

    private fun UiHarness.codeNode() = nodes().firstOrNull { n ->
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("QR-code voor") } == true
    }

    /** The whole code is inside the visible area at the start position, at least 150 dp, and what is drawn there is exactly the matrix (a scanner reads it). */
    private fun UiHarness.assertCodeShown(what: String, p: Phone, landscape: Boolean) {
        val widthPx = ((if (landscape) p.hDp else p.wDp) * p.density).toInt()
        val heightPx = ((if (landscape) p.wDp else p.hDp) * p.density).toInt()
        val b = assertNotNull(codeNode(), "$what: no code").boundsInRoot
        assertTrue(b.left >= 0 && b.top >= 0 && b.right <= widthPx && b.bottom <= heightPx, "$what: the code is cut off: $b in $widthPx x $heightPx")
        assertTrue(b.width >= 150 * p.density - 1, "$what: too small: ${b.width}")
        val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
        val bitmap = Bitmap.makeFromImage(Image.makeFromEncoded(bytes))
        val cells = AppQr.SIZE + 2 * AppQr.QUIET_ZONE
        val cell = b.width / cells
        fun darkAt(cx: Int, cy: Int) = (bitmap.getColor((b.left + (cx + 0.5f) * cell).toInt(), (b.top + (cy + 0.5f) * cell).toInt()) and 0xFF) < 128
        for (y in 0 until AppQr.SIZE) for (x in 0 until AppQr.SIZE) {
            assertEquals(AppQr.dark(x, y), darkAt(x + AppQr.QUIET_ZONE, y + AppQr.QUIET_ZONE), "$what: module $x,$y")
        }
        for (i in 0 until cells) for (q in 0 until AppQr.QUIET_ZONE) {
            assertFalse(darkAt(i, q) || darkAt(q, i) || darkAt(i, cells - 1 - q) || darkAt(cells - 1 - q, i), "$what: quiet zone $i,$q")
        }
    }

    private fun heightOf(p: Phone, landscape: Boolean) = ((if (landscape) p.wDp else p.hDp) * p.density).toInt()

    @Test fun theSettingsPageInEveryShape() {
        for (p in phones) for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 2f)) {
            var shared: String? = null
            val h = harness(p, landscape, fontScale) { ShareAppPage(landscape, { shared = it; true }, {}) }
            try {
                h.frames()
                val what = "settings ${p.name} ${tag(landscape, fontScale)}"
                h.png("instellingen-${p.name}-${tag(landscape, fontScale)}")
                val button = assertNotNull(h.findText("Link delen"), what)
                if (fontScale == 1f) {
                    h.assertCodeShown(what, p, landscape)
                    // everything on one small screen, without scrolling
                    assertTrue(button.boundsInRoot.bottom <= heightOf(p, landscape), "$what: button ${button.boundsInRoot}")
                    assertTrue(assertNotNull(h.findText("Zit er iemand naast je?"), what).boundsInRoot.bottom <= heightOf(p, landscape), "$what: words")
                    if (!landscape) {
                        // the code first, the words under it
                        assertTrue(h.codeNode()!!.boundsInRoot.bottom <= h.findText("Zit er iemand naast je?")!!.boundsInRoot.top, what)
                        h.click(button)
                        val text = assertNotNull(shared)
                        assertTrue(AppLink.URL in text && text.startsWith("Ergo-Buddy, de trainingsapp voor je roeiergometer"), text)
                    }
                } else if (landscape || p === phones[0]) {
                    h.assertCodeShown(what, p, landscape)
                }
            } finally { h.close() }
        }
    }

    @Test fun theWaitingRoomHasASmallEntryThatDoesNotCrowdAnything() {
        for (p in phones) for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 2f)) for ((starter, count) in listOf(true to 2, false to 6)) {
            var shared: String? = null
            val state = lobby(starter, count)
            val h = harness(p, landscape, fontScale) {
                GroupPage(state, GroupContext("x", true, choices, 0) { 0 }, GroupActions(onShare = { shared = it; true }), landscape)
            }
            try {
                h.frames()
                val what = "${p.name} ${tag(landscape, fontScale)} starter $starter $count"
                val link = assertNotNull(h.findText("Heeft iemand de app nog niet?"), what)
                val height = heightOf(p, landscape)
                if (fontScale == 1f) {
                    // the code, the share button of the group and (for the starter) the start button stay in sight, and the link is not over them
                    val code = assertNotNull(h.findText("2345 6789"), what).boundsInRoot
                    val share = assertNotNull(h.findText("Deel de link"), what).boundsInRoot
                    assertTrue(code.bottom <= height && share.bottom <= height, "$what: $code $share")
                    assertFalse(link.boundsInRoot.overlaps(code) || link.boundsInRoot.overlaps(share), what)
                    if (starter) assertTrue(assertNotNull(h.findText("Start"), what).boundsInRoot.bottom <= height, what)
                    // landscape: next to the button, in its row, so that the people keep the height they have without it
                    if (landscape) {
                        val l = link.boundsInRoot
                        assertTrue(kotlin.math.abs(l.center.y - share.center.y) <= 6 && l.left >= share.right, "$what: link $l, button $share")
                    }
                }
                if (count == 2 || !landscape) h.png("wachtruimte-${p.name}-${tag(landscape, fontScale)}-${if (starter) "starter" else "gast"}")
                // in a portrait page at 200 % the link is below the fold: a person scrolls to it first, this test does not
                if (starter && link.boundsInRoot.height > 0 && link.boundsInRoot.bottom <= height) {
                    h.click(link)
                    h.png("wachtruimte-${p.name}-${tag(landscape, fontScale)}-kaart")
                    // the code is whole at the start position, also at large text on the small phone
                    h.assertCodeShown("dialog $what", p, landscape)
                    if (fontScale == 1f) {
                        val button = assertNotNull(h.findText("Link delen"), what)
                        assertTrue(button.boundsInRoot.bottom <= height, "dialog $what: $button")
                        assertTrue(assertNotNull(h.findText("Sluiten"), what).boundsInRoot.bottom <= height, "dialog $what: close")
                    }
                    if (fontScale == 1f && !landscape && p === phones[0]) {
                        h.click(h.findText("Link delen")!!)
                        val text = assertNotNull(shared)
                        assertTrue(AppLink.URL in text, text)
                        assertFalse("2345" in text || "6789" in text, "never the group code: $text")
                    }
                }
            } finally { h.close() }
        }
    }
}
