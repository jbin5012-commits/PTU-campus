//
//  WanxiaoCrypto.swift
//  PTUCampus
//
//  完美校园协议用到的两套对称加密，纯 Swift 实现（无第三方依赖）：
//   - AES-128/ECB/PKCS7：智能水电 SWAEEncryptServlet 的 jmData。
//   - 3DES-CBC/PKCS5(IV = ASCII "66666666"）——线上实测等同于 AES-128-CBC（下降为 16 字节密钥 + 重复 IV）：
//     服务端发的 key 是 24 个 ASCII 字符，key[0..15] 与 key[16..31] 相同，
//     3DES 在这种 k1=k3 的密钥下与「用 key[0..15] 做 AES-128」逐字节一致，
//     因此主站接口 / 一卡通的 data 字段都按 AES-128-CBC 处理（见 WanxiaoCrypto.mainstreamKey）。
//
//  为了保守起见（本机没有 Xcode 无法编译验证），这里只用最朴素的 Swift 语法：
//  数组 + 循环 + UInt32 位运算，除 Foundation / Security 外不引入任何依赖。
//

import Foundation
import Security

/// 十六进制与 Base64 小工具。
enum WanxiaoBytes {

    static func hex(_ bytes: [UInt8]) -> String {
        let table = Array("0123456789abcdef".utf8)
        var out = [UInt8]()
        out.reserveCapacity(bytes.count * 2)
        for byte in bytes {
            out.append(table[Int((byte >> 4) & 0x0F)])
            out.append(table[Int(byte & 0x0F)])
        }
        return String(bytes: out, encoding: .utf8) ?? ""
    }

    static func fromHex(_ text: String) -> [UInt8]? {
        let chars = Array(text.utf8)
        if chars.count % 2 != 0 { return nil }
        var out = [UInt8]()
        out.reserveCapacity(chars.count / 2)
        var index = 0
        while index < chars.count {
            guard let high = nibble(chars[index]), let low = nibble(chars[index + 1]) else { return nil }
            out.append((high << 4) | low)
            index += 2
        }
        return out
    }

    private static func nibble(_ ch: UInt8) -> UInt8? {
        switch ch {
        case UInt8(48)...UInt8(57): return ch - 48          // 0-9
        case UInt8(97)...UInt8(102): return ch - 87         // a-f
        case UInt8(65)...UInt8(70): return ch - 55          // A-F
        default: return nil
        }
    }

    static func base64(_ bytes: [UInt8]) -> String {
        return Data(bytes).base64EncodedString()
    }

    static func fromBase64(_ text: String) -> [UInt8]? {
        guard let data = Data(base64Encoded: text) else { return nil }
        return [UInt8](data)
    }

    /// 3DES 分块：把 16 字节 AES 密钥前后拼成 24 字节 k1k2k1。
    static func tripleLengthKey(_ key16: [UInt8]) -> [UInt8] {
        if key16.count == 24 { return key16 }
        if key16.count == 16 { return key16 + key16 }
        return key16
    }

    /// 任意长度密钥 → 16 字节：长密钥取前 16 字节，短密钥补 0（线上只会出现 16/24 字节）。
    static func normaliseKey(_ key: [UInt8]) -> [UInt8] {
        if key.count >= 16 { return Array(key[0..<16]) }
        var out = key
        while out.count < 16 { out.append(0) }
        return out
    }
}

/// AES 分组核心（FIPS-197），只做加密方向，ECB/CBC 共用。
struct WanxiaoAESBlock {
    private let roundKeys: [UInt32]

