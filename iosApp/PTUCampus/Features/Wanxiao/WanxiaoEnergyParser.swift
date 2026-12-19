//
//  WanxiaoEnergyParser.swift
//  PTUCampus
//
//  智能水电各个 cmd 的响应解析（纯字符串 → 模型），对应 Android `net/WanxiaoEnergyParser.kt`。
//
//  统一信封：
//    {"result_":true,"message_":"…","body":{…}}              ← 明文
//    {"result_":true,"body":"<加密或明文的 JSON 对象串>"}      ← 常见
//  失败判定只认 result_ / _result（body 里的 result 只在存在且非 "0" 时算错），
//  因为成功时 body.message 经常是“操作成功”这类文本。
//

import Foundation

enum WanxiaoEnergyParser {

    // MARK: - 信封

    static func envelope(_ text: String) -> [String: Any]? {
        return WanxiaoJSON.parseObject(text)
    }

    /// 检查外层 result_；失败时抛出带服务端 message 的 WanxiaoError。
    static func checkEnvelope(_ text: String) throws -> [String: Any] {
        guard let root: [String: Any] = envelope(text) else {
            throw WanxiaoError.protocolBroken("水电响应无法解析：" + WanxiaoClient.snippet(text))
        }
        if let flag: Bool = WanxiaoJSON.bool(root["result_"]), flag == false {
            let message: String = WanxiaoJSON.text(root["message_"]) ?? WanxiaoJSON.text(root["message"]) ?? "水电接口返回失败"
            throw WanxiaoError.business(message, code: WanxiaoJSON.text(root["code_"]) ?? "")
        }
        if let flag: Bool = WanxiaoJSON.bool(root["result"]), flag == false {
            let message: String = WanxiaoJSON.text(root["message_"]) ?? WanxiaoJSON.text(root["message"]) ?? "水电接口返回失败"
            throw WanxiaoError.business(message)
        }
        return root
    }

    /// 取 body 对象；body 可能是对象、JSON 字符串或加密信封。
    static func body(_ root: [String: Any]) throws -> [String: Any] {
        guard let raw: Any = root["body"] else {
            throw WanxiaoError.protocolBroken("水电响应缺少 body")
        }
        if let object: [String: Any] = WanxiaoJSON.asObject(raw) {
            try checkBodyResult(object)
            return object
        }
        if let text: String = raw as? String {
            guard let plain: String = WanxiaoSWAE.decryptEnvelope(text) else {
                throw WanxiaoError.protocolBroken("水电 body 解密失败")
            }
            guard let object: [String: Any] = WanxiaoJSON.parseObject(plain) else {
                throw WanxiaoError.protocolBroken("水电 body 不是 JSON：" + WanxiaoClient.snippet(plain))
            }
            try checkBodyResult(object)
            return object
        }
        throw WanxiaoError.protocolBroken("水电 body 类型异常")
    }

    private static func checkBodyResult(_ object: [String: Any]) throws {
        guard WanxiaoJSON.has(object, "result") || WanxiaoJSON.has(object, "_result") else { return }
        let flag: String = WanxiaoJSON.text(object["result"]) ?? WanxiaoJSON.text(object["_result"]) ?? ""
        if flag.isEmpty || flag == "0" { return }
        let message: String = WanxiaoJSON.text(object["message"]) ?? WanxiaoJSON.text(object["msg"]) ?? "水电接口返回失败（" + flag + "）"
        throw WanxiaoError.business(message)
    }

    /// 一次性把响应文本解到 body。
    static func parseBody(_ text: String) throws -> [String: Any] {
        let root: [String: Any] = try checkEnvelope(text)
        return try body(root)
    }

    // MARK: - getbindroom

