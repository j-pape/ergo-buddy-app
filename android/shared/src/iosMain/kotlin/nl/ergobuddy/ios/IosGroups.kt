package nl.ergobuddy.ios

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import nl.ergobuddy.account.SyncServer
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupProfile
import nl.ergobuddy.group.HttpGroupApi
import nl.ergobuddy.group.KeptWorkouts
import nl.ergobuddy.group.KtorRelayDialer
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.appSupportDir
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/**
 * Builds the group workouts for iOS, the counterpart of `AppGraph.groupController` on Android: the same API, the relay over a WebSocket (Ktor with the Darwin engine), the seat
 * and the kept workouts as small files. Only this file knows how a [GroupController] is made; the screens and the controller itself are the shared ones.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal object IosGroups {
    fun create(data: AppData): GroupController {
        val folder = appSupportDir().toString()
        return GroupController(
            HttpGroupApi(SyncServer.baseUrl(null, debug = false)),
            KtorRelayDialer(),
            object : GroupProfile {
                override suspend fun profile() = data.profile.get()
                override suspend fun deviceToken() = data.deviceToken()
                override val currentYear: Int get() = NSCalendar.currentCalendar.component(NSCalendarUnitYear, NSDate()).toInt()
            },
            ::uptimeMs,
            CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)),
            IosFileTextStore("$folder/group-seat.json"),
            kept = KeptWorkouts(IosFileTextStore("$folder/group-workouts.json"), data.workouts) { (NSDate().timeIntervalSince1970 * 1000).toLong() },
        )
    }
}

/**
 * A join link (`https://ergo-buddy.nl/groep#code`) that iOS gave to the app as a universal link: hands it to the group, which shows the group screen. Called from Swift
 * (`onOpenURL`); does nothing when the app has no group workouts.
 */
fun openGroupLink(link: String) {
    IosGraph.currentHost()?.groups?.openLink(link)
}
