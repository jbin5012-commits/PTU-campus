package com.ptu.campus

import com.ptu.campus.util.HttpClients
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 共享底座的回归：所有派生客户端必须落在同一个连接池与调度器上。
 *
 * 这条约束很容易在后续改动里悄悄退回去——有人直接写 `OkHttpClient.Builder()` 就又多一个连接池，
 * 而功能上完全看不出问题，只有同步高峰的线程数与重复握手会增加。
 */
class HttpClientsTest {

    private class RecordingJar : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
        override fun loadForRequest(url: HttpUrl): List<Cookie> = emptyList()
    }

    @Test
    fun derivedClients_shareConnectionPoolAndDispatcher() {
        val a = HttpClients.builder().build()
        val b = HttpClients.builder().build()
        assertSame(HttpClients.sharedPool(), a.connectionPool)
        assertSame(HttpClients.sharedPool(), b.connectionPool)
        assertSame(HttpClients.sharedDispatcher(), a.dispatcher)
        assertSame(HttpClients.sharedDispatcher(), b.dispatcher)
    }

    @Test
    fun perClientTimeoutsDoNotBreakSharing() {
        // 超时、Cookie、重定向都该是各客户端自己的，但它们不能把连接池/调度器也带走。
        val custom = HttpClients.builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(false)
            .cookieJar(RecordingJar())
            .build()
        assertSame(HttpClients.sharedPool(), custom.connectionPool)
        assertSame(HttpClients.sharedDispatcher(), custom.dispatcher)
        assertTrue(custom.followRedirects == false)
        assertEquals(25_000, custom.connectTimeoutMillis)
    }

    @Test
    fun dispatcherCapsTheWholeAppNotEachClient() {
        val dispatcher = HttpClients.sharedDispatcher()
        assertEquals(32, dispatcher.maxRequests)
        assertEquals(8, dispatcher.maxRequestsPerHost)
        // 默认 64/5 是「每个客户端一份」时代的上限，全局共享后必须收紧。
        assertTrue(dispatcher.maxRequests < OkHttpClient().dispatcher.maxRequests)
    }
}