    static func parseBindRoom(_ body: [String: Any]) -> WanxiaoRoom {
        let detail: [String: Any]? = WanxiaoJSON.asObject(body["detail"])
        let flag: String = WanxiaoJSON.text(body["existflag"]) ?? WanxiaoJSON.text(detail?["existflag"]) ?? ""
        var totals: [String: Double] = [:]
        let list: [[String: Any]] = WanxiaoJSON.objects(body["detaillist"] ?? detail?["detaillist"])
        for item in list {
            let typeText: String = WanxiaoJSON.text(item["businesstype"]) ?? ""
            let kind: Int = typeText == "1" || typeText == "512" ? 1 : 0
            let use: Double = WanxiaoJSON.number(item["use"]) ?? 0
            totals[String(kind)] = (totals[String(kind)] ?? 0) + use
        }
        let roomVerify: String = WanxiaoJSON.text(body["roomverify"]) ?? WanxiaoJSON.text(detail?["roomverify"]) ?? ""
        let roomName: String = WanxiaoJSON.text(body["roomfullname"]) ?? WanxiaoJSON.text(detail?["roomfullname"]) ?? ""
        let accountNum: String = WanxiaoJSON.text(body["account_num"]) ??
            WanxiaoJSON.text(body["accountnum"]) ??
            WanxiaoJSON.text(detail?["account_num"]) ?? ""
        return WanxiaoRoom(exists: flag == "1" || !roomVerify.isEmpty,
                           roomVerify: roomVerify,
                           roomFullName: roomName,
                           accountNum: accountNum,
                           totalUse: totals)
    }

    // MARK: - h5_getstuindexpage

    static func parseIndex(_ body: [String: Any]) -> [WanxiaoMeter] {
        let rooms: [[String: Any]] = meterRooms(body)
        var meters: [WanxiaoMeter] = []
        for room in rooms {
            if let meter: WanxiaoMeter = parseMeter(room) {
                meters.append(meter)
            }
        }
        // 电在前、水在后，保证界面顺序稳定。
        meters.sort { $0.kind < $1.kind }
        return meters
    }

    /// 首页接口有的版本是 {"room":[表…]}，有的直接是 {"accode":…, …}（单表）。
    private static func meterRooms(_ body: [String: Any]) -> [[String: Any]] {
        if let list: [Any] = WanxiaoJSON.asArray(body["room"]) {
            return WanxiaoJSON.objects(list)
        }
        if let list: [Any] = WanxiaoJSON.asArray(body["rooms"]) {
            return WanxiaoJSON.objects(list)
        }
        if WanxiaoJSON.has(body, "accode") || WanxiaoJSON.has(body, "odd") {
            return [body]
        }
        return [body]
    }

    private static func parseMeter(_ room: [String: Any]) -> WanxiaoMeter? {
        let accode: String = WanxiaoJSON.text(room["accode"]) ?? ""
        if accode.isEmpty && WanxiaoJSON.text(room["odd"]) == nil && WanxiaoJSON.text(room["price"]) == nil {
            return nil
        }
        // 前缀：511 = 电，512 = 水；个别接口用 businesstype。
        let kind: Int = accode.hasPrefix("512") ? 1 : 0
        var week: [WanxiaoMeterDay] = []
        for item in WanxiaoJSON.objects(room["weekuselist"]) {
            let date: String = WanxiaoJSON.text(item["date"]) ?? WanxiaoJSON.text(item["daydate"]) ?? ""
            let use: Double = WanxiaoJSON.number(item["use"]) ?? WanxiaoJSON.number(item["dayuse"]) ?? 0
            if date.isEmpty { continue }
            week.append(WanxiaoMeterDay(date: date, use: use))
        }
        var months: [WanxiaoMeterMonth] = []
        for item in WanxiaoJSON.objects(room["monthuselist"]) {
            let month: String = WanxiaoJSON.text(item["yearmonth"]) ?? WanxiaoJSON.text(item["month"]) ?? ""
            let use: Double = WanxiaoJSON.number(item["monthuse"]) ?? WanxiaoJSON.number(item["use"]) ?? 0
            if month.isEmpty { continue }
            months.append(WanxiaoMeterMonth(month: month, use: use))
        }
        var statusParts: [String] = []
        if let lineStatus: String = WanxiaoJSON.text(room["linestatus"]) { statusParts.append(lineStatus) }
        if let modemStatus: String = WanxiaoJSON.text(room["modstatus"]) { statusParts.append(modemStatus) }
        let usable: Double = WanxiaoJSON.number(room["usablemoney"]) ?? WanxiaoJSON.number(room["odd"]) ?? 0
        return WanxiaoMeter(kind: kind,
                            name: WanxiaoJSON.text(room["roomname"]) ?? WanxiaoJSON.text(room["roomfullname"]) ?? "",
                            deviceName: WanxiaoJSON.text(room["devicename"]) ?? WanxiaoJSON.text(room["mac"]) ?? "",
                            mac: WanxiaoJSON.text(room["mac"]) ?? "",
                            price: WanxiaoJSON.number(room["price"]) ?? 0,
                            odd: usable,
                            sumBuy: WanxiaoJSON.number(room["sumbuy"]) ?? 0,
                            sumSub: WanxiaoJSON.number(room["sumsub"]) ?? 0,
                            todayUse: WanxiaoJSON.number(room["todayuse"]) ?? 0,
                            totalUse: WanxiaoJSON.number(room["alluse"]) ?? WanxiaoJSON.number(room["totaluse"]) ?? 0,
                            status: statusParts.joined(separator: " · "),
                            week: week,
                            months: months)
    }

