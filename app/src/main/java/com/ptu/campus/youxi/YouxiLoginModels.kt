package com.ptu.campus.youxi

/**
 * 悠洗登录链路（`/auth/randomcode/image` 与 `/auth/randomcode/getsmscode`）的前两步。
 *
 * 抓包已确认的两级：
 * 1. `POST /auth/randomcode/image` `{}` → `{image: "base64 jpeg", token: "{bcrypt}$2a$10$…"}`
 * 2. `POST /auth/randomcode/getsmscode` `{phone, code, token}` → `data: null`（短信已下发）
 *
 * 两条都不需要会话头，令牌在第三步 `auth/codelogin` 才下发。
 * `token` 是图形码的标识，`code` 是用户从图里读出的字符，两者必须成对使用。
 */
data class YouxiCaptcha(
    /** 完整 data URL（`data:image/jpeg;base64,…`），可直接交给图片解码。 */
    val imageDataUrl: String,
    /** 图形码标识，发短信与登录时原样回传。 */
    val token: String,
) {
    val isEmpty: Boolean get() = imageDataUrl.isBlank() || token.isBlank()
}

/** 短信发送结果：只表示服务端已受理，不包含验证码本身。 */
sealed class YouxiSmsResult {
    /** 短信已下发，可以输入验证码。 */
    data object Sent : YouxiSmsResult()

    /** 图形码错误/过期：必须换一张图重新开始。 */
    data class CaptchaRejected(val message: String) : YouxiSmsResult()

    /** 手机号格式、频率限制、未注册等业务问题：图形码仍可继续用。 */
    data class Rejected(val message: String) : YouxiSmsResult()
}

/** 手机号归一与校验，登录与发短信共用同一套规则，避免两处判定不一致。 */
object YouxiPhone {
    /** 去掉空格、短横线、括号与 `+86`/`0086`/`86` 前缀，只留 11 位数字。 */
    fun normalize(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        // 顺序要紧：`0086` 去掉后仍是 13 位，必须先判 `0086`，否则会被当成 `86` 前缀截成 `0086…`。
        return when {
            digits.length == 15 && digits.startsWith("0086") -> digits.substring(4)
            digits.length == 14 && digits.startsWith("0086") -> digits.substring(4)
            digits.length == 13 && digits.startsWith("86") -> digits.substring(2)
            else -> digits
        }
    }

    fun isValid(raw: String): Boolean = isValidMainlandMobile(normalize(raw))

    /** 中国大陆手机号：1 开头、第二位 3-9、共 11 位。 */
    fun isValidMainlandMobile(phone: String): Boolean {
        if (phone.length != 11) return false
        if (phone[0] != '1') return false
        return phone[1] in '3'..'9'
    }

    /** 界面回显用：138****1111，未知长度时退化为原样。 */
    fun mask(raw: String): String {
        val phone = normalize(raw)
        if (phone.length != 11) return raw.trim()
        return phone.take(3) + "****" + phone.takeLast(4)
    }
}
