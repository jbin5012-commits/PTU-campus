//
//  WanxiaoYktClient.swift
//  PTUCampus
//
//  一卡通（校园卡）余额与流水，对应 Android `net/YktClient.kt` / `WanxiaoClient.getYkt*`。
//
//  接口：POST https://server.59wanmei.com/YKT_Interface/xyk
//        表单：method=XYK_BASE_INFO | XYK_TRADE_DETAIL、token=<session>、param=<JSON>
//  返回：{"code_":0,"body":{"_result":1,"data":{…}}}
//        - code_ 非 0 视为鉴权/业务失败；
//        - _result：1 成功，0 允许（部分学校返回 0 但 data 可用），其它视为失败。
//

import Foundation

struct WanxiaoYktClient {

    /// 拉余额 + 最近流水。余额失败直接返回错误；流水失败只记提示。
    static func load(token: String, account: String) async -> WanxiaoResult<WanxiaoCardData> {
        let tokenText: String = token.trimmingCharacters(in: .whitespacesAndNewlines)
        if tokenText.isEmpty {
            return .failure(.auth("登录态为空，请重新登录"))
        }
        var card: WanxiaoCard = WanxiaoCard.empty()
        do {
            let baseBody: [String: Any] = try await call(token: tokenText,
                                                         method: WanxiaoProtocol.yktMethodBaseInfo,
                                                         param: ["platform": "android", "type": "1"])
            card = parseBalance(baseBody, account: account)
        } catch let error as WanxiaoError {
            return .failure(error)
        } catch {
            return .failure(.network(WanxiaoHTTP.describe(error)))
        }

        var trades: [WanxiaoTrade] = []
        var note: String = ""
        do {
            let tradeBody: [String: Any] = try await call(token: tokenText,
                                                          method: WanxiaoProtocol.yktMethodTradeDetail,
                                                          param: ["type": "1", "start": "0", "rows": "20"])
            trades = parseTrades(tradeBody)
        } catch let error as WanxiaoError {
            note = "流水获取失败：" + error.message
        } catch {
            note = "流水获取失败：" + WanxiaoHTTP.describe(error)
        }
        return .success(WanxiaoCardData(card: card,
                                        trades: trades,
                                        updatedAt: Date(),
                                        tradesMessage: note))
    }

    // MARK: - 请求

    private static func call(token: String,
                             method: String,
                             param: [String: String]) async throws -> [String: Any] {
        let paramText: String = WanxiaoJSON.objectText(sortedPairs(param))
        let form: String = WanxiaoSWAE.formEncode([
            ("method", method),
            ("token", token),
            ("param", paramText),
        ])
        var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        request.url = WanxiaoProtocol.yktHost + WanxiaoProtocol.yktPath
        request.method = .post
        request.body = form
        request.followRedirects = true
        request.insecureTLS = true
        request.timeout = 20
        request.contentType = "application/x-www-form-urlencoded;charset=UTF-8"
        request.userAgent = WanxiaoProtocol.yktUserAgent
        request.headers = [
            ("Accept", "application/json, text/javascript, */*; q=0.01"),
            ("Origin", WanxiaoProtocol.yktHost),
            ("Referer", WanxiaoProtocol.yktHost + "/YKT_Interface/"),
            ("X-Requested-With", "XMLHttpRequest"),
        ]
        let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
        if !response.ok {
            throw WanxiaoError.network("一卡通服务返回异常，" + response.failureText)
        }
        let text: String = response.body.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty {
            throw WanxiaoError.protocolBroken("一卡通服务返回空响应")
        }
        // 不用 Codable：服务端 code_ 有时是数字、有时是字符串（"0"），body 有时是对象
        // 有时是 JSON 字符串，统一交给宽松解析器。
        guard let envelope: [String: Any] = WanxiaoJSON.parseObject(text) else {
            throw WanxiaoError.protocolBroken("一卡通响应无法解析：" + WanxiaoClient.snippet(text))
        }
        let codeValue: Double? = WanxiaoJSON.number(envelope["code_"])
        if let code: Double = codeValue, code != 0 {
            throw WanxiaoError.auth("一卡通鉴权失败（code_=" + String(Int(code)) + "），请重新登录完美校园")
        }
        guard let rawBody: Any = envelope["body"] else {
            throw WanxiaoError.protocolBroken("一卡通响应缺少 body")
        }
        guard let body: [String: Any] = WanxiaoJSON.asObject(rawBody) else {
            let rawText: String = WanxiaoJSON.text(rawBody) ?? ""
            throw WanxiaoError.protocolBroken("一卡通 body 不是 JSON：" + WanxiaoClient.snippet(rawText))
        }
        let code: Double = WanxiaoJSON.number(body["_result"]) ?? 1
        if code != 0 && code != 1 {
            let message: String = WanxiaoJSON.text(body["message"]) ?? WanxiaoJSON.text(body["msg"]) ?? "一卡通查询失败"
            throw WanxiaoError.business(message, code: String(Int(code)))
        }
        return body
    }

