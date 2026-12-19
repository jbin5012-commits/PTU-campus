//
//  JwWebLoginView.swift
//  PTUCampus
//
//  网页登录：WKWebView 打开学校统一认证，用户自己完成登录（含滑块），
//  登录成功后把 Cookie 灌回 JwService。
//
//  这是当前**唯一可用的登录通道**（账号密码通道缺 SM2，见 JwCrypto 顶部注释）。
//  为什么要走 WebView：统一认证的滑块校验 + SM2 加密账号密码，是学校为了对抗
//  脚本登录专门加的；WebView 里这些都由网页自己的 JS 完成，我们只负责把
//  「登录结果会话」搬到原生请求上。
//
//  安全边界：
//   - 只在用户点「打开教务网页登录」时打开，不后台常驻；
//   - 只接受 https；
//   - 不读取页面内容，只读 `WKWebsiteDataStore` 的 Cookie 名称/值/域/路径。
//

import SwiftUI
import WebKit

@MainActor
final class JwWebLoginModel: NSObject, ObservableObject {

    @Published var progress: String = ""
    @Published var currentURL: String = ""
    @Published var canImport: Bool = false

    private var webView: WKWebView?

    /// 打开页面时用的地址：直接进统一认证的登录页（CAS 会自己跳到正确地方）。
    static let entryURL = "https://webvpn.ptu.edu.cn/users/auth/cas/callback"

    static let alternateURL = "https://oss.ptu.edu.cn/login"

    func attach(webView: WKWebView) {
        self.webView = webView
    }

    func detach() {
        webView = nil
    }

    /// 轮询式刷新「能不能导入」：只要 Cookie 里出现 JSESSIONID 就点亮按钮。
    func refreshCookieState(store: WKWebsiteDataStore) async {
        let cookies = await store.httpCookieStore.allCookies()
        var hasJwSession = false
        for cookie in cookies {
            if cookie.name == "JSESSIONID" && cookie.path == "/jwglxt" {
                hasJwSession = true
            }
        }
        canImport = hasJwSession
        if hasJwSession {
            progress = "已检测到教务会话，可以点右上角「使用此会话」"
        }
    }

    /// 取全部 Cookie 交给 JwService。
    func collect(store: WKWebsiteDataStore) async -> [(name: String, value: String, domain: String, path: String)] {
        let cookies = await store.httpCookieStore.allCookies()
        var out: [(name: String, value: String, domain: String, path: String)] = []
        for cookie in cookies {
            out.append((
                name: cookie.name,
                value: cookie.value,
                domain: cookie.domain,
                path: cookie.path
            ))
        }
        return out
    }
}

/// WKWebView 的 SwiftUI 包装。
struct JwWebView: UIViewRepresentable {

    let url: URL
    let model: JwWebLoginModel

    func makeUIView(context: Context) -> WKWebView {
        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = WKWebsiteDataStore.default()
        let webView = WKWebView(frame: .zero, configuration: configuration)
        webView.navigationDelegate = context.coordinator
        webView.allowsBackForwardNavigationGestures = true
        model.attach(webView: webView)
        let request = URLRequest(url: url)
        webView.load(request)
        return webView
    }

    func updateUIView(_ webView: WKWebView, context: Context) {
        // 只在初始加载时导航；用户之后的操作交给 WebView。
        _ = webView
    }

    func makeCoordinator() -> Coordinator {
        return Coordinator(model: model)
    }

    final class Coordinator: NSObject, WKNavigationDelegate {

        private let model: JwWebLoginModel

        init(model: JwWebLoginModel) {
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

/// 网页登录页：一个可关闭的全屏页面。
struct JwWebLoginView: View {

    @ObservedObject var service: JwService
    @StateObject private var model = JwWebLoginModel()
    @Environment(\.dismiss) private var dismiss

    @State private var target: Int = 0
    @State private var importing: Bool = false

    private var urls: [String] {
        return [JwWebLoginModel.entryURL, JwWebLoginModel.alternateURL]
    }

    var body: some View {
        NavigationView {
            VStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("在下面的网页里用学校账号登录（滑块由网页自己完成）。登录后回到教务首页，再点「使用此会话」。")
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

                Picker("入口", selection: $target) {
                    Text("WebVPN 入口").tag(0)
                    Text("智慧莆院入口").tag(1)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 12)

                JwWebView(url: URL(string: urls[target]) ?? URL(string: "https://oss.ptu.edu.cn")!, model: model)
                    .ignoresSafeArea(edges: .bottom)
            }
            .navigationTitle("教务网页登录")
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
            // 每 2 秒看一次 Cookie，让「可以导入」的提示及时亮起来。
            let store = WKWebsiteDataStore.default()
            var rounds = 0
            while rounds < 150 {
                await model.refreshCookieState(store: store)
                rounds += 1
                do {
                    try await Task.sleep(nanoseconds: 2_000_000_000)
                } catch {
                    // 页面关闭导致任务取消：直接结束循环。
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
        let cookies = await model.collect(store: store)
        await service.loginWithCookies(cookies)
        importing = false
        if service.isSignedIn {
            dismiss()
        }
    }
}
