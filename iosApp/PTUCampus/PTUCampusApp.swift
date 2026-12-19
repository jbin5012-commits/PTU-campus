import SwiftUI

@main
struct PTUCampusApp: App {
    @StateObject private var store = AppStore()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(store)
                .tint(Color.ptuBlue)
        }
    }
}
