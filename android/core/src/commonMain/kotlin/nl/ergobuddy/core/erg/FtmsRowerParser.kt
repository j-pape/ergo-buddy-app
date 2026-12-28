// FTMS Rower Data parser for WaterRower/ComModule and other FTMS rowing machines.
// Source: Bluetooth SIG, Fitness Machine Service 0x1826, characteristic Rower Data 0x2AD1 (GSS). Little-endian: uint16 flags, then the fields in fixed order
// of the set bits. Bit 0 (More Data) is inverted: bit = 0 means Stroke Rate (uint8, 0.5 spm) and Stroke Count (uint16) are in this message.
// UNCERTAIN: Resistance Level (bit 7) is uint8 per GSS (some implementations use sint16 0.1); the fields the ComModule actually sends (one recording: flags 0x0B2C).
package nl.ergobuddy.core.erg

object Ftms {
    const val ROWER_DATA = 0x2AD1
    const val SERVICE = 0x1826
    const val FEATURE = 0x2ACC
}

/**
 * One decoded Rower Data message; everything that is not flagged or is "no value" is null. `truncated` = the flags promised more fields than there were bytes
 * (the fields before that are valid). Pace 0 or 0xFFFF, heart rate 0 or 255 and energy 0xFFFF are "no value".
 */
data class FtmsFrame(
    val flags: Int,
    val moreData: Boolean,
    val truncated: Boolean = false,
    val strokeRateSpm: Double? = null,
    val strokeCount: Int? = null,
    val avgStrokeRateSpm: Double? = null,
    val totalDistanceM: Int? = null,
    val paceSec500: Int? = null,
    val avgPaceSec500: Int? = null,
    val powerW: Int? = null,
    val avgPowerW: Int? = null,
    val resistanceLevel: Int? = null,
    val energyTotalKcal: Int? = null,
    val energyPerHourKcal: Int? = null,
    val energyPerMinuteKcal: Int? = null,
    val heartRate: Int? = null,
    val metabolicEquivalent: Double? = null,
    val elapsedSec: Int? = null,
    val remainingSec: Int? = null,
) {
    fun toSample(phoneNanos: Long) = ErgSample(
        phoneNanos, distanceM = totalDistanceM?.toDouble(), strokeRateSpm = strokeRateSpm, avgStrokeRateSpm = avgStrokeRateSpm, heartRate = heartRate,
        paceSec500 = paceSec500?.toDouble(), avgPaceSec500 = avgPaceSec500?.toDouble(), powerW = powerW, avgPowerW = avgPowerW, strokeCount = strokeCount,
        resistanceLevel = resistanceLevel, energyKcal = energyTotalKcal, elapsedSec = elapsedSec, remainingSec = remainingSec,
    )
}

