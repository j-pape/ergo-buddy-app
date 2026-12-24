package nl.ergobuddy.ios

/** What the Swift side does with the screen of the phone (`iosApp/Sources/Orientation/OrientationBackend.swift`). */
interface IosOrientationBackend {
    /** True: only landscape is allowed (the workout screen), turning to a landscape side when held upright. False: every orientation except upside down. */
    fun apply(landscapeOnly: Boolean)

    /** Hides or shows the status bar (hidden during a workout, like the immersive screen on Android). */
    fun setStatusBarHidden(hidden: Boolean)
}

/** Where the Swift side puts its implementation (`OrientationBridge.shared.backend = SwiftOrientationBackend()`). */
object OrientationBridge {
    var backend: IosOrientationBackend? = null
}
