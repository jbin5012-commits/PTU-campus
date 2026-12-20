import SwiftUI

// MARK: - 五个入口

enum V2Tab: Int, CaseIterable, Identifiable {
    case today
    case schedule
    case todo
    case services
    case profile

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .today: return "今天"
        case .schedule: return "日程"
        case .todo: return "待办"
        case .services: return "服务"
        case .profile: return "我的"
        }
    }

    var icon: String {
        switch self {
        case .today: return "sun.max"
        case .schedule: return "calendar"
        case .todo: return "checklist"
        case .services: return "square.grid.2x2"
        case .profile: return "person"
        }
    }

    var selectedIcon: String {
        switch self {
        case .today: return "sun.max.fill"
        case .schedule: return "calendar"
        case .todo: return "checklist"
        case .services: return "square.grid.2x2.fill"
        case .profile: return "person.fill"
        }
    }
}

// MARK: - 浮起底栏

/// 底部导航：距左右 20 pt、高 70 pt、浮在安全区上方，选中项蓝胶囊平滑移动（220 ms）。
struct V2TabBar: View {
    @Binding var selection: V2Tab
    @Namespace private var capsule

    var body: some View {
        HStack(spacing: 0) {
            ForEach(V2Tab.allCases) { tab in
                item(tab)
            }
        }
        .padding(.horizontal, 6)
        .frame(height: V2Metric.tabBarHeight)
        .v2Glass(radius: V2Metric.tabBarHeight / 2, strong: true)
        .padding(.horizontal, V2Metric.hMargin)
        .padding(.bottom, V2Metric.tabBarBottomGap)
    }

    private func item(_ tab: V2Tab) -> some View {
        let isSelected = tab == selection
        return Button {
            guard selection != tab else { return }
            withAnimation(.easeInOut(duration: 0.22)) {
                selection = tab
            }
        } label: {
            VStack(spacing: 3) {
                Image(systemName: isSelected ? tab.selectedIcon : tab.icon)
                    .font(.system(size: 20, weight: isSelected ? .semibold : .regular))
                Text(tab.title)
                    .font(V2Font.tabLabel)
            }
            .foregroundStyle(isSelected ? V2Color.accent : V2Color.secondary)
            .frame(maxWidth: .infinity, minHeight: V2Metric.touchTarget)
            .padding(.vertical, 8)
            .background {
                if isSelected {
                    Capsule(style: .continuous)
                        .fill(V2Color.accent.opacity(0.14))
                        .matchedGeometryEffect(id: "v2.tab.capsule", in: capsule)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(tab.title)
        .accessibilityAddTraits(isSelected ? [.isSelected, .isButton] : .isButton)
    }
}

// MARK: - 页面骨架

/// 统一页面容器：大标题、右上角操作、滚动内容，底部为浮起底栏留空。
struct V2PageScaffold<Content: View>: View {
    let title: String
    var trailing: AnyView? = nil
    @ViewBuilder var content: () -> Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                header
                    .padding(.horizontal, V2Metric.hMargin)
                    .padding(.top, 4)
                content()
            }
            .padding(.bottom, V2Metric.tabBarClearance)
        }
        .scrollIndicators(.hidden)
        .background(V2Color.page.ignoresSafeArea())
    }

    private var header: some View {
        HStack(alignment: .center, spacing: 12) {
            Text(title)
                .font(V2Font.largeTitle)
                .foregroundStyle(V2Color.text)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            Spacer(minLength: 8)
            if let trailing = trailing {
                trailing
            }
        }
    }
}

/// 顶部玻璃圆形按钮（通知、头像、扫码等）。
struct V2HeaderButton: View {
    let systemName: String
    var badge: Bool = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ZStack(alignment: .topTrailing) {
                Circle()
                    .fill(V2Color.card)
                    .frame(width: V2Metric.touchTarget, height: V2Metric.touchTarget)
                    .overlay {
                        Circle().strokeBorder(V2Color.hairline, lineWidth: 0.5)
                    }
                Image(systemName: systemName)
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(V2Color.text)
                    .frame(width: V2Metric.touchTarget, height: V2Metric.touchTarget)
                if badge {
                    Circle()
                        .fill(V2Color.warn)
                        .frame(width: 8, height: 8)
                        .offset(x: -6, y: 6)
                }
            }
            .frame(width: V2Metric.touchTarget, height: V2Metric.touchTarget)
        }
        .buttonStyle(.plain)
    }
}

/// 搜索框：点击进入搜索，不在页面内抢焦点。
struct V2SearchField: View {
    var placeholder: String
    var text: Binding<String>? = nil
    var action: (() -> Void)? = nil
    var trailingIcon: String? = nil
    var onTrailing: (() -> Void)? = nil

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 15, weight: .medium))
                .foregroundStyle(V2Color.secondary)
            if let text = text {
                TextField(placeholder, text: text)
                    .font(.system(size: 15))
                    .foregroundStyle(V2Color.text)
                    .submitLabel(.search)
            } else {
                Text(placeholder)
                    .font(.system(size: 15))
                    .foregroundStyle(V2Color.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            Spacer(minLength: 0)
            if let trailingIcon = trailingIcon {
                Button {
                    onTrailing?()
                } label: {
                    Image(systemName: trailingIcon)
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(V2Color.secondary)
                        .frame(width: 32, height: 32)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 12)
        .frame(height: V2Metric.touchTarget)
        .background(V2Color.fill)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .contentShape(Rectangle())
        .onTapGesture {
            action?()
        }
        .accessibilityAddTraits(.isSearchField)
        .accessibilityLabel(placeholder)
    }
}

/// 顶部小按钮（例如「校历」「+」）：玻璃风格，用于标题行。
struct V2GlassChip: View {
    let title: String
    var systemImage: String? = nil
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) {
                if let systemImage = systemImage {
                    Image(systemName: systemImage)
                        .font(.system(size: 13, weight: .semibold))
                }
                Text(title)
                    .font(.system(size: 14, weight: .medium))
            }
            .foregroundStyle(V2Color.text)
            .padding(.horizontal, 14)
            .frame(height: 36)
            .background {
                Capsule(style: .continuous)
                    .fill(.ultraThinMaterial)
            }
            .overlay {
                Capsule(style: .continuous)
                    .strokeBorder(Color.white.opacity(0.35), lineWidth: 0.75)
            }
            .frame(minHeight: V2Metric.touchTarget)
        }
        .buttonStyle(.plain)
    }
}

/// 分段控件（工作日 / 整周、全部 / 考试 / 作业）：胶囊底色，选中项实心卡片。
struct V2Segmented<Value: Hashable>: View {
    let options: [(Value, String)]
    @Binding var selection: Value

    var body: some View {
        HStack(spacing: 2) {
            ForEach(Array(options.enumerated()), id: \.offset) { _, option in
                let isSelected = option.0 == selection
                Button {
                    withAnimation(.easeInOut(duration: 0.2)) {
                        selection = option.0
                    }
                } label: {
                    Text(option.1)
                        .font(.system(size: 14, weight: isSelected ? .semibold : .regular))
                        .foregroundStyle(isSelected ? V2Color.text : V2Color.secondary)
                        .frame(maxWidth: .infinity)
                        .frame(height: 32)
                        .background {
                            if isSelected {
                                Capsule(style: .continuous)
                                    .fill(V2Color.card)
                                    .shadow(color: Color.black.opacity(0.08), radius: 3, y: 1)
                            }
                        }
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isSelected ? [.isSelected, .isButton] : .isButton)
            }
        }
        .padding(2)
        .background(V2Color.fill)
        .clipShape(Capsule(style: .continuous))
    }
}
