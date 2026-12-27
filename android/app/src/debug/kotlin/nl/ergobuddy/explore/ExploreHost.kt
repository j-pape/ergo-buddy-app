package nl.ergobuddy.explore

import android.content.Context
import java.io.File

/** Debug builds only: the explorer of unknown devices. The release twin gives null, so a release build has nothing of it. */
object ExploreHost {
    fun create(context: Context, logDir: File): DeviceExplorer? = AndroidDeviceExplorer(context, logDir)
}
