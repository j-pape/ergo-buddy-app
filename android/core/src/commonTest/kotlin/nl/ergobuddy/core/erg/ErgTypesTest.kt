package nl.ergobuddy.core.erg

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class ErgTypesTest {
    @Test
    fun capabilitiesPerDevice() {
        val pm = ErgCapabilities.of(ErgDeviceKind.PM5)
        assertTrue(pm.forceCurve && pm.strokeEvents && pm.power && pm.strokeRate && pm.heartRate && pm.splitPace && pm.dragFactor)
        assertEquals(2.0, pm.updateRateHz, 0.0)

        val fx = ErgCapabilities.of(ErgDeviceKind.FTMS_ROWER)
        assertFalse(fx.forceCurve)
        assertFalse(fx.dragFactor)
        assertTrue(fx.strokeEvents && fx.power && fx.strokeRate && fx.splitPace)
        assertEquals(0.85, fx.updateRateHz, 0.0)

        // the demos behave like the real device
        assertEquals(pm, ErgCapabilities.of(ErgDeviceKind.DEMO_PM5))
        assertEquals(fx, ErgCapabilities.of(ErgDeviceKind.DEMO_WATERROWER))
    }

    @Test
    fun rawPacketComparesByContent() {
        val a = RawErgPacket(0x35, byteArrayOf(1, 2, 3), 5L)
        assertEquals(a, RawErgPacket(0x35, byteArrayOf(1, 2, 3), 5L))
        assertFalse(a == RawErgPacket(0x35, byteArrayOf(1, 2, 4), 5L))
        assertEquals(5e-9, a.phoneSec, 1e-18)
    }

    @Test
    fun nothingIsMadeUp() {
        val s = ErgStroke(phoneNanos = 1L)
        assertNull(s.peakForceN)
        assertNull(s.forceCurve)
        assertNull(s.curveStartPmSec)
        assertTrue(s.anomalies.isEmpty())
        assertNull(ErgStroke(1L, pmTimeSec = 5.0).curveStartPmSec) // without drive time no curve start
        assertEquals(4.2, ErgStroke(1L, pmTimeSec = 5.0, driveTimeSec = 0.8).curveStartPmSec!!, 1e-12)
        // TIME curve without known drive time has no x axis
        val c = ForceCurve(listOf(1.0, 2.0, 1.0), ForceAxis.TIME, null, ForceCurveFormat.CLASSIC_003D, ForceUnitDecision(ForceUnit.LBF, true, 0.1))
        assertTrue(c.xs(null).isEmpty())
        assertEquals(listOf(0.0, 0.4, 0.8), c.xs(0.8))
    }
}
