package nl.ergobuddy.ios

import kotlinx.cinterop.ExperimentalForeignApi
import nl.ergobuddy.group.TextStore
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

/** A small text as one file (the seat in a group and the kept workouts); the folder is excluded from backups (see [excludeFolderFromBackup]). */
@OptIn(ExperimentalForeignApi::class)
internal class IosFileTextStore(private val path: String) : TextStore {
    override suspend fun load(): String? = NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)

    override suspend fun save(text: String?) {
        if (text == null) { NSFileManager.defaultManager.removeItemAtPath(path, error = null); return }
        // atomically: written beside it and then moved, so a phone that dies half way keeps the old one
        (text as NSString).writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }
}
