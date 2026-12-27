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
