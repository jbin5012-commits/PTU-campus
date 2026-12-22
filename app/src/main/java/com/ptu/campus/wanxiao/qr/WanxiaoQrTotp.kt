package com.ptu.campus.wanxiao.qr

import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 完美校园官方 App 动态码原语的 Kotlin 重建（libCapecHceCore.so 的 SHA-1 分支）。
 *
 * 输入必须由调用方提供：16 字节 dKey、16 字节 eKey、至少 4 字节 snr、毫秒时间戳和窗口分钟数。
 * 返回的 cToken 是原生桥接函数的 26 位返回值。2026-12-22 反编译定论：官方 App 的二维码内容
 * 就是 26 位 cToken（VirtualCardFragment.showOffCode 直接 QRCode().gen(key)，Activity 侧字段名 key26），
 * 自研界面与官方一致使用 cToken 作为二维码载荷；服务端是否接受本机生成的码仍属待验证问题。
 *
 * 实现只进行本地计算，不联网、不读取应用数据、不持久化密钥，也不写日志。
 */
object WanxiaoQrTotp {
    /** 原生代码重排 19 位十进制数时使用的源下标顺序。 */
    private val SORT_ORDER = intArrayOf(
        5, 2, 4, 8, 1, 3, 9, 7, 6, 10, 16, 18, 0, 15, 11, 13, 12, 17, 14,
    )

    /**
     * 一次本地计算的完整结果。
     *
     * 密钥派生字段只供回归比对；toString 刻意不包含任何输入或派生密钥材料。
     */
    data class Result(
        val timestampMs: Long,
        val diff: Float,
        val periodSeconds: Int,
        val seconds: Long,
        val counter: Long,
        val totalSeconds: Int,
        val minOffset: Int,
        val secOffset: Int,
        val cTime: String,
        val hmacSha1: String,
        val d1: Int,
        val cD1: String,
        val cardsnr1: String,
        val cardsnr1Masked: String,
        val cardsnr1K: Long,
        val cNumber19: String,
        val cNumber19Sort: String,
        val cNumber20Sort: String,
        val cQr: String,
        val cDes3Iv: String,
        val cEkeyLast8: String,
        val cDes3Key: String,
        val macBlockHex: String,
        val cMacTmp: String,
        val cMac: String,
        val iMac: Int,
        val cToken: String,
    ) {
        override fun toString(): String =
            "WanxiaoQrTotp.Result(timestampMs=$timestampMs, diff=$diff, " +
                "periodSeconds=$periodSeconds, totalSeconds=$totalSeconds, " +
                "secOffset=$secOffset, d1=$d1, iMac=$iMac, cQr=$cQr, cToken=$cToken)"
    }

    /**
     * 对应 ARM 的 fmul + fcvtzs：先将 diff 舍入到 binary32，再乘 binary32(60) 并截断。
     *
     * @throws IllegalArgumentException 非有限值、非正数，或结果超出非负 Int 范围。
     */
    fun nativePeriodSeconds(diff: Double): Int {
        require(diff.isFinite() && diff > 0.0) { "diff must be a finite number greater than zero" }
        val d32 = diff.toFloat()
        val product = d32 * 60.0f
        require(product.isFinite() && product >= 0.0f) { "diff is outside the binary32 range" }
        require(product <= Int.MAX_VALUE.toFloat()) { "period is outside the supported Int range" }
        return product.toInt()
    }

