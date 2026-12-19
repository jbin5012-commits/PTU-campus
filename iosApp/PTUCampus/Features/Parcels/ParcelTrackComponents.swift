import SwiftUI
import Shared

// MARK: - Small views shared by the parcel tracking screens

enum ParcelUi {
    static func statusLabel(_ status: String) -> String {
        if status.isEmpty {
            return "未知"
        }
        return ParcelShared.statusLabel(status)
    }

    static func statusIcon(_ status: String) -> String {
        switch status {
        case "PICKUP": return "shippingbox.fill"
        case "SIGNED": return "checkmark.seal.fill"
        case "DELIVERING": return "truck.box.fill"
        case "PROBLEM": return "exclamationmark.triangle.fill"
        case "RETURN": return "arrow.uturn.backward.circle.fill"
        default: return "truck.box"
        }
    }

    static func statusTint(_ status: String) -> Color {
        switch status {
        case "PICKUP": return .ptuGreen
        case "SIGNED": return .gray
        case "PROBLEM", "RETURN": return .ptuRed
        case "DELIVERING": return .ptuBlue
        default: return .ptuOrange
        }
    }
}

/// 一行状态胶囊。
struct ParcelStatusPill: View {
    let status: String
    var compact: Bool = false

    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: ParcelUi.statusIcon(status))
                .font(.system(size: compact ? 10 : 11, weight: .semibold))
            Text(ParcelUi.statusLabel(status))
                .font(.system(size: compact ? 11 : 12, weight: .semibold))
                .lineLimit(1)
        }
        .foregroundColor(ParcelUi.statusTint(status))
        .padding(.horizontal, 8)
        .padding(.vertical, compact ? 2 : 4)
        .background(ParcelUi.statusTint(status).opacity(0.14))
        .clipShape(Capsule())
    }
}

/// 轨迹时间线：最新一条高亮，竖向虚线连接。
struct ParcelTrackTimeline: View {
    let events: [ParcelTrackEvent]
    var maxVisible: Int = 0

    var body: some View {
        let visible: [ParcelTrackEvent] = maxVisible > 0 ? Array(events.prefix(maxVisible)) : events
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(visible.enumerated()), id: \.element.id) { index, event in
                ParcelTrackTimelineRow(
                    event: event,
                    isLatest: index == 0,
                    isLast: index == visible.count - 1
                )
            }
        }
    }
}

private struct ParcelTrackTimelineRow: View {
    let event: ParcelTrackEvent
    let isLatest: Bool
    let isLast: Bool

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            VStack(spacing: 0) {
                Circle()
                    .fill(isLatest ? Color.ptuBlue : Color.secondary.opacity(0.35))
                    .frame(width: isLatest ? 10 : 7, height: isLatest ? 10 : 7)
                    .padding(.top, 4)
                if !isLast {
                    Rectangle()
                        .fill(Color.secondary.opacity(0.22))
                        .frame(width: 1.5)
                        .frame(maxHeight: .infinity)
                }
            }
            .frame(width: 12)

            VStack(alignment: .leading, spacing: 3) {
                Text(event.shortTime)
                    .font(.system(size: 11, weight: isLatest ? .semibold : .regular))
                    .foregroundColor(isLatest ? .ptuBlue : .secondary)
                Text(event.context)
                    .font(.system(size: isLatest ? 14 : 13, weight: isLatest ? .medium : .regular))
                    .foregroundColor(.primary)
                    .fixedSize(horizontal: false, vertical: true)
                if !event.location.isEmpty {
                    Label(event.location, systemImage: "mappin.and.ellipse")
                        .font(.system(size: 10))
                        .foregroundColor(.secondary)
                }
            }
            .padding(.bottom, isLast ? 2 : 12)
            Spacer(minLength: 0)
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// 查询结果卡。
struct ParcelTrackResultCard: View {
    let result: ParcelTrackResult
    let viaNote: String
    var events: [ParcelTrackEvent] = []

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(result.number)
                        .font(.system(size: 15, weight: .semibold, design: .monospaced))
                        .lineLimit(1)
                    Text(result.carrierName)
                        .font(.footnote)
                        .foregroundColor(.secondary)
                }
                Spacer(minLength: 0)
                ParcelStatusPill(status: result.status)
            }

            HStack(spacing: 14) {
                Text("状态：" + result.stateLabel)
                Text("共 " + String(result.events.count) + " 条轨迹")
                Text(ParcelTrackInfo.viaLabel(result.via))
            }
            .font(.system(size: 11))
            .foregroundColor(.secondary)

            if !result.message.isEmpty && result.message != "查询成功" {
                Text(result.message)
                    .font(.footnote)
                    .foregroundColor(result.ok ? .secondary : .ptuRed)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if !viaNote.isEmpty {
                Text(viaNote)
                    .font(.system(size: 11))
                    .foregroundColor(.ptuOrange)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if !result.events.isEmpty {
                Divider()
                ParcelTrackTimeline(events: events.isEmpty ? result.sortedEvents : events)
            }
        }
        .card(padding: 14)
    }
}

/// key 配置状态行（查询页面顶部的提醒）。
struct ParcelKeyStatusCard: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: ParcelKeyStore.isConfigured ? "key.fill" : "key.slash")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundColor(ParcelKeyStore.isConfigured ? .ptuGreen : .ptuOrange)
                    .frame(width: 22)
                VStack(alignment: .leading, spacing: 3) {
                    Text("快递100：" + ParcelKeyStore.stateLabel)
                        .font(.footnote.weight(.semibold))
                        .foregroundColor(.primary)
                    Text(ParcelKeyStore.hint)
                        .font(.system(size: 11))
                        .foregroundColor(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(.secondary)
            }
            .padding(12)
            .background(AppTheme.subtle)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("设置快递100 key")
    }
}

/// 本地最近查询列表的一行。
struct ParcelHistoryRow: View {
    let item: ParcelTrackHistoryItem
    let onTap: () -> Void
    let onDelete: () -> Void

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Button(action: onTap) {
                HStack(alignment: .top, spacing: 10) {
                    Circle()
                        .fill(item.statusColor.opacity(0.18))
                        .frame(width: 34, height: 34)
                        .overlay(
                            Image(systemName: ParcelUi.statusIcon(item.status))
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundColor(item.statusColor)
                        )
                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 6) {
                            Text(item.number)
                                .font(.system(size: 13, weight: .semibold, design: .monospaced))
                                .lineLimit(1)
                            Pill(text: item.statusLabel, color: item.statusColor)
                        }
                        Text(item.summary.isEmpty ? "（无摘要）" : item.summary)
                            .font(.system(size: 12))
                            .foregroundColor(.secondary)
                            .lineLimit(1)
                        Text(item.carrierName + " · " + item.relativeTimeText())
                            .font(.system(size: 10))
                            .foregroundColor(.secondary)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Button(action: onDelete) {
                Image(systemName: "trash")
                    .font(.system(size: 13))
                    .foregroundColor(.secondary)
                    .padding(6)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("删除这条查询记录")
        }
    }
}
