package nl.ergobuddy.ios

import androidx.compose.ui.window.ComposeUIViewController
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.account.SyncServer
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.openErgoDatabase
import nl.ergobuddy.storage.sessionsRoot
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.ui.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import okio.FileSystem
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIDevice
import platform.UIKit.UIViewController

/** What exists once per process and outlives the screens: the data, the account (only one sync may run at a time) and the host. */
@OptIn(ExperimentalCoroutinesApi::class)
internal object IosGraph {
    private var host: IosAppHost? = null

    /** Switch for the group workouts, as `-PgroupsEnabled` on Android (off there until they are finished). */
    const val GROUPS_ENABLED = true

    /** Switch for schedules that somebody else made, as `-PschedulesEnabled` on Android: off until they can be delivered through the account. */
    const val SCHEDULES_ENABLED = false

    fun host(version: String): IosAppHost = host ?: build(version).also { host = it }

    /** The host if the app has started (a link can arrive before the first screen). */
    fun currentHost(): IosAppHost? = host

    private fun build(version: String): IosAppHost {
        excludeFromBackup()
        val data = AppData(openErgoDatabase(), FileSystem.SYSTEM, sessionsRoot(), KeychainTokenStore())
        val account = AccountController(
            data,
            HttpSyncApi(SyncServer.baseUrl(null, debug = false)),
            // the model name, not the name the user gave the phone: no personal data
            DeviceInfo(name = UIDevice.currentDevice.model, platform = "ios", appVersion = version),
            { (NSDate().timeIntervalSince1970 * 1000).toLong() },
            CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)),
        )
        // on app start; does nothing while no account is linked
        account.requestSync()
        return IosAppHost(version, data, account, if (GROUPS_ENABLED) IosGroups.create(data) else null)
    }

    /** The data stays on this phone: the folder with the database and the sample files is not part of an iCloud or computer backup. */
    private fun excludeFromBackup() = excludeFolderFromBackup(nl.ergobuddy.storage.appSupportDir().toString())
}

/**
 * Entry point for the iOS app: SwiftUI hangs this UIViewController in its hierarchy (iosApp/Sources/App.swift). [version] is the app version from the Info.plist.
 * The Swift bridges (Bluetooth, orientation, Keychain) are set before this is called.
 */
fun MainViewController(version: String): UIViewController = ComposeUIViewController { App(IosGraph.host(version)) }
