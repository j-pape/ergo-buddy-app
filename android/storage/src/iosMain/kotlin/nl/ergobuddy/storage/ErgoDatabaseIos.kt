package nl.ergobuddy.storage

import kotlinx.cinterop.ExperimentalForeignApi
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

/** The app's Application Support folder (iOS creates it if needed); database and session folder live here. */
@OptIn(ExperimentalForeignApi::class)
fun appSupportDir(): Path {
    val url = NSFileManager.defaultManager.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, null)
    return requireNotNull(url?.path) { "Application Support not available" }.toPath()
}

/** iOS: the database `ergo-buddy.db` (bundled SQLite) in Application Support. */
fun openErgoDatabase(): ErgoDatabase = openErgoDatabase(appSupportDir())

/** The folder for the sample files of sessions: `<Application Support>/sessions`. */
fun sessionsRoot(dir: Path = appSupportDir()): Path = dir / "sessions"
