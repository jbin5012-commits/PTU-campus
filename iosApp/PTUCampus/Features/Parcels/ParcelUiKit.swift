import SwiftUI

// MARK: - 快递跟踪模块自带的小号控件
//
// 主按钮 / 说明卡 / 小节标题用 Features/Support.swift 里共享的
// `FeaturePrimaryButton` / `FeatureNoticeCard` / `FeatureSectionTitle`，
// 这里只放快递跟踪专用的控件，避免在全局命名空间里重复定义同名类型。

/// 快递跟踪的小节标题：左侧竖条 + 文字 + 右侧计数说明。
struct ParcelTrackSectionTitle: View {
    let text: String
    var trailing: String = ""

    var body: some View {
        HStack(spacing: 8) {
            Rectangle()
                .fill(Color.ptuPurple)
                .frame(width: 3, height: 13)
                .clipShape(Capsule())
            Text(text)
                .font(.system(size: 14, weight: .semibold))
            Spacer(minLength: 6)
            if !trailing.isEmpty {
                Text(trailing)
                    .font(.system(size: 11))
                    .foregroundColor(.secondary)
            }
        }
        .padding(.horizontal, 2)
    }
}