    // MARK: - h5_getrechargelist

    static func parseRecharge(_ body: [String: Any]) -> [WanxiaoRechargeMonth] {
        var months: [WanxiaoRechargeMonth] = []
        for item in WanxiaoJSON.objects(body["list"]) {
            let month: String = WanxiaoJSON.text(item["yearmonth"]) ?? ""
            var rows: [WanxiaoRechargeItem] = []
            for row in WanxiaoJSON.objects(item["dayrechargelist"]) {
                let typeText: String = WanxiaoJSON.text(row["businesstype"]) ?? ""
                let kind: Int = typeText == "1" || typeText == "512" ? 1 : 0
                rows.append(WanxiaoRechargeItem(time: WanxiaoJSON.text(row["daytime"]) ?? "",
                                                name: WanxiaoJSON.text(row["name"]) ?? "",
                                                kind: kind,
                                                quantity: WanxiaoJSON.number(row["sumbuy"]) ?? 0,
                                                fare: WanxiaoJSON.number(row["sumbuyfare"]) ?? 0,
                                                orderId: WanxiaoJSON.text(row["orderid"]) ?? "",
                                                chargeType: Int(WanxiaoJSON.number(row["chargetype"]) ?? 0)))
            }
            months.append(WanxiaoRechargeMonth(month: month,
                                               totalFare: WanxiaoJSON.number(item["monthsumbuyfare"]) ?? 0,
                                               totalQuantity: WanxiaoJSON.number(item["monthsumbuy"]) ?? 0,
                                               items: rows))
        }
        return months
    }

    // MARK: - getusedetail

    static func parseUseDetail(_ body: [String: Any], kind: Int) -> WanxiaoUseMonth {
        var days: [WanxiaoUseDay] = []
        for item in WanxiaoJSON.objects(body["dayuselist"]) {
            let date: String = WanxiaoJSON.text(item["date"]) ?? WanxiaoJSON.text(item["daydate"]) ?? ""
            if date.isEmpty { continue }
            days.append(WanxiaoUseDay(date: date,
                                      use: WanxiaoJSON.number(item["use"]) ?? 0,
                                      firstCollect: WanxiaoJSON.text(item["firstcolldate"]) ?? "",
                                      lastCollect: WanxiaoJSON.text(item["lastcolldate"]) ?? ""))
        }
        // 按日期倒序（服务端有正序有倒序）。
        days.sort { $0.date > $1.date }
        let month: String = WanxiaoJSON.text(body["yearmonth"]) ?? ""
        return WanxiaoUseMonth(month: month,
                               kind: kind,
                               monthUse: WanxiaoJSON.number(body["monthuse"]) ?? 0,
                               days: days)
    }
}
