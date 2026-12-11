import SwiftUI
import SCMobiGlasUI

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        #if DEBUG
        if let services = BusinessAcceptanceServicesKt.businessAcceptanceServices() {
            return MainViewControllerKt.MainViewController(services: services)
        }
        #endif
        return MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea(.keyboard)
            .background(Color(red: 6.0 / 255, green: 10.0 / 255, blue: 16.0 / 255).ignoresSafeArea())
            .preferredColorScheme(.dark)
    }
}
