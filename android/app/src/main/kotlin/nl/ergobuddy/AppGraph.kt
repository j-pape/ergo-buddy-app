package nl.ergobuddy

import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.util.Calendar
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupProfile
import nl.ergobuddy.group.HttpGroupApi
import nl.ergobuddy.group.KeptWorkouts
import nl.ergobuddy.group.KtorRelayDialer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.createAccountController
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.account.SyncServer
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.usage.HttpUsageApi
import nl.ergobuddy.usage.UsageTracker
import nl.ergobuddy.storage.appData
import nl.ergobuddy.storage.sync.DeviceInfo

/** What exists once per process and outlives the activity: the data and the account (only one sync may run at a time). */
class AppGraph private constructor(context: Context) {
    val data: AppData = appData(context)

    /** Null in a build without the account feature: then nothing that could synchronise even exists. */
    val account: AccountController? = if (BuildConfig.ACCOUNT_ENABLED) accountController(context) else null

    /** Null in a build without internet. Counts and sends nothing in a debug build, nor before the rower said yes. */
    /** Replaced only by the lifecycle test, which needs a tracker that counts (a debug build counts nothing). */
    internal var usage: UsageTracker? = if (BuildConfig.ACCOUNT_ENABLED) usageTracker(context) else null

    /** Null unless group workouts are built in (they are by default): then nothing that could make or join a group even exists. */
    val groups: GroupController? = if (BuildConfig.GROUPS_ENABLED) groupController(context) else null

    private fun usageTracker(context: Context) = UsageTracker(
        FileTextStore(File(context.noBackupFilesDir, "usage.json")),
        HttpUsageApi(SyncServer.baseUrl(BuildConfig.SYNC_BASE_URL.ifBlank { null }, BuildConfig.DEBUG)),
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
        enabled = !BuildConfig.DEBUG,
        platform = "android",
        clock = SystemClock::elapsedRealtime,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun groupController(context: Context) = GroupController(
        HttpGroupApi(SyncServer.baseUrl(BuildConfig.SYNC_BASE_URL.ifBlank { null }, BuildConfig.DEBUG)),
        KtorRelayDialer(),
        object : GroupProfile {
            override suspend fun profile() = data.profile.get()
            override suspend fun deviceToken() = data.deviceToken()
            override val currentYear: Int get() = Calendar.getInstance().get(Calendar.YEAR)
        },
        SystemClock::elapsedRealtime,
        CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)),
        FileTextStore(File(context.noBackupFilesDir, "group-seat.json")),
        kept = KeptWorkouts(FileTextStore(File(context.noBackupFilesDir, "group-workouts.json")), data.workouts, System::currentTimeMillis),
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun accountController(context: Context): AccountController {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        return createAccountController(
            data,
            SyncServer.baseUrl(BuildConfig.SYNC_BASE_URL.ifBlank { null }, BuildConfig.DEBUG),
            DeviceInfo(name = "${Build.MANUFACTURER} ${Build.MODEL}", platform = "android", appVersion = version.orEmpty()),
            schedulesEnabled = BuildConfig.SCHEDULES_ENABLED,
            clock = System::currentTimeMillis,
            utcOffsetMinutes = { java.util.TimeZone.getDefault().getOffset(it) / 60_000 },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)),
        )
    }

    companion object {
        @Volatile private var instance: AppGraph? = null

        fun get(context: Context): AppGraph = instance ?: synchronized(this) {
            instance ?: AppGraph(context.applicationContext).also { instance = it }
        }
    }
}
