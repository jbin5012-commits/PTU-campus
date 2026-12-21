package com.ptu.campus.net

/**
 * 第二课堂 `Authorization` 头的编解码。
 *
 * 2026-12-21 抓包（168 条带鉴权的请求）里这个头的值都是 Base64，解开是**四段**冒号分隔：
 *
 * ```
 * MTc5Nzg2MDYxNjpsSW1ITnBZTk9NbER1TW52OmY4N2Q1NGM1YTNlNTA0NzYyOGUyMmNkZDc2YzcxMGY4OjgzNGZlN2U2MWVhMzQyMWY5YTM3MTEzZmI0ZTA0OWMz
 * → 1797860616 : lImHNpYNOMlDuMnv : f87d54c5a3e5047628e22cdd76c710f8 : 834fe7e61ea3421f9a37113fb4e049c3
 * ```
 *
 * | 段 | 含义 | 观察 |
 * |---|---|---|
 * | 1 | 秒级时间戳 | 与抓包时间同秒，说明每次请求现算（时间窗校验） |
 * | 2 | 16 位随机串 | **同一次页面会话内固定**，跨会话变化 |
 * | 3 | 32 位 hex | 每次请求变化，同一秒内两个不同请求也不同 → 签名 |
 * | 4 | 32 位 hex | **大约 6 小时变化一次**，跨所有会话相同 → 服务端下发的会话盐 / 设备指纹 |
 *
 * 第 3 段的算法没在前端 JS 里直接找到（打包后的 webpack chunk 里做了字符串混淆），
 * 所以本应用**不伪造签名**：
 *  - 拿到了真实的 Authorization（WebView 拦截到的请求头 / 用户粘贴）就原样复用；
 *  - 时间戳超出时间窗时，[SecondClassClient] 不会去改签名，而是用它重新拉一次；
 *    被服务端拒绝时界面提示「重新登录」，不做无限重试。
 */
object SecondClassAuth {

    /** 解出来的四段。任一段缺失时保持空串。 */
    data class Parts(
        val timestamp: String = "",
        val sessionKey: String = "",
        val signature: String = "",
        val salt: String = "",
    ) {
        val isComplete: Boolean get() = sessionKey.isNotBlank() && signature.isNotBlank() && salt.isNotBlank()

        /** 组装成可发送的 Authorization 值。`ts` 为空时沿用原时间戳。 */
        fun encode(ts: String = timestamp): String {
            val parts = listOf(ts, sessionKey, signature, salt)
            // 用 java.util.Base64（minSdk 26 起可用）而不是 android.util.Base64，
            // 这样本类保持纯 JVM 可测，不需要 Robolectric 或 mock。
            return java.util.Base64.getEncoder()
                .encodeToString(parts.joinToString(":").toByteArray(Charsets.UTF_8))
        }

        /** 时间戳对应的毫秒值；解析失败返回 0。 */
        fun timestampMs(): Long = timestamp.toLongOrNull()?.times(1000L) ?: 0L
    }

    /**
     * 解析任意来源的 Authorization 值：允许带 `Bearer ` 前缀，也允许**已经是明文**的四段
     * （用户手抄或调试时粘贴）。
     *
     * @return 解析成功返回 [Parts]，否则 null。
     */
    fun parse(raw: String): Parts? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("Bearer ", ignoreCase = true)) s = s.substring(7).trim()
        val plain = decodeMaybe(s)
        val parts = plain.split(':')
        if (parts.size < 4) return null
        val ts = parts[0].trim()
        // 第一段必须是看起来像秒级时间戳的纯数字，否则说明这段明文不是我们认识的格式。
        if (ts.isEmpty() || !ts.all { it.isDigit() }) return null
        return Parts(
            timestamp = ts,
            sessionKey = parts[1].trim(),
            signature = parts[2].trim(),
            salt = parts[3].trim(),
        )
    }

    /**
     * 是否「看起来像」Authorization：Base64 串解出来是 `数字:...:...:...` 四段。
     * 用于在 WebView 拦截到的请求头里挑出真正的鉴权头（避免误抓 `sec-ch-ua` 之类）。
     */
    fun looksLike(raw: String?): Boolean = raw != null && parse(raw)?.isComplete == true

    /**
     * 是否需要刷新时间戳：超过 [maxAgeMs] 才动。默认 25 分钟——抓包里值的时间戳都在
     * 当秒，说明服务端时间窗很短，但贸然改签名段风险更大，所以只做低频「保鲜」。
     */
    fun needsRefresh(parts: Parts, now: Long = System.currentTimeMillis(), maxAgeMs: Long = 25 * 60_000L): Boolean {
        val t = parts.timestampMs()
        return t <= 0L || now - t > maxAgeMs
    }

    /** 取当前秒级时间戳字符串。 */
    fun nowStamp(now: Long = System.currentTimeMillis()): String = (now / 1000L).toString()

    // ---------------- 持久化（纯函数，供单测） ----------------

    /** 落盘的紧凑写法：`ts|key|sig|salt`，避免 Base64 里的 `:` 与分隔符冲突。 */
    fun serialize(parts: Parts): String =
        listOf(parts.timestamp, parts.sessionKey, parts.signature, parts.salt).joinToString("|")

    /** 读回 [serialize] 的结果；格式不对返回 null。 */
    fun deserialize(raw: String): Parts? {
        val p = raw.split('|')
        if (p.size != 4) return null
        val parts = Parts(p[0].trim(), p[1].trim(), p[2].trim(), p[3].trim())
        return parts.takeIf { it.isComplete }
    }

    private fun decodeMaybe(s: String): String {
        // 明文四段直接用
        if (s.count { it == ':' } >= 3) return s
        return runCatching {
            String(java.util.Base64.getDecoder().decode(s), Charsets.UTF_8)
        }.getOrDefault("")
    }
}
