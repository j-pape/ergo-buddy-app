package nl.ergobuddy.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import nl.ergobuddy.ui.components.Edges
import nl.ergobuddy.language.AppLanguage
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.components.LocalLanguage
import nl.ergobuddy.ui.components.RootInsets
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * A real phone as the standard screenshot size: 1200x2670 px at density 3.25 (520 dpi) = 369x822 dp portrait and 822x369 dp landscape, with the
 * system bars captured over adb (status bar 140 px, 3-button navigation bar 153 px at the bottom or on the right, camera cutout 140 px).
 * Earlier screenshot tests used wider screens (400 dp and more), which hid squeezed texts.
 */
@OptIn(ExperimentalComposeUiApi::class)
object ReferencePhone {
    const val DENSITY = 3.25f
    const val SHORT = 1200
    const val LONG = 2670

    /** All phone-size screenshots go to one folder. */
    val dir: File get() = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "telefoon")

    val portraitInsets = RootInsets(statusBars = Edges(top = 140), navigationBars = Edges(bottom = 153), cutout = Edges(top = 140))
    val landscapeInsets = RootInsets(statusBars = Edges(top = 140), navigationBars = Edges(right = 153), cutout = Edges(left = 140))

    fun insets(landscape: Boolean) = if (landscape) landscapeInsets else portraitInsets

    /** Renders [content] on the phone and writes `<dir>/<name>[-staand].png`; every rendered image is released again. */
    fun shot(
        dir: File, name: String, landscape: Boolean, fontScale: Float = 1f,
        /** Scroll the middle of the screen down this many wheel steps before the picture, to show what is below the fold. */
        scroll: Int = 0,
        content: @Composable () -> Unit,
    ) {
        dir.mkdirs()
        val (w, h) = if (landscape) LONG to SHORT else SHORT to LONG
        val scene = ImageComposeScene(w, h, Density(DENSITY, fontScale)) {
            ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides insets(landscape).toAppInsets(), LocalLanguage provides AppLanguage.current) { content() } }
        }
        try {
            var nanos = scene.settle()
            repeat(scroll) {
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(w * 0.6f, h * 0.5f), scrollDelta = Offset(0f, 10f))
                scene.render(nanos).close()
                nanos += 100_000_000L
            }
            if (scroll > 0) nanos = scene.settle(nanos, steps = 2)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name${if (landscape) "" else "-staand"}.png").writeBytes(bytes)
        } finally { scene.close() }
    }
}
