// Barcode128 is provided by the KMP shared framework linked into the target.
import Shared

import SwiftUI

enum ParcelFilter: String, CaseIterable, Identifiable {
    case all = "全部"
    case pickup = "待取"
    case transit = "在途"
    case signed = "已签收"
    var id: String { rawValue }
}

func parcelColor(_ status: String) -> Color {
    switch status {
    case "PICKUP": return .ptuGreen
    case "SIGNED": return .secondary
    case "PROBLEM", "RETURN": return .ptuRed
    case "DELIVERING": return .ptuBlue
    default: return .ptuOrange
    }
}

struct ParcelsView: View {
    @EnvironmentObject var store: AppStore
    @State private var filter: ParcelFilter = .all
    @State private var showAdd = false
    @State private var detailParcel: Parcel?

    private var filtered: [Parcel] {
        store.data.parcels.filter { p in
            switch filter {
            case .all: return true
            case .pickup: return p.status == "PICKUP"
            case .transit: return ["TRANSIT", "DELIVERING", "PROBLEM", "RETURN"].contains(p.status)
            case .signed: return p.status == "SIGNED"
            }
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 10) {
                    StatCard(value: "\(store.pickupParcelsCount)", label: "待取件", icon: "shippingbox.fill", color: .ptuGreen)
                    StatCard(value: "\(store.transitParcelsCount)", label: "运输中", icon: "truck.box.fill", color: .ptuOrange)
                    StatCard(value: "\(store.data.parcels.count)", label: "全部包裹", icon: "list.bullet.rectangle.fill", color: .ptuBlue)
                }

                Picker("筛选包裹", selection: $filter) {
                    ForEach(ParcelFilter.allCases) { f in
                        Text(f.rawValue).tag(f)
                    }
                }
                .pickerStyle(.segmented)

                if let notice = store.notice {
                    NoticeBanner(text: notice) { store.notice = nil }
                }

                if store.data.parcels.isEmpty {
                    EmptyStateView(icon: "shippingbox.and.arrow.backward", title: "还没有包裹",
                                   message: "点击右上角「+」录入快递单号、驿站与取件码。iOS 首版只做本地管理，不自动查询物流。")
                } else if filtered.isEmpty {
                    EmptyStateView(icon: "tray", title: "这个分类下没有包裹",
                                   message: "切换到「全部」查看已录入的包裹。")
                } else {
                    ForEach(filtered) { parcel in
                        ParcelCard(parcel: parcel) { detailParcel = parcel }
                    }
                }

                Text("提示：取件码与物流信息均来自你的手动录入，仅保存在本机。")
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .padding(.horizontal, 2)
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 26)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("快递")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button { showAdd = true } label: {
                    Image(systemName: "plus.circle.fill")
                        .font(.title3)
                }
                .accessibilityLabel("添加包裹")
            }
        }
        .sheet(isPresented: $showAdd) { AddParcelSheet().environmentObject(store) }
        .sheet(item: $detailParcel) { parcel in
            ParcelDetailSheet(parcel: parcel).environmentObject(store)
        }
    }
}

