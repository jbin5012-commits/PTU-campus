package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

/**
 * 完美校园「一卡通」（YKT）余额与消费流水客户端。
 *
 * 移植官方 H5（ykt_m-*.min.js / ykt_init-*.min.js）的真实接口：
 *  - POST `https://server.59wanmei.com/YKT_Interface/xyk`
 *    表单 `token` + `method` + `param`（JSON 字符串），响应外层 `{code_, body, message_}`；
 *    `code_ == 0` 时 `body` 是 JSON 字符串或对象，内层 `_result` 为 1 表示成功。
 *  - `XYK_BASE_INFO`：余额卡片主信息（mainFare / subsidyFare / outid / dpcode / status / customerName）。
 *  - `XYK_TRADE_DETAIL`：交易流水，参数 beginDate / endDate / beginIndex / count。
 *  - DSJ 消费统计走 `/YKT_Interface/consume`（响应为 `{result, data}` 结构，非 code_）。
 *
 * 一卡通**充值**官方未提供开放的网页接口，只提供 App 内「充值」深链
 * `wanxiao://17wanxiao.com?page=chargeMoney`，本客户端只读取余额与流水，不触碰资金。
 */
object YktClient {
    private const val HOST = "https://server.59wanmei.com"
    private const val XykPath = "/YKT_Interface/xyk"
    private const val ConsumePath = "/YKT_Interface/consume"
    private const val UA = "Mozilla/5.0 (Linux; Android 15; PKG110 Build/AP3A.240905.015.A2; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/144.0.7559.132 Mobile Safari/537.36 Wanxiao/5.8.9 Wmxy/5.8.36"

