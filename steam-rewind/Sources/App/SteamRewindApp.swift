import SwiftUI

@main
struct SteamRewindApp: App {
    var body: some Scene {
        WindowGroup("SteamRewind") {
            ContentView()
                .frame(minWidth: 640, minHeight: 560)
        }
        .defaultSize(width: 780, height: 840)
        .windowResizability(.contentMinSize)
    }
}
