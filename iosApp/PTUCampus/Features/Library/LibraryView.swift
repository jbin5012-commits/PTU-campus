//
//  LibraryView.swift
//  PTUCampus
//
//  图书馆入口界面：未登录显示登录页，登录后是"我的借阅 / 馆藏检索"两个 Tab。
//
//  对外只暴露两个东西（集成方只需要 `LibraryView()`）：
//   - `struct LibraryView: View`：无参构造，内部自持 `LibraryService`；
//   - `LibraryService.shared`：需要"未登录时给首页显示宣传卡片"的地方可以复用。
//
//  子视图都在 Features/Library 目录下，全部只用系统 SwiftUI，无第三方依赖。
//

import SwiftUI

struct LibraryView: View {

    @StateObject private var service: LibraryService

    /// 默认走单例，HomeView/Profile 里的入口可以直接 `LibraryView()`。
    /// 注意 `libraryService()` 用在 `@StateObject(wrappedValue:)` 里：
    /// 该闭包只执行一次，不会每次 body 刷新都新建 service。
    /// 需要另一个独立实例时用 `LibraryView(service: LibraryService())`。
    init() {
        _service = StateObject(wrappedValue: LibraryView.libraryService())
    }

    /// 预览或测试时可以注入自己的 service。
    /// 带参数的这个 init 不标注 `@MainActor`：SwiftUI.View 的 init 是同步的，
    /// 调用方（预览体 / 组合根视图的 body，本身就在主线程）传入一个 @MainActor 类型实例即可。
    init(service: LibraryService) {
        _service = StateObject(wrappedValue: service)
    }

    /// 单独抽成静态方法，方便把它冒泡成 `@MainActor` 调用点。
    @MainActor
    private static func libraryService() -> LibraryService {
        return LibraryService.shared
    }

    var body: some View {
        Group {
            if service.isSignedIn {
                LibraryMainView(service: service)
            } else {
                LibraryLoginView(service: service)
            }
        }
        .onAppear {
            service.onAppear()
        }
    }
}

/// 登录后的主界面：两个 Tab + 顶部读者信息。
/// 说明：Tab 切换用自绘按钮条而不是 `TabView`，因为 iOS 16 的
/// `TabView { … }.tabViewStyle(.page)` 必须带索引绑定，滚动式切换在
/// 内容长的列表页里体验也不好；自绘条可以同时显示"工作提示"状态。
struct LibraryMainView: View {

    @ObservedObject var service: LibraryService
    @State private var showHistory: Bool = false
    @State private var showDebtHistory: Bool = false

