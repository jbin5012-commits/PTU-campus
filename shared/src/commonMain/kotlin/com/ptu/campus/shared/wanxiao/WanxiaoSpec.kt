package com.ptu.campus.shared.wanxiao

/**
 * 完美校园/校园网两块的错误分类。Kotlin 侧只抛异常给 iOS 侧，iOS 用 [kind]/[message] 决定提示文案。
 *
 * 注意：Kotlin/Native 要求 `throw` 的异常类型是 Throwable 子类；Swift 侧通过
 * `NSError`(domain "KotlinException") 拿到 userInfo["KotlinException"]，再 `as? WanxiaoError`。
 */
class WanxiaoError(
    val kind: Kind,
    override val message: String,
    val code: String = "",
) : Exception(message) {

    enum class Kind {
        /** 参数/配置缺失（账号、密码、认证页地址为空等）。 */
        INPUT,

        /** 响应不是预期的 JSON/结构，通常是接口改版。 */
        PROTOCOL,

        /** 服务端业务失败（result_=false / code_≠0 / _result≠1）。 */
        BUSINESS,

        /** 登录态失效，需要重新登录。 */
        AUTH,

        /** 网络层失败（连接、超时、HTTP 非 200）。 */
        NETWORK,
    }

    override fun toString(): String = "WanxiaoError($kind, $code, $message)"

    companion object {
        fun input(message: String): WanxiaoError = WanxiaoError(Kind.INPUT, message)
        fun protocol(message: String): WanxiaoError = WanxiaoError(Kind.PROTOCOL, message)
        fun business(message: String, code: String = ""): WanxiaoError = WanxiaoError(Kind.BUSINESS, message, code)
        fun auth(message: String) : WanxiaoError = WanxiaoError(Kind.AUTH, message)
        fun network(message: String): WanxiaoError = WanxiaoError(Kind.NETWORK, message)
    }
}

object WanxiaoSpec {
    const val BASE = "https://app.17wanxiao.com/campus/"
    const val EXCHANGE = "cam_iface46/exchangeSecretkey.action"
    const val LOGIN_PWD = "cam_iface46/loginnew.action"
    const val SMS_SEND = "cam_iface46/gainMatrixCaptcha.action"
    const val SMS_LOGIN = "cam_iface46/registerUsersByTelAndLoginNew.action"
    const val DES_IV = "66666666"
    const val DES_KEY_LENGTH = 24
    const val APP_CODE = "M002"
    const val WANXIAO_VERSION = "10558101"
    const val SYSTEM_TYPE = "android"
    const val DEVICE_MODEL = "Redmi K20 Pro Premium Edition"
    const val SWAE_CUSTOMER_CODE = "1355"
    const val YKT_METHOD_BASE_INFO = "XYK_BASE_INFO"
    const val YKT_METHOD_TRADE_DETAIL = "XYK_TRADE_DETAIL"
    const val DEFAULT_PORTAL_URL = "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core&wlanuserip=10.31.219.65"
    const val PORTAL_UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36 PTUCampus/1.0"
    const val UA_PRIMARY = "Dalvik/2.1.0 (Linux; U; Android 11; Redmi K20 Pro Premium Edition Build/RKQ1.200826.002)"
    const val UA_SWAE = "Mozilla/5.0 (Linux; Android 15; PKG110 Build/AP3A.240905.015.A2; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/144.0.7559.132 Mobile Safari/537.36 Wanxiao/5.8.36 Wmxy/5.8.36"
    const val UA_YKT = "Mozilla/5.0 (Linux; Android 15; PKG110 Build/AP3A.240905.015.A2; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/144.0.7559.132 Mobile Safari/537.36 Wanxiao/5.8.9 Wmxy/5.8.36"
    const val SWAE_ORIGIN = "https://xqh5.17wanxiao.com"
    const val SWAE_LOGIN = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService/login"
    const val SWAE_SERVLET = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService/SWAEEncryptServlet"
    const val SWAE_INDEX_HTML = "https://xqh5.17wanxiao.com/userwaterelec/index.html"
    const val YKT_HOST = "https://server.59wanmei.com"
    const val YKT_XYX = "https://server.59wanmei.com/YKT_Interface/xyk"
    const val USER_INFO_URL = "https://reportedh5.17wanxiao.com/api/clock/school/getUserInfo"
}