struct ParcelCard: View {
    @EnvironmentObject var store: AppStore
    let parcel: Parcel
    let onOpen: () -> Void
    @State private var confirmDelete = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Button(action: onOpen) {
                HStack(alignment: .top, spacing: 12) {
                    Image(systemName: parcel.status == "PICKUP" ? "shippingbox.fill" : "truck.box.fill")
                        .font(.title3)
                        .foregroundColor(parcelColor(parcel.status))
                        .frame(width: 28)
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Pill(text: parcel.statusLabel, color: parcelColor(parcel.status))
                            if !parcel.platform.isEmpty {
                                Text(parcel.platform)
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                            }
                        }
                        Text(parcel.station.isEmpty ? parcel.tracking : parcel.station)
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(.primary)
                            .lineLimit(1)
                        Text(parcel.station.isEmpty ? [parcel.carrier, parcel.pickupCode].filter { !$0.isEmpty }.joined(separator: " · ") : parcel.tracking)
                            .font(.caption)
                            .foregroundColor(.secondary)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 4)
                    if !parcel.pickupCode.isEmpty {
                        VStack(alignment: .trailing, spacing: 2) {
                            Text("取件码")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                            Text(parcel.pickupCode)
                                .font(.system(.title3, design: .rounded).bold())
                                .foregroundColor(.ptuGreen)
                                .lineLimit(1)
                                .minimumScaleFactor(0.6)
                        }
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Divider()

            HStack(spacing: 8) {
                if parcel.status == "PICKUP" {
                    Button {
                        store.setParcelStatus(id: parcel.id, status: "SIGNED")
                    } label: {
                        Label("标记已取件", systemImage: "checkmark.circle.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.ptuGreen)
                    }
                    .buttonStyle(.plain)
                } else if parcel.status != "SIGNED" {
                    Button {
                        store.setParcelStatus(id: parcel.id, status: "PICKUP")
                    } label: {
                        Label("设为待取件", systemImage: "shippingbox.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.ptuGreen)
                    }
                    .buttonStyle(.plain)
                }
                Spacer()
                if parcel.pickupCode.isEmpty {
                    Text(Fmt.short(Date()))
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
                Button(role: .destructive) {
                    confirmDelete = true
                } label: {
                    Image(systemName: "trash")
                        .font(.footnote)
                        .foregroundColor(.ptuRed)
                        .padding(6)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("删除包裹")
            }
        }
        .card(padding: 13)
        .alert("删除这个包裹？", isPresented: $confirmDelete) {
            Button("删除", role: .destructive) { store.deleteParcel(id: parcel.id) }
            Button("取消", role: .cancel) {}
        } message: {
            Text("快递单号 \(parcel.tracking) 及其取件码将从本机移除。")
        }
    }
}

/// Code 128-B barcode rendered from the shared Kotlin encoder.
struct Code128View: View {
    let value: String

    /// The shared encoder replaces unsupported text with "PTU". Only render it
    /// when the real value is printable ASCII so a barcode never misrepresents data.
    private var printable: String? {
        let filtered = value.filter { ch in
            ch.unicodeScalars.allSatisfy { $0.value >= 32 && $0.value <= 126 }
        }
        let trimmed = filtered.trimmingCharacters(in: .whitespaces)
        return trimmed.isEmpty ? nil : filtered
    }

    var body: some View {
        if let printable = printable {
            let bits = Array(Barcode128.shared.encodeBits(text: printable))
            Canvas { context, size in
                guard !bits.isEmpty else { return }
                let unit = size.width / CGFloat(bits.count)
                var i = 0
                while i < bits.count {
                    if bits[i] == "1" {
                        let start = i
                        while i < bits.count && bits[i] == "1" { i += 1 }
                        let rect = CGRect(x: CGFloat(start) * unit, y: 0,
                                          width: CGFloat(i - start) * unit, height: size.height)
                        context.fill(Path(rect), with: .color(.black))
                    } else {
                        i += 1
                    }
                }
            }
            .frame(height: 96)
            .frame(maxWidth: .infinity)
            .background(Color.white)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            .padding(6)
            .background(Color.white)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        } else {
            Text("该取件码包含非 ASCII 字符，无法生成 Code128 条码，请以文字取件码为准。")
                .font(.footnote)
                .foregroundColor(.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(AppTheme.subtle)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
    }
}

struct ParcelDetailSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss
    let parcel: Parcel
    @State private var confirmDelete = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 6) {
                            Pill(text: parcel.statusLabel, color: parcelColor(parcel.status))
                            Pill(text: parcel.platform.isEmpty ? "手动" : parcel.platform, color: .ptuBlue)
                        }
                        Text(parcel.station.isEmpty ? parcel.tracking : parcel.station)
                            .font(.title2.bold())
                        Text(parcel.tracking)
                            .font(.system(.subheadline, design: .monospaced))
                            .foregroundColor(.secondary)
                    }
                    .card()

                    if !parcel.pickupCode.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            HStack {
                                Text("取件码")
                                    .font(.headline)
                                Spacer()
                                Text(parcel.pickupCode)
                                    .font(.system(.title2, design: .rounded).bold())
                                    .foregroundColor(.ptuGreen)
                            }
                            Code128View(value: parcel.pickupCode)
                            Text("条码由 Code128-B 在本机离线生成；入库出库以驿站设备为准。")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                        .card()
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        InfoRow(label: "快递公司", value: parcel.carrier)
                        InfoRow(label: "驿站", value: parcel.station)
                        InfoRow(label: "取件码", value: parcel.pickupCode)
                        InfoRow(label: "备注", value: parcel.summary)
                        InfoRow(label: "更新时间", value: parcel.timeText)
                    }
                    .card()

                    VStack(spacing: 10) {
                        if parcel.status != "SIGNED" {
                            Button {
                                store.setParcelStatus(id: parcel.id, status: "SIGNED")
                                dismiss()
                            } label: {
                                Label("标记已取件", systemImage: "checkmark.circle.fill")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(.white)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12)
                                    .background(Color.ptuGreen)
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                        }
                        if parcel.status == "TRANSIT" {
                            Button {
                                store.setParcelStatus(id: parcel.id, status: "PICKUP")
                                dismiss()
                            } label: {
                                Label("设为待取件", systemImage: "shippingbox.fill")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(.ptuGreen)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12)
                                    .background(Color.ptuGreen.opacity(0.13))
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                        }
                        if parcel.status == "SIGNED" {
                            Button {
                                store.setParcelStatus(id: parcel.id, status: "PICKUP")
                                dismiss()
                            } label: {
                                Label("恢复为待取件", systemImage: "arrow.uturn.backward.circle")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(.ptuBlue)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12)
                                    .background(Color.ptuBlue.opacity(0.12))
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                        }
                        Button(role: .destructive) {
                            confirmDelete = true
                        } label: {
                            Label("删除包裹", systemImage: "trash")
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Color.ptuRed.opacity(0.12))
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                    }
                }
                .padding(16)
            }
            .background(AppTheme.pageBackground.ignoresSafeArea())
            .navigationTitle("包裹详情")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
            }
            .alert("删除这个包裹？", isPresented: $confirmDelete) {
                Button("删除", role: .destructive) {
                    store.deleteParcel(id: parcel.id)
                    dismiss()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("单号 \(parcel.tracking) 及取件码将从本机移除。")
            }
        }
    }
}

