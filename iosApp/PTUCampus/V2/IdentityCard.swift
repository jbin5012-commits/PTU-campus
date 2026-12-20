import SwiftUI
import PhotosUI

// MARK: - 身份卡底图设置

/// 身份卡底图可自由更换：相册图片存应用目录，取消后回到默认光带。
final class V2IdentityCardStore: ObservableObject {
    static let shared = V2IdentityCardStore()

    @Published var image: UIImage?
    @Published var style: CardStyle

    enum CardStyle: String, CaseIterable, Identifiable {
        case aurora
        case midnight
        case jade
        case graphite

        var id: String { rawValue }

        var title: String {
            switch self {
            case .aurora: return "蓝紫光带"
            case .midnight: return "深蓝"
            case .jade: return "墨绿"
            case .graphite: return "石墨"
            }
        }

        var colors: [Color] {
            switch self {
            case .aurora:
                return [Color(red: 0.05, green: 0.10, blue: 0.28),
                        Color(red: 0.18, green: 0.16, blue: 0.52),
                        Color(red: 0.32, green: 0.42, blue: 0.95)]
            case .midnight:
                return [Color(red: 0.03, green: 0.06, blue: 0.16),
                        Color(red: 0.06, green: 0.16, blue: 0.38),
                        Color(red: 0.12, green: 0.36, blue: 0.70)]
            case .jade:
                return [Color(red: 0.03, green: 0.14, blue: 0.12),
                        Color(red: 0.05, green: 0.28, blue: 0.24),
                        Color(red: 0.16, green: 0.52, blue: 0.42)]
            case .graphite:
                return [Color(red: 0.08, green: 0.09, blue: 0.11),
                        Color(red: 0.16, green: 0.18, blue: 0.22),
                        Color(red: 0.30, green: 0.33, blue: 0.40)]
            }
        }
    }

    private let imageURL: URL
    private let styleKey = "v2.identity.style"

    private init() {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        imageURL = support.appendingPathComponent("identity-card.jpg")
        image = UIImage(contentsOfFile: imageURL.path)
        style = CardStyle(rawValue: UserDefaults.standard.string(forKey: styleKey) ?? "") ?? .aurora
    }

    func save(image newImage: UIImage) {
        guard let data = newImage.jpegData(compressionQuality: 0.86) else { return }
        try? data.write(to: imageURL, options: .atomic)
        self.image = newImage
    }

    func clearImage() {
        try? FileManager.default.removeItem(at: imageURL)
        image = nil
    }

    func setStyle(_ newStyle: CardStyle) {
        style = newStyle
        UserDefaults.standard.set(newStyle.rawValue, forKey: styleKey)
    }
}

// MARK: - 身份卡

