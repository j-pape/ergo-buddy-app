package nl.ergobuddy

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import nl.ergobuddy.ble.RawLogPicker
import java.io.File

/**
 * Debug builds only (this file lives in `src/debug`; `src/release` has an empty twin): hands the latest raw logs of the rowing machine to the share sheet. The files are copied
 * into one cache folder that only the debug build's FileProvider paths reach (`src/debug/res/xml/share_paths.xml`), with a read grant for the chosen app only.
 */
object RawLogShare {
    const val AVAILABLE = true
    const val CACHE_FOLDER = "share-logs"

    fun share(context: Context, logDir: File): Boolean {
        val files = RawLogPicker.latest(logDir)
        if (files.isEmpty()) return false
        val dir = File(context.cacheDir, CACHE_FOLDER).apply { mkdirs() }
        dir.listFiles().orEmpty().forEach { it.delete() }
        val uris = files.map { f ->
            val copy = File(dir, f.name)
            f.copyTo(copy, overwrite = true)
            FileProvider.getUriForFile(context, "${context.packageName}.share", copy)
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/gzip"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = ClipData.newRawUri("", uris.first()).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { context.startActivity(chooser); true } catch (e: Exception) { false }
    }
}
