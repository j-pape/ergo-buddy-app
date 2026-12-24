package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import nl.ergobuddy.core.group.FinalResult
import nl.ergobuddy.core.group.FinalRow
import nl.ergobuddy.core.group.MemberId
import nl.ergobuddy.core.group.OwnBlock
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.group.KeepWorkoutCard
import nl.ergobuddy.storage.CustomWorkoutRepository
import nl.ergobuddy.group.WorkoutOffer
import nl.ergobuddy.group.KeptWorkouts
import nl.ergobuddy.group.FakeWorkouts
import nl.ergobuddy.group.FakeText
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.group.GroupResultScreen
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The result on the reference phone lying down: the own row, the buttons and the own blocks are in sight without scrolling. */
@OptIn(ExperimentalComposeUiApi::class)
class GroupResultFitTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L

    private fun result(count: Int, mine: Int, blocks: Int): FinalResult {
        val rows = (0 until count).map {
            FinalRow(MemberId("m$it"), "Roeier${it + 1}", it == mine, it, it + 1, 96 - it, it == 1, null, if (it == 0) listOf(1, 3) else emptyList(), "R$it")
        }
        return FinalResult(rows, 1, 92, false, (1..blocks).map { OwnBlock(it, 60 + it % 7 * 5, false) })
    }

    /** A phone in pixels; the second one is a smaller one (1080 x 2340 at 440 dpi, 393 x 851 dp). */
    private class Phone(val short: Int, val long: Int, val density: Float)
    private val phones = listOf(Phone(ReferencePhone.SHORT, ReferencePhone.LONG, ReferencePhone.DENSITY), Phone(1080, 2340, 2.75f))

    private fun check(
        name: String, result: FinalResult, landscape: Boolean, fontScale: Float, vararg visible: String,
        keep: @androidx.compose.runtime.Composable () -> Unit = {},
    ) = phones.forEachIndexed { i, phone -> check("$name-$i", phone, result, landscape, fontScale, visible, keep).close() }

    private fun check(
        name: String, phone: Phone, result: FinalResult, landscape: Boolean, fontScale: Float, visible: Array<out String>,
        keep: @androidx.compose.runtime.Composable () -> Unit,
    ): UiHarness {
        val width = if (landscape) phone.long else phone.short
        val height = if (landscape) phone.short else phone.long
        val ui = UiHarness(width, height, fontScale, phone.density) {
            CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) {
                Box(Modifier.fillMaxSize()) {
                    GroupResultScreen(result, "Pyramide", 960_000, List(result.ownBlocks.size) { "Drempel" }, "Jos", {}, {}, keep = keep)
                }
            }
        }
        ui.frames()
        val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group").apply { mkdirs() }
        ui.scene.render(10_000_000_000).use { img -> File(dir, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes }) }
        for (text in visible) {
            val node = assertNotNull(ui.findText(text), "$name: no \"$text\"")
            val bounds = node.boundsInRoot
            assertTrue(bounds.height >= node.size.height - 1 && bounds.bottom <= height, "$name: \"$text\" is cut off: $bounds, ${node.size}")
        }
        return ui
    }

    @Test
    fun sixRowersAllFit() {
        check("uitslag-fit-6", result(6, 3, 4), true, 1f, "Roeier1", "Jij", "Roeier6", "Klaar", "Mijn workout", "Drempel 4 80%")
    }

    @Test
    fun theOwnRowIsInSightAmongTwenty() {
        for (mine in listOf(0, 9, 16, 19)) check("uitslag-fit-20-$mine", result(20, mine, 4), true, 1f, "Jij", "Klaar", "Alle 20 bekijken")
        check("uitslag-fit-20-large", result(20, 16, 4), true, 1.3f, "Jij", "Klaar")
        check("uitslag-fit-20-portrait", result(20, 16, 4), false, 1f, "Jij", "Klaar")
    }

    @Test
    fun manyBlocksAreNotAWallOfChips() {
        for (phone in phones) {
            val ui = check("uitslag-fit-hiit", phone, result(6, 3, 16), true, 1f, arrayOf("Jij", "Zwakste blok: Drempel 7, 60% in je doel.", "Klaar")) {}
            assertNull(ui.findText("Drempel 1 65%"))
            ui.close()
        }
    }

    @Test
    fun theQuestionToKeepTheWorkoutIsInSightAndNotInTheWay() {
        val kept = KeptWorkouts(FakeText(), CustomWorkoutRepository(FakeWorkouts()), { 0 })
        val document = """{"schemaVersion":1,"name":"Van Mark","steps":[{"type":"block","kind":"interval","name":"Werk",""" +
            """"length":{"type":"time","seconds":77}}]}"""
        val offer = WorkoutOffer(KeptWorkouts.key(document), "Van Mark", document, "Mark")
        kotlinx.coroutines.runBlocking { kept.remember(offer) }
        check("uitslag-fit-bewaren", result(20, 16, 4), true, 1f, "Jij", "Klaar", "Bewaar", "Niet nu") { KeepWorkoutCard(kept, offer.key) {} }
    }

    @Test
    fun theShortListKeepsTheOwnRowAndSaysHowManyAreLeftOut() {
        val shown = nl.ergobuddy.ui.group.around((1..20).toList(), 16)
        kotlin.test.assertEquals(listOf<Any?>(1, 2, 3, 12, 16, 17, 18, 2), shown)
    }
}
