package com.ptu.campus.util

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 全应用共享的 OkHttp 底座：一个连接池 + 一个调度器。
 *
 * 各平台客户端（学习通、教务、今日校园、胖乖、快递、天气……）的超时、Cookie、UA 都不同，
 * 必须各自持有 OkHttpClient 才能互不干扰；但**连接池和调度器没有理由分开**。
 *
 * 之前每个客户端各自 `HttpClients.builder().build()`，结果是二十多个互不相干的连接池，
 * 以及二十多个各自 `maxRequests = 64` 的调度器——同步高峰时几乎不设上限，
 * 而同一批域名（例如 `*.campusphere.net`）的 TLS 会话又无法互相复用。
 *
 * 这里用 [base] 作为模板：`newBuilder()` 复制的是**引用**，
 * 因此所有派生客户端共享同一个 [ConnectionPool] 与 [Dispatcher]，
 * 而超时、CookieJar、重定向策略仍然是各客户端自己的。
 */
object HttpClients {

    /** 空闲连接保留 5 分钟：同一批页面/同步任务之间的 TLS 会话可以真正被复用。 */
    private val pool = ConnectionPool(maxIdleConnections = 8, keepAliveDuration = 5, TimeUnit.MINUTES)

    /**
     * 全局并发上限：32 个在途请求、单域名 8 个。
     *
     * 24 个客户端 × OkHttp 默认 64 = 现实中永不触发的假上限；
     * 32 足够同时铺开课表、快递、消息、天气四路的并发，又能挡住同步风暴。
     */
    private val dispatcher = Dispatcher().apply {
        maxRequests = 32
        maxRequestsPerHost = 8
    }

    private val base: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(pool)
        .dispatcher(dispatcher)
        .build()

    /**
     * 新建一个共享底座上的客户端构造器。
     *
     * 调用方只覆盖自己关心的项（超时、CookieJar、重定向、TLS），不要在这里再设
     * `connectionPool` / `dispatcher`，否则又退回各管各的。
     */
    fun builder(): OkHttpClient.Builder = base.newBuilder()

    /** 仅供测试断言共享关系，业务代码不要用它发请求。 */
    internal fun sharedPool(): ConnectionPool = pool

    internal fun sharedDispatcher(): Dispatcher = dispatcher
}
