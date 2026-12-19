import SwiftUI

extension Color {
    static let ptuBlue = Color(red: 0.16, green: 0.43, blue: 0.91)
    static let ptuSky = Color(red: 0.25, green: 0.62, blue: 0.96)
    static let ptuGreen = Color(red: 0.12, green: 0.64, blue: 0.45)
    static let ptuOrange = Color(red: 0.95, green: 0.55, blue: 0.14)
    static let ptuRed = Color(red: 0.89, green: 0.27, blue: 0.27)
    static let ptuPurple = Color(red: 0.49, green: 0.35, blue: 0.86)
}

enum AppTheme {
    static let pageBackground = Color(uiColor: .systemGroupedBackground)
    static let card = Color(uiColor: .secondarySystemGroupedBackground)
    static let subtle = Color(uiColor: .tertiarySystemGroupedBackground)

    /// Ten soft course colors, mirroring the Android palette's count.
    static let palette: [Color] = [
        Color(red: 0.20, green: 0.48, blue: 0.92),
        Color(red: 0.10, green: 0.63, blue: 0.56),
        Color(red: 0.92, green: 0.53, blue: 0.18),
        Color(red: 0.56, green: 0.38, blue: 0.86),
        Color(red: 0.86, green: 0.33, blue: 0.48),
        Color(red: 0.24, green: 0.62, blue: 0.84),
        Color(red: 0.45, green: 0.65, blue: 0.22),
        Color(red: 0.82, green: 0.45, blue: 0.28),
        Color(red: 0.29, green: 0.40, blue: 0.78),
        Color(red: 0.62, green: 0.45, blue: 0.35),
    ]

    static func courseColor(_ index: Int) -> Color {
        let n = palette.count
        return palette[((index % n) + n) % n]
    }

    /// Start time of each period, matching Android TimeUtils.PERIOD_TIMES.
    static let periodTimes = ["08:30", "09:20", "10:25", "11:15", "14:30", "15:20", "16:25", "17:15", "19:30", "20:20"]
}

struct CardModifier: ViewModifier {
    var padding: CGFloat = 16

    func body(content: Content) -> some View {
        content
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AppTheme.card)
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

extension View {
    func card(padding: CGFloat = 16) -> some View {
        modifier(CardModifier(padding: padding))
    }
}

struct Pill: View {
    let text: String
    var color: Color = .ptuBlue

    var body: some View {
        Text(text)
            .font(.caption.weight(.semibold))
            .foregroundColor(color)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(color.opacity(0.14))
            .clipShape(Capsule())
    }
}

struct EmptyStateView: View {
    let icon: String
    let title: String
    let message: String

    var body: some View {
        VStack(spacing: 10) {
            Image(systemName: icon)
                .font(.system(size: 34, weight: .medium))
                .foregroundColor(.ptuBlue.opacity(0.7))
            Text(title)
                .font(.headline)
            Text(message)
                .font(.subheadline)
                .foregroundColor(.secondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 26)
        .padding(.horizontal, 16)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

struct StatCard: View {
    let value: String
    let label: String
    let icon: String
    var color: Color = .ptuBlue

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Image(systemName: icon)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(color)
                Spacer()
            }
            Text(value)
                .font(.system(size: 24, weight: .bold, design: .rounded))
                .foregroundColor(.primary)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            Text(label)
                .font(.caption)
                .foregroundColor(.secondary)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

struct NoticeBanner: View {
    let text: String
    var onDismiss: (() -> Void)? = nil

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "info.circle.fill")
                .foregroundColor(.ptuBlue)
            Text(text)
                .font(.footnote)
                .foregroundColor(.primary)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let onDismiss = onDismiss {
                Button {
                    onDismiss()
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(.secondary)
                }
                .accessibilityLabel("关闭提示")
            }
        }
        .padding(12)
        .background(Color.ptuBlue.opacity(0.10))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

struct InfoRow: View {
    let label: String
    let value: String

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Text(label)
                .font(.subheadline)
                .foregroundColor(.secondary)
                .frame(width: 74, alignment: .leading)
            Text(value.isEmpty ? "—" : value)
                .font(.subheadline)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
