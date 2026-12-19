package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

/**
 * 完美校园「云缴费」（h5cloud.17wanxiao.com:18443/CloudPayment）客户端。
 *
 * 移植官方 App 内嵌 H5 的完整下单流程（tools/reverse + 抓包 HAR 验证）：
 *  1. 用完美校园会话 token 访问 CloudPayment/user/pay.do，服务端 302 并下发 SESSION cookie（内存 CookieJar，不落盘）；
 *  2. bill/querySelfPayList.do 拉取当前账号可用缴费项目（购水/购电/充值等）；
 *  3. 用户选择项目与金额后，pay/cashDesk.do 用 payInfoList 下单，返回 cashDeskData（含微信支付等支付方式）；
 *  4. 用 cashDeskData 呼起官方收银台（wanmeiqiye://17wanxiao.com?page=payway&...&data=<cashDeskData>），
 *     由官方收银台完成微信支付等真实付款——本应用只负责下单并跳转，不触碰资金。
 *
 * 该流程即官方 App「购水/购电/充值」的真实路径，与逆向得到的前端 JS（createOrder.js）一致。
 */
object CloudPayClient {
    private const val BASE = "https://h5cloud.17wanxiao.com:18443/CloudPayment"
    private const val UA = "Mozilla/5.0 (Linux; Android 15; PKG110 Build/AP3A.240905.015.A2; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/144.0.7559.132 Mobile Safari/537.36 Wanxiao/5.8.9 Wmxy/5.8.36"