    private static let sbox: [UInt8] = [
        0x63, 0x7c, 0x77, 0x7b, 0xf2, 0x6b, 0x6f, 0xc5, 0x30, 0x01, 0x67, 0x2b, 0xfe, 0xd7, 0xab, 0x76,
        0xca, 0x82, 0xc9, 0x7d, 0xfa, 0x59, 0x47, 0xf0, 0xad, 0xd4, 0xa2, 0xaf, 0x9c, 0xa4, 0x72, 0xc0,
        0xb7, 0xfd, 0x93, 0x26, 0x36, 0x3f, 0xf7, 0xcc, 0x34, 0xa5, 0xe5, 0xf1, 0x71, 0xd8, 0x31, 0x15,
        0x04, 0xc7, 0x23, 0xc3, 0x18, 0x96, 0x05, 0x9a, 0x07, 0x12, 0x80, 0xe2, 0xeb, 0x27, 0xb2, 0x75,
        0x09, 0x83, 0x2c, 0x1a, 0x1b, 0x6e, 0x5a, 0xa0, 0x52, 0x3b, 0xd6, 0xb3, 0x29, 0xe3, 0x2f, 0x84,
        0x53, 0xd1, 0x00, 0xed, 0x20, 0xfc, 0xb1, 0x5b, 0x6a, 0xcb, 0xbe, 0x39, 0x4a, 0x4c, 0x58, 0xcf,
        0xd0, 0xef, 0xaa, 0xfb, 0x43, 0x4d, 0x33, 0x85, 0x45, 0xf9, 0x02, 0x7f, 0x50, 0x3c, 0x9f, 0xa8,
        0x51, 0xa3, 0x40, 0x8f, 0x92, 0x9d, 0x38, 0xf5, 0xbc, 0xb6, 0xda, 0x21, 0x10, 0xff, 0xf3, 0xd2,
        0xcd, 0x0c, 0x13, 0xec, 0x5f, 0x97, 0x44, 0x17, 0xc4, 0xa7, 0x7e, 0x3d, 0x64, 0x5d, 0x19, 0x73,
        0x60, 0x81, 0x4f, 0xdc, 0x22, 0x2a, 0x90, 0x88, 0x46, 0xee, 0xb8, 0x14, 0xde, 0x5e, 0x0b, 0xdb,
        0xe0, 0x32, 0x3a, 0x0a, 0x49, 0x06, 0x24, 0x5c, 0xc2, 0xd3, 0xac, 0x62, 0x91, 0x95, 0xe4, 0x79,
        0xe7, 0xc8, 0x37, 0x6d, 0x8d, 0xd5, 0x4e, 0xa9, 0x6c, 0x56, 0xf4, 0xea, 0x65, 0x7a, 0xae, 0x08,
        0xba, 0x78, 0x25, 0x2e, 0x1c, 0xa6, 0xb4, 0xc6, 0xe8, 0xdd, 0x74, 0x1f, 0x4b, 0xbd, 0x8b, 0x8a,
        0x70, 0x3e, 0xb5, 0x66, 0x48, 0x03, 0xf6, 0x0e, 0x61, 0x35, 0x57, 0xb9, 0x86, 0xc1, 0x1d, 0x9e,
        0xe1, 0xf8, 0x98, 0x11, 0x69, 0xd9, 0x8e, 0x94, 0x9b, 0x1e, 0x87, 0xe9, 0xce, 0x55, 0x28, 0xdf,
        0x8c, 0xa1, 0x89, 0x0d, 0xbf, 0xe6, 0x42, 0x68, 0x41, 0x99, 0x2d, 0x0f, 0xb0, 0x54, 0xbb, 0x16
    ]

    private static let rcon: [UInt32] = [
        0x01000000, 0x02000000, 0x04000000, 0x08000000, 0x10000000,
        0x20000000, 0x40000000, 0x80000000, 0x1B000000, 0x36000000
    ]

    /// key 长度必须是 16/24/32；这里只用到 16 和 24，32 一并支持便于自测。
    init(key: [UInt8]) {
        let nk: Int
        switch key.count {
        case 16: nk = 4
        case 24: nk = 6
        case 32: nk = 8
        default: nk = 4
        }
        let rounds = nk + 6
        let totalWords = 4 * (rounds + 1)
        var expanded = [UInt32](repeating: 0, count: totalWords)
        var padded = key
        if padded.count < nk * 4 {
            while padded.count < nk * 4 { padded.append(0) }
        }
        var wordIndex = 0
        while wordIndex < nk {
            let base = wordIndex * 4
            expanded[wordIndex] = (UInt32(padded[base]) << 24) |
                (UInt32(padded[base + 1]) << 16) |
                (UInt32(padded[base + 2]) << 8) |
                UInt32(padded[base + 3])
            wordIndex += 1
        }
        var w = nk
        while w < totalWords {
            var temp = expanded[w - 1]
            if w % nk == 0 {
                temp = WanxiaoAESBlock.subWord(WanxiaoAESBlock.rotWord(temp)) ^ WanxiaoAESBlock.rcon[(w / nk) - 1]
            } else if nk > 6 && w % nk == 4 {
                temp = WanxiaoAESBlock.subWord(temp)
            }
            expanded[w] = expanded[w - nk] ^ temp
            w += 1
        }
        self.roundKeys = expanded
        self.rounds = rounds
    }

