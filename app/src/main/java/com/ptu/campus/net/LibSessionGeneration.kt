package com.ptu.campus.net

/**
 * 用户主动退出登录后，在途请求的迟到结果必须整体作废。
 *
 * 1.9.4 的两个现场：
 *  - 空间和预约并行加载时，同一次网关抖动产生两个 401，被算成两次 strike，
 *    第二次直接把会话清掉（用户明明什么都没做错）；
 *  - 退出登录后，退出前发出的请求才带着 401 回来，`expireSession()` 还会用
 *    `CookieManager` 里的 CAS 会话续期，把刚退出的用户又「复活」成登录态。
 *
 * 这里用「代次（generation）」把两件事一起解决：
 *  - 每一份会话（登录、续期、恢复）都有唯一的 [SessionToken]；
 *  - 一个 [SessionToken] 只在**产生它的那一代**里有效，退出登录会换代，
 *    旧代里的任何迟到回调（401 / 成功 / 续期）都不再影响新会话；
 *  - 同一代里同一 token 的并行 401 共用一次 strike（[UnauthorizedTracker]）。
 *
 * 纯逻辑、无 Android 依赖，JVM 单测可以直接跑。
 */
object LibSessionGeneration {

    /** 一份会话的身份：token + 代次。 */
    data class SessionToken(val token: String, val generation: Long) {
        val hasToken: Boolean get() = token.isNotBlank()
    }

    /**
     * 代次计数器。
     *
     * 单独的类（而不是 top-level 变量）是为了让 [com.ptu.campus.ui.LibraryController]
     * 在退出 / 重新登录时能真正「换代」，单测里也能独立实例化。
     */
    class Counter(start: Long = 0L) {
        private var value: Long = start

        @Synchronized
        fun next(): Long {
            value += 1
            return value
        }

        @Synchronized
        fun current(): Long = value
    }

    /**
     * `token + 当前代次` 是否仍然有效。
     *
     * 旧代次的回调（退出登录后在途请求、或续期前发出的请求）一律返回 false，
     * 调用方据此**什么都不做**：不续期、不 dispose 会话、不写 UI。
     */
    fun isCurrent(current: SessionToken?, token: String, generation: Long): Boolean {
        if (current == null) return false
        if (current.generation != generation) return false
        return token.isBlank() || current.token == token
    }

    /**
     * 同一代内「同一 token 的并行 401 只记一次 strike」的闸门。
     *
     * 不是简单的 `AtomicBoolean`：一次 401 处理完之后要放开（否则下一次真 401
     * 就永远记不上），但**同一批并行请求**必须只算一次。做法是按 token 记「上一次计入
     * strike 的时刻」，在 [inFlightWindowMs] 之内再来的同 token 401 直接视为同一次。
     */
    class UnauthorizedTracker(
        /** 同 token 的 401 在这段时间内只记一次（并行请求的窗口）。 */
        val inFlightWindowMs: Long = 2_000L,
    ) {
        private var lastToken: String = ""
        private var lastGeneration: Long = -1L
        private var lastAt: Long = Long.MIN_VALUE

        /**
         * 这次 401 该不该计入 strike。
         *
         * 返回 false 表示「同一 token、同一代、刚从 401 里记过一次」——并行请求的第二个 401。
         */
        @Synchronized
        fun shouldCount(token: String, generation: Long, nowMs: Long): Boolean {
            val sameBatch = token == lastToken &&
                generation == lastGeneration &&
                lastAt != Long.MIN_VALUE &&
                nowMs - lastAt <= inFlightWindowMs
            if (sameBatch) return false
            lastToken = token
            lastGeneration = generation
            lastAt = nowMs
            return true
        }

        /** 换了一份会话（续期成功 / 退出 / 重新登录）后清空，避免旧的「同批次」判定误伤新 token。 */
        @Synchronized
        fun reset() {
            lastToken = ""
            lastGeneration = -1L
            lastAt = Long.MIN_VALUE
        }
    }
}
