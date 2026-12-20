import SwiftUI

// MARK: - 设计基线
//
// V2 视觉按 430 × 932 pt 设计，左右内容边距 20 pt，卡片圆角 22–24 pt。
// 颜色全部走动态色（浅色 / 深色两套），界面里不要出现裸 Color(red:…)。

enum V2UiRevision: String, CaseIterable, Identifiable {
    case v1
    case v2

    var id: String { rawValue }

    var title: String {
        switch self {
        case .v1: return "经典（V1）"
        case .v2: return "新版（V2）"
        }
    }
}

enum V2Color {
    /// 页面底色：浅色 #F2F2F7，深色 #000000。
    static let page = dynamic(light: 0xF2F2F7, dark: 0x000000)
    /// 卡片底色：浅色白，深色 #1C1C1E。
    static let card = dynamic(light: 0xFFFFFF, dark: 0x1C1C1E)
    /// 卡片内的次级底板（输入框、未选中的分段控件）。
    static let fill = dynamic(light: 0xEFEFF3, dark: 0x2C2C2E)
    /// 正文。
    static let text = dynamic(light: 0x080809, dark: 0xF5F5F7)
    /// 次级文字。
    static let secondary = dynamic(light: 0x64646B, dark: 0xA2A2A9)
    /// 三级文字（时间、说明）。
    static let tertiary = dynamic(light: 0x8E8E95, dark: 0x8A8A90)
    /// 操作蓝。
    static let accent = dynamic(light: 0x006DF2, dark: 0x3398FF)
    /// 分隔线。
    static let hairline = dynamic(light: 0xE4E4E9, dark: 0x333336)
    /// 暖色（逾期、未交）。
    static let warn = dynamic(light: 0xD93025, dark: 0xFF6961)
    /// 成功 / 已登录。
    static let ok = dynamic(light: 0x1DA463, dark: 0x4CD48C)
    /// 提醒用橙色。
    static let amber = dynamic(light: 0xC77400, dark: 0xFFB340)
    /// 紫色（考试）。
    static let violet = dynamic(light: 0x6E4BD1, dark: 0xA78BFA)

    static func dynamic(light: Int, dark: Int) -> Color {
        Color(uiColor: UIColor { trait in
            let hex = trait.userInterfaceStyle == .dark ? dark : light
            return UIColor(
                red: CGFloat((hex >> 16) & 0xFF) / 255,
                green: CGFloat((hex >> 8) & 0xFF) / 255,
                blue: CGFloat(hex & 0xFF) / 255,
                alpha: 1
            )
        })
    }

    /// 课程色条：#.. 由索引决定，同课跨页同色。
    static let coursePalette: [Int] = [0x2F6FED, 0x14957F, 0xD0721A, 0x7A5BD6, 0xC8446A,
                                       0x2B7BA8, 0x5C8A20, 0xB05730, 0x3B4FA0, 0x8A6440]

    static func course(_ index: Int) -> Color {
        let n = coursePalette.count
        let hex = coursePalette[((index % n) + n) % n]
        return Color(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255
        )
    }

    /// 课程块用的浅底色（浅色模式）或深底色（深色模式）。
    static func courseFill(_ index: Int) -> Color {
        course(index).opacity(0.14)
    }
}

enum V2Font {
    /// 页面大标题 34 pt 加粗。
    static let largeTitle = Font.system(size: 34, weight: .bold)
    /// 分组标题 21 pt 半粗。
    static let section = Font.system(size: 21, weight: .semibold)
    /// 列表主标题 16–17 pt。
    static let rowTitle = Font.system(size: 16.5, weight: .medium)
    /// 列表副标题 13–15 pt。
    static let rowSub = Font.system(size: 13.5, weight: .regular)
    /// 辅助说明。
    static let caption = Font.system(size: 13, weight: .regular)
    /// 时间、日期统一等宽数字。
    static let mono = Font.system(size: 13.5, weight: .regular).monospacedDigit()
    static let monoBold = Font.system(size: 15, weight: .semibold).monospacedDigit()
    /// 底栏标签 11–12 pt。
    static let tabLabel = Font.system(size: 11, weight: .medium)
}

enum V2Metric {
    /// 内容左右边距。
    static let hMargin: CGFloat = 20
    /// 卡片圆角。
    static let cardRadius: CGFloat = 22
    static let cardRadiusLarge: CGFloat = 24
    /// 底栏高度与浮起距离。
    static let tabBarHeight: CGFloat = 70
    static let tabBarBottomGap: CGFloat = 8
    /// 列表底部为浮起底栏预留的空间。
    static let tabBarClearance: CGFloat = 96
    /// 最小触控区域。
    static let touchTarget: CGFloat = 44
}

// MARK: - 卡片

