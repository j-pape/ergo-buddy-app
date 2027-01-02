package nl.ergobuddy

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.content.ContextCompat
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.notif_channel
import nl.ergobuddy.shared.resources.app_name
import nl.ergobuddy.language.appString

/**
 * Foreground service (type `connectedDevice`) that keeps the process, and so the running workout and its Bluetooth connection, alive when the screen
 * locks or the user switches apps. It only shows the persistent notification (block and countdown); the workout itself lives in the ViewModel. It runs
 * for a real rowing machine only: a demo workout has nothing to keep connected and waits until the app is back.
 */
class WorkoutService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: runBlocking { appString(Res.string.app_name) }
        val text = intent?.getStringExtra(EXTRA_TEXT).orEmpty()
        ensureChannel()
        val notification = build(title, text)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val name = runBlocking { appString(Res.string.notif_channel) }
        // also when it exists: creating it again renames it to the language the app is in now
        if (nm.getNotificationChannel(CHANNEL_ID)?.name?.toString() != name) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun build(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ergo)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "workout"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "nl.ergobuddy.action.STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"

        /** Whether this process asked for the service, so that nothing is started only to be told to stop. */
        private var asked = false

        /**
         * Starts the service or updates its notification text. Does nothing without the permission to use a Bluetooth device (Android 12+): from
         * Android 14 a `connectedDevice` service without it would crash, and there is no connection to keep yet. A later call starts it.
         */
        fun update(context: Context, title: String, text: String) {
            if (Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
            val i = Intent(context, WorkoutService::class.java).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_TEXT, text)
            // not allowed when the app is already out of sight and the service is not running; the next call in sight starts it
            asked = try { context.startForegroundService(i); true } catch (e: IllegalStateException) { asked }
        }

        fun stop(context: Context) {
            if (!asked) return
            asked = false
            context.startService(Intent(context, WorkoutService::class.java).setAction(ACTION_STOP))
        }
    }
}
