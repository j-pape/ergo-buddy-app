package nl.ergobuddy.storage

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.sim.RowingPhysics
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource

/**
 * Compact binary format of the 1 Hz sample series of a session (kept out of the database: a session of an hour is 3600 points).
 *
 * Layout (big endian): magic `EBS2`, count (Int), then per point: t seconds (Int), power W, heart rate bpm, spm, split seconds (each an unsigned
 * Short, `0xFFFF` = no value). 12 bytes per point, about 43 KB for an hour. The magic carries the format version; a new layout gets a new magic.
 *
 * `EBS1` has the same layout. It marks a session from before the distance was computed from watts: its stored distance is the machine's own, so the
 * distance shown is derived from the samples instead (see [SessionRepository]).
 */
object SampleFile {
    private const val MAGIC = "EBS2"
    private const val MAGIC_MACHINE_DISTANCE = "EBS1"
    private const val NONE = 0xFFFF

    /** [machineDistance] writes format `EBS1`: for a session whose stored distance is the machine's own, as an export of format 1 holds. */
    fun write(sink: BufferedSink, samples: List<SamplePoint>, machineDistance: Boolean = false) {
        sink.writeUtf8(if (machineDistance) MAGIC_MACHINE_DISTANCE else MAGIC)
        sink.writeInt(samples.size)
        for (p in samples) {
            sink.writeInt(p.tSec)
            sink.writeShort(encode(p.powerW))
            sink.writeShort(encode(p.heartRate))
            sink.writeShort(encode(p.spm))
            sink.writeShort(encode(p.splitSec))
        }
    }

    fun read(source: BufferedSource): List<SamplePoint> {
        val magic = source.readUtf8(MAGIC.length.toLong())
        require(magic == MAGIC || magic == MAGIC_MACHINE_DISTANCE) { "Unknown sample file format: $magic" }
        val n = source.readInt()
        require(n >= 0) { "Corrupt sample file" }
        return List(n) {
            SamplePoint(source.readInt(), decode(source.readShort()), decode(source.readShort()), decode(source.readShort()), decode(source.readShort()))
        }
    }

    /** True for a file of a session whose stored distance is the machine's own (format `EBS1`). Reads only the magic, without consuming it. */
    fun hasMachineDistance(source: BufferedSource): Boolean = source.peek().readUtf8(MAGIC.length.toLong()) == MAGIC_MACHINE_DISTANCE

    /**
     * The distance of a sample series from its watts (Concept2 formula): each point holds until the next one, at most [MAX_HOLD_SEC] seconds (the
     * clock stands still in a pause, but points can be missing). Null when no point has power.
     */
    fun distanceFromWatts(samples: List<SamplePoint>): Int? {
        if (samples.none { it.powerW != null }) return null
        var metres = 0.0
        for ((i, p) in samples.withIndex()) {
            val seconds = if (i + 1 < samples.size) (samples[i + 1].tSec - p.tSec).coerceIn(0, MAX_HOLD_SEC) else 1
            metres += RowingPhysics.speedFromPower(p.powerW?.toDouble() ?: 0.0) * seconds
        }
        return roundHalfUpInt(metres)
    }

    private const val MAX_HOLD_SEC = 5

    fun encodeToBytes(samples: List<SamplePoint>): ByteArray = Buffer().also { write(it, samples) }.readByteArray()

    private fun encode(v: Int?): Int = if (v == null) NONE else v.coerceIn(0, NONE - 1)

    private fun decode(s: Short): Int? = (s.toInt() and 0xFFFF).let { if (it == NONE) null else it }
}
