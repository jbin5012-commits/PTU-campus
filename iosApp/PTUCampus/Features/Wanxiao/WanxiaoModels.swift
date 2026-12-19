//
//  WanxiaoModels.swift
//  PTUCampus
//
//  完美校园（Wanxiao）模块用到的数据模型、错误类型与数值格式化。
//  （文件原名 WanxiaoModels.swift；工作区里曾显示为 WanxiaoModels，
//   若两份同时存在会被 XcodeGen 通配收集造成重复定义，只保留本文件。）
//
//  设计说明：
//  - 网络响应结构不稳定，统一走 WanxiaoJSON 宽松解析（不用 Codable 解远程数据），
//    这几个 struct 的 Codable 只用于本地缓存落盘。
//  - 金额：服务端有时给 "12.34"，有时给 12.34，有时（一卡通老接口）给分；
//    WanxiaoProtocol.parseFare 做兜底，展示统一用 WanxiaoFormat。
//

import Foundation

// MARK: - 错误

/// 完美校园整块统一的错误分类；界面按 kind 决定提示语气，按 message 显示细节。
enum WanxiaoErrorKind: String, Codable {
    /// 参数缺失（账号/密码/手机号为空等）。
    case input
    /// 响应结构不符合预期，通常是接口改版。
    case protocolBroken = "protocol"
    /// 服务端业务失败（result_ = false / code_ != 0 / _result != 1）。
    case business
    /// 登录态失效，需要重新登录。
    case auth
    /// 网络层失败（连接、超时、HTTP 非 2xx）。
    case network
}

struct WanxiaoError: Error, LocalizedError, Equatable {
    let kind: WanxiaoErrorKind
    let message: String
    var code: String = ""

    var errorDescription: String? { return message }

    static func input(_ message: String) -> WanxiaoError {
        return WanxiaoError(kind: .input, message: message)
    }

    static func protocolBroken(_ message: String) -> WanxiaoError {
        return WanxiaoError(kind: .protocolBroken, message: message)
    }

    static func business(_ message: String, code: String = "") -> WanxiaoError {
        return WanxiaoError(kind: .business, message: message, code: code)
    }

    static func auth(_ message: String) -> WanxiaoError {
        return WanxiaoError(kind: .auth, message: message)
    }

    static func network(_ message: String) -> WanxiaoError {
        return WanxiaoError(kind: .network, message: message)
    }

    /// 会话失效类错误：服务层收到后应清掉本地会话。
    var shouldDropSession: Bool {
        return kind == .auth
    }
}

// MARK: - 会话

/// 登录成功后持久化的会话（Keychain 存整段 JSON；token 即服务端的 session）。
struct WanxiaoSession: Codable, Equatable {
    var token: String
    var account: String
    var outId: String
    var displayName: String
    var school: String
    var updatedAt: Date

    static func empty() -> WanxiaoSession {
        return WanxiaoSession(token: "",
                              account: "",
                              outId: "",
                              displayName: "",
                              school: "",
                              updatedAt: Date(timeIntervalSince1970: 0))
    }

    var isLoggedIn: Bool { return !token.isEmpty }

    /// 水电/一卡通要的 outid；没拿到就退回登录账号。
    var outIdOrAccount: String { return outId.isEmpty ? account : outId }

    /// 列表/卡片标题：姓名优先，其次账号。
    var title: String {
        if !displayName.isEmpty { return displayName }
        if !account.isEmpty { return account }
        return "完美校园"
    }
}

/// 登录方式：密码（学号/工号体系）与短信（手机号 + 验证码）。二维码/TOTP 不在移植范围。
enum WanxiaoLoginMode: String, CaseIterable, Identifiable {
    case password
    case sms

    var id: String { return rawValue }

    var title: String {
        switch self {
        case .password: return "账号密码"
        case .sms: return "短信验证码"
        }
    }
}

// MARK: - 一卡通

/// 一卡通卡片（XYT/YKT XYK_BASE_INFO）。
struct WanxiaoCard: Codable, Equatable {
    /// 服务端原串（保留其小数位）；nil 表示接口没给，界面按数值格式化兜底。
    var mainFareText: String?
    var subsidyFareText: String?
    var mainFare: Double
    var subsidyFare: Double
    var outId: String
    var dpCode: String
    var status: String
    var holder: String
    var school: String
    var updatedAt: Date

    static func empty() -> WanxiaoCard {
        return WanxiaoCard(mainFareText: nil,
                           subsidyFareText: nil,
                           mainFare: 0,
                           subsidyFare: 0,
                           outId: "",
                           dpCode: "",
                           status: "",
                           holder: "",
                           school: "",
                           updatedAt: Date(timeIntervalSince1970: 0))
    }

    var total: Double { return mainFare + subsidyFare }

