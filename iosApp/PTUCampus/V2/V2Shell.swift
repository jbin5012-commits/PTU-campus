import SwiftUI

// MARK: - V2 外壳
//
// 五页各自持有 NavigationStack，状态各自保留；切换标签不重建页面、不丢滚动位置。

struct V2Shell: View {
    @EnvironmentObject var store: AppStore
    @StateObject private var router = V2Router()

    @AppStorage("v2.appearance") private var appearance = "auto"

    private var colorScheme: ColorScheme? {
        switch appearance {
        case "light": return .light
        case "dark": return .dark
        default: return nil
        }
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            V2Color.page.ignoresSafeArea()

            ForEach(V2Tab.allCases) { tab in
                page(tab)
                    .opacity(router.tab == tab ? 1 : 0)
                    .allowsHitTesting(router.tab == tab)
                    .accessibilityHidden(router.tab != tab)
                    .zIndex(router.tab == tab ? 1 : 0)
            }

            V2TabBar(selection: $router.tab)
                .background(alignment: .bottom) { bottomFade }
                .zIndex(10)
        }
        .environmentObject(router)
        .preferredColorScheme(colorScheme)
        .onAppear { router.colorSchemeOverride = appearance }
        .onChange(of: appearance) { router.colorSchemeOverride = $0 }
        .onChange(of: router.colorSchemeOverride) { value in
            if value != appearance { appearance = value }
        }
    }

    @ViewBuilder
    private func page(_ tab: V2Tab) -> some View {
        switch tab {
        case .today: TodayPage()
        case .schedule: SchedulePage()
        case .todo: TodoPage()
        case .services: ServicesPage()
        case .profile: ProfilePage()
        }
    }

    private var bottomFade: some View {
        LinearGradient(
            colors: [V2Color.page.opacity(0), V2Color.page.opacity(0.85), V2Color.page],
            startPoint: .top,
            endPoint: .bottom
        )
        .frame(height: 116)
        .ignoresSafeArea(edges: .bottom)
        .allowsHitTesting(false)
    }
}
