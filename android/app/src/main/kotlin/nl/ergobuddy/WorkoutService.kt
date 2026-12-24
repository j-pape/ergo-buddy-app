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
import org.jetbrains.compose.resources.getString

/**
 * Foreground service that keeps the process (and so the running workout) alive when the screen locks or the user switches apps. It only shows the
 * persistent notification (block and countdown); the workout itself lives in the ViewModel. Type `connectedDevice` when a Bluetooth ergometer is in use
 * (the connection must stay alive), `dataSync` for the demo (no runtime prerequisite permission).
 */
class WorkoutService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: runBlocking { getString(Res.string.app_name) }
        val text = intent?.getStringExtra(EXTRA_TEXT).orEmpty()
        ensureChannel()
        val notification = build(title, text)
        // connectedDevice while a Bluetooth ergometer is in use (needs the BLUETOOTH_CONNECT permission to be granted at runtime on Android 14+),
        // otherwise (demo, or the permission is missing) dataSync
        val real = intent?.getBooleanExtra(EXTRA_DEVICE, false) == true
        val canUseDevice = Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val type = if (real && canUseDevice) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val name = runBlocking { getString(Res.string.notif_channel) }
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
        private const val EXTRA_DEVICE = "device"

        /** Starts the service or updates its notification text. */
        fun update(context: Context, title: String, text: String, realDevice: Boolean = false) {
            val i = Intent(context, WorkoutService::class.java).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_TEXT, text).putExtra(EXTRA_DEVICE, realDevice)
            context.startForegroundService(i)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, WorkoutService::class.java).setAction(ACTION_STOP))
        }
    }
}
