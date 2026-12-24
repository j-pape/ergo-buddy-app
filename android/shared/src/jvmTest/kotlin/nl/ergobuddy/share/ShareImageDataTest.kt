package nl.ergobuddy.share

import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.ui.share.PngSanitizer
import nl.ergobuddy.ui.share.ShareImageData
import nl.ergobuddy.ui.share.formatDutchNumber
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShareImageDataTest {
    @Test fun valuesAreThoseOfTheApp() {
        val r = duur().copy(avgSplitSec = 99) // the machine's own split is never used
        val d = ShareImageData.from(r, "dinsdag 22 december 2026")
        assertEquals(Pace.splitSec(114.0), d.splitSec)
        assertEquals(9466, d.distanceM)
        assertEquals(114, d.avgPowerW)
        assertEquals(78, d.inTargetPct)
        assertEquals(19, d.strokeRate)
        assertEquals(115, d.avgHeartRate)
        assertEquals("Duurtraining 3×10", d.title)
        assertEquals("dinsdag 22 december 2026", d.dateText)
        assertEquals(7, d.blocks.size)
        assertEquals(0, d.blocks.first().startSec)
        assertEquals(2820, d.blocks.last().endSec)
        assertEquals(110..150, d.blocks[1].bandW)
    }

    @Test fun missingValuesStayNull() {
        val d = ShareImageData.from(free(), "zaterdag 19 december 2026")
        assertNull(d.strokeRate); assertNull(d.avgHeartRate); assertNull(d.inTargetPct)
        assertFalse(d.hasHeartRate); assertFalse(d.hasBands)
        assertEquals(1930, d.durationSec)
        val noPower = ShareImageData.from(free().copy(avgPowerW = null, distanceM = null), "x")
        assertNull(noPower.splitSec); assertNull(noPower.distanceM)
    }

    @Test fun heartRateOffRemovesItEverywhere() {
        val d = ShareImageData.from(duur(), "x")
        assertTrue(d.hasHeartRate)
        val off = d.withoutHeartRate()
        assertNull(off.avgHeartRate)
        assertTrue(off.samples.all { it.heartRate == null })
        assertFalse(off.hasHeartRate)
    }

    @Test fun aSplitTargetBecomesABandInWatts() {
        val band = ShareImageData.splitBand("2:27–2:13 /500m")!!
        assertEquals(Pace.watts(147.0), band.first)
        assertEquals(Pace.watts(133.0), band.last)
        assertNull(ShareImageData.splitBand("120–140 bpm"))
        assertNull(ShareImageData.splitBand("Zo hard mogelijk"))
        assertNull(ShareImageData.splitBand(""))
    }

    @Test fun targetsInHeartRateOrFreeHaveNoBand() {
        val r = duur().copy(blocks = duur().blocks.map { it.copy(targetText = "120–140 bpm") })
        assertFalse(ShareImageData.from(r, "x").hasBands)
    }

    @Test fun dutchNumbers() {
        assertEquals("9.466", formatDutchNumber(9466))
        assertEquals("946", formatDutchNumber(946))
        assertEquals("1.234.567", formatDutchNumber(1_234_567))
        assertEquals("0", formatDutchNumber(0))
    }

    @Test fun pngSanitizerKeepsOnlyWhatShowsThePicture() {
        loadFonts() // starts the graphics layer of the desktop
        val sharing = FakeImageSharing()
        val image = androidx.compose.ui.graphics.ImageBitmap(8, 8)
        val png = sharing.encodePng(image)
        // add a text chunk, an EXIF chunk and a time chunk after the header, as encoders and tools may
        fun chunk(type: String, data: ByteArray): ByteArray {
            val len = data.size
            return byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte()) + type.encodeToByteArray() + data + ByteArray(4)
        }
        val ihdrEnd = 8 + 12 + 13
        val dirty = png.copyOfRange(0, ihdrEnd) + chunk("tEXt", "Software\u0000Someone".encodeToByteArray()) + chunk("eXIf", ByteArray(6)) + chunk("tIME", ByteArray(7)) + png.copyOfRange(ihdrEnd, png.size)
        assertTrue(PngSanitizer.chunkTypes(dirty).containsAll(listOf("tEXt", "eXIf", "tIME")))
        val clean = PngSanitizer.strip(dirty)
        val types = PngSanitizer.chunkTypes(clean)
        assertTrue(types.all { it in setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS") }, "chunks left: $types")
        assertEquals("IHDR", types.first()); assertEquals("IEND", types.last())
        // still a picture
        assertEquals(8, org.jetbrains.skia.Image.makeFromEncoded(clean).width)
        // what the Skia encoder itself writes is stripped to the same
        assertTrue(PngSanitizer.chunkTypes(PngSanitizer.strip(png)).all { it in setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS") })
    }
}
