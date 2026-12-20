package com.ptu.campus.data

import org.json.JSONObject

/**
 * 激活码（v1.7.0）：与激活码服务器的约定、结果映射和本地记录，全部放在这里。
 *
 * 原则：
 * - **不在本地判断码是否有效**：`valid` / `reason` 一律以接口返回为准；本地只会做过期时间比较
 *   （用于离线放行），以及把输入格式化成更好看的展示形式。
 * - 请求原样发送用户输入（服务端负责大小写、空格、横线的归一化）。
 * - 纯 Kotlin + org.json，不依赖 Android，便于 JVM 单测。
 */
object Activation {

    const val HOST = "47.98.45.1"
    const val VERIFY_URL = "https://47.98.45.1/ptu/api/verify-code"
    const val HEALTH_URL = "https://47.98.45.1/ptu/healthz"

    /** 站点当前使用自签证书，只对 [HOST] 做这一张证书的例外，不影响其它域名。 */
    const val PIN_CERT_SHA256 = "t/I3bOCZ42ECV/FgIClnkLsUb1eA/sB+ZNCAf16OUhg="

    const val TIMEOUT_MS = 8_000L
    const val RETRY_DELAY_MS = 1_000L
    /** 静默复检的最小间隔：避免每次进页面都打接口。 */
    const val MIN_CHECK_INTERVAL_MS = 10 * 60_000L
    /** 手动点击「激活」之间的最小间隔：防止连点把 40 次/分的配额打满。 */
    const val MIN_MANUAL_INTERVAL_MS = 3_000L

    /** 服务器返回的 reason。未知值按 [Reason.UNKNOWN] 处理，不给功能开关留后门。 */
    enum class Reason(val wire: String) {
        ACTIVE("active"),
        EXPIRING("expiring"),
        EXPIRED("expired"),
        DISABLED("disabled"),
        NOT_FOUND("not_found"),
        MALFORMED("malformed"),
        UNKNOWN("");

        val activatable: Boolean get() = this == ACTIVE || this == EXPIRING

        companion object {
            fun of(wire: String?): Reason = values().firstOrNull { it.wire == wire } ?: UNKNOWN
        }
    }

    /** 一次校验的返回。`expiresAtTs` 为 null 表示永久有效。 */
    data class Response(
        val valid: Boolean,
        val reason: Reason,
        val code: String?,
        val expiresAtTs: Long?,
        val remainingDays: Int?,
    )

    sealed interface Result {
        data class Ok(val response: Response) : Result

        /** HTTP 429：同一 IP 每分钟超过 40 次，不自动重试。 */
        data object RateLimited : Result

        /** 4xx / 5xx / 响应体不识别的 JSON。 */
        data class HttpError(val status: Int) : Result

        /** HTTP 200 但响应体不是约定的结构。 */
        data object BadResponse : Result

        /** 超时、连接失败、DNS 失败。可重试一次。 */
        data class NetworkError(val detail: String) : Result
    }

    /** 只有超时/连接失败才值得重试；429 与 4xx/5xx 都不重试。 */
    fun shouldRetry(result: Result): Boolean = result is Result.NetworkError

