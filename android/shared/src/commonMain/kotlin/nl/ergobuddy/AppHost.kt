package nl.ergobuddy

import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.device.NoDeviceManager
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.storage.AppData

/** What the shared UI needs from the platform (Android activity or iOS host). */
interface AppHost {
    val speaker: Speaker

    /** Everything the app stores (database and files). */
    val data: AppData

    /** Shown on the About screen, e.g. `0.1.0`. */
    val appVersion: String get() = ""

    /** The generated list of third-party libraries that the licences screen shows (a resource path): the one of the platform that this app is built for. */
    val librariesFile: String get() = nl.ergobuddy.ui.settings.Licences.LIBRARIES_FILE

    /** Android or iPhone: selects the texts that differ (see `LocalAppPlatform`). */
    val platform: nl.ergobuddy.ui.app.AppPlatform get() = nl.ergobuddy.ui.app.AppPlatform.ANDROID

    /** The debug panel of the workout screen (tap the title line): steers the demo rower and plays the celebrations. Off in release builds. */
    val debugTools: Boolean get() = true

    /**
     * The app can be in English: on in debug builds, off in a release build until the English voice is recorded (`englishEnabled` in
     * app/build.gradle.kts, `ERGO_ENGLISH_ENABLED` in iosApp/project.yml). Off: always Dutch, no "Taal" under Settings, and no choice is stored.
     */
    val englishEnabled: Boolean get() = false

    /** The language of the phone itself (BCP 47), which the language choice "phone language" follows; null when it cannot be told. */
    val phoneLanguageTag: String? get() = nl.ergobuddy.language.phoneLanguageTag()

    /** Current time in epoch milliseconds. */
    fun nowMs(): Long

    /** UTC offset in minutes of the device's time zone at [epochMs] (for dates in the UI); 0 = UTC. */
    fun utcOffsetMinutes(epochMs: Long): Int = 0

    /** Lets the user save [content] as a file (Android: system file picker), e.g. the data export. Nothing is sent anywhere by the app itself. */
    fun exportFile(fileName: String, mimeType: String, content: String)

    /**
     * Opens [url] in the external browser (Android: an `ACTION_VIEW` intent; no WebView and no network access by the app itself). Returns false when
     * nothing on the phone can open it.
     */
    fun openUrl(url: String): Boolean = false

    /** The optional account at ergo-buddy.nl; null where the platform has none (tests, screenshots). */
    val account: nl.ergobuddy.account.AccountController? get() = null

    /** The anonymous usage counts and the consent for them; null where the platform cannot send them (no internet in the build, tests, screenshots). */
    val usage: nl.ergobuddy.usage.UsageTracker? get() = null

    /** Group workouts; null when they are not built in (they are by default) or the platform has none. */
    val groups: nl.ergobuddy.group.GroupController? get() = null

    /** The games (Race and the others) are built in: on in every build, see `raceEnabled` in app/build.gradle.kts. */
    val raceEnabled: Boolean get() = false

    /** Keeps the screen on while people wait in a group lobby; the workout screen has its own ([onWorkoutActive]). */
    fun keepScreenOn(on: Boolean) {}

    /** Offers [text] to other apps (Android: the share sheet). Returns false when nothing on the phone can take it. */
    fun shareText(text: String): Boolean = false

    /** Lets the user choose a file to import; [onPicked] is not called when they cancel. */
    fun pickImportFile(onPicked: (PickedFile) -> Unit) {}

    /** Bluetooth devices: scanning, connections and the remembered devices. */
    val devices: DeviceManager get() = NoDeviceManager()

    /** Asks the user for the missing Bluetooth permissions; [onDone] is called afterwards (whatever the answer, check [DeviceManager.missingPermissions]). */
    fun requestBlePermissions(onDone: () -> Unit) { onDone() }

    /** The workout uses a real Bluetooth device (true) or the demo (false): only a real device gets the foreground service. Called before [onWorkoutActive]. */
    fun onWorkoutDeviceUse(real: Boolean) {}

    /** Tells [listener] when the app goes out of sight (false) and comes back (true); null stops telling. */
    fun watchForeground(listener: ((Boolean) -> Unit)?) {}

    /** A workout screen is (not) visible: the host keeps the screen on, goes immersive and, for a real device, runs the foreground service. */
    fun onWorkoutActive(active: Boolean)

    /** Locks the screen to landscape (true) or back to the device orientation (false). Only the workout screen and the game screens (Race, Slingshot, Bingo, result included) lock. */
    fun lockLandscape(locked: Boolean)

    /**
     * After a workout (not after a game: a game keeps its result in landscape until it is left): stays in landscape until the phone is clearly held upright, and then follows the device again. A phone that lies flat says
     * nothing about which way it is held, so it stays as it was, and so does a phone that cannot tell at all. [lockLandscape] ends the waiting.
     */
    fun releaseLandscapeWhenUpright() = lockLandscape(false)

    /** False when the user switched the system animations off (Android: animator duration scale 0): the app then shows still pictures instead of motion. */
    val animationsEnabled: Boolean get() = true

    /** Deletes the raw Bluetooth logs older than 30 days (never one in use). Called at app start and when a workout starts. */
    fun deleteExpiredRawLogs() {}

    /** Deletes every raw Bluetooth log (part of "Alle gegevens wissen"). */
    fun deleteAllRawLogs() {}

    /** Debug builds only: the exploration of an unknown Bluetooth device (the RP3 of a club, for instance); null in a release build. */
    val deviceExplorer: nl.ergobuddy.explore.DeviceExplorer? get() = null

    /** True only in a test build (debug): the devices page then has a button that shares the latest raw logs of the rowing machine. A release build has none. */
    val canShareRawLogs: Boolean get() = false

    /** Hands the latest raw logs of the rowing machine to the share sheet; false when there is nothing to share or no support. */
    fun shareRawLogs(): Boolean = false

    /** Saving and sharing the images of a workout; null where the platform has no support (the button is then not shown). */
    val imageSharing: ImageSharing? get() = null

    /** Text for the persistent notification while a workout runs: block and countdown. */
    fun onWorkoutBrief(title: String, text: String)
}

/** A file the user chose: its text, or null when it could not be read (or is far too large to be an export). */
data class PickedFile(val name: String, val text: String?)
