package nl.ergobuddy.ble

import android.util.Log
import nl.ergobuddy.core.ble.RawLogFormat
import nl.ergobuddy.core.erg.RawErgPacket
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.concurrent.Executors
import java.util.zip.GZIPOutputStream

/**
 * Writes every received BLE packet with its phone timestamp to a gzip-compressed JSON Lines file, off the main thread (one writer thread; the callers only queue a
 * string). The stream is flushed at most every 2 s, so after a crash everything but the last moments can be read (`zcat` reports a truncated end, the lines before it are fine).
 */
class RawLogWriter(val file: File, header: String) : AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "raw-log").apply { isDaemon = true } }
    private var writer: OutputStreamWriter? = null
    private var gz: GZIPOutputStream? = null
    private var lastFlushMs = 0L
    @Volatile private var closed = false

    init {
        OPEN.add(file.absoluteFile)
        executor.execute {
            try {
                file.parentFile?.mkdirs()
                val g = GZIPOutputStream(FileOutputStream(file), 8192, true)
                gz = g
                writer = OutputStreamWriter(g, Charsets.UTF_8)
                writeLine(header)
            } catch (e: Exception) {
                Log.w(TAG, "Cannot write the raw log ${file.path}", e)
            }
        }
    }

    fun packet(p: RawErgPacket) = enqueue(RawLogFormat.packet(p.phoneNanos, p.characteristic, p.bytes))

    fun note(phoneNanos: Long, text: String) = enqueue(RawLogFormat.note(phoneNanos, text))

    /** A line that is already in the format of the log (see [RawLogFormat]); the exploration of an unknown device writes its own kinds. */
    fun line(text: String) = enqueue(text)

    private fun enqueue(line: String) {
        if (closed) return
        executor.execute { writeLine(line) }
    }

    private fun writeLine(line: String) {
        val w = writer ?: return
        try {
            w.write(line)
            w.write("\n")
            val now = System.currentTimeMillis()
            if (now - lastFlushMs >= 2000) {
                w.flush()
                lastFlushMs = now
            }
        } catch (e: Exception) {
            Log.w(TAG, "Raw log write failed", e)
            writer = null
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        OPEN.remove(file.absoluteFile)
        executor.execute {
            try { writer?.flush(); gz?.finish(); gz?.close() } catch (_: Exception) {}
            writer = null
        }
        executor.shutdown()
    }

    companion object {
        private const val TAG = "RawLogWriter"
        private val OPEN: MutableSet<File> = java.util.concurrent.ConcurrentHashMap.newKeySet()

        /** True while a writer for [file] is open (such a log is never deleted). */
        fun isOpen(file: File): Boolean = file.absoluteFile in OPEN
    }
}