    /// status == "3" 视为冻结/停用；余额与卡号都空也认为没绑卡。
    var available: Bool {
        if status == "3" { return false }
        if total == 0 && outId.isEmpty { return false }
        return true
    }

    var isFrozen: Bool { return status == "3" }

    /// 展示用：服务端原串优先（保留其小数位），否则按数值格式化成两位小数。
    var mainFareDisplay: String {
        if let text = mainFareText, WanxiaoProtocol.isPlainDecimal(text) {
            return text
        }
        return WanxiaoFormat.yuan(mainFare)
    }

    var subsidyDisplay: String {
        if let text = subsidyFareText, WanxiaoProtocol.isPlainDecimal(text) {
            return text
        }
        return WanxiaoFormat.yuan(subsidyFare)
    }

    var totalDisplay: String { return WanxiaoFormat.yuan(total) }
}

/// 一卡通流水（XYK_TRADE_DETAIL 的 body 数组一项）。
struct WanxiaoTrade: Codable, Identifiable, Equatable {
    var id: String
    var time: String
    var name: String
    var amount: Double
    var income: Bool
    var channel: String
    var balanceAfter: String
    var remark: String

    var amountText: String {
        let sign: String = income ? "+" : "-"
        return sign + WanxiaoFormat.yuan(amount)
    }
}

/// 一卡通整包（余额 + 最近流水）。
struct WanxiaoCardData: Codable, Equatable {
    var card: WanxiaoCard
    var trades: [WanxiaoTrade]
    var updatedAt: Date

    /// 流水接口失败的提示（余额可用时界面照常显示余额，只提示流水拉取失败）。
    var tradesMessage: String

    static func empty() -> WanxiaoCardData {
        return WanxiaoCardData(card: .empty(),
                               trades: [],
                               updatedAt: Date(timeIntervalSince1970: 0),
                               tradesMessage: "")
    }

    var isLoaded: Bool { return !card.outId.isEmpty || card.total != 0 || !trades.isEmpty }
}

// MARK: - 网费

/// 网费（宿舍宽带）预约/查询状态。学校没有开放网费接口时 state = .unsupported。
enum WanxiaoNetFeeState: String, Codable {
    case idle
    case ok
    /// 接口不存在 / 学校未开通。
    case unsupported
    /// 查询失败（网络/登录态）。
    case failed
}

struct WanxiaoNetFee: Codable, Equatable {
    var state: WanxiaoNetFeeState
    var balance: Double
    var balanceText: String
    var account: String
    var expireDate: String
    var planName: String
    var message: String
    var updatedAt: Date

    static func idle() -> WanxiaoNetFee {
        return WanxiaoNetFee(state: .idle,
                             balance: 0,
                             balanceText: "",
                             account: "",
                             expireDate: "",
                             planName: "",
                             message: "",
                             updatedAt: Date(timeIntervalSince1970: 0))
    }

    static func unsupported(_ message: String) -> WanxiaoNetFee {
        return WanxiaoNetFee(state: .unsupported,
                             balance: 0,
                             balanceText: "",
                             account: "",
                             expireDate: "",
                             planName: "",
                             message: message,
                             updatedAt: Date())
    }

    var hasData: Bool { return state == .ok || !balanceText.isEmpty }
}

// MARK: - 智能水电（能量）

/// 绑定房间（getbindroom）。
struct WanxiaoRoom: Codable, Equatable {
    var exists: Bool
    var roomVerify: String
    var roomFullName: String
    var accountNum: String
    /// businesstype(0 电 / 1 水) → 累计用量。
    var totalUse: [String: Double]

    static func none() -> WanxiaoRoom {
        return WanxiaoRoom(exists: false,
                           roomVerify: "",
                           roomFullName: "",
                           accountNum: "",
                           totalUse: [:])
    }

    func totalFor(kind: Int) -> Double {
        return totalUse[String(kind)] ?? 0
    }
}

struct WanxiaoMeterDay: Codable, Identifiable, Equatable {
    var date: String
    var use: Double

    var id: String { return date }
}

struct WanxiaoMeterMonth: Codable, Identifiable, Equatable {
    var month: String
    var use: Double

    var id: String { return month }
}

/// 一块表（电或水）的首页读数（h5_getstuindexpage）。
struct WanxiaoMeter: Codable, Identifiable, Equatable {
    /// 0 = 电，1 = 水。
    var kind: Int
    var name: String
    var deviceName: String
    var mac: String
    /// 服务端价格（分/kWh 或 分/吨）。
    var price: Double
    /// 剩余金额。
    var odd: Double
    var sumBuy: Double
    var sumSub: Double
    var todayUse: Double
    var totalUse: Double
    var status: String
    var week: [WanxiaoMeterDay]
    var months: [WanxiaoMeterMonth]

