// Test helper: build bytes according to the tables of the PM5 spec (rev 1.30) and the FTMS definition. All fields little-endian.
package nl.ergobuddy.core.erg

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Little-endian bytes of `v` in `n` bytes. */
fun le(v: Int, n: Int): ByteArray = ByteArray(n) { ((v ushr (8 * it)) and 0xFF).toByte() }

fun bytes(vararg parts: ByteArray): ByteArray = parts.fold(ByteArray(0)) { a, b -> a + b }

fun pkt(id: Int, b: ByteArray, tSec: Double) = RawErgPacket(id, b, (tSec * 1e9).toLong())

object Pm5Bytes {
    /** 0x0031, 19 bytes. */
    fun general(elapsed: Int, dist: Int, strokeState: Int = 2, drag: Int = 115) =
        bytes(le(elapsed, 3), le(dist, 3), le(2, 1), le(0, 1), le(1, 1), le(1, 1), le(strokeState, 1), le(dist, 3), le(0, 3), le(0, 1), le(drag, 1))

    /** 0x0032, 17 bytes; `mux` = 19 bytes (with avg power before machine type). */
    fun add1(elapsed: Int, speedMmps: Int, spm: Int, hr: Int, pace: Int, avgPace: Int, mux: Boolean = false, avgPower: Int = 150) =
        bytes(le(elapsed, 3), le(speedMmps, 2), le(spm, 1), le(hr, 1), le(pace, 2), le(avgPace, 2), le(0, 2), le(0, 3), if (mux) le(avgPower, 2) else ByteArray(0), le(0, 1))

    /** 0x0033, 20 bytes; `mux` = 18 bytes (without avg power). */
    fun add2(elapsed: Int, avgPower: Int, mux: Boolean = false) =
        bytes(le(elapsed, 3), le(3, 1), if (mux) ByteArray(0) else le(avgPower, 2), le(120, 2), le(11000, 2), le(165, 2), le(900, 2), le(5400, 3), le(2500, 3)).also {
            // split pace 110.00 s, power 165 W, 900 cal/h, last split 540.0 s and 2500 m
        }

    /** 0x0035, 20 bytes; `mux` = 18 bytes (without work). Force in 0.1 lbf. */
    fun stroke(elapsed: Int, dist: Int, driveLen: Int, driveTime: Int, recovery: Int, strokeDist: Int, peak: Int, avg: Int, work: Int, count: Int, mux: Boolean = false) =
        bytes(le(elapsed, 3), le(dist, 3), le(driveLen, 1), le(driveTime, 1), le(recovery, 2), le(strokeDist, 2), le(peak, 2), le(avg, 2), if (mux) ByteArray(0) else le(work, 2), le(count, 2))

    /** 0x0036, 15 bytes; `mux` = 17 bytes (with work at the end). */
    fun addStroke(elapsed: Int, power: Int, calHr: Int, count: Int, mux: Boolean = false, work: Int = 1500) =
        bytes(le(elapsed, 3), le(power, 2), le(calHr, 2), le(count, 2), le(100, 3), le(2000, 3), if (mux) le(work, 2) else ByteArray(0))

    fun muxed(id: Int, payload: ByteArray) = bytes(le(id, 1), payload)

    /** A force curve as messages of at most `perPacket` points: byte 0 = total (high nibble) + number of points (low nibble), byte 1 = sequence number from `firstSeq`. */
    fun curvePackets(points: List<Int>, perPacket: Int = 9, firstSeq: Int = 0): List<ByteArray> {
        val chunks = points.chunked(perPacket)
        return chunks.mapIndexed { i, c -> bytes(le((chunks.size shl 4) or c.size, 1), le(firstSeq + i, 1), *c.map { le(it, 2) }.toTypedArray()) }
    }

    /** A smooth curve with `n` points and maximum exactly `peak`. */
    fun curve(n: Int, peak: Int): List<Int> {
        val raw = List(n) { sin(PI * (it + 0.5) / n) }
        val m = raw.max()
        return raw.map { (it / m * peak).roundToInt() }
    }
}
