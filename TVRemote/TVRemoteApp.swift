import SwiftUI

@main
struct TVRemoteApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var tv = TVController(settings: AppSettings())

    var body: some Scene {
        WindowGroup {
            RemoteView()
                .environment(tv)
                .environment(tv.settings)
                .preferredColorScheme(.dark)
                .tint(Theme.accent)
        }
        .onChange(of: scenePhase, initial: true) { _, phase in
            switch phase {
            case .active: tv.activate()
            case .background: tv.deactivate()
            default: break
            }
        }
    }
}