struct V2IdentityCard: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var router: V2Router
    @ObservedObject var cardStore: V2IdentityCardStore

    @State private var photoItem: PhotosPickerItem?
    @State private var showPicker = false
    @State private var showStyleSheet = false
    @State private var showFlow: V2CredentialFlow?

    let account: String
    let signedIn: Bool

    init(cardStore: V2IdentityCardStore, account: String, signedIn: Bool) {
        self.cardStore = cardStore
        self.account = account
        self.signedIn = signedIn
    }

    private var maskedAccount: String {
        guard signedIn, !account.isEmpty else { return "未登录 · 无法读取账号" }
        if account.count <= 4 { return account }
        let head = account.prefix(4)
        let tail = account.suffix(2)
        return "\(head) •••• \(tail)"
    }

    var body: some View {
        VStack(spacing: 12) {
            ZStack(alignment: .bottom) {
                cardBackground
                cardContent
            }
            .aspectRatio(390.0 / 219.0, contentMode: .fit)
            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
            .overlay(alignment: .topTrailing) {
                Button {
                    showPicker = true
                } label: {
                    Image(systemName: "photo")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(Color.white.opacity(0.92))
                        .padding(8)
                        .background(Color.black.opacity(0.28))
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
                .padding(10)
                .accessibilityLabel("更换身份卡底图")
            }

            HStack(spacing: 10) {
                glassButton("身份码", icon: "person.text.rectangle") {
                    showFlow = .identity
                }
                glassButton("付款码", icon: "wave.3.right") {
                    showFlow = .payment
                }
            }
        }
        .confirmationDialog("身份卡底图", isPresented: $showPicker, titleVisibility: .visible) {
            Button("从相册选择") { showPhotoPicker = true }
            Button("选择配色") { showStyleSheet = true }
            if cardStore.image != nil {
                Button("恢复默认底图", role: .destructive) { cardStore.clearImage() }
            }
            Button("取消", role: .cancel) {}
        }
        .photosPicker(isPresented: $showPhotoPicker, selection: $photoItem, matching: .images)
        .onChange(of: photoItem) { item in
            guard let item else { return }
            Task {
                if let data = try? await item.loadTransferable(type: Data.self),
                   let image = UIImage(data: data) {
                    cardStore.save(image: image)
                }
                photoItem = nil
            }
        }
        .sheet(isPresented: $showStyleSheet) {
            V2CardStyleSheet(cardStore: cardStore)
        }
        .sheet(item: $showFlow) { flow in
            V2CredentialFlowSheet(flow: flow, account: account, signedIn: signedIn)
                .environmentObject(router)
        }
    }

    @State private var showPhotoPicker = false

    private var cardBackground: some View {
        ZStack {
            if let image = cardStore.image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
            } else {
                LinearGradient(colors: cardStore.style.colors, startPoint: .topLeading, endPoint: .bottomTrailing)
                // 右侧蓝紫玻璃光带
                GeometryReader { proxy in
                    Path { path in
                        let width = proxy.size.width
                        let height = proxy.size.height
                        path.move(to: CGPoint(x: width * 0.52, y: height))
                        path.addQuadCurve(
                            to: CGPoint(x: width, y: height * 0.62),
                            control: CGPoint(x: width * 0.80, y: height * 0.92)
                        )
                        path.addLine(to: CGPoint(x: width, y: 0))
                        path.addLine(to: CGPoint(x: width * 0.74, y: 0))
                        path.addQuadCurve(
                            to: CGPoint(x: width * 0.58, y: height),
                            control: CGPoint(x: width * 0.72, y: height * 0.55)
                        )
                    }
                    .fill(
                        LinearGradient(
                            colors: [Color(red: 0.42, green: 0.52, blue: 1.0).opacity(0.75),
                                     Color(red: 0.30, green: 0.22, blue: 0.85).opacity(0.35)],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    .blur(radius: 14)
                }
            }
            // 左侧承载文字的暗部
            LinearGradient(
                colors: [Color.black.opacity(0.62), Color.black.opacity(0.18), Color.clear],
                startPoint: .leading,
                endPoint: .trailing
            )
        }
    }

    private var cardContent: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Image(systemName: "person.crop.rectangle")
                    .font(.system(size: 11, weight: .semibold))
                Text("身份卡")
                    .font(.system(size: 12, weight: .medium))
            }
            .foregroundStyle(Color.white.opacity(0.86))

            Spacer(minLength: 0)

            Text(store.data.nickname.isEmpty ? "PTUer" : store.data.nickname)
                .font(.system(size: 22, weight: .semibold))
                .foregroundStyle(.white)
                .lineLimit(1)
            Text(maskedAccount)
                .font(.system(size: 13, weight: .regular).monospacedDigit())
                .foregroundStyle(Color.white.opacity(0.78))
                .lineLimit(1)
            HStack(spacing: 6) {
                Circle()
                    .fill(signedIn ? V2Color.ok : Color.white.opacity(0.45))
                    .frame(width: 6, height: 6)
                Text(signedIn ? "完美校园已绑定" : "完美校园未登录，账号信息不可用")
                    .font(.system(size: 11))
                    .foregroundStyle(Color.white.opacity(0.7))
                    .lineLimit(1)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    private func glassButton(_ title: String, icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 13, weight: .semibold))
                Text(title)
                    .font(.system(size: 14, weight: .semibold))
            }
            .foregroundStyle(Color.white)
            .frame(maxWidth: .infinity)
            .frame(height: 44)
            .background {
                Capsule(style: .continuous)
                    .fill(.ultraThinMaterial)
                    .overlay {
                        Capsule(style: .continuous)
                            .fill(Color.white.opacity(0.14))
                    }
            }
            .overlay {
                Capsule(style: .continuous)
                    .strokeBorder(Color.white.opacity(0.35), lineWidth: 0.75)
            }
            .frame(minHeight: V2Metric.touchTarget)
        }
        .buttonStyle(.plain)
    }
}