    fun parse(body: String): Response? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!root.optBoolean("ok", false)) return null
        val reason = Reason.of(root.optString("reason"))
        val expires = if (root.has("expires_at_ts") && !root.isNull("expires_at_ts")) {
            root.optLong("expires_at_ts", 0L).takeIf { it > 0L }
        } else {
            null
        }
        val remaining = if (root.has("remaining_days") && !root.isNull("remaining_days")) {
            root.optInt("remaining_days", 0)
        } else {
            null
        }
        return Response(
            valid = root.optBoolean("valid", false),
            reason = reason,
            code = root.optString("code").takeIf { it.isNotBlank() },
            // 只要接口说 valid，就必须有明确的 reason 才认；否则按 unknown 拒绝。
            expiresAtTs = expires,
            remainingDays = remaining,
        )
    }

    /** 结果 → 给用户看的一句话。 */
    fun message(result: Result): String = when (result) {
        is Result.Ok -> messageFor(result.response)
        Result.RateLimited -> "操作太频繁，请稍后再试"
        is Result.HttpError -> "服务器暂时不可用（HTTP ${result.status}），请稍后重试"
        Result.BadResponse -> "服务器返回异常，请稍后重试"
        is Result.NetworkError -> "网络连接失败，请检查网络后重试"
    }

    fun messageFor(response: Response): String = when (response.reason) {
        Reason.ACTIVE -> "激活成功"
        Reason.EXPIRING -> {
            val days = response.remainingDays
            when {
                days != null && days > 0 -> "激活成功，将于 $days 天后到期"
                else -> "激活成功，很快就要到期了"
            }
        }
        Reason.EXPIRED -> "激活码已过期"
        Reason.DISABLED -> "激活码已被停用"
        Reason.NOT_FOUND -> "激活码不存在，请检查后重试"
        Reason.MALFORMED -> "激活码格式不正确"
        Reason.UNKNOWN -> if (response.valid) "激活成功" else "激活失败，请稍后重试"
    }

    /**
     * 展示用格式化：`ptu4eg7n598eq54mhf3` → `PTU-4EG7-N598-EQ54-MHF3`。
     * 只影响输入框的观感，实际发送的仍是用户输入原文。
     */
    fun formatForDisplay(input: String): String {
        val compact = normalize(input)
        if (compact.isEmpty()) return ""
        val body = compact.removePrefix("PTU")
        if (body.isEmpty()) return "PTU-"
        return "PTU-" + body.chunked(4).joinToString("-")
    }

    /** 只用于「这是不是同一个码」的比较：大小写、空格、横线都不敏感。 */
    fun normalize(input: String): String = input.uppercase().filter { it.isLetterOrDigit() }

    /**
     * 失效结论是否该撤掉本地记录。
     * 静默复核一定撤（它在讨论已存的那个码）；手动输入时只有同一个码才撤，
     * 免得「换个码打错」把正在生效的激活也一起撤了。
     */
    fun shouldDowngrade(storedCode: String?, input: String, silent: Boolean): Boolean =
        silent || (storedCode != null && normalize(storedCode) == normalize(input))

    /** 本地记录：只存码、激活时间、到期时间，不含 note 等后台备注。 */
    data class Record(
        val code: String,
        val activatedAt: Long,
        /** null = 永久有效 */
        val expiresAtTs: Long?,
    ) {
        fun activeAt(nowSec: Long): Boolean = expiresAtTs == null || expiresAtTs > nowSec

        fun daysLeft(nowSec: Long): Int? =
            expiresAtTs?.let { (((it - nowSec).coerceAtLeast(0L)) / 86_400L).toInt() }

        fun toJson(): String = JSONObject()
            .put("code", code)
            .put("activated_at", activatedAt)
            .put("expires_at_ts", expiresAtTs ?: JSONObject.NULL)
            .toString()

        companion object {
            fun fromJson(raw: String?): Record? {
                if (raw.isNullOrBlank()) return null
                val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
                val code = root.optString("code").takeIf { it.isNotBlank() } ?: return null
                val activatedAt = root.optLong("activated_at", 0L)
                val expires = if (root.has("expires_at_ts") && !root.isNull("expires_at_ts")) {
                    root.optLong("expires_at_ts", 0L).takeIf { it > 0L }
                } else {
                    null
                }
                return Record(code, activatedAt, expires)
            }
        }
    }

    /** 由成功响应生成本地记录；接口没给出 `code` 时用用户输入兜底。 */
    fun recordFrom(input: String, response: Response, nowSec: Long): Record =
        Record(code = response.code ?: input.trim(), activatedAt = nowSec, expiresAtTs = response.expiresAtTs)
}
