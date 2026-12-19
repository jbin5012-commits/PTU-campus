//
//  WanxiaoView.swift
//  PTUCampus
//
//  完美校园界面：登录（账号密码 / 手机号验证码）→ 一卡通余额+流水、智能水电（电表/水表）、网费 三块卡片。
//
//  入口约定（与 ServicesHubView 一致）：
//    WanxiaoView()                  ← NavigationLink 里直接用，自己持有 service
//    WanxiaoView(service: shared)   ← 需要复用外部已登录 service 时注入
//  只用 iOS 16 支持的 API（NavigationStack / Grid / LabeledContent 等都不用），不依赖 AppState。
//

import SwiftUI

struct WanxiaoView: View {

    @StateObject private var service: WanxiaoService

    /// 最近一次操作后自动刷新用的标记。
    @State private var didAppearOnce: Bool = false

    /// 无参入口：自己持有 service（从 Keychain 恢复上次会话）。
    init() {
        _service = StateObject(wrappedValue: WanxiaoService())
    }

    /// 可选注入：外部已持有 service 时复用，保持登录态与数据。
    init(service: WanxiaoService) {
        _service = StateObject(wrappedValue: service)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if !service.errorMessage.isEmpty {
                    messageBanner(text: service.errorMessage,
                                  icon: "exclamationmark.triangle.fill",
                                  tint: .ptuRed) {
                        service.clearMessages()
                    }
                }
                if !service.noticeMessage.isEmpty {
                    messageBanner(text: service.noticeMessage,
                                  icon: "checkmark.circle.fill",
                                  tint: .ptuGreen) {
                        service.errorMessage = ""
                        service.noticeMessage = ""
                    }
                }

                if service.isLoggedIn {
                    accountHeader
                    cardSection
                    energySection
                    netFeeSection
                } else {
                    WanxiaoLoginForm(service: service, showIntroAfter: true)
                }
            }
            .padding(16)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("完美校园")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if !didAppearOnce {
                didAppearOnce = true
                await service.loadIfNeeded()
            }
        }
    }

    // MARK: - 顶部账号

    private var accountHeader: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                ZStack {
                    Circle()
                        .fill(Color.ptuOrange.opacity(0.16))
                        .frame(width: 40, height: 40)
                    Image(systemName: "creditcard.fill")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundColor(.ptuOrange)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(service.session.title)
                        .font(.headline)
                    Text(service.session.outIdOrAccount)
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
                Spacer(minLength: 8)
                Button {
                    service.logout()
                } label: {
                    Text("退出")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(.ptuRed)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color.ptuRed.opacity(0.12))
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            if !service.session.school.isEmpty {
                Text(service.session.school)
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
        }
        .card()
    }

    // MARK: - 一卡通

    private var cardSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            sectionHeader(title: "一卡通余额",
                          subtitle: service.card.tradesMessage,
                          icon: "yensign.circle.fill",
                          color: .ptuOrange,
                          busy: service.isRefreshingCard) {
                Task { await service.refreshCard() }
            }
            if service.isRefreshingCard && !service.card.isLoaded {
                ServiceLoadingView(message: "正在查询一卡通…")
            } else if !service.card.card.available {
                FeatureNoticeCard(icon: "person.crop.circle.badge.questionmark",
                                  title: "还没有一卡通信息",
                                  message: "当前账号没有绑定校园卡，或学校未开放一卡通查询。可在完美校园 App 里绑定后再回来刷新。",
                                  tint: .ptuOrange)
            } else {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        Text("¥")
                            .font(.title3.weight(.semibold))
                            .foregroundColor(.ptuOrange)
                        Text(service.card.card.mainFareDisplay)
                            .font(.system(size: 34, weight: .bold, design: .rounded))
                            .foregroundColor(.primary)
                    }
                    HStack(spacing: 10) {
                        statChip(title: "补助", value: "¥ " + service.card.card.subsidyDisplay)
                        statChip(title: "合计", value: "¥ " + service.card.card.totalDisplay)
                        if service.card.card.isFrozen {
                            Text("已冻结")
                                .font(.caption2.weight(.semibold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(Color.ptuRed)
                                .clipShape(Capsule())
                        }
                    }
                    ServiceInfoRow(label: "卡号", value: service.card.card.outId)
                    if !service.card.card.holder.isEmpty {
                        ServiceInfoRow(label: "持卡人", value: service.card.card.holder)
                    }
                }
                .card()

                if service.card.trades.isEmpty {
                    Text(service.card.tradesMessage.isEmpty
                         ? "暂无交易流水"
                         : service.card.tradesMessage)
                        .font(.caption)
                        .foregroundColor(.secondary)
                        .padding(.horizontal, 4)
                } else {
                    tradeList(Array(service.card.trades.prefix(10)))
                }
            }
        }
    }

    /// 最近交易列表（显式数组参数，避免在 ViewBuilder 里写语句）。
    private func tradeList(_ trades: [WanxiaoTrade]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("最近交易")
                .font(.caption.weight(.semibold))
                .foregroundColor(.secondary)
                .padding(.bottom, 6)
            ForEach(trades) { trade in
                tradeRow(trade)
                if trade.id != trades.last?.id {
                    Divider().padding(.vertical, 2)
                }
            }
        }
        .card()
    }

    private func tradeRow(_ trade: WanxiaoTrade) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {
                Text(trade.name.isEmpty ? "校园卡消费" : trade.name)
                    .font(.subheadline)
                    .lineLimit(1)
                Text(trade.time)
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 2) {
                Text(trade.amountText)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(trade.income ? .ptuGreen : .primary)
                if !trade.balanceAfter.isEmpty {
                    Text("余 " + trade.balanceAfter)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
            }
        }
        .padding(.vertical, 4)
    }

    // MARK: - 水电

    private var energySection: some View {
        VStack(alignment: .leading, spacing: 10) {
            sectionHeader(title: "水电（电量 / 水费）",
                          subtitle: service.energy.message,
                          icon: "bolt.fill",
                          color: .ptuGreen,
                          busy: service.isRefreshingEnergy) {
                Task { await service.refreshEnergy() }
            }
            if service.isRefreshingEnergy && !service.energy.isLoaded {
                ServiceLoadingView(message: "正在查询水电…")
            } else if !service.energy.room.exists && !service.energy.isLoaded {
                FeatureNoticeCard(icon: "house",
                                  title: "还没有绑定房间",
                                  message: service.energy.message.isEmpty
                                    ? "先在完美校园 App 的「智能水电」里绑定宿舍房间，再回来刷新。"
                                    : service.energy.message,
                                  tint: .ptuGreen)
            } else {
                if !service.energy.room.roomFullName.isEmpty {
                    ServiceInfoRow(label: "房间", value: service.energy.room.roomFullName)
                        .padding(.horizontal, 4)
                }
                ForEach(service.energy.meters) { meter in
                    meterCard(meter)
                }
                if let month: WanxiaoUseMonth = service.energy.useMonth(kind: 0) {
                    useChart(month)
                }
                if let recharge: WanxiaoRechargeMonth = service.energy.latestRecharge, !recharge.items.isEmpty {
                    rechargeCard(recharge)
                }
            }
        }
    }

    private func meterCard(_ meter: WanxiaoMeter) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Image(systemName: meter.kind == 0 ? "bolt.circle.fill" : "drop.circle.fill")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(meter.kind == 0 ? .ptuGreen : .ptuSky)
                Text(meter.title)
                    .font(.subheadline.weight(.semibold))
                Spacer(minLength: 8)
                Text(meter.online ? "在线" : "离线")
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(meter.online ? .ptuGreen : .ptuRed)
            }
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text("余额 ¥")
                    .font(.caption)
                    .foregroundColor(.secondary)
                Text(meter.balanceText)
                    .font(.system(size: 26, weight: .bold, design: .rounded))
                Spacer(minLength: 0)
            }
            HStack(spacing: 10) {
                statChip(title: "今日", value: WanxiaoFormat.usage(meter.todayUse) + " " + meter.unit)
                statChip(title: "累计", value: WanxiaoFormat.usage(meter.totalUse) + " " + meter.unit)
                statChip(title: "单价", value: meter.priceText + " 元")
            }
            if !meter.status.isEmpty {
                Text(meter.status)
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
            if !meter.week.isEmpty {
                weekBars(meter.week)
            }
        }
        .card()
    }

    /// 近 7 天用量柱状图（纯 SwiftUI 实现，不引 Charts）。
    private func weekBars(_ days: [WanxiaoMeterDay]) -> some View {
        let recent: [WanxiaoMeterDay] = Array(days.suffix(7))
        var peak: Double = 0
        for day in recent where day.use > peak {
            peak = day.use
        }
        if peak <= 0 {
            peak = 1
        }
        return VStack(alignment: .leading, spacing: 4) {
            Text("近 7 天")
                .font(.caption2)
                .foregroundColor(.secondary)
            HStack(alignment: .bottom, spacing: 6) {
                ForEach(recent) { day in
                    VStack(spacing: 3) {
                        RoundedRectangle(cornerRadius: 3, style: .continuous)
                            .fill(Color.ptuGreen.opacity(0.75))
                            .frame(height: 6 + 34 * CGFloat(max(0, day.use) / peak))
                        Text(shortDate(day.date))
                            .font(.system(size: 8))
                            .foregroundColor(.secondary)
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .frame(height: 56, alignment: .bottom)
        }
    }

    /// 本月用电明细（带近 7 天柱状）。
    @ViewBuilder
    private func useChart(_ month: WanxiaoUseMonth) -> some View {
        let recent: [WanxiaoMeterDay] = month.days.prefix(7).map { (day: WanxiaoUseDay) -> WanxiaoMeterDay in
            WanxiaoMeterDay(date: day.date, use: day.use)
        }
        if !recent.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text(month.month.isEmpty ? "用电明细" : month.month + " 用电明细")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(.secondary)
                Text("本月合计 " + WanxiaoFormat.usage(month.monthUse) + " kWh")
                    .font(.subheadline.weight(.semibold))
                weekBars(recent)
            }
            .card()
        }
    }

    private func rechargeCard(_ month: WanxiaoRechargeMonth) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text((month.month.isEmpty ? "最近充值" : month.month + " 充值") +
                 " · 合计 ¥" + WanxiaoFormat.yuan(month.totalFare))
                .font(.caption.weight(.semibold))
                .foregroundColor(.secondary)
            ForEach(overlayItems(month.items)) { item in
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.name.isEmpty ? (item.kind == 0 ? "电费充值" : "水费充值") : item.name)
                            .font(.subheadline)
                        Text(item.time)
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                    Spacer(minLength: 8)
                    Text("¥ " + item.amountText)
                        .font(.subheadline.weight(.semibold))
                }
                .padding(.vertical, 3)
            }
        }
        .card()
    }

    /// 只取前 5 条（显式数组，避免 ForEach 里直接用 slice）。
    private func overlayItems(_ items: [WanxiaoRechargeItem]) -> [WanxiaoRechargeItem] {
        if items.count <= 5 { return items }
        return Array(items.prefix(5))
    }

    // MARK: - 网费

    private var netFeeSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            sectionHeader(title: "网费",
                          subtitle: "",
                          icon: "wifi.router.fill",
                          color: .ptuSky,
                          busy: service.isRefreshingNetFee) {
                Task { await service.refreshNetFee() }
            }
            switch service.netFee.state {
            case .unsupported, .idle:
                FeatureNoticeCard(icon: "info.circle.fill",
                                  title: "暂不支持查询宿舍网费",
                                  message: service.netFee.message.isEmpty
                                    ? "莆田学院暂未向完美校园开放网费查询接口。可前往校园网自助服务或在本应用的「校园网」页认证后查看套餐。"
                                    : service.netFee.message,
                                  tint: .ptuSky)
            case .failed:
                FeatureNoticeCard(icon: "exclamationmark.triangle.fill",
                                  title: "网费查询失败",
                                  message: service.netFee.message.isEmpty ? "请稍后重试" : service.netFee.message,
                                  tint: .ptuRed)
            case .ok:
                VStack(alignment: .leading, spacing: 10) {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        Text("¥")
                            .font(.title3.weight(.semibold))
                            .foregroundColor(.ptuSky)
                        Text(service.netFee.balanceText.isEmpty
                             ? WanxiaoFormat.yuan(service.netFee.balance)
                             : service.netFee.balanceText)
                            .font(.system(size: 30, weight: .bold, design: .rounded))
                    }
                    ServiceInfoRow(label: "账号", value: service.netFee.account)
                    ServiceInfoRow(label: "套餐", value: service.netFee.planName)
                    ServiceInfoRow(label: "到期", value: service.netFee.expireDate)
                }
                .card()
            }
        }
    }

    // MARK: - 小组件

    private func sectionHeader(title: String,
                               subtitle: String,
                               icon: String,
                               color: Color,
                               busy: Bool,
                               action: @escaping () -> Void) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon)
                .font(.system(size: 13, weight: .semibold))
                .foregroundColor(color)
            Text(title)
                .font(.subheadline.weight(.semibold))
            if busy {
                ProgressView().scaleEffect(0.7)
            }
            Spacer(minLength: 6)
            if !subtitle.isEmpty {
                Text(subtitle)
                    .font(.caption2)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
            }
            Button(action: action) {
                Image(systemName: "arrow.clockwise")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(color)
                    .padding(6)
                    .background(color.opacity(0.12))
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .disabled(busy)
        }
        .padding(.horizontal, 4)
        .padding(.top, 4)
    }

    private func statChip(title: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(title)
                .font(.system(size: 9))
                .foregroundColor(.secondary)
            Text(value)
                .font(.caption.weight(.semibold))
                .lineLimit(1)
                .minimumScaleFactor(0.7)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 5)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.subtle)
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
    }

    private func messageBanner(text: String,
                               icon: String,
                               tint: Color,
                               onClose: @escaping () -> Void) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: icon)
                .font(.system(size: 13, weight: .semibold))
                .foregroundColor(tint)
            Text(text)
                .font(.caption)
                .foregroundColor(.primary)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 4)
            Button(action: onClose) {
                Image(systemName: "xmark")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundColor(.secondary)
            }
            .buttonStyle(.plain)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(tint.opacity(0.10))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    /// "2026-01-01" / "20260101" → "01-01"。
    private func shortDate(_ text: String) -> String {
        let digits: [Character] = Array(text)
        if digits.count >= 10 {
            let start: Int = digits.count - 5
            return String(digits[start..<digits.count])
        }
        if text.contains("-") {
            let parts: [String] = text.components(separatedBy: "-")
            if parts.count >= 3 {
                return parts[1] + "-" + parts[2]
            }
        }
        return text
    }
}

