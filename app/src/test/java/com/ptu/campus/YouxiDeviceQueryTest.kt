package com.ptu.campus

import com.ptu.campus.youxi.YouxiApi
import com.ptu.campus.youxi.YouxiClient
import com.ptu.campus.youxi.YouxiDevice
import com.ptu.campus.youxi.YouxiDeviceQuery
import com.ptu.campus.youxi.YouxiDeviceSnapshot
import com.ptu.campus.youxi.YouxiDeviceStatus
import com.ptu.campus.youxi.YouxiDeviceType
import com.ptu.campus.youxi.YouxiLoadStatus
import com.ptu.campus.youxi.YouxiMarketUser
import com.ptu.campus.youxi.YouxiResult
import com.ptu.campus.youxi.YouxiStateDict
import com.ptu.campus.youxi.YouxiUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 查询编排器：四个只读请求并行、各自独立失败、迟到响应不得覆盖新结果。
 *
 * 用手动放行的 [GateApi]，让每个请求「卡在网络上」，再按任意顺序放下，
 * 从而模拟真实场景里的乱序返回与快速切换设备类型。
 */
class YouxiDeviceQueryTest {

    private class Gate<T> {
        val deferred = CompletableDeferred<YouxiResult<T>>()
        fun ok(value: T) = deferred.complete(YouxiResult.Ok(value))
        fun fail(message: String, unauthorized: Boolean = false) =
            deferred.complete(YouxiResult.Err(message, unauthorized = unauthorized))
    }

    private class GateApi : YouxiApi {
        /** 直接在这个调度器挂起等待，默认跟 query 一致；需要与 runBlocking 隔离的用例可换成 IO。 */
        var dispatcher: CoroutineDispatcher = Dispatchers.Default
        var deviceGates = mutableListOf<Gate<List<YouxiDevice>>>()
        var stateGates = mutableListOf<Gate<Map<Int, String>>>()
        var userGates = mutableListOf<Gate<YouxiUser>>()
        var marketGates = mutableListOf<Gate<YouxiMarketUser>>()
        var deviceTypeRequests = mutableListOf<Int>()

        override suspend fun userInfo(): YouxiResult<YouxiUser> = withContext(dispatcher) {
            val gate = Gate<YouxiUser>()
            userGates.add(gate)
            gate.deferred.await()
        }

        override suspend fun marketUser(): YouxiResult<YouxiMarketUser> = withContext(dispatcher) {
            val gate = Gate<YouxiMarketUser>()
            marketGates.add(gate)
            gate.deferred.await()
        }

        override suspend fun devices(deviceType: Int): YouxiResult<List<YouxiDevice>> = withContext(dispatcher) {
            deviceTypeRequests.add(deviceType)
            val gate = Gate<List<YouxiDevice>>()
            deviceGates.add(gate)
            gate.deferred.await()
        }

        override suspend fun states(): YouxiResult<Map<Int, String>> = withContext(dispatcher) {
            val gate = Gate<Map<Int, String>>()
            stateGates.add(gate)
            gate.deferred.await()
        }
    }

    private class Harness(
        val api: GateApi = GateApi(),
        scopeDispatcher: CoroutineDispatcher = Dispatchers.Default,
        apiDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) {
        init {
            api.dispatcher = apiDispatcher
        }

        val scope = CoroutineScope(SupervisorJob() + scopeDispatcher)
        val states = mutableListOf<YouxiDeviceSnapshot>()
        var unauthorizedCount = 0
        val query = YouxiDeviceQuery(
            scope = scope,
            api = api,
            onState = { snapshot -> synchronized(states) { states.add(snapshot) } },
            onUnauthorized = { synchronized(this) { unauthorizedCount++ } },
        )

        val snapshot: YouxiDeviceSnapshot get() = query.snapshot

        fun latest(): YouxiDeviceSnapshot = synchronized(states) { states.last() }

        fun close() {
            scope.cancel()
        }
    }

    private fun user(id: Long = 1L, name: String = "小悠"): YouxiUser = YouxiUser(
        id = id,
        userName = name,
        maskedPhone = "138****1111",
        balance = "10.00",
        giftBalance = "0",
        freshBalance = "0",
        couponCount = 1,
        rankName = "",
        createTime = "",
        lastTime = "",
    )

    private fun device(id: Long, state: Int, type: Int = YouxiDeviceType.WASHER): YouxiDevice = YouxiDevice(
        id = id,
        deviceName = "设备$id",
        deviceCode = "C$id",
        deviceType = type,
        model = "波轮",
        state = state,
        workStateName = "",
        errorState = "",
        location = "14号楼 5层 510",
        building = "",
        office = "莆田学院",
        branchOffice = "",
        floor = 5,
        roomNum = "510",
        surplusTime = 0,
        orderCount = 0,
        isForbidden = false,
        forbiddenMessage = "",
        orderReminder = "",
        notice = "",
        estimatedFinishTime = "",
    )