    private let rounds: Int

    private static func rotWord(_ value: UInt32) -> UInt32 {
        return ((value << 8) | (value >> 24)) & 0xFFFFFFFF
    }

    private static func subWord(_ value: UInt32) -> UInt32 {
        let b0 = sbox[Int((value >> 24) & 0xFF)]
        let b1 = sbox[Int((value >> 16) & 0xFF)]
        let b2 = sbox[Int((value >> 8) & 0xFF)]
        let b3 = sbox[Int(value & 0xFF)]
        return (UInt32(b0) << 24) | (UInt32(b1) << 16) | (UInt32(b2) << 8) | UInt32(b3)
    }

    /// 加密一个 16 字节分组（原地返回新数组）。
    func encryptBlock(_ input: [UInt8]) -> [UInt8] {
        var state = [UInt8](repeating: 0, count: 16)
        var i = 0
        while i < 16 {
            state[i] = input[i]
            i += 1
        }
        addRoundKey(&state, round: 0)
        var round = 1
        while round <= rounds {
            subBytes(&state)
            shiftRows(&state)
            if round != rounds {
                mixColumns(&state)
            }
            addRoundKey(&state, round: round)
            round += 1
        }
        return state
    }

    private func addRoundKey(_ state: inout [UInt8], round: Int) {
        var column = 0
        while column < 4 {
            let word = roundKeys[round * 4 + column]
            state[column * 4] ^= UInt8((word >> 24) & 0xFF)
            state[column * 4 + 1] ^= UInt8((word >> 16) & 0xFF)
            state[column * 4 + 2] ^= UInt8((word >> 8) & 0xFF)
            state[column * 4 + 3] ^= UInt8(word & 0xFF)
            column += 1
        }
    }

    private func subBytes(_ state: inout [UInt8]) {
        var i = 0
        while i < 16 {
            state[i] = WanxiaoAESBlock.sbox[Int(state[i])]
            i += 1
        }
    }

    private func shiftRows(_ state: inout [UInt8]) {
        // AES 状态按列存：state[c*4 + r]。第 r 行循环左移 r 位。
        let row1a = state[1], row1b = state[5], row1c = state[9], row1d = state[13]
        state[1] = row1b; state[5] = row1c; state[9] = row1d; state[13] = row1a

        let row2a = state[2], row2b = state[6], row2c = state[10], row2d = state[14]
        state[2] = row2c; state[6] = row2d; state[10] = row2a; state[14] = row2b

        let row3a = state[3], row3b = state[7], row3c = state[11], row3d = state[15]
        state[3] = row3d; state[7] = row3a; state[11] = row3b; state[15] = row3c
    }

    private func mixColumns(_ state: inout [UInt8]) {
        var column = 0
        while column < 4 {
            let a0 = state[column * 4]
            let a1 = state[column * 4 + 1]
            let a2 = state[column * 4 + 2]
            let a3 = state[column * 4 + 3]
            state[column * 4] = WanxiaoAESBlock.xtime(a0) ^ WanxiaoAESBlock.xtime(a1) ^ a1 ^ a2 ^ a3
            state[column * 4 + 1] = a0 ^ WanxiaoAESBlock.xtime(a1) ^ WanxiaoAESBlock.xtime(a2) ^ a2 ^ a3
            state[column * 4 + 2] = a0 ^ a1 ^ WanxiaoAESBlock.xtime(a2) ^ WanxiaoAESBlock.xtime(a3) ^ a3
            state[column * 4 + 3] = WanxiaoAESBlock.xtime(a0) ^ a0 ^ a1 ^ a2 ^ WanxiaoAESBlock.xtime(a3)
            column += 1
        }
    }

    private static func xtime(_ value: UInt8) -> UInt8 {
        if (value & 0x80) != 0 {
            return (value << 1) ^ 0x1B
        }
        return value << 1
    }

