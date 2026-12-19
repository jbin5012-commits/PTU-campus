import SwiftUI
import Shared

// MARK: - ParcelTrackView
//
// 快递实时跟踪：输入单号 → 自动识别快递公司 → 拉取轨迹时间线。
// 查询入口优先快递100 官方实时查询（用户自己填 key + customer），失败或未配置
// 时退回公开查询接口。最近查询保存在 UserDefaults（见 ParcelTrackStore.swift）。
//
// 无参数初始化：`ParcelTrackView()`。

struct ParcelTrackView: View {
    @State private var numberText: String = ParcelHistoryStore.lastNumber
    @State private var phoneText: String = ""
    @State private var companyCode: String = ""
    @State private var carriers: [ParcelCarrierOption] = []
    @State private var result: ParcelTrackResult? = nil
    @State private var viaNote: String = ""
    @State private var errorText: String = ""
    @State private var busy: Bool = false
    @State private var detecting: Bool = false
    @State private var history: [ParcelTrackHistoryItem] = ParcelHistoryStore.load()
    @State private var expandedAll: Bool = false
    @State private var showKeySheet: Bool = false
    @State private var detectToken: Int = 0

    private var suggestions: [ParcelCarrierOption] {
        let found: [ParcelCarrierOption] = carriers
        if !found.isEmpty {
            return found
        }
        let common: [ParcelCarrierOption] = ParcelShared.carriers
        return Array(common.prefix(6))
    }

    private var resultEvents: [ParcelTrackEvent] {
        guard let current = result else {
            return []
        }
        let sorted: [ParcelTrackEvent] = current.sortedEvents
        if expandedAll || sorted.count <= 3 {
            return sorted
        }
        return Array(sorted.prefix(3))
    }

    private var canQuery: Bool {
        let text: String = numberText.trimmingCharacters(in: .whitespacesAndNewlines)
        return !busy && ParcelShared.isPlausibleNumber(text)
    }

    var body: some View {
        ScrollView {
            pageContent
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("快递跟踪")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $showKeySheet) {
            ParcelKeySettingsView()
        }
        .onChange(of: numberText) { newValue in
            handleNumberChange(newValue)
        }
    }

    private var pageContent: some View {
        VStack(alignment: .leading, spacing: 12) {
            ParcelKeyStatusCard {
                showKeySheet = true
            }

            queryCard

            if busy {
                ServiceLoadingView(message: "正在向快递100查询轨迹…")
            }

            if !errorText.isEmpty {
                Text(errorText)
                    .font(.footnote)
                    .foregroundColor(.ptuRed)
                    .padding(.horizontal, 4)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let current = result {
                ParcelTrackResultCard(result: current, viaNote: viaNote, events: resultEvents)
                if current.ok {
                    resultActions(current)
                }
            } else if !busy {
                EmptyStateView(
                    icon: "shippingbox.and.arrow.backward",
                    title: "输入单号查看物流",
                    message: "粘贴快递单号后会先自动识别快递公司，再拉取最新轨迹。顺丰等单号需要收件人手机后四位。"
                )
            }

            historySection
        }
        .padding(.horizontal, 16)
        .padding(.top, 10)
        .padding(.bottom, 28)
    }

    // MARK: - Sections

    private var queryCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("物流查询")
                    .font(.system(size: 15, weight: .semibold))
                Spacer()
                ParcelMessageBadge(text: ParcelTrackInfo.viaLabel(ParcelKeyStore.isConfigured ? "official" : "public"))
            }

            TextField("粘贴快递单号（如 7 开头的 15 位单号）", text: $numberText)
                .keyboardType(.asciiCapable)
                .autocorrectionDisabled(true)
                .textInputAutocapitalization(.never)
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(AppTheme.subtle)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

            TextField("收件人手机后四位（仅顺丰等需要，可空）", text: $phoneText)
                .keyboardType(.numberPad)
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(AppTheme.subtle)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                .onChange(of: phoneText) { newValue in
                    let digits: String = String(newValue.filter { $0.isNumber }.prefix(4))
                    if digits != newValue {
                        phoneText = digits
                    }
                }

            if detecting {
                Text("正在识别快递公司…")
                    .font(.system(size: 11))
                    .foregroundColor(.secondary)
            }

            if !suggestions.isEmpty {
                Text(carriers.isEmpty ? "常见快递公司（可选）" : "识别到的快递公司（点选切换）")
                    .font(.system(size: 11))
                    .foregroundColor(.secondary)
                carrierChips
            }

            FeaturePrimaryButton(
                title: busy ? "查询中…" : "查询物流",
                icon: "magnifyingglass",
                color: .ptuBlue,
                enabled: canQuery,
                action: { query() }
            )

