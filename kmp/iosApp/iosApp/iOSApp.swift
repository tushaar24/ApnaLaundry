import SwiftUI
import Shared

@main
struct iOSApp: App {
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
        .onChange(of: scenePhase) { phase in
            switch phase {
            case .active: MainViewControllerKt.onAppForeground()
            case .background: MainViewControllerKt.onAppBackground()
            default: break
            }
        }
    }
}
