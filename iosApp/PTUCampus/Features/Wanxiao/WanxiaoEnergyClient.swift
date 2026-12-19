//
//  WanxiaoEnergyClient.swift
//  PTUCampus
//
//  智能水电（宿舍电表/水表）客户端：H5 一次登录 + SWAE 加密调用，对应 Android
//  `net/WanxiaoEnergyClient.kt`。
//
//  会话流程：
//   1. GET  https://xqh5.17wanxiao.com/smartWaterAndElectricityService/login?outid=<学号>
//            由服务端 302 回 index.html，并在其中下发 cookie smartWaterAndElectricityToken；
//   2. POST …/SWAEEncryptServlet
//            Authorization: <token>
//            Origin/Referer: 水电域名
//            表单：jmData=…&randomStr=…&timestamp=…
//
//  Cookie 必须手动从 302 的 Set-Cookie 里取：URLSession 的 HTTPCookieStorage 在
//  302 + 跨域场景下不可靠，而且这里只需要一个 token。
//

import Foundation

struct WanxiaoEnergyClient {

    /// 会话：token + 校号（account 即 outid）。
    struct Session {
        var token: String
        var account: String
    }

    /// 登录失败时给界面看的错误（复用水电自己的分类）。
    static func login(outId: String) async -> WanxiaoResult<Session> {
        let account: String = outId.trimmingCharacters(in: .whitespacesAndNewlines)
        if account.isEmpty {
            return .failure(.input("缺少学号，无法进入水电服务"))
        }
        var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        request.url = WanxiaoProtocol.swaeLoginURL + "?outid=" + WanxiaoSWAE.percentEncode(account)
        request.method = .get
        request.followRedirects = false
        request.insecureTLS = true
        request.timeout = 20
        request.userAgent = WanxiaoProtocol.swaeUserAgent
        request.headers = [
            ("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"),
            ("Referer", WanxiaoProtocol.swaeIndexURL),
        ]
        do {
            let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
            // cookie(_:) 内部已经做了大小写不敏感匹配与兜底扫描。
            let token: String = response.cookie(WanxiaoProtocol.swaeTokenName)
            if token.isEmpty {
                if response.ok {
                    return .failure(.protocolBroken("水电服务未下发登录凭证（cookie " + WanxiaoProtocol.swaeTokenName + " 缺失）"))
                }
                return .failure(.network("水电服务登录失败，" + response.failureText))
            }
            return .success(Session(token: token, account: account))
        } catch let error as WanxiaoError {
            return .failure(error)
        } catch {
            return .failure(.network(WanxiaoHTTP.describe(error)))
        }
    }

    /// 加密调用一个 cmd，返回解析后的 body；失败抛 WanxiaoError。
    static func call(_ session: Session,
                     cmd: String,
                     extra: [(String, String)] = [],
                     date: Date = Date(),
                     random: String? = nil) async throws -> [String: Any] {
        let tokenText: String = session.token.trimmingCharacters(in: .whitespacesAndNewlines)
        if tokenText.isEmpty {
            throw WanxiaoError.auth("水电会话已失效，请重新登录")
        }
        let callObject: WanxiaoSWAE.Call = WanxiaoSWAE.Call(cmd: cmd,
                                                          account: session.account,
                                                          extra: extra)
        let nonce: String = random ?? WanxiaoCrypto.randomToken(length: 10)
        let payload: String = WanxiaoSWAE.buildRequest(callObject, date: date, random: nonce)
        if payload.isEmpty {
            throw WanxiaoError.protocolBroken("水电请求加密失败")
        }
        guard let root: [String: Any] = WanxiaoJSON.parseObject(payload) else {
            throw WanxiaoError.protocolBroken("水电请求体构造失败")
        }
        let timestamp: String = WanxiaoJSON.text(root["timestamp"]) ?? ""
        let randomStr: String = WanxiaoJSON.text(root["randomStr"]) ?? ""
        let jmData: String = WanxiaoJSON.text(root["jmData"]) ?? ""
        let form: String = WanxiaoSWAE.formEncode([
            ("jmData", jmData),
            ("randomStr", randomStr),
            ("timestamp", timestamp),
        ])

        var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        request.url = WanxiaoProtocol.swaeServletURL
        request.method = .post
        request.followRedirects = true
        request.insecureTLS = true
        request.timeout = 20
        request.body = form
        request.contentType = "application/x-www-form-urlencoded;charset=UTF-8"
        request.userAgent = WanxiaoProtocol.swaeUserAgent
        request.headers = [
            ("Accept", "*/*"),
            ("Authorization", tokenText),
            ("Origin", WanxiaoProtocol.swaeOrigin),
            ("Referer", WanxiaoProtocol.swaeIndexURL),
            ("X-Requested-With", "XMLHttpRequest"),
        ]
        let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
        if !response.ok {
            throw WanxiaoError.network("水电服务返回异常，" + response.failureText)
        }
        let text: String = response.body.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty {
            throw WanxiaoError.protocolBroken("水电服务返回空响应")
        }
        if text.contains("未登录") || text.contains("登录超时") || (text.contains("token") && text.contains("失效")) {
            throw WanxiaoError.auth("水电会话已失效，请重新登录")
        }
        return try WanxiaoEnergyParser.parseBody(text)
    }

