package com.ptu.campus.net

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64 as AndroidBase64
import com.ptu.campus.util.HttpClients
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.bouncycastle.asn1.gm.GMNamedCurves
import org.bouncycastle.crypto.engines.SM2Engine
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import org.bouncycastle.crypto.params.ParametersWithRandom
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 智慧莆院统一认证（oss.ptu.edu.cn）的原生登录实现，不依赖内置浏览器。
 *
 * 与官网前端完全同一条链路：
 * 1. `POST /api/auth/captcha/get` 取滑块底图 + 拼图 + token + secretKey；
 * 2. 用户拖动拼图对齐缺口，`POST /api/auth/captcha/check` 提交
 *    `pointJson = AES-ECB(secretKey, {"x":n,"y":5})`；
 *    通过后 `captchaVerification = AES-ECB(secretKey, "<token>---{\"x\":n,\"y\":5}")`；
 * 3. `POST /api/auth/login/slide/v1`，账号密码各自 SM2 加密，带上 captchaVO；
 *    成功返回 `data.access_token` 与 `data.redirect_url`，后者带 `?ticket=`；
 * 4. 拿 ticket 调图书馆 `/auth/login/code` 换 Bearer 会话（见 [LibtopClient.exchangeTicket]）。
 *
 * 账号密码只在本机内存里过一遍就发走，不落盘。
 */
