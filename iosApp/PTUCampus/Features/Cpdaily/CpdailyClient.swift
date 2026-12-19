import Foundation
import Shared

/// 待办 / 签到接口的轻量客户端。
///
/// 对应 Android `cpdaily/CpdailyClient.kt`。Android 版带"多基址轮换 + 418 冷却"，
/// 这里保留同样的语义（候选基址、坏码冷却、请求间节流），但因为 iOS 是用户主动点击触发，
/// 轮换幅度收敛到"当前基址失败就换下一个"，冷却时间降到 60 秒（只在内存里）。
final class CpdailyClient {

    enum ClientError: LocalizedError {
        case notSignedIn
        case http(Int, String)
        case invalid(String)

        var errorDescription: String? {
            switch self {
            case .notSignedIn:
                return "登录态已失效，请重新登录"
            case .http(let code, let text):
                return "HTTP " + String(code) + (text.isEmpty ? "" : "：" + text)
            case .invalid(let text):
                return text
            }
        }
    }

    /// 候选基址：用户配置优先，其后是三个已知节点。
    private static let fallbackBases: [String] = [
        "https://counselor-cos-wecres.campusphere.net",
        "https://ptu.campusphere.net",
        "https://mycampus.campushoy.com"
    ]

    private static let apiPrefix: String = "/wec-counselor-attendance-apps/student/attendance"

    private let http: CpdailyHttp
    private var bases: [String] = []
    private var configuredBase: String = ""
    private var baseIndex: Int = 0
    private var baseCooldownUntil: [String: Date] = [:]
    private var lastRequestAt: Date = Date(timeIntervalSince1970: 0)
    private var minInterval: TimeInterval = 1.5

    init(http: CpdailyHttp, configuredBase: String) {
        self.http = http
        self.configuredBase = configuredBase
        var list: [String] = []
        let cleaned: String = CpdailyClient.normalizeBase(configuredBase)
        if !cleaned.isEmpty { list.append(cleaned) }
        for base in CpdailyClient.fallbackBases {
            if !list.contains(base) { list.append(base) }
        }
        self.bases = list
    }

