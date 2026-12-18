package com.ptu.campus.net

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 智能水电（完美校园 App 内嵌 H5：xqh5.17wanxiao.com/userwaterelecmini）的 SWAEEncryptServlet 报文加解密。
 *
 * 请求：AES-128-ECB/PKCS7(明文, key) → Base64，表单字段 encryptData / randomStr / timestamp / method。
 * key = 时间戳按 n=(10n+digit)%8 取奇偶：奇数取前 6 位、偶数取后 6 位，再拼 10 位随机串。
 * 响应：{"randomStr","encryptData","timestamp"}，用响应里的时间戳和随机串按同法派生 key 解密。
 * 纯 JVM 实现（java.util.Base64），单测可直接跑。
 */
object WanxiaoSwae {
    const val CUSTOMER_CODE = "1355"
    const val COMMAND = "JBSWaterElecService"
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val rng = SecureRandom()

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
     * 构造表单字段。param 内层固定 cmd / account / timestamp 开头，其余参数按给定顺序追加。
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
        paramPairs.add("account" to account)
        paramPairs.add("timestamp" to timestamp)
        paramPairs.addAll(extra)
        val paramJson = orderedJson(paramPairs)
        val inner = orderedJson(
            listOf(
                "param" to paramJson,
                "customercode" to CUSTOMER_CODE,
                "method" to cmd,
                "command" to COMMAND,
            )
        )
        val out = LinkedHashMap<String, String>()
        out["encryptData"] = encrypt(inner, key)
        out["randomStr"] = random
        out["timestamp"] = timestamp
        out["method"] = cmd
        return out
    }

    /**
     * 解响应信封 {"randomStr","encryptData|jmData","timestamp"} → 外层 {"code_","result_","body","message_"}。
     * 线上两种字段名都见过：正常业务信封叫 encryptData，未授权 / 客户编码缺失等错误信封
     * （2026-12-18 实测 xqh5）叫 jmData，所以两个都认。
     */
    fun decryptEnvelope(responseText: String): org.json.JSONObject {
        val env = org.json.JSONObject(responseText)
        val enc = env.optString("encryptData").ifBlank { env.optString("jmData") }
        require(enc.isNotBlank()) { "响应缺少 encryptData / jmData" }
        val key = keyFor(env.optString("timestamp"), env.optString("randomStr"))
        return org.json.JSONObject(decrypt(enc, key))
    }
}
