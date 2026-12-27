package nl.ergobuddy

import android.content.Context
import java.io.File

/** The release twin of the debug-only `RawLogShare`: there is nothing here, and the FileProvider of a release build cannot reach any log either. */
object RawLogShare {
    const val AVAILABLE = false

    @Suppress("UNUSED_PARAMETER")
    fun share(context: Context, logDir: File): Boolean = false
}
