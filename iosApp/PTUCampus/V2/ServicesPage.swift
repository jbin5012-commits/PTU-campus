import SwiftUI

// MARK: - 服务

struct ServicesPage: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var router: V2Router

    @StateObject private var wanxiao = WanxiaoService()
    @ObservedObject private var cardStore = V2IdentityCardStore.shared

    @State private var path: [ServiceDestination] = []
    @State private var showSearch = false
    @State private var showPinnedEditor = false
    @State private var unavailable: String?

    private let gridColumns = Array(repeating: GridItem(.flexible(), spacing: 10), count: 4)

    private var wanxiaoAccount: String {
        wanxiao.session.account.isEmpty ? wanxiao.savedAccount : wanxiao.session.account
    }

    var body: some View {
        NavigationStack(path: $path) {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    header
                    V2IdentityCard(
                        cardStore: cardStore,
                        account: wanxiaoAccount,
                        signedIn: wanxiao.isLoggedIn
                    )
                    servicesSection
                    lookupSection
                    unavailableSection
                }
                .padding(.horizontal, V2Metric.hMargin)
                .padding(.top, 4)
                .padding(.bottom, V2Metric.tabBarClearance)
            }
            .scrollIndicators(.hidden)
            .background(V2Color.page.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: ServiceDestination.self) { destination in
                serviceDestination(destination)
            }
            .onChange(of: router.pendingService) { pending in
                guard let pending else { return }
                router.pendingService = nil
                if !path.contains(pending) { path.append(pending) }
            }
            .sheet(isPresented: $showSearch) {
                V2ServiceSearchSheet { destination in
                    showSearch = false
                    if !path.contains(destination) { path.append(destination) }
                }
            }
            .sheet(isPresented: $showPinnedEditor) {
                V2PinnedServicesSheet()
            }
            .alert("暂未接入", isPresented: Binding(
                get: { unavailable != nil },
                set: { if !$0 { unavailable = nil } }
            )) {
                Button("知道了", role: .cancel) { unavailable = nil }
            } message: {
                Text(unavailable ?? "")
            }
        }
    }

    private var header: some View {
        HStack(alignment: .center, spacing: 8) {
            Text("服务")
                .font(V2Font.largeTitle)
                .foregroundStyle(V2Color.text)
            Spacer(minLength: 4)
            V2HeaderButton(systemName: "magnifyingglass") {
                showSearch = true
            }
            .accessibilityLabel("搜索服务")
            Menu {
                Button {
                    showPinnedEditor = true
                } label: {
                    Label("编辑首页常用服务", systemImage: "square.grid.2x2")
                }
                Button {
                    showSearch = true
                } label: {
                    Label("搜索服务", systemImage: "magnifyingglass")
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(V2Color.text)
                    .frame(width: V2Metric.touchTarget, height: V2Metric.touchTarget)
                    .background(V2Color.card)
                    .clipShape(Circle())
            }
            .accessibilityLabel("更多")
        }
        .padding(.top, 6)
    }

    private var servicesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "全部服务", trailing: "编辑") {
                showPinnedEditor = true
            }
            LazyVGrid(columns: gridColumns, spacing: 10) {
                ForEach(V2ServiceCatalog.ordered) { destination in
                    Button {
                        if !path.contains(destination) { path.append(destination) }
                    } label: {
                        VStack(spacing: 7) {
                            V2IconBadge(systemName: destination.icon, tint: destination.color, size: 40)
                            Text(destination.title)
                                .font(.system(size: 11.5, weight: .medium))
                                .foregroundStyle(V2Color.text)
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                        }
                        .frame(maxWidth: .infinity)
                        .frame(height: 86)
                        .background(V2Color.card)
                        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private var lookupSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "快捷查询")
            VStack(spacing: 0) {
                V2Row(action: {
                    if !path.contains(.cpdaily) { path.append(.cpdaily) }
                }) {
                    HStack(spacing: 12) {
                        V2IconBadge(systemName: "checkmark.shield.fill", tint: V2Color.ok, size: 32)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("查寝记录")
                                .font(V2Font.rowTitle)
                                .foregroundStyle(V2Color.text)
                            Text("今日校园 · 签到与查寝任务")
                                .font(V2Font.rowSub)
                                .foregroundStyle(V2Color.secondary)
                        }
                    }
                }
                V2Hairline(inset: 44)
                V2Row(action: {
                    if !path.contains(.wanxiao) { path.append(.wanxiao) }
                }) {
                    HStack(spacing: 12) {
                        V2IconBadge(systemName: "bolt.fill", tint: V2Color.amber, size: 32)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("宿舍水电")
                                .font(V2Font.rowTitle)
                                .foregroundStyle(V2Color.text)
                            Text("完美校园 · 电表与水费")
                                .font(V2Font.rowSub)
                                .foregroundStyle(V2Color.secondary)
                        }
                    }
                }
                V2Hairline(inset: 44)
                V2Row(action: {
                    unavailable = "洗衣设备接口尚未接入：iOS 版本目前没有洗衣房的设备列表与下单接口，因此这一项只保留入口说明。"
                }, showChevron: false) {
                    HStack(spacing: 12) {
                        V2IconBadge(systemName: "washer", tint: V2Color.tertiary, size: 32)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("洗衣设备")
                                .font(V2Font.rowTitle)
                                .foregroundStyle(V2Color.secondary)
                            Text("未接入 · 点击查看说明")
                                .font(V2Font.rowSub)
                                .foregroundStyle(V2Color.tertiary)
                        }
                    }
                }
            }
            .padding(.vertical, 4)
            .background(V2Color.card)
            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
        }
    }

    private var unavailableSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "暂未接入")
            VStack(spacing: 0) {
                V2Row(action: {
                    unavailable = "胖乖生活尚未接入：原项目没有它的登录与数据接口，这里不伪造数据。需要的话请先在 Android 版本登录，或到胖乖生活 App 查看。"
                }, showChevron: false) {
                    HStack(spacing: 12) {
                        V2IconBadge(systemName: "cup.and.saucer.fill", tint: V2Color.tertiary, size: 32)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("胖乖生活")
                                .font(V2Font.rowTitle)
                                .foregroundStyle(V2Color.secondary)
                            Text("无接口 · 只保留入口说明")
                                .font(V2Font.rowSub)
                                .foregroundStyle(V2Color.tertiary)
                        }
                    }
                }
            }
            .padding(.vertical, 4)
            .background(V2Color.card)
            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
        }
    }

    @ViewBuilder
    private func serviceDestination(_ destination: ServiceDestination) -> some View {
        let links = V2ServiceLinks(store: store)
        destination.destinationView(
            timetableSink: links.timetableSink,
            studySink: links.studySink,
            clearStudySink: links.clearStudySink
        )
        .navigationTitle(destination.title)
        .navigationBarTitleDisplayMode(.inline)
    }
}

