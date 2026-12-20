import SwiftUI

/// 根视图：按「个性化设置 → 界面版本」在 V2 新界面与 V1 经典界面之间切换。
/// 两者共用同一份 AppStore 数据，随时可以切回去。
struct RootView: View {
    @EnvironmentObject var store: AppStore

    @AppStorage("ptu.ui.revision") private var revision = V2UiRevision.v2.rawValue
    @AppStorage("v2.appearance") private var appearance = "auto"

    private var colorScheme: ColorScheme? {
        switch appearance {
        case "light": return .light
        case "dark": return .dark
        default: return nil
        }
    }

    var body: some View {
        Group {
            if (V2UiRevision(rawValue: revision) ?? .v2) == .v2 {
                V2Shell()
            } else {
                LegacyRootView()
            }
        }
        .preferredColorScheme(colorScheme)
    }
}

/// V1 经典界面（保留可回退）。
struct LegacyRootView: View {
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
