package com.ptu.campus.net

import com.ptu.campus.wechat.WechatLauncher

/**
 * 微信授权「探针」的严格判定。
 *
 * 1.9.4 的问题：`PROBE_CODE_JS` / `GREP_RENDERED_CODE_JS` 只按正则捞 `code`，
 * 捞到什么就交给后端换 openId——可能是上一个会话留在 `document.referrer` 里的旧 code、
 * 也可能是站点自己的统计码，于是一次授权被一个死码锁死（官方按 code 只认一次，
 * 换过的 code 再换 openId 必然失败）。
 *
 * 现在探针只负责**原样返回它看到的 URL**（`location.href` / `document.referrer` /
 * 页面上渲染出来的地址），是否可信一律回到 [SecondClassOauthWeb.callbackMark]：
 *  - 只认官方域名（`wx.cezone.cn`）；
 *  - 必须存在 `state=dskt`；
 *  - code 与 state 必须来自**同一个** URL 的查询串；
 *  - 授权页自身的 `response_type=code`、hash 路由里的 `?code`、外部域名的 code 一律不认。
 *
 * 另外提供两个「过程状态」的判定，避免把「等用户回微信」误判成失败：
 *  - 跳到 `weixin://` / `wx…://` 只是把用户交给微信，**不是**失败，要继续等官方回调；
 *  - 只有超时（[probeTimeoutMessage]）才判定失败，并且必须给出重试入口。
 *
 * 纯逻辑、无 Android 依赖，可直接 JVM 单测。
 */
object SecondClassOauthProbe {

    /** 探针看到的一处候选：它是什么来源、内容是什么。 */
    data class Candidate(val source: Source, val url: String) {
        enum class Source { LOCATION, REFERRER, RENDERED }
    }

    /**
     * 从探针回报里挑出**可信**的回调。
     *
     * 顺序即优先级：地址栏 > `document.referrer` > 页面里渲染出来的地址。
     * 任何一个来源都必须过 [SecondClassOauthWeb.callbackMark] 的严格校验；
     * 全部不合格就返回 null（此时调用方**不能**推定为「没有 code 所以失败了」，
     * 而是继续等官方回调 / 等超时）。
     */
    fun accept(candidates: List<Candidate>): SecondClassOauthWeb.CallbackMark? {
        for (candidate in candidates) {
            val raw = candidate.url.trim()
            if (raw.isEmpty() || raw == "null") continue
            val mark = SecondClassOauthWeb.callbackMark(raw) ?: continue
            // 提前（而不是等后端）拒绝：空 code 且没有 errcode 的「结果」毫无意义。
            if (mark.code.isBlank() && mark.errorCode.isBlank()) continue
            return mark
        }
        return null
    }

    /** 单个 URL 的便捷入口（供 `onPageStarted` / `shouldOverrideUrlLoading` 使用）。 */
    fun accept(url: String?): SecondClassOauthWeb.CallbackMark? =
        accept(listOf(Candidate(Candidate.Source.LOCATION, url.orEmpty())))

    /**
     * 这一跳是不是「交给微信客户端」的深链（`weixin://`、`wx{appid}://`）。
     *
     * 深链意味着授权仍在进行：用户正在微信里点「允许」，回来时官方 H5 会带 `code` 回调。
     * 这里**不能** fail，否则用户刚跳去微信、App 已经把授权判死了。
     */
    fun isWechatHandoff(url: String?): Boolean {
        val target = url?.trim().orEmpty()
        if (target.isEmpty()) return false
        return WechatLauncher.isWechatScheme(target)
    }

    /** 交给微信之后停留在授权中的提示（不是错误）。 */
    const val HANDOFF_HINT: String =
        "已交给微信继续授权，请在微信里点「允许」后返回本页；回来后会自动继续等待官方回调。"

    /**
     * `onStarted` 回调里的「交给微信」标记。
     *
     * 用显式前缀而不是比较整句提示文案：后续改文案不会把状态机改坏。
     */
    const val HANDOFF_MARKER: String = "\u0000handoff://wechat"

    /** 交接发生时 `onStarted` 拿到的取值。 */
    fun handoffSignal(): String = HANDOFF_MARKER

    /** [handoffSignal] 的逆判定。 */
    fun isHandoffSignal(value: String?): Boolean = value == HANDOFF_MARKER

    /**
     * 超时判定失败时的文案：必须写明「还在等」以及怎么重来。
     * 只有真的超时才用它 —— 过程状态（白屏、深链）一律先保持等待。
     */
    fun probeTimeoutMessage(seconds: Long = AUTHORIZE_TIMEOUT_SECONDS): String =
        "等了 $seconds 秒还没收到微信的授权结果。可能是微信里没有点「允许」，或者网络中断；" +
            "请点「重试」重新发起授权（每次重试都会用新的状态，不会复用上次的授权码）。"

    /** 授权总共等多久算超时。微信回调通常在几十秒内完成，超过这个时间基本可以判定失败。 */
    const val AUTHORIZE_TIMEOUT_SECONDS: Long = 180L

    /** 超时毫秒数。 */
    val authorizeTimeoutMs: Long get() = AUTHORIZE_TIMEOUT_SECONDS * 1_000L

    /**
     * 一次授权尝试的身份：`generation` 每次「开始授权 / 重试 / 换一条路 / 取消」都换新。
     *
     * 旧 generation 的延迟回调（`postDelayed` 的白屏复查、`evaluateJavascript` 的异步结果）
     * 必须整体失效：[accepts] 为 false 时调用方直接丢弃，既不改 UI，也不交付 code。
     */
    class Attempt(val generation: Long) {

        companion object {
            private val counter = java.util.concurrent.atomic.AtomicLong(0L)

            /** 开一次新的授权尝试。 */
            fun start(): Attempt = Attempt(counter.incrementAndGet())

            /** 仅用于单测：伪造一个「旧」代的尝试。 */
            fun of(generation: Long): Attempt = Attempt(generation)
        }

        /** [other] 是否是当前这次尝试（也就是它还能不能改状态 / 交付 code）。 */
        fun accepts(other: Long): Boolean = other == generation

        /** 比这次尝试更旧的代次（用于「旧回调一律失效」的断言）。 */
        fun isStale(other: Long): Boolean = other < generation
    }

    /**
     * 一个 WebView 回调用得上的「代次闸门」。
     *
     * 1.9.4 的漏洞就在「自己校验自己」：`attempt.accepts(attempt.generation)` 恒为 true。
     * 这里把判断拆成两个**外部可知**的条件：
     *
     * - [generation] 是这个 WebView 出厂时绑定的代次；
     * - [currentGeneration] 由 Composable 侧提供，回答「现在真正生效的是哪一代」。
     *
     * 再加一条「本次尝试是否已结算」（交付过 code 或已经报过错），
     * 保证同一代里也不会二次交付 / 二次报错。
     * 旧 generation 失效后：不更新 UI、不提交 code、不触发错误提示。
     */
    class GenerationGuard(
        val generation: Long,
        private val currentGeneration: () -> Long,
    ) {

        private var settled = false

        /** 当前代次下的未结算尝试才允许继续驱动 UI。 */
        fun stillCurrent(): Boolean = !settled && generation == currentGeneration()

        /**
         * 占住这次尝试：返回 true 表示本次调用抢到了「唯一一次结局」，
         * 返回 false 表示它已经被交付/报错过，或者代次已经过期。
         */
        fun settle(): Boolean {
            if (!stillCurrent()) return false
            settled = true
            return true
        }

        /** 仅用于测试与诊断。 */
        val isSettled: Boolean get() = settled
    }
}
