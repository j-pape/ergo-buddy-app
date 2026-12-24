package nl.ergobuddy.core.erg

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class Pm5ParserTest {
    private fun dec(id: Int, b: ByteArray) = Pm5Parser.decode(id, b)

    @Test
    fun uuidFollowsTheBasePattern() {
        assertEquals("CE060035-43E5-11E4-916C-0800200C9A66", Pm5.uuid(0x35))
        assertEquals("CE060080-43E5-11E4-916C-0800200C9A66", Pm5.uuid(0x80))
        assertEquals("CE06003D-43E5-11E4-916C-0800200C9A66", Pm5.uuid(Pm5.FORCE_CURVE))
    }

    @Test
    fun generalStatus19Bytes() {
        // elapsed 123.45 s = 12345; distance 250.5 m = 2505; rowing state 1, stroke state 2 (driving), drag 115
        val m = dec(0x31, Pm5Bytes.general(12345, 2505, strokeState = 2, drag = 115)) as Pm5Message.General
        assertEquals(123.45, m.elapsedSec, 1e-9)
        assertEquals(250.5, m.distanceM, 1e-9)
        assertEquals(2, m.strokeState)
        assertEquals(115, m.dragFactor)
        assertNull((dec(0x31, Pm5Bytes.general(1, 1, drag = 0)) as Pm5Message.General).dragFactor)
    }

    @Test
    fun workoutStateAppearsInTheSample() {
        // byte 8 of 0x0031 = workout state; 10 = WORKOUTSTATE_WORKOUTEND
        val b = Pm5Bytes.general(100, 5).also { it[8] = 10 }
        val ev = Pm5Assembler().accept(pkt(0x31, b, 1.0)).filterIsInstance<Pm5Event.Sample>().single().sample
        assertEquals(10, ev.workoutState)
        assertEquals(10, (dec(0x31, b) as Pm5Message.General).workoutState)
    }

    @Test
    fun additionalStatus1DirectAndMultiplexed() {
        // speed 4.125 m/s, 24 spm, heart rate 142, pace 121.50 s, average 125.00 s
        val d = dec(0x32, Pm5Bytes.add1(1000, 4125, 24, 142, 12150, 12500)) as Pm5Message.Additional1
        assertEquals(4.125, d.speedMps, 1e-9)
        assertEquals(24, d.strokeRateSpm)
        assertEquals(142, d.heartRate)
        assertEquals(121.5, d.paceSec500!!, 1e-9)
        assertEquals(125.0, d.avgPaceSec500!!, 1e-9)
        assertNull(d.avgPowerW) // only in the multiplexed variant
        assertEquals(17, Pm5Bytes.add1(1, 1, 1, 1, 1, 1).size)

        val raw = Pm5Bytes.add1(1000, 4125, 24, 142, 12150, 12500, mux = true, avgPower = 187)
        assertEquals(19, raw.size)
        val m = dec(Pm5.MULTIPLEXED, Pm5Bytes.muxed(0x32, raw)) as Pm5Message.Additional1
        assertEquals(187, m.avgPowerW)
        assertEquals(142, m.heartRate)
        assertEquals(121.5, m.paceSec500!!, 1e-9)
    }

    @Test
    fun heartRate255AndZeroAreNoValue() {
        assertNull((dec(0x32, Pm5Bytes.add1(1, 1, 20, 255, 12000, 12000)) as Pm5Message.Additional1).heartRate)
        assertNull((dec(0x32, Pm5Bytes.add1(1, 1, 20, 0, 12000, 12000)) as Pm5Message.Additional1).heartRate)
        assertNull((dec(0x32, Pm5Bytes.add1(1, 1, 20, 150, 0, 0)) as Pm5Message.Additional1).paceSec500)
    }

    @Test
    fun additionalStatus2DirectAndMultiplexedDiffer() {
        val d = dec(0x33, Pm5Bytes.add2(500, avgPower = 175)) as Pm5Message.Additional2
        assertEquals(20, Pm5Bytes.add2(500, 175).size)
        assertEquals(175, d.avgPowerW)
        assertEquals(120, d.totalCalories)
        assertEquals(110.0, d.splitAvgPaceSec!!, 1e-9)
        assertEquals(165, d.splitAvgPowerW)
        assertEquals(540.0, d.lastSplitTimeSec, 1e-9)
        assertEquals(2500, d.lastSplitDistanceM)
        val raw = Pm5Bytes.add2(500, 175, mux = true)
        assertEquals(18, raw.size)
        val m = dec(Pm5.MULTIPLEXED, Pm5Bytes.muxed(0x33, raw)) as Pm5Message.Additional2
        assertNull(m.avgPowerW)
        assertEquals(120, m.totalCalories)
        assertEquals(165, m.splitAvgPowerW)
        assertEquals(540.0, m.lastSplitTimeSec, 1e-9)
        assertEquals(2500, m.lastSplitDistanceM)
    }

    @Test
    fun strokeDataDirectAndMultiplexed() {
        // end of drive: length 1.38 m, drive time 0.87 s, recovery 1.62 s, stroke distance 10.25 m, peak 2480 (248.0 lbf), average 1130, work 152.3 J, stroke 41
        val b = Pm5Bytes.stroke(5000, 800, 138, 87, 162, 1025, 2480, 1130, 1523, 41)
        assertEquals(20, b.size)
        val d = dec(0x35, b) as Pm5Message.StrokeData
        assertEquals(50.0, d.elapsedSec, 1e-9)
        assertEquals(80.0, d.distanceM, 1e-9)
        assertEquals(1.38, d.driveLengthM, 1e-9)
        assertEquals(0.87, d.driveTimeSec, 1e-9)
        assertEquals(1.62, d.recoveryTimeSec, 1e-9)
        assertEquals(10.25, d.strokeDistanceM, 1e-9)
        assertEquals(2480, d.peakForceRaw)
        assertEquals(1130, d.avgForceRaw)
        assertEquals(152.3, d.workJ!!, 1e-9)
        assertEquals(41, d.strokeCount)

        val mb = Pm5Bytes.stroke(5000, 800, 138, 87, 162, 1025, 2480, 1130, 0, 41, mux = true)
        assertEquals(18, mb.size)
        val m = dec(Pm5.MULTIPLEXED, Pm5Bytes.muxed(0x35, mb)) as Pm5Message.StrokeData
        assertNull(m.workJ)
        assertEquals(41, m.strokeCount)
        assertEquals(1130, m.avgForceRaw)
    }

    @Test
    fun additionalStrokeDirectAndMultiplexed() {
        val d = dec(0x36, Pm5Bytes.addStroke(5000, 182, 880, 41)) as Pm5Message.AdditionalStroke
        assertEquals(15, Pm5Bytes.addStroke(5000, 182, 880, 41).size)
        assertEquals(182, d.powerW)
        assertEquals(880, d.caloriesPerHour)
        assertEquals(41, d.strokeCount)
        assertEquals(100, d.projectedWorkTimeSec)
        assertEquals(2000, d.projectedWorkDistanceM)
        assertNull(d.workJ)
        val raw = Pm5Bytes.addStroke(5000, 182, 880, 41, mux = true, work = 1523)
        assertEquals(17, raw.size)
        assertEquals(152.3, (dec(Pm5.MULTIPLEXED, Pm5Bytes.muxed(0x36, raw)) as Pm5Message.AdditionalStroke).workJ!!, 1e-9)
    }

    @Test
    fun tooShortOrUnknownMessagesGiveUnparsed() {
        assertTrue(dec(0x35, ByteArray(19)) is Pm5Message.Unparsed)
        assertTrue(dec(0x31, ByteArray(0)) is Pm5Message.Unparsed)
        assertTrue(dec(Pm5.MULTIPLEXED, ByteArray(0)) is Pm5Message.Unparsed)
        assertTrue(dec(Pm5.MULTIPLEXED, bytes(le(0x35, 1), ByteArray(17))) is Pm5Message.Unparsed)
        assertTrue(dec(0x77, ByteArray(20)) is Pm5Message.Unparsed)
        // the force curve is not in the list of multiplexed ids
        assertTrue(dec(Pm5.MULTIPLEXED, bytes(le(0x3D, 1), le(0x11, 1), le(0, 1), le(100, 2))) is Pm5Message.Unparsed)
        assertTrue(dec(Pm5.FORCE_CURVE, bytes(le(0x13, 1), le(0, 1), le(5, 2))) is Pm5Message.Unparsed) // 3 points promised, 1 delivered
    }

    @Test
    fun forceCurveMessageNibblesAndLittleEndian() {
        // high nibble 3 = total, low nibble 2 = points; sequence number 1; points 0x0102 and 0xFF00 (LS then MS)
        val m = dec(Pm5.FORCE_CURVE, byteArrayOf(0x32, 0x01, 0x02, 0x01, 0x00, 0xFF.toByte())) as Pm5Message.ForceCurvePacket
        assertEquals(3, m.totalPackets)
        assertEquals(1, m.sequence)
        assertEquals(listOf(0x0102, 0xFF00), m.points)
        // a header only (2 bytes, 0 points) is allowed
        assertEquals(emptyList<Int>(), (dec(Pm5.FORCE_CURVE, byteArrayOf(0x10, 0x00)) as Pm5Message.ForceCurvePacket).points)
    }

    @Test
    fun firmwareAndCurveChoice() {
        val fw = Pm5Firmware.parse("8200-000468-459.037\u0000".encodeToByteArray())!!
        assertEquals(459, fw.version)
        assertEquals(37, fw.build)
        assertFalse(fw.newForceCurvePossible)
        assertTrue(Pm5Firmware.parse("8200-000468-459.062".encodeToByteArray())!!.newForceCurvePossible)
        assertNull(Pm5Firmware.parse("unknown".encodeToByteArray()))
        // 0x0043 takes precedence if it exists; otherwise 0x003D; without a list the firmware decides
        assertEquals(listOf(0x43, 0x3D), Pm5CurveChoice.candidates(setOf(0x3D, 0x43, 0x35), null))
        assertEquals(listOf(0x3D), Pm5CurveChoice.candidates(setOf(0x3D, 0x35), null))
        assertEquals(emptyList<Int>(), Pm5CurveChoice.candidates(setOf(0x35), null))
        assertEquals(listOf(0x3D), Pm5CurveChoice.candidates(null, fw))
        assertEquals(listOf(0x43, 0x3D), Pm5CurveChoice.candidates(null, Pm5Firmware("x", 459, 62)))
    }

    // ---- assembling the force curve ----

    private fun feed(a: ForceCurveAssembler, packets: List<ByteArray>, t0: Double = 1.0): List<CurveEvent> {
        val out = ArrayList<CurveEvent>()
        packets.forEachIndexed { i, b ->
            val m = Pm5Parser.decode(a.characteristic, b) as Pm5Message.ForceCurvePacket
            out += a.accept(m.totalPackets, m.sequence, m.points, ((t0 + i * 0.03) * 1e9).toLong())
        }
        return out
    }

    @Test
    fun curveFromThreeMessagesIsAssembled() {
        val pts = Pm5Bytes.curve(20, 250)
        val packets = Pm5Bytes.curvePackets(pts) // 9 + 9 + 2
        assertEquals(3, packets.size)
        assertEquals(2 + 18, packets[0].size)
        assertEquals(2 + 4, packets[2].size)
        val ev = feed(ForceCurveAssembler(Pm5.FORCE_CURVE), packets)
        assertEquals(1, ev.size)
        val c = (ev[0] as CurveEvent.Complete).curve
        assertEquals(pts, c.points)
        assertEquals(3, c.packets)
    }

    @Test
    fun curveOutOfOrderAndWithSequenceNumbersFromOneIsAlsoAssembled() {
        val pts = Pm5Bytes.curve(20, 250)
        val packets = Pm5Bytes.curvePackets(pts, firstSeq = 1)
        val ev = feed(ForceCurveAssembler(Pm5.FORCE_CURVE), listOf(packets[1], packets[2], packets[0]))
        assertEquals(1, ev.size)
        assertEquals(pts, (ev[0] as CurveEvent.Complete).curve.points)
    }

    @Test
    fun missingMessageGivesDroppedAtTheNextCurve() {
        val a = ForceCurveAssembler(Pm5.FORCE_CURVE)
        val first = Pm5Bytes.curvePackets(Pm5Bytes.curve(20, 250))
        assertTrue(feed(a, listOf(first[0], first[2])).isEmpty()) // message 1 lost: nothing to report yet
        assertTrue(a.hasPending)
        val next = Pm5Bytes.curvePackets(Pm5Bytes.curve(20, 240))
        val ev = feed(a, next, t0 = 2.0)
        assertEquals(2, ev.size)
        val dropped = ev[0] as CurveEvent.Dropped
        assertEquals(CurveDropReason.MISSING_PACKETS, dropped.reason)
        assertEquals(3, dropped.expectedPackets)
        assertEquals(listOf(0, 2), dropped.receivedSequences)
        assertEquals(Pm5Bytes.curve(20, 240), (ev[1] as CurveEvent.Complete).curve.points)
    }

    @Test
    fun incompleteCurveExpiresAfterTooLongPauseAndOnFlush() {
        val a = ForceCurveAssembler(Pm5.FORCE_CURVE)
        feed(a, Pm5Bytes.curvePackets(Pm5Bytes.curve(20, 250)).take(2))
        assertTrue(a.expire(1.5e9.toLong()).isEmpty())
        val e = a.expire(5_000_000_000L)
        assertEquals(CurveDropReason.STALE, (e.single() as CurveEvent.Dropped).reason)
        feed(a, Pm5Bytes.curvePackets(Pm5Bytes.curve(20, 250)).take(1), 10.0)
        assertEquals(1, a.flush(11_000_000_000L).size)
        assertFalse(a.hasPending)
    }

    @Test
    fun curveOfOneMessageAndTotalZero() {
        val a = ForceCurveAssembler(Pm5.FORCE_CURVE_NEW)
        val ev = feed(a, Pm5Bytes.curvePackets(listOf(1, 2, 3)))
        assertEquals(listOf(1, 2, 3), (ev.single() as CurveEvent.Complete).curve.points)
        val bad = a.accept(0, 0, emptyList(), 1L)
        assertEquals(CurveDropReason.MALFORMED, (bad.single() as CurveEvent.Dropped).reason)
    }

    // ---- assembling a stroke ----

    private fun strokesOf(ev: List<Pm5Event>) = ev.filterIsInstance<Pm5Event.Stroke>().map { it.stroke }

    private fun endDrive(asm: Pm5Assembler, count: Int, t: Double, elapsed: Int, recovery: Int = 0, strokeDist: Int = 0, peak: Int = 2500) =
        asm.accept(pkt(0x35, Pm5Bytes.stroke(elapsed, 100 * count, 140, 85, recovery, strokeDist, peak, 1100, 1500, count), t))

    @Test
    fun strokeWithCurvePowerAndSupplementAfterRecovery() {
        val asm = Pm5Assembler()
        asm.accept(pkt(0x31, Pm5Bytes.general(900, 10, drag = 120), 0.9))
        asm.accept(pkt(0x32, Pm5Bytes.add1(950, 4000, 22, 255, 12000, 12000), 0.95))
        assertTrue(endDrive(asm, 1, 1.0, 1000).isEmpty())
        val pts = Pm5Bytes.curve(20, 250)
        for ((i, b) in Pm5Bytes.curvePackets(pts).withIndex()) assertTrue(asm.accept(pkt(Pm5.FORCE_CURVE, b, 1.1 + i * 0.03)).isEmpty())
        asm.accept(pkt(0x36, Pm5Bytes.addStroke(1000, 180, 800, 1), 1.2))
        // end of recovery: same stroke counter, recovery and stroke distance updated
        assertTrue(endDrive(asm, 1, 2.8, 1260, recovery = 150, strokeDist = 1000).isEmpty())
        val live = asm.currentStroke()!!
        assertEquals(1.5, live.recoveryTimeSec!!, 1e-9)
        // next stroke: the first is emitted
        val out = strokesOf(endDrive(asm, 2, 3.6, 1700))
        assertEquals(1, out.size)
        val s = out[0]
        assertEquals(1, s.strokeCount)
        assertEquals(1.0, s.phoneSec, 1e-9) // first message of the stroke
        assertEquals(10.0, s.pmTimeSec!!, 1e-9)
        assertEquals(0.85, s.driveTimeSec!!, 1e-9)
        assertEquals(9.15, s.curveStartPmSec!!, 1e-9)
        assertEquals(1.5, s.recoveryTimeSec!!, 1e-9)
        assertEquals(10.0, s.strokeDistanceM!!, 1e-9)
        assertEquals(1.4, s.driveLengthM!!, 1e-9)
        assertEquals(250.0 * LBF_TO_N, s.peakForceN!!, 1e-6) // 2500 x 0.1 lbf
        assertEquals(110.0 * LBF_TO_N, s.avgForceN!!, 1e-6)
        assertEquals(150.0, s.workJ!!, 1e-9)
        assertEquals(180, s.powerW)
        assertEquals(22.0, s.spm!!, 1e-9)
        assertNull(s.heartRate) // 255 = none
        assertEquals(120, s.dragFactor)
        assertEquals(12000 / 100.0, s.splitSec500!!, 1e-9)
        val c = s.forceCurve!!
        assertEquals(20, c.size)
        assertEquals(ForceAxis.TIME, c.xKind)
        assertEquals(ForceCurveFormat.CLASSIC_003D, c.format)
        assertEquals(ForceUnit.LBF, c.unit.unit)
        assertTrue(c.unit.confident)
        assertEquals(250.0 * LBF_TO_N, c.peakN!!, 1e-6)
        assertEquals(20, c.xs(0.85).size)
        assertEquals(0.85, c.xs(0.85).last(), 1e-9)
        assertTrue(s.anomalies.isEmpty())
        assertEquals(1, strokesOf(asm.flush(9_000_000_000L)).size)
    }

    @Test
    fun forceUnitIsDerivedPerStrokeFromThePeakForce() {
        // curve in 0.1 lbf: maximum ~2480 at peak 2500 -> ratio ~1
        val asm = Pm5Assembler()
        endDrive(asm, 1, 1.0, 1000, peak = 2500)
        for ((i, b) in Pm5Bytes.curvePackets(Pm5Bytes.curve(18, 2480)).withIndex()) asm.accept(pkt(Pm5.FORCE_CURVE, b, 1.1 + i * 0.03))
        val c = asm.currentStroke()!!.forceCurve!!
        assertEquals(ForceUnit.DECI_LBF, c.unit.unit)
        assertEquals(2480 * 0.1 * LBF_TO_N, c.peakN!!, 1e-6)
        assertTrue(c.unit.confident)
    }

    @Test
    fun uncertainUnitFallsBackToTheLastCertainOneAndReportsIt() {
        val asm = Pm5Assembler()
        endDrive(asm, 1, 1.0, 1000, peak = 2500)
        for ((i, b) in Pm5Bytes.curvePackets(Pm5Bytes.curve(18, 2480)).withIndex()) asm.accept(pkt(Pm5.FORCE_CURVE, b, 1.1 + i * 0.03))
        val first = strokesOf(endDrive(asm, 2, 3.0, 1500, peak = 0)) // stroke 1 emitted: unit DECI is remembered
        assertEquals(ForceUnit.DECI_LBF, first.single().forceCurve!!.unit.unit)
        // stroke 2: peak 0 -> no ratio possible
        for ((i, b) in Pm5Bytes.curvePackets(Pm5Bytes.curve(18, 600)).withIndex()) asm.accept(pkt(Pm5.FORCE_CURVE, b, 3.1 + i * 0.03))
        val s = asm.flush(5_000_000_000L).filterIsInstance<Pm5Event.Stroke>().single().stroke
        assertEquals(ForceUnit.DECI_LBF, s.forceCurve!!.unit.unit)
        assertFalse(s.forceCurve!!.unit.confident)
        assertTrue(ErgAnomaly.CURVE_UNIT_UNSURE in s.anomalies)
    }

    @Test
    fun curveBeforeTheStrokeDataWaitsForTheStroke() {
        val asm = Pm5Assembler()
        for ((i, b) in Pm5Bytes.curvePackets(Pm5Bytes.curve(20, 250)).withIndex()) asm.accept(pkt(Pm5.FORCE_CURVE, b, 0.9 + i * 0.02))
        assertNull(asm.currentStroke())
        endDrive(asm, 1, 1.0, 1000)
        assertEquals(20, asm.currentStroke()!!.forceCurve!!.size)
    }

    @Test
    fun newFormatTakesPrecedenceAndGetsDistanceAsX() {
        val asm = Pm5Assembler()
        endDrive(asm, 1, 1.0, 1000)
        val classic = Pm5Bytes.curve(20, 250)
        val nw = Pm5Bytes.curve(24, 250)
        for ((i, b) in Pm5Bytes.curvePackets(classic).withIndex()) asm.accept(pkt(Pm5.FORCE_CURVE, b, 1.1 + i * 0.02))
        for ((i, b) in Pm5Bytes.curvePackets(nw).withIndex()) asm.accept(pkt(Pm5.FORCE_CURVE_NEW, b, 1.2 + i * 0.02))
        for ((i, b) in Pm5Bytes.curvePackets(classic).withIndex()) asm.accept(pkt(Pm5.FORCE_CURVE, b, 1.3 + i * 0.02))
        val c = asm.currentStroke()!!.forceCurve!!
        assertTrue(asm.newFormatSeen)
        assertEquals(24, c.size)
        assertEquals(ForceAxis.DISTANCE, c.xKind)
        assertEquals(ForceCurveFormat.NEW_0043_UNCERTAIN, c.format)
        assertEquals(Pm5Assembler.NEW_CURVE_SPACING_M, c.spacing!!, 1e-12)
        assertEquals(23 * 0.0296, c.xs(null).last(), 1e-9)
    }

    @Test
    fun fallsBackToClassicIfNoNewCurveArrives() {
        val asm = Pm5Assembler()
        endDrive(asm, 1, 1.0, 1000)
        for ((i, b) in Pm5Bytes.curvePackets(Pm5Bytes.curve(20, 250)).withIndex()) asm.accept(pkt(Pm5.FORCE_CURVE, b, 1.1 + i * 0.02))
        assertEquals(ForceAxis.TIME, asm.currentStroke()!!.forceCurve!!.xKind)
        assertFalse(asm.newFormatSeen)
    }

    @Test
    fun incompleteCurveIsReportedAndTheStrokeStaysWithoutCurve() {
        val asm = Pm5Assembler()
        endDrive(asm, 1, 1.0, 1000)
        val p = Pm5Bytes.curvePackets(Pm5Bytes.curve(20, 250))
        asm.accept(pkt(Pm5.FORCE_CURVE, p[0], 1.1))
        asm.accept(pkt(Pm5.FORCE_CURVE, p[2], 1.14))
        // the curve of the next stroke starts (sequence number 0 again) -> the previous one is incomplete
        val ev = asm.accept(pkt(Pm5.FORCE_CURVE, p[0], 3.5))
        val d = ev.filterIsInstance<Pm5Event.CurveDropped>().single().info
        assertEquals(CurveDropReason.STALE, d.reason) // more than the allowed pause between the messages
        assertNull(asm.currentStroke()!!.forceCurve)
    }

    @Test
    fun multiplexedStrokesWithPowerAndWork() {
        val asm = Pm5Assembler()
        asm.accept(pkt(Pm5.MULTIPLEXED, Pm5Bytes.muxed(0x35, Pm5Bytes.stroke(1000, 100, 140, 85, 0, 0, 2500, 1100, 0, 1, mux = true)), 1.0))
        asm.accept(pkt(Pm5.MULTIPLEXED, Pm5Bytes.muxed(0x36, Pm5Bytes.addStroke(1000, 177, 800, 1, mux = true, work = 1620)), 1.05))
        val s = asm.currentStroke()!!
        assertEquals(177, s.powerW)
        assertEquals(162.0, s.workJ!!, 1e-9)
        assertEquals(250.0 * LBF_TO_N, s.peakForceN!!, 1e-6)
    }

    @Test
    fun zerosBeforeTheFirstStrokeGiveNoStroke() {
        val asm = Pm5Assembler()
        asm.accept(pkt(0x35, Pm5Bytes.stroke(10, 0, 0, 0, 0, 0, 0, 0, 0, 0), 0.1))
        assertNull(asm.currentStroke())
    }

    // ---- stroke counter ----

    @Test
    fun counterJumpIsReported() {
        val asm = Pm5Assembler()
        endDrive(asm, 1, 1.0, 1000)
        endDrive(asm, 2, 3.0, 1300)
        val ev = endDrive(asm, 5, 9.0, 1900) // 3 strokes missed
        assertTrue(ev.filterIsInstance<Pm5Event.Anomaly>().single().kind == ErgAnomaly.COUNT_JUMP)
        assertTrue(ErgAnomaly.COUNT_JUMP in asm.currentStroke()!!.anomalies)
    }

    @Test
    fun swappedBytesAreRecognised_andCorrectedIfRequested() {
        // a device that swaps MSB/LSB sends 0x0100, 0x0200, 0x0300 for stroke 1, 2, 3
        fun run(order: CountByteOrder): Pm5Assembler {
            val asm = Pm5Assembler(order)
            for (k in 1..4) endDrive(asm, k * 256, k * 2.0, 1000 + k * 300)
            return asm
        }
        val spec = run(CountByteOrder.SPEC_LO_HI)
        assertTrue(spec.swappedCountHits >= 3)
        assertEquals(1024, spec.currentStroke()!!.strokeCount) // unchanged per spec
        assertTrue(ErgAnomaly.COUNT_BYTE_ORDER_SUSPECT in spec.currentStroke()!!.anomalies)
        val swapped = run(CountByteOrder.SWAPPED)
        assertEquals(4, swapped.currentStroke()!!.strokeCount)
        assertTrue(swapped.currentStroke()!!.anomalies.isEmpty())
    }

    @Test
    fun counterCheck() {
        val c = StrokeCountCheck()
        assertNull(c.check(10))
        assertNull(c.check(10))
        assertNull(c.check(11))
        assertEquals(ErgAnomaly.COUNT_JUMP, c.check(14))
        assertEquals(ErgAnomaly.COUNT_BACKWARD, c.check(9))
        assertEquals(ErgAnomaly.COUNT_RESET, c.check(1))
        val w = StrokeCountCheck()
        w.check(0xFFFF)
        assertNull(w.check(0)) // 16-bit overflow is +1
    }

    @Test
    fun unknownAndUnreadableMessagesAreReportedNotThrown() {
        val asm = Pm5Assembler()
        val ev = asm.accept(pkt(0x35, ByteArray(5), 1.0))
        assertNotNull(ev.filterIsInstance<Pm5Event.Undecoded>().singleOrNull())
        asm.accept(pkt(Pm5.FIRMWARE_REVISION, "8200-000468-459.062".encodeToByteArray(), 1.0))
        assertTrue(asm.firmware!!.newForceCurvePossible)
    }
}
