package com.ptu.campus.shared.wanxiao

/**
 * 智能水电 SWAEEncryptServlet 的报文构造（v2 协议，2026-12-18 实测）。
 *
 * 请求：AES-128-ECB/PKCS7(明文, key) → Base64，表单字段 jmData / randomStr / timestamp / method；
 * 明文 = {"param":"<param 的 JSON 字符串>","customercode":"1355","method":"<cmd>"}
 * param = {"cmd":<cmd>, <extra…>, "account":<outid>, "timestamp":<ts>}
 *
 * key 派生：把 timestamp 的每个数字按 n=(10n+digit)%8 折叠，
 * 奇数取 timestamp 前 6 位、偶数取后 6 位，再拼 10 位随机串 → 共 16 个 ASCII 字符。
 *
 * 响应信封 {"randomStr","timestamp","jmData"|"encryptData"}，用响应里的时间戳/随机串按同法派生 key 解密。
 */
object WanxiaoSwae {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    /** 请求时间戳 = 本地 yyyyMMddHHmmss + 不补零的毫秒。 */
    fun requestTimestamp(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int, milli: Int): String {
        val sb = StringBuilder()
        pad4(sb, year)
        pad2(sb, month)
        pad2(sb, day)
        pad2(sb, hour)
        pad2(sb, minute)
        pad2(sb, second)
        sb.append(milli.toString())
        return sb.toString()
    }

    private fun pad2(sb: StringBuilder, value: Int) {
        if (value < 10) sb.append('0')
        sb.append(value)
    }

    private fun pad4(sb: StringBuilder, value: Int) {
        if (value < 1000) sb.append('0')
        if (value < 100) sb.append('0')
        if (value < 10) sb.append('0')
        sb.append(value)
    }

    fun keyFor(timestamp: String, random: String): String {
        var n = 0
        for (ch in timestamp) {
            if (ch < '0' || ch > '9') continue
            n = (10 * n + (ch - '0')) % 8
        }
        val prefix = if (n % 2 == 1) timestamp.take(6) else timestamp.takeLast(6)
        return prefix + random
    }

    /** 兼容旧调用名：AES 加密。 */
    fun encrypt(plain: String, key: String): String = WanxiaoCrypto.aesEncrypt(plain, key)

    /** 兼容旧调用名：AES 解密。 */
    fun decrypt(cipherBase64: String, key: String): String = WanxiaoCrypto.aesDecrypt(cipherBase64, key)

    fun randomStr(length: Int, seed: Int): String {
        var state = if (seed == 0) 20261218 else seed
        val sb = StringBuilder(length)
        repeat(length) {
            state = (state * 1103515245 + 12345) and 0x7FFFFFFF
            sb.append(ALPHABET[state % ALPHABET.length])
        }
        return sb.toString()
    }

    /** 构造 v2 表单字段（顺序固定 jmData / randomStr / timestamp / method）。 */
    fun buildRequest(
        cmd: String,
        account: String,
        timestamp: String,
        random: String,
        extra: List<Pair<String, String>>,
    ): List<Pair<String, String>> {
        val key = keyFor(timestamp, random)
        val paramPairs = ArrayList<Pair<String, String>>()
        paramPairs.add("cmd" to cmd)
        paramPairs.addAll(extra)
        paramPairs.add("account" to account)
        paramPairs.add("timestamp" to timestamp)
        val paramJson = WanxiaoProtocol.jsonObject(paramPairs)
        val inner = WanxiaoProtocol.jsonObject(
            listOf(
                "param" to paramJson,
                "customercode" to WanxiaoSpec.SWAE_CUSTOMER_CODE,
                "method" to cmd,
            )
        )
        val fields = ArrayList<Pair<String, String>>()
        fields.add("jmData" to WanxiaoCrypto.aesEncrypt(inner, key))
        fields.add("randomStr" to random)
        fields.add("timestamp" to timestamp)
        fields.add("method" to cmd)
        return fields
    }

    /** 解响应信封 → 外层 {"code_","result_","body","message_"}。 */
    fun decryptEnvelope(responseText: String): JsonValue.Obj {
        val root = JsonValueLite.parseOrNull(responseText)
            ?: throw WanxiaoError.protocol("SWAE 信封不是 JSON：${responseText.take(80)}")
        val env = root as? JsonValue.Obj ?: throw WanxiaoError.protocol("SWAE 信封不是对象")
        // 注意：JsonValue 是宽松解析，对象里多余的键会让 str("jmData") 落到第一个字符串值上，
        // 所以这里按「键存在」判断，而不是按取到的值判断。
        val encrypted = if (env.has("jmData")) env.str("jmData") else env.str("encryptData")
        if (!env.has("jmData") && !env.has("encryptData")) {
            throw WanxiaoError.protocol("SWAE 响应缺少 jmData/encryptData")
        }
        if (encrypted.isBlank()) throw WanxiaoError.protocol("SWAE 响应密文字段为空")
        val key = keyFor(env.str("timestamp"), env.str("randomStr"))
        val plain = try {
            WanxiaoCrypto.aesDecrypt(encrypted, key)
        } catch (e: IllegalArgumentException) {
            throw WanxiaoError.protocol("SWAE 响应解密失败：${e.message}")
        }
        val decoded = JsonValueLite.parseOrNull(plain)
            ?: throw WanxiaoError.protocol("SWAE 解密结果不是 JSON：${plain.take(80)}")
        return decoded as? JsonValue.Obj ?: throw WanxiaoError.protocol("SWAE 解密结果不是对象")
    }

    /** 表单编码（application/x-www-form-urlencoded，空格编码为 %20，与 android.net.Uri 不同也无妨）。 */
    fun formEncode(fields: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        fields.forEachIndexed { index, pair ->
            if (index > 0) sb.append('&')
            sb.append(percentEncode(pair.first)).append('=').append(percentEncode(pair.second))
        }
        return sb.toString()
    }

    fun percentEncode(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size * 3)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            val ch = v.toChar()
            if ((ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') || ch == '-' || ch == '_' || ch == '.' || ch == '~') {
                sb.append(ch)
            } else {
                sb.append('%')
                sb.append(HEX[v shr 4])
                sb.append(HEX[v and 0x0F])
            }
        }
        return sb.toString()
    }

    private const val HEX = "0123456789ABCDEF"
}
