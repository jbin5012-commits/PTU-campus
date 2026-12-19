import Foundation
import Shared

// MARK: - 快递100 network layer (iOS)
//
// Two entry points, matching the Android ParcelTracker / Kd100Client split:
//  - official: POST https://poll.kuaidi100.com/poll/query.do  (needs the user's
//    own 授权码 customer + 密钥 key; no key is bundled with the app)
//  - public:   GET  https://www.kuaidi100.com/query?type=..&postid=..
//  - detect:   GET  https://www.kuaidi100.com/autonumber/autoComNum
//
// All parsing is reused from the shared Kotlin module (Kd100Parser) so the
// iOS and Android results agree. URLSession + async/await only.

enum ParcelApiError: Error {
    case badUrl(String)
    case http(Int, String)
    case transport(String)
    case emptyBody

    /// 文案（供界面直接展示）。
    func text() -> String {
        switch self {
        case .badUrl(let value):
            return "请求地址无效：" + value
        case .http(let code, let body):
            if body.isEmpty {
                return "物流接口返回 HTTP " + String(code)
            }
            return "物流接口返回 HTTP " + String(code) + "：" + String(body.prefix(60))
        case .transport(let value):
            return "网络请求失败：" + value
        case .emptyBody:
            return "物流接口返回空内容"
        }
    }
}

/// 一次「查询 TXT」的最终形态：先用官方（如配置了 key），失败退回公开查询。
struct ParcelQueryOutcome {
    let result: ParcelTrackResult
    let carriers: [ParcelCarrierOption]
    let via: String
    let note: String
}

final class ParcelTrackService {

    static let shared: ParcelTrackService = ParcelTrackService()

    private let session: URLSession
    private let userAgent: String = "PTUCampus-iOS/1.6 Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"
    private let referer: String = "https://www.kuaidi100.com/"

    init() {
        let configuration: URLSessionConfiguration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 15
        configuration.timeoutIntervalForResource = 25
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.httpShouldSetCookies = false
        self.session = URLSession(configuration: configuration)
    }

    // MARK: - Public API

    /// 自动识别快递公司（按单号）。失败返回空数组，不抛错。
    func detectCarriers(number: String) async -> [ParcelCarrierOption] {
        let trimmed: String = number.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.count < 8 {
            return []
        }
        let urlText: String = "https://www.kuaidi100.com/autonumber/autoComNum?resultv2=1&text=" + ParcelShared.encode(trimmed)
        do {
            let body: String = try await get(urlText)
            var out: [ParcelCarrierOption] = []
            for carrier: KdCarrier in Kd100Parser.shared.parseAuto(json: body) {
                out.append(ParcelCarrierOption(code: carrier.code, name: carrier.name))
            }
            return out
        } catch {
            return []
        }
    }

    /// 查询轨迹：company 为空时先自动识别；已配置官方 key 时优先官方，失败退回公开查询。
    func track(number: String, company: String = "", phone: String = "", key: String = "", customer: String = "", knownCarriers: [ParcelCarrierOption] = []) async -> ParcelQueryOutcome {
        let trimmed: String = number.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.count < 8 {
            let failure: ParcelTrackResult = ParcelTrackResult.failure(
                number: trimmed, comCode: company, message: "单号长度不足 8 位，请检查后重试", via: "none"
            )
            return ParcelQueryOutcome(result: failure, carriers: [], via: "none", note: "")
        }
        var carriers: [ParcelCarrierOption] = knownCarriers
        if carriers.isEmpty {
            carriers = await detectCarriers(number: trimmed)
        }
        var code: String = company.trimmingCharacters(in: .whitespacesAndNewlines)
        if code.isEmpty, let first: ParcelCarrierOption = carriers.first {
            code = first.code
        }
        if code.isEmpty {
            let failure: ParcelTrackResult = ParcelTrackResult.failure(
                number: trimmed, comCode: "", message: "无法识别快递公司，请手动选择后重试", via: "none"
            )
            return ParcelQueryOutcome(result: failure, carriers: carriers, via: "none", note: "")
        }

        let keyText: String = key.trimmingCharacters(in: .whitespacesAndNewlines)
        let customerText: String = customer.trimmingCharacters(in: .whitespacesAndNewlines)
        var note: String = ""
        if ParcelShared.isKeyReady(key: keyText, customer: customerText) {
            do {
                let result: ParcelTrackResult = try await officialQuery(number: trimmed, company: code, phone: phone, key: keyText, customer: customerText)
                if result.ok {
                    return ParcelQueryOutcome(result: result, carriers: carriers, via: "official", note: "")
                }
                note = "官方接口没查到：" + result.message + "，已自动改用公开查询。"
            } catch {
                note = "官方接口请求失败，已自动改用公开查询。"
            }
        } else if !keyText.isEmpty || !customerText.isEmpty {
            note = "快递100 官方接口的 key / customer 没有配齐，本次使用公开查询。"
        }

        do {
            let result: ParcelTrackResult = try await publicQuery(number: trimmed, company: code, phone: phone)
            return ParcelQueryOutcome(result: result, carriers: carriers, via: "public", note: note)
        } catch let error as ParcelApiError {
            let failure: ParcelTrackResult = ParcelTrackResult.failure(
                number: trimmed, comCode: code, message: error.text(), via: "public"
            )
            return ParcelQueryOutcome(result: failure, carriers: carriers, via: "public", note: note)
        } catch {
            let failure: ParcelTrackResult = ParcelTrackResult.failure(
                number: trimmed, comCode: code, message: "查询失败：" + error.localizedDescription, via: "public"
            )
            return ParcelQueryOutcome(result: failure, carriers: carriers, via: "public", note: note)
        }
    }

