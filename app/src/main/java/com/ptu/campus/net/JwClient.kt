package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64 as AndroidBase64
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.bouncycastle.asn1.gm.GMNamedCurves
import org.bouncycastle.crypto.engines.SM2Engine
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import org.bouncycastle.crypto.params.ParametersWithRandom
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 正方教务（教学管理信息服务平台）真实客户端。
 *
 * 链路（2026-12-17 对莆田学院线上环境逐跳实测）：
 *  1. 智慧莆院统一身份认证 oss.ptu.edu.cn（滑块拼图 → AES 加密点选 → SM2 加密账号密码）
 *     以 cas-rest 模式换票据：service = webvpn 回调 → 建立 WebVPN 会话；service = 教务 ddlogin → 拿教务票据。
 *  2. 经 WebVPN 反代 https://172-16-9-206.webvpn.ptu.edu.cn 进内网正方，/sso/ddlogin?ticket= 单点登录。
 *  3. 正方 jwglxt 表单接口：课表 / 考试 / 空教室查询（X-Requested-With + Referer）。
 *
 * 会话 Cookie（WebVPN + 正方 JSESSIONID）持久化到 SharedPreferences，进程重启后仍有效。
 */
class JwClient private constructor(private val ctx: Context) {

    data class Outcome(val ok: Boolean, val message: String = "")

    /** 一次滑块验证码挑战：底图 + 拼图块 + token/secret，供手动滑动时展示。 */
    class CaptchaChallenge(
        val token: String,
        val secret: String,
        val background: Bitmap,
        val jigsaw: Bitmap,
    ) {
        val width: Int get() = background.width
        val height: Int get() = background.height
        val maxDx: Int get() = (background.width - 47).coerceAtLeast(0)
    }

    /**
     * 手动滑块通道：自动识别连续失败时，客户端把验证码挑战抛给界面，阻塞等用户滑完再继续。
     * 线程模型：登录跑在 IO 线程，ask() 阻塞；界面在主线程拿到 challenge 后展示，提交 x 或取消(-1)。
     */
    class ManualCaptcha {
        private val queue = java.util.concurrent.LinkedBlockingQueue<Int>()
        @Volatile var onAsk: ((CaptchaChallenge) -> Unit)? = null
        @Volatile var cancelled = false
        fun ask(c: CaptchaChallenge): Int? {
            onAsk?.invoke(c)
            val x = queue.take()
            if (x < 0) { cancelled = true; return null }
            return x
        }
        fun submit(x: Int) { queue.put(x) }
        fun cancel() { queue.put(-1) }
    }

    @Volatile var lastError: String = ""

    private val jar = JwCookies.get(ctx)

