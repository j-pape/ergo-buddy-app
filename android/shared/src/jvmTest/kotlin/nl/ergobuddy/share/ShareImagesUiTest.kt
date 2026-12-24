package nl.ergobuddy.share

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import nl.ergobuddy.PngImage
import nl.ergobuddy.SaveOutcome
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.ReferencePhone
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.settle
import nl.ergobuddy.ui.share.PngSanitizer
import nl.ergobuddy.ui.share.ShareImagesButton
import nl.ergobuddy.ui.share.ShareImagesDialog
import nl.ergobuddy.ui.theme.ErgoTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The button and the preview: the switch is off at every opening and only there when there is heart rate, saving and sharing take both files at once. */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class ShareImagesUiTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "telefoon").apply { mkdirs() }

    private class Screen(record: SessionRecord, val sharing: FakeImageSharing, landscape: Boolean = false, fontScale: Float = 1f) {
        private val w = if (landscape) ReferencePhone.LONG else ReferencePhone.SHORT
        private val h = if (landscape) ReferencePhone.SHORT else ReferencePhone.LONG
        val scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, fontScale)) {
            ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) { Box(Modifier.fillMaxSize()) { ShareImagesButton(record, 60, sharing) } } }
        }
        var nanos = 0L
        fun settle(steps: Int = 6) { nanos = scene.settle(nanos, steps = steps, stepMs = 300, pauseMs = 60) }
        fun nodes(): List<SemanticsNode> { val out = ArrayList<SemanticsNode>(); fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }; scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }; return out }
        fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        fun find(t: String) = nodes().firstOrNull { text(it) == t }
        fun click(t: String) {
            val n = assertNotNull(find(t), "no \"$t\" on the screen")
            val c = n.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Move, Offset(c.x, c.y)); scene.sendPointerEvent(PointerEventType.Press, Offset(c.x, c.y)); scene.sendPointerEvent(PointerEventType.Release, Offset(c.x, c.y))
            settle(4)
        }
        fun shot(name: String, dir: File) { dir.mkdirs(); val img = scene.render(nanos); File(dir, "$name.png").writeBytes(img.use { it.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes }) }
        fun close() = scene.close()
    }

    private fun open(record: SessionRecord, landscape: Boolean = false, sharing: FakeImageSharing = FakeImageSharing(), fontScale: Float = 1f, body: (Screen) -> Unit) {
        val s = Screen(record, sharing, landscape, fontScale)
        try { s.settle(3); s.click("Afbeeldingen delen"); s.settle(10); body(s) } finally { s.close() }
    }

    @Test fun theButtonIsHiddenWhereThePlatformCannotShare() {
        val scene = ImageComposeScene(ReferencePhone.SHORT, ReferencePhone.LONG, Density(ReferencePhone.DENSITY)) { ErgoTheme(1f) { ShareImagesButton(duur(), 60, null) } }
        try {
            scene.settle(steps = 3)
            val found = ArrayList<String>()
            fun walk(n: SemanticsNode) { n.config.getOrNull(SemanticsProperties.Text)?.forEach { found += it.text }; n.children.forEach(::walk) }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
            assertFalse(found.contains("Afbeeldingen delen"))
        } finally { scene.close() }
    }

    @Test fun theSwitchIsOffAtEveryOpeningAndTheImagesFollowIt() {
        val sharing = FakeImageSharing()
        val s = Screen(duur(), sharing)
        try {
            s.settle(3); s.click("Afbeeldingen delen"); s.settle(10)
            assertNotNull(s.find("Hartslag tonen"), "the switch is there for a session with heart rate")
            s.click("Delen…")
            val offFiles = sharing.shared.single()
            assertEquals(listOf("ergo-buddy-2026-12-22-grafiek.png", "ergo-buddy-2026-12-22-cijfers.png"), offFiles.map { it.fileName })
            // turn heart rate on: other files, with "hartslag" in the name
            val sw = s.nodes().first { it.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Switch }
            val c = sw.boundsInRoot.center
            s.scene.sendPointerEvent(PointerEventType.Move, Offset(c.x, c.y)); s.scene.sendPointerEvent(PointerEventType.Press, Offset(c.x, c.y)); s.scene.sendPointerEvent(PointerEventType.Release, Offset(c.x, c.y))
            s.settle(12)
            s.click("Opslaan in galerij")
            val onFiles = sharing.saved.single()
            assertTrue(onFiles.all { "hartslag" in it.fileName }, onFiles.map { it.fileName }.toString())
            assertFalse(onFiles[0].bytes.contentEquals(offFiles[0].bytes))
            assertNotNull(s.find("Opgeslagen in de galerij, map Pictures/Ergo-Buddy."))
            // close and open again: off again
            s.click("Sluiten"); s.settle(4)
            s.click("Afbeeldingen delen"); s.settle(10)
            s.click("Delen…")
            assertEquals(offFiles.map { it.fileName }, sharing.shared.last().map { it.fileName })
        } finally { s.close() }
    }

    @Test fun noSwitchWithoutHeartRate() = open(free()) { s ->
        assertEquals(null, s.find("Hartslag tonen"))
        assertNotNull(s.find("Opslaan in galerij"))
    }

    @Test fun bothFilesGoAlongAndCarryNoMetadataOrName() = open(duur()) { s ->
        s.click("Delen…")
        val files = s.sharing.shared.single()
        assertEquals(2, files.size)
        for (f in files) {
            assertTrue(f.fileName.matches(Regex("ergo-buddy-\\d{4}-\\d{2}-\\d{2}-(grafiek|cijfers)(-hartslag)?\\.png")), f.fileName)
            assertTrue(PngSanitizer.chunkTypes(f.bytes).all { it in setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS") })
            val image = org.jetbrains.skia.Image.makeFromEncoded(f.bytes)
            assertEquals(1080, image.width); assertEquals(1350, image.height)
        }
    }

    @Test fun savingTwiceGivesTwoCleanActions() = open(duur()) { s ->
        s.click("Opslaan in galerij")
        s.click("Opslaan in galerij")
        assertEquals(2, s.sharing.saved.size)
        assertEquals(s.sharing.saved[0].map { it.fileName }, s.sharing.saved[1].map { it.fileName })
    }

    @Test fun aFailedSaveSaysSo() = open(duur(), sharing = FakeImageSharing().also { it.saveOutcome = SaveOutcome.Failed }) { s ->
        s.click("Opslaan in galerij")
        assertNotNull(s.find("Opslaan is niet gelukt. Er is niets bewaard; probeer het opnieuw."))
    }

    @Test fun inLandscapeBothButtonsAreVisibleWithoutScrolling() {
        for (scale in listOf(1f, 1.15f, 1.3f)) open(duur(), landscape = true, fontScale = scale) { s ->
            for (label in listOf("Opslaan in galerij", "Delen…")) {
                val b = assertNotNull(s.find(label), "no \"$label\"").boundsInRoot
                assertTrue(b.top >= 0f && b.bottom <= ReferencePhone.SHORT, "\"$label\" is outside the screen at font scale $scale: $b")
            }
            s.shot("delen-voorbeeld-liggend-font${(scale * 100).toInt()}", dir)
        }
    }

    @Test fun aSecondTapWhileSavingDoesNothing() {
        val sharing = FakeImageSharing().also { it.gate = kotlinx.coroutines.CompletableDeferred() }
        open(duur(), sharing = sharing) { s ->
            s.click("Opslaan in galerij")
            s.click("Opslaan in galerij")
            s.click("Delen…")
            assertEquals(1, sharing.saved.size)
            assertEquals(0, sharing.shared.size, "sharing waits while saving")
            sharing.gate!!.complete(Unit); s.settle(6)
            s.click("Delen…")
            assertEquals(1, sharing.shared.size)
        }
    }

    @Test fun screenshots() {
        for (landscape in listOf(false, true)) for (hr in listOf(false, true)) {
            open(duur(), landscape) { s ->
                if (hr) {
                    val sw = s.nodes().first { it.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Switch }
                    val c = sw.boundsInRoot.center
                    s.scene.sendPointerEvent(PointerEventType.Move, Offset(c.x, c.y)); s.scene.sendPointerEvent(PointerEventType.Press, Offset(c.x, c.y)); s.scene.sendPointerEvent(PointerEventType.Release, Offset(c.x, c.y))
                    s.settle(14)
                }
                s.shot("delen-voorbeeld${if (hr) "-hartslag" else ""}${if (landscape) "" else "-staand"}", dir)
            }
        }
    }

    /** The summary right after a workout, landscape and portrait: the button is on screen without scrolling. */
    @Test fun theSummaryShowsTheButtonInBothOrientations() {
        val w = nl.ergobuddy.core.workout.DemoWorkouts.pyramid
        val summary = nl.ergobuddy.ui.workout.WorkoutSummary(w, true, 2_040_000, 188.0, 151.0, w.blocks.indices.map { nl.ergobuddy.core.workout.BlockResult(it, 60_000, 50_000) }, distanceM = 8_466, record = duur())
        for (landscape in listOf(false, true)) for (scale in listOf(1f, 1.3f)) {
            val ww = if (landscape) ReferencePhone.LONG else ReferencePhone.SHORT
            val hh = if (landscape) ReferencePhone.SHORT else ReferencePhone.LONG
            val scene = ImageComposeScene(ww, hh, Density(ReferencePhone.DENSITY, scale)) {
                ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) { nl.ergobuddy.ui.workout.SummaryScreen(summary, {}, sharing = FakeImageSharing(), utcOffsetMinutes = 60) } }
            }
            try {
                scene.settle(steps = 4)
                val nodes = ArrayList<SemanticsNode>(); fun walk(n: SemanticsNode) { nodes += n; n.children.forEach(::walk) }; scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
                val b = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { t -> t.text } == "Afbeeldingen delen" }?.boundsInRoot
                    ?: error("no button (landscape=$landscape, scale=$scale)")
                assertTrue(b.top >= 0f && b.bottom <= hh, "button outside the screen: $b (landscape=$landscape, scale=$scale)")
            } finally { scene.close() }
        }
    }

    // ---- landscape of a real phone and a turn of the phone

    private fun hostedScene(w: Int, h: Int, scale: Float, landscape: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, scale)) {
        ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) { nl.ergobuddy.ui.share.ProvideShareDialog(content) } }
    }

    private fun nodesOf(scene: ImageComposeScene): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>(); fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }; scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }; return out
    }
    private fun textOf(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
    private fun clickOn(scene: ImageComposeScene, label: String) {
        val n = nodesOf(scene).firstOrNull { textOf(it) == label } ?: error("no \"$label\"")
        val c = n.boundsInRoot.center
        scene.sendPointerEvent(PointerEventType.Move, Offset(c.x, c.y)); scene.sendPointerEvent(PointerEventType.Press, Offset(c.x, c.y)); scene.sendPointerEvent(PointerEventType.Release, Offset(c.x, c.y))
    }

    /** 890 x 400 dp (a wide phone) and 822 x 369 dp, font 1.0 and 1.3: the switch and its hint complete, the result of saving above the buttons. */
    @Test fun landscapeShowsTheSwitchCompleteAndTheResultAboveTheButtons() {
        for ((wDp, hDp) in listOf(822 to 369, 890 to 400)) for (scale in listOf(1f, 1.3f)) {
            val w = (wDp * ReferencePhone.DENSITY).toInt(); val h = (hDp * ReferencePhone.DENSITY).toInt()
            val sharing = FakeImageSharing()
            val scene = hostedScene(w, h, scale, true) { ShareImagesButton(duur(), 60, sharing) }
            try {
                var nanos = scene.settle(steps = 3)
                clickOn(scene, "Afbeeldingen delen"); nanos = scene.settle(nanos, steps = 8, stepMs = 300, pauseMs = 60)
                clickOn(scene, "Opslaan in galerij"); nanos = scene.settle(nanos, steps = 5, stepMs = 300, pauseMs = 60)
                val nodes = nodesOf(scene)
                fun box(t: String) = nodes.firstOrNull { textOf(it) == t }?.boundsInRoot ?: error("no \"$t\" at ${wDp}x$hDp font $scale")
                val label = "${wDp}x$hDp font $scale"
                val hint = box("Staat standaard uit. Hartslag is gezondheidsinfo.")
                val switch = box("Hartslag tonen")
                val result = box("Opgeslagen in de galerij, map Pictures/Ergo-Buddy.")
                val save = box("Opslaan in galerij"); val share = box("Delen…")
                for ((name, b) in listOf("hint" to hint, "switch" to switch, "result" to result, "save" to save, "share" to share)) {
                    assertTrue(b.top >= 0f && b.bottom <= h && b.left >= 0f && b.right <= w, "$name outside the screen at $label: $b")
                }
                assertTrue(hint.bottom <= result.top + 1f, "the hint overlaps the result at $label")
                assertTrue(result.bottom <= save.top, "the result is not above the buttons at $label")
                // a switch is there and is not cut off
                val sw = nodes.first { it.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Switch }.boundsInRoot
                assertTrue(sw.bottom <= h && sw.top >= 0f, "the switch is cut off at $label: $sw")
                if (scale == 1.3f) File(dir, "delen-voorbeeld-liggend-${wDp}x$hDp-font130.png").writeBytes(scene.render(nanos).use { it.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes })
            } finally { scene.close() }
        }
    }

    @Test fun turningThePhoneKeepsThePreviewOpenWithItsChoices() {
        val sharing = FakeImageSharing()
        var landscape by androidx.compose.runtime.mutableStateOf(false)
        val scene = hostedScene(ReferencePhone.SHORT, ReferencePhone.LONG, 1f, false) {
            // landscape and portrait are different layouts, as in the app: the button is in another place of the tree after a turn
            if (landscape) Box(Modifier.fillMaxSize()) { Box { ShareImagesButton(duur(), 60, sharing) } } else Box(Modifier.fillMaxSize()) { ShareImagesButton(duur(), 60, sharing) }
        }
        try {
            var nanos = scene.settle(steps = 3)
            clickOn(scene, "Afbeeldingen delen"); nanos = scene.settle(nanos, steps = 8, stepMs = 300, pauseMs = 60)
            val sw = nodesOf(scene).first { it.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Switch }.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Move, Offset(sw.x, sw.y)); scene.sendPointerEvent(PointerEventType.Press, Offset(sw.x, sw.y)); scene.sendPointerEvent(PointerEventType.Release, Offset(sw.x, sw.y))
            nanos = scene.settle(nanos, steps = 12, stepMs = 300, pauseMs = 60)
            landscape = true   // the turn
            nanos = scene.settle(nanos, steps = 8, stepMs = 300, pauseMs = 60)
            assertNotNull(nodesOf(scene).firstOrNull { textOf(it) == "Opslaan in galerij" }, "the preview closed when the phone was turned")
            clickOn(scene, "Opslaan in galerij"); nanos = scene.settle(nanos, steps = 5, stepMs = 300, pauseMs = 60)
            assertTrue(sharing.saved.single().all { "hartslag" in it.fileName }, "the heart-rate choice is kept over the turn")
            // closed and opened again: off
            clickOn(scene, "Sluiten"); nanos = scene.settle(nanos, steps = 4, stepMs = 300, pauseMs = 60)
            clickOn(scene, "Afbeeldingen delen"); nanos = scene.settle(nanos, steps = 8, stepMs = 300, pauseMs = 60)
            clickOn(scene, "Delen…"); scene.settle(nanos, steps = 4, stepMs = 300, pauseMs = 60)
            assertTrue(sharing.shared.single().none { "hartslag" in it.fileName }, "off at every new opening")
        } finally { scene.close() }
    }

    @Test fun theSummaryAndItsPreviewSurviveATurn() {
        val w = nl.ergobuddy.core.workout.DemoWorkouts.pyramid
        val summary = nl.ergobuddy.ui.workout.WorkoutSummary(w, true, 2_040_000, 188.0, 151.0, w.blocks.indices.map { nl.ergobuddy.core.workout.BlockResult(it, 60_000, 50_000) }, distanceM = 8_466, record = duur())
        val sharing = FakeImageSharing()
        var landscape by androidx.compose.runtime.mutableStateOf(false)
        val scene = hostedScene(ReferencePhone.LONG, ReferencePhone.LONG, 1f, false) {
            // the summary decides portrait or landscape from the room it gets, like on the phone
            val (wd, hd) = if (landscape) 822 to 369 else 369 to 822
            Box(Modifier.size(androidx.compose.ui.unit.Dp(wd.toFloat()), androidx.compose.ui.unit.Dp(hd.toFloat()))) { nl.ergobuddy.ui.workout.SummaryScreen(summary, {}, sharing = sharing, utcOffsetMinutes = 60) }
        }
        try {
            var nanos = scene.settle(steps = 3)
            assertNotNull(nodesOf(scene).firstOrNull { textOf(it) == "Afbeeldingen delen" }, "no button in portrait")
            clickOn(scene, "Afbeeldingen delen"); nanos = scene.settle(nanos, steps = 8, stepMs = 300, pauseMs = 60)
            landscape = true
            nanos = scene.settle(nanos, steps = 8, stepMs = 300, pauseMs = 60)
            assertNotNull(nodesOf(scene).firstOrNull { textOf(it) == "Opslaan in galerij" }, "the preview closed with the turn")
            clickOn(scene, "Sluiten"); nanos = scene.settle(nanos, steps = 4, stepMs = 300, pauseMs = 60)
            assertNotNull(nodesOf(scene).firstOrNull { textOf(it) == "Goed gedaan!" }, "the summary is still there after the turn")
            assertNotNull(nodesOf(scene).firstOrNull { textOf(it) == "Afbeeldingen delen" }, "no button in landscape")
        } finally { scene.close() }
    }
}