object FtmsRowerParser {
    /** Decodes one Rower Data message; null if there are no complete flags (fewer than 2 bytes). */
    fun parse(b: ByteArray): FtmsFrame? {
        if (b.size < 2) return null
        val flags = b.u16(0)
        fun has(bit: Int) = flags and (1 shl bit) != 0
        var pos = 2
        var truncated = false
        // returns the start position of a field of n bytes, or null (and marks truncated) if it no longer fits
        fun take(n: Int): Int? {
            if (truncated) return null
            if (pos + n > b.size) { truncated = true; return null }
            return pos.also { pos += n }
        }
        val moreData = has(0)
        var strokeRate: Double? = null
        var strokeCount: Int? = null
        if (!moreData) {
            take(1)?.let { strokeRate = b.u8(it) * 0.5 }
            take(2)?.let { strokeCount = b.u16(it) }
        }
        val avgRate = if (has(1)) take(1)?.let { b.u8(it) * 0.5 } else null
        val dist = if (has(2)) take(3)?.let { b.u24(it) } else null
        val pace = if (has(3)) take(2)?.let { b.u16(it).takeIf { v -> v != 0 && v != 0xFFFF } } else null
        val avgPace = if (has(4)) take(2)?.let { b.u16(it).takeIf { v -> v != 0 && v != 0xFFFF } } else null
        val power = if (has(5)) take(2)?.let { b.s16(it) } else null
        val avgPower = if (has(6)) take(2)?.let { b.s16(it) } else null
        // the resistance level is one byte in some versions of the specification and two in others: the length of the packet says which, when it says it for certain
        // (what comes after it is known); otherwise one byte, as before
        val resistance = if (has(7)) {
            val after = (if (has(8)) 5 else 0) + (if (has(9)) 1 else 0) + (if (has(10)) 1 else 0) + (if (has(11)) 2 else 0) + (if (has(12)) 2 else 0)
            val room = b.size - pos - after
            if (room == 2) take(2)?.let { b.s16(it) } else take(1)?.let { b.u8(it) }
        } else null
        var eTotal: Int? = null
        var ePerHour: Int? = null
        var ePerMin: Int? = null
        if (has(8)) {
            // the total is two bytes in the specification; the RP3 sends four (total, then per hour and per minute as usual). The length of the packet says which, when
            // what comes after the block is known: seven bytes of room means a four byte total, anything else is read as before
            val after = (if (has(9)) 1 else 0) + (if (has(10)) 1 else 0) + (if (has(11)) 2 else 0) + (if (has(12)) 2 else 0)
            val room = b.size - pos - after
            if (room == 7) {
                take(4)?.let { eTotal = (b.u16(it) + b.u16(it + 2) * 65536).takeIf { v -> v != 0xFFFF && v != -1 } }
            } else {
                take(2)?.let { eTotal = b.u16(it).takeIf { v -> v != 0xFFFF } }
            }
            take(2)?.let { ePerHour = b.u16(it).takeIf { v -> v != 0xFFFF } }
            take(1)?.let { ePerMin = b.u8(it).takeIf { v -> v != 0xFF } }
        }
        val hr = if (has(9)) take(1)?.let { b.u8(it).takeIf { v -> v != 0 && v != 255 } } else null
        val met = if (has(10)) take(1)?.let { b.u8(it) * 0.1 } else null
        val elapsed = if (has(11)) take(2)?.let { b.u16(it) } else null
        val remaining = if (has(12)) take(2)?.let { b.u16(it) } else null
        return FtmsFrame(
            flags, moreData, truncated, strokeRate, strokeCount, avgRate, dist, pace, avgPace, power, avgPower, resistance, eTotal, ePerHour, ePerMin, hr, met, elapsed, remaining,
        )
    }
}

/** A merged record of one or more messages; `incomplete` = the last message (More Data = 0, with the stroke fields) was missing. */
class FtmsRecord(val frame: FtmsFrame, val parts: Int, val incomplete: Boolean, val firstPhoneNanos: Long, val phoneNanos: Long)

/**
 * Merges messages with More Data = 1 with the next message with More Data = 0 (only the latter has the stroke fields). A later message wins per field.
 * A series that stalls longer than `maxGapNanos` or reaches `maxParts` is emitted as an incomplete record (stroke fields null: invent nothing).
 */
class FtmsMerger(private val maxGapNanos: Long = 2_000_000_000L, private val maxParts: Int = 4) {
    private var acc: FtmsFrame? = null
    private var parts = 0
    private var first = 0L
    private var last = 0L

    fun accept(f: FtmsFrame, phoneNanos: Long): List<FtmsRecord> {
        val out = ArrayList<FtmsRecord>()
        if (acc != null && phoneNanos - last > maxGapNanos) out += flush()
        acc = acc?.let { merge(it, f) } ?: f
        if (parts == 0) first = phoneNanos
        parts++
        last = phoneNanos
        if (!f.moreData) {
            out += FtmsRecord(acc!!, parts, false, first, phoneNanos)
            reset()
        } else if (parts >= maxParts) out += flush()
        return out
    }

    fun flush(): List<FtmsRecord> {
        val a = acc ?: return emptyList()
        val r = FtmsRecord(a, parts, true, first, last)
        reset()
        return listOf(r)
    }