    private val client = HttpClients.builder()
        .cookieJar(jar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val portalClient = HttpClients.builder()
        .cookieJar(MemoryCookieJar())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // ---------------- 登录 ----------------

    /**
     * 完整登录：SSO → WebVPN → 教务。阻塞调用，放 IO 线程。
     * @param manual 非空时：自动识别连续失败后把验证码交给界面手动滑动。
     */
    fun login(userRaw: String, pwd: String, manual: ManualCaptcha? = null): Outcome {
        val user = userRaw.trim()
        if (user.isEmpty() || pwd.isEmpty()) return Outcome(false, "学号和密码都要填")
        lastError = ""
        return try {
            val first = portalCasRest(user, pwd, "$WEBVPN/users/auth/cas/callback", manual)
                ?: return Outcome(false, if (manual?.cancelled == true) "已取消验证码" else "智慧莆院登录失败：" + lastError.ifBlank { "验证码识别或账号校验未通过" })
            val cbResp = client.newCall(Request.Builder().url(first.redirectUrl).header("User-Agent", UA).get().build()).execute()
            cbResp.use { if (!it.isSuccessful) return Outcome(false, "WebVPN 回调失败 HTTP ${it.code}") }
            val second = portalCasRest(user, pwd, "http://172.16.9.206/sso/ddlogin", manual)
                ?: return Outcome(false, if (manual?.cancelled == true) "已取消验证码" else "教务票据获取失败：" + lastError.ifBlank { "验证码识别或账号校验未通过" })
            val ticket = Regex("ticket=([^&]+)").find(second.redirectUrl)?.groupValues?.getOrNull(1)
                ?: return Outcome(false, "教务票据缺失：${second.redirectUrl.take(60)}")
            val ddUrl = "$JWPROXY/sso/ddlogin?ticket=$ticket"
            val dd = client.newCall(Request.Builder().url(ddUrl).header("User-Agent", UA).get().build()).execute()
            val finalUrl: String
            val body: String
            dd.use { finalUrl = it.request.url.toString(); body = it.body?.string().orEmpty() }
            if (!finalUrl.contains("jwglxt") && !body.contains("教学管理信息服务平台")) {
                return Outcome(false, "教务单点登录未落地：${finalUrl.take(90)}")
            }
            Outcome(true, "已登录教务系统")
        } catch (e: Exception) {
            Outcome(false, "登录异常：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private data class CasRest(val redirectUrl: String, val accessToken: String)

    private data class FetchedCaptcha(val token: String, val secret: String, val background: Bitmap, val jigsaw: Bitmap)

    /** 一次 cas-rest 登录（含滑块验证码重试；自动识别失败可转手动滑动）。 */
    private fun portalCasRest(user: String, pwd: String, service: String, manual: ManualCaptcha?): CasRest? {
        var autoAttempts = 0
        var manualRounds = 0
        while (autoAttempts < CAPTCHA_RETRY) {
            val attempt = autoAttempts
            val ch = fetchCaptcha()
            if (ch == null) { lastError = "取验证码失败（网络异常）"; autoAttempts++; continue }
            val cv: String? = if (manual == null) {
                autoAttempts++
                solveAuto(ch, attempt)
            } else {
                // 先自动试 2 次，不行就交给用户滑
                if (autoAttempts < AUTO_ATTEMPTS) { autoAttempts++; solveAuto(ch, attempt) }
                else {
                    autoAttempts = CAPTCHA_RETRY
                    if (manualRounds >= MANUAL_ROUNDS) { lastError = "手动验证码多次未通过"; return null }
                    manualRounds++
                    val challenge = CaptchaChallenge(ch.token, ch.secret, ch.background, ch.jigsaw)
                    val x = manual.ask(challenge)
                    if (x == null) { lastError = "已取消验证码"; return null }
                    verifyCaptcha(ch, x, "manual#$manualRounds")
                }
            }
            if (cv == null) { android.util.Log.w(TAG, "captcha attempt=$attempt 未拿到 captchaVerification"); continue }
            val body = JSONObject().apply {
                put("username", sm2Encrypt(user))
                put("password", sm2Encrypt(pwd))
                put("captchaVO", JSONObject().put("captchaVerification", cv))
                put("mode", "cas-rest")
                put("service", service)
            }.toString()
            val req = Request.Builder().url("$OSS/api/auth/login/slide/v1")
                .header("User-Agent", UA).header("Referer", "$OSS/login").header("Origin", OSS)
                .post(body.toRequestBody(JSON)).build()
            val text = try {
                portalClient.newCall(req).execute().use { it.body?.string().orEmpty() }
            } catch (e: Exception) {
                android.util.Log.w(TAG, "login attempt=$attempt 网络异常 ${e.message}")
                lastError = "网络异常：${e.message}"
                return null
            }
            val j = runCatching { JSONObject(text) }.getOrNull()
            if (j == null) {
                android.util.Log.w(TAG, "login attempt=$attempt 非 JSON 响应：${text.take(160)}")
                lastError = "登录响应异常"
                continue
            }
            android.util.Log.i(TAG, "login attempt=$attempt code=${j.optInt("code", -1)} msg=${j.optString("msg")}")
            if (j.optInt("code", -1) == 0) {
                val d = j.optJSONObject("data") ?: continue
                val redirect = d.optString("redirect_url", "")
                if (redirect.isBlank()) continue
                return CasRest(redirect, d.optString("access_token", ""))
            }
            val msg = j.optString("msg")
            lastError = when {
                msg.contains("验证码") -> "验证码未通过：$msg"
                msg.contains("密码") || msg.contains("账号") || msg.contains("用户") -> "账号校验未通过：$msg"
                else -> msg.ifBlank { "登录失败" }
            }
            // 账号密码错误再重试也没意义：直接停，交给界面报错
            if (!msg.contains("验证码")) return null
        }
        return null
    }

    /** 取一张滑块验证码（底图 + 拼图块 + token/secret）。 */
    private fun fetchCaptcha(): FetchedCaptcha? {
        val getBody = JSONObject().put("captchaType", "blockPuzzle").toString()
        val getReq = Request.Builder().url("$OSS/api/auth/captcha/get")
            .header("User-Agent", UA).header("Referer", "$OSS/login").header("Origin", OSS)
            .post(getBody.toRequestBody(JSON)).build()
        val rawGet = try {
            portalClient.newCall(getReq).execute().use { it.body?.string().orEmpty() }
        } catch (e: Exception) {
            android.util.Log.w(TAG, "captcha/get 网络异常 ${e.message}")
            return null
        }
        val rep = runCatching { JSONObject(rawGet) }.getOrNull()
        if (rep == null) { android.util.Log.w(TAG, "captcha/get 非 JSON：${rawGet.take(160)}"); return null }
        val d = rep.optJSONObject("repData")
        if (d == null) { android.util.Log.w(TAG, "captcha/get 无 repData：${rawGet.take(160)}"); return null }
        val token = d.optString("token")
        val secret = d.optString("secretKey")
        if (token.isEmpty() || secret.isEmpty()) return null
        val origBytes = AndroidBase64.decode(d.optString("originalImageBase64"), AndroidBase64.DEFAULT)
        val jigBytes = AndroidBase64.decode(d.optString("jigsawImageBase64"), AndroidBase64.DEFAULT)
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPremultiplied = false
            inScaled = false
        }
        val orig = BitmapFactory.decodeByteArray(origBytes, 0, origBytes.size, opts) ?: return null
        val jig = BitmapFactory.decodeByteArray(jigBytes, 0, jigBytes.size, opts) ?: return null
        return FetchedCaptcha(token, secret, orig, jig)
    }

    /** 自动识别滑块：按 alpha 形状与目标色 (113,123,143) 的匹配度找横向位移，并提交校验。 */
    private fun solveAuto(ch: FetchedCaptcha, attempt: Int): String? {
        val orig = ch.background; val jig = ch.jigsaw
        val w = orig.width; val h = orig.height
        val px = IntArray(w * h); orig.getPixels(px, 0, w, 0, 0, w, h)
        val jw = jig.width; val jh = jig.height
        val jpx = IntArray(jw * jh); jig.getPixels(jpx, 0, jw, 0, 0, jw, jh)
        val xs = ArrayList<Int>(); val ys = ArrayList<Int>()
        for (y in 0 until jh) for (x in 0 until jw) {
            if ((jpx[y * jw + x] ushr 24) and 0xFF > 128) { xs.add(x); ys.add(y) }
        }
        if (xs.isEmpty()) return null
        val maxDx = (w - 47).coerceAtLeast(0)
        val scored = ArrayList<Pair<Double, Int>>(maxDx + 1)
        for (dx in 0..maxDx) {
            var hit = 0; var n = 0
            for (i in xs.indices) {
                val x = dx + xs[i]
                if (x >= w) continue
                val c = px[ys[i] * w + x]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                if (abs(r - 113) + abs(g - 123) + abs(b - 143) < 45) hit++
                n++
            }
            scored.add((if (n == 0) 0.0 else hit.toDouble() / n) to dx)
        }
        // 与参考实现一致：分数降序，同分取 dx 大的（Python 元组降序）；稳定排序同分保留 dx 升序会差 1 像素。
        scored.sortWith(compareByDescending<Pair<Double, Int>> { it.first }.thenByDescending { it.second })
        val top = scored.take(3)
        val n = (top.sumOf { it.second }.toDouble() / top.size).roundToInt()
        return verifyCaptcha(ch, n, "auto#$attempt")
    }

    /** 提交一次滑块位置校验；通过返回 captchaVerification，不通过返回 null。 */
    private fun verifyCaptcha(ch: FetchedCaptcha, n: Int, tag: String): String? {
        val token = ch.token; val secret = ch.secret
        // 注意：pointJson 是密文，而 captchaVerification 的明文是 token + "---" + 明文 JSON，整体再 AES 一次。
        val plainPoint = "{\"x\":$n,\"y\":5}"
        val pointJson = aesEcbB64(plainPoint, secret.toByteArray(Charsets.UTF_8))
        val checkBody = JSONObject().apply {
            put("captchaType", "blockPuzzle"); put("pointJson", pointJson); put("token", token)
        }.toString()
        val checkReq = Request.Builder().url("$OSS/api/auth/captcha/check")
            .header("User-Agent", UA).header("Referer", "$OSS/login").header("Origin", OSS)
            .post(checkBody.toRequestBody(JSON)).build()
        val checkText = try {
            portalClient.newCall(checkReq).execute().use { it.body?.string().orEmpty() }
        } catch (e: Exception) {
            android.util.Log.w(TAG, "captcha/check 网络异常 ${e.message}")
            return null
        }
        val check = runCatching { JSONObject(checkText) }.getOrNull()
        if (check == null) { android.util.Log.w(TAG, "captcha/check 非 JSON：${checkText.take(160)}"); return null }
        val repCode = check.optString("repCode")
        if (repCode != "0000") {
            android.util.Log.w(TAG, "captcha/check 失败[$tag] x=$n repCode=$repCode repMsg=${check.optString("repMsg")}")
            return null
        }
        android.util.Log.i(TAG, "captcha/check 通过[$tag] x=$n 图=${ch.background.width}x${ch.background.height}")
        return aesEcbB64("$token---$plainPoint", secret.toByteArray(Charsets.UTF_8))
    }

    // ---------------- 教务接口 ----------------

    fun hasSession(): Boolean = jar.all().any { it.name == "JSESSIONID" && it.path == "/jwglxt" }

    fun logout() { jar.clear() }

    /**
     * 轮询专用的轻量会话探测：带缓存的 JSESSIONID 直接 POST 一次考试查询（最小载荷），
     * 返回体是 HTML 登录页（含 <title>）说明会话已过期；网络异常抛出，由调用方按「暂时失败」处理而不是误判为过期。
     */
    @Volatile private var probeTerm: Pair<String, String>? = null

    /** 轮询探活时记住上次成功的学年学期，避免每次都重新枚举学期。 */
    fun setProbeTerm(xnm: String, xqm: String) {
        if (xnm.isNotBlank() && xqm.isNotBlank()) probeTerm = xnm to xqm
    }

    fun sessionAlive(): Boolean {
        if (!hasSession()) return false
        val t: Pair<String, String> = probeTerm ?: (JwParser.termOptions().firstOrNull()?.let { it.first to it.second } ?: return false)
        val xnm = t.first
        val xqm = t.second
        val body = exams(xnm, xqm)
        return !body.trimStart().startsWith("<") && !body.contains("<title>")
    }

    fun timetable(xnm: String, xqm: String): String = postForm(
        "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151",
        listOf("xnm" to xnm, "xqm" to xqm, "kzlx" to "ck", "xsdm" to "", "kclbdm" to "", "kclxdm" to ""),
        "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151",
    )

    fun exams(xnm: String, xqm: String): String = postForm(
        "/kwgl/kscx_cxXsksxxIndex.html?doType=query",
        listOf(
            "xnm" to xnm, "xqm" to xqm, "ksmcdmb_id" to "", "kch" to "", "kc" to "", "ksrq" to "", "kkbm_id" to "",
            "_search" to "false", "nd" to System.currentTimeMillis().toString(),
            "queryModel.showCount" to "200", "queryModel.currentPage" to "1",
            "queryModel.sortName" to "", "queryModel.sortOrder" to "asc", "time" to "0",
        ),
        "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105",
    )

    /** 空教室：xqhId 紫霄 A6CFC2903F07009EE0537F000001009E / 学园 1；week 1..30；weekday 1..7；periods 1..10。 */
    fun rooms(xqhId: String, xnm: String, xqm: String, week: Int, weekday: Int, periods: Collection<Int>): String = postForm(
        "/cdjy/cdjy_cxKxcdlb.html?doType=query",
        listOf(
            "xqh_id" to xqhId, "xnm" to xnm, "xqm" to xqm, "cdlb_id" to "", "lh" to "", "jyfs" to "0",
            "zcd" to JwParser.weekMask(week).toString(), "xqj" to weekday.toString(),
            "jcd" to JwParser.periodMask(periods).toString(),
            "_search" to "false", "nd" to System.currentTimeMillis().toString(),
            "queryModel.showCount" to "500", "queryModel.currentPage" to "1",
            "queryModel.sortName" to "cdbh", "queryModel.sortOrder" to "asc", "time" to "0",
        ),
        "/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155",
    )

    /**
     * 学生个人成绩查询（正方 N305005）：按学年 xnm / 学期 xqm 查，返回 JSON 文本（items 数组）。
     * 页面入口 /cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005，查询动作 /cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005。
     */
    fun grades(xnm: String, xqm: String): String = postForm(
        "/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005",
        listOf(
            "xnm" to xnm, "xqm" to xqm, "kcmc" to "", "sfzgcj" to "", "kcbj" to "", "kcbm" to "", "xsfs" to "",
            "zscjl" to "", "zscjr" to "", "pkey" to "", "_search" to "false", "nd" to System.currentTimeMillis().toString(),
            "queryModel.showCount" to "100", "queryModel.currentPage" to "1",
            "queryModel.sortName" to "", "queryModel.sortOrder" to "asc", "time" to "0",
        ),
        "/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005",
    )

    private fun postForm(pathAndQuery: String, params: List<Pair<String, String>>, refererPath: String): String {
        val form = FormBody.Builder().apply { params.forEach { add(it.first, it.second) } }.build()
        val req = Request.Builder().url(JWPROXY + "/jwglxt" + pathAndQuery)
            .header("User-Agent", UA)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", JWPROXY + "/jwglxt" + refererPath)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .post(form).build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("教务接口 HTTP ${resp.code}")
            if (text.trimStart().startsWith("<") || text.contains("<title>")) {
                throw IllegalStateException("教务会话已过期，请重新登录")
            }
            return text
        }
    }

    // ---------------- 加密工具 ----------------

    private fun aesEcbB64(text: String, key: ByteArray): String {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return Base64.getEncoder().encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /** SM2 公钥加密，输出 C1C3C2（含 04 前缀）小写 hex，与智慧莆院前端 SM2 工具一致。 */
    private fun sm2Encrypt(text: String): String {
        val x9 = GMNamedCurves.getByName("sm2p256v1")
        val domain = ECDomainParameters(x9.curve, x9.g, x9.n, x9.h, x9.seed)
        val point = x9.curve.decodePoint(hexToBytes(SM2_PUB))
        val pub = ECPublicKeyParameters(point, domain)
        val engine = SM2Engine(SM2Engine.Mode.C1C3C2)
        engine.init(true, ParametersWithRandom(pub, SecureRandom()))
        val input = text.toByteArray(Charsets.UTF_8)
        return bytesToHex(engine.processBlock(input, 0, input.size))
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) out[i] = ((Character.digit(hex[i * 2], 16) shl 4) or Character.digit(hex[i * 2 + 1], 16)).toByte()
        return out
    }

    private fun bytesToHex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (v in b) { val n = v.toInt() and 0xFF; sb.append(HEX[n ushr 4]).append(HEX[n and 0x0F]) }
        return sb.toString()
    }

    // ---------------- Cookie 存储 ----------------

    /** 仅内存的 CookieJar，给 SSO 门户用（保持 WAF 会话 cookie）。 */
    private class MemoryCookieJar : CookieJar {
        private val list = ArrayList<Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            for (c in cookies) { list.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }; list.add(c) }
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> = list.filter { it.matches(url) }
    }