struct AddParcelSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    @State private var platform = "手动"
    @State private var carrier = ""
    @State private var tracking = ""
    @State private var station = ""
    @State private var pickupCode = ""
    @State private var status = "TRANSIT"
    @State private var errorText = ""

    private let platforms = ["手动", "淘宝", "拼多多", "京东", "顺丰", "菜鸟", "其他"]
    private let statuses: [(String, String)] = [
        ("TRANSIT", "运输中"), ("DELIVERING", "派件中"), ("PICKUP", "待取件"),
        ("SIGNED", "已签收"), ("PROBLEM", "派送异常"), ("RETURN", "已退回")
    ]

    var body: some View {
        NavigationStack {
            Form {
                Section("包裹信息") {
                    TextField("快递单号（必填）", text: $tracking)
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled(true)
                    TextField("快递公司（如 中通 / 顺丰）", text: $carrier)
                    Picker("平台", selection: $platform) {
                        ForEach(platforms, id: \.self) { Text($0).tag($0) }
                    }
                }
                Section("驿站与取件码") {
                    TextField("驿站 / 快递柜", text: $station)
                    TextField("取件码（可选）", text: $pickupCode)
                        .autocorrectionDisabled(true)
                    Picker("状态", selection: $status) {
                        ForEach(statuses, id: \.0) { item in
                            Text(item.1).tag(item.0)
                        }
                    }
                }
                Section {
                    Text("iOS 首版只保存你填写的内容，不登录快递平台，也不会自动更新物流轨迹。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                    if !errorText.isEmpty {
                        Text(errorText)
                            .font(.footnote)
                            .foregroundColor(.ptuRed)
                    }
                }
            }
            .navigationTitle("添加包裹")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        let created = store.addParcel(platform: platform, carrier: carrier, tracking: tracking,
                                                      station: station, pickupCode: pickupCode, status: status)
                        if created == nil {
                            errorText = "请填写快递单号"
                        } else {
                            dismiss()
                        }
                    }
                }
            }
        }
    }
}
