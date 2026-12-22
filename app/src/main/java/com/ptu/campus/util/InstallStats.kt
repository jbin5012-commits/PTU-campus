package com.ptu.campus.util

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.ptu.campus.R
import okhttp3.CertificatePinner
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * 匿名安装数上报：只为后台概览的「累计使用人数（按安装数估算）」服务。
 *
 * - 只发一个随机 UUID（`iid`），不带任何硬件标识、账号或页面信息；
 * - 每台设备每装一次最多计一次，`iid` 存在应用私有 SharedPreferences；
 * - 关闭开关 [INSTALL_STATS_ENABLED] 就彻底不联网。
 *
 * 服务端 `POST /ptu/api/stats/install`，请求体 `{"iid":"…"}`，`{"ok":true}` 表示记下。
 *
 * ## 失败处理
 * [report] 全程吞异常，任何分支都不会向调用方抛错，也不会阻塞主线程——
 * 调用方应当在后台线程里 fire-and-forget。
 *
 * ## 站点证书（自签，只有 CN、没有 SAN）
 * 服务器证书是自签的 `CN=47.98.45.1`，`subjectAltName` 为空。而 Android 的
 * `OkHostnameVerifier` 对 **IP 字面量**只比对 SAN 里的 `iPAddress`，从不退回 CN；
 * 没有 SAN 就等于「主机名不匹配」，TLS 会话根本建不起来——这一步既不走
 * [X509TrustManager]，也轮不到 [CertificatePinner]。所以这里给这一个 host 配
 * [statsHostnameVerifier]：身份校验转由「证书指纹必须等于 [PIN_CERT_SHA256]」承担
 * （握手阶段已通过固定指纹的信任表），其它 host 一律回落到系统默认校验。
 */
internal object InstallStats {

    /** 总开关：改成 false 就完全不发请求，便于随时下线。刻意不从界面暴露。 */
    const val INSTALL_STATS_ENABLED = true

    private const val TAG = "InstallStats"

    const val HOST = "47.98.45.1"
    const val ENDPOINT = "https://$HOST/ptu/api/stats/install"

    /**
     * 起后台线程后等多久再发。只用来把请求挪出启动期，和「首屏可见」无关：
     * 「本次启动已经试过」的标记在 [report] 里同步落盘，进程随后被杀也不会重复上报。
     */
    internal const val START_DELAY_MS = 1_500L

    private const val TIMEOUT_SECONDS = 5L

    internal const val PREFS = "ptu_install_stats"
    internal const val KEY_IID = "install_id"
    internal const val KEY_DONE = "upload_done"
    private const val KEY_ATTEMPTED = "upload_attempted"

    @Volatile
    private var sentThisProcess = false

    /**
     * 一次启动之后调用一次；内部自己起后台线程，立刻返回，不阻塞调用方。
     *
     * 落盘顺序是刻意的：先写 `upload_attempted`，再起线程。这样即使进程在
     * 「线程刚起、请求还没发出去」时被回收，下次启动也不会对同一批请求重来。
     * `upload_done` 仍只由服务端明确答复置位，网络失败 / 5xx 都不算成功。
     */
    fun report(context: Context) {
        if (!INSTALL_STATS_ENABLED || sentThisProcess) return
        sentThisProcess = true
        val app = context.applicationContext
        val prefs = runCatching { prefs(app) }.getOrNull()
        // 已成功、或本次启动已经试过：不再发。两份标记都在这里读，免得线程起来再说。
        if (prefs != null && (prefs.getBoolean(KEY_DONE, false) || prefs.getBoolean(KEY_ATTEMPTED, false))) return
        runCatching { prefs?.edit()?.putBoolean(KEY_ATTEMPTED, true)?.apply() }
        Thread({
            runCatching {
                Thread.sleep(START_DELAY_MS)
                uploadIfNeeded(app)
            }
        }, "ptu-install-stats").apply { isDaemon = true; start() }
    }