    /** 持久化 CookieJar：WebVPN + 正方会话。 */
    class PersistentCookieJar(private val prefs: SharedPreferences) : CookieJar {
        private val list = ArrayList<Cookie>()
        private val lock = Any()

        init { load() }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(lock) {
                for (c in cookies) {
                    list.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                    list.add(c)
                }
                persist()
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            synchronized(lock) {
                val now = System.currentTimeMillis()
                return list.filter { it.matches(url) && (it.expiresAt > now || it.persistent.not() && it.expiresAt == Long.MAX_VALUE) }
            }
        }

        fun all(): List<Cookie> = synchronized(lock) { list.toList() }

        fun clear() {
            synchronized(lock) { list.clear(); prefs.edit().remove(KEY).apply() }
        }

        private fun persist() {
            val arr = JSONArray()
            for (c in list) {
                arr.put(JSONObject().apply {
                    put("name", c.name); put("value", c.value); put("domain", c.domain); put("path", c.path)
                    put("secure", c.secure); put("httpOnly", c.httpOnly); put("hostOnly", c.hostOnly)
                    put("expiresAt", c.expiresAt)
                })
            }
            prefs.edit().putString(KEY, arr.toString()).apply()
        }

        private fun load() {
            val raw = prefs.getString(KEY, null) ?: return
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val b = Cookie.Builder()
                    .name(o.optString("name")).value(o.optString("value"))
                val domain = o.optString("domain")
                if (o.optBoolean("hostOnly", false)) b.hostOnlyDomain(domain) else b.domain(domain.trimStart('.'))
                b.path(o.optString("path", "/"))
                if (o.optBoolean("secure", false)) b.secure()
                if (o.optBoolean("httpOnly", false)) b.httpOnly()
                val exp = o.optLong("expiresAt", Long.MAX_VALUE)
                if (exp != Long.MAX_VALUE) b.expiresAt(exp)
                runCatching { list.add(b.build()) }
            }
        }

