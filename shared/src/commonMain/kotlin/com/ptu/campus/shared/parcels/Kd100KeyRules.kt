package com.ptu.campus.shared.parcels

/**
 * 快递100 官方接口 key 的设置规则（纯函数，iOS 设置页只做展示与校验）。
 *
 * 轨迹查询优先走官方实时查询接口 `POST https://poll.kuaidi100.com/poll/query.do`：
 *  - 需要用户在 https://api.kuaidi100.com/ 自行申请「授权码 customer」和「密钥 key」；
 *  - 本项目不内置任何 key，也不向用户索取。
 *
 * 未填 key 时 iOS 侧退回公开查询接口（www.kuaidi100.com/query，无需 key，但可能被限流）。
 */
enum class Kd100KeyState {
    /** key 与 customer 都没填 → 走公开查询入口。 */
    MISSING,

    /** 只填了其中一项 → 不查询，提示补齐（官方签名必须两者都有）。 */
    INCOMPLETE,

    /** key + customer 都填了 → 优先走官方接口。 */
    READY,
}

object Kd100KeyRules {

    const val APPLY_URL: String = "https://api.kuaidi100.com/register/personal"

    /** 代表用户的数值，也检查一下长度与字符集，避免明显写错。 */
    fun looksReal(value: String): Boolean {
        val text = value.trim()
        return text.length >= 6 && text.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    /** 对外展示时只露头尾，避免截图/日志泄露。 */
    fun mask(text: String): String {
        val value = text.trim()
        if (value.isEmpty()) return ""
        if (value.length <= 6) return String(CharArray(value.length) { '•' })
        val head = value.take(3)
        val tail = value.takeLast(3)
        return head + "-••••••-" + tail
    }

    fun stateOf(key: String, customer: String): Kd100KeyState {
        val k = key.trim()
        val c = customer.trim()
        return when {
            k.isEmpty() && c.isEmpty() -> Kd100KeyState.MISSING
            k.isEmpty() || c.isEmpty() -> Kd100KeyState.INCOMPLETE
            !looksReal(k) || !looksReal(c) -> Kd100KeyState.INCOMPLETE
            else -> Kd100KeyState.READY
        }
    }

    fun stateLabel(state: Kd100KeyState): String = when (state) {
        Kd100KeyState.MISSING -> "未配置 · 使用公开查询"
        Kd100KeyState.INCOMPLETE -> "配置不完整"
        Kd100KeyState.READY -> "已配置 · 优先官方接口"
    }

    /** 设置页的一行说明，随 state 变化。 */
    fun hint(state: Kd100KeyState): String = when (state) {
        Kd100KeyState.MISSING ->
            "未填写 key/customer 时使用快递100 公开查询（无需申请，但高峰期可能被限流或需要验证码）。"
        Kd100KeyState.INCOMPLETE ->
            "官方实时查询需要同时填写「授权码 customer」与「密钥 key」；缺少任意一项都不会调用官方接口。"
        Kd100KeyState.READY ->
            "已配置：单号查询优先走官方实时查询接口（poll/query.do），失败时自动退回公开查询。"
    }
}
