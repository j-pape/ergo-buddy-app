import SwiftUI
import UIKit
import Shared

// Orientation: free everywhere (portrait and landscape), landscape only while the workout screen is shown (like Android).
// Kotlin asks through `OrientationBridge` (see IosOrientation.kt in :shared).

/// What the SwiftUI side shows that Kotlin controls.
final class ScreenModel: ObservableObject {
    static let shared = ScreenModel()
    @Published var statusBarHidden = false
}

enum OrientationState {
    static var mask: UIInterfaceOrientationMask = .allButUpsideDown
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        OrientationState.mask
    }
}

/// Tells the root view controller of every window of the scene that the supported orientations changed.
private func refreshSupportedOrientations(_ scene: UIWindowScene) {
    for w in scene.windows { w.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations() }
}

final class SwiftOrientationBackend: NSObject, IosOrientationBackend {
    func setStatusBarHidden(hidden: Bool) {
        DispatchQueue.main.async { ScreenModel.shared.statusBarHidden = hidden }
    }

    func apply(landscapeOnly: Bool) {
        DispatchQueue.main.async {
            guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
            OrientationState.mask = landscapeOnly ? .landscape : .allButUpsideDown
            refreshSupportedOrientations(scene)
            if landscapeOnly {
                // turn to a landscape side now when the phone is held upright; stay where it is when it already lies sideways
                if !scene.interfaceOrientation.isLandscape {
                    scene.requestGeometryUpdate(.iOS(interfaceOrientations: .landscape)) { _ in }
                }
            } else {
                scene.requestGeometryUpdate(.iOS(interfaceOrientations: .allButUpsideDown)) { _ in }
            }
        }
    }
}