        companion object { private const val KEY = "cookies_v1" }
    }

    companion object {
        private const val OSS = "https://oss.ptu.edu.cn"
        private const val WEBVPN = "https://webvpn.ptu.edu.cn"
        private const val JWPROXY = "https://172-16-9-206.webvpn.ptu.edu.cn"
        private const val UA = "Mozilla/5.0 (Linux; Android 14; PTU) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        private const val SM2_PUB = "0446fd55c96538b12444b091cfeca8fcb507cecd20c2c72e08986142f65dd3a37a399faef1d4487ecb4ca6f80aebac831594933ae042cf2ede3d80026206a808fc"
        private const val CAPTCHA_RETRY = 6
        private const val AUTO_ATTEMPTS = 2
        private const val MANUAL_ROUNDS = 5
        private const val TAG = "PTU_JW"
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private const val HEX = "0123456789abcdef"
        const val XQH_ZIXIAO = "A6CFC2903F07009EE0537F000001009E"
        const val XQH_XUEYUAN = "1"

        fun open(ctx: Context): JwClient = JwClient(ctx.applicationContext)
    }
}

/** 进程级单例 CookieJar。 */
object JwCookies {
    @Volatile private var jar: JwClient.PersistentCookieJar? = null
    fun get(ctx: Context): JwClient.PersistentCookieJar =
        jar ?: synchronized(this) {
            jar ?: JwClient.PersistentCookieJar(ctx.applicationContext.getSharedPreferences("ptu_jw_cookies", Context.MODE_PRIVATE)).also { jar = it }
        }
    fun clear(ctx: Context) { synchronized(this) { jar?.clear(); jar = null } }
}
