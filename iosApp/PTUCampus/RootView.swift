import SwiftUI

struct RootView: View {
    @EnvironmentObject var store: AppStore
    @State private var selectedTab = 0

    var body: some View {
        TabView(selection: $selectedTab) {
            NavigationStack {
                HomeView { tab in selectedTab = tab }
            }
            .tabItem { Label("首页", systemImage: "house.fill") }
            .tag(0)

            NavigationStack {
                TimetableView()
            }
            .tabItem { Label("课表", systemImage: "calendar") }
            .tag(1)

            NavigationStack {
                StudyView()
            }
            .tabItem { Label("学习", systemImage: "checkmark.circle.fill") }
            .tag(2)

            NavigationStack {
                ServicesHubView()
            }
            .tabItem { Label("服务", systemImage: "square.grid.2x2.fill") }
            .tag(3)

            NavigationStack {
                SettingsView()
            }
            .tabItem { Label("我的", systemImage: "person.crop.circle.fill") }
            .tag(4)
        }
    }
}
