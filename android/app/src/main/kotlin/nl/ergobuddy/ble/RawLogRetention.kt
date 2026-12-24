package nl.ergobuddy.ble

import java.io.File

/**
 * Housekeeping of the raw Bluetooth logs (decision G9): files older than [MAX_AGE_DAYS] days are deleted, and "Alle gegevens wissen" deletes them all.
 * A log that is still being written ([RawLogWriter.isOpen]) is never touched.
 */
object RawLogRetention {
    const val MAX_AGE_DAYS = 30

    /** Deletes the logs in [dir] last written more than [MAX_AGE_DAYS] days before [nowMs]; returns how many were removed. */
    fun deleteExpired(dir: File, nowMs: Long, isOpen: (File) -> Boolean = RawLogWriter::isOpen): Int =
        delete(dir, isOpen) { nowMs - it.lastModified() > MAX_AGE_DAYS * 86_400_000L }

    /** Deletes every log in [dir] (the wipe of all data). */
    fun deleteAll(dir: File, isOpen: (File) -> Boolean = RawLogWriter::isOpen): Int = delete(dir, isOpen) { true }

    private fun delete(dir: File, isOpen: (File) -> Boolean, selector: (File) -> Boolean): Int {
        var n = 0
        for (f in dir.listFiles().orEmpty()) {
            if (!f.isFile || !f.name.endsWith(".jsonl.gz")) continue
            if (isOpen(f) || !selector(f)) continue
            if (f.delete()) n++
        }
        return n
    }
}
