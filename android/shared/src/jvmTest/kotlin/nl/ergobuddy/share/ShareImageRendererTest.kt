package nl.ergobuddy.share

import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.share.ShareFonts
import nl.ergobuddy.ui.share.ShareImageData
import nl.ergobuddy.ui.share.ShareImageRenderer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The two pictures as pixels: fixed size, reproducible, no heart rate when it is off, and the edge cases draw without a problem (see the PNGs in the screenshot folder). */
class ShareImageRendererTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val fonts: ShareFonts by lazy { loadFonts() }
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "share-images").apply { mkdirs() }

    private fun data(r: SessionRecord, date: String = "dinsdag 22 december 2026") = ShareImageData.from(r, date)
    private fun chart(d: ShareImageData, hr: Boolean = false) = ShareImageRenderer.renderChart(d, testLabels, fonts, hr)
    private fun totals(d: ShareImageData, hr: Boolean = false) = ShareImageRenderer.renderTotals(d, testLabels, fonts, hr)

    private fun save(name: String, image: androidx.compose.ui.graphics.ImageBitmap) {
        File(dir, "$name.png").writeBytes(FakeImageSharing().encodePng(image))
    }

    @Test fun bothPicturesAre1080By1350() {
        val d = data(duur())
        for (image in listOf(chart(d), totals(d))) { assertEquals(1080, image.width); assertEquals(1350, image.height) }
    }

    @Test fun theSamePictureComesOutEveryTime() {
        val d = data(duur())
        assertContentEquals(pixels(chart(d, true)), pixels(chart(d, true)))
        assertContentEquals(pixels(totals(d, true)), pixels(totals(d, true)))
    }

    @Test fun withTheSwitchOffThereIsNoHeartRateAnywhere() {
        val d = data(duur())
        val noHr = data(duur(hr = false))
        // off: pixel for pixel the same as a session that never had any heart rate
        assertContentEquals(pixels(chart(noHr)), pixels(chart(d, hr = false)))
        assertContentEquals(pixels(totals(noHr)), pixels(totals(d, hr = false)))
        // on: it is really different (line, axis, legend, tile)
        assertFalse(pixels(chart(d, true)).contentEquals(pixels(chart(d, false))))
        assertFalse(pixels(totals(d, true)).contentEquals(pixels(totals(d, false))))
    }

    @Test fun theSwitchDoesNothingForASessionWithoutHeartRate() {
        val d = data(free())
        assertContentEquals(pixels(chart(d, true)), pixels(chart(d, false)))
        assertContentEquals(pixels(totals(d, true)), pixels(totals(d, false)))
    }

    @Test fun aMissingValueChangesTheLayoutNotJustTheText() {
        val full = data(duur())
        val noSpm = data(duur().copy(avgSpm = null))
        assertFalse(pixels(totals(full)).contentEquals(pixels(totals(noSpm))))
        val noTarget = data(duur().copy(timeInTargetPct = null))
        assertFalse(pixels(chart(full)).contentEquals(pixels(chart(noTarget))), "no 'in je doel' tile: the distance takes its place")
    }

    private fun darkPixelsInPlot(image: androidx.compose.ui.graphics.ImageBitmap): Int {
        val px = pixels(image)
        var n = 0
        for (y in 364 until 910) for (x in 170 until 980) if (px[y * 1080 + x] == 0xFF1F1B3A.toInt()) n++
        return n
    }

    @Test fun aVeryLongSessionKeepsALineInsteadOfASolidBar() {
        fun session(minutes: Int) = free("Lange duurtraining", minutes * 60).let { r -> r.copy(samples = series(listOf(r.durationSec to 100), false).map { it.copy(powerW = (it.powerW ?: 0) + ((it.tSec * 7919) % 41) - 20) }) }
        for (minutes in listOf(60, 90, 242)) {
            val dark = darkPixelsInPlot(chart(data(session(minutes))))
            save("L-lange-sessie-${minutes}min-grafiek", chart(data(session(minutes))))
            // the plot is 810 px wide: a line has on average well under 30 dark pixels per column even with a wobble, the solid bar this replaced had about 50
            assertTrue(dark < 25_000, "$minutes minutes: $dark dark pixels, the line has become a bar")
        }
    }

    @Test fun shortBlocksKeepTheirPeaks() {
        val image = chart(data(hiit()))
        val px = pixels(image)
        var top = -1
        loop@ for (y in 364 until 910) for (x in 170 until 980) if (px[y * 1080 + x] == 0xFF1F1B3A.toInt()) { top = y; break@loop }
        // y of 190 W on the 0..300 W axis is 564: the sprints (228 W) must reach above it
        assertTrue(top in 0..564, "highest line pixel at y=$top: the peaks of the sprints were averaged away")
    }

    @Test fun designCases() {
        val d = data(duur())
        save("A1-grafiek", chart(d)); save("A2-cijfers", totals(d))
        save("A1-grafiek-met-hartslag", chart(d, true)); save("A2-cijfers-met-hartslag", totals(d, true))
        val h = data(hiit())
        save("X1-hiit-grafiek", chart(h)); save("X1-hiit-cijfers", totals(h)); save("X1-hiit-grafiek-met-hartslag", chart(h, true))
        val f = data(free(), "zaterdag 19 december 2026")
        save("X2-lang-naam-vrij-grafiek", chart(f)); save("X3-vrij-cijfers", totals(f))
    }

    @Test fun edgeCasesAllDraw() {
        val cases = linkedMapOf(
            "E1-heel-korte-sessie-40s" to duur().let { r -> r.copy(durationSec = 40, distanceM = 130, blocks = r.blocks.take(1).map { it.copy(durationSec = 40) }, samples = r.samples.take(40)) },
            "E2-meer-dan-een-uur" to free("Lange duurtraining", 4 * 3600 + 130).let { it.copy(distanceM = 31_800, avgHeartRate = 128, samples = it.samples.map { s -> s.copy(heartRate = 120 + (s.tSec / 300) % 20) }) },
            "E3-pauzes-gestopt" to duur().let { r -> r.copy(completed = false, durationSec = 1500, blocks = r.blocks.take(3), samples = series(listOf(360 to 88, 600 to 130, 120 to 65, 420 to 90), true, gaps = 700..900)) },
            "E4-geen-metingen" to duur().copy(samples = emptyList()),
            "E5-naam-van-100-tekens" to duur().copy(workoutName = "Een heel erg lange naam voor een training die niemand in één keer kan lezen en die toch moet passen op de afbeelding"),
            "E6-ftp-test" to free("FTP-test (ramp)", 2760).copy(workoutId = "ftp-test-ramp", blocks = listOf(nl.ergobuddy.core.session.BlockRecord(0, "Test", nl.ergobuddy.core.workout.BlockKind.TEST, "Zo hard mogelijk", 2760, null, 140, null))),
            "E7-splitdoel" to duur().copy(blocks = duur().blocks.map { it.copy(targetText = if (it.kind == nl.ergobuddy.core.workout.BlockKind.REST) "2:40–2:30 /500m" else "2:20–2:10 /500m") }),
            "E8-hartslagdoel" to duur().copy(blocks = duur().blocks.map { it.copy(targetText = "120–140 bpm") }),
            "E9-geen-vermogen" to duur().copy(avgPowerW = null, distanceM = null, samples = duur().samples.map { it.copy(powerW = null) }),
            "E10-geen-blokken" to duur().copy(blocks = emptyList()),
            "E11-nul-seconden" to duur().copy(durationSec = 0, blocks = emptyList(), samples = emptyList()),
        )
        for ((name, r) in cases) {
            val d = data(r)
            for (hr in listOf(false, true)) {
                val c = chart(d, hr); val t = totals(d, hr)
                assertEquals(1080, c.width); assertEquals(1350, t.height)
                if (hr || !d.hasHeartRate) { save("$name-grafiek", c); save("$name-cijfers", t) }
                if (hr) { save("$name-grafiek-met-hartslag", c); save("$name-cijfers-met-hartslag", t) }
            }
        }
    }

    @Test fun smoothingCountsSecondsNotListPositions() {
        fun smp(t: Int, w: Int?) = nl.ergobuddy.ui.share.ShareSample(t, w, null)
        // irregular times: a rower that sends a message now and then
        val samples = listOf(smp(0, 100), smp(1, 110), smp(2, 120), smp(10, 200), smp(11, null), smp(30, 50))
        val out = ShareImageRenderer.smoothByTime(samples, 10) { it.powerW }   // half window 5 s
        assertEquals(listOf(0, 1, 2, 10, 11, 30), out.map { it.first })
        assertEquals(110f, out[0].second); assertEquals(110f, out[1].second); assertEquals(110f, out[2].second)
        assertEquals(200f, out[3].second, "only the point itself within 5 s that has a value")
        assertEquals(null, out[4].second, "a point without a value stays a gap")
        assertEquals(50f, out[5].second)
        // an odd window: 7 / 2 = 3 s on each side
        val odd = ShareImageRenderer.smoothByTime(listOf(smp(0, 10), smp(3, 20), smp(4, 40), smp(8, 60)), 7) { it.powerW }
        assertEquals(15f, odd[0].second)          // t 0 and 3
        assertEquals((10f + 20f + 40f) / 3f, odd[1].second)   // t 0, 3, 4
        assertEquals((20f + 40f) / 2f, odd[2].second, "t 3 and 4; 8 is 4 s away")
        assertEquals(60f, odd[3].second)
        // unordered input is put in time order, and the work stays linear
        val big = List(200_000) { smp(it * 3 / 2, 100 + it % 7) }
        val started = System.nanoTime()
        assertEquals(200_000, ShareImageRenderer.smoothByTime(big.reversed(), 60) { it.powerW }.size)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 3_000, "smoothing 200,000 points took too long")
    }
}
