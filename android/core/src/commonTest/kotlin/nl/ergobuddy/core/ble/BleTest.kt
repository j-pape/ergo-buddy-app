package nl.ergobuddy.core.ble

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BleTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun heartRate8Bit() {
        val m = HeartRateParser.parse(bytes(0x00, 72))!!
        assertEquals(72, m.bpm)
        assertFalse(m.contactSupported)
        assertTrue(m.valid)
        assertTrue(m.rrMs.isEmpty())
    }

    @Test
    fun heartRate16BitWithContactAndRr() {
        // flags: 16-bit (0x01) + contact supported (0x04) + contact detected (0x02) + RR (0x10); HR 0x0096 = 150; RR 1024 and 512 (1/1024 s)
        val m = HeartRateParser.parse(bytes(0x17, 0x96, 0x00, 0x00, 0x04, 0x00, 0x02))!!
        assertEquals(150, m.bpm)
        assertTrue(m.contactSupported)
        assertEquals(true, m.contact)
        assertEquals(listOf(1000, 500), m.rrMs)
    }

    @Test
    fun heartRateEnergyExpendedIsSkipped() {
        // flags: energy (0x08) + RR (0x10); HR 60, energy 0x0102 kJ, one RR of 1024
        val m = HeartRateParser.parse(bytes(0x18, 60, 0x02, 0x01, 0x00, 0x04))!!
        assertEquals(258, m.energyKj)
        assertEquals(listOf(1000), m.rrMs)
    }

    @Test
    fun noContactIsNotValid() {
        val m = HeartRateParser.parse(bytes(0x04, 0))!!
        assertEquals(false, m.contact)
        assertFalse(m.valid)
        assertFalse(HeartRateParser.parse(bytes(0x00, 10))!!.valid) // implausible
    }

    @Test
    fun truncatedHeartRate() {
        assertNull(HeartRateParser.parse(bytes(0x00)))
        assertNull(HeartRateParser.parse(bytes(0x01, 0x96))) // wants 16 bit
        assertEquals(emptyList(), HeartRateParser.parse(bytes(0x10, 70, 0x04))!!.rrMs) // half an RR value is ignored
    }

    @Test
    fun deviceKindFromServices() {
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(listOf("00001826-0000-1000-8000-00805F9B34FB")))
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(listOf("1826")))
        assertEquals(BleDeviceKind.HEART_RATE, BleServices.detectKind(listOf("0x180D")))
        assertEquals(BleDeviceKind.PM5, BleServices.detectKind(listOf("CE060000-43E5-11E4-916C-0800200C9A66")))
        assertEquals(BleDeviceKind.PM5, BleServices.detectKind(listOf("ce060030-43e5-11e4-916c-0800200c9a66")))
        // both heart rate and FTMS: it is the rower
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(listOf("180d", "1826")))
    }

    @Test
    fun deviceKindFromNameWhenNoServices() {
        assertEquals(BleDeviceKind.PM5, BleServices.detectKind(emptyList(), "PM5 430012345"))
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(emptyList(), "S4 Comms 00"))
        assertNull(BleServices.detectKind(emptyList(), "JBL Speaker"))
        assertNull(BleServices.detectKind(listOf("180f"), null)) // battery service only
        // a PM5 that offers the standard FTMS as well is still a PM5: only its own services have the data of every stroke
        val c2 = "CE060000-43E5-11E4-916C-0800200C9A66"
        val ftms = "00001826-0000-1000-8000-00805F9B34FB"
        assertEquals(BleDeviceKind.PM5, BleServices.detectKind(listOf(ftms, c2)))
        assertEquals(BleDeviceKind.PM5, BleServices.detectKind(listOf(c2, ftms), "PM5 430012345"))
        assertEquals(BleDeviceKind.PM5, BleServices.detectKind(listOf(ftms), "PM5 430012345"))
        assertEquals(BleDeviceKind.PM5, BleServices.detectKind(listOf(ftms, "180d"), "PM5 430012345 Row"))
        // other FTMS machines stay FTMS, also with a name that only looks a bit like it
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(listOf(ftms), "S4 Comms 41"))
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(listOf(ftms), "PM50 Bike"))
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(listOf(ftms), null))
    }

    @Test
    fun reconnectBackoff() {
        val p = ReconnectPolicy(maxAttempts = 5, baseDelayMs = 1000, maxDelayMs = 8000)
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 8000L), (1..5).map { p.delayMs(it) })
        assertEquals(1000, p.delayMs(0))
        assertEquals(10_000, ReconnectPolicy.WORKOUT.delayMs(50))
    }

    @Test
    fun permissionsPerApiLevel() {
        assertEquals(listOf(BlePermissions.FINE_LOCATION), BlePermissions.required(29))
        assertEquals(listOf(BlePermissions.FINE_LOCATION), BlePermissions.required(30))
        assertEquals(listOf(BlePermissions.SCAN, BlePermissions.CONNECT), BlePermissions.required(31))
        assertEquals(listOf(BlePermissions.SCAN, BlePermissions.CONNECT), BlePermissions.required(36))
    }

    @Test
    fun heartRateMergerUsesTheStrapWhileFresh() {
        val m = HeartRateMerger(maxAgeMs = 5000)
        assertNull(m.strapAt(0))
        m.onStrapReading(1000, 140)
        assertEquals(140, m.strapAt(1000))
        assertEquals(140, m.strapAt(6000))
        assertNull(m.strapAt(6001))
        m.onStrapReading(7000, 145)
        assertEquals(145, m.strapAt(8000))
    }

    @Test
    fun rawLogLines() {
        assertEquals("{\"type\":\"packet\",\"t\":123,\"c\":10961,\"d\":\"2c0bff\"}", RawLogFormat.packet(123, 0x2AD1, byteArrayOf(0x2c, 0x0b, -1)))
        assertEquals("{\"type\":\"note\",\"t\":5,\"text\":\"a \\\"b\\\"\\n\"}", RawLogFormat.note(5, "a \"b\"\n"))
        assertTrue(RawLogFormat.header("S4 Comms 00", "FTMS_ROWER", "AA:BB", 1, 2, "0.1.0").startsWith("{\"type\":\"header\",\"format\":1,\"device\":\"S4 Comms 00\""))
    }
}