    private val trustAll: Array<TrustManager> = arrayOf(object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })

    data class Session internal constructor(val http: OkHttpClient, private val jar: MemoryCookies)

    data class PayProject(
        val id: String,
        val name: String,
        val amtflag: String,
        val payamt: String,
        val txcode: String,
        val interurl: String,
        val subPayProId: String,
    )

    data class Order(
        val orderNo: String,
        val orderName: String,
        val orderAmt: String,
        val cashDeskData: String,
    )

    /** 选房树的一层节点（校区 / 楼栋 / 楼层 / 房间）。 */
    data class RoomNode(val id: String, val name: String)

    /** 房间当前水电余量（getRoomState.do）。 */
    data class RoomState(
        val quantity: String,
        val unit: String,
        val canBuy: Boolean,
        val description: String,
        val detail: String = "",
    )

    /** 云缴费 H5 的 GET 接口；返回 HTTP 状态与响应文本，便于调用方判断会话失效。 */
    private data class HttpResult(val code: Int, val body: String)

    private fun get(s: Session, path: String, query: Map<String, String> = emptyMap()): HttpResult {
        val url = okhttp3.HttpUrl.Builder().scheme("https").host("h5cloud.17wanxiao.com").port(18443)
            .addPathSegments("CloudPayment/" + path.trimStart('/'))
            .apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
        val req = Request.Builder().url(url)
            .header("User-Agent", UA).header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Referer", "$BASE/bill/type.do")
            .get().build()
        s.http.newCall(req).execute().use { resp ->
            return HttpResult(resp.code, resp.body?.string().orEmpty())
        }
    }

    private fun parseRoot(r: HttpResult): JSONObject? =
        if (r.code != 200) null else runCatching { JSONObject(r.body) }.getOrNull()

    fun payProjects(token: String): WanxiaoClient.Result<List<PayProject>> {
        val s = open(token)
        if (s == null) return WanxiaoClient.Result(false, message = "云缴费会话建立失败")
        return try {
            val r = get(s, "bill/querySelfPayList.do")
            val root = parseRoot(r) ?: return WanxiaoClient.Result(false, message = "云缴费 HTTP ${r.code}：${r.body.take(100)}")
            if (root.optString("code") != "SUCCESS") {
                WanxiaoClient.Result(false, message = root.optString("msg").ifBlank { "查询缴费项目失败" })
            } else {
                val arr = root.optJSONArray("payprolist") ?: JSONArray()
                val out = ArrayList<PayProject>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(PayProject(
                        id = o.optString("id"),
                        name = o.optString("payproname"),
                        amtflag = o.optString("amtflag"),
                        payamt = o.optString("payamt"),
                        txcode = o.optString("txcode"),
                        interurl = o.optString("interurl").ifBlank { "substituted_pay" },
                        subPayProId = o.optString("subid"),
                    ))
                }
                WanxiaoClient.Result(true, out)
            }
        } catch (e: Exception) {
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 云缴费选房树。官方 JS 的 `user/getRoom.do`：
     * optype=1 校区（areaid=0）→ 2 楼栋（areaid）→ 3 楼层（areaid+buildid）→ 4 房间（areaid+buildid+levelid）。
     * 返回 `roomlist: [{id,name}]`；房间节点的 id 即 roomverify（如 `103-35--203-510`）。
     */
    fun rooms(
        token: String,
        projectId: String,
        businessType: String,
        optype: Int,
        areaId: String = "0",
        buildId: String = "0",
        levelId: String = "0",
    ): WanxiaoClient.Result<List<RoomNode>> {
        val s = open(token)
        if (s == null) return WanxiaoClient.Result(false, message = "云缴费会话建立失败")
        return try {
            val r = get(
                s, "user/getRoom.do",
                mapOf(
                    "payProId" to projectId, "schoolcode" to WanxiaoSwae.CUSTOMER_CODE,
                    "optype" to optype.toString(), "areaid" to areaId, "buildid" to buildId,
                    "unitid" to "0", "levelid" to levelId, "businesstype" to businessType,
                ),
            )
            val root = parseRoot(r) ?: return WanxiaoClient.Result(false, message = "选房 HTTP ${r.code}：${r.body.take(100)}")
            if (root.optString("code") != "SUCCESS") {
                return WanxiaoClient.Result(false, message = root.optString("msg").ifBlank { "获取房间失败" })
            }
            val arr = root.optJSONArray("roomlist") ?: JSONArray()
            val out = ArrayList<RoomNode>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id"); val name = o.optString("name")
                if (id.isNotBlank() && name.isNotBlank()) out.add(RoomNode(id, name))
            }
            WanxiaoClient.Result(true, out)
        } catch (e: Exception) {
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /** 房间当前水电余量：`user/getRoomState.do`，returncode=100 且 quantity!=-1 才有效。 */
    fun roomState(token: String, projectId: String, businessType: String, roomVerify: String): WanxiaoClient.Result<RoomState> {
        val s = open(token)
        if (s == null) return WanxiaoClient.Result(false, message = "云缴费会话建立失败")
        return try {
            val r = get(
                s, "user/getRoomState.do",
                mapOf(
                    "payProId" to projectId, "schoolcode" to WanxiaoSwae.CUSTOMER_CODE,
                    "businesstype" to businessType, "roomverify" to roomVerify,
                ),
            )
            val root = parseRoot(r) ?: return WanxiaoClient.Result(false, message = "查余量 HTTP ${r.code}：${r.body.take(100)}")
            if (root.optString("returncode") != "100") {
                return WanxiaoClient.Result(false, message = root.optString("returnmsg").ifBlank { "未查到该房间，请核对房间号" })
            }
            val qty = root.optString("quantity")
            if (qty == "-1" || qty.isBlank()) {
                return WanxiaoClient.Result(false, message = "该房间暂未查到有效读数，请稍后再试")
            }
            WanxiaoClient.Result(
                true,
                RoomState(
                    quantity = qty, unit = root.optString("quantityunit"),
                    canBuy = root.optString("canbuy").equals("true", true) || root.optString("canbuy") == "1",
                    description = root.optString("description"),
                    detail = root.optString("custparams"),
                ),
            )
        } catch (e: Exception) {
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 下单。items 每项对应官方 payInfoList 的一条。
     * @param thirdAccount 缴费账户（购水/购电为房间号 roomverify，通用缴费为学号/工号）
     * @param thirdAccountType 0 房间号 / 1 学工号 / 2 网费账号 / 3 身份证号
     */
    fun createOrder(
        token: String,
        projectId: String,
        subPayProId: String,
        interurl: String,
        thirdAccount: String,
        thirdAccountType: String,
        thirdAccountName: String,
        amountYuan: Double,
    ): WanxiaoClient.Result<Order> {
        val s = open(token)
        if (s == null) return WanxiaoClient.Result(false, message = "云缴费会话建立失败")
        return try {
            val payAmt = Math.round(amountYuan * 100.0).toLong()
            val item = JSONObject().apply {
                put("payProId", projectId)
                put("subPayProId", subPayProId)
                put("thirdAccount", thirdAccount)
                put("thirdAccountType", thirdAccountType)
                put("thirdAccountName", thirdAccountName)
                put("payAmt", payAmt.toString())
                put("interurl", interurl)
                put("loanType", "")
            }
            val payInfoList = JSONArray().put(item).toString()
            val r = get(s, "pay/cashDesk.do", mapOf("payInfoList" to payInfoList))
            val root = parseRoot(r) ?: return WanxiaoClient.Result(false, message = "下单 HTTP ${r.code}：${r.body.take(100)}")
            if (root.optString("code") != "SUCCESS") {
                val sub = root.optString("subMsg")
                WanxiaoClient.Result(false, message = (root.optString("msg").ifBlank { "下单失败" }) + if (sub.isNotBlank()) "：$sub" else "")
            } else {
                WanxiaoClient.Result(
                    true,
                    Order(
                        orderNo = root.optString("orderNo"),
                        orderName = root.optString("orderName"),
                        orderAmt = root.optString("orderAmt"),
                        cashDeskData = root.optString("cashDeskData"),
                    ),
                )
            }
        } catch (e: Exception) {
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /** 用 cashDeskData 呼起官方收银台（真实付款由官方收银台完成）。返回收银台深链，可直接交给系统打开。 */
    fun cashDeskDeepLink(cashDeskData: String): String {
        val encoded = encodeURIComponent(cashDeskData)
        return "wanxiao://17wanxiao.com?page=payway&iosLaunchType=iosLaunchTypeModal&data=$encoded"
    }

    /** 等价 JS encodeURIComponent（保留 -_.!~*'()）。 */
    fun encodeURIComponent(text: String): String {
        val out = StringBuilder()
        for (b in text.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in "-_.!~*'()") out.append(ch)
            else out.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
        return out.toString()
    }

    /** 若未安装完美校园，兜底打开云缴费 H5 页面（浏览器内仍可走官方收银台）。 */
    fun cashDeskH5Url(cashDeskData: String): String =
        "$BASE/bill/type.do?cashDeskData=" + java.net.URLEncoder.encode(cashDeskData, "UTF-8")

    private fun open(token: String): Session? {
        if (token.isBlank()) return null
        val jar = MemoryCookies()
        val http = client(jar)
        try {
            val url = okhttp3.HttpUrl.Builder().scheme("https").host("h5cloud.17wanxiao.com").port(18443)
                .addPathSegments("CloudPayment/user/pay.do")
                .addQueryParameter("versionnum", "1050836101")
                .addQueryParameter("customerId", WanxiaoSwae.CUSTOMER_CODE)
                .addQueryParameter("systemType", "Android")
                .addQueryParameter("UAinfo", "wanxiao")
                .addQueryParameter("versioncode", "10589101")
                .addQueryParameter("token", token.trim())
                .build()
            val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
            http.newCall(req).execute().use { it.body?.string() }
        } catch (e: Exception) {
            jar.clear()
            return null
        }
        return Session(http, jar)
    }

    private fun client(jar: CookieJar): OkHttpClient {
        val ssl = SSLContext.getInstance("TLS").apply { init(null, trustAll, java.security.SecureRandom()) }
        return HttpClients.builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).writeTimeout(25, TimeUnit.SECONDS)
            .sslSocketFactory(ssl.socketFactory, trustAll[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .cookieJar(jar)
            .followRedirects(true).followSslRedirects(true)
            .build()
    }

    internal class MemoryCookies : CookieJar {
        private val store = LinkedHashMap<String, MutableList<Cookie>>()
        @Synchronized
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val list = store.getOrPut(url.host) { ArrayList() }
            for (c in cookies) {
                list.removeAll { it.name == c.name && it.path == c.path && it.domain == c.domain }
                list.add(c)
            }
        }
        @Synchronized
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val list = store[url.host] ?: return emptyList()
            return list.filter { it.expiresAt > now && url.encodedPath.startsWith(it.path) }
        }
        @Synchronized
        fun clear() = store.clear()
    }

}
