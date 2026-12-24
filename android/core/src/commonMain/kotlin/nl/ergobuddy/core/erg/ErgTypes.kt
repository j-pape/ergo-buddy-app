// Erg layer: common types for Concept2 PM5 and WaterRower/FTMS (ported from roei-coach, without the video-sync parts).
// Pure Kotlin, no Android. Anything the device does not supply is null; never make things up.
package nl.ergobuddy.core.erg

enum class ErgDeviceKind { PM5, FTMS_ROWER, DEMO_PM5, DEMO_WATERROWER }

/**
 * What a device can supply. `forceCurve` for the PM5 is "possible": a PM5v1 or old firmware has no force curve (the app checks this when connecting);
 * `heartRate` likewise (only with a paired band). `updateRateHz` is the typical status update rate (PM5: default 500 ms, spec 0x0034; FTMS: measured on a WaterRower S4 Comms: messages every 1.0 to 2.0 s, mean 1.16 s = approx. 0.85 Hz, December 2026, one device).
 */
data class ErgCapabilities(
    val forceCurve: Boolean,
    val strokeEvents: Boolean,
    val power: Boolean,
    val strokeRate: Boolean,
    val heartRate: Boolean,
    val splitPace: Boolean,
    val dragFactor: Boolean,
    val updateRateHz: Double,
) {
    companion object {
        private val PM5 = ErgCapabilities(true, true, true, true, true, true, true, 2.0)
        private val FTMS = ErgCapabilities(false, true, true, true, true, true, false, 0.85)
        fun of(kind: ErgDeviceKind): ErgCapabilities = when (kind) {
            ErgDeviceKind.PM5, ErgDeviceKind.DEMO_PM5 -> PM5
            ErgDeviceKind.FTMS_ROWER, ErgDeviceKind.DEMO_WATERROWER -> FTMS
        }
    }
}

/**
 * A raw Bluetooth message. `characteristic` is the 16-bit id: for the PM5 the `xxxx` part of CE06xxxx-43E5-11E4-916C-0800200C9A66 (e.g. 0x0035, 0x0080);
 * for FTMS 0x2AD1 (Rower Data). `phoneNanos` = `SystemClock.elapsedRealtimeNanos()` on receipt (the app supplies it; the core reads no clock).
 */
class RawErgPacket(val characteristic: Int, val bytes: ByteArray, val phoneNanos: Long) {
    val phoneSec: Double get() = phoneNanos / 1e9
    override fun equals(other: Any?) = other is RawErgPacket && characteristic == other.characteristic && phoneNanos == other.phoneNanos && bytes.contentEquals(other.bytes)
    override fun hashCode() = (characteristic * 31 + phoneNanos.hashCode()) * 31 + bytes.contentHashCode()
    override fun toString() = "RawErgPacket(0x${characteristic.toString(16)}, ${bytes.size} bytes, t=$phoneNanos)"
}

/** Unit of the force points in the curve. UNCERTAIN which one the PM5 uses: chosen per stroke against the peak force from stroke data (0.1 lbf). */
enum class ForceUnit { LBF, DECI_LBF }

/** Outcome of the unit check: `confident` = the ratio curve maximum / peak force clearly fit one unit; otherwise the last known (or default LBF). */
data class ForceUnitDecision(val unit: ForceUnit, val confident: Boolean, val ratioToPeak: Double?)

/** x-axis of a force curve: TIME = equal time steps over the drive (classic, 0x003D); DISTANCE = equal handle distance per point (new format, UNCERTAIN). */
enum class ForceAxis { TIME, DISTANCE }

enum class ForceCurveFormat { CLASSIC_003D, NEW_0043_UNCERTAIN }

/**
 * Force curve of one stroke, in newtons. `spacing`: for DISTANCE the distance between points (m; UNCERTAIN, approx. 0.0296 m on Model B-D); for TIME `null`, because the spec does not give
 * the time step: the points are assumed to be evenly spread over the drive (UNCERTAIN, see [xs]).
 */