    private fun reset() { acc = null; parts = 0 }

    private fun merge(a: FtmsFrame, b: FtmsFrame) = FtmsFrame(
        a.flags or b.flags, b.moreData, a.truncated || b.truncated,
        b.strokeRateSpm ?: a.strokeRateSpm, b.strokeCount ?: a.strokeCount, b.avgStrokeRateSpm ?: a.avgStrokeRateSpm, b.totalDistanceM ?: a.totalDistanceM,
        b.paceSec500 ?: a.paceSec500, b.avgPaceSec500 ?: a.avgPaceSec500, b.powerW ?: a.powerW, b.avgPowerW ?: a.avgPowerW, b.resistanceLevel ?: a.resistanceLevel,
        b.energyTotalKcal ?: a.energyTotalKcal, b.energyPerHourKcal ?: a.energyPerHourKcal, b.energyPerMinuteKcal ?: a.energyPerMinuteKcal, b.heartRate ?: a.heartRate,
        b.metabolicEquivalent ?: a.metabolicEquivalent, b.elapsedSec ?: a.elapsedSec, b.remainingSec ?: a.remainingSec,
    )
}

sealed class FtmsEvent {
    class Sample(val sample: ErgSample, val record: FtmsRecord) : FtmsEvent()
    class Stroke(val stroke: ErgStroke) : FtmsEvent()
    class Anomaly(val kind: ErgAnomaly, val detail: String, val phoneNanos: Long) : FtmsEvent()
    class Undecoded(val reason: String, val phoneNanos: Long) : FtmsEvent()
}

/**
 * Session for an FTMS rowing machine: bytes -> flags -> merge -> samples and strokes. A stroke = the stroke counter goes up; the stroke gets the phone time of the
 * message in which that became visible (PER_STROKE: accurate to about one report interval). The first counter is only the initial state (no stroke). With a jump > 1 comes
 * one stroke with COUNT_JUMP (the times of the missed strokes are unknown). The time on the device is never used for synchronisation (the ComModule can jump back).
 */
class FtmsRowerSession(maxGapNanos: Long = 2_000_000_000L) {
    private val merger = FtmsMerger(maxGapNanos)
    private val check = StrokeCountCheck()
    private var lastCount: Int? = null

    fun accept(p: RawErgPacket): List<FtmsEvent> {
        if (p.characteristic != Ftms.ROWER_DATA) return listOf(FtmsEvent.Undecoded("unsupported: 0x${p.characteristic.toString(16)}", p.phoneNanos))
        val frame = FtmsRowerParser.parse(p.bytes) ?: return listOf(FtmsEvent.Undecoded("too short: ${p.bytes.size} bytes", p.phoneNanos))
        return merger.accept(frame, p.phoneNanos).flatMap { handle(it) }
    }

    fun flush(): List<FtmsEvent> = merger.flush().flatMap { handle(it) }

    private fun handle(r: FtmsRecord): List<FtmsEvent> {
        val out = ArrayList<FtmsEvent>()
        val f = r.frame
        out += FtmsEvent.Sample(f.toSample(r.phoneNanos), r)
        val c = f.strokeCount ?: return out
        val prev = lastCount
        val anomaly = check.check(c)
        lastCount = c
        if (anomaly != null) out += FtmsEvent.Anomaly(anomaly, "stroke count $c after ${prev ?: "?"}", r.phoneNanos)
        if (prev == null || anomaly == ErgAnomaly.COUNT_RESET || anomaly == ErgAnomaly.COUNT_BACKWARD) return out
        val d = (c - prev) and 0xFFFF
        if (d == 0) return out
        out += FtmsEvent.Stroke(
            ErgStroke(
                phoneNanos = r.phoneNanos, strokeCount = c, powerW = f.powerW, splitSec500 = f.paceSec500?.toDouble(), spm = f.strokeRateSpm, heartRate = f.heartRate,
                anomalies = if (anomaly != null) setOf(anomaly) else emptySet(),
            ),
        )
        return out
    }
}
