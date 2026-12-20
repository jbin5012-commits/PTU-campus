package com.ptu.campus.net

import com.ptu.campus.data.Activation
import com.ptu.campus.util.HttpClients
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import javax.net.ssl.HostnameVerifier

/**
 * 激活码校验客户端（v1.7.0）。
 *
 * 站点 `47.98.45.1` 目前是自签证书，这里**只对这一张证书做例外**：
 * 先走系统默认信任链（换成正式 CA 证书后自动通过），失败时才比对固定指纹
 * （SHA-256 of DER）。不做全局限 SSL、不信任任意证书，也不影响其它域名的客户端。
 *
 * 只在 IO 线程调用：[verify] 是阻塞的，超时 8 秒，超时/连接失败重试 1 次，429 与 4xx/5xx 不重试。
 */
object ActivationClient {

    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        val trust = pinningTrustManager()
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<X509TrustManager>(trust), SecureRandom()) }
        HttpClients.builder()
            .connectTimeout(Activation.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(Activation.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(Activation.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(Activation.TIMEOUT_MS * 2, TimeUnit.MILLISECONDS)
            .sslSocketFactory(ssl.socketFactory, trust)
            .hostnameVerifier(pinnedHostnameVerifier)
            .build()
    }

    /**
     * 服务器的自签证书只有 `CN=47.98.45.1`、没有 SAN，而标准校验对 IP 只认 SAN，
     * 所以这里对**这一个域名**把「证书身份」改成比对固定指纹；其它域名仍走系统默认校验。
     */
    private val pinnedHostnameVerifier = HostnameVerifier { host, session ->
        if (host.equals(Activation.HOST, ignoreCase = true)) {
            pinMatches(session)
        } else {
            HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
        }
    }

    /** 会话里出示的叶子证书指纹是否等于固定值。 */
    private fun pinMatches(session: SSLSession?): Boolean = try {
        val leaf = session?.peerCertificates?.firstOrNull() as? X509Certificate
        if (leaf == null) {
            false
        } else {
            // PIN 本身就是叶子证书 DER 的 SHA-256（base64），直接比字节，不要再哈希一次。
            val pin = java.util.Base64.getDecoder().decode(Activation.PIN_CERT_SHA256)
            MessageDigest.isEqual(
                MessageDigest.getInstance("SHA-256").digest(leaf.encoded),
                pin,
            )
        }
    } catch (_: Exception) {
        false
    }

    /**
     * 校验一个激活码。[rawInput] 原样发送（服务端归一化），返回结果不做任何本地有效性判断。
     */
    fun verify(rawInput: String): Activation.Result {
        var attempt = 0
        while (true) {
            val result = attemptOnce(rawInput)
            attempt++
            if (result is Activation.Result.NetworkError && attempt < 2) {
                // 只在超时/连接失败时补一次，间隔 1 秒；429 与 4xx 绝不重试。
                runCatching { Thread.sleep(Activation.RETRY_DELAY_MS) }
                continue
            }
            return result
        }
    }

    private fun attemptOnce(rawInput: String): Activation.Result {
        val body = runCatching { JSONObject().put("code", rawInput).toString() }.getOrNull()
            ?: return Activation.Result.NetworkError("请求构造失败")
        val request = Request.Builder()
            .url(Activation.VERIFY_URL)
            .post(body.toRequestBody(JSON))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(request).execute().use { resp ->
                when {
                    resp.code == 429 -> Activation.Result.RateLimited
                    !resp.isSuccessful -> Activation.Result.HttpError(resp.code)
                    else -> {
                        val text = resp.body?.string().orEmpty()
                        val parsed = Activation.parse(text)
                        if (parsed == null) Activation.Result.BadResponse else Activation.Result.Ok(parsed)
                    }
                }
            }
        } catch (e: SocketTimeoutException) {
            android.util.Log.w("Activation", "校验超时", e)
            Activation.Result.NetworkError(e.message ?: "请求超时")
        } catch (e: IOException) {
            android.util.Log.w("Activation", "校验网络失败", e)
            Activation.Result.NetworkError(e.message ?: "网络不可用")
        } catch (e: Exception) {
            // 证书校验失败也归到网络错误：不重试到死，也不把异常抛到界面线程。
            android.util.Log.w("Activation", "校验失败", e)
            Activation.Result.NetworkError(e.message ?: "校验失败")
        }
    }

    /**
     * 默认信任链优先；只有默认链失败时，才接受与 [Activation.PIN_CERT_SHA256] 完全一致的自签证书。
     * 指纹不匹配仍然抛 [CertificateException]。
     */
    private fun pinningTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val system = factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        // PIN 是叶子证书 DER 的 SHA-256（base64）本身；这里只解码，不要再套一层哈希。
        val pin = java.util.Base64.getDecoder().decode(Activation.PIN_CERT_SHA256)
        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                system.checkClientTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                try {
                    system.checkServerTrusted(chain, authType)
                    return
                } catch (_: CertificateException) {
                    // 继续走固定指纹
                }
                val leaf = chain?.firstOrNull() ?: throw CertificateException("服务器未提供证书")
                val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
                if (!MessageDigest.isEqual(actual, pin)) {
                    android.util.Log.w(
                        "Activation",
                        "证书指纹不符 subject=${leaf.subjectDN} " +
                            "actual=${java.util.Base64.getEncoder().encodeToString(actual)}",
                    )
                    throw CertificateException("服务器证书与固定指纹不符")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
        }
    }
}
