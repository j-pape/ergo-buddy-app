package nl.ergobuddy.storage

import nl.ergobuddy.core.session.SamplePoint
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SampleFileTest {
    @Test
    fun roundTripKeepsValuesAndMissingFields() {
        val samples = listOf(
            SamplePoint(1, 150, 120, 24, 125),
            SamplePoint(2, null, null, null, null),
            SamplePoint(3, 0, 60, 0, 600),
            SamplePoint(4000, 65534, 220, 60, 1),
        )
        assertEquals(samples, SampleFile.read(Buffer().write(SampleFile.encodeToBytes(samples))))
    }

    @Test
    fun emptySeries() {
        assertEquals(emptyList(), SampleFile.read(Buffer().write(SampleFile.encodeToBytes(emptyList()))))
    }

    @Test
    fun hugeValuesAreClampedAndNegativesBecomeZero() {
        val back = SampleFile.read(Buffer().write(SampleFile.encodeToBytes(listOf(SamplePoint(1, 99999, -3, 1, 2)))))
        assertEquals(SamplePoint(1, 65534, 0, 1, 2), back.single())
    }

    @Test
    fun twelveBytesPerPoint() {
        assertEquals(8 + 12 * 3600, SampleFile.encodeToBytes(List(3600) { SamplePoint(it, 1, 1, 1, 1) }).size)
    }

    @Test
    fun headerIsTheVersionMagic() {
        assertContentEquals("EBS2".encodeToByteArray(), SampleFile.encodeToBytes(emptyList()).copyOfRange(0, 4))
    }

    @Test
    fun unknownFormatIsRejected() {
        assertFailsWith<IllegalArgumentException> { SampleFile.read(Buffer().writeUtf8("EBS9").writeInt(0)) }
    }
}
