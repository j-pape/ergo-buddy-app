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
        GroupStep.InLobby(Lobby("ABCD2345", "Pyramide 4×4", 1920, null, starter, members(count).mapIndexed { i, m -> m.copy(self = i == 0, starter = starter && i == 0) }, ConnectionState.Online)),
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

    @Test fun theSettingsPageInEveryShape() {
        for (p in phones) for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 2f)) {
            var shared: String? = null
            val h = harness(p, landscape, fontScale) { ShareAppPage(landscape, { shared = it; true }, {}) }
            try {
                h.frames()
                h.png("instellingen-${p.name}-${tag(landscape, fontScale)}")
                assertNotNull(h.findText("Link delen"))
                if (fontScale == 1f && !landscape) {
                    h.click(h.findText("Link delen")!!)
                    val text = assertNotNull(shared)
                    assertTrue(AppLink.URL in text && text.startsWith("Ergo-Buddy, de trainingsapp voor je roeiergometer"), text)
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
                val height = ((if (landscape) p.wDp else p.hDp) * p.density).toInt()
                if (fontScale == 1f) {
                    // the code, the share button of the group and (for the starter) the start button stay in sight, and the link is not over them
                    val code = assertNotNull(h.findText("ABCD 2345"), what).boundsInRoot
                    val share = assertNotNull(h.findText("Deel de link"), what).boundsInRoot
                    assertTrue(code.bottom <= height && share.bottom <= height, "$what: $code $share")
                    assertFalse(link.boundsInRoot.overlaps(code) || link.boundsInRoot.overlaps(share), what)
                    if (starter) assertTrue(assertNotNull(h.findText("Start"), what).boundsInRoot.bottom <= height, what)
                }
                if (count == 2 || !landscape) h.png("wachtruimte-${p.name}-${tag(landscape, fontScale)}-${if (starter) "starter" else "gast"}")
                if (starter && fontScale == 1f && !landscape && p === phones[0]) {
                    h.click(link)
                    assertNotNull(h.findText("Link delen"), what)
                    h.png("wachtruimte-${p.name}-${tag(landscape, fontScale)}-kaart")
                    h.click(h.findText("Link delen")!!)
                    val text = assertNotNull(shared)
                    assertTrue(AppLink.URL in text, text)
                    assertFalse("ABCD" in text || "2345" in text, "never the group code: $text")
                }
                if (starter && landscape && count == 2) {
                    h.click(link)
                    h.png("wachtruimte-${p.name}-${tag(landscape, fontScale)}-kaart")
                }
            } finally { h.close() }
        }
    }
}
