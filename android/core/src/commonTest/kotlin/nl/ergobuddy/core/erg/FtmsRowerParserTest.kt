package nl.ergobuddy.core.erg

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class FtmsRowerParserTest {
    private fun frame(flags: Int, vararg fields: ByteArray) = bytes(le(flags, 2), *fields)
    private fun rp(b: ByteArray, t: Double) = pkt(Ftms.ROWER_DATA, b, t)

    /** Realistic ComModule frame: flags 0x0B2C = distance, pace, power, energy, heart rate, elapsed time (+ stroke rate and count because bit 0 = 0), 20 bytes. */
    private fun comModule(count: Int, spm2: Int = 48, power: Int = 180, pace: Int = 135, hr: Int = 142, elapsed: Int = 301) = frame(
        0x0B2C, le(spm2, 1), le(count, 2), le(1234, 3), le(pace, 2), le(power and 0xFFFF, 2), le(52, 2), le(600, 2), le(10, 1), le(hr, 1), le(elapsed, 2),
    )

    @Test
    fun comModuleFlags0B2C() {
        val b = comModule(57)
        assertEquals(20, b.size)
        assertEquals(0x2C.toByte(), b[0])
        assertEquals(0x0B.toByte(), b[1])
        val f = FtmsRowerParser.parse(b)!!
        assertEquals(0x0B2C, f.flags)
        assertFalse(f.moreData)
        assertFalse(f.truncated)
        assertEquals(24.0, f.strokeRateSpm!!, 1e-9)
        assertEquals(57, f.strokeCount)
        assertEquals(1234, f.totalDistanceM)
        assertEquals(135, f.paceSec500)
        assertEquals(180, f.powerW)
        assertEquals(52, f.energyTotalKcal)
        assertEquals(600, f.energyPerHourKcal)
        assertEquals(10, f.energyPerMinuteKcal)
        assertEquals(142, f.heartRate)
        assertEquals(301, f.elapsedSec)
        assertNull(f.avgStrokeRateSpm)
        assertNull(f.avgPaceSec500)
        assertNull(f.avgPowerW)
        assertNull(f.resistanceLevel)
        assertNull(f.metabolicEquivalent)
        assertNull(f.remainingSec)
    }

    @Test
    fun allFieldsInTheOrderOfTheBits() {
        val b = frame(
            0x1FFE, le(46, 1), le(0x1234, 2), // bit 0 = 0: stroke rate (0.5 spm) and count
            le(50, 1), // bit 1: average stroke rate 25.0
            le(70000, 3), // bit 2: distance
            le(125, 2), le(130, 2), // bit 3, 4: pace, average pace
            le(200, 2), le(190, 2), // bit 5, 6: power, average power
            le(7, 1), // bit 7: resistance level (uint8 per GSS)
            le(300, 2), le(900, 2), le(15, 1), // bit 8: energy total, per hour, per minute
            le(150, 1), le(85, 1), // bit 9: heart rate, bit 10: MET 8.5
            le(1800, 2), le(600, 2), // bit 11: elapsed, bit 12: remaining
        )
        val f = FtmsRowerParser.parse(b)!!
        assertFalse(f.truncated)
        assertEquals(23.0, f.strokeRateSpm!!, 1e-9)
        assertEquals(0x1234, f.strokeCount)
        assertEquals(25.0, f.avgStrokeRateSpm!!, 1e-9)
        assertEquals(70000, f.totalDistanceM)
        assertEquals(125, f.paceSec500)
        assertEquals(130, f.avgPaceSec500)
        assertEquals(200, f.powerW)
        assertEquals(190, f.avgPowerW)
        assertEquals(7, f.resistanceLevel)
        assertEquals(300, f.energyTotalKcal)
        assertEquals(900, f.energyPerHourKcal)
        assertEquals(15, f.energyPerMinuteKcal)
        assertEquals(150, f.heartRate)
        assertEquals(8.5, f.metabolicEquivalent!!, 1e-9)
        assertEquals(1800, f.elapsedSec)
        assertEquals(600, f.remainingSec)
    }

    @Test
    fun minimalFlagsGiveOnlyStrokeRateAndCount() {
        val f = FtmsRowerParser.parse(frame(0x0000, le(40, 1), le(9, 2)))!!
        assertEquals(20.0, f.strokeRateSpm!!, 1e-9)
        assertEquals(9, f.strokeCount)
        assertNull(f.totalDistanceM)
        assertNull(f.powerW)
        assertNull(f.heartRate)
        assertFalse(f.truncated)
    }

    @Test
    fun moreDataFrameHasNoStrokeFields() {
        // bit 0 = 1: no stroke rate and count, but distance (bit 2) and power (bit 5)
        val f = FtmsRowerParser.parse(frame(0x0001 or 0x0004 or 0x0020, le(500, 3), le(150, 2)))!!
        assertTrue(f.moreData)
        assertNull(f.strokeRateSpm)
        assertNull(f.strokeCount)
        assertEquals(500, f.totalDistanceM)
        assertEquals(150, f.powerW)
    }

    @Test
    fun negativePowerIsSint16() {
        val f = FtmsRowerParser.parse(frame(0x0020, le(40, 1), le(1, 2), le(-35 and 0xFFFF, 2)))!!
        assertEquals(-35, f.powerW)
        assertEquals(-1, FtmsRowerParser.parse(frame(0x0040, le(40, 1), le(1, 2), le(0xFFFF, 2)))!!.avgPowerW)
    }

    @Test
    fun paceZeroAndFfffAreNoValueHeartRateZeroToo() {
        val a = FtmsRowerParser.parse(frame(0x0008 or 0x0010 or 0x0200, le(40, 1), le(1, 2), le(0, 2), le(0xFFFF, 2), le(0, 1)))!!
        assertNull(a.paceSec500)
        assertNull(a.avgPaceSec500)
        assertNull(a.heartRate)
        val b = FtmsRowerParser.parse(frame(0x0008 or 0x0200, le(40, 1), le(1, 2), le(0xFFFE, 2), le(255, 1)))!!
        assertEquals(0xFFFE, b.paceSec500)
        assertNull(b.heartRate)
    }

    @Test
    fun energyUnavailableIsNull() {
        val f = FtmsRowerParser.parse(frame(0x0100, le(40, 1), le(1, 2), le(0xFFFF, 2), le(0xFFFF, 2), le(0xFF, 1)))!!
        assertNull(f.energyTotalKcal)
        assertNull(f.energyPerHourKcal)
        assertNull(f.energyPerMinuteKcal)
    }

    @Test
    fun truncatedMessageGivesTheFieldsThatWereThere() {
        val full = comModule(57)
        val f = FtmsRowerParser.parse(full.copyOf(11))!! // power (2 bytes) no longer fits
        assertTrue(f.truncated)
        assertEquals(57, f.strokeCount)
        assertEquals(1234, f.totalDistanceM)
        assertEquals(135, f.paceSec500)
        assertNull(f.powerW)
        assertNull(f.heartRate)
        assertNull(f.elapsedSec)
        assertNull(FtmsRowerParser.parse(ByteArray(1)))
    }

    @Test
    fun mergingMoreDataWithNextMessage() {
        val m = FtmsMerger()
        val a = FtmsRowerParser.parse(frame(0x0001 or 0x0004, le(500, 3)))!!
        val b = FtmsRowerParser.parse(frame(0x0020, le(40, 1), le(12, 2), le(150, 2)))!!
        assertTrue(m.accept(a, 1_000_000_000L).isEmpty())
        val r = m.accept(b, 1_100_000_000L).single()
        assertEquals(2, r.parts)
        assertFalse(r.incomplete)
        assertEquals(500, r.frame.totalDistanceM)
        assertEquals(150, r.frame.powerW)
        assertEquals(12, r.frame.strokeCount)
        assertEquals(1_000_000_000L, r.firstPhoneNanos)
        assertEquals(1_100_000_000L, r.phoneNanos)
        assertFalse(r.frame.moreData)
    }

    @Test
    fun incompleteSeriesIsReleasedAsIncompleteWithoutStrokeFields() {
        val m = FtmsMerger(maxGapNanos = 2_000_000_000L)
        val a = FtmsRowerParser.parse(frame(0x0001 or 0x0004, le(500, 3)))!!
        assertTrue(m.accept(a, 1_000_000_000L).isEmpty())
        val next = FtmsRowerParser.parse(frame(0x0004, le(40, 1), le(12, 2), le(510, 3)))!!
        val out = m.accept(next, 9_000_000_000L) // much later
        assertEquals(2, out.size)
        assertTrue(out[0].incomplete)
        assertNull(out[0].frame.strokeCount)
        assertEquals(500, out[0].frame.totalDistanceM)
        assertFalse(out[1].incomplete)
        assertEquals(510, out[1].frame.totalDistanceM)
        // flush of a running series
        assertTrue(m.accept(a, 20_000_000_000L).isEmpty())
        assertTrue(m.flush().single().incomplete)
    }

    private fun strokesOf(ev: List<FtmsEvent>) = ev.filterIsInstance<FtmsEvent.Stroke>().map { it.stroke }

    @Test
    fun strokesFromCounterIncreaseWithPhoneTime() {
        val s = FtmsRowerSession()
        assertTrue(strokesOf(s.accept(rp(comModule(10), 1.0))).isEmpty()) // initial state
        assertTrue(strokesOf(s.accept(rp(comModule(10), 2.0))).isEmpty())
        val st = strokesOf(s.accept(rp(comModule(11, spm2 = 50, power = 210), 3.0))).single()
        assertEquals(3.0, st.phoneSec, 1e-9)
        assertEquals(11, st.strokeCount)
        assertEquals(210, st.powerW)
        assertEquals(25.0, st.spm!!, 1e-9)
        assertEquals(135.0, st.splitSec500!!, 1e-9)
        assertEquals(142, st.heartRate)
        assertNull(st.pmTimeSec) // the time on the device is not usable
        assertNull(st.forceCurve)
        // counter 65535 -> 0 is +1
        val w = FtmsRowerSession()
        w.accept(rp(comModule(0xFFFF), 1.0))
        assertEquals(1, strokesOf(w.accept(rp(comModule(0), 3.0))).size)
    }

    @Test
    fun jumpAndResetAreReportedWithoutInventing() {
        val s = FtmsRowerSession()
        s.accept(rp(comModule(10), 1.0))
        val ev = s.accept(rp(comModule(13), 5.0))
        val st = strokesOf(ev).single() // one stroke, the times of the missed ones are unknown
        assertTrue(ErgAnomaly.COUNT_JUMP in st.anomalies)
        assertTrue(ev.filterIsInstance<FtmsEvent.Anomaly>().single().kind == ErgAnomaly.COUNT_JUMP)
        // new workout: counter starts over; no stroke at the reset, but at the next one
        val r = s.accept(rp(comModule(0), 20.0))
        assertTrue(strokesOf(r).isEmpty())
        assertTrue(r.filterIsInstance<FtmsEvent>().any { it is FtmsEvent.Anomaly })
        assertEquals(1, strokesOf(s.accept(rp(comModule(1), 22.0))).size)
    }

    @Test
    fun timeOnTheDeviceJumpsBackButTheStrokesStayCorrect() {
        val s = FtmsRowerSession()
        s.accept(rp(comModule(1, elapsed = 100), 1.0))
        val ev = s.accept(rp(comModule(2, elapsed = 40), 3.0)) // ComModule jump back
        assertEquals(3.0, strokesOf(ev).single().phoneSec, 1e-9)
        assertEquals(40, (ev.first() as FtmsEvent.Sample).sample.elapsedSec)
    }

    @Test
    fun theMoreDataPairGivesASampleAndAStroke() {
        val s = FtmsRowerSession()
        s.accept(rp(frame(0x0000, le(40, 1), le(5, 2)), 1.0))
        val e1 = s.accept(rp(frame(0x0001 or 0x0004, le(800, 3)), 2.0))
        assertTrue(e1.isEmpty())
        val e2 = s.accept(rp(frame(0x0020, le(44, 1), le(6, 2), le(190, 2)), 2.05))
        val sample = e2.filterIsInstance<FtmsEvent.Sample>().single().sample
        assertEquals(800.0, sample.distanceM!!, 1e-9)
        assertEquals(190, sample.powerW)
        assertEquals(2.05, strokesOf(e2).single().phoneSec, 1e-9)
    }

    @Test
    fun otherCharacteristicOrTooShortIsUndecoded() {
        val s = FtmsRowerSession()
        assertTrue(s.accept(pkt(0x2ACD, ByteArray(10), 1.0)).single() is FtmsEvent.Undecoded)
        assertTrue(s.accept(rp(ByteArray(1), 1.0)).single() is FtmsEvent.Undecoded)
    }

    @Test fun theResistanceFieldIsOneOrTwoBytesAsTheLengthOfThePacketSaysAndNothingAfterItIsMisread() {
        // flags: no "more data" bit (stroke rate and count first), power (5), resistance (7), energy (8), elapsed time (11)
        val flags = (1 shl 5) or (1 shl 7) or (1 shl 8) or (1 shl 11)
        val head = bytes(le(flags, 2), le(48, 1), le(12, 2), le(180, 2)) // 24 spm, 12 strokes, 180 W
        val tail = bytes(le(500, 2), le(900, 2), le(15, 1), le(75, 2)) // energy 500 kcal, 900 per hour, 15 per minute, 75 s
        val one = FtmsRowerParser.parse(bytes(head, le(7, 1), tail))!!
        val two = FtmsRowerParser.parse(bytes(head, le(7, 2), tail))!!
        for (f in listOf(one, two)) {
            assertEquals(12, f.strokeCount)
            assertEquals(180, f.powerW)
            assertEquals(7, f.resistanceLevel)
            assertEquals(75, f.elapsedSec)
            assertEquals(500, f.energyTotalKcal)
        }
        // a packet whose length does not say (nothing after the resistance to measure against, one byte too many or too few): as before, one byte
        val flagsLast = (1 shl 5) or (1 shl 7)
        val noTail = FtmsRowerParser.parse(bytes(le(flagsLast, 2), le(48, 1), le(12, 2), le(180, 2), le(7, 1)))!!
        assertEquals(7, noTail.resistanceLevel)
    }

    // real RP3 packets (anonymised, 1 s apart): flags 0x0165 holds distance, power, average power and a seven byte energy block, then 0x001A holds the stroke fields
    @Test fun anEnergyBlockOfSevenBytesIsFourBytesTotalThenPerHourAndPerMinute() {
        val energy = bytes(le(0, 4), le(0x01AD, 2), le(7, 1))
        val f = FtmsRowerParser.parse(bytes(le(0x0165, 2), le(31, 3), le(17, 2), le(13, 2), energy))!!
        assertFalse(f.truncated)
        assertEquals(31, f.totalDistanceM)
        assertEquals(17, f.powerW)
        assertEquals(13, f.avgPowerW)
        assertEquals(0, f.energyTotalKcal)
        assertEquals(429, f.energyPerHourKcal)
        assertEquals(7, f.energyPerMinuteKcal)
        val withTotal = FtmsRowerParser.parse(bytes(le(0x0165, 2), le(31, 3), le(17, 2), le(13, 2), le(12, 4), le(0x01AD, 2), le(7, 1)))!!
        assertEquals(12, withTotal.energyTotalKcal)
        assertEquals(429, withTotal.energyPerHourKcal)
    }

    @Test fun anEnergyBlockBeforeOtherFieldsIsStillReadByLength() {
        // heart rate after the block: seven bytes of block plus one of heart rate
        val f = FtmsRowerParser.parse(bytes(le(0x0301, 2), le(0, 4), le(300, 2), le(5, 1), le(150, 1)))!!
        assertEquals(300, f.energyPerHourKcal)
        assertEquals(5, f.energyPerMinuteKcal)
        assertEquals(150, f.heartRate)
    }
}
