package com.ptu.campus.pangguai

import java.net.URLDecoder

/** 胖乖设备二维码中的查询参数。 */
data class PangguaiTarget(val key: String, val value: String)

/**
 * 复刻原 App `ComUtils.URLRequest` + `HomeScanCodeAct.scanCodeResult`：
 * 优先取 NQT，其次 IMEI、SN；同时兼容报告里确认的 goodsId 参数。
 */
object PangguaiQr {
    fun parse(raw: String): PangguaiTarget? {
        val text = raw.trim()
        if (text.isEmpty() || text.length > MAX_INPUT) return null
        val withoutFragment = text.substringBefore('#')
        val query = when {
            '?' in withoutFragment -> withoutFragment.substringAfter('?')
            '=' in withoutFragment -> withoutFragment
            else -> return null
        }
        val params = linkedMapOf<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val name = part.substringBefore('=', "").trim()
            if (name.isEmpty()) continue
            val rawValue = if ('=' in part) part.substringAfter('=') else ""
            val value = runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue).trim()
            if (value.isNotEmpty()) params.putIfAbsent(name, value)
        }
        for (key in PRIORITY) {
            val value = params[key] ?: params.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
            if (!value.isNullOrBlank() && value.length <= MAX_VALUE && value.none { it.isISOControl() }) {
                return PangguaiTarget(key, value)
            }
        }
        return null
    }

    /** 用户明确指定字段时直接使用输入值；仍只允许官方 App 使用的四个字段。 */
    fun explicit(key: String, rawValue: String): PangguaiTarget? {
        if (key !in PangguaiClient.SCAN_KEYS) return null
        val value = rawValue.trim()
        if (value.isEmpty() || value.length > MAX_VALUE || value.any { it.isISOControl() }) return null
        return PangguaiTarget(key, value)
    }

    private val PRIORITY = listOf("NQT", "IMEI", "SN", "goodsId")
    private const val MAX_INPUT = 2048
    private const val MAX_VALUE = 512
}
