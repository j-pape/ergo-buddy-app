package nl.ergobuddy.core.ble

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A raw log that is sent to the maker holds no serial number of a PM5 and no address that identifies a machine. */
class RawLogMaskTest {
    @Test fun aSerialNumberInANameIsMaskedAndShortNumbersStay() {
        assertEquals("PM5 [serial]", RawLogFormat.maskSerials("PM5 430123456"))
        assertEquals("S4 Comms 41", RawLogFormat.maskSerials("S4 Comms 41"))
        assertEquals("state Connected(deviceName=PM5 [serial], firmware=null)", RawLogFormat.maskSerials("state Connected(deviceName=PM5 430123456, firmware=null)"))
    }

    @Test fun theAddressKeepsItsMakerPartOnly() {
        assertEquals("AA:BB:CC:**:**:**", RawLogFormat.maskAddress("AA:BB:CC:DD:EE:FF"))
        assertEquals("[address]", RawLogFormat.maskAddress("not an address"))
    }

    @Test fun theHeaderAndTheNotesOfALogAreMasked() {
        val header = RawLogFormat.header("PM5 430123456", "PM5", "AA:BB:CC:DD:EE:FF", 1L, 2L, "0.7.0")
        assertFalse("430123456" in header || "DD:EE:FF" in header, header)
        assertTrue("PM5 [serial]" in header && "AA:BB:CC:**:**:**" in header, header)
        assertFalse("430123456" in RawLogFormat.note(1L, "name 430123456"))
    }
}

class RawLogExploreFormatTest {
    @Test fun aSerialNumberCharacteristicIsNeverLoggedAndOthersAre() {
        val serial = RawLogFormat.readValue(1L, "00002a25-0000-1000-8000-00805f9b34fb", "430123456".encodeToByteArray())
        assertFalse("430123456" in serial || "34333031" in serial, serial)
        assertTrue("[serial]" in serial)
        val other = RawLogFormat.readValue(2L, "00002a26-0000-1000-8000-00805f9b34fb", "1.2.3".encodeToByteArray())
        assertTrue("312e322e33" in other && "1.2.3" in other, other)
        assertTrue("\"error\":true" in RawLogFormat.readValue(3L, "00002a26-0000-1000-8000-00805f9b34fb", null))
    }

    @Test fun aNotificationKeepsItsBytesWhole() {
        // hex of a packet can hold long runs of digits: only text is masked, never the bytes
        val n = RawLogFormat.notification(1L, "00002ad1-0000-1000-8000-00805f9b34fb", byteArrayOf(0x12, 0x34, 0x56, 0x78, 0x90.toByte()))
        assertTrue("\"d\":\"1234567890\"" in n, n)
    }

    @Test fun theAdvertisementHasNoSerialNumberInTheName() {
        val a = RawLogFormat.advertisement(1L, "PM5 430123456", -60, listOf("00001826-0000-1000-8000-00805f9b34fb"))
        assertFalse("430123456" in a, a)
        assertTrue("PM5 [serial]" in a && "00001826" in a, a)
    }
}
