//
//  LibraryLoginView.swift
//  PTUCampus
//
//  图书馆登录：学号 + 密码（+ 可选验证码），成功后进入借阅页。
//
//  与汇文 OPAC 网页版一致：账号密码通过 `/oga/login` 换取 jwt 头名与头值，
//  之后所有读者接口都带上该头。密码加解密策略见 LibraryCrypto.swift。
//

import SwiftUI

struct LibraryLoginView: View {

    @ObservedObject var service: LibraryService
    @State private var showPassword: Bool = false

    var body: some View {
        NavigationView {
            ScrollView {
                VStack(spacing: 16) {
                    header
                    formCard
                    if !service.errorText.isEmpty {
                        LibraryErrorBanner(text: service.errorText,
                                           retry: nil)
                    }
                    submitButton
                    tips
                }
                .padding(.horizontal, 16)
                .padding(.top, 18)
                .padding(.bottom, 32)
            }
            .background(AppTheme.pageBackground.ignoresSafeArea())
            .navigationTitle("图书馆")
            .navigationBarTitleDisplayMode(.inline)
            .task {
                await service.loadCaptcha()
            }
        }
        .navigationViewStyle(.stack)
    }

    // MARK: - 头部

    private var header: some View {
        VStack(spacing: 10) {
            ZStack {
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .fill(LinearGradient(colors: [Color.ptuBlue, Color.ptuSky],
                                         startPoint: .topLeading,
                                         endPoint: .bottomTrailing))
                    .frame(width: 72, height: 72)
                Image(systemName: "books.vertical.fill")
                    .font(.system(size: 30, weight: .semibold))
                    .foregroundColor(.white)
            }
            Text("图书馆")
                .font(.title2.weight(.bold))
            Text("登录后可查看借阅、续借与馆藏检索")
                .font(.footnote)
                .foregroundColor(.secondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 8)
    }

    // MARK: - 表单

    private var formCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            fieldLabel("学号")
            HStack(spacing: 10) {
                Image(systemName: "person.text.rectangle")
                    .foregroundColor(.ptuBlue)
                TextField("请输入学号", text: $service.username)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .keyboardType(.asciiCapable)
            }
            .padding(12)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(AppTheme.subtle))

            fieldLabel("密码")
            HStack(spacing: 10) {
                Image(systemName: "lock.fill")
                    .foregroundColor(.ptuBlue)
                if showPassword {
                    TextField("请输入密码", text: $service.password)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled(true)
                } else {
                    SecureField("请输入密码", text: $service.password)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled(true)
                }
                Button {
                    showPassword.toggle()
                } label: {
                    Image(systemName: showPassword ? "eye.slash" : "eye")
                        .foregroundColor(.secondary)
                }
                .buttonStyle(PlainButtonStyle())
            }
            .padding(12)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(AppTheme.subtle))

            if let image: UIImage = service.captchaImage {
                fieldLabel("验证码")
                HStack(spacing: 12) {
                    Image(uiImage: image)
                        .resizable()
                        .aspectRatio(contentMode: .fit)
                        .frame(width: 96, height: 34)
                        .background(Color.white)
                        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                        .onTapGesture {
                            Task { await service.loadCaptcha() }
                        }
                    TextField("请输入验证码", text: $service.verifyCode)
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled(true)
                        .keyboardType(.asciiCapable)
                    Button {
                        Task { await service.loadCaptcha() }
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                    .buttonStyle(PlainButtonStyle())
                }
                .padding(12)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(AppTheme.subtle))
            }

            Toggle(isOn: $service.rememberPassword) {
                Text("记住密码")
                    .font(.footnote)
            }
            Toggle(isOn: $service.encryptPassword) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("密码加密后提交")
                        .font(.footnote)
                    Text("默认明文提交；加密方式不被接受时会自动回退")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
            }
        }
        .card()
    }

    private func fieldLabel(_ text: String) -> some View {
        Text(text)
            .font(.caption.weight(.semibold))
            .foregroundColor(.secondary)
    }

    // MARK: - 按钮 / 提示

    private var submitButton: some View {
        Button {
            Task { await service.signIn() }
        } label: {
            HStack(spacing: 8) {
                if service.isWorking {
                    ProgressView()
                        .progressViewStyle(CircularProgressViewStyle(tint: Color.white))
                }
                Text(service.isWorking ? (service.workingHint.isEmpty ? "正在登录…" : service.workingHint)
                                       : "登录")
                    .font(.headline)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 14)
            .foregroundColor(.white)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(service.canSubmitLogin ? Color.ptuBlue : Color.ptuBlue.opacity(0.4)))
        }
        .buttonStyle(PlainButtonStyle())
        .disabled(!service.canSubmitLogin)
    }

    private var tips: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label("使用统一身份认证的学号与图书馆密码", systemImage: "info.circle")
            Label("首次使用请先在图书馆网站激活借阅权限", systemImage: "checkmark.seal")
            Label("凭证只保存在本机钥匙串，不会上传", systemImage: "lock.shield")
        }
        .font(.caption)
        .foregroundColor(.secondary)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 4)
    }
}
