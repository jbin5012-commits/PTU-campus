package com.ptu.campus

import com.ptu.campus.pangguai.PangguaiClient
import com.ptu.campus.pangguai.PangguaiResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** 胖乖可取消只读接口：协程取消必须真正 cancel 底层 OkHttp Call，并在延迟响应到达前结束。 */
class PangguaiClientAsyncTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun ok(data: String) = MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json; charset=utf-8")
        .setBody("""{"code":0,"msg":"成功","data":$data}""")

    private fun client(listener: EventListener? = null): PangguaiClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
        if (listener != null) builder.eventListener(listener)
        return PangguaiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            token = "tok_async",
            http = builder.build(),
            clock = { 1700000000000L },
        )
    }

    @Test
    fun cancellingTheCoroutine_cancelsTheUnderlyingOkHttpCall_andEndsAsCancellation() = runBlocking {
        server.enqueue(
            ok("""{"goodsId":"g-1","name":"延迟设备"}""")
                .setBodyDelay(5, TimeUnit.SECONDS),
        )
        val startedCall = AtomicReference<Call?>()
        val listener = object : EventListener() {
            override fun callStart(call: Call) {
                startedCall.set(call)
            }
        }
        val pangguai = client(listener)
        val result = CompletableDeferred<Any?>()
        val job = launch(Dispatchers.Default) {
            try {
                result.complete(pangguai.deviceDetails("g-1"))
            } catch (e: CancellationException) {
                result.complete(e)
                throw e
            }
        }

        // 等服务端真正收到请求（此时 OkHttp Call 已经在执行、响应体被延迟 5s）。
        val request = server.takeRequest(3, TimeUnit.SECONDS)
        assertNotNull("MockWebServer 应在 3s 内收到请求", request)
        assertEquals("/goods/normal/details", request!!.path)
        val call = startedCall.get()
        assertNotNull("EventListener.callStart 应已记录到 OkHttp Call", call)
        assertFalse("取消前 Call 不应是已取消状态", call!!.isCanceled())

        val cancelAtNanos = System.nanoTime()
        job.cancel()
        withTimeout(2_000) { job.join() }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - cancelAtNanos)

        assertTrue("job 应在远小于 5s 响应延迟内结束，实际 ${elapsedMs}ms", elapsedMs < 2_000)
        assertTrue("协程应因取消而结束", job.isCancelled)
        assertTrue("协程取消必须真正 cancel OkHttp Call", call.isCanceled())
        val observed = withTimeout(1_000) { result.await() }
        assertTrue(
            "取消应抛 CancellationException，而不是被包装成返回值/普通 ERROR：$observed",
            observed is CancellationException,
        )
    }

    @Test
    fun asyncDeviceDetails_successResponse_isParsed() = runBlocking {
        server.enqueue(
            ok(
                """{"goodsId":"g-1","name":" 东苑饮水机 ","brandName":"美的","payTypes":[2,"32"],"isBluetooth":1,"remainTime":42}""",
            ),
        )
        val result = client().deviceDetails("g-1")
        val goods = (result as? PangguaiResult.Ok)?.value
            ?: error("deviceDetails 应成功，实际 $result")
        assertEquals("g-1", goods.goodsId)
        assertEquals("东苑饮水机", goods.name)
        assertEquals("美的", goods.brandName)
        assertEquals(listOf(2, 32), goods.payTypes)
        assertEquals(1, goods.isBluetooth)
        assertEquals(42, goods.remainTime)

        val request = server.takeRequest(2, TimeUnit.SECONDS)
        assertNotNull(request)
        assertEquals("POST", request!!.method)
        assertEquals("/goods/normal/details", request.path)
        assertEquals("goodsId=g-1&token=tok_async", request.body.readUtf8())
        assertEquals("tok_async", request.getHeader("Authorization"))
    }

    @Test
    fun asyncErrorEnvelope_isReturnedAsUnauthorizedErr() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"code":401,"msg":"token失效","data":null}"""),
        )
        val result = client().deviceDetails("g-1")
        val error = result as? PangguaiResult.Err ?: error("应返回 Err，实际 $result")
        assertTrue(error.unauthorized)
        assertEquals(401, error.code)
        assertEquals("token失效", error.message)
        assertEquals("/goods/normal/details", server.takeRequest(2, TimeUnit.SECONDS)?.path)
    }
}
