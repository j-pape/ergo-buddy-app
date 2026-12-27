package nl.ergobuddy

import nl.ergobuddy.ble.RawLogPicker
import nl.ergobuddy.core.ble.RawLogFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Sharing the raw logs is a test build thing: the code and the way to the files exist in debug only, and the files hold no account data. */
class RawLogShareTest {
    private fun text(path: String) = File(path).readText()

    @Test
    fun theReleaseBuildHasOnlyAnEmptyTwinAndNoFileProviderPathForLogs() {
        val release = text("src/release/kotlin/nl/ergobuddy/RawLogShare.kt")
        assertTrue("const val AVAILABLE = false" in release, release)
        assertFalse("FileProvider" in release || "ACTION_SEND" in release || "startActivity" in release, release)
        // what release uses is the main file: only the images of a workout
        assertFalse("share-logs" in text("src/main/res/xml/share_paths.xml"))
        assertTrue("share-logs/" in text("src/debug/res/xml/share_paths.xml"))
        val debug = text("src/debug/kotlin/nl/ergobuddy/RawLogShare.kt")
        assertTrue("const val AVAILABLE = true" in debug)
    }

    @Test
    fun nothingInMainSharesLogsItself() {
        val mainFiles = File("src/main").walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList()
        val offenders = mainFiles.filter { f -> "share-logs" in f.readText() }
        assertTrue(offenders.isEmpty(), "only the debug source set may do it: $offenders")
    }

    @Test
    fun onlyTheNewestRowerLogsAreChosenNotTheHeartRateOnes(@TempDir dir: File) {
        fun file(name: String, modified: Long, size: Int = 10) = File(dir, name).apply { writeBytes(ByteArray(size) { 1 }); setLastModified(modified) }
        file("erg-raw-a.jsonl.gz", 1_000)
        file("erg-raw-b.jsonl.gz", 2_000)
        file("erg-raw-c.jsonl.gz", 3_000)
        file("erg-raw-d.jsonl.gz", 4_000)
        file("hr-raw-x.jsonl.gz", 5_000)
        file("notes.txt", 6_000)
        file("erg-raw-empty.jsonl.gz", 7_000, size = 0)
        assertEquals(listOf("erg-raw-d.jsonl.gz", "erg-raw-c.jsonl.gz", "erg-raw-b.jsonl.gz"), RawLogPicker.latest(dir).map { it.name })
    }

    @Test
    fun theLogHeaderHoldsTheDeviceAndTheTimeAndNothingOfTheAccount() {
        val header = RawLogFormat.header("S4 Comms 41", "FTMS_ROWER", "AA:BB:CC:DD:EE:FF", 1L, 2L, "0.7.0")
        val keys = Regex("\"([a-zA-Z]+)\":").findAll(header).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("type", "format", "device", "kind", "address", "startPhoneNanos", "startEpochMillis", "app"), keys)
        assertFalse(listOf("name", "mail", "token", "account", "profile", "weight", "birth").any { w -> keys.any { w in it.lowercase() } })
    }

    @Test
    fun theExplorerOfUnknownDevicesIsADebugThingToo() {
        val release = text("src/release/kotlin/nl/ergobuddy/explore/ExploreHost.kt")
        assertTrue("= null" in release, release)
        assertFalse("Gatt" in release || "Scan" in release, release)
        val mainFiles = File("src/main").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(mainFiles.none { "AndroidDeviceExplorer" in it.readText() || "ExploreSession" in it.readText() }, "only the debug source set holds the explorer")
        assertTrue(File("src/debug/kotlin/nl/ergobuddy/explore/AndroidDeviceExplorer.kt").isFile)
    }

    @Test
    fun theExplorerNeverWritesAnythingButTheSubscription() {
        val code = text("src/debug/kotlin/nl/ergobuddy/explore/AndroidDeviceExplorer.kt")
        // the only writes are of the descriptor of the subscription; no characteristic is ever written
        assertFalse("writeCharacteristic" in code, "no characteristic is written")
        assertEquals(1, Regex("writeDescriptor\\(d, value\\)").findAll(code).count() + Regex("g\\.writeDescriptor\\(d\\)").findAll(code).count().coerceAtMost(1))
        assertTrue("CCCD" in code)
    }
}