    /**
     * 真正发请求的那一步。返回 true 表示这次调用「有了结论」（成功或永不再试），
     * 返回 false 表示这次没成、下次启动可以再试。任何异常都在内部吞成 false。
     */
    fun uploadIfNeeded(context: Context): Boolean = runCatching {
        if (!INSTALL_STATS_ENABLED) return true
        val prefs = prefs(context)
        if (prefs.getBoolean(KEY_DONE, false)) return true

        val iid = ensureInstallId(prefs)
        when (val outcome = post(iid, buildClient(context))) {
            Outcome.SUCCESS -> {
                prefs.edit().putBoolean(KEY_DONE, true).apply()
                Log.i(TAG, "install counted")
                true
            }
            // ID 不合规：重新生成一个，下次启动用新 ID 再试。
            Outcome.BAD_ID -> {
                InstallStatsId.generate().let { prefs.edit().putString(KEY_IID, it).apply() }
                Log.w(TAG, "server rejected install id (bad_install_id), rotated")
                false
            }
            // 429 与 5xx/404/网络异常都留到下次启动，不在同一会话里循环重试。
            Outcome.NOT_NOW -> {
                Log.w(TAG, "install report not settled: $outcome")
                false
            }
        }
    }.getOrElse { false }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 读取已保存的安装 ID；缺失或格式不合法就重新生成并落盘。 */
    internal fun ensureInstallId(prefs: SharedPreferences): String {
        val saved = prefs.getString(KEY_IID, null)
        if (InstallStatsId.isValid(saved)) return saved!!
        val fresh = InstallStatsId.generate()
        runCatching { prefs.edit().putString(KEY_IID, fresh).apply() }
        return fresh
    }

    internal enum class Outcome { SUCCESS, BAD_ID, NOT_NOW }

    // ------------------------------------------------------------------ 证书

    /**
     * 固定指纹（SHA-256 base64，即叶子证书 DER 的 SHA-256），服务器自签证书 `CN=47.98.45.1`。
     * 与 [com.ptu.campus.data.Activation.PIN_CERT_SHA256] 是同一张证书；换证书时两处一起改。
     */
    internal const val PIN_CERT_SHA256 = "qB8ET0phl9MQLEGTiZKxCwrgMY3/k3IL4RurG5sDu/s="

    /** `CertificatePinner` 口径的固定指纹：`sha256/<base64>`。 */
    internal const val PIN_SHA256_PREFIXED = "sha256/" + PIN_CERT_SHA256

    /**
     * 只信任「指定这一张证书」的 trust manager；**不**包含系统信任链。
     *
     * 与激活码客户端「系统链优先、失败才比指纹」不同：这里是一张固定用途的信任表，
     * 只有本文件这一张证书能过，别的证书照旧被拒。指纹不符抛 [CertificateException]。
     */
    internal fun pinningTrustManager(pinned: X509Certificate): X509TrustManager = object : X509TrustManager {
        // 只用于出站校验：客户端证书一律不验（服务端也从不索取），但不能抛错——
        // 抛错在个别 TLS 实现上会打断握手。
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("server sent no certificate")
            val expected = MessageDigest.getInstance("SHA-256").digest(pinned.encoded)
            val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
            if (!MessageDigest.isEqual(expected, actual)) {
                throw CertificateException(
                    "certificate pin mismatch actual=" + Base64.getEncoder().encodeToString(actual),
                )
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf(pinned)
    }

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /**
     * 只对 [HOST] 固定指纹：别的 host 仍走系统信任链，不存在「全局关校验」。
     *
     * 连接池与调度器沿用 [HttpClients] 的共享底座（和激活码客户端一致）：OkHttp 的连接池
     * 按 socket 地址归属，这里只多传了一套 TLS 配置，不会污染其它域名的会话。
     */
    internal fun buildClient(
        context: Context?,
        pinned: X509Certificate? = context?.let { loadPinnedCert(it) },
    ): OkHttpClient {
        val builder = HttpClients.builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .certificatePinner(
                CertificatePinner.Builder()
                    .add(HOST, PIN_SHA256_PREFIXED)
                    .build(),
            )

        // 打包的证书解析不出来就只留 CertificatePinner（自签站点会因此失败），绝不放宽校验。
        if (pinned != null) {
            val trust = pinningTrustManager(pinned)
            val ssl = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<X509TrustManager>(trust), SecureRandom())
            }
            builder.sslSocketFactory(ssl.socketFactory, trust)
            builder.hostnameVerifier(statsHostnameVerifier(trust))
        }