// MARK: - 登录表单

struct WanxiaoLoginForm: View {

    @ObservedObject var service: WanxiaoService

    /// 是否在表单下方显示能力说明（WanxiaoView 未登录时置 true）。
    var showIntroAfter: Bool = false

    @State private var mode: WanxiaoLoginMode = .password
    @State private var account: String = ""
    @State private var password: String = ""
    @State private var mobile: String = ""
    @State private var smsCode: String = ""
    @State private var remember: Bool = false
    @State private var countdown: Int = 0
    @State private var timer: Timer?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            formCard
            if showIntroAfter {
                introCard
            }
        }
    }

    /// 登录表单本体。
    private var formCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Picker("登录方式", selection: $mode) {
                ForEach(WanxiaoLoginMode.allCases) { item in
                    Text(item.title).tag(item)
                }
            }
            .pickerStyle(.segmented)

            if mode == .password {
                field(title: "学号 / 工号",
                      text: $account,
                      placeholder: "完美校园登录账号",
                      keyboard: .asciiCapable)
                secureField(title: "密码", text: $password, placeholder: "登录密码")
                Toggle(isOn: $remember) {
                    Text("记住密码（存本机钥匙串）")
                        .font(.caption)
                }
                .toggleStyle(SwitchToggleStyle(tint: .ptuOrange))
            } else {
                field(title: "手机号",
                      text: $mobile,
                      placeholder: "完美校园绑定的手机号",
                      keyboard: .numberPad)
                HStack(spacing: 8) {
                    field(title: "验证码", text: $smsCode, placeholder: "短信验证码", keyboard: .numberPad)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(" ")
                            .font(.caption)
                        Button {
                            Task { await sendCode() }
                        } label: {
                            Text(countdown > 0 ? String(countdown) + "s" : "获取验证码")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 9)
                                .background(canSendCode ? Color.ptuOrange : Color.gray.opacity(0.5))
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        }
                        .buttonStyle(.plain)
                        .disabled(!canSendCode)
                    }
                }
            }

            Button {
                Task { await submit() }
            } label: {
                HStack(spacing: 6) {
                    if service.isLoggingIn {
                        ProgressView()
                            .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            .scaleEffect(0.8)
                    }
                    Text(service.isLoggingIn ? "登录中…" : "登录完美校园")
                        .font(.subheadline.weight(.semibold))
                }
                .foregroundColor(.white)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 12)
                .background(canSubmit ? Color.ptuOrange : Color.gray.opacity(0.45))
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
            .buttonStyle(.plain)
            .disabled(!canSubmit)

            Text("账号密码仅用于登录完美校园服务端，保存在本机钥匙串，不会上传到其他服务器。")
                .font(.caption2)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .onAppear {
            if account.isEmpty {
                account = service.savedAccount
            }
            if password.isEmpty && service.rememberPassword {
                password = service.savedPassword
            }
            remember = service.rememberPassword
        }
        .onDisappear {
            stopTimer()
        }
    }

    /// 未登录时的能力说明。
    private var introCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("支持的查询")
                .font(.subheadline.weight(.semibold))
            bullet("一卡通余额与最近 20 笔交易流水")
            bullet("宿舍电表/水表的余额、今日与累计用量、近 7 天曲线")
            bullet("电费充值记录与本月用电明细")
            Text("账号密码只保存在本机钥匙串；本模块不包含二维码/动态码（TOTP）与 NFC 功能。")
                .font(.caption2)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 2)
        }
        .card()
    }

    private func bullet(_ text: String) -> some View {
        HStack(alignment: .top, spacing: 6) {
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 11))
                .foregroundColor(.ptuGreen)
                .padding(.top, 3)
            Text(text)
                .font(.caption)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
    }

    private var canSubmit: Bool {
        if service.isLoggingIn { return false }
        if mode == .password {
            return !account.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !password.isEmpty
        }
        return !mobile.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
            !smsCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var canSendCode: Bool {
        if service.isSendingSms { return false }
        if countdown > 0 { return false }
        return mobile.trimmingCharacters(in: .whitespacesAndNewlines).count >= 6
    }

    private func submit() async {
        service.rememberPassword = remember
        if mode == .password {
            await service.login(account: account, password: password)
        } else {
            await service.loginSms(mobile: mobile, code: smsCode)
        }
        if service.isLoggedIn {
            smsCode = ""
        }
    }

    private func sendCode() async {
        let ok: Bool = await service.sendSmsCode(mobile: mobile)
        if ok {
            startCountdown()
        }
    }

    private func startCountdown() {
        stopTimer()
        countdown = 60
        timer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { _ in
            Task { @MainActor in
                if countdown > 0 {
                    countdown -= 1
                } else {
                    stopTimer()
                }
            }
        }
    }

    private func stopTimer() {
        timer?.invalidate()
        timer = nil
    }

    private func field(title: String,
                       text: Binding<String>,
                       placeholder: String,
                       keyboard: UIKeyboardType) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundColor(.secondary)
            TextField(placeholder, text: text)
                .textFieldStyle(.plain)
                .keyboardType(keyboard)
                .autocapitalization(.none)
                .disableAutocorrection(true)
                .padding(.horizontal, 10)
                .padding(.vertical, 9)
                .background(AppTheme.subtle)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
    }

    private func secureField(title: String,
                             text: Binding<String>,
                             placeholder: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundColor(.secondary)
            SecureField(placeholder, text: text)
                .textFieldStyle(.plain)
                .padding(.horizontal, 10)
                .padding(.vertical, 9)
                .background(AppTheme.subtle)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
    }
}
