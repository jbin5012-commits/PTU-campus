package com.ptu.campus.youxi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.ptu.campus.util.HttpClients
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 悠洗登录客户端（`/auth/randomcode/image`、`/auth/randomcode/getsmscode`、`/auth/youxiwechatlogin`）。
 *
 * 抓包确认的三步链路（2026-12-21 08:42 实测，全部无需会话头）：
 *
 * ```
 * ① POST /auth/randomcode/image      {}
 *    → {image:"/9j/…", token:"{bcrypt}$2a$10$…"}
 * ② POST /auth/randomcode/getsmscode {code:"u4ok", phone:"183…", token:"{bcrypt}…"}
 *    → data:null（短信已下发）
 * ③ POST /auth/youxiwechatlogin      {code:"384225", phone:"183…", wxCode:"081cXLkl…"}
 *    → data:"eyJ0eXAiOiJKV1Qi…"（HS384 JWT，有效期 180 天）
 * ```
 *
 * 三处的 `code` 含义不同，是本协议最容易踩错的地方：
 * - ① 返回的 `token` 是**图形码标识**，必须与 ② 里的 `code` 成对使用；
 * - ② 的 `code` 是**图形验证码**（用户看图输入，抓包里是 `u4ok` 这种 4 位）；
 * - ③ 的 `code` 是**短信验证码**（服务器发到手机上，抓包里是 `384225` 这种 6 位数字）。
 *
 * ① 不需要 `phone`；② 返回 `data:null` 并不代表失败，`code == 1` 才代表短信已下发。
 */
