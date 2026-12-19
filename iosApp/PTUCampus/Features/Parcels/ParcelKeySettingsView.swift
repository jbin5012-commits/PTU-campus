import SwiftUI

// MARK: - 快递100 key 设置
//
// key 由用户自行在 https://api.kuaidi100.com/ 申请，本应用不内置、也不索取真实 key。
// 只保存在本机 UserDefaults；留空则使用公开查询接口。

struct ParcelKeySettingsView: View {
    @Environment(\.dismiss) private var dismiss

    @State private var keyText: String = ParcelKeyStore.apiKey
    @State private var customerText: String = ParcelKeyStore.customer
    @State private var showKey: Bool = false
    @State private var savedHint: String = ""

    private var stateLabel: String {
        return ParcelKeyStore.stateLabel(key: keyText, customer: customerText)
    }

    private var hint: String {
        return ParcelKeyStore.hint(key: keyText, customer: customerText)
    }

    var body: some View {
        NavigationView {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    FeatureNoticeCard(
                        title: "需要你自行申请的 key",
                        message: "官方实时查询需要快递100 的「授权码 customer」与「密钥 key」。本应用不内置任何 key，请到快递100 开放平台免费申请后自行填入；未填写时自动使用公开查询（无需 key，但可能限流）。",
                        tint: .ptuOrange
                    )

                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("配置状态")
                                .font(.subheadline.weight(.semibold))
                            Spacer()
                            Pill(text: stateLabel, color: ParcelKeyStore.isConfigured ? .ptuGreen : .ptuOrange)
                        }
                        Text(hint)
                            .font(.footnote)
                            .foregroundColor(.secondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AppTheme.card)
                    .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

                    VStack(alignment: .leading, spacing: 8) {
                        Text("授权码 customer")
                            .font(.caption)
                            .foregroundColor(.secondary)
                        TextField("在快递100 开放平台「我的信息」里查看", text: $customerText)
                            .autocorrectionDisabled(true)
                            .textInputAutocapitalization(.never)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 10)
                            .background(AppTheme.subtle)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                        Text("密钥 key")
                            .font(.caption)
                            .foregroundColor(.secondary)
                            .padding(.top, 4)
                        HStack(spacing: 8) {
                            Group {
                                if showKey {
                                    TextField("与授权码配套的密钥", text: $keyText)
                                } else {
                                    SecureField("与授权码配套的密钥", text: $keyText)
                                }
                            }
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled(true)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 10)
                            .background(AppTheme.subtle)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                            Button(action: { showKey.toggle() }) {
                                Image(systemName: showKey ? "eye.slash" : "eye")
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundColor(.secondary)
                                    .frame(width: 36, height: 36)
                                    .background(AppTheme.subtle)
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(showKey ? "隐藏密钥" : "显示密钥")
                        }

                        Text("签名规则：sign = MD5(param + key + customer) 大写；参数：com、num、phone（可选）、resultv2=4。")
                            .font(.system(size: 10))
                            .foregroundColor(.secondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AppTheme.card)
                    .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

                    if !savedHint.isEmpty {
                        Text(savedHint)
                            .font(.footnote)
                            .foregroundColor(.ptuGreen)
                            .padding(.horizontal, 4)
                    }

                    HStack(spacing: 10) {
                        Button(action: save) {
                            Text("保存")
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(.white)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Color.ptuBlue)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                        .buttonStyle(.plain)

                        Button(action: clear) {
                            Text("清除")
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(.ptuRed)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Color.ptuRed.opacity(0.12))
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                        .buttonStyle(.plain)
                    }

                    Text("说明：key 只保存在本机（UserDefaults），不会上传到任何服务器；卸载应用即清除。公开查询接口由快递100 提供，可能随时限流或要求验证码，届时请配置官方 key。")
                        .font(.system(size: 10))
                        .foregroundColor(.secondary)
                        .fixedSize(horizontal: false, vertical: true)

                    if let url: URL = URL(string: "https://api.kuaidi100.com/register/personal") {
                        Link("打开快递100 开放平台申请页", destination: url)
                            .font(.footnote.weight(.semibold))
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 30)
            }
            .background(AppTheme.pageBackground.ignoresSafeArea())
            .navigationTitle("快递100 设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .navigationViewStyle(.stack)
    }

    private func save() {
        ParcelKeyStore.save(key: keyText, customer: customerText)
        savedHint = "已保存：" + ParcelKeyStore.stateLabel(key: ParcelKeyStore.apiKey, customer: ParcelKeyStore.customer)
    }

    private func clear() {
        ParcelKeyStore.clear()
        keyText = ""
        customerText = ""
        savedHint = "已清除快递100 配置，将使用公开查询接口。"
    }
}