// MARK: - 搜索服务

struct V2ServiceSearchSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    let onPick: (ServiceDestination) -> Void

    private var hits: [ServiceDestination] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return V2ServiceCatalog.ordered }
        return V2ServiceCatalog.ordered.filter {
            $0.title.localizedCaseInsensitiveContains(trimmed) || $0.subtitle.localizedCaseInsensitiveContains(trimmed)
        }
    }

    var body: some View {
        NavigationStack {
            List {
                ForEach(hits) { destination in
                    Button {
                        onPick(destination)
                        dismiss()
                    } label: {
                        HStack(spacing: 12) {
                            V2IconBadge(systemName: destination.icon, tint: destination.color, size: 30)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(destination.title)
                                    .font(V2Font.rowTitle)
                                    .foregroundStyle(V2Color.text)
                                Text(destination.subtitle)
                                    .font(V2Font.rowSub)
                                    .foregroundStyle(V2Color.secondary)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
            .searchable(text: $query, prompt: "服务名称")
            .navigationTitle("服务")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
            }
        }
    }
}

// MARK: - 编辑首页常用服务

struct V2PinnedServicesSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var pinned: [ServiceDestination] = V2ServiceCatalog.pinned()

    private let limit = 4

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(V2ServiceCatalog.ordered) { destination in
                        Button {
                            toggle(destination)
                        } label: {
                            HStack(spacing: 12) {
                                V2IconBadge(systemName: destination.icon, tint: destination.color, size: 30)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(destination.title)
                                        .foregroundStyle(V2Color.text)
                                    Text(destination.subtitle)
                                        .font(V2Font.caption)
                                        .foregroundStyle(V2Color.secondary)
                                }
                                Spacer()
                                Image(systemName: pinned.contains(destination) ? "checkmark.circle.fill" : "circle")
                                    .font(.system(size: 18))
                                    .foregroundStyle(pinned.contains(destination) ? V2Color.accent : V2Color.tertiary)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                } header: {
                    Text("首页展示前 \(limit) 项")
                } footer: {
                    Text("按选择顺序显示在首页「常用服务」一行，和服务页共用同一份配置。")
                }
            }
            .navigationTitle("常用服务")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        V2ServiceCatalog.savePinned(Array(pinned.prefix(limit)))
                        dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func toggle(_ destination: ServiceDestination) {
        if let index = pinned.firstIndex(of: destination) {
            pinned.remove(at: index)
        } else {
            if pinned.count >= limit { pinned.removeFirst() }
            pinned.append(destination)
        }
    }
}
