package com.ptu.campus.util

import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * 只信任「指定这一张自签证书」的 SSL 工厂，用于 [InstallStats] 访问 `47.98.45.1`。
 *
 * 注意这是**限定用途**的信任表，不是全局关校验：
 * - 只包含服务器那一张证书，别的证书依然被拒；
 * - 主机名校验原样交给 OkHttp 的默认实现（证书里带了 IP SAN），
 *   **不提供任何 `HostnameVerifier`**，绝不出现「恒返回 true」的写法。
 */
internal object TrustListFactory {

    /** 返回 (socket 工厂, 与之配套的 trust manager)；OkHttp 要求两者成对传入。 */
    fun create(cert: X509Certificate): Pair<SSLSocketFactory, X509TrustManager> {
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("stats_server", cert)
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        val manager = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
        val context = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(manager), SecureRandom())
        }
        return context.socketFactory to manager
    }
}
