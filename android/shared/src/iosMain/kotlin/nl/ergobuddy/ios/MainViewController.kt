package nl.ergobuddy.ios

import androidx.compose.ui.window.ComposeUIViewController
import nl.ergobuddy.account.createAccountController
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
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIDevice
import platform.UIKit.UIViewController

/** What exists once per process and outlives the screens: the data, the account (only one sync may run at a time) and the host. */
@OptIn(ExperimentalCoroutinesApi::class)
internal object IosGraph {
    private var host: IosAppHost? = null

    /** Switch for the group workouts, as `-PgroupsEnabled` on Android (on by default there too). */
    const val GROUPS_ENABLED = true

    /** Switch for the games, as `-PraceEnabled` on Android: on in every build, the store build included (GamesEnabledInStoreBuildTest checks this). */
    const val RACE_ENABLED = true

    /** Switch for schedules (from the website, and the planner's own through the account), as `-PschedulesEnabled` on Android. */
    const val SCHEDULES_ENABLED = true

    /**
     * The games are on when the build says so ([RACE_ENABLED]) or when the app was started with `-ergoGames YES` (iOS puts a launch argument in the user
     * defaults): the simulator test opens the games with it, a build from the store never gets that argument.
     */
    private fun gamesEnabled(): Boolean = RACE_ENABLED || NSUserDefaults.standardUserDefaults.boolForKey("ergoGames")

    fun host(version: String): IosAppHost = host ?: build(version).also { host = it }

    /** The host if the app has started (a link can arrive before the first screen). */
    fun currentHost(): IosAppHost? = host

    private fun build(version: String): IosAppHost {
        excludeFromBackup()
        val data = AppData(openErgoDatabase(), FileSystem.SYSTEM, sessionsRoot(), KeychainTokenStore())
        val account = createAccountController(
            data,
            SyncServer.baseUrl(null, debug = false),
            // the model name, not the name the user gave the phone: no personal data; [version] is CFBundleShortVersionString (App.swift)
            DeviceInfo(name = UIDevice.currentDevice.model, platform = "ios", appVersion = version),
            schedulesEnabled = SCHEDULES_ENABLED,
            clock = { (NSDate().timeIntervalSince1970 * 1000).toLong() },
            // the offset at that moment, so daylight saving is right
            utcOffsetMinutes = { ms -> NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(ms / 1000.0)).toInt() / 60 },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)),
        )
        // on app start; does nothing while no account is linked
        account.requestSync()
        // counts nothing in a build for the simulator tests (-ergoGames): they would play games over and over
        val usage = nl.ergobuddy.usage.UsageTracker(
            IosFileTextStore("${nl.ergobuddy.storage.appSupportDir()}/usage.json"),
            nl.ergobuddy.usage.HttpUsageApi(SyncServer.baseUrl(null, debug = false)),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            enabled = !NSUserDefaults.standardUserDefaults.boolForKey("ergoGames"),
            platform = "ios",
            clock = { (NSDate().timeIntervalSince1970 * 1000).toLong() },
        )
        // an opening: the app in front after a cold start or half an hour away. A process that the system starts in the background has no screen yet: the first
        // time it comes to the front counts.
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ -> usage.background() }
        center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ -> usage.foreground() }
        if (UIApplication.sharedApplication.applicationState != UIApplicationState.UIApplicationStateBackground) usage.foreground()
        return IosAppHost(version, data, account, if (GROUPS_ENABLED) IosGroups.create(data) else null, usage, gamesEnabled())
    }

    /** The data stays on this phone: the folder with the database and the sample files is not part of an iCloud or computer backup. */
    private fun excludeFromBackup() = excludeFolderFromBackup(nl.ergobuddy.storage.appSupportDir().toString())
}

/**
 * Entry point for the iOS app: SwiftUI hangs this UIViewController in its hierarchy (iosApp/Sources/App.swift). [version] is the app version from the Info.plist.
 * The Swift bridges (Bluetooth, orientation, Keychain) are set before this is called.
 */
fun MainViewController(version: String): UIViewController = ComposeUIViewController { App(IosGraph.host(version)) }