data class ForceCurve(
    val forcesN: List<Double>,
    val xKind: ForceAxis,
    val spacing: Double?,
    val format: ForceCurveFormat,
    val unit: ForceUnitDecision,
) {
    val size: Int get() = forcesN.size
    val peakN: Double? get() = forcesN.maxOrNull()

    /** x values: DISTANCE = i * spacing (m); TIME = evenly 0..`driveTimeSec` (s, assumption); for TIME without a known `driveTimeSec` an empty list. */
    fun xs(driveTimeSec: Double?): List<Double> = when (xKind) {
        ForceAxis.DISTANCE -> forcesN.indices.map { it * (spacing ?: 0.0) }
        ForceAxis.TIME -> if (driveTimeSec == null || forcesN.size < 2) emptyList() else forcesN.indices.map { it * driveTimeSec / (forcesN.size - 1) }
    }
}

/** Deviations the parsers report without changing the data. */
enum class ErgAnomaly {
    /** Stroke counter jumped more than 1 forward (missed messages or strokes). */
    COUNT_JUMP,
    COUNT_BACKWARD,
    /** Counter started over (new workout); not an error, but a marker. */
    COUNT_RESET,
    /** The counter is only consistent if the two bytes are swapped (reported by one implementation, spec says Lo/Hi). */
    COUNT_BYTE_ORDER_SUSPECT,
    /** Force unit (lbf / 0.1 lbf) could not be derived from the peak force. */
    CURVE_UNIT_UNSURE,
}

/**
 * An instantaneous value from the device (status). Everything nullable: the device does not supply it, or it is "no value" (HR 255/0, pace 0/0xFFFF).
 * `deviceElapsedSec` is the time on the device (PM5: 0.01 s; FTMS: whole seconds and unreliable: never use for synchronisation).
 */
data class ErgSample(
    val phoneNanos: Long,
    val deviceElapsedSec: Double? = null,
    val distanceM: Double? = null,
    val speedMps: Double? = null,
    val strokeRateSpm: Double? = null,
    val avgStrokeRateSpm: Double? = null,
    val heartRate: Int? = null,
    val paceSec500: Double? = null,
    val avgPaceSec500: Double? = null,
    val powerW: Int? = null,
    val avgPowerW: Int? = null,
    val dragFactor: Int? = null,
    val strokeCount: Int? = null,
    /** PM5 stroke state (spec Appendix A, 0..4); FTMS: null. */
    val strokeState: Int? = null,
    val resistanceLevel: Int? = null,
    val energyKcal: Int? = null,
    val elapsedSec: Int? = null,
    val remainingSec: Int? = null,
    /** PM5 workout state (spec Appendix A: 1 = workout row, 10 = end, 11 = terminate, 12 = logged); FTMS: null. */
    val workoutState: Int? = null,
)

/**
 * One stroke. `phoneNanos` = receipt of the message that reported the stroke (PM5: end of drive; FTMS: the first message in which the counter went up, so up to one
 * update interval after the stroke). `pmTimeSec` = PM5 time in that message; `driveTimeSec` and the rest come from stroke data. Force in newtons.
 */
data class ErgStroke(
    val phoneNanos: Long,
    val strokeCount: Int? = null,
    val pmTimeSec: Double? = null,
    val driveTimeSec: Double? = null,
    val recoveryTimeSec: Double? = null,
    val driveLengthM: Double? = null,
    val strokeDistanceM: Double? = null,
    val peakForceN: Double? = null,
    val avgForceN: Double? = null,
    val workJ: Double? = null,
    val powerW: Int? = null,
    val splitSec500: Double? = null,
    val spm: Double? = null,
    val heartRate: Int? = null,
    val dragFactor: Int? = null,
    val forceCurve: ForceCurve? = null,
    val anomalies: Set<ErgAnomaly> = emptySet(),
) {
    val phoneSec: Double get() = phoneNanos / 1e9

    /** Start of the force curve on the PM5 clock: end of drive minus drive time (UNCERTAIN: assumes `pmTimeSec` is the end of the drive). */
    val curveStartPmSec: Double? get() = if (pmTimeSec != null && driveTimeSec != null) pmTimeSec - driveTimeSec else null
}

const val LBF_TO_N = 4.4482216

/** Little-endian read helpers (both protocols are little-endian). */
internal fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF
internal fun ByteArray.u16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)
internal fun ByteArray.u24(i: Int): Int = u8(i) or (u8(i + 1) shl 8) or (u8(i + 2) shl 16)
internal fun ByteArray.s16(i: Int): Int = u16(i).toShort().toInt()