    /**
     * 从显式密钥材料计算动态码原语。
     *
     * @param dKey 恰好 16 字节，用于 HMAC-SHA1 与卡号混合步骤。
     * @param eKey 恰好 16 字节；前 8 字节是 DES-CBC IV，后 8 字节是 K1，K2 为其逐字节取反。
     * @param snr 至少 4 字节；此重建版本只使用前四字节。
     * @param timestampMs Unix 毫秒时间。官方 180 秒码传入 diff = 3.0f。
     */
    fun generate(
        dKey: ByteArray,
        eKey: ByteArray,
        snr: ByteArray,
        timestampMs: Long,
        diff: Float = 0.1f,
    ): Result {
        require(dKey.size == 16) { "dKey must be exactly 16 bytes" }
        require(eKey.size == 16) { "eKey must be exactly 16 bytes" }
        require(snr.size >= 4) { "snr must contain at least four bytes" }
        require(timestampMs >= 0L) { "timestampMs must be non-negative" }

        val period = nativePeriodSeconds(diff.toDouble())
        require(period > 0) { "diff is too small: native period is zero" }
        val seconds = timestampMs / 1000L
        val counter = seconds / period
        val totalSeconds = (seconds % period).toInt()
        val minOffset = totalSeconds / 60
        val secOffset = totalSeconds % 60

        val cTime = hexUpper(longToBytes(counter))
        val digest = hmacSha1(key = dKey, message = longToBytes(counter))
        val offset = digest.last().toInt() and 0x0F
        val truncated = ((unsigned(digest[offset]) shl 24) or
            (unsigned(digest[offset + 1]) shl 16) or
            (unsigned(digest[offset + 2]) shl 8) or
            unsigned(digest[offset + 3])) and 0x7FFFFFFF
        val d1 = truncated % 1_000_000
        val cD1 = d1.toString().padStart(6, '0')

        // 原生打包 BCD：每个十进制数字占一个半字节；第四个混合字节复用首个 BCD 字节。
        val bcd = ByteArray(3) { index ->
            ((cD1[index * 2].digitToInt() shl 4) or cD1[index * 2 + 1].digitToInt()).toByte()
        }
        val mixed = IntArray(4) { index ->
            unsigned(snr[index]) xor unsigned(bcd[if (index == 3) 0 else index])
        }
        val cardsnr1 = ByteArray(4) { index -> (mixed[index].inv() and 0xFF).toByte() }
        val cardsMasked = ByteArray(4) { index -> (unsigned(cardsnr1[index]) xor secOffset).toByte() }
        val k = ((unsigned(cardsMasked[0]).toLong() shl 24) or
            (unsigned(cardsMasked[1]).toLong() shl 16) or
            (unsigned(cardsMasked[2]).toLong() shl 8) or
            unsigned(cardsMasked[3]).toLong())

        val cNumber19 = "$minOffset${secOffset.toString().padStart(2, '0')}" +
            "${k.toString().padStart(10, '0')}$cD1"
        require(cNumber19.length == 19) {
            "generated cNumber19 has ${cNumber19.length} digits; native permutation requires exactly 19"
        }
        val sort19 = buildString(19) {
            for (index in SORT_ORDER) append(cNumber19[index])
        }
        val qr20 = "0$sort19"

        val iv = eKey.copyOfRange(0, 8)
        val k1 = eKey.copyOfRange(8, 16)
        val k2 = ByteArray(8) { index -> (unsigned(k1[index]).inv() and 0xFF).toByte() }
        // qr20 只包含十进制字符；每两个数字按一个字节解包成 MAC 的十字节输入。
        val macInput = ByteArray(10) { index ->
            ((qr20[index * 2].digitToInt() shl 4) or qr20[index * 2 + 1].digitToInt()).toByte()
        }
        val macBlock = retailMacBlock(macInput, k1, k2, iv)
        val cMac = byteArrayOf(
            (unsigned(macBlock[0]) xor unsigned(macBlock[2])).toByte(),
            (unsigned(macBlock[1]) xor unsigned(macBlock[3])).toByte(),
        )
        val iMac = (unsigned(cMac[0]) shl 8) or unsigned(cMac[1])
        val cToken = "17$sort19${iMac.toString().padStart(5, '0')}"

        return Result(
            timestampMs = timestampMs,
            diff = diff,
            periodSeconds = period,
            seconds = seconds,
            counter = counter,
            totalSeconds = totalSeconds,
            minOffset = minOffset,
            secOffset = secOffset,
            cTime = cTime,
            hmacSha1 = hexLower(digest),
            d1 = d1,
            cD1 = cD1,
            cardsnr1 = hexUpper(cardsnr1),
            cardsnr1Masked = hexUpper(cardsMasked),
            cardsnr1K = k,
            cNumber19 = cNumber19,
            cNumber19Sort = sort19,
            cNumber20Sort = qr20,
            cQr = qr20,
            cDes3Iv = hexUpper(iv),
            cEkeyLast8 = hexUpper(k1),
            cDes3Key = hexUpper(k1 + k2),
            macBlockHex = hexUpper(macBlock),
            cMacTmp = hexUpper(macBlock.copyOfRange(0, 4)),
            cMac = hexUpper(cMac),
            iMac = iMac,
            cToken = cToken,
        )
    }

    private fun hmacSha1(key: ByteArray, message: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key, "HmacSHA1"))
        return mac.doFinal(message)
    }

    /** ISO/IEC 9797-1 MAC algorithm 3：DES-CBC(K1)，末块再经 D(K2)/E(K1)。 */
    private fun retailMacBlock(data: ByteArray, k1: ByteArray, k2: ByteArray, iv: ByteArray): ByteArray {
        require(data.isNotEmpty()) { "MAC input must not be empty" }
        val padded = if (data.size % 8 == 0) data else {
            ByteArray(data.size + (8 - data.size % 8)).also {
                data.copyInto(it)
                it[data.size] = 0x80.toByte()
            }
        }
        val cbc = desCipher("DES/CBC/NoPadding", Cipher.ENCRYPT_MODE, k1, iv).doFinal(padded)
        val last = cbc.copyOfRange(cbc.size - 8, cbc.size)
        val decrypted = desCipher("DES/ECB/NoPadding", Cipher.DECRYPT_MODE, k2, null).doFinal(last)
        return desCipher("DES/ECB/NoPadding", Cipher.ENCRYPT_MODE, k1, null).doFinal(decrypted)
    }

    private fun desCipher(
        transformation: String,
        mode: Int,
        key: ByteArray,
        iv: ByteArray?,
    ): Cipher {
        val cipher = try {
            Cipher.getInstance(transformation)
        } catch (error: GeneralSecurityException) {
            throw IllegalStateException("DES provider is unavailable", error)
        }
        val keySpec = SecretKeySpec(key, "DES")
        if (iv == null) cipher.init(mode, keySpec) else cipher.init(mode, keySpec, IvParameterSpec(iv))
        return cipher
    }

    private fun longToBytes(value: Long): ByteArray = ByteArray(8) { index ->
        (value ushr (56 - index * 8)).toByte()
    }

    private fun unsigned(value: Byte): Int = value.toInt() and 0xFF

    private fun hexLower(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (byte in bytes) {
            val value = unsigned(byte)
            append(HEX_LOWER[value ushr 4])
            append(HEX_LOWER[value and 0x0F])
        }
    }

    private fun hexUpper(bytes: ByteArray): String = hexLower(bytes).uppercase(java.util.Locale.ROOT)

    private const val HEX_LOWER = "0123456789abcdef"
}
