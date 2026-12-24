package nl.ergobuddy.ios

import nl.ergobuddy.UprightRelease
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceOrientation
import platform.UIKit.UIDeviceOrientationDidChangeNotification

/**
 * Waits, after a workout, until the phone is held upright and only then releases the landscape lock, so the result stays in landscape while the phone still lies in the
 * rower's hands (the same rule as `UprightRelease` on Android, which only needs the angle). The device orientation of iOS comes from the motion sensor and is independent
 * of what the screen is locked to. Main thread.
 */
internal class IosUprightWatcher(private val release: () -> Unit) {
    private var observer: Any? = null
    private var rule: UprightRelease? = null

    fun start() {
        stop()
        val r = UprightRelease(after = { delay, action -> postDelayed(delay, action) }, release = release)
        rule = r
        val device = UIDevice.currentDevice
        device.beginGeneratingDeviceOrientationNotifications()
        observer = NSNotificationCenter.defaultCenter.addObserverForName(UIDeviceOrientationDidChangeNotification, null, NSOperationQueue.mainQueue) { _ ->
            r.turned(degreesOf(device.orientation))
        }
        r.turned(degreesOf(device.orientation))
    }

    fun stop() {
        rule?.stop()
        rule = null
        observer?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        if (observer != null) UIDevice.currentDevice.endGeneratingDeviceOrientationNotifications()
        observer = null
    }

    companion object {
        /** The angle `UprightRelease` wants: 0 upright, 90 or 270 on its side, 180 upside down, -1 when the phone lies flat or the sensor does not know. */
        internal fun degreesOf(o: UIDeviceOrientation): Int = when (o) {
            UIDeviceOrientation.UIDeviceOrientationPortrait -> 0
            UIDeviceOrientation.UIDeviceOrientationLandscapeLeft -> 90
            UIDeviceOrientation.UIDeviceOrientationPortraitUpsideDown -> 180
            UIDeviceOrientation.UIDeviceOrientationLandscapeRight -> 270
            else -> -1
        }
    }
}