        return builder.build()
    }

    /**
     * 从 DER 字节解析固定证书；解析不出来返回 null（调用方只留 CertificatePinner，不放宽校验）。
     * 单独拆出来是为了让 JVM 单测能直接喂 `res/raw/stats_server.cer` 的字节。
     */
    internal fun parsePinnedCert(der: ByteArray?): X509Certificate? = runCatching {
        if (der == null) return null
        CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
    }.getOrNull()

    /** 读取 `res/raw/stats_server.cer`；读不出来返回 null。 */
    internal fun loadPinnedCert(context: Context): X509Certificate? = parsePinnedCert(
        runCatching {
            context.resources.openRawResource(R.raw.stats_server).use { it.readBytes() }
        }.getOrNull(),
    )

    /**
     * 为什么需要它：证书只有 `CN=47.98.45.1`、没有 SAN，而 OkHostnameVerifier 对 IP 字面量
     * 只比对 SAN 的 `iPAddress`，无 SAN 即判定不匹配（`SSLPeerUnverifiedException:
     * Hostname 47.98.45.1 not verified`）。这里对**这一个 host** 把「身份校验」交给
     * [pinningTrustManager] 的证书指纹比对（握手阶段证书链已通过与固定指纹一致的校验），
     * 其它 host 一律使用 `HttpsURLConnection.getDefaultHostnameVerifier()`，行为不变。
     */
    internal fun statsHostnameVerifier(trust: X509TrustManager): HostnameVerifier =
        HostnameVerifier { host, session ->
            if (!host.equals(HOST, ignoreCase = true)) {
                HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
            } else {
                runCatching {
                    val chain = session.peerCertificates.filterIsInstance<X509Certificate>().toTypedArray()
                    // 指纹不符会抛 CertificateException → 这里返回 false（连接失败，不落 done）
                    trust.checkServerTrusted(chain, "ECDHE_RSA")
                    true
                }.getOrElse { false }
            }
        }

    // ------------------------------------------------------------------ 请求

    internal fun requestBody(iid: String): String = JSONObject().put("iid", iid).toString()

    private fun post(iid: String, client: OkHttpClient): Outcome {
        val body = runCatching { requestBody(iid) }
            .getOrElse {
                Log.w(TAG, "request body failed", it)
                return Outcome.NOT_NOW
            }
            .toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("Accept", "application/json")
            .post(body)
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                val text = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                when {
                    response.code == 200 -> {
                        val json = runCatching { JSONObject(text) }.getOrNull()
                        if (json?.optBoolean("ok", false) == true) Outcome.SUCCESS else Outcome.NOT_NOW
                    }
                    // 只认 400 + bad_install_id 为「ID 有问题」，其余 400 当作服务端侧问题。
                    response.code == 400 -> {
                        val json = runCatching { JSONObject(text) }.getOrNull()
                        if (json?.optString("reason") == "bad_install_id") Outcome.BAD_ID else Outcome.NOT_NOW
                    }
                    else -> Outcome.NOT_NOW
                }
            }
        }.getOrElse {
            // 网络异常 / 证书异常 / 超时：都不落 done，留到下次启动。
            Log.w(TAG, "install report failed", it)
            Outcome.NOT_NOW
        }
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