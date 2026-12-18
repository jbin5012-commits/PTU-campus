package com.ptu.campus.net

import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 智能水电 H5（xqh5.17wanxiao.com/userwaterelec）的 SWAEEncryptServlet 报文加解密。
 *
 * 2026-12-18 晚新版协议：请求时间戳为本地 yyyyMMddHHmmss + 不补零的毫秒，
 * 外层 JSON 为 {param, customercode, method}（不再有 command）。
 * 请求：AES-128-ECB/PKCS7(明文, key) → Base64，表单字段 jmData / randomStr / timestamp / method。
 * key = 时间戳按 n=(10n+digit)%8 取奇偶：奇数取前 6 位、偶数取后 6 位，再拼 10 位随机串。
 * 响应：{"randomStr","jmData","timestamp"}，用响应里的时间戳和随机串按同法派生 key 解密。
 * 纯 JVM 实现（java.util.Base64），单测可直接跑。
 */
object WanxiaoSwae {
    const val CUSTOMER_CODE = "1355"
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val TS_SECONDS: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    private val rng = SecureRandom()

    /** 对应新版 app.js 的 F(1)。与毫秒时间戳不同：这是 14 位本地时间后直接拼毫秒数字。 */
    fun requestTimestamp(now: LocalDateTime = LocalDateTime.now()): String =
        now.format(TS_SECONDS) + (now.nano / 1_000_000).toString()

    fun randomStr(len: Int = 10): String {
        val sb = StringBuilder(len)
        repeat(len) { sb.append(ALPHABET[rng.nextInt(ALPHABET.length)]) }
        return sb.toString()
    }

    fun keyFor(timestamp: String, random: String): String {
        var n = 0
        for (ch in timestamp) n = (10 * n + (ch - '0')) % 8
        val prefix = if (n % 2 == 1) timestamp.take(6) else timestamp.takeLast(6)
        return prefix + random
    }

    fun encrypt(plain: String, key: String): String {
        val c = Cipher.getInstance("AES/ECB/PKCS5Padding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"))
        return Base64.getEncoder().encodeToString(c.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    fun decrypt(cipherB64: String, key: String): String {
        val c = Cipher.getInstance("AES/ECB/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"))
        return String(c.doFinal(Base64.getDecoder().decode(cipherB64.trim())), Charsets.UTF_8)
    }

    private fun esc(s: String): String = buildString {
        for (ch in s) when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
        }
    }

    private fun orderedJson(pairs: List<Pair<String, String>>): String =
        pairs.joinToString(",", "{", "}") { (k, v) -> "\"${esc(k)}\":\"${esc(v)}\"" }

    /**
     * 构造 v2 表单字段。业务 param 依次放 cmd、额外参数、account、timestamp；
     * 外层 param / customercode / method；密文字段 jmData。调用方还需带 Authorization 会话 token。
     * 返回 LinkedHashMap 保持字段顺序，值均已就绪可直接提交。
     */
    fun buildRequest(
        cmd: String,
        account: String,
        timestamp: String,
        random: String,
        extra: List<Pair<String, String>> = emptyList(),
    ): Map<String, String> {
        val key = keyFor(timestamp, random)
        val paramPairs = ArrayList<Pair<String, String>>()
        paramPairs.add("cmd" to cmd)
        paramPairs.addAll(extra)
        paramPairs.add("account" to account)
        paramPairs.add("timestamp" to timestamp)
        val paramJson = orderedJson(paramPairs)
        val inner = orderedJson(
            listOf(
                "param" to paramJson,
                "customercode" to CUSTOMER_CODE,
                "method" to cmd,
            )
        )
        val out = LinkedHashMap<String, String>()
        out["jmData"] = encrypt(inner, key)
        out["randomStr"] = random
        out["timestamp"] = timestamp
        out["method"] = cmd
        return out
    }

    /**
     * 解响应信封 {"randomStr","jmData|encryptData","timestamp"} → 外层 {"code_","result_","body","message_"}。
     * 新版正常响应和错误响应均用 jmData；保留 encryptData 仅用于离线分析旧版样本。
     */
    fun decryptEnvelope(responseText: String): org.json.JSONObject {
        val env = org.json.JSONObject(responseText)
        val enc = env.optString("jmData").ifBlank { env.optString("encryptData") }
        require(enc.isNotBlank()) { "响应缺少 encryptData / jmData" }
        val key = keyFor(env.optString("timestamp"), env.optString("randomStr"))
        return org.json.JSONObject(decrypt(enc, key))
    }
}
