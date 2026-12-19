package com.ptu.campus.shared.wanxiao

/**
 * 完美校园协议用到的两组对称加密（kotlin common 没有 javax.crypto，这里手写）。
 *
 * - 主站 app.17wanxiao.com：3DES/DESede-CBC/PKCS5Padding，密钥 24 个 ASCII 字符，IV 固定 "66666666"；
 *   iOS(Swift) 侧必须有一份等价实现，Kotlin 这份是「可离线单测的参考实现」，两端结构逐行一致。
 * - 智能水电 SWAE：AES-128-ECB/PKCS7，密钥 16 个 ASCII 字符。
 *
 * 单测向量由 Python `cryptography` 库生成（见 WanxiaoCryptoTest.kt），
 * 其中 AES 向量与 Android 端 WanxiaoEnergyTest 的真实服务端向量一致。
 *
 * 明文/密文一律按 UTF-8 处理；Base64 为标准字母表且带 "=" 填充。
 */
object WanxiaoCrypto {
    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    // ------------------------------------------------------------------ Base64

    fun base64Encode(bytes: ByteArray): String {
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i + 2 < bytes.size) {
            val n = ((bytes[i].toInt() and 0xFF) shl 16) or
                ((bytes[i + 1].toInt() and 0xFF) shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            sb.append(B64_ALPHABET[(n ushr 18) and 0x3F])
            sb.append(B64_ALPHABET[(n ushr 12) and 0x3F])
            sb.append(B64_ALPHABET[(n ushr 6) and 0x3F])
            sb.append(B64_ALPHABET[n and 0x3F])
            i += 3
        }
        val rest = bytes.size - i
        if (rest == 1) {
            val n = (bytes[i].toInt() and 0xFF) shl 16
            sb.append(B64_ALPHABET[(n ushr 18) and 0x3F])
            sb.append(B64_ALPHABET[(n ushr 12) and 0x3F])
            sb.append("==")
        } else if (rest == 2) {
            val n = ((bytes[i].toInt() and 0xFF) shl 16) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
            sb.append(B64_ALPHABET[(n ushr 18) and 0x3F])
            sb.append(B64_ALPHABET[(n ushr 12) and 0x3F])
            sb.append(B64_ALPHABET[(n ushr 6) and 0x3F])
            sb.append('=')
        }
        return sb.toString()
    }

