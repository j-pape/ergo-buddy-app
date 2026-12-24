package nl.ergobuddy.erg

import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.erg.Ftms
import nl.ergobuddy.core.erg.RawErgPacket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Feeds real WaterRower ComModule packets (from the roei-coach recording) through the processor. */
class ErgProcessorTest {
    private fun packet(t: Long, hex: String) = RawErgPacket(Ftms.ROWER_DATA, ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }, t)

    private val packets = listOf(
        0L to "2c0b000000000000ffff00000000000000000000",
        1_020_563_073L to "2c0b000000000000ffff00000000000000000000",
        7_755_480_206L to "2c0b000100000000ffff00000000000000000000",
        11_416_654_787L to "2c0b000200100000920000000000000000000300",
        50_041_431_023L to "2c0b301100c800006500d3000a00b20a2d002a00",
        51_374_849_147L to "2c0b301100cd00006500d3000b00560b30002b00",
    ).map { packet(it.first, it.second) }

    @Test
    fun samplesAndStrokesFromRealPackets() {
        val notes = ArrayList<String>()
        val p = ErgProcessor(ErgDeviceKind.FTMS_ROWER) { _, text -> notes.add(text) }
        val events = packets.flatMap { p.feed(it) }
        val samples = events.filterIsInstance<ErgEvent.Sample>().map { it.sample }
        assertEquals(6, samples.size)
        val strokes = events.filterIsInstance<ErgEvent.Stroke>().map { it.stroke }
        assertTrue(strokes.isNotEmpty())
        assertEquals(24.0, samples.last().strokeRateSpm!!, 0.0)
        assertTrue(notes.none { it.startsWith("undecoded") }, notes.toString())
    }

    @Test
    fun capabilitiesDropFieldsThatNeverArrive() {
        val p = ErgProcessor(ErgDeviceKind.FTMS_ROWER)
        val base = ErgCapabilities.of(ErgDeviceKind.FTMS_ROWER)
        assertEquals(base, p.capabilities(base)) // nothing seen yet: unchanged
        packets.forEach { p.feed(it) }
        val caps = p.capabilities(base)
        assertFalse(caps.heartRate, "the ComModule recording has no heart rate")
        assertTrue(caps.power && caps.strokeRate && caps.splitPace && caps.strokeEvents)
    }
}
