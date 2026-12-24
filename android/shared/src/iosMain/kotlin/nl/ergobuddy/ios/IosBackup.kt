package nl.ergobuddy.ios

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey

/** Marks a folder as not to be backed up (iCloud, computer backup). A failure is not fatal: the data is then simply included. */
@OptIn(ExperimentalForeignApi::class)
internal fun excludeFolderFromBackup(path: String) {
    NSURL.fileURLWithPath(path).setResourceValue(NSNumber(bool = true), forKey = NSURLIsExcludedFromBackupKey, error = null)
}