class YouxiLoginClient(
    private val baseUrl: String = YouxiClient.BASE_URL,
    private val http: OkHttpClient = defaultHttp(),
) {

    // ---------------- 同步入口（控制器在 IO 线程调用） ----------------

    fun captchaSync(): YouxiResult<YouxiCaptcha> =
        call("/auth/randomcode/image", JSONObject()) { data -> parseCaptcha(data) }

    fun sendSmsSync(phone: String, captchaCode: String, captchaToken: String): YouxiResult<Unit> =
        call("/auth/randomcode/getsmscode", smsBody(phone, captchaCode, captchaToken)) {
            // data 固定为 null：只要 code == 1 就算下发成功，解析出 Unit 即可。
            Unit
        }

    fun loginSync(phone: String, smsCode: String, wxCode: String): YouxiResult<YouxiSession> =
        call("/auth/youxiwechatlogin", loginBody(phone, smsCode, wxCode)) { data ->
            parseSession(data)
        }

    // ---------------- 请求体 ----------------

    internal fun smsBody(phone: String, captchaCode: String, captchaToken: String): JSONObject =
        JSONObject()
            .put("phone", YouxiPhone.normalize(phone))
            .put("code", captchaCode.trim())
            .put("token", captchaToken.trim())

    /**
     * ③ 的 `wxCode` 是可选项：微信内打开时由 H5 的授权回调带上（`/login?wxCode=…`）。
     * 抓包里服务端接受**不带 `wxCode`** 的纯短信登录；为空时就不发这个字段，
     * 而不是发一个空串——空串会被服务端当成「无效授权码」。
     */
    internal fun loginBody(phone: String, smsCode: String, wxCode: String): JSONObject {
        val body = JSONObject()
            .put("phone", YouxiPhone.normalize(phone))
            .put("code", smsCode.trim())
        val wx = wxCode.trim()
        if (wx.isNotEmpty()) body.put("wxCode", wx)
        return body
    }

    // ---------------- 解析 ----------------

    /** 图形码：`image` 是裸 base64（不带 `data:` 前缀），这里补成可直接加载的 data URL。 */
    private fun parseCaptcha(data: Any?): YouxiCaptcha? {
        val obj = data as? JSONObject ?: return null
        val image = obj.optString("image", "").trim()
        val token = obj.optString("token", "").trim()
        if (image.isEmpty() || token.isEmpty()) return null
        val url = if (image.startsWith("data:")) image else "data:image/jpeg;base64,$image"
        return YouxiCaptcha(imageDataUrl = url, token = token)
    }

    /** 登录成功时 `data` 直接就是 JWT 字符串（不是对象）。 */
    private fun parseSession(data: Any?): YouxiSession? {
        val token = when (data) {
            is String -> data
            is JSONObject -> data.optString("token", "")
            else -> ""
        }.trim()
        if (!YouxiClient.looksLikeToken(token)) return null
        return YouxiSession(token)
    }

    // ---------------- 传输 ----------------

    internal fun buildRequest(path: String, body: JSONObject): Request {
        require(path.startsWith("/")) { "path 必须以 / 开头" }
        return Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .header("Content-Type", JSON_CONTENT_TYPE)
            .header("Accept", "application/json, text/plain, *" + "/" + "*")
            .header("User-Agent", USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", ORIGIN + "/")
            .post(body.toString().toRequestBody(JSON_CONTENT_TYPE.toMediaType()))
            .build()
    }

    private fun <T : Any> call(path: String, body: JSONObject, parse: (Any?) -> T?): YouxiResult<T> = try {
        http.newCall(buildRequest(path, body)).execute().use { response -> parseResponse(response, parse) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        networkError(e)
    }

    /** 取消协程会立刻 cancel 底层请求，页面退出时不会留下悬挂连接。 */
    private suspend fun <T : Any> callAsync(
        path: String,
        body: JSONObject,
        parse: (Any?) -> T?,
    ): YouxiResult<T> = suspendCancellableCoroutine { continuation ->
        val request = try {
            buildRequest(path, body)
        } catch (e: Exception) {
            continuation.resume(networkError(e))
            return@suspendCancellableCoroutine
        }
        val call = http.newCall(request)
        continuation.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) continuation.resume(networkError(e))
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) {
                    response.close()
                    return
                }
                val result = try {
                    response.use { parseResponse(it, parse) }
                } catch (e: CancellationException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                    return
                } catch (e: Exception) {
                    networkError(e)
                }
                if (continuation.isActive) continuation.resume(result)
            }
        })
    }

    private fun <T : Any> parseResponse(response: Response, parse: (Any?) -> T?): YouxiResult<T> {
        val text = response.body?.string().orEmpty()
        val envelope = runCatching { JSONObject(text) }.getOrNull()
        if (!response.isSuccessful) {
            return YouxiResult.Err(
                message = if (response.code == 403) "悠洗暂时拒绝了本次请求（风控/限流），请稍后再试" else "悠洗服务返回错误（HTTP ${response.code}）",
                code = envelope?.optInt("code"),
                // 1.8.2：403 是风控/限流，不是登录失效；只有 401 才清会话。
                unauthorized = response.code == 401,
            )
        }
        if (envelope == null) return YouxiResult.Err("悠洗服务返回了无法解析的数据，请稍后重试")
        if (!envelope.has("code")) return YouxiResult.Err("悠洗服务响应缺少状态码，请稍后重试")
        val code = envelope.optInt("code", Int.MIN_VALUE)
        if (code != YouxiClient.SUCCESS_CODE) {
            // 图形码错、短信频率限制、验证码错误等都走这里，必须把服务端原话透给用户。
            val msg = envelope.optString("message", "").trim().ifBlank { "请求失败（$code）" }
            return YouxiResult.Err(message = msg, code = code)
        }
        val parsed = runCatching { parse(envelope.opt("data")) }.getOrNull()
            ?: return YouxiResult.Err("悠洗服务返回的数据格式异常，请稍后重试")
        return YouxiResult.Ok(parsed)
    }

    private fun networkError(error: Exception): YouxiResult.Err {
        val message = when (error) {
            is SocketTimeoutException -> "网络请求超时，请检查网络后重试"
            is UnknownHostException, is ConnectException -> "网络请求失败：请检查网络连接后重试"
            is SSLException -> "网络连接校验失败，请检查网络或稍后重试"
            is IOException -> "网络请求失败，请检查网络后重试"
            else -> "请求未完成，请稍后重试"
        }
        return YouxiResult.Err(message)
    }

    companion object {
        private const val ORIGIN = "https://wechat.ulife.group"
        private const val JSON_CONTENT_TYPE = "application/json;charset=UTF-8"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36 MicroMessenger/8.0"

        internal fun defaultHttp(): OkHttpClient = HttpClients.builder()
            .retryOnConnectionFailure(false)
            .build()

        /**
         * 把接口返回的 `data:image/jpeg;base64,…` 解成 Bitmap。
         * 失败返回 null，由界面提示「图形码加载失败，点击刷新」而不是崩溃。
         */
        fun decodeCaptcha(imageDataUrl: String): Bitmap? {
            val payload = imageDataUrl.substringAfter("base64,", imageDataUrl).trim()
            if (payload.isEmpty()) return null
            return runCatching {
                val bytes = Base64.decode(payload, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }
    }
}