    static func normalizeBase(_ text: String) -> String {
        let trimmed: String = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "" }
        var value: String = trimmed
        if !value.hasPrefix("http://") && !value.hasPrefix("https://") {
            value = "https://" + value
        }
        value = CpdailyClient.stripTrailingSlashes(value)
        return value
    }

    private static func stripTrailingSlashes(_ text: String) -> String {
        var value: String = text
        var guardCount: Int = 0
        while value.hasSuffix("/") && guardCount < 8 {
            value.removeLast()
            guardCount += 1
        }
        return value
    }

    var currentBase: String {
        if bases.isEmpty { return "" }
        let index: Int = min(max(baseIndex, 0), bases.count - 1)
        return bases[index]
    }

    var cookieCount: Int {
        http.cookieSnapshot.count
    }

    // MARK: - 节流 + 基址

    private func waitForThrottle() async {
        let now: Date = Date()
        let elapsed: TimeInterval = now.timeIntervalSince(lastRequestAt)
        if elapsed < minInterval {
            let nanos: UInt64 = UInt64((minInterval - elapsed) * 1_000_000_000)
            try? await Task.sleep(nanoseconds: nanos)
        }
        lastRequestAt = Date()
    }

    private func rotateBase() {
        guard !bases.isEmpty else { return }
        let failed: String = currentBase
        baseCooldownUntil.updateValue(Date().addingTimeInterval(60), forKey: failed)
        var next: Int = baseIndex
        var offset: Int = 1
        while offset <= bases.count {
            let candidate: Int = (baseIndex + offset) % bases.count
            let name: String = bases[candidate]
            let until: Date = baseCooldownUntil[name] ?? Date(timeIntervalSince1970: 0)
            if until <= Date() {
                next = candidate
                break
            }
            offset += 1
        }
        baseIndex = next
    }

    private func shouldRotate(status: Int) -> Bool {
        return status == 403 || status == 404 || status == 405 || status == 500
            || status == 502 || status == 503
    }

    // MARK: - 通用请求

    private func get(path: String, extraHeaders: [(String, String)] = []) async throws -> CpdailyHttp.Response {
        var attempt: Int = 0
        var lastError: Error = ClientError.invalid("请求失败")
        while attempt < max(1, bases.count) {
            attempt += 1
            await waitForThrottle()
            let url: String = currentBase + CpdailyClient.apiPrefix + path
            let request = CpdailyHttp.Request(url: url,
                                              method: "GET",
                                              headers: signedHeaders(extra: extraHeaders),
                                              followRedirects: false)
            do {
                let response: CpdailyHttp.Response = try await http.send(request)
                if shouldRotate(status: response.status) {
                    lastError = ClientError.http(response.status, CpdailyClient.shortText(response.body))
                    rotateBase()
                    continue
                }
                if response.status == 418 {
                    throw ClientError.http(418, "今日校园要求安全验证，请稍后再试")
                }
                return response
            } catch let error as CpdailyHttp.HttpError {
                lastError = error
                rotateBase()
            }
        }
        throw lastError
    }

    private func post(path: String, body: String, extraHeaders: [(String, String)] = []) async throws -> CpdailyHttp.Response {
        var attempt: Int = 0
        var lastError: Error = ClientError.invalid("请求失败")
        while attempt < max(1, bases.count) {
            attempt += 1
            await waitForThrottle()
            let url: String = currentBase + CpdailyClient.apiPrefix + path
            let request = CpdailyHttp.Request(url: url,
                                              method: "POST",
                                              body: body,
                                              contentType: "application/json;charset=UTF-8",
                                              headers: signedHeaders(extra: extraHeaders),
                                              followRedirects: false)
            do {
                let response: CpdailyHttp.Response = try await http.send(request)
                if shouldRotate(status: response.status) {
                    lastError = ClientError.http(response.status, CpdailyClient.shortText(response.body))
                    rotateBase()
                    continue
                }
                return response
            } catch let error as CpdailyHttp.HttpError {
                lastError = error
                rotateBase()
            }
        }
        throw lastError
    }

    static func shortText(_ body: String) -> String {
        let trimmed: String = body.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.count <= 180 { return trimmed }
        return String(trimmed.prefix(180)) + "…"
    }

    /// 业务请求的公共头。userId 缺省时用 cookie 里的 callerWid 兜底。
    private func signedHeaders(extra: [(String, String)]) -> [(String, String)] {
        var headers: [(String, String)] = []
        headers.append(("User-Agent", CpdailyShared.campusUserAgent))
        headers.append(("Accept", "application/json, text/plain, */*"))
        headers.append(("Accept-Language", "zh-CN,zh;q=0.9"))
        headers.append(("clientType", "cpdaily_student"))
        headers.append(("CpdailyStandAlone", "0"))
        headers.append(("extension", "1"))
        headers.append(("deviceType", "1"))
        headers.append(("sign", "1"))
        headers.append(("CpdailyClientType", "CPDAILY"))
        for (name, value) in extra {
            headers.append((name, value))
        }
        return headers
    }

    /// 校验登录态：能拿到任务列表 JSON（含 code 字段）即视为有效。
    func checkAlive(userId: String) async -> (alive: Int, message: String) {
        do {
            let response: CpdailyHttp.Response = try await get(path: "/getStuAttendacesInOneDay")
            let code: String = CpdailyShared.proto.firstStringOf(json: response.body, keys: ["code"])
            if CpdailyShared.proto.isCookieBadCode(code: code) || response.status == 401 {
                return (0, "登录态已失效")
            }
            if response.status == 200 && !code.isEmpty {
                return (1, "")
            }
            return (-1, CpdailyClient.shortText(response.body))
        } catch {
            return (-1, error.localizedDescription)
        }
    }

    // MARK: - 任务

    /// 当天的任务列表（宽表 → 待签任务）。
    func fetchTasks() async throws -> [CpdailyTaskItem] {
        let response: CpdailyHttp.Response = try await get(path: "/getStuAttendacesInOneDay")
        let code: String = CpdailyShared.proto.firstStringOf(json: response.body, keys: ["code"])
        if CpdailyShared.proto.isCookieBadCode(code: code) {
            throw ClientError.notSignedIn
        }
        if response.status != 200 {
            throw ClientError.http(response.status, CpdailyClient.shortText(response.body))
        }
        let nodes: [CpdailyTaskNode] = CpdailyShared.proto.parseTasks(responseJson: response.body)
        var items: [CpdailyTaskItem] = []
        for node in nodes {
            items.append(CpdailyTaskItem(wid: node.wid,
                                         signWid: node.signWid,
                                         name: node.taskName,
                                         bucket: node.bucket,
                                         detail: nil))
        }
        return items
    }

    /// 任务详情（围栏、时段、是否已签）。
    func fetchDetail(wid: String) async throws -> CpdailyTaskDetail? {
        let path: String = "/detailSignInstance?signInstanceWid=" + CpdailyShared.queryEncode(wid)
        let response: CpdailyHttp.Response = try await get(path: path)
        let code: String = CpdailyShared.proto.firstStringOf(json: response.body, keys: ["code"])
        if CpdailyShared.proto.isCookieBadCode(code: code) {
            throw ClientError.notSignedIn
        }
        return CpdailyShared.proto.parseDetail(responseJson: response.body)
    }

    // MARK: - 提交

    /// 提交签到。返回 (是否成功, 文案)。
    ///
    /// 步骤与 Android `CpdailyManager.submitOne` 一致：
    /// 1. 用任务详情里的围栏中心 + 抖动算出打点坐标
    /// 2. 拼 bodyString 明文（字段顺序固定）→ AES
    /// 3. 拼外层 payload（CpdailyInfo / Cpdaily-Extension 用 DES）
    /// 4. POST submitSign，按 code 判定
    func submitSign(detail: CpdailyTaskDetail, userId: String) async throws -> CpdailySubmitVerdict {
        let instanceWid: String = detail.instanceWid.isEmpty ? detail.taskName : detail.instanceWid
        let seed: Int32 = Int32.random(in: 0...2147483646)
        let placeLon: String = detail.placeLon
        let placeLat: String = detail.placeLat
        let plan: CpdailyLocationPlan? = CpdailyShared.proto.planLocation(
            placeLon: placeLon,
            placeLat: placeLat,
            placeAddress: detail.place,
            placeRadius: detail.radiusMeters,
            jitterMeters: 60.0,
            defaultLng: 119.053414,
            defaultLat: 25.512666,
            defaultAddress: "莆田学院(紫霄校区)",
            seed: seed
        )
        guard let location: CpdailyLocationPlan = plan else {
            throw ClientError.invalid("没有可用的打卡坐标，请先在设置里填写默认位置")
        }

        let model: String = CpdailyShared.campusModel
        let deviceId: String = CpdailyKeychain.deviceId
        let appVersion: String = CpdailyShared.appVersion
        let systemVersion: String = CpdailyShared.systemVersion

        let formPlain: String = CpdailyShared.proto.submitFormJson(
            longitude: location.longitude,
            latitude: location.latitude,
            position: location.address.isEmpty ? detail.place : location.address,
            photoUrl: "",
            instanceWid: instanceWid
        )
        guard let bodyCipher: String = CpdailyCryptoTool.encryptBodyString(formPlain) else {
            throw ClientError.invalid("bodyString 加密失败")
        }

        let payload: String = CpdailyShared.proto.submitPayloadJson(
            model: model,
            deviceId: deviceId,
            userId: userId,
            lon: location.longitude,
            lat: location.latitude,
            appVersion: appVersion,
            systemVersion: systemVersion,
            bodyStringCipher: bodyCipher
        )

        let devicePlain: String = CpdailyShared.proto.deviceInfoJson(
            model: model,
            deviceId: deviceId,
            userId: userId,
            lon: location.longitude,
            lat: location.latitude,
            appVersion: appVersion,
            systemVersion: systemVersion
        )
        var extra: [(String, String)] = []
        if let deviceCipher: String = CpdailyCryptoTool.encryptDeviceInfo(devicePlain) {
            extra.append(("Cpdaily-Extension", deviceCipher))
            extra.append(("CpdailyInfo", deviceCipher))
        }

        let response: CpdailyHttp.Response = try await post(path: "/submitSign", body: payload, extraHeaders: extra)
        if response.status != 200 {
            throw ClientError.http(response.status, CpdailyClient.shortText(response.body))
        }
        return CpdailyShared.proto.submitVerdict(rawBody: response.body)
    }
}
