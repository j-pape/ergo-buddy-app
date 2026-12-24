import SwiftUI
import Shared

@main
struct ErgoBuddyApp: App {
    // portrait and landscape everywhere; the workout screen asks for landscape (see Orientation/OrientationBackend.swift)
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @ObservedObject private var screen = ScreenModel.shared
    private let version: String = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""

    init() {
        // the bridges: Swift implementations of what Kotlin cannot do itself, handed over before the first screen exists
        BleBridge.shared.backend = SwiftBleBackend()
        OrientationBridge.shared.backend = SwiftOrientationBackend()
        SecureStoreBridge.shared.backend = KeychainBackend()
    }

    var body: some Scene {
        WindowGroup {
            ComposeView(version: version)
                .ignoresSafeArea()
                // hidden during a workout, asked for by the shared code (Orientation/OrientationBackend.swift)
                .statusBarHidden(screen.statusBarHidden)
                // universal link https://ergo-buddy.nl/groep#code of a group workout (entitlement: applinks:ergo-buddy.nl); the shared code decides what to show
                .onOpenURL { url in IosGroupsKt.openGroupLink(link: url.absoluteString) }
        }
    }
}

/// Hangs the Compose UIViewController from :shared in the SwiftUI hierarchy.
struct ComposeView: UIViewControllerRepresentable {
    let version: String

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(version: version)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
