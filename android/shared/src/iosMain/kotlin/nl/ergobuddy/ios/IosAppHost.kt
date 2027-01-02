package nl.ergobuddy.ios

import platform.Foundation.*
import nl.ergobuddy.AppHost
import nl.ergobuddy.ImageSharing
import nl.ergobuddy.PickedFile
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.device.RepositoryDeviceStore
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.storage.AppData
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import nl.ergobuddy.ui.settings.Licences
import platform.UIKit.UIApplication

/**
 * What the shared screens need from the iPhone: the counterpart of `MainActivity` on Android. Built once per process by [IosGraph]. Everything here runs on the main thread.
 * Unlike Android there is no notification for a running workout; background audio and Bluetooth are declared in Info.plist (docs/ios.md).
 */
internal class IosAppHost(
    override val appVersion: String,
    override val data: AppData,
    override val account: AccountController?,
    override val groups: GroupController?,
    override val usage: nl.ergobuddy.usage.UsageTracker?,
    override val raceEnabled: Boolean = false,
) : AppHost {
    override val debugTools: Boolean = false
    override val platform = nl.ergobuddy.ui.app.AppPlatform.IOS
    override val librariesFile: String = Licences.LIBRARIES_FILE_IOS

    override fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
    override fun utcOffsetMinutes(epochMs: Long): Int = NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0)).toInt() / 60

    override fun exportFile(fileName: String, mimeType: String, content: String) = IosHostActions.exportFile(fileName, content)
    override fun openUrl(url: String): Boolean = IosHostActions.openUrl(url)
    override fun shareText(text: String): Boolean = IosHostActions.shareText(text)
    override fun pickImportFile(onPicked: (PickedFile) -> Unit) = IosHostActions.pickImportFile(onPicked)

    /** The build switch: `ErgoEnglishEnabled` in Info.plist, filled from `ERGO_ENGLISH_ENABLED` (project.yml). */
    override val englishEnabled: Boolean = NSBundle.mainBundle.objectForInfoDictionaryKey("ErgoEnglishEnabled") == "YES"

    override val speaker: Speaker by lazy { nl.ergobuddy.speech.CoachSpeaker { language -> IosRecordedVoiceSpeaker(IosDeviceVoice(language = language)) } }
    override val devices: DeviceManager by lazy { IosDeviceManager(RepositoryDeviceStore(data.devices)) }

    override fun requestBlePermissions(onDone: () -> Unit) {
        // the first time iOS asks itself (starting the central manager shows the question); once denied only Settings can change it
        val denied = IosBle.authorization() in 1..2
        if (denied) IosHostActions.openAppSettings()
        IosBle.requestPermission(onDone)
    }

    override fun keepScreenOn(on: Boolean) { UIApplication.sharedApplication.idleTimerDisabled = on }

    // a workout screen is visible: the screen stays on and the status bar is hidden (immersive, like Android). While the screen is off or another app is in front the
    // workout goes on through the Bluetooth and audio background modes (docs/ios.md); there is no notification like the one of the Android service.
    override fun onWorkoutActive(active: Boolean) {
        usage?.workoutActive(active)
        keepScreenOn(active)
        OrientationBridge.backend?.setStatusBarHidden(active)
    }

    private val upright = IosUprightWatcher { lockLandscape(false) }

    override fun lockLandscape(locked: Boolean) {
        upright.stop()
        OrientationBridge.backend?.apply(locked)
    }

    /** After a workout the result stays in landscape until the phone is held upright. */
    override fun releaseLandscapeWhenUpright() = upright.start()

    override val animationsEnabled: Boolean get() = !UIAccessibilityIsReduceMotionEnabled()

    override val imageSharing: ImageSharing by lazy { IosImageSharing() }

    override fun onWorkoutBrief(title: String, text: String) = Unit
}
