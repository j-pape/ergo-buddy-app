package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import nl.ergobuddy.group.GroupRoundsUi
import nl.ergobuddy.group.RoundsRow
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.group.GroupSlingshotResult
import nl.ergobuddy.ui.group.RestStandings
import nl.ergobuddy.ui.slingshot.SlingshotResultUi
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** The standings a group adds to Slingshot: in a rest, over the scene, and at the end. */
@OptIn(ExperimentalComposeUiApi::class)
class GroupSlingshotScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group-slingshot").apply { mkdirs() }

    private fun shot(name: String, width: Int, height: Int, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width * 2, height * 2, Density(2f, 1f)) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { content() } } }
        try {
            val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    private fun rows(count: Int) = listOf("Yara", "Noor", "Jij", "Milan", "Daan", "Lotte", "Tijn", "Saar").take(count)
        .mapIndexed { i, name -> RoundsRow(name, i + 1, name == "Jij", if (i == count - 1) null else 9_000 - i * 400) }

    @Test fun theStandings() {
        val rounds = GroupRoundsUi(3, rows(8), rows(8), final = false)
        for ((tag, w, h) in listOf(Triple("telefoon", 822, 369), Triple("700x330", 700, 330))) {
            shot("rust-$tag", w, h) { RestStandings(rounds) }
        }
        val own = SlingshotResultUi(nl.ergobuddy.core.slingshot.SlingshotAttempt(emptyList(), emptyList()), 0, false, null, null, saved = false, saveFailed = false)
        shot("uitslag", 411, 820) { GroupSlingshotResult(rounds, own, {}, {}) }
        shot("uitslag-liggend", 822, 369) { GroupSlingshotResult(rounds, own, {}, {}) }
    }
}