    fun base64Decode(text: String): ByteArray {
        val clean = StringBuilder(text.length)
        for (ch in text) {
            if (ch == '\n' || ch == '\r' || ch == ' ' || ch == '\t') continue
            if (ch == '=') break
            clean.append(ch)
        }
        val n = clean.length
        require(n % 4 != 1) { "Base64 长度非法" }
        val out = ByteArray((n * 3) / 4)
        var outIndex = 0
        var acc = 0
        var bits = 0
        for (i in 0 until n) {
            val v = B64_ALPHABET.indexOf(clean[i])
            require(v >= 0) { "Base64 非法字符 '${clean[i]}'" }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outIndex] = ((acc ushr bits) and 0xFF).toByte()
                outIndex++
            }
        }
        return if (outIndex == out.size) out else out.copyOf(outIndex)
    }

    // ------------------------------------------------------------------ 对外接口

    /** AES-128-ECB/PKCS7 加密，返回 Base64。密钥取 UTF-8 前 16 字节（与 Java SecretKeySpec("AES") 行为一致）。 */
    fun aesEncrypt(plain: String, key: String): String {
        val keyBytes = normalizeKey(key, 16)
        return base64Encode(Aes128.ecbEncrypt(pkcs7Pad(plain.toByteArray(Charsets.UTF_8), 16), keyBytes))
    }

    /** AES-128-ECB/PKCS7 解密，入参为 Base64。 */
    fun aesDecrypt(cipherBase64: String, key: String): String {
        val keyBytes = normalizeKey(key, 16)
        val raw = Aes128.ecbDecrypt(base64Decode(cipherBase64), keyBytes)
        return String(pkcs7Unpad(raw, 16), Charsets.UTF_8)
    }

    /** 3DES(EDE)/CBC/PKCS5 加密，返回 Base64。密钥 24 字节 ASCII，IV 8 字节 ASCII。 */
    fun desEdeEncrypt(plain: String, key: String, iv: String): String {
        val keyBytes = normalizeKey(key, 24)
        return base64Encode(desEdeCbc(pkcs7Pad(plain.toByteArray(Charsets.UTF_8), 8), keyBytes, normalizeKey(iv, 8), true))
    }

    /** 3DES(EDE)/CBC/PKCS5 解密，入参为 Base64。 */
    fun desEdeDecrypt(cipherBase64: String, key: String, iv: String): String {
        val keyBytes = normalizeKey(key, 24)
        val raw = desEdeCbc(base64Decode(cipherBase64), keyBytes, normalizeKey(iv, 8), false)
        return String(pkcs7Unpad(raw, 8), Charsets.UTF_8)
    }

    private fun normalizeKey(key: String, size: Int): ByteArray {
        val raw = key.toByteArray(Charsets.UTF_8)
        require(raw.size >= size) { "密钥长度不足 $size 字节" }
        return if (raw.size == size) raw else raw.copyOf(size)
    }

    private fun pkcs7Pad(data: ByteArray, block: Int): ByteArray {
        val pad = block - (data.size % block)
        val out = ByteArray(data.size + pad)
        data.copyInto(out, 0)
        for (i in 0 until pad) out[data.size + i] = pad.toByte()
        return out
    }

    private fun pkcs7Unpad(data: ByteArray, block: Int): ByteArray {
        if (data.isEmpty()) return data
        val pad = data[data.size - 1].toInt() and 0xFF
        if (pad <= 0 || pad > block || pad > data.size) return data
        for (i in (data.size - pad) until data.size) {
            if ((data[i].toInt() and 0xFF) != pad) return data
        }
        return data.copyOf(data.size - pad)
    }

    // ------------------------------------------------------------------ 3DES/CBC

    private fun desEdeCbc(input: ByteArray, key: ByteArray, iv: ByteArray, encrypt: Boolean): ByteArray {
        require(input.size % 8 == 0) { "3DES 输入不是 8 字节对齐" }
        val k1 = readLong(key, 0)
        val k2 = readLong(key, 8)
        val k3 = readLong(key, 16)
        var prev = readLong(iv, 0)
        val out = ByteArray(input.size)
        var offset = 0
        while (offset < input.size) {
            val block = readLong(input, offset)
            val processed = if (encrypt) {
                val plain = block xor prev
                val cipher = Des.crypt(Des.crypt(Des.crypt(plain, k1, false), k2, true), k3, false)
                prev = cipher
                cipher
            } else {
                val plain = Des.crypt(Des.crypt(Des.crypt(block, k3, true), k2, false), k1, true)
                val value = plain xor prev
                prev = block
                value
            }
            writeLong(processed, out, offset)
            offset += 8
        }
        return out
    }

    private fun readLong(bytes: ByteArray, offset: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (bytes[offset + i].toLong() and 0xFF)
        return v
    }

    private fun writeLong(value: Long, out: ByteArray, offset: Int) {
        for (i in 0 until 8) out[offset + i] = ((value ushr (56 - 8 * i)) and 0xFF).toByte()
    }
}

/**
 * AES-128（ECB 模式），S 盒运行期由 GF(2^8) 逆元 + 仿射变换生成，避免手抄 256 项表出错。
 */
internal object Aes128 {
    private val sbox = IntArray(256)
    private val invSbox = IntArray(256)

