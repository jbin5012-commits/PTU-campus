//
//  JwImage.swift
//  PTUCampus
//
//  滑块验证码图片：PNG 解码 → ARGB 像素数组 → 交给 KMP 的 `JwParse.solveSlideOffset` 打分。
//
//  为什么用 CoreGraphics 而不是自己写 PNG 解码：
//  - 系统解码一定正确（灰度 / 调色板 / 16 位色深都能处理）；
//  - 把内存重绘成 ARGB8888 + 不预乘，像素直接喂给 Kotlin，避免任何通道顺序猜测。
//
//  Android 的对照实现是 `BitmapFactory.decodeByteArray(..., inPreferredConfig=ARGB_8888,
//  inPremultiplied=false)` + `Bitmap.getPixels()`，本文件同等语义。
//

import Foundation
import CoreGraphics
import ImageIO
import UIKit

/// 解码好的一张图：ARGB 像素（行优先，`argb[y * width + x]`，A=bit31..24）。
struct JwBitmap {
    var width: Int
    var height: Int
    var argb: [Int32]

    var pixelCount: Int {
        return width * height
    }

    /// 某个像素的通道，越界返回 0（滑块打分只需要读，不需要写）。
    func rgb(x: Int, y: Int) -> (r: Int, g: Int, b: Int) {
        if x < 0 || y < 0 || x >= width || y >= height {
            return (0, 0, 0)
        }
        let value = argb[y * width + x]
        let r = (value >> 16) & 0xFF
        let g = (value >> 8) & 0xFF
        let b = value & 0xFF
        return (Int(r), Int(g), Int(b))
    }
}

enum JwImageDecoder {

    /// 从 PNG/JPEG 字节解码成 ARGB 像素。
    ///
    /// 关键点：`CGBitmapInfo` 用 `byteOrder32Big + premultipliedLast`，
    /// 内存里就是 R,G,B,A 顺序，所以一个 32 位整数按大端读出来正好是 0xAARRGGBB。
    /// 用 unpremultiplied（`CGImageAlphaInfo.last`）重绘，避免半透明像素被预乘改变 RGB 值——
    /// 滑块底图是全不透明的，但拼图块的 alpha 边缘会被预乘改写，影响 alpha>128 的判定。
    static func decode(_ data: Data) -> JwBitmap? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else {
            return nil
        }
        guard let cgImage = CGImageSourceCreateImageAtIndex(source, 0, nil) else {
            return nil
        }
        var width = cgImage.width
        var height = cgImage.height
        if width <= 0 || height <= 0 {
            return nil
        }
        // 防御：异常巨大的图直接放弃（正常滑块底图 < 400x200）。
        if width > 4096 {
            width = 4096
        }
        if height > 4096 {
            height = 4096
        }

        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        let bitmapInfo = CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue)
            .union(.byteOrder32Big)
        guard let context = CGContext(
            data: &pixels,
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: width * 4,
            space: colorSpace,
            bitmapInfo: bitmapInfo.rawValue
        ) else {
            return nil
        }
        context.interpolationQuality = .none
        context.draw(cgImage, in: CGRect(x: 0, y: 0, width: width, height: height))

        var argb = [Int32](repeating: 0, count: width * height)
        for index in 0..<(width * height) {
            let base = index * 4
            let r = Int32(pixels[base]) & 0xFF
            let g = Int32(pixels[base + 1]) & 0xFF
            let b = Int32(pixels[base + 2]) & 0xFF
            let a = Int32(pixels[base + 3]) & 0xFF
            argb[index] = (a << 24) | (r << 16) | (g << 8) | b
        }
        return JwBitmap(width: width, height: height, argb: argb)
    }

    /// 取消预乘：`premultipliedLast` 会让半透明像素的 RGB 被乘上 alpha。
    /// 滑块只关心 alpha>128 与底图（全不透明）的 RGB，所以这里把 a>0 的像素按 a 还原。
    static func unpremultiply(_ bitmap: JwBitmap) -> JwBitmap {
        var copy = bitmap.argb
        for index in 0..<copy.count {
            let value = copy[index]
            let a = (value >> 24) & 0xFF
            if a == 0 || a == 255 {
                continue
            }
            let r = ((value >> 16) & 0xFF) * 255 / a
            let g = ((value >> 8) & 0xFF) * 255 / a
            let b = (value & 0xFF) * 255 / a
            copy[index] = (a << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF)
        }
        return JwBitmap(width: bitmap.width, height: bitmap.height, argb: copy)
    }
}

/// 一次滑块验证码挑战（对应 Android `JwClient.CaptchaChallenge`）。
struct JwCaptchaChallenge {
    var token: String
    var secret: String
    var backgroundBase64: String
    var jigsawBase64: String

    /// 底图位图（可能为 nil：解码失败时界面只显示错误，不阻塞）。
    var background: JwBitmap? {
        guard let data = JwCrypto.base64Decode(backgroundBase64) else { return nil }
        return JwImageDecoder.decode(data)
    }

    var jigsaw: JwBitmap? {
        guard let data = JwCrypto.base64Decode(jigsawBase64) else { return nil }
        return JwImageDecoder.decode(data)
    }

    /// 可拖动的最大位移，与 Android `maxDx` 同公式：`(width - 47).coerceAtLeast(0)`。
    var maxDx: Int {
        guard let image = background else { return 0 }
        return max(0, image.width - 47)
    }

    /// 底图转成 SwiftUI 能显示的 `UIImage`（卡片里展示滑块）。
    var backgroundUIImage: UIImage? {
        guard let data = JwCrypto.base64Decode(backgroundBase64) else { return nil }
        return UIImage(data: data)
    }

    var jigsawUIImage: UIImage? {
        guard let data = JwCrypto.base64Decode(jigsawBase64) else { return nil }
        return UIImage(data: data)
    }
}