    // MARK: - Official (key + customer + MD5 sign)

    func officialQuery(number: String, company: String, phone: String, key: String, customer: String) async throws -> ParcelTrackResult {
        let param: String = officialParamJson(company: company, number: number, phone: phone)
        let sign: String = ParcelShared.officialSign(param: param, key: key, customer: customer)
        let form: String = "customer=" + ParcelShared.encode(customer)
            + "&sign=" + ParcelShared.encode(sign)
            + "&param=" + ParcelShared.encode(param)
        let body: String = try await post("https://poll.kuaidi100.com/poll/query.do", form: form)
        return ParcelTrackResult(kotlin: Kd100Parser.shared.parseQuery(json: body, number: number), via: "official")
    }

    /// {"com":"..","num":"..","phone":"..","resultv2":"4"} — 字段顺序固定，签名依赖它。
    func officialParamJson(company: String, number: String, phone: String) -> String {
        var parts: [String] = []
        parts.append("\"com\":" + ParcelShared.quote(company.trimmingCharacters(in: .whitespacesAndNewlines)))
        parts.append("\"num\":" + ParcelShared.quote(number.trimmingCharacters(in: .whitespacesAndNewlines)))
        let phoneText: String = phone.trimmingCharacters(in: .whitespacesAndNewlines)
        if !phoneText.isEmpty {
            parts.append("\"phone\":" + ParcelShared.quote(phoneText))
        }
        parts.append("\"resultv2\":\"4\"")
        return "{" + parts.joined(separator: ",") + "}"
    }

    // MARK: - Public (no key)

    func publicQuery(number: String, company: String, phone: String) async throws -> ParcelTrackResult {
        var urlText: String = "https://www.kuaidi100.com/query?type=" + ParcelShared.encode(company.trimmingCharacters(in: .whitespacesAndNewlines))
        urlText += "&postid=" + ParcelShared.encode(number.trimmingCharacters(in: .whitespacesAndNewlines))
        urlText += "&resultv2=1&temp=" + ParcelShared.cacheBuster()
        let phoneText: String = phone.trimmingCharacters(in: .whitespacesAndNewlines)
        if !phoneText.isEmpty {
            urlText += "&phone=" + ParcelShared.encode(phoneText)
        }
        let body: String = try await get(urlText)
        return ParcelTrackResult(kotlin: Kd100Parser.shared.parseQuery(json: body, number: number), via: "public")
    }

    // MARK: - Transport

    private func request(for text: String) throws -> URLRequest {
        guard let url: URL = URL(string: text) else {
            throw ParcelApiError.badUrl(text)
        }
        var request: URLRequest = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(referer, forHTTPHeaderField: "Referer")
        request.setValue("application/json, text/plain, */*", forHTTPHeaderField: "Accept")
        return request
    }

    private func get(_ urlText: String) async throws -> String {
        var request: URLRequest = try request(for: urlText)
        request.httpMethod = "GET"
        return try await send(request)
    }

    private func post(_ urlText: String, form: String) async throws -> String {
        var request: URLRequest = try request(for: urlText)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded; charset=UTF-8", forHTTPHeaderField: "Content-Type")
        request.httpBody = form.data(using: .utf8)
        return try await send(request)
    }

    private func send(_ request: URLRequest) async throws -> String {
        let data: Data
        let response: URLResponse
        do {
            let pair: (Data, URLResponse) = try await session.data(for: request)
            data = pair.0
            response = pair.1
        } catch {
            throw ParcelApiError.transport(error.localizedDescription)
        }
        let http: HTTPURLResponse? = response as? HTTPURLResponse
        let code: Int = http?.statusCode ?? 0
        let text: String = String(data: data, encoding: .utf8) ?? ""
        if code < 200 || code > 299 {
            throw ParcelApiError.http(code, text)
        }
        if text.isEmpty {
            throw ParcelApiError.emptyBody
        }
        return text
    }
}