class BleClassificationTest {
    @Test
    fun serviceUuidWinsOverTheName() {
        assertEquals(BleDeviceKind.HEART_RATE, BleServices.detectKind(listOf("180d"), "PM5 123"))
    }

    @Test
    fun nameOnlyRowers() {
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(emptyList(), "S4 Comms 00"))
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(emptyList(), "s4 comms 00"))
        assertEquals(BleDeviceKind.FTMS_ROWER, BleServices.detectKind(emptyList(), "WaterRower S4"))
        assertEquals(BleDeviceKind.PM5, BleServices.detectKind(emptyList(), "PM5 430012345"))
    }

    @Test
    fun nameOnlyStraps() {
        for (n in listOf("HRM600:123456", "HRM-Pro:99", "HRM-Dual:1234", "HRM-Run", "HRM 600", "Polar H10 7E2A1C", "Polar H9 12345678", "Polar OH1 AB12", "TICKR 1234", "TICKR X 9876", "Polar Verity Sense 1A")) {
            assertEquals(BleDeviceKind.HEART_RATE, BleServices.detectKind(emptyList(), n), n)
        }
    }

    @Test
    fun unrelatedDevicesAreNotRecognised() {
        for (n in listOf("JBL Flip 5", "Comms Headset", "HRMS-1", "Polar Beat", "Galaxy Watch (1234)", "Tickle", "iPhone", "")) {
            assertNull(BleServices.detectKind(emptyList(), n), n)
        }
        assertNull(BleServices.detectKind(listOf("0000180f-0000-1000-8000-00805f9b34fb"), null))
        assertNull(BleServices.detectKind(emptyList(), null))
    }
}

class ScanControllerTest {
    private var now = 0L
    private val c = ScanController({ now })

    @Test
    fun aRequestDuringARunningScanExtendsInsteadOfRestarting() {
        assertEquals(ScanDecision.Start, c.request(30_000))
        now = 10_000
        assertEquals(ScanDecision.Extend, c.request(30_000))
        assertEquals(40_000, c.runningUntilMs)
        // a shorter request never shortens it
        now = 11_000
        assertEquals(ScanDecision.Extend, c.request(5_000))
        assertEquals(40_000, c.runningUntilMs)
    }

    @Test
    fun anEndedScanCanStartAgain() {
        assertEquals(ScanDecision.Start, c.request(30_000))
        c.stopped()
        assertFalse(c.isRunning)
        assertEquals(ScanDecision.Start, c.request(30_000))
        now = 31_000
        assertFalse(c.isRunning)
    }

    @Test
    fun atMostFiveStartsPerThirtySeconds() {
        repeat(5) { assertEquals(ScanDecision.Start, c.request(1_000)); now += 2_000; c.stopped() }
        // five starts at 0, 2, 4, 6, 8 s; now = 10 s
        assertEquals(ScanDecision.TooFrequent(20_000), c.request(1_000))
        now = 30_000
        assertEquals(ScanDecision.Start, c.request(1_000)) // the first start has left the window
    }

    @Test
    fun aRefusedStartDoesNotCount() {
        assertEquals(ScanDecision.Start, c.request(1_000))
        c.startFailed()
        repeat(5) { now += 1; assertEquals(ScanDecision.Start, c.request(1_000)); c.stopped() }
    }

    @Test
    fun failureCodes() {
        assertTrue(ScanFailure.isTooFrequent(6))
        assertFalse(ScanFailure.isTooFrequent(2))
    }

    @Test
    fun statsContainOnlyCounts() {
        val s = ScanStats()
        s.seen(null); s.seen(BleDeviceKind.HEART_RATE); s.seen(BleDeviceKind.HEART_RATE); s.seen(BleDeviceKind.FTMS_ROWER)
        s.errorCode = 6
        assertEquals("advertisements=4 recognised=FTMS_ROWER:1,PM5:0,HEART_RATE:2 error=6", s.summary())
    }
}