enum V2CredentialFlow: String, Identifiable {
    case identity
    case payment

    var id: String { rawValue }

    var title: String { self == .identity ? "身份码" : "付款码" }
}

struct V2CredentialFlowSheet: View {
    @EnvironmentObject var router: V2Router
    @Environment(\.dismiss) private var dismiss

    let flow: V2CredentialFlow
    let account: String
    let signedIn: Bool

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                V2EmptyState(
                    icon: signedIn ? "qrcode" : "lock",
                    title: signedIn ? "\(flow.title)需要完美校园下发" : "先登录完美校园",
                    message: signedIn
                        ? "\(flow.title)由完美校园在登录后动态下发，带有效期；本版本还没有接入下发接口，因此不展示任何二维码，避免给出无效凭证。"
                        : "登录完美校园后才能取到身份码与付款码所需的凭证。"
                )
                .background(V2Color.card)
                .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))

                Button {
                    dismiss()
                    router.openService(.wanxiao)
                } label: {
                    Text(signedIn ? "去完美校园查看" : "去登录完美校园")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity)
                        .frame(height: 50)
                        .background(V2Color.accent)
                        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .buttonStyle(.plain)
                Spacer(minLength: 0)
            }
            .padding(V2Metric.hMargin)
            .background(V2Color.page.ignoresSafeArea())
            .navigationTitle(flow.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("关闭") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium])
    }
}

struct V2CardStyleSheet: View {
    @ObservedObject var cardStore: V2IdentityCardStore
    @Environment(\.dismiss) private var dismiss
    @State private var photoItem: PhotosPickerItem?

    var body: some View {
        NavigationStack {
            List {
                Section("配色") {
                    ForEach(V2IdentityCardStore.CardStyle.allCases) { style in
                        Button {
                            cardStore.setStyle(style)
                        } label: {
                            HStack(spacing: 12) {
                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .fill(LinearGradient(colors: style.colors, startPoint: .topLeading, endPoint: .bottomTrailing))
                                    .frame(width: 52, height: 30)
                                Text(style.title)
                                    .foregroundStyle(V2Color.text)
                                Spacer()
                                if cardStore.style == style {
                                    Image(systemName: "checkmark")
                                        .foregroundStyle(V2Color.accent)
                                }
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                Section("自定义底图") {
                    PhotosPicker(selection: $photoItem, matching: .images) {
                        Label("从相册选择图片", systemImage: "photo.on.rectangle")
                    }
                    if cardStore.image != nil {
                        Button(role: .destructive) {
                            cardStore.clearImage()
                        } label: {
                            Label("恢复默认底图", systemImage: "arrow.counterclockwise")
                        }
                    }
                    Text("底图按等比覆盖裁切，建议 16:9 竖构图以外的横向图片；文字会自动叠在左侧暗部上。")
                        .font(V2Font.caption)
                        .foregroundStyle(V2Color.secondary)
                }
            }
            .navigationTitle("身份卡外观")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .onChange(of: photoItem) { item in
                guard let item else { return }
                Task {
                    if let data = try? await item.loadTransferable(type: Data.self),
                       let image = UIImage(data: data) {
                        cardStore.save(image: image)
                    }
                    photoItem = nil
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