/// 实色卡片：V2 的正文内容一律实色，不做毛玻璃。
struct V2CardModifier: ViewModifier {
    var padding: CGFloat = 16
    var radius: CGFloat = V2Metric.cardRadius

    func body(content: Content) -> some View {
        content
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(V2Color.card)
            .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
    }
}

extension View {
    func v2Card(padding: CGFloat = 16, radius: CGFloat = V2Metric.cardRadius) -> some View {
        modifier(V2CardModifier(padding: padding, radius: radius))
    }
}

/// 液态玻璃：只用于底部导航、顶部操作和身份卡的两个按钮。
struct V2GlassModifier: ViewModifier {
    var radius: CGFloat = V2Metric.cardRadiusLarge
    var strong: Bool = false

    func body(content: Content) -> some View {
        content
            .background {
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .fill(.ultraThinMaterial)
                    .overlay {
                        RoundedRectangle(cornerRadius: radius, style: .continuous)
                            .fill(Color.white.opacity(strong ? 0.16 : 0.08))
                    }
            }
            .overlay {
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .strokeBorder(
                        LinearGradient(
                            colors: [Color.white.opacity(0.55), Color.white.opacity(0.12)],
                            startPoint: .top,
                            endPoint: .bottom
                        ),
                        lineWidth: 0.75
                    )
            }
            .shadow(color: Color.black.opacity(0.10), radius: 14, x: 0, y: 6)
    }
}

extension View {
    func v2Glass(radius: CGFloat = V2Metric.cardRadiusLarge, strong: Bool = false) -> some View {
        modifier(V2GlassModifier(radius: radius, strong: strong))
    }
}

// MARK: - 通用行与标题

/// 行为容器：内容 + 右侧箭头，最小 44 pt 触控高度。
struct V2Row<Content: View>: View {
    var action: (() -> Void)? = nil
    var showChevron: Bool = true
    var contentPadding: CGFloat = 16
    @ViewBuilder var content: () -> Content

    var body: some View {
        Group {
            if let action = action {
                Button(action: action) { row }
                    .buttonStyle(.plain)
            } else {
                row
            }
        }
    }

    private var row: some View {
        HStack(spacing: 12) {
            content()
                .frame(maxWidth: .infinity, alignment: .leading)
            if showChevron {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(V2Color.tertiary)
            }
        }
        .padding(.horizontal, contentPadding)
        .frame(minHeight: V2Metric.touchTarget)
        .contentShape(Rectangle())
    }
}

struct V2Hairline: View {
    var inset: CGFloat = 0

    var body: some View {
        Rectangle()
            .fill(V2Color.hairline)
            .frame(height: 0.5)
            .padding(.leading, inset)
    }
}

/// 分组标题：21 pt 半粗，右侧可选操作。
struct V2SectionHeader: View {
    let title: String
    var trailing: String? = nil
    var onTrailing: (() -> Void)? = nil

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title)
                .font(V2Font.section)
                .foregroundStyle(V2Color.text)
            Spacer(minLength: 8)
            if let trailing = trailing {
                Button {
                    onTrailing?()
                } label: {
                    HStack(spacing: 2) {
                        Text(trailing)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .semibold))
                    }
                    .font(V2Font.caption)
                    .foregroundStyle(V2Color.tertiary)
                }
                .buttonStyle(.plain)
                .disabled(onTrailing == nil)
            }
        }
    }
}

/// 图标胶囊：服务入口、状态点等复用。
struct V2IconBadge: View {
    let systemName: String
    var tint: Color = V2Color.accent
    var size: CGFloat = 34

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: size * 0.32, style: .continuous)
                .fill(tint.opacity(0.14))
            Image(systemName: systemName)
                .font(.system(size: size * 0.46, weight: .semibold))
                .foregroundStyle(tint)
        }
        .frame(width: size, height: size)
    }
}

/// 圆形小标签（例如「明天」「逾期」）。
struct V2Tag: View {
    let text: String
    var tint: Color = V2Color.accent

    var body: some View {
        Text(text)
            .font(.system(size: 11.5, weight: .semibold))
            .foregroundStyle(tint)
            .padding(.horizontal, 7)
            .padding(.vertical, 2)
            .background(tint.opacity(0.13))
            .clipShape(Capsule())
    }
}

/// 空状态 / 错误重试：不伪造成功，只说明现状。
struct V2EmptyState: View {
    let icon: String
    let title: String
    let message: String
    var retry: (() -> Void)? = nil

    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: icon)
                .font(.system(size: 26, weight: .regular))
                .foregroundStyle(V2Color.tertiary)
            Text(title)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(V2Color.text)
            Text(message)
                .font(V2Font.caption)
                .foregroundStyle(V2Color.secondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            if let retry = retry {
                Button("重试", action: retry)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(V2Color.accent)
                    .frame(minHeight: V2Metric.touchTarget)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 22)
        .padding(.horizontal, 16)
    }
}
