package nl.ergobuddy

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.OrientationEventListener
import android.os.Looper
import android.os.Handler
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.ble.AndroidDeviceManager
import nl.ergobuddy.ble.RawLogRetention
import java.io.File
import nl.ergobuddy.device.RepositoryDeviceStore
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.language.AppLanguage
import nl.ergobuddy.speech.CoachSpeaker
import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.storage.AppData
import java.util.TimeZone
import nl.ergobuddy.ui.App

/**
 * Launcher activity (follows the device orientation; only the workout screen locks landscape): hosts the shared Compose [App] and provides the Android parts: speech, keep-screen-on,
 * immersive mode and the foreground service during a workout.
 */
class MainActivity : ComponentActivity(), AppHost {
    private val graph: AppGraph by lazy { AppGraph.get(this) }
    override val data: AppData get() = graph.data
    override val account: AccountController? get() = graph.account
    override val imageSharing: ImageSharing by lazy { AndroidImageSharing(this) }
    override val groups: GroupController? get() = graph.groups
    override val usage: nl.ergobuddy.usage.UsageTracker? get() = graph.usage
    override val raceEnabled: Boolean = BuildConfig.RACE_ENABLED
    override val englishEnabled: Boolean = BuildConfig.ENGLISH_ENABLED

    override fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else if (!workoutActive) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun shareText(text: String): Boolean = try {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, null))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    private var onImportPicked: ((PickedFile) -> Unit)? = null
    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val picked = onImportPicked
        onImportPicked = null
        if (uri != null && picked != null) readImportFile(uri, picked)
    }

    override fun pickImportFile(onPicked: (PickedFile) -> Unit) {
        onImportPicked = onPicked
        // any type: file managers do not agree on the type of a .json file
        openDocument.launch(arrayOf("*/*"))
    }

    /** Reads off the main thread; a file far larger than an export can be is not read. */
    private fun readImportFile(uri: Uri, onPicked: (PickedFile) -> Unit) {
        Thread {
            val name = contentResolver.displayName(uri)
            val text = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(64 * 1024)
                    while (buffer.size() <= MAX_IMPORT_BYTES) {
                        val read = input.read(chunk)
                        if (read < 0) return@use buffer.toByteArray().decodeToString()
                        buffer.write(chunk, 0, read)
                    }
                    null
                }
            }.getOrNull()
            runOnUiThread { onPicked(PickedFile(name, text)) }
        }.start()
    }
    override val debugTools: Boolean = BuildConfig.DEBUG
    override val appVersion: String by lazy { runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "" }
    override fun nowMs(): Long = System.currentTimeMillis()
    override fun utcOffsetMinutes(epochMs: Long): Int = TimeZone.getDefault().getOffset(epochMs) / 60_000

    private var pendingExport: String? = null
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = pendingExport
        pendingExport = null
        if (uri != null && text != null) contentResolver.openOutputStream(uri)?.use { it.write(text.encodeToByteArray()) }
    }

    override fun exportFile(fileName: String, mimeType: String, content: String) {
        pendingExport = content
        createDocument.launch(fileName)
    }
    private val rawLogDir by lazy { File(filesDir, "erg-logs") }
    override fun deleteExpiredRawLogs() { RawLogRetention.deleteExpired(rawLogDir, System.currentTimeMillis()) }
    override fun deleteAllRawLogs() { RawLogRetention.deleteAll(rawLogDir) }
    override val deviceExplorer: nl.ergobuddy.explore.DeviceExplorer? by lazy { nl.ergobuddy.explore.ExploreHost.create(this, rawLogDir) }
    override val canShareRawLogs: Boolean get() = RawLogShare.AVAILABLE
    override fun shareRawLogs(): Boolean = RawLogShare.share(this, rawLogDir)
    override fun openUrl(url: String): Boolean = try {
        // a mail address goes to the mail apps only (no permission needed), a web address to the browser
        val intent = if (url.startsWith("mailto:")) Intent(Intent.ACTION_SENDTO, Uri.parse(url)) else Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    override val speaker: Speaker by lazy { CoachSpeaker { language -> RecordedVoiceSpeaker(this, AndroidSpeaker(this, language = language)) } }
    private var workoutActive = false
    private var lastTitle = ""
    private var lastText = ""

    override val devices: DeviceManager by lazy { AndroidDeviceManager(this, RepositoryDeviceStore(data.devices)) }
    private var blePermissionDone: (() -> Unit)? = null
    private val blePermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        blePermissionDone?.invoke()
        blePermissionDone = null
    }
    private var realDevice = false

    override fun requestBlePermissions(onDone: () -> Unit) {
        val missing = devices.missingPermissions()
        if (missing.isEmpty()) { onDone(); return }
        blePermissionDone = onDone
        blePermissions.launch(missing.toTypedArray())
    }

    override fun onWorkoutDeviceUse(real: Boolean) {
        realDevice = real
        if (workoutActive) refreshWorkoutService()
    }

    /** The foreground service runs for a workout on a real rowing machine only. */
    private fun refreshWorkoutService() {
        if (workoutActive && realDevice) WorkoutService.update(this, lastTitle, lastText) else WorkoutService.stop(this)
    }

    private var foregroundListener: ((Boolean) -> Unit)? = null

    override fun watchForeground(listener: ((Boolean) -> Unit)?) {
        foregroundListener = listener
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* the service runs either way */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppLanguage.reapply()
        super.onCreate(savedInstanceState)
        // edge to edge with always-dark system bar icons: the app is light (also when the phone is in dark mode), the default style would turn the icons white
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        // old raw Bluetooth logs go after 30 days (decision G9), off the main thread
        Thread { deleteExpiredRawLogs(); AndroidImageSharing.cleanUp(this) }.start()
        setContent { ProvideRootInsets { App(this) } }
        // on app start; does nothing while no account is linked
        if (savedInstanceState == null) account?.requestSync()
    }

    override fun onWorkoutActive(active: Boolean) {
        if (active == workoutActive) return
        workoutActive = active
        // a workout that goes on while the app is away keeps being the same opening (the recreation of the activity for a rotation is not the end of one)
        if (active || !isChangingConfigurations) usage?.workoutActive(active)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (active) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            // the notification belongs to the foreground service: only asked for when there will be one
            if (realDevice && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            refreshWorkoutService()
        } else {
            // the window of an activity that is being recreated (rotation) is going away anyway; the new one takes over the service
            if (isChangingConfigurations) return
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.show(WindowInsetsCompat.Type.systemBars())
            WorkoutService.stop(this)
        }
    }

    override val animationsEnabled: Boolean
        get() = android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    /** Waits for the phone to be held upright after a workout; null when not waiting. */
    private var uprightSensor: OrientationEventListener? = null
    private var upright: UprightRelease? = null

    override fun releaseLandscapeWhenUpright() {
        stopWaitingForUpright()
        val handler = Handler(Looper.getMainLooper())
        val release = UprightRelease(
            after = { delay, action ->
                val task = Runnable { action() }
                handler.postDelayed(task, delay)
                val cancel: () -> Unit = { handler.removeCallbacks(task) }
                cancel
            },
            release = { lockLandscape(false) },
        )
        val sensor = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) = release.turned(orientation)
        }
        // without a working sensor nobody can tell when the phone is picked up: it stays lying down until the screen is left (some phones have
        // none, and would jump to portrait at once)
        if (!sensor.canDetectOrientation()) return
        upright = release
        uprightSensor = sensor
        sensor.enable()
    }

    private fun stopWaitingForUpright() {
        uprightSensor?.disable()
        upright?.stop()
        uprightSensor = null
        upright = null
    }

    override fun lockLandscape(locked: Boolean) {
        stopWaitingForUpright()
        requestedOrientation = if (locked) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onWorkoutBrief(title: String, text: String) {
        lastTitle = title
        lastText = text
        if (workoutActive && realDevice) WorkoutService.update(this, title, text)
    }

    /** Android puts the phone's own locale back at a configuration change (a rotation too): the app's language goes on top again before it draws. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        AppLanguage.reapply()
        super.onConfigurationChanged(newConfig)
    }

    override fun onStop() {
        uprightSensor?.disable()
        upright?.stop()
        if (!isChangingConfigurations) {
            foregroundListener?.invoke(false)
            // the app leaves the screen (not for a rotation, where the same instance of the tracker sees it come straight back): the time away starts here
            usage?.background()
        }
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        // an opening of the app when it comes to the front after a cold start or half an hour away (a rotation is a short gap); a process without a screen is not one
        usage?.foreground()
        uprightSensor?.enable()
        foregroundListener?.invoke(true)
    }

    override fun onDestroy() {
        stopWaitingForUpright()
        if (isFinishing) {
            speaker.release()
            if (workoutActive) WorkoutService.stop(this)
        }
        super.onDestroy()
    }
}

private const val MAX_IMPORT_BYTES = 50 * 1024 * 1024