    /// 参数按键排序，保证待签字符串稳定（服务端对顺序敏感）。
    private static func sortedPairs(_ param: [String: String]) -> [(String, String)] {
        var keys: [String] = []
        for key in param.keys {
            keys.append(key)
        }
        keys.sort()
        var out: [(String, String)] = []
        for key in keys {
            out.append((key, param[key] ?? ""))
        }
        return out
    }

    // MARK: - 解析

    static func parseBalance(_ body: [String: Any], account: String) -> WanxiaoCard {
        let data: [String: Any] = WanxiaoJSON.asObject(body["data"]) ?? body
        let mainRaw: String = WanxiaoJSON.text(data["mainFare"]) ?? WanxiaoJSON.text(data["balance"]) ?? ""
        let subsidyRaw: String = WanxiaoJSON.text(data["subsidyFare"]) ?? WanxiaoJSON.text(data["subFare"]) ?? ""
        let mainFare: Double = WanxiaoProtocol.parseFare(mainRaw)
        let subsidyFare: Double = WanxiaoProtocol.parseFare(subsidyRaw)
        let outId: String = WanxiaoJSON.text(data["outid"]) ??
            WanxiaoJSON.text(data["outId"]) ??
            WanxiaoJSON.text(data["ecardid"]) ?? account
        let holder: String = WanxiaoJSON.text(data["name"]) ??
            WanxiaoJSON.text(data["XM"]) ??
            WanxiaoJSON.text(data["customerName"]) ?? ""
        let school: String = WanxiaoJSON.text(data["school"]) ?? WanxiaoJSON.text(data["dpName"]) ?? ""
        let status: String = WanxiaoJSON.text(data["status"]) ?? WanxiaoJSON.text(data["cardStatus"]) ?? ""
        return WanxiaoCard(mainFareText: mainRaw.isEmpty ? nil : mainRaw,
                           subsidyFareText: subsidyRaw.isEmpty ? nil : subsidyRaw,
                           mainFare: mainFare,
                           subsidyFare: subsidyFare,
                           outId: outId,
                           dpCode: WanxiaoJSON.text(data["dpcode"]) ?? WanxiaoJSON.text(data["dpCode"]) ?? "",
                           status: status,
                           holder: holder,
                           school: school,
                           updatedAt: Date())
    }

    static func parseTrades(_ body: [String: Any]) -> [WanxiaoTrade] {
        var rows: [[String: Any]] = []
        if let data: [String: Any] = WanxiaoJSON.asObject(body["data"]) {
            rows = WanxiaoJSON.objects(data["list"])
            if rows.isEmpty {
                rows = WanxiaoJSON.objects(data["rows"])
            }
        }
        if rows.isEmpty {
            rows = WanxiaoJSON.objects(body["data"])
        }
        var out: [WanxiaoTrade] = []
        var index: Int = 0
        for row in rows {
            let name: String = WanxiaoJSON.text(row["name"]) ?? WanxiaoJSON.text(row["place"]) ?? ""
            let time: String = WanxiaoJSON.text(row["time"]) ?? WanxiaoJSON.text(row["opTime"]) ?? ""
            let fareRaw: String = WanxiaoJSON.text(row["opfare"]) ??
                WanxiaoJSON.text(row["fare"]) ??
                WanxiaoJSON.text(row["amount"]) ?? ""
            let income: Bool = fareRaw.hasPrefix("+")
            let amount: Double = abs(WanxiaoProtocol.parseFare(fareRaw))
            let balance: String = WanxiaoJSON.text(row["preStore"]) ??
                WanxiaoJSON.text(row["balance"]) ??
                WanxiaoJSON.text(row["balanceAfter"]) ?? ""
            let id: String = WanxiaoJSON.text(row["id"]) ??
                WanxiaoJSON.text(row["orderId"]) ?? (time + "#" + String(index))
            index += 1
            out.append(WanxiaoTrade(id: id,
                                    time: time,
                                    name: name,
                                    amount: amount,
                                    income: income,
                                    channel: WanxiaoJSON.text(row["channel"]) ?? WanxiaoJSON.text(row["opeartype"]) ?? "",
                                    balanceAfter: balance,
                                    remark: WanxiaoJSON.text(row["remark"]) ?? WanxiaoJSON.text(row["memo"]) ?? ""))
        }
        return out
    }
}
