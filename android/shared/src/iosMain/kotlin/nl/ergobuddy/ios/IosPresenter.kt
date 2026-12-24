package nl.ergobuddy.ios

import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene

/** The view controller that is on top right now, the place to present the share sheet and the file picker from; null when there is no window. */
internal fun topViewController(): UIViewController? {
    val scene = UIApplication.sharedApplication.connectedScenes.firstOrNull { it is UIWindowScene } as? UIWindowScene ?: return null
    val window = scene.windows.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow ?: scene.windows.firstOrNull() as? UIWindow ?: return null
    var top = window.rootViewController ?: return null
    while (true) top = top.presentedViewController ?: return top
}
