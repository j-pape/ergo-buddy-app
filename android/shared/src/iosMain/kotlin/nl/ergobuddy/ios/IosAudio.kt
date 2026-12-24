package nl.ergobuddy.ios

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDuckOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFAudio.setActive
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue

/**
 * The audio session while the coach speaks: category playback with "duck others" (music and podcasts go quieter, they do not stop) and the spoken-audio mode; after the
 * last sentence the session is deactivated with "notify others", so what was ducked returns to its volume. Several users (clips and the device voice) count together.
 * Main thread only.
 */
@OptIn(ExperimentalForeignApi::class)
internal object IosAudio {
    private var users = 0

    fun begin() {
        if (users++ > 0) return
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, mode = AVAudioSessionModeSpokenAudio, options = AVAudioSessionCategoryOptionDuckOthers, error = null)
        session.setActive(true, error = null)
    }

    fun end() {
        if (users == 0) return
        if (--users > 0) return
        AVAudioSession.sharedInstance().setActive(false, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null)
    }

    private val stopListeners = ArrayList<() -> Unit>()
    private var observing = false

    /**
     * [stop] is called when something else takes the audio from the app: a phone call or an alarm (interruption began), the headphones or a Bluetooth speaker that
     * went away (the sound would suddenly come out of the phone's speaker), or the audio engine that was reconfigured by the system. A coach sentence is gone by then
     * and is not resumed afterwards; the next sentence activates the session again.
     */
    fun onInterrupted(stop: () -> Unit) {
        stopListeners += stop
        if (observing) return
        observing = true
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(AVAudioSessionInterruptionNotification, null, NSOperationQueue.mainQueue) { n ->
            val type = (n?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedIntegerValue
            if (type == AVAudioSessionInterruptionTypeBegan) interrupted()
        }
        center.addObserverForName(AVAudioSessionRouteChangeNotification, null, NSOperationQueue.mainQueue) { n ->
            val reason = (n?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedIntegerValue
            if (reason == AVAudioSessionRouteChangeReasonOldDeviceUnavailable) interrupted()
        }
        center.addObserverForName(AVAudioEngineConfigurationChangeNotification, null, NSOperationQueue.mainQueue) { _ -> interrupted() }
    }

    private fun interrupted() {
        users = 0 // the system has deactivated the session (interruption) or the output is gone
        stopListeners.toList().forEach { it() }
    }

    /** Ends everything at once (a stop): nothing plays any more. */
    fun reset() {
        if (users == 0) return
        users = 0
        AVAudioSession.sharedInstance().setActive(false, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null)
    }
}