    var id: String { return String(kind) }

    var unit: String { return kind == 0 ? "kWh" : "吨" }

    var title: String {
        if !name.isEmpty { return name }
        return kind == 0 ? "智能电表" : "智能水表"
    }

    var balanceText: String { return WanxiaoFormat.yuan(odd) }

    /// 电价（元/kWh）；服务端 price 单位是分。
    var priceText: String {
        return WanxiaoFormat.decimal(WanxiaoProtocol.priceToYuan(price), digits: 3)
    }

    var online: Bool {
        let lowered: String = status.lowercased()
        if lowered.isEmpty { return true }
        return lowered.contains("在线") || lowered.contains("online") || lowered == "1"
    }
}

struct WanxiaoRechargeItem: Codable, Identifiable, Equatable {
    var time: String
    var name: String
    var kind: Int
    var quantity: Double
    var fare: Double
    var orderId: String
    var chargeType: Int

    var id: String { return orderId.isEmpty ? time + "#" + name : orderId }

    var amountText: String { return WanxiaoFormat.yuan(fare) }
}

struct WanxiaoRechargeMonth: Codable, Identifiable, Equatable {
    var month: String
    var totalFare: Double
    var totalQuantity: Double
    var items: [WanxiaoRechargeItem]

    var id: String { return month }
}

struct WanxiaoUseDay: Codable, Identifiable, Equatable {
    var date: String
    var use: Double
    var firstCollect: String
    var lastCollect: String

    var id: String { return date }
}

struct WanxiaoUseMonth: Codable, Identifiable, Equatable {
    var month: String
    var kind: Int
    var monthUse: Double
    var days: [WanxiaoUseDay]

    var id: String { return month + "#" + String(kind) }
}

/// 智能水电整包（登出时清空）。
struct WanxiaoEnergy: Codable, Equatable {
    var updatedAt: Date
    var room: WanxiaoRoom
    var meters: [WanxiaoMeter]
    var recharge: [WanxiaoRechargeMonth]
    var useMonths: [WanxiaoUseMonth]
    /// 非致命提示（例如充值记录接口失败）。
    var message: String

    static func empty() -> WanxiaoEnergy {
        return WanxiaoEnergy(updatedAt: Date(timeIntervalSince1970: 0),
                             room: .none(),
                             meters: [],
                             recharge: [],
                             useMonths: [],
                             message: "")
    }

    var isLoaded: Bool { return !meters.isEmpty }

    func meter(kind: Int) -> WanxiaoMeter? {
        return meters.first { $0.kind == kind }
    }

    func useMonth(kind: Int) -> WanxiaoUseMonth? {
        return useMonths.first { $0.kind == kind }
    }

    /// 最近一个月充值记录（充值接口按月倒序返回）。
    var latestRecharge: WanxiaoRechargeMonth? {
        return recharge.first
    }
}

// MARK: - 网络结果封装

/// 所有对外请求的统一返回值：成功=数据，失败=带分类的错误。
enum WanxiaoResult<Value> {
    case success(Value)
    case failure(WanxiaoError)

    var value: Value? {
        if case let .success(v) = self { return v }
        return nil
    }

    var error: WanxiaoError? {
        if case let .failure(e) = self { return e }
        return nil
    }

    var isSuccess: Bool {
        if case .success = self { return true }
        return false
    }
}

// MARK: - 数值格式化

/// 全模块统一的金额/数值文本格式（手写，避免 locale / varargs 格式歧义）。
/// - `yuan(12.3)` → "12.30"
/// - `decimal(0.533, digits: 3)` → "0.533"
enum WanxiaoFormat {

    /// 保留 digits 位小数的定点串；负数保留符号。
    static func decimal(_ value: Double, digits: Int) -> String {
        if value.isNaN || value.isInfinite { return "0" }
        let places: Int = max(0, min(6, digits))
        var scale: Double = 1
        var step: Int = 0
        while step < places {
            scale = scale * 10
            step += 1
        }
        let negative: Bool = value < 0
        let rounded: Double = (abs(value) * scale + 0.5).rounded(.down)
        let whole: Int64 = Int64(min(rounded, 9.0e18))
        var text: String = String(whole)
        if places > 0 {
            while text.count <= places {
                text = "0" + text
            }
            let split: Int = text.count - places
            let head: String = String(text.prefix(split))
            let tail: String = String(text.dropFirst(split))
            text = head + "." + tail
        }
        return negative ? "-" + text : text
    }

    /// 金额：两位小数。
    static func yuan(_ value: Double) -> String {
        return decimal(value, digits: 2)
    }

    /// 用量（电量 kWh / 水量吨）：两位小数。
    static func usage(_ value: Double) -> String {
        return decimal(value, digits: 2)
    }
}