class CasLogin(
    private val base: String = OSS,
    private val http: OkHttpClient = defaultHttp(),
) {
    /** 一张滑块验证码：底图 + 拼图块 + 校验用的 token/secretKey。 */
    data class Captcha(
        val token: String,
        val secret: String,
        val background: Bitmap,
        val jigsaw: Bitmap,
    ) {
        /** 拼图可拖动的最大横向位移（与原图像素同一坐标系）。 */
        val maxDx: Int get() = (background.width - jigsaw.width).coerceAtLeast(0)
    }

    /** 登录结果：成功带 accessToken 与回跳地址；失败带可直接展示的中文原因。 */
    sealed class Outcome {
        data class Ok(val accessToken: String, val redirectUrl: String) : Outcome()
        data class Err(val message: String, val captchaRejected: Boolean = false) : Outcome()
    }

    // ---------------- 验证码 ----------------

    /** 取一张滑块验证码；网络异常或返回结构不符时返回 null。 */
    fun fetchCaptcha(): Captcha? {
        val raw = post(
            "/api/auth/captcha/get",
            JSONObject().put("captchaType", "blockPuzzle").toString(),
        ) ?: return null
        val rep = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val d = rep.optJSONObject("repData") ?: return null
        val token = d.optString("token")
        val secret = d.optString("secretKey")
        if (token.isEmpty() || secret.isEmpty()) return null
        val bg = decode(d.optString("originalImageBase64")) ?: return null
        val jg = decode(d.optString("jigsawImageBase64")) ?: return null
        return Captcha(token, secret, bg, jg)
    }

    /**
     * 提交滑块位置；通过返回 captchaVerification，不通过返回 null。
     * [x] 是原图像素坐标系里的横向位移，与拼图块左边对齐缺口。
     */
    fun verify(captcha: Captcha, x: Int): String? {
        val px = x.coerceIn(0, captcha.maxDx)
        val plain = pointJson(px)
        val body = JSONObject().apply {
            put("captchaType", "blockPuzzle")
            put("pointJson", aesEcbB64(plain, captcha.secret))
            put("token", captcha.token)
        }.toString()
        val raw = post("/api/auth/captcha/check", body) ?: return null
        val rep = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (rep.optString("repCode") != "0000") return null
        return verification(captcha.token, px, captcha.secret)
    }

    /** 自动识别：按拼图 alpha 形状与缺口底色 (113,123,143) 的匹配度找位移，供「自动对齐」用。 */
    fun autoOffset(captcha: Captcha): Int {
        val w = captcha.background.width
        val h = captcha.background.height
        val px = IntArray(w * h)
        captcha.background.getPixels(px, 0, w, 0, 0, w, h)
        val jw = captcha.jigsaw.width
        val jh = captcha.jigsaw.height
        val jpx = IntArray(jw * jh)
        captcha.jigsaw.getPixels(jpx, 0, jw, 0, 0, jw, jh)
        return solveOffset(px, w, h, jpx, jw, jh)
    }

    // ---------------- 登录 ----------------

    /**
     * 提交账号密码。账号密码先 SM2 加密，再带上滑块验证结果；
     * [clientId]/[redirectUri] 决定回跳落点（图书馆用 [LibtopClient] 里的常量）。
     */
    fun login(
        user: String,
        pwd: String,
        captchaVerification: String,
        clientId: String = LibtopClient.CLIENT_ID,
        redirectUri: String = LibtopClient.REDIRECT_URI,
    ): Outcome {
        val body = JSONObject().apply {
            put("username", sm2Encrypt(user.trim()))
            put("password", sm2Encrypt(pwd))
            put("captchaVO", JSONObject().put("captchaVerification", captchaVerification))
            put("mode", "cas")
            put("clientId", clientId)
            put("redirectUri", redirectUri)
        }.toString()
        val raw = post("/api/auth/login/slide/v1", body)
            ?: return Outcome.Err("网络异常，登录请求没有发出去")
        val j = runCatching { JSONObject(raw) }.getOrNull()
            ?: return Outcome.Err("登录响应异常：${raw.take(80)}")
        val code = j.optInt("code", -1)
        if (code != 0) {
            val msg = j.optString("msg").ifBlank { "登录失败（code=$code）" }
            return Outcome.Err(msg, captchaRejected = msg.contains("验证"))
        }
        val d = j.optJSONObject("data") ?: return Outcome.Err("登录响应缺少 data")
        return Outcome.Ok(d.optString("access_token"), d.optString("redirect_url"))
    }

    /**
     * 从回跳地址里取出 ticket。地址里没有时，按该地址跟一次重定向，从最终地址里取。
     * 取不到返回 null。
     */
    fun resolveTicket(redirectUrl: String): String? {
        ticketOf(redirectUrl)?.let { return it }
        if (redirectUrl.isBlank()) return null
        val req = Request.Builder().url(redirectUrl).header("User-Agent", UA).get().build()
        return try {
            http.newCall(req).execute().use { ticketOf(it.request.url.toString()) }
        } catch (e: Exception) {
            null
        }
    }

    // ---------------- 内部 ----------------

    private fun post(path: String, body: String): String? {
        val req = Request.Builder().url(base + path)
            .header("User-Agent", UA)
            .header("Referer", "$base/user/login")
            .header("Origin", base)
            .header("Content-Type", JSON_TYPE)
            .post(body.toRequestBody(JSON_MEDIA))
            .build()
        return try {
            http.newCall(req).execute().use { it.body?.string() }
        } catch (e: Exception) {
            null
        }
    }

    private fun decode(b64: String): Bitmap? {
        if (b64.isBlank()) return null
        val bytes = runCatching { AndroidBase64.decode(b64, AndroidBase64.DEFAULT) }.getOrNull() ?: return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            // 必须预乘：Compose 的 Canvas 拒绝绘制非预乘位图（会直接 FATAL）。
            inPremultiplied = true
            inScaled = false
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    companion object {
        const val OSS = "https://oss.ptu.edu.cn"
        const val UA = LibtopClient.UA
        private const val JSON_TYPE = "application/json;charset=UTF-8"
        private val JSON_MEDIA = JSON_TYPE.toMediaType()

        /** 智慧莆院前端 SM2 公钥（与教务登录用的是同一把）。 */
        private const val SM2_PUB = "0446fd55c96538b12444b091cfeca8fcb507cecd20c2c72e08986142f65dd3a37a399faef1d4487ecb4ca6f80aebac831594933ae042cf2ede3d80026206a808fc"
        private const val HEX = "0123456789abcdef"

        private fun defaultHttp(): OkHttpClient =
            HttpClients.builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()

        /** 滑块明文坐标：官网固定 y=5，只提交横向位移。 */
        fun pointJson(x: Int): String = "{\"x\":$x,\"y\":5}"

        /** 校验通过的凭据：`AES-ECB(secretKey, "<token>---<明文坐标>")`。 */
        fun verification(token: String, x: Int, secret: String): String =
            aesEcbB64("$token---${pointJson(x)}", secret)

        /** 从任意地址里取 ticket（`?ticket=xxx` / `&ticket=xxx`），没有返回 null。 */
        fun ticketOf(url: String): String? {
            val s = url.trim()
            if (s.isEmpty()) return null
            val i = s.indexOf("ticket=")
            if (i < 0) return null
            var v = s.substring(i + 7)
            val cut = v.indexOfFirst { it == '&' || it == '#' }
            if (cut >= 0) v = v.substring(0, cut)
            return v.takeIf { it.isNotBlank() }
        }

        /**
         * 纯函数版滑块求解：按拼图不透明像素的形状，逐像素比较底图颜色与缺口底色
         * (113,123,143) 的曼哈顿距离，取命中率最高的 3 个位移求均值。
         * 抽成纯函数是为了能在 JVM 单测里用构造的像素数组验证。
         */
        fun solveOffset(px: IntArray, w: Int, h: Int, jpx: IntArray, jw: Int, jh: Int): Int {
            val xs = ArrayList<Int>()
            val ys = ArrayList<Int>()
            for (y in 0 until minOf(jh, h)) {
                for (x in 0 until jw) {
                    if ((jpx[y * jw + x] ushr 24) and 0xFF > 128) {
                        xs.add(x); ys.add(y)
                    }
                }
            }
            if (xs.isEmpty()) return 0
            val maxDx = (w - jw).coerceAtLeast(0)
            val scored = ArrayList<Pair<Double, Int>>(maxDx + 1)
            for (dx in 0..maxDx) {
                var hit = 0
                var n = 0
                for (i in xs.indices) {
                    val x = dx + xs[i]
                    if (x >= w) continue
                    val c = px[ys[i] * w + x]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    if (abs(r - 113) + abs(g - 123) + abs(b - 143) < 45) hit++
                    n++
                }
                scored.add((if (n == 0) 0.0 else hit.toDouble() / n) to dx)
            }
            // 与官网参考实现一致：分数降序，同分取位移大的（Python 元组降序语义）。
            scored.sortWith(compareByDescending<Pair<Double, Int>> { it.first }.thenByDescending { it.second })
            val top = scored.take(3)
            return (top.sumOf { it.second }.toDouble() / top.size).roundToInt().coerceIn(0, maxDx)
        }

        private fun aesEcbB64(text: String, key: String): String {
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"))
            return java.util.Base64.getEncoder().encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
        }

        /** SM2 公钥加密，输出 C1C3C2（含 04 前缀）小写 hex，与官网前端一致。 */
        private fun sm2Encrypt(text: String): String {
            val x9 = GMNamedCurves.getByName("sm2p256v1")
            val domain = ECDomainParameters(x9.curve, x9.g, x9.n, x9.h, x9.seed)
            val point = x9.curve.decodePoint(hexToBytes(SM2_PUB))
            val pub = ECPublicKeyParameters(point, domain)
            val engine = SM2Engine(SM2Engine.Mode.C1C3C2)
            engine.init(true, ParametersWithRandom(pub, SecureRandom()))
            val input = text.toByteArray(Charsets.UTF_8)
            val out = engine.processBlock(input, 0, input.size)
            val sb = StringBuilder(out.size * 2)
            for (v in out) {
                val n = v.toInt() and 0xFF
                sb.append(HEX[n ushr 4]).append(HEX[n and 0x0F])
            }
            return sb.toString()
        }

        private fun hexToBytes(hex: String): ByteArray {
            val out = ByteArray(hex.length / 2)
            for (i in out.indices) {
                out[i] = ((Character.digit(hex[i * 2], 16) shl 4) or Character.digit(hex[i * 2 + 1], 16)).toByte()
            }
            return out
        }
    }
}
