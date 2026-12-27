package nl.ergobuddy.ble

import java.io.File

/** Which raw logs a test build shares: the rowing machine's, the newest few. Never the heart rate logs (health data) and nothing else in the folder. */
object RawLogPicker {
    const val MAX_FILES = 3
    private val NAME = Regex("^(erg|explore)-raw-.*\\.jsonl\\.gz$")

    fun latest(dir: File, max: Int = MAX_FILES): List<File> =
        dir.listFiles().orEmpty().filter { it.isFile && NAME.matches(it.name) && it.length() > 0 }.sortedByDescending { it.lastModified() }.take(max)
}
