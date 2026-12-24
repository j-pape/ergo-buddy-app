package nl.ergobuddy

import nl.ergobuddy.ble.RawLogRetention
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class RawLogRetentionTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun log(dir: File, name: String, ageDays: Long): File = File(dir, name).apply { writeText("x"); setLastModified(now - ageDays * day) }

    @Test
    fun deletesOnlyLogsOlderThanThirtyDays(@TempDir dir: File) {
        val old = log(dir, "erg-raw-old.jsonl.gz", 31)
        val edge = log(dir, "erg-raw-edge.jsonl.gz", 29)
        val fresh = log(dir, "hr-raw-new.jsonl.gz", 1)
        val other = log(dir, "notes.txt", 90)
        assertEquals(1, RawLogRetention.deleteExpired(dir, now) { false })
        assertFalse(old.exists())
        assertTrue(edge.exists() && fresh.exists() && other.exists(), "only raw logs, only the expired ones")
    }

    @Test
    fun neverDeletesTheLogInUse(@TempDir dir: File) {
        val inUse = log(dir, "erg-raw-open.jsonl.gz", 60)
        val old = log(dir, "erg-raw-old.jsonl.gz", 60)
        RawLogRetention.deleteExpired(dir, now) { it == inUse }
        assertTrue(inUse.exists())
        assertFalse(old.exists())
        RawLogRetention.deleteAll(dir) { it == inUse }
        assertTrue(inUse.exists(), "also not when everything is wiped")
    }

    @Test
    fun wipingAllDataRemovesEveryLog(@TempDir dir: File) {
        log(dir, "erg-raw-a.jsonl.gz", 1); log(dir, "hr-raw-b.jsonl.gz", 2)
        assertEquals(2, RawLogRetention.deleteAll(dir) { false })
        assertEquals(0, dir.listFiles()!!.size)
    }
}
