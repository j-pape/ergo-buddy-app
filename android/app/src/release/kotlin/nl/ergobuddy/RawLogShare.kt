package nl.ergobuddy

import android.content.Context
import java.io.File

/** The release twin of the debug-only `RawLogShare`: there is nothing here, and the file path list of a release build holds no folder of logs either. */
object RawLogShare {
    const val AVAILABLE = false

    @Suppress("UNUSED_PARAMETER")
    fun share(context: Context, logDir: File): Boolean = false
}
