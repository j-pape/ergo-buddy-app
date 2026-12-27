package nl.ergobuddy.explore

import android.content.Context
import java.io.File

/** The release twin of the debug-only `ExploreHost`: a release build has no way to explore an unknown device. */
object ExploreHost {
    @Suppress("UNUSED_PARAMETER")
    fun create(context: Context, logDir: File): DeviceExplorer? = null
}
