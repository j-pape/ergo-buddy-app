package nl.ergobuddy.device

import nl.ergobuddy.core.ble.GattPlans
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class BridgeHexTest {
    @Test fun hexRoundTrips() {
        val bytes = byteArrayOf(0, 1, 15, 16, 127, -128, -1)
        assertEquals("00010f107f80ff", hexOf(bytes))
        assertContentEquals(bytes, unhex(hexOf(bytes)))
        assertContentEquals(bytes, unhex("00010F107F80FF"))
        assertContentEquals(ByteArray(0), unhex(""))
        assertContentEquals(byteArrayOf(0x0a), unhex("0a1"))
    }

    @Test fun shortIdOfStandardAndPm5Characteristics() {
        assertEquals(0x2AD1, shortId(GattPlans.ROWER_DATA))
        assertEquals(0x2A37, shortId(GattPlans.HEART_RATE_MEASUREMENT))
        assertEquals(0x0080, shortId("ce060080-43e5-11e4-916c-0800200c9a66"))
    }
}