    var body: some View {
        NavigationView {
            VStack(spacing: 0) {
                tabBar
                Divider()
                content
            }
            .background(AppTheme.pageBackground.ignoresSafeArea())
            .navigationTitle(tabTitle)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    if service.isSignedIn {
                        Button {
                            service.toggleTab(service.tab == .loans ? .search : .loans)
                        } label: {
                            Text(service.tab == .loans ? "馆藏检索" : "我的借阅")
                                .font(.footnote.weight(.semibold))
                        }
                    }
                }
                ToolbarItem(placement: .navigationBarTrailing) {
                    Menu {
                        if let reader: LibraryReader = service.reader {
                            Text(reader.department.isEmpty ? "读者 " + reader.displayName : reader.department)
                        }
                        Button {
                            showHistory = true
                        } label: {
                            Label("借阅历史", systemImage: "clock.arrow.circlepath")
                        }
                        Button {
                            showDebtHistory = true
                        } label: {
                            Label("欠费记录", systemImage: "yensign.circle")
                        }
                        Link(destination: LibrarySiteUrl.web) {
                            Label("在网页版中打开", systemImage: "safari")
                        }
                        Divider()
                        Button(role: .destructive) {
                            service.signOut()
                        } label: {
                            Label("退出登录", systemImage: "rectangle.portrait.and.arrow.right")
                        }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                }
            }
            .sheet(isPresented: $showHistory) {
                LibraryHistoryView(service: service)
            }
            .sheet(isPresented: $showDebtHistory) {
                LibraryDebtHistoryView(service: service)
            }
            .alert("提示",
                   isPresented: Binding<Bool>(get: { !service.notice.isEmpty },
                                              set: { (value: Bool) in
                                                  if !value {
                                                      service.dismissNotice()
                                                  }
                                              })) {
                Button("知道了", role: .cancel) {
                    service.dismissNotice()
                }
            } message: {
                Text(service.notice)
            }
        }
        .navigationViewStyle(.stack)
    }

    private var tabTitle: String {
        return service.tab == .loans ? "图书馆" : "馆藏检索"
    }

    private var tabBar: some View {
        HStack(spacing: 0) {
            tabButton("我的借阅", icon: "books.vertical",
                      active: service.tab == .loans) {
                service.toggleTab(.loans)
            }
            tabButton("馆藏检索", icon: "magnifyingglass",
                      active: service.tab == .search) {
                service.toggleTab(.search)
            }
        }
        .padding(.horizontal, 12)
        .padding(.top, 6)
        .padding(.bottom, 8)
    }

    private func tabButton(_ title: String, icon: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.footnote.weight(.semibold))
                Text(title)
                    .font(.footnote.weight(.semibold))
            }
            .foregroundColor(active ? Color.white : Color.ptuBlue)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(active ? Color.ptuBlue : Color.ptuBlue.opacity(0.10))
            )
        }
        .buttonStyle(PlainButtonStyle())
        .frame(maxWidth: .infinity)
    }

    /// 只在"首次进入且还什么都没有"时占满屏；后续的刷新/分页交给各页自己的进度提示，
    /// 否则点"加载更多"会把整页替换成转圈。
    @ViewBuilder
    private var content: some View {
        if !service.hasLoadedHome && service.isWorking {
            LibraryLoadingView(hint: service.workingHint)
        } else if service.tab == .loans {
            LibraryLoansView(service: service,
                             showHistory: $showHistory,
                             showDebtHistory: $showDebtHistory)
        } else {
            LibrarySearchView(service: service)
        }
    }
}

// MARK: - 通用小视图

struct LibraryLoadingView: View {
    let hint: String

    var body: some View {
        VStack(spacing: 12) {
            ProgressView()
            Text(hint.isEmpty ? "正在加载…" : hint)
                .font(.footnote)
                .foregroundColor(.secondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

struct LibraryErrorBanner: View {
    let text: String
    var retry: (() -> Void)? = nil

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(Color.ptuOrange)
            VStack(alignment: .leading, spacing: 4) {
                Text(text)
                    .font(.footnote)
                    .foregroundColor(.primary)
                    .fixedSize(horizontal: false, vertical: true)
                if let action: () -> Void = retry {
                    Button("重试", action: action)
                        .font(.footnote.weight(.semibold))
                }
            }
            Spacer(minLength: 0)
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
            .fill(Color.ptuOrange.opacity(0.12)))
    }
}

/// 到期/欠费提醒条。
struct LibraryAlertRow: View {
    let alert: LibraryAlert

    var tint: Color {
        if alert.level >= 2 { return Color.ptuRed }
        if alert.level == 1 { return Color.ptuOrange }
        return Color.ptuGreen
    }

    var icon: String {
        if alert.level >= 2 { return "exclamationmark.octagon.fill" }
        if alert.level == 1 { return "clock.badge.exclamationmark" }
        return "checkmark.circle.fill"
    }

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: icon)
                .foregroundColor(tint)
                .font(.subheadline)
            VStack(alignment: .leading, spacing: 2) {
                Text(alert.title)
                    .font(.footnote.weight(.semibold))
                if !alert.detail.isEmpty {
                    Text(alert.detail)
                        .font(.caption)
                        .foregroundColor(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
            .fill(tint.opacity(0.10)))
    }
}

/// 每个卡片右上角的量词标签。
struct LibraryTag: View {
    let text: String
    let color: Color

    var body: some View {
        Text(text)
            .font(.caption2.weight(.semibold))
            .foregroundColor(color)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(Capsule().fill(color.opacity(0.12)))
    }
}

// MARK: - Preview 友好入口

struct LibraryView_Previews: PreviewProvider {
    static var previews: some View {
        LibraryView(service: LibraryView_Previews.previewService())
    }

    @MainActor
    private static func previewService() -> LibraryService {
        return LibraryService.shared
    }
}