    init {
        val exp = IntArray(512)
        val log = IntArray(256)
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x xor xtime(x)
        }
        for (i in 255 until 512) exp[i] = exp[i - 255]
        for (a in 0 until 256) {
            val inv = if (a == 0) 0 else exp[255 - log[a]]
            sbox[a] = (inv xor rotl8(inv, 1) xor rotl8(inv, 2) xor rotl8(inv, 3) xor rotl8(inv, 4) xor 0x63) and 0xFF
        }
        for (a in 0 until 256) invSbox[sbox[a]] = a
    }

    private fun xtime(v: Int): Int = ((v shl 1) xor (if (v and 0x80 != 0) 0x1b else 0)) and 0xFF

    private fun rotl8(v: Int, n: Int): Int = ((v shl n) or (v ushr (8 - n))) and 0xFF

    /** GF(2^8) 乘法，用于 MixColumns / InvMixColumns。 */
    fun gmul(a0: Int, b0: Int): Int {
        var a = a0 and 0xFF
        var b = b0 and 0xFF
        var p = 0
        repeat(8) {
            if (b and 1 != 0) p = p xor a
            val hi = a and 0x80
            a = (a shl 1) and 0xFF
            if (hi != 0) a = a xor 0x1b
            b = b ushr 1
        }
        return p and 0xFF
    }

    fun ecbEncrypt(input: ByteArray, key: ByteArray): ByteArray {
        require(input.size % 16 == 0) { "AES 输入不是 16 字节对齐" }
        val rk = expandKey(key)
        val out = ByteArray(input.size)
        val block = ByteArray(16)
        var offset = 0
        while (offset < input.size) {
            input.copyInto(block, 0, offset, offset + 16)
            encryptBlock(block, rk)
            block.copyInto(out, offset)
            offset += 16
        }
        return out
    }

    fun ecbDecrypt(input: ByteArray, key: ByteArray): ByteArray {
        require(input.size % 16 == 0) { "AES 输入不是 16 字节对齐" }
        val rk = expandKey(key)
        val out = ByteArray(input.size)
        val block = ByteArray(16)
        var offset = 0
        while (offset < input.size) {
            input.copyInto(block, 0, offset, offset + 16)
            decryptBlock(block, rk)
            block.copyInto(out, offset)
            offset += 16
        }
        return out
    }

    /** 128-bit 密钥扩展 → 176 字节轮密钥（11 组）。 */
    private fun expandKey(key: ByteArray): IntArray {
        val rk = IntArray(176)
        for (i in 0 until 16) rk[i] = key[i].toInt() and 0xFF
        var generated = 16
        var rcon = 1
        val temp = IntArray(4)
        while (generated < 176) {
            for (i in 0 until 4) temp[i] = rk[generated - 4 + i]
            if (generated % 16 == 0) {
                val t0 = temp[0]
                temp[0] = sbox[temp[1]]
                temp[1] = sbox[temp[2]]
                temp[2] = sbox[temp[3]]
                temp[3] = sbox[t0]
                temp[0] = temp[0] xor rcon
                rcon = xtime(rcon)
            }
            for (i in 0 until 4) {
                rk[generated] = rk[generated - 16] xor temp[i]
                generated++
            }
        }
        return rk
    }

    private fun addRoundKey(state: ByteArray, rk: IntArray, round: Int) {
        val base = round * 16
        for (i in 0 until 16) state[i] = (state[i].toInt() xor rk[base + i]).toByte()
    }

    private fun subBytes(state: ByteArray) {
        for (i in 0 until 16) state[i] = sbox[state[i].toInt() and 0xFF].toByte()
    }

    private fun invSubBytes(state: ByteArray) {
        for (i in 0 until 16) state[i] = invSbox[state[i].toInt() and 0xFF].toByte()
    }

    private fun shiftRows(state: ByteArray) {
        var t = state[1]
        state[1] = state[5]
        state[5] = state[9]
        state[9] = state[13]
        state[13] = t
        val t20 = state[2]
        val t21 = state[6]
        state[2] = state[10]
        state[6] = state[14]
        state[10] = t20
        state[14] = t21
        t = state[15]
        state[15] = state[11]
        state[11] = state[7]
        state[7] = state[3]
        state[3] = t
    }

    private fun invShiftRows(state: ByteArray) {
        var t = state[13]
        state[13] = state[9]
        state[9] = state[5]
        state[5] = state[1]
        state[1] = t
        val t20 = state[2]
        val t21 = state[6]
        state[2] = state[10]
        state[6] = state[14]
        state[10] = t20
        state[14] = t21
        t = state[3]
        state[3] = state[7]
        state[7] = state[11]
        state[11] = state[15]
        state[15] = t
    }

    private fun mixColumns(state: ByteArray) {
        for (c in 0 until 4) {
            val i = c * 4
            val a0 = state[i].toInt() and 0xFF
            val a1 = state[i + 1].toInt() and 0xFF
            val a2 = state[i + 2].toInt() and 0xFF
            val a3 = state[i + 3].toInt() and 0xFF
            state[i] = (gmul(a0, 2) xor gmul(a1, 3) xor a2 xor a3).toByte()
            state[i + 1] = (a0 xor gmul(a1, 2) xor gmul(a2, 3) xor a3).toByte()
            state[i + 2] = (a0 xor a1 xor gmul(a2, 2) xor gmul(a3, 3)).toByte()
            state[i + 3] = (gmul(a0, 3) xor a1 xor a2 xor gmul(a3, 2)).toByte()
        }
    }

    private fun invMixColumns(state: ByteArray) {
        for (c in 0 until 4) {
            val i = c * 4
            val a0 = state[i].toInt() and 0xFF
            val a1 = state[i + 1].toInt() and 0xFF
            val a2 = state[i + 2].toInt() and 0xFF
            val a3 = state[i + 3].toInt() and 0xFF
            state[i] = (gmul(a0, 14) xor gmul(a1, 11) xor gmul(a2, 13) xor gmul(a3, 9)).toByte()
            state[i + 1] = (gmul(a0, 9) xor gmul(a1, 14) xor gmul(a2, 11) xor gmul(a3, 13)).toByte()
            state[i + 2] = (gmul(a0, 13) xor gmul(a1, 9) xor gmul(a2, 14) xor gmul(a3, 11)).toByte()
            state[i + 3] = (gmul(a0, 11) xor gmul(a1, 13) xor gmul(a2, 9) xor gmul(a3, 14)).toByte()
        }
    }

    private fun encryptBlock(state: ByteArray, rk: IntArray) {
        addRoundKey(state, rk, 0)
        for (round in 1..9) {
            subBytes(state)
            shiftRows(state)
            mixColumns(state)
            addRoundKey(state, rk, round)
        }
        subBytes(state)
        shiftRows(state)
        addRoundKey(state, rk, 10)
    }

    private fun decryptBlock(state: ByteArray, rk: IntArray) {
        addRoundKey(state, rk, 10)
        for (round in 9 downTo 1) {
            invShiftRows(state)
            invSubBytes(state)
            addRoundKey(state, rk, round)
            invMixColumns(state)
        }
        invShiftRows(state)
        invSubBytes(state)
        addRoundKey(state, rk, 0)
    }
}

