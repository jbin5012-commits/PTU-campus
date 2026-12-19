import Foundation
import SwiftUI

// MARK: - Shared helpers for the feature folders
//
// These live in Features/Support.swift rather than Models.swift / Theme.swift
// because those files belong to other parts of the app. Plain SwiftUI +
// Foundation only, iOS 16.0 compatible (no macros, no generic #Preview).

/// Section header used by the feature screens.
struct FeatureSectionTitle: View {
    let text: String
    var accessory: String = ""

    var body: some View {
        HStack(spacing: 8) {
            Text(text)
                .font(.subheadline.weight(.semibold))
                .foregroundColor(.primary)
            if !accessory.isEmpty {
                Text(accessory)
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 4)
        .padding(.top, 6)
    }
}

/// A tappable chip used by filter rows (quick picks, periods, carriers).
struct FeatureChip: View {
    let title: String
    var subtitle: String = ""
    var selected: Bool = false
    var color: Color = .ptuBlue
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Text(title)
                    .font(.caption.weight(selected ? .semibold : .regular))
                    .foregroundColor(selected ? Color.white : Color.primary)
                    .lineLimit(1)
                if !subtitle.isEmpty {
                    Text(subtitle)
                        .font(.system(size: 9))
                        .foregroundColor(selected ? Color.white.opacity(0.85) : Color.secondary)
                        .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, subtitle.isEmpty ? 8 : 6)
            .background(selected ? color : AppTheme.subtle)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Notice card used when a feature needs configuration first (for example the
/// 快递100 key that only the user can provide) or to surface a soft warning.
struct FeatureNoticeCard: View {
    let icon: String
    let title: String
    let message: String
    var tint: Color = .ptuOrange

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 18, weight: .semibold))
                .foregroundColor(tint)
                .frame(width: 24)
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.subheadline.weight(.semibold))
                Text(message)
                    .font(.footnote)
                    .foregroundColor(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(tint.opacity(0.10))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

/// Full-width primary button used by the feature screens.
struct FeaturePrimaryButton: View {
    let title: String
    var icon: String? = nil
    var color: Color = .ptuBlue
    var enabled: Bool = true
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let icon = icon {
                    Image(systemName: icon)
                        .font(.subheadline.weight(.semibold))
                }
                Text(title)
                    .font(.subheadline.weight(.semibold))
            }
            .foregroundColor(.white)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 12)
            .background(enabled ? color : Color.gray.opacity(0.45))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }
}