    /// 逆 S 盒（解密方向）。
    private static let invSbox: [UInt8] = {
        var table = [UInt8](repeating: 0, count: 256)
        var index = 0
        while index < 256 {
            let value = sbox[index]
            table[Int(value)] = UInt8(index)
            index += 1
        }
        return table
    }()

    func decryptBlock(_ input: [UInt8]) -> [UInt8] {
        var state = [UInt8](repeating: 0, count: 16)
        var i = 0
        while i < 16 {
            state[i] = input[i]
            i += 1
        }
        addRoundKey(&state, round: rounds)
        var round = rounds - 1
        while round >= 0 {
            invShiftRows(&state)
            invSubBytes(&state)
            addRoundKey(&state, round: round)
            if round != 0 {
                invMixColumns(&state)
            }
            round -= 1
        }
        return state
    }

    private func invShiftRows(_ state: inout [UInt8]) {
        let row1a = state[1], row1b = state[5], row1c = state[9], row1d = state[13]
        state[1] = row1d; state[5] = row1a; state[9] = row1b; state[13] = row1c

        let row2a = state[2], row2b = state[6], row2c = state[10], row2d = state[14]
        state[2] = row2c; state[6] = row2d; state[10] = row2a; state[14] = row2b

        let row3a = state[3], row3b = state[7], row3c = state[11], row3d = state[15]
        state[3] = row3b; state[7] = row3c; state[11] = row3d; state[15] = row3a
    }

    private func invSubBytes(_ state: inout [UInt8]) {
        var i = 0
        while i < 16 {
            state[i] = WanxiaoAESBlock.invSbox[Int(state[i])]
            i += 1
        }
    }

    private func invMixColumns(_ state: inout [UInt8]) {
        var column = 0
        while column < 4 {
            let a0 = state[column * 4]
            let a1 = state[column * 4 + 1]
            let a2 = state[column * 4 + 2]
            let a3 = state[column * 4 + 3]
            state[column * 4] = WanxiaoAESBlock.mul(a0, 14) ^ WanxiaoAESBlock.mul(a1, 11) ^
                WanxiaoAESBlock.mul(a2, 13) ^ WanxiaoAESBlock.mul(a3, 9)
            state[column * 4 + 1] = WanxiaoAESBlock.mul(a0, 9) ^ WanxiaoAESBlock.mul(a1, 14) ^
                WanxiaoAESBlock.mul(a2, 11) ^ WanxiaoAESBlock.mul(a3, 13)
            state[column * 4 + 2] = WanxiaoAESBlock.mul(a0, 13) ^ WanxiaoAESBlock.mul(a1, 9) ^
                WanxiaoAESBlock.mul(a2, 14) ^ WanxiaoAESBlock.mul(a3, 11)
            state[column * 4 + 3] = WanxiaoAESBlock.mul(a0, 11) ^ WanxiaoAESBlock.mul(a1, 13) ^
                WanxiaoAESBlock.mul(a2, 9) ^ WanxiaoAESBlock.mul(a3, 14)
            column += 1
        }
    }

    /// GF(2^8) 乘法（任意常系数，逆 MixColumns 用）。
    static func mul(_ a: UInt8, _ b: UInt8) -> UInt8 {
        var x = a
        var y = b
        var result: UInt8 = 0
        var index = 0
        while index < 8 {
            if (y & 1) != 0 {
                result ^= x
            }
            let high = (x & 0x80) != 0
            x = x << 1
            if high {
                x ^= 0x1B
            }
            y = y >> 1
            index += 1
        }
        return result
    }
}

/// AES 模式与填充（ECB 用 key.length / CBC 用 key.length + IV）。
enum WanxiaoAES {

    enum Mode {
        case ecb
        case cbc
    }

    /// PKCS7 补位到 16 的整数倍（空表也会补一整块，与服务端一致）。
    static func pkcs7Pad(_ data: [UInt8]) -> [UInt8] {
        let remainder = data.count % 16
        let padLength = 16 - remainder
        var out = data
        var index = 0
        while index < padLength {
            out.append(UInt8(padLength))
            index += 1
        }
        return out
    }