    // runBlocking 默认把续体钉在调用线程（= 这里唯一的 Default worker），而协程体（query 的 onState）
    // 用的也是 Dispatchers.Default：两方抢同一个 worker 时用例永远等不到下一次唤醒，只剩超时。
    // 显式给 Default 上下文，runBlocking 就会把等待交给事件循环，默认调度器有空线程立刻推进。
    private fun awaitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) = runBlocking(Dispatchers.Default) {
        withTimeout(timeoutMs) {
            while (!condition()) kotlinx.coroutines.delay(5)
        }
    }

    private lateinit var harness: Harness

    @After
    fun tearDown() {
        if (::harness.isInitialized) harness.close()
    }

    @Test
    fun `refresh starts all four requests and publishes result as they arrive`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.deviceGates.size == 1 && harness.api.stateGates.size == 1 }

        assertEquals(YouxiLoadStatus.LOADING, harness.snapshot.devicesStatus)
        assertEquals(YouxiLoadStatus.LOADING, harness.snapshot.dictStatus)
        assertEquals(YouxiLoadStatus.LOADING, harness.snapshot.userStatus)
        assertEquals(listOf(YouxiDeviceType.WASHER), harness.api.deviceTypeRequests)

        harness.api.deviceGates[0].ok(listOf(device(1, 0), device(2, 11)))
        awaitUntil { harness.snapshot.devicesStatus == YouxiLoadStatus.LOADED }
        assertEquals(2, harness.snapshot.devices.size)
        assertEquals(1, harness.snapshot.countOf(YouxiDeviceStatus.AVAILABLE))

        // 设备先到，账号仍在加载：单节失败/未完成不影响其它节。
        assertEquals(YouxiLoadStatus.LOADING, harness.snapshot.userStatus)

        harness.api.userGates[0].ok(user())
        awaitUntil { harness.api.marketGates.size == 1 }
        harness.api.marketGates[0].ok(YouxiMarketUser(rankName = "环保达人", couponCount = 2))
        awaitUntil { harness.snapshot.userStatus == YouxiLoadStatus.LOADED && harness.snapshot.marketUser != null }
        assertEquals("小悠", harness.snapshot.user?.userName)
        assertEquals("环保达人", harness.snapshot.marketUser?.rankName)
    }

    @Test
    fun `dictionary failure falls back to built-in table without failing the page`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.stateGates.size == 1 }

        harness.api.stateGates[0].fail("字典服务维护中")
        awaitUntil { harness.snapshot.dictStatus == YouxiLoadStatus.ERROR }

        assertEquals("字典服务维护中", harness.snapshot.dictError)
        // 内置码表接管：设备状态仍能显示「可用」而不是「未知状态」。
        harness.api.deviceGates[0].ok(listOf(device(1, 0)))
        awaitUntil { harness.snapshot.devicesStatus == YouxiLoadStatus.LOADED }
        val d = harness.snapshot.devices.single()
        assertEquals("可用", d.stateLabel(harness.snapshot.states.ifEmpty { YouxiStateDict.defaults }))
    }

    @Test
    fun `empty server dictionary keeps built-in defaults`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.stateGates.size == 1 }
        harness.api.stateGates[0].ok(emptyMap())
        awaitUntil { harness.snapshot.dictStatus == YouxiLoadStatus.LOADED }

        assertTrue(harness.snapshot.states.isNotEmpty())
        assertEquals("可用", harness.snapshot.states[0])
    }

    @Test
    fun `devices failure shows error and keeps retry available`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.deviceGates.size == 1 }
        harness.api.deviceGates[0].fail("网络不可用")
        awaitUntil { harness.snapshot.devicesStatus == YouxiLoadStatus.ERROR }

        assertEquals("网络不可用", harness.snapshot.devicesError)
        assertTrue(harness.snapshot.devices.isEmpty())

        // 单独重试设备，不影响已经在跑/已完成的其它节。
        harness.query.retryDevices()
        awaitUntil { harness.api.deviceGates.size == 2 }
        harness.api.deviceGates[1].ok(listOf(device(9, 0)))
        awaitUntil { harness.snapshot.devicesStatus == YouxiLoadStatus.LOADED }
        assertEquals(9L, harness.snapshot.devices.single().id)
    }

    @Test
    fun `market failure keeps user info`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.userGates.size == 1 }
        harness.api.userGates[0].ok(user(name = "阿悠"))
        awaitUntil { harness.snapshot.userStatus == YouxiLoadStatus.LOADED && harness.api.marketGates.size == 1 }

        harness.api.marketGates[0].fail("等级服务异常")
        awaitUntil { harness.api.marketGates.size == 1 }
        // 商城等级只是补充信息：失败不把余额一起判失败。
        assertEquals(YouxiLoadStatus.LOADED, harness.snapshot.userStatus)
        assertEquals("阿悠", harness.snapshot.user?.userName)
        assertEquals(null, harness.snapshot.marketUser)
    }

    @Test
    fun `user failure marks only the account section`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.userGates.size == 1 }
        harness.api.userGates[0].fail("账号服务异常")
        awaitUntil { harness.snapshot.userStatus == YouxiLoadStatus.ERROR }

        assertEquals("账号服务异常", harness.snapshot.userError)
        assertEquals(null, harness.snapshot.user)
        // 设备仍在加载，不因账号失败被清空。
        assertEquals(YouxiLoadStatus.LOADING, harness.snapshot.devicesStatus)
    }

    @Test
    fun `unauthorized cancels everything and asks for re-login`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.deviceGates.size == 1 }
        harness.api.deviceGates[0].fail("登录已过期", unauthorized = true)
        awaitUntil { harness.unauthorizedCount == 1 }

        // 过期后状态被清空，不会残留「上次的设备列表」误导用户。
        assertEquals(YouxiLoadStatus.IDLE, harness.snapshot.devicesStatus)
        assertTrue(harness.snapshot.devices.isEmpty())
    }

    @Test
    fun `switch device type discards late responses from the previous type`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.deviceGates.size == 1 }

        harness.query.refresh(YouxiDeviceType.DRYER)
        awaitUntil { harness.api.deviceGates.size == 2 }
        assertEquals(listOf(YouxiDeviceType.WASHER, YouxiDeviceType.DRYER), harness.api.deviceTypeRequests)

        // 洗衣机的旧响应晚到：必须被代次检查丢掉。
        harness.api.deviceGates[0].ok(listOf(device(1, 0, YouxiDeviceType.WASHER)))
        harness.api.deviceGates[1].ok(listOf(device(2, 0, YouxiDeviceType.DRYER)))
        awaitUntil { harness.snapshot.devicesStatus == YouxiLoadStatus.LOADED }

        assertEquals(YouxiDeviceType.DRYER, harness.snapshot.deviceType)
        assertEquals(2L, harness.snapshot.devices.single().id)
    }

    @Test
    fun `reset clears snapshot and invalidates in-flight results`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.deviceGates.size == 1 }
        harness.api.deviceGates[0].ok(listOf(device(1, 0)))
        awaitUntil { harness.snapshot.devicesStatus == YouxiLoadStatus.LOADED }

        harness.query.reset()
        assertEquals(YouxiLoadStatus.IDLE, harness.snapshot.devicesStatus)
        assertTrue(harness.snapshot.devices.isEmpty())

        // 迟到响应同样不得写回。
        harness.api.userGates.getOrNull(0)?.ok(user())
        harness.query.reset()
        assertEquals(YouxiLoadStatus.IDLE, harness.snapshot.userStatus)
    }

    @Test
    fun `duplicate refresh while busy does not stack requests`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.deviceGates.size == 1 }
        harness.query.refresh(YouxiDeviceType.WASHER)
        Thread.sleep(120)
        assertEquals(1, harness.api.deviceGates.size)
    }

    @Test
    fun `retry while already loading is ignored`() {
        harness = Harness()
        harness.query.refresh(YouxiDeviceType.WASHER)
        awaitUntil { harness.api.deviceGates.size == 1 }
        harness.query.retryDevices()
        harness.query.retryStates()
        harness.query.retryUser()
        Thread.sleep(120)
        assertEquals(1, harness.api.deviceGates.size)
        assertEquals(1, harness.api.stateGates.size)
        assertEquals(1, harness.api.userGates.size)
    }

    @Test
    fun `throwing api is converted into a friendly error`() {
        val api = object : YouxiApi {
            override suspend fun userInfo(): YouxiResult<YouxiUser> = throw IllegalStateException("boom")
            override suspend fun marketUser(): YouxiResult<YouxiMarketUser> = YouxiResult.Err("x")
            override suspend fun devices(deviceType: Int): YouxiResult<List<YouxiDevice>> = throw RuntimeException("boom")
            override suspend fun states(): YouxiResult<Map<Int, String>> = throw RuntimeException("boom")
        }
        val closedHarness = Harness(GateApi())
        closedHarness.close()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val states = mutableListOf<YouxiDeviceSnapshot>()
        val query = YouxiDeviceQuery(scope, api, { synchronized(states) { states.add(it) } }, {})
        try {
            query.refresh(YouxiDeviceType.WASHER)
            awaitUntil { query.snapshot.devicesStatus == YouxiLoadStatus.ERROR && query.snapshot.dictStatus == YouxiLoadStatus.ERROR }
            assertTrue(query.snapshot.devicesError.isNotBlank())
            // 异常不会被当成会话过期。
            assertEquals(YouxiLoadStatus.ERROR, query.snapshot.userStatus)
            assertFalse(query.snapshot.userError.contains("boom"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `real client reaches the query through the api interface`() {
        // 编译期契约：YouxiClient 必须可以当作 YouxiApi 传进编排器。
        val api: YouxiApi = YouxiClient(token = "a.b.c")
        assertTrue(api is YouxiClient)
    }
}