/**
 * 单 DES（3DES 由 EDE 三次调用组装）。位序沿用 FIPS 46-3：表中第 1 位是 64 位块的最高位。
 */
internal object Des {
    private val PC1 = intArrayOf(
        57, 49, 41, 33, 25, 17, 9, 1,
        58, 50, 42, 34, 26, 18, 10, 2,
        59, 51, 43, 35, 27, 19, 11, 3,
        60, 52, 44, 36, 63, 55, 47, 39,
        31, 23, 15, 7, 62, 54, 46, 38,
        30, 22, 14, 6, 61, 53, 45, 37,
        29, 21, 13, 5, 28, 20, 12, 4,
    )

    private val PC2 = intArrayOf(
        14, 17, 11, 24, 1, 5,
        3, 28, 15, 6, 21, 10,
        23, 19, 12, 4, 26, 8,
        16, 7, 27, 20, 13, 2,
        41, 52, 31, 37, 47, 55,
        30, 40, 51, 45, 33, 48,
        44, 49, 39, 56, 34, 53,
        46, 42, 50, 36, 29, 32,
    )

    private val SHIFTS = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)

    private val IP = intArrayOf(
        58, 50, 42, 34, 26, 18, 10, 2,
        60, 52, 44, 36, 28, 20, 12, 4,
        62, 54, 46, 38, 30, 22, 14, 6,
        64, 56, 48, 40, 32, 24, 16, 8,
        57, 49, 41, 33, 25, 17, 9, 1,
        59, 51, 43, 35, 27, 19, 11, 3,
        61, 53, 45, 37, 29, 21, 13, 5,
        63, 55, 47, 39, 31, 23, 15, 7,
    )

    private val FP = intArrayOf(
        40, 8, 48, 16, 56, 24, 64, 32,
        39, 7, 47, 15, 55, 23, 63, 31,
        38, 6, 46, 14, 54, 22, 62, 30,
        37, 5, 45, 13, 53, 21, 61, 29,
        36, 4, 44, 12, 52, 20, 60, 28,
        35, 3, 43, 11, 51, 19, 59, 27,
        34, 2, 42, 10, 50, 18, 58, 26,
        33, 1, 41, 9, 49, 17, 57, 25,
    )

    private val E = intArrayOf(
        32, 1, 2, 3, 4, 5,
        4, 5, 6, 7, 8, 9,
        8, 9, 10, 11, 12, 13,
        12, 13, 14, 15, 16, 17,
        16, 17, 18, 19, 20, 21,
        20, 21, 22, 23, 24, 25,
        24, 25, 26, 27, 28, 29,
        28, 29, 30, 31, 32, 1,
    )

    private val P = intArrayOf(
        16, 7, 20, 21, 29, 12, 28, 17,
        1, 15, 23, 26, 5, 18, 31, 10,
        2, 8, 24, 14, 32, 27, 3, 9,
        19, 13, 30, 6, 22, 11, 4, 25,
    )

    private val S = arrayOf(
        intArrayOf(
            14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7,
            0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8,
            4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0,
            15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13,
        ),
        intArrayOf(
            15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10,
            3, 13, 4, 7, 15, 2, 8, 14, 12, 0, 1, 10, 6, 9, 11, 5,
            0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15,
            13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9,
        ),
        intArrayOf(
            10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8,
            13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1,
            13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7,
            1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12,
        ),
        intArrayOf(
            7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15,
            13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9,
            10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4,
            3, 15, 0, 6, 10, 1, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14,
        ),
        intArrayOf(
            2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9,
            14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6,
            4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14,
            11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3,
        ),
        intArrayOf(
            12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11,
            10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8,
            9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6,
            4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13,
        ),
        intArrayOf(
            4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1,
            13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6,
            1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2,
            6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12,
        ),
        intArrayOf(
            13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7,
            1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2,
            7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8,
            2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11,
        ),
    )

    /** 按 FIPS 表重排位；table 中第 i 项表示取输入的从高位起第 table[i] 位。 */
    private fun permute(input: Long, table: IntArray, inputBits: Int): Long {
        var out = 0L
        for (i in table.indices) {
            val bit = (input ushr (inputBits - table[i])) and 1L
            out = (out shl 1) or bit
        }
        return out
    }

    private fun rotate28(value: Long, shift: Int): Long {
        val mask = 0xFFFFFFFL
        val left = (value shl shift) and mask
        val right = (value ushr (28 - shift)) and mask
        return left or right
    }

    private fun subkeys(key: Long): LongArray {
        val pc1 = permute(key, PC1, 64)
        var c = (pc1 ushr 28) and 0xFFFFFFFL
        var d = pc1 and 0xFFFFFFFL
        val out = LongArray(16)
        for (round in 0 until 16) {
            c = rotate28(c, SHIFTS[round])
            d = rotate28(d, SHIFTS[round])
            out[round] = permute((c shl 28) or d, PC2, 56)
        }
        return out
    }

    private fun feistel(half: Long, subkey: Long): Long {
        val expanded = permute(half, E, 32) xor subkey
        var out = 0L
        for (i in 0 until 8) {
            val six = ((expanded ushr (42 - 6 * i)) and 0x3F).toInt()
            val row = ((six and 0x20) ushr 4) or (six and 0x1)
            val col = (six ushr 1) and 0x0F
            out = (out shl 4) or (S[i][row * 16 + col].toLong() and 0x0F)
        }
        return permute(out, P, 32)
    }

    /** 单 DES 块运算；decrypt=true 时倒序使用子密钥。 */
    fun crypt(block: Long, key: Long, decrypt: Boolean): Long {
        val ks = subkeys(key)
        val initial = permute(block, IP, 64)
        var l = (initial ushr 32) and 0xFFFFFFFFL
        var r = initial and 0xFFFFFFFFL
        for (round in 0 until 16) {
            val k = if (decrypt) ks[15 - round] else ks[round]
            val f = feistel(r, k)
            val nextL = r
            val nextR = l xor f
            l = nextL
            r = nextR
        }
        // 最后交换左右两半再走逆初始置换
        val preOutput = ((r and 0xFFFFFFFFL) shl 32) or (l and 0xFFFFFFFFL)
        return permute(preOutput, FP, 64)
    }
}