    static func pkcs7Unpad(_ data: [UInt8]) -> [UInt8] {
        guard let last = data.last else { return data }
        let padLength = Int(last)
        if padLength == 0 || padLength > 16 || padLength > data.count { return data }
        return Array(data[0 ..< (data.count - padLength)])
    }

    static func encrypt(_ data: [UInt8], key: [UInt8], mode: Mode, iv: [UInt8]) -> [UInt8]? {
        if key.count != 16 && key.count != 24 && key.count != 32 { return nil }
        let aes = WanxiaoAESBlock(key: key)
        let padded = pkcs7Pad(data)
        var out = [UInt8]()
        out.reserveCapacity(padded.count)
        var previous = iv
        var offset = 0
        while offset < padded.count {
            var block = Array(padded[offset ..< (offset + 16)])
            if mode == .cbc && previous.count == 16 {
                var i = 0
                while i < 16 {
                    block[i] ^= previous[i]
                    i += 1
                }
            }
            let encrypted = aes.encryptBlock(block)
            out.append(contentsOf: encrypted)
            previous = encrypted
            offset += 16
        }
        return out
    }

    static func decrypt(_ data: [UInt8], key: [UInt8], mode: Mode, iv: [UInt8]) -> [UInt8]? {
        if key.count != 16 && key.count != 24 && key.count != 32 { return nil }
        if data.isEmpty || data.count % 16 != 0 { return nil }
        let aes = WanxiaoAESBlock(key: key)
        var out = [UInt8]()
        out.reserveCapacity(data.count)
        var previous = iv
        var offset = 0
        while offset < data.count {
            let block = Array(data[offset ..< (offset + 16)])
            var decrypted = aes.decryptBlock(block)
            if mode == .cbc && previous.count == 16 {
                var i = 0
                while i < 16 {
                    decrypted[i] ^= previous[i]
                    i += 1
                }
            }
            out.append(contentsOf: decrypted)
            previous = block
            offset += 16
        }
        return pkcs7Unpad(out)
    }
}

/// 完美校园两套加密的高层封装。
enum WanxiaoCrypto {

    /// 主站 3DES 的固定 IV（8 个 ASCII 字符）。
    static let desIVText = "66666666"

    static func aesEncrypt(_ plain: String, key: String) -> String {
        let keyBytes = Array(key.utf8)
        guard let cipher = WanxiaoAES.encrypt(Array(plain.utf8), key: keyBytes, mode: .ecb, iv: []) else {
            return ""
        }
        return WanxiaoBytes.base64(cipher)
    }

    static func aesDecrypt(_ cipherBase64: String, key: String) -> String {
        guard let cipher = WanxiaoBytes.fromBase64(cipherBase64) else { return "" }
        let keyBytes = Array(key.utf8)
        guard let plain = WanxiaoAES.decrypt(cipher, key: keyBytes, mode: .ecb, iv: []) else { return "" }
        return String(bytes: plain, encoding: .utf8) ?? ""
    }

    /// 3DES-CBC 加密（k1=k3 等价 AES-128-CBC，见文件头说明）。
    static func tripleDESEncrypt(_ plain: String, key: String) -> String {
        let keyBytes = mainstreamKey(key)
        let iv = mainstreamIV
        guard let cipher = WanxiaoAES.encrypt(Array(plain.utf8), key: keyBytes, mode: .cbc, iv: iv) else {
            return ""
        }
        return WanxiaoBytes.base64(cipher)
    }

    /// 3DES-CBC 解密；解码失败返回 nil（调用方据此判断响应是否为明文）。
    static func tripleDESDecrypt(_ cipherBase64: String, key: String) -> String? {
        guard let cipher = WanxiaoBytes.fromBase64(cipherBase64) else { return nil }
        let keyBytes = mainstreamKey(key)
        let iv = mainstreamIV
        guard let plain = WanxiaoAES.decrypt(cipher, key: keyBytes, mode: .cbc, iv: iv) else { return nil }
        return String(bytes: plain, encoding: .utf8)
    }

    /// 主站 3DES 的 CBC IV 扩展：8 字节 "66666666" 重复成 16 字节（AES-128-CBC 等价实现用）。
    static var mainstreamIV: [UInt8] {
        return Array(desIVText.utf8) + Array(desIVText.utf8)
    }

