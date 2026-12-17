import SwiftUI
import UIKit
import Shared

/// The Compose Multiplatform UI (shared/src/commonMain) as one full-screen view controller.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea(.all) // Compose handles the safe area itself (WindowInsets.safeDrawing)
    }
}
