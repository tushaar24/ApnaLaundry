import SwiftUI
import Shared

@main
struct iOSApp: App {
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ContentView()
                // Links into the app: mylaundry://… (Info.plist CFBundleURLTypes) — the same screens
                // as Android's push/DeepLinks. https://mylaundry.work/open/… also lands here once
                // Associated Domains + apple-app-site-association are set up (TODO, Apple side).
                .onOpenURL { url in _ = PushEntryKt.onOpenUrl(url: url.absoluteString) }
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