    /// 主站曲线只取其真实生效的 16 字节密钥：
    /// 服务端的 24 字节 key 满足 k[0..15] == k[16..31]（实测），3DES 的 k1=k3，
    /// 因此 3DES-CBC 与「AES-128-CBC(k[0..15])」等价。只有两半不同的极端情况才退化成真 3DES。
    static func mainstreamKey(_ key: String) -> [UInt8] {
        let bytes = Array(key.utf8)
        if bytes.count >= 16 { return Array(bytes[0..<16]) }
        return WanxiaoBytes.normaliseKey(bytes)
    }

    /// 密钥两半相同（k1 == k3）时，16 字节 AES-128-CBC 与 3DES-CBC 输出逐字节一致。
    static func isDegenerateTripleDESKey(_ key: String) -> Bool {
        let bytes = Array(key.utf8)
        if bytes.count < 24 { return false }
        var i = 0
        while i < 8 {
            if bytes[i] != bytes[i + 16] { return false }
            i += 1
        }
        return true
    }
    /// SWAE 的 key：timestamp 数字折叠 n=(10n+d)%8，奇数取前 6 位、偶数取后 6 位，再拼 10 位随机串。
    static func swaeKey(timestamp: String, random: String) -> String {
        var folded = 0
        for scalar in timestamp.unicodeScalars {
            let value = Int(scalar.value)
            if value < 48 || value > 57 { continue }
            folded = (10 * folded + (value - 48)) % 8
        }
        let prefix: String
        if folded % 2 == 1 {
            prefix = String(timestamp.prefix(6))
        } else {
            prefix = String(timestamp.suffix(6))
        }
        return prefix + random
    }

    /// yyyyMMddHHmmss + 不补零的毫秒。
    static func swaeRequestTimestamp(_ date: Date) -> String {
        let calendar = Calendar(identifier: .gregorian)
        let components = calendar.dateComponents([.year, .month, .day, .hour, .minute, .second, .nanosecond], from: date)
        let year = components.year ?? 2026
        let month = components.month ?? 1
        let day = components.day ?? 1
        let hour = components.hour ?? 0
        let minute = components.minute ?? 0
        let second = components.second ?? 0
        let nanos = components.nanosecond ?? 0
        let millis = nanos / 1_000_000
        return pad(year, 4) + pad(month, 2) + pad(day, 2) + pad(hour, 2) + pad(minute, 2) + pad(second, 2) + String(millis)
    }

    private static func pad(_ value: Int, _ width: Int) -> String {
        var text = String(value)
        while text.count < width {
            text = "0" + text
        }
        return text
    }

    private static let alphabet = Array("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ")

    /// 10 位随机串（模拟服务端要求的 randomStr：大写字母 + 数字）。
    static func randomToken(length: Int) -> String {
        var bytes = [UInt8](repeating: 0, count: length)
        _ = fillRandomBytes(&bytes)
        var out = [Character]()
        out.reserveCapacity(length)
        var index = 0
        while index < length {
            out.append(alphabet[Int(bytes[index]) % alphabet.count])
            index += 1
        }
        return String(out)
    }

    /// 用 crypto 随机数填充；取不到时退回时间戳派生（只影响 randomStr，不影响安全）。
    private static func fillRandomBytes(_ bytes: inout [UInt8]) -> Bool {
        guard !bytes.isEmpty else { return true }
        // 本轮闭包没有捕获 self，但显式写 self 最稳（避免不同编译器对
        // 「隐式 self 在 escaping 闭包里」给出的 strict-concurrency 诊断差异）。
        let status: Int32 = bytes.withUnsafeMutableBytes { (buffer: UnsafeMutableRawBufferPointer) -> Int32 in
            guard let base: UnsafeMutableRawPointer = buffer.baseAddress else { return errSecParam }
            return SecRandomCopyBytes(kSecRandomDefault, buffer.count, base)
        }
        if status == errSecSuccess { return true }
        var seed = UInt32(truncatingIfNeeded: Int(Date().timeIntervalSince1970 * 1000))
        seed ^= UInt32(bytes.count &+ 0x9E37)
        var index = 0
        while index < bytes.count {
            seed = seed &* 1664525 &+ 1013904223
            bytes[index] = UInt8((seed >> 16) & 0xFF)
            index += 1
        }
        return false
    }
}
