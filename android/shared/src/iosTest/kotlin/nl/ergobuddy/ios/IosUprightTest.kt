package nl.ergobuddy.ios

import platform.UIKit.UIDeviceOrientation
import kotlin.test.Test
import kotlin.test.assertEquals

class IosUprightTest {
    @Test fun deviceOrientationsBecomeAnglesForTheUprightRule() {
        assertEquals(0, IosUprightWatcher.degreesOf(UIDeviceOrientation.UIDeviceOrientationPortrait))
        assertEquals(90, IosUprightWatcher.degreesOf(UIDeviceOrientation.UIDeviceOrientationLandscapeLeft))
        assertEquals(270, IosUprightWatcher.degreesOf(UIDeviceOrientation.UIDeviceOrientationLandscapeRight))
        assertEquals(180, IosUprightWatcher.degreesOf(UIDeviceOrientation.UIDeviceOrientationPortraitUpsideDown))
        assertEquals(-1, IosUprightWatcher.degreesOf(UIDeviceOrientation.UIDeviceOrientationFaceUp))
        assertEquals(-1, IosUprightWatcher.degreesOf(UIDeviceOrientation.UIDeviceOrientationUnknown))
    }
}
