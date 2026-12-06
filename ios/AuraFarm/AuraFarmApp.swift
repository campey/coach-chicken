import SwiftUI
import AuraFarmUI

// The iOS app is a thin host: the whole UI and logic are the shared Kotlin code (android/ui, android/core),
// built into the AuraFarmUI framework. See docs/ARCHITECTURE.md and issue #7.

@main
struct AuraFarmApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    /// The shared UI locks the screen sideways for a session and upright for the card; this is where iOS asks.
    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        UIInterfaceOrientationMask(rawValue: UInt(OrientationLock.shared.maskBits))
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(camera: PoseCamera(), characters: CharacterStage())
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
