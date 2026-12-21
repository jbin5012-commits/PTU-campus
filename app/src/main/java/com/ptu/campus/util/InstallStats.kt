package com.ptu.campus.util

import android.content.Context
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.SecureRandom
import okhttp3.CertificatePinner
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import com.ptu.campus.R
import java.util.concurrent.TimeUnit

/**
 * 匿名安装数上报：只为后台概览的「累计使用人数（按安装数估算）」服务。
 *
 * ## 采集边界（刻意收窄，改动前务必读完）
 * - **只**上报一个本地随机生成的匿名安装 ID，请求体有且只有 `{"iid":"…"}` 一个字段。
 * - 不读、不传账号、手机号、通讯录、广告 ID、设备序列号、ANDROID_ID、机型、系统版本、位置。
 * - 不采集页面访问、功能使用、会话时长、活跃天数、崩溃日志。
 * - 不产生任何用户可见的界面元素：不弹窗、不 toast、不写状态文字、不加开关项。
 *
 * ## 幂等
 * 服务端按 iid 去重，`counted=false` 说明这一装机量已经计过，同样视为成功并落标记；
 * 只有「网络异常 / 服务端 5xx / 404 / 429」才保持待上报状态，留到下次启动再试。
 * 同一进程内绝不重试（[sentThisProcess] 兜住），避免在弱网下反复打扰主流程。
 *
 * ## 失败处理
 * [report] 全程吞异常，任何分支都不会向调用方抛错，也不会阻塞主线程——
 * 调用方应当在后台线程里 fire-and-forget。
 */
internal object InstallStats {

    /** 总开关：改成 false 就完全不发请求，便于随时下线。刻意不从界面暴露。 */
    const val INSTALL_STATS_ENABLED = true

    private const val ENDPOINT = "https://47.98.45.1/ptu/api/stats/install"

    private const val SETTLE_DELAY_MS = 4_000L
    private const val TIMEOUT_SECONDS = 5L

    private const val PREFS = "ptu_install_stats"
    private const val KEY_IID = "install_id"
    private const val KEY_DONE = "upload_done"

    @Volatile
    private var sentThisProcess = false

    /**
     * 在一次启动之后调用一次；内部自己起后台线程，立刻返回，不阻塞调用方。
     * 凡是需要「首屏可见后再发」的地方，隔着 [SETTLE_DELAY_MS] 再发，避免和启动期抢占网络。
     */
    fun report(context: Context) {
        if (!INSTALL_STATS_ENABLED || sentThisProcess) return
        sentThisProcess = true
        val app = context.applicationContext
        Thread({
            runCatching {
                Thread.sleep(SETTLE_DELAY_MS)
                if (!uploadIfNeeded(app)) return@runCatching
            }
        }, "ptu-install-stats").apply { isDaemon = true; start() }
    }

    /**
     * 真正发请求的那一步。返回 true 表示这次调用「有了结论」（成功或永不再试），
     * 返回 false 表示这次没成、下次启动可以再试。任何异常都在内部吞成 false。
     */
    internal fun uploadIfNeeded(context: Context): Boolean = runCatching {
        if (!INSTALL_STATS_ENABLED) return true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_DONE, false)) return true

        val iid = ensureInstallId(prefs)
        val outcome = post(iid, buildClient(context))
        when (outcome) {
            Outcome.SUCCESS -> {
                prefs.edit().putBoolean(KEY_DONE, true).apply()
                true
            }
            // ID 不合规：重新生成一个，下次启动用新 ID 再试。
            Outcome.BAD_ID -> {
                InstallStatsId.generate().let { prefs.edit().putString(KEY_IID, it).apply() }
                false
            }
            // 429 与 5xx/404/网络异常都留到下次启动，不在同一会话里循环重试。
            Outcome.NOT_NOW -> false
        }
    }.getOrElse { false }

    /** 读取已保存的安装 ID；缺失或格式不合法就重新生成并落盘。 */
    internal fun ensureInstallId(prefs: android.content.SharedPreferences): String {
        val saved = prefs.getString(KEY_IID, null)
        if (InstallStatsId.isValid(saved)) return saved!!
        val fresh = InstallStatsId.generate()
        runCatching { prefs.edit().putString(KEY_IID, fresh).apply() }
        return fresh
    }

    private enum class Outcome { SUCCESS, BAD_ID, NOT_NOW }

    /**
     * 证书指纹（SHA-256），服务器自签证书 `CN=47.98.45.1` 的叶子指纹。
     * 只对这一个 host 生效；证书轮换后需要同步更新这张表和 `res/raw/stats_server.cer`。
     */
    private val PIN_SHA256 = "sha256/b7f2376ce099e3610257f16020296790bb146f5780fec07e64d0807f5e8e5218"

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /**
     * 只对 47.98.45.1 固定指纹：别的 host 仍走系统信任链，不存在「全局关校验」。
     * 不设置 HostnameVerifier，证书里本来就有 IP SAN，域名校验照常进行。
     */
    private fun buildClient(context: Context): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .certificatePinner(
                CertificatePinner.Builder()
                    .add("47.98.45.1", PIN_SHA256)
                    .build(),
            )

        // 自签证书不会被系统信任，这里只把这一张证书放进信任表；解析失败就退回系统默认 +
        // 固定指纹（旧系统上仍会因自签失败，但绝不会因此放宽任何校验）。
        runCatching {
            val cert = context.resources.openRawResource(R.raw.stats_server)
                .use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
            val (socketFactory, trustManager) = TrustListFactory.create(cert)
            builder.sslSocketFactory(socketFactory, trustManager)
        }

        return builder.build()
    }

    private fun post(iid: String, client: OkHttpClient): Outcome {
        val body = JSONObject().put("iid", iid).toString()
            .toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder().url(ENDPOINT).post(body).build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 200 -> {
                        val json = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrNull()
                        if (json?.optBoolean("ok", false) == true) Outcome.SUCCESS else Outcome.NOT_NOW
                    }
                    // 只认 400 + bad_install_id 为「ID 有问题」，其余 400 当作服务端侧问题。
                    response.code == 400 -> {
                        val json = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrNull()
                        if (json?.optString("reason") == "bad_install_id") Outcome.BAD_ID else Outcome.NOT_NOW
                    }
                    else -> Outcome.NOT_NOW
                }
            }
        }.getOrElse { Outcome.NOT_NOW }
    }

}

/**
 * 安装 ID 的纯逻辑部分，抽出来是为了能在 JVM 单测里直接断言格式，
 * 不必把 SharedPreferences / OkHttp 拖进测试。
 */
internal object InstallStatsId {

    private val PATTERN = Regex("^[A-Za-z0-9_-]{16,64}$")
    private val secureRandom: SecureRandom by lazy { SecureRandom() }
    private const val HEX = "0123456789abcdef"

    /** 32 位十六进制：16 字节安全随机数。 */
    fun generate(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        val sb = StringBuilder(32)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    /** 服务端口径：16~64 位，仅字母、数字、下划线、短横线。 */
    fun isValid(value: String?): Boolean = value != null && PATTERN.matches(value)
}
