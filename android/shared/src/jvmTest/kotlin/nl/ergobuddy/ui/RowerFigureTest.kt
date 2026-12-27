package nl.ergobuddy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.race.RowerPainter
import nl.ergobuddy.ui.race.RowerLook
import nl.ergobuddy.ui.race.drawRower
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The poses of the little rower, its place on the metre scale, and a sheet of the phases for the eye. */
@OptIn(ExperimentalComposeUiApi::class)
class RowerFigureTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "rower").apply { mkdirs() }

    @Test fun theFrontOfTheMachineLiesOnTheDistanceWhateverThePhaseAndTheSize() {
        for (w in listOf(40f, 100f, 157.5f)) {
            val left = RowerLook.leftOf(500f, w)
            assertEquals(500f, left + RowerLook.MEASURING_X * w / RowerLook.BOX_W, 0.001f)
        }
    }

    @Test fun theSheetOfTheFivePhasesTheGhostAndTheOthers() {
        val scene = ImageComposeScene(1000, 360, Density(1f)) {
            ErgoTheme(1f) {
                Box(Modifier.fillMaxSize().background(Color(0xFFE5EEFB))) {
                    val painter = remember { RowerPainter() }
                    Canvas(Modifier.fillMaxSize()) {
                        val w = 160f
                        val water = Color(0xFFE5EEFB)
                        for ((i, phase) in listOf(0f, 0.12f, 0.25f, 0.4f, 0.55f, 0.7f, 0.85f).withIndex()) {
                            drawRower(painter, 10f + 125f * (i + 1), 80f, 125f, phase, 24f, Color.White, Color(0xFFFF9A4A), own = true, ghost = false)
                        }
                        drawRower(painter, 20f + w, 190f, w, 0.3f, 24f, water, Color(0xFFB58CF0), own = false, ghost = false)
                        drawRower(painter, 20f + 2 * w, 190f, w, 0.3f, 24f, water, Color(0xFF4FD6A6), own = false, ghost = true)
                        drawRower(painter, 20f + 3 * w, 190f, 70f, 0.5f, 24f, water, Color(0xFFF58FB5), own = false, ghost = false)
                        drawRower(painter, 20f + 4 * w, 190f, 46f, 0.5f, 24f, water, Color(0xFFFFD24D), own = false, ghost = false)
                    }
                }
            }
        }
        try {
            val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "fases.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000)
        } finally { scene.close() }
    }
}