    /// 绑定房间信息。
    static func bindRoom(_ session: Session) async throws -> WanxiaoRoom {
        let body: [String: Any] = try await call(session, cmd: "getbindroom")
        return WanxiaoEnergyParser.parseBindRoom(body)
    }

    /// 首页读数（电表 + 水表）。
    static func indexPage(_ session: Session) async throws -> [WanxiaoMeter] {
        let body: [String: Any] = try await call(session, cmd: "h5_getstuindexpage")
        return WanxiaoEnergyParser.parseIndex(body)
    }

    /// 充值记录。
    static func rechargeList(_ session: Session) async throws -> [WanxiaoRechargeMonth] {
        let body: [String: Any] = try await call(session, cmd: "h5_getrechargelist")
        return WanxiaoEnergyParser.parseRecharge(body)
    }

    /// 用量明细（kind 0 电 / 1 水）。
    static func useDetail(_ session: Session, kind: Int) async throws -> WanxiaoUseMonth {
        let body: [String: Any] = try await call(session,
                                                 cmd: "getusedetail",
                                                 extra: [("businesstype", String(kind))])
        return WanxiaoEnergyParser.parseUseDetail(body, kind: kind)
    }

    /// 一次性拉全量（房间 + 两块表 + 充值 + 用量），对应 Android 的 sync。
    /// 房间与首页是硬依赖；充值/用量失败只降级为提示。
    static func sync(session: Session) async -> WanxiaoResult<WanxiaoEnergy> {
        do {
            let room: WanxiaoRoom = try await bindRoom(session)
            if !room.exists {
                return .success(WanxiaoEnergy(updatedAt: Date(),
                                              room: room,
                                              meters: [],
                                              recharge: [],
                                              useMonths: [],
                                              message: "未绑定宿舍房间，请先在完美校园 App 里绑定水电房间"))
            }
            let meters: [WanxiaoMeter] = try await indexPage(session)
            var notes: [String] = []
            var recharge: [WanxiaoRechargeMonth] = []
            do {
                recharge = try await rechargeList(session)
            } catch let error as WanxiaoError {
                notes.append("充值记录：" + error.message)
            } catch {
                notes.append("充值记录：" + WanxiaoHTTP.describe(error))
            }
            var useMonths: [WanxiaoUseMonth] = []
            for kind in [0, 1] {
                do {
                    let month: WanxiaoUseMonth = try await useDetail(session, kind: kind)
                    useMonths.append(month)
                } catch let error as WanxiaoError {
                    notes.append((kind == 0 ? "用电" : "用水") + "明细：" + error.message)
                } catch {
                    notes.append((kind == 0 ? "用电" : "用水") + "明细：" + WanxiaoHTTP.describe(error))
                }
            }
            return .success(WanxiaoEnergy(updatedAt: Date(),
                                          room: room,
                                          meters: meters,
                                          recharge: recharge,
                                          useMonths: useMonths,
                                          message: notes.joined(separator: "\n")))
        } catch let error as WanxiaoError {
            return .failure(error)
        } catch {
            return .failure(.network(WanxiaoHTTP.describe(error)))
        }
    }
}