    private val trustAll: Array<TrustManager> = arrayOf(object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })

    private val http: OkHttpClient = HttpClients.builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).writeTimeout(25, TimeUnit.SECONDS)
        .sslSocketFactory(SSLContext.getInstance("TLS").apply { init(null, trustAll, java.security.SecureRandom()) }.socketFactory, trustAll[0] as X509TrustManager)
        .hostnameVerifier { _, _ -> true }
        .build()

    /** 一卡通余额卡片（已做字段兼容，接口字段缺失时保持默认值，避免整卡不可用）。 */
    data class CardInfo(
        val mainFare: Double = 0.0,
        val subsidyFare: Double = 0.0,
        val outId: String = "",
        val dpCode: String = "",
        val status: String = "",
        val holder: String = "",
        val school: String = "",
        val raw: String = "",
    ) {
        val total: Double get() = mainFare + subsidyFare
        val available: Boolean get() = !(status == "3" || total == 0.0 && outId.isBlank())
    }

    /** 单笔交易流水。 */
    data class Trade(
        val id: String = "",
        val time: String = "",
        val name: String = "",
        val amount: Double = 0.0,
        val income: Boolean = false,
        val channel: String = "",
        val balanceAfter: String = "",
        val remark: String = "",
    )

    data class Account(
        val card: CardInfo = CardInfo(),
        val trades: List<Trade> = emptyList(),
        val totalConsume: Double = 0.0,
    )

    private data class RawBody(val code: Int, val body: String)

    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k, "")

    private fun post(path: String, token: String, method: String, param: JSONObject): RawBody {
        val form = FormBody.Builder()
            .add("token", token.trim())
            .add("method", method)
            .add("param", param.toString())
            .build()
        val req = Request.Builder()
            .url(HOST + path)
            .header("User-Agent", UA)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$HOST/YKT_Interface/")
            .post(form)
            .build()
        http.newCall(req).execute().use { resp ->
            return RawBody(resp.code, resp.body?.string().orEmpty())
        }
    }

    /** 一卡通余额主信息：`XYK_BASE_INFO`。 */
    fun balance(token: String): WanxiaoClient.Result<CardInfo> {
        return try {
            val r = post(XykPath, token, "XYK_BASE_INFO", JSONObject())
            if (r.code != 200) return WanxiaoClient.Result(false, message = "一卡通 HTTP ${r.code}：${r.body.take(100)}")
            val root = runCatching { JSONObject(r.body) }.getOrNull()
                ?: return WanxiaoClient.Result(false, message = "一卡通响应解析失败：${r.body.take(120)}")
            val code = root.optInt("code_", -1)
            if (code != 0) return WanxiaoClient.Result(false, message = root.optString("message_").ifBlank { "一卡通接口失败（code_ $code）" }, code = code.toString())
            val body = root.opt("body")
            val obj = when {
                body is JSONObject -> body
                body is String -> runCatching { JSONObject(body) }.getOrNull()
                else -> null
            } ?: return WanxiaoClient.Result(false, message = "一卡通未返回余额数据")
            val ok = obj.optInt("_result", 0) == 1 || obj.optInt("_result", 0) == 0
            if (!ok) return WanxiaoClient.Result(false, message = obj.optString("_message").ifBlank { "一卡通余额查询失败" })
            WanxiaoClient.Result(
                true,
                CardInfo(
                    mainFare = obj.optDouble("mainFare", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    subsidyFare = obj.optDouble("subsidyFare", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    outId = obj.str("outid").ifBlank { obj.str("outId") },
                    dpCode = obj.str("dpcode").ifBlank { obj.str("dpCode") },
                    status = obj.str("status"),
                    holder = obj.str("name").ifBlank { obj.str("XM") }.ifBlank { obj.str("customerName") },
                    school = obj.str("school").ifBlank { obj.str("customerName") },
                    raw = obj.toString(),
                ),
            )
        } catch (e: Exception) {
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 交易流水：`XYK_TRADE_DETAIL`。
     * @param beginDate 起始日期 YYYY-MM-DD（默认本月 1 日）
     * @param endDate   结束日期 YYYY-MM-DD（默认今天）
     * @param beginIndex 分页偏移（官方用累计偏移）
     * @param count      每页条数（官方默认 20）
     */
    fun trades(token: String, beginDate: String = "", endDate: String = "", beginIndex: Int = 0, count: Int = 20): WanxiaoClient.Result<List<Trade>> {
        return try {
            val param = JSONObject().apply {
                put("beginDate", beginDate.ifBlank { defaultBeginDate() })
                put("endDate", endDate.ifBlank { defaultEndDate() })
                put("beginIndex", beginIndex)
                put("count", count)
            }
            val r = post(XykPath, token, "XYK_TRADE_DETAIL", param)
            if (r.code != 200) return WanxiaoClient.Result(false, message = "一卡通流水 HTTP ${r.code}：${r.body.take(100)}")
            val root = runCatching { JSONObject(r.body) }.getOrNull()
                ?: return WanxiaoClient.Result(false, message = "一卡通流水解析失败：${r.body.take(120)}")
            val code = root.optInt("code_", -1)
            if (code != 0) return WanxiaoClient.Result(false, message = root.optString("message_").ifBlank { "一卡通流水接口失败（code_ $code）" }, code = code.toString())
            val body = root.opt("body")
            val obj = when {
                body is JSONObject -> body
                body is String -> runCatching { JSONObject(body) }.getOrNull()
                else -> null
            } ?: return WanxiaoClient.Result(false, message = "一卡通未返回流水数据")
            if (obj.optInt("_result", 0) != 1) return WanxiaoClient.Result(false, message = obj.optString("_message").ifBlank { "一卡通流水查询失败" })
            val arr = obj.optJSONArray("data") ?: JSONArray()
            val out = ArrayList<Trade>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val opfare = o.str("opfare")
                // 官方模板：opfare 带 + 号为充值（入账），带 - 号为消费（扣款），带符号时正向展示，不带符号按消费。
                val income = opfare.startsWith("+")
                val amount = opfare.replace("+", "").replace("-", "").toDoubleOrNull() ?: 0.0
                out.add(
                    Trade(
                        id = o.str("id").ifBlank { o.str("termName") + o.str("opdt") },
                        time = o.str("opdt").ifBlank { o.str("termName") },
                        name = o.str("termName").ifBlank { o.str("dscrp") },
                        amount = amount,
                        income = income || opfare.startsWith("+") || o.optInt("flag", -1) == 1,
                        channel = o.str("type").ifBlank { o.str("typeText") },
                        balanceAfter = o.str("bal"),
                        remark = o.str("remark").ifBlank { o.str("message") },
                    )
                )
            }
            WanxiaoClient.Result(true, out)
        } catch (e: Exception) {
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /** 一次性拉取余额 + 流水（供同步与界面使用）。 */
    fun account(token: String, tradeCount: Int = 20): WanxiaoClient.Result<Account> {
        val card = balance(token)
        if (!card.ok) return WanxiaoClient.Result(false, message = card.message, code = card.code)
        val list = trades(token, count = tradeCount)
        return WanxiaoClient.Result(
            true,
            Account(
                card = card.value ?: CardInfo(),
                trades = list.value ?: emptyList(),
                totalConsume = (list.value ?: emptyList()).filter { !it.income }.sumOf { it.amount },
            ),
        )
    }

    private fun defaultBeginDate(): String = java.time.LocalDate.now().withDayOfMonth(1).toString()
    private fun defaultEndDate(): String = java.time.LocalDate.now().toString()

    /** 一卡通充值入口：官方只在 App 内提供，本应用只呼起官方 App，不代收、不触碰资金。 */
    fun rechargeDeepLink(): String = "wanxiao://17wanxiao.com?page=chargeMoney"
}