            if result != nil || !errorText.isEmpty {
                Button(action: clearResult) {
                    Text("清除结果")
                        .font(.caption)
                }
                .buttonStyle(.plain)
                .foregroundColor(.secondary)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var carrierChips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(suggestions) { item in
                    Button(action: {
                        companyCode = item.code
                    }) {
                        Text(item.name)
                            .font(.system(size: 11, weight: companyCode == item.code ? .semibold : .regular))
                            .foregroundColor(companyCode == item.code ? Color.white : Color.primary)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(companyCode == item.code ? Color.ptuBlue : AppTheme.subtle)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private func resultActions(_ current: ParcelTrackResult) -> some View {
        HStack(spacing: 16) {
            Button(action: { query() }) {
                Text("重新查询")
                    .font(.caption.weight(.semibold))
            }
            .buttonStyle(.plain)
            .foregroundColor(.ptuBlue)

            if current.sortedEvents.count > 3 {
                Button(action: { expandedAll.toggle() }) {
                    Text(expandedAll ? "收起轨迹" : "展开全部 " + String(current.sortedEvents.count) + " 条轨迹")
                        .font(.caption.weight(.semibold))
                }
                .buttonStyle(.plain)
                .foregroundColor(.ptuBlue)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 4)
    }

    private var historySection: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("最近查询")
                    .font(.subheadline.weight(.semibold))
                Spacer()
                if !history.isEmpty {
                    Button(action: clearHistory) {
                        Text("清空")
                            .font(.caption)
                    }
                    .buttonStyle(.plain)
                    .foregroundColor(.secondary)
                }
            }
            .padding(.horizontal, 4)

            if history.isEmpty {
                Text("查询过的单号会保存在本机，便于回头再看轨迹。")
                    .font(.footnote)
                    .foregroundColor(.secondary)
                    .padding(.horizontal, 4)
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(history.enumerated()), id: \.element.id) { index, item in
                        ParcelHistoryRow(
                            item: item,
                            onTap: { loadHistory(item) },
                            onDelete: { deleteHistory(item) }
                        )
                        .padding(.vertical, 9)
                        if index < history.count - 1 {
                            Divider()
                        }
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 4)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AppTheme.card)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
        }
    }

    // MARK: - Actions

    /// 单号变化：只保留字母数字，长度够 8 位时自动识别快递公司。
    private func handleNumberChange(_ newValue: String) {
        let filtered: String = newValue.filter { $0.isLetter || $0.isNumber }
        if filtered != newValue {
            numberText = filtered
            return
        }
        if filtered.count < 8 {
            carriers = []
            detecting = false
            return
        }
        scheduleDetect(filtered)
    }

    private func scheduleDetect(_ text: String) {
        detectToken += 1
        let token: Int = detectToken
        detecting = true
        Task {
            let found: [ParcelCarrierOption] = await ParcelTrackService.shared.detectCarriers(number: text)
            await MainActor.run {
                if token != detectToken {
                    // 用户已经改了单号，丢弃这次过期的识别结果。
                    return
                }
                detecting = false
                guard !found.isEmpty else {
                    return
                }
                carriers = found
                let stillValid: Bool = found.contains(where: { $0.code == companyCode })
                if !stillValid {
                    companyCode = found[0].code
                }
            }
        }
    }

    private func query() {
        let number: String = numberText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !ParcelShared.isPlausibleNumber(number) {
            errorText = "单号至少 8 位，且只能包含字母和数字"
            return
        }
        busy = true
        errorText = ""
        viaNote = ""
        expandedAll = false
        let phone: String = phoneText.trimmingCharacters(in: .whitespacesAndNewlines)
        let company: String = companyCode
        let known: [ParcelCarrierOption] = carriers
        let key: String = ParcelKeyStore.apiKey
        let customer: String = ParcelKeyStore.customer
        Task {
            let outcome: ParcelQueryOutcome = await ParcelTrackService.shared.track(
                number: number,
                company: company,
                phone: phone,
                key: key,
                customer: customer,
                knownCarriers: known
            )
            await MainActor.run {
                applyOutcome(outcome)
            }
        }
    }

    private func applyOutcome(_ outcome: ParcelQueryOutcome) {
        busy = false
        if carriers.isEmpty && !outcome.carriers.isEmpty {
            carriers = outcome.carriers
        }
        viaNote = outcome.note
        result = outcome.result
        if outcome.result.ok {
            history = ParcelHistoryStore.merged(history, result: outcome.result)
            ParcelHistoryStore.save(history)
            ParcelHistoryStore.lastNumber = outcome.result.number
            errorText = ""
        } else {
            errorText = outcome.result.message
        }
    }

    private func loadHistory(_ item: ParcelTrackHistoryItem) {
        numberText = item.number
        phoneText = ""
        companyCode = item.comCode
        var list: [ParcelCarrierOption] = []
        if !item.comCode.isEmpty {
            list.append(ParcelCarrierOption(code: item.comCode, name: item.carrierName))
        }
        carriers = list
        result = ParcelHistoryStore.result(from: item, via: "public")
        viaNote = ""
        errorText = ""
        expandedAll = false
    }

    private func deleteHistory(_ item: ParcelTrackHistoryItem) {
        history = ParcelHistoryStore.remove(history, number: item.number)
        ParcelHistoryStore.save(history)
    }

    private func clearResult() {
        result = nil
        viaNote = ""
        errorText = ""
        carriers = []
        companyCode = ""
        expandedAll = false
    }

    private func clearHistory() {
        ParcelHistoryStore.clear()
        history = []
    }
}

/// 查询卡右上角的小标签。
private struct ParcelMessageBadge: View {
    let text: String

    var body: some View {
        Text(text)
            .font(.system(size: 10, weight: .semibold))
            .foregroundColor(.ptuBlue)
            .padding(.horizontal, 7)
            .padding(.vertical, 3)
            .background(Color.ptuBlue.opacity(0.12))
            .clipShape(Capsule())
    }
}
