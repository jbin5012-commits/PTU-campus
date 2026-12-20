//
//  ChaoxingWebLoginView.swift
//  PTUCampus
//
//  学习通网页登录：WKWebView 打开 passport2.chaoxing.com，用户在网页里完成
//  账号密码 + 验证码/滑块，我们只把登录后的 Cookie 搬回原生请求。
//
//  为什么需要它：手机接口登录（ChaoxingClient.login）遇到风控要求验证码时无法
//  在原生表单里完成；网页登录把验证交给网页自己，成功后会话（_uid / _d / fid
//  等 Cookie）由这里取出，交给 ChaoxingCookieJar。
//
//  安全边界：只在用户主动点「网页登录」时打开；不读取页面内容，只读
//  WKWebsiteDataStore 的 Cookie 名称 / 值 / 域 / 路径。
//

import SwiftUI
import WebKit

@MainActor
final class ChaoxingWebLoginModel: NSObject, ObservableObject {

    @Published var progress: String = ""
    @Published var currentURL: String = ""
    @Published var canImport: Bool = false

    private var webView: WKWebView?

    static func entryURL(fid: String) -> URL {
        let school = fid.trimmingCharacters(in: .whitespaces)
        if school.isEmpty {
            return URL(string: "https://passport2.chaoxing.com/login")!
        }
        return URL(string: "https://passport2.chaoxing.com/login?fid=\(school)&refer=https%3A%2F%2Fi.chaoxing.com")!
    }

    func attach(webView: WKWebView) {
        self.webView = webView
    }

    func detach() {
        webView = nil
    }

    /// 只要出现了 `_uid` Cookie 就认为登录完成（学习通登录后的固定标记）。
    func refreshCookieState(store: WKWebsiteDataStore) async {
        let cookies = await store.httpCookieStore.allCookies()
        let signedIn = cookies.contains { $0.name == "_uid" && $0.value != "0" && !$0.value.isEmpty }
        canImport = signedIn
        if signedIn {
            progress = "已检测到学习通会话，可以点右上角「使用此会话」"
        }
    }

    /// 把 chaoxing.com 域下的 Cookie 拼成 `k=v; k=v` 形式。
    func collectCookieHeader(store: WKWebsiteDataStore) async -> String {
        let cookies = await store.httpCookieStore.allCookies()
        let pairs = cookies
            .filter { $0.domain.contains("chaoxing.com") && !$0.name.isEmpty && !$0.value.isEmpty }
            .map { "\($0.name)=\($0.value)" }
        return pairs.joined(separator: "; ")
    }
}

/// WKWebView 的 SwiftUI 包装。
struct ChaoxingWebView: UIViewRepresentable {

    let url: URL
    let model: ChaoxingWebLoginModel

    func makeUIView(context: Context) -> WKWebView {
        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = WKWebsiteDataStore.default()
        let webView = WKWebView(frame: .zero, configuration: configuration)
        webView.navigationDelegate = context.coordinator
        webView.allowsBackForwardNavigationGestures = true
        model.attach(webView: webView)
        webView.load(URLRequest(url: url))
        return webView
    }

    func updateUIView(_ webView: WKWebView, context: Context) {
        _ = webView
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(model: model)
    }

    final class Coordinator: NSObject, WKNavigationDelegate {

        private let model: ChaoxingWebLoginModel

        init(model: ChaoxingWebLoginModel) {
            self.model = model
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            let address = webView.url?.absoluteString ?? ""
            Task { @MainActor in
                self.model.currentURL = address
                self.model.progress = "登录页已加载"
            }
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            Task { @MainActor in
                self.model.progress = "页面加载失败：\(error.localizedDescription)"
            }
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            Task { @MainActor in
                self.model.progress = "页面加载失败：\(error.localizedDescription)"
            }
        }
    }
}

struct ChaoxingWebLoginView: View {

    @ObservedObject var service: ChaoxingService
    @StateObject private var model = ChaoxingWebLoginModel()
    @Environment(\.dismiss) private var dismiss

    @State private var importing: Bool = false

    var body: some View {
        NavigationView {
            VStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("在下面的网页里用学习通账号登录（验证码 / 滑块由网页自己完成）。登录后回到这里点「使用此会话」。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                    if !model.currentURL.isEmpty {
                        Text(model.currentURL)
                            .font(.system(size: 10))
                            .foregroundColor(.secondary)
                            .lineLimit(1)
                    }
                    if !model.progress.isEmpty {
                        Text(model.progress)
                            .font(.caption2)
                            .foregroundColor(model.canImport ? .ptuGreen : .secondary)
                    }
                }
                .padding(12)

                ChaoxingWebView(url: ChaoxingWebLoginModel.entryURL(fid: service.fid), model: model)
                    .ignoresSafeArea(edges: .bottom)
            }
            .navigationTitle("学习通网页登录")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button {
                        Task { await useCookies() }
                    } label: {
                        if importing {
                            ProgressView()
                        } else {
                            Text("使用此会话").bold()
                        }
                    }
                    .disabled(importing)
                }
            }
        }
        .task {
            let store = WKWebsiteDataStore.default()
            var rounds = 0
            while rounds < 150 {
                await model.refreshCookieState(store: store)
                rounds += 1
                do {
                    try await Task.sleep(nanoseconds: 2_000_000_000)
                } catch {
                    return
                }
            }
        }
        .onDisappear {
            model.detach()
        }
    }

    private func useCookies() async {
        if importing { return }
        importing = true
        let store = WKWebsiteDataStore.default()
        let header = await model.collectCookieHeader(store: store)
        if header.isEmpty {
            model.progress = "还没拿到会话 Cookie，请先在网页里完成登录"
            importing = false
            return
        }
        service.importWebSession(cookieHeader: header)
        await service.sync(allowRelogin: false)
        importing = false
        if service.isSignedIn {
            dismiss()
        }
    }
}
