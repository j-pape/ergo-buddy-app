package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.usage.UsageQuestionPage
import nl.ergobuddy.usage.UsageConsent
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The renewed question about counting, as the dialog on the home screen shows it (the same card as `ModalCard`: 22 dp padding, 640 dp wide at most):
 * both answers on the screen without scrolling, the same size, on a small phone and a large font, upright and on its side.
 */
@OptIn(ExperimentalComposeUiApi::class)
class UsageRenewedQuestionTest : ViewModelTestBase() {
    override val watchdogMs: Long = 600_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "meetellen-0.7.2").apply { mkdirs() }

    private class Phone(val name: String, val wDp: Int, val hDp: Int)

    private val phones = listOf(Phone("referentie", 369, 822), Phone("klein", 320, 568))

    @Test fun bothAnswersAreOnTheScreenTheSameSizeAndWork() {
        for (p in phones) for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 1.3f)) {
            val tag = "${p.name}-" + (if (landscape) "liggend" else "staand") + if (fontScale > 1f) "-130procent" else ""
            val wDp = if (landscape) p.hDp else p.wDp
            val hDp = if (landscape) p.wDp else p.hDp
            val answers = ArrayList<UsageConsent>()
            val h = UiHarness((wDp * 3f).toInt(), (hDp * 3f).toInt(), fontScale, 3f) {
                Box(Modifier.fillMaxSize().background(Palette.bg)) { UsageQuestionPage { answers += it } }
            }
            try {
                h.frames()
                val bytes = h.scene.render(h.scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                File(dir, "vraag-$tag.png").writeBytes(bytes)
                assertTrue(bytes.size > 5_000, tag)
                val yes = assertNotNull(h.findText("Ja, prima"), tag)
                val no = assertNotNull(h.findText("Nee, liever niet"), tag)
                assertNotNull(h.findText("Mogen we meetellen?"))
                assertNotNull(h.findText("Nieuw: we tellen ook hoe vaak de app wordt geopend en of je alleen of in een groep roeit. Daarom vragen we het nog een keer."), tag)
                val yesButton = assertNotNull(yes.parent)
                val noButton = assertNotNull(no.parent)
                assertEquals(yesButton.size, noButton.size, "$tag: the same size")
                for (n in listOf(yesButton, noButton)) {
                    assertTrue(n.boundsInRoot.left >= 0f && n.boundsInRoot.right <= wDp * 3f && n.boundsInRoot.top >= 0f && n.boundsInRoot.bottom <= hDp * 3f, "$tag: on the screen without scrolling: ${n.boundsInRoot}")
                }
                // the question text is on the screen too
                val title = assertNotNull(h.findText("Mogen we meetellen?"))
                assertTrue(title.boundsInRoot.top >= 0f && title.boundsInRoot.height >= title.size.height, "$tag: the title is whole")
                // "Nee" on top (or on the left), "Ja" last, and a screen reader meets them in the order they are seen
                if (landscape) assertTrue(noButton.boundsInRoot.left < yesButton.boundsInRoot.left, "$tag: no on the left") else assertTrue(noButton.boundsInRoot.top < yesButton.boundsInRoot.top, "$tag: no on top")
                val readingOrder = h.nodes().flatMap { h.texts(it) }
                assertTrue(readingOrder.indexOf("Nee, liever niet") < readingOrder.indexOf("Ja, prima"), "$tag: reading order $readingOrder")
                h.click(yesButton)
                h.click(noButton)
                assertEquals(listOf(UsageConsent.YES, UsageConsent.NO), answers, tag)
            } finally { h.close() }
        }
    }

    @Test fun theQuestionIsAskedOnTheHomeScreenOnlyAndNeverOnTopOfAnotherQuestion() {
        val home = nl.ergobuddy.ui.app.Screen.Tab(nl.ergobuddy.ui.app.NavItem.DASHBOARD)
        assertTrue(showUsageQuestion(true, home, otherQuestion = false))
        assertTrue(!showUsageQuestion(false, home, otherQuestion = false), "not due: answered")
        assertTrue(!showUsageQuestion(true, home, otherQuestion = true), "another question first")
        val elsewhere = listOf(
            nl.ergobuddy.ui.app.Screen.Tab(nl.ergobuddy.ui.app.NavItem.WORKOUTS), nl.ergobuddy.ui.app.Screen.Tab(nl.ergobuddy.ui.app.NavItem.SETTINGS),
            nl.ergobuddy.ui.app.Screen.Group, nl.ergobuddy.ui.app.Screen.GroupWorkout(1), nl.ergobuddy.ui.app.Screen.GroupRace(1), nl.ergobuddy.ui.app.Screen.GroupBingo(1),
            nl.ergobuddy.ui.app.Screen.GroupTug(1), nl.ergobuddy.ui.app.Screen.Race, nl.ergobuddy.ui.app.Screen.RacePair,
        )
        for (screen in elsewhere) assertTrue(!showUsageQuestion(true, screen, otherQuestion = false), "$screen")
    }
}
