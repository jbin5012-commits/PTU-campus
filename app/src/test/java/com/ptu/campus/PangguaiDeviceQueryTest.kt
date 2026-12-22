package com.ptu.campus

import com.ptu.campus.pangguai.PangguaiApi
import com.ptu.campus.pangguai.PangguaiAttachItem
import com.ptu.campus.pangguai.PangguaiDeviceQuery
import com.ptu.campus.pangguai.PangguaiDeviceSnapshot
import com.ptu.campus.pangguai.PangguaiGoods
import com.ptu.campus.pangguai.PangguaiHealth
import com.ptu.campus.pangguai.PangguaiLastOrder
import com.ptu.campus.pangguai.PangguaiLoadStatus
import com.ptu.campus.pangguai.PangguaiReserve
import com.ptu.campus.pangguai.PangguaiResult
import com.ptu.campus.pangguai.PangguaiScan
import com.ptu.campus.pangguai.PangguaiTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

/**
 * 胖乖设备只读查询编排器的 JVM 回归：用可手动完成的 gate 控制接口返回顺序，
 * 真实协程（runBlocking 事件循环）驱动，不依赖 Android、不 sleep、不访问网络。
 */
class PangguaiDeviceQueryTest {
    /** 每个接口一个 CompletableDeferred gate；测试通过完成 gate 的先后顺序决定返回顺序。 */
    private class FakePangguaiApi : PangguaiApi {
        val scanCalls = mutableListOf<Pair<String, String>>()
        val detailsCalls = mutableListOf<String>()
        val attachmentsCalls = mutableListOf<String>()
        val reservesCalls = mutableListOf<String>()

        val scanGate = CompletableDeferred<PangguaiResult<PangguaiScan>>()
        val detailsGate = CompletableDeferred<PangguaiResult<PangguaiGoods>>()
        val attachmentsGate = CompletableDeferred<PangguaiResult<List<PangguaiAttachItem>>>()
        val reservesGate = CompletableDeferred<PangguaiResult<List<PangguaiReserve>>>()

        // 非 null 时优先于 gate，用于重试成功/失败序列或立即返回。
        var scanHandler: (suspend (String, String) -> PangguaiResult<PangguaiScan>)? = null
        var detailsHandler: (suspend (String) -> PangguaiResult<PangguaiGoods>)? = null
        var attachmentsHandler: (suspend (String) -> PangguaiResult<List<PangguaiAttachItem>>)? = null
        var reservesHandler: (suspend (String) -> PangguaiResult<List<PangguaiReserve>>)? = null

        // 记录调用所在的协程 Job，用来断言取消确实作用到查询任务上。
        var scanJob: Job? = null
        var detailsJob: Job? = null
        var attachmentsJob: Job? = null
        var reservesJob: Job? = null

        override suspend fun scanDevice(key: String, value: String): PangguaiResult<PangguaiScan> {
            scanCalls += key to value
            scanJob = currentCoroutineContext()[Job]
            return scanHandler?.invoke(key, value) ?: scanGate.await()
        }

        override suspend fun deviceDetails(goodsId: String): PangguaiResult<PangguaiGoods> {
            detailsCalls += goodsId
            detailsJob = currentCoroutineContext()[Job]
            return detailsHandler?.invoke(goodsId) ?: detailsGate.await()
        }

        override suspend fun deviceAttachments(goodsId: String): PangguaiResult<List<PangguaiAttachItem>> {
            attachmentsCalls += goodsId
            attachmentsJob = currentCoroutineContext()[Job]
            return attachmentsHandler?.invoke(goodsId) ?: attachmentsGate.await()
        }

        override suspend fun deviceReserves(goodsId: String): PangguaiResult<List<PangguaiReserve>> {
            reservesCalls += goodsId
            reservesJob = currentCoroutineContext()[Job]
            return reservesHandler?.invoke(goodsId) ?: reservesGate.await()
        }

        // 设备状态默认立即成功：它不参与本组测试要断言的时序，留 gate 会把已有用例全部拖住。
        val healthCalls = mutableListOf<String>()
        val lastOrderCalls = mutableListOf<String>()
        var healthHandler: (suspend (String) -> PangguaiResult<PangguaiHealth>)? = null
        var lastOrderHandler: (suspend (String) -> PangguaiResult<PangguaiLastOrder>)? = null

        override suspend fun deviceHealth(goodsId: String): PangguaiResult<PangguaiHealth> {
            healthCalls += goodsId
            return healthHandler?.invoke(goodsId)
                ?: PangguaiResult.Ok(PangguaiHealth(healthy = true, faultDesc = "", msgId = ""))
        }

        override suspend fun deviceLastOrder(goodsId: String): PangguaiResult<PangguaiLastOrder> {
            lastOrderCalls += goodsId
            return lastOrderHandler?.invoke(goodsId)
                ?: PangguaiResult.Ok(PangguaiLastOrder(orderNo = "", goodsId = "", goodsName = ""))
        }
    }

    /**
     * 给查询器一个独立的 SupervisorJob 作用域（共享 runBlocking 的事件循环），
     * 测试结束统一 cancel，避免仍有挂起 gate 的任务拖住 runBlocking。
     */
    private class Harness(coroutineContext: CoroutineContext) : AutoCloseable {
        private val scopeJob = SupervisorJob()
        private val scope = CoroutineScope(coroutineContext + scopeJob)
        val api = FakePangguaiApi()
        val states = mutableListOf<PangguaiDeviceSnapshot>()
        var unauthorized = 0
            private set

        val query = PangguaiDeviceQuery(
            scope = scope,
            api = api,
            onState = { states += it },
            onUnauthorized = { unauthorized++ },
        )

        suspend fun awaitUntil(what: String, condition: () -> Boolean) {
            val done = withTimeoutOrNull(TIMEOUT_MS) {
                while (!condition()) yield()
                true
            }
            if (done != true) throw AssertionError("等待超时（${TIMEOUT_MS}ms）：$what")
        }

        suspend fun awaitSnapshot(
            what: String,
            predicate: (PangguaiDeviceSnapshot) -> Boolean,
        ): PangguaiDeviceSnapshot {
            val matched = withTimeoutOrNull(TIMEOUT_MS) {
                while (!predicate(query.snapshot)) yield()
                query.snapshot
            }
            return matched ?: throw AssertionError(
                "等待超时（${TIMEOUT_MS}ms）：$what；当前 snapshot=${query.snapshot}",
            )
        }

        override fun close() {
            scopeJob.cancel()
        }

        private companion object {
            const val TIMEOUT_MS = 2_000L
        }
    }

    private fun queryTest(block: suspend Harness.() -> Unit) = runBlocking {
        val harness = Harness(coroutineContext)
        try {
            harness.block()
        } finally {
            harness.close()
        }
    }

    private val scanA = PangguaiScan(
        id = "goods-A", categoryCode = "water", categoryName = "饮水机",
        type = "1", shopId = "shop-1", shopCanReserve = true,
    )
    private val scanB = PangguaiScan(
        id = "goods-B", categoryCode = "wash", categoryName = "洗衣机",
        type = "2", shopId = "shop-2", shopCanReserve = false,
    )
    private val attachments = listOf(
        PangguaiAttachItem("滤芯", "5.00", "可选耗材", "滤芯类", "推荐"),
        PangguaiAttachItem("杯盖", "2.00", "", "耗材", ""),
    )
    private val reserves = listOf(
        PangguaiReserve("桶自洁", "高温清洗", "东苑洗衣房", "3号机", "0", "10"),
    )

    private fun goods(id: String) = PangguaiGoods(
        goodsId = id, name = "设备 $id", categoryCode = "water", brandName = "美的",
        orgName = "校园运营", shopId = "shop-1", machineId = "M-1", goodsType = "1",
        payTypes = listOf(2), isBluetooth = 0, isReserve = 1, remainTime = 30,
        deviceErrorCode = "0", deviceErrorMsg = "", announcementContent = "",
        serviceTelephone = "400-000-0000",
    )

    // ------------------------------------------------------------------ 并行与先到先展示

    @Test
    fun scanSuccess_startsThreeRequestsInParallel_andShowsDetailsAsSoonAsItArrives() = queryTest {
        val target = PangguaiTarget("NQT", "nqt-1")
        query.lookup(target)
        assertTrue(query.snapshot.lookupBusy)
        assertEquals("NQT", query.snapshot.lookupKey)
        assertEquals("nqt-1", query.snapshot.lookupValue)
        awaitUntil("scan 请求已发起") { api.scanCalls.size == 1 }
        assertEquals("NQT" to "nqt-1", api.scanCalls.single())

        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("详情、附加项、预约三个请求都已被调用") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }
        // 三个 gate 都未完成：请求必须已全部发起并各自处于 LOADING，而不是串行等待。
        val loading = query.snapshot
        assertEquals("goods-A", loading.scan?.id)
        assertFalse(loading.lookupBusy)
        assertEquals(PangguaiLoadStatus.LOADING, loading.detailsStatus)
        assertEquals(PangguaiLoadStatus.LOADING, loading.attachmentsStatus)
        assertEquals(PangguaiLoadStatus.LOADING, loading.reservesStatus)
        assertNull(loading.goods)
        assertTrue(loading.attachments.isEmpty())
        assertTrue(loading.reserves.isEmpty())
        assertEquals(listOf("goods-A"), api.detailsCalls)
        assertEquals(listOf("goods-A"), api.attachmentsCalls)
        assertEquals(listOf("goods-A"), api.reservesCalls)
        assertEquals(1, api.scanCalls.size)

        // 只让详情先返回：UI 快照立刻有 goods，两个较慢的辅助模块仍保持 LOADING。
        api.detailsGate.complete(PangguaiResult.Ok(goods("goods-A")))
        val detailsFirst = awaitSnapshot("详情先返回先展示") { it.detailsStatus == PangguaiLoadStatus.LOADED }
        assertEquals("goods-A", detailsFirst.goods?.goodsId)
        assertEquals("设备 goods-A", detailsFirst.goods?.name)
        assertEquals("", detailsFirst.detailsError)
        assertEquals(PangguaiLoadStatus.LOADED, detailsFirst.detailsStatus)
        assertEquals(PangguaiLoadStatus.LOADING, detailsFirst.attachmentsStatus)
        assertEquals(PangguaiLoadStatus.LOADING, detailsFirst.reservesStatus)
        assertTrue(detailsFirst.attachments.isEmpty())
        assertTrue(detailsFirst.reserves.isEmpty())
        assertTrue(
            states.any {
                it.detailsStatus == PangguaiLoadStatus.LOADED &&
                    it.attachmentsStatus == PangguaiLoadStatus.LOADING &&
                    it.reservesStatus == PangguaiLoadStatus.LOADING
            },
        )

        api.attachmentsGate.complete(PangguaiResult.Ok(attachments))
        api.reservesGate.complete(PangguaiResult.Ok(reserves))
        val done = awaitSnapshot("三个模块全部完成") {
            it.attachmentsStatus == PangguaiLoadStatus.LOADED &&
                it.reservesStatus == PangguaiLoadStatus.LOADED
        }
        assertEquals(PangguaiLoadStatus.LOADED, done.detailsStatus)
        assertEquals(attachments, done.attachments)
        assertEquals(reserves, done.reserves)
        assertEquals("", done.attachmentsError)
        assertEquals("", done.reservesError)
        assertFalse(done.isBusy)
        assertEquals(1, api.scanCalls.size)
        assertEquals(1, api.detailsCalls.size)
    }

    // ------------------------------------------------------------------ 失败隔离与单模块重试

    @Test
    fun auxiliaryFailure_isIsolated_andRetryAttachmentsOnlyRefetchesAttachments() = queryTest {
        var attachmentAttempts = 0
        api.attachmentsHandler = { _ ->
            attachmentAttempts++
            if (attachmentAttempts == 1) PangguaiResult.Err("附加项暂不可用")
            else PangguaiResult.Ok(emptyList<PangguaiAttachItem>())
        }
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("三个请求均已发起") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }
        api.detailsGate.complete(PangguaiResult.Ok(goods("goods-A")))
        api.reservesGate.complete(PangguaiResult.Ok(reserves))

        val failed = awaitSnapshot("只有 attachments 失败") {
            it.detailsStatus == PangguaiLoadStatus.LOADED &&
                it.reservesStatus == PangguaiLoadStatus.LOADED &&
                it.attachmentsStatus == PangguaiLoadStatus.ERROR
        }
        assertEquals("附加项暂不可用", failed.attachmentsError)
        assertTrue(failed.attachments.isEmpty())
        // 详情与预约不受影响，仍然展示。
        assertEquals("goods-A", failed.goods?.goodsId)
        assertEquals(PangguaiLoadStatus.LOADED, failed.detailsStatus)
        assertEquals("", failed.detailsError)
        assertEquals(reserves, failed.reserves)
        assertEquals(PangguaiLoadStatus.LOADED, failed.reservesStatus)
        assertEquals("", failed.reservesError)
        assertEquals(1, attachmentAttempts)
        assertEquals(1, api.detailsCalls.size)
        assertEquals(1, api.reservesCalls.size)

        query.retryAttachments()
        val recovered = awaitSnapshot("attachments 重试成功") {
            it.attachmentsStatus == PangguaiLoadStatus.LOADED
        }
        // Ok(emptyList()) 是明确的 LOADED 成功结果，不是 ERROR。
        assertEquals(PangguaiLoadStatus.LOADED, recovered.attachmentsStatus)
        assertTrue(recovered.attachments.isEmpty())
        assertEquals("", recovered.attachmentsError)
        assertEquals(2, attachmentAttempts)
        assertEquals(2, api.attachmentsCalls.size)
        // 重试只重发 attachments：详情、预约、扫码都没有被重复调用，且仍保留原结果。
        assertEquals(1, api.scanCalls.size)
        assertEquals(1, api.detailsCalls.size)
        assertEquals(1, api.reservesCalls.size)
        assertEquals(PangguaiLoadStatus.LOADED, recovered.detailsStatus)
        assertEquals("goods-A", recovered.goods?.goodsId)
        assertEquals(reserves, recovered.reserves)
        assertEquals("", recovered.reservesError)
        assertFalse(recovered.isBusy)
    }

    @Test
    fun retryWhileLoading_isIgnored_andDetailsOrReservesRetryOnlyRefetchesItsOwnModule() = queryTest {
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("三个请求均已发起") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }

        // 仍在 LOADING 时 retry 是 no-op，不会启动重复请求。
        query.retryDetails()
        query.retryAttachments()
        query.retryReserves()
        repeat(5) { yield() }
        assertEquals(1, api.detailsCalls.size)
        assertEquals(1, api.attachmentsCalls.size)
        assertEquals(1, api.reservesCalls.size)
        assertEquals(PangguaiLoadStatus.LOADING, query.snapshot.detailsStatus)
        assertEquals(PangguaiLoadStatus.LOADING, query.snapshot.attachmentsStatus)
        assertEquals(PangguaiLoadStatus.LOADING, query.snapshot.reservesStatus)

        // 详情 / 预约分别失败，attachments 返回空列表成功。
        api.detailsGate.complete(PangguaiResult.Err("详情暂不可用"))
        api.attachmentsGate.complete(PangguaiResult.Ok(emptyList()))
        api.reservesGate.complete(PangguaiResult.Err("预约暂不可用"))
        val failed = awaitSnapshot("各模块分别落入成功/失败状态") {
            it.detailsStatus == PangguaiLoadStatus.ERROR &&
                it.attachmentsStatus == PangguaiLoadStatus.LOADED &&
                it.reservesStatus == PangguaiLoadStatus.ERROR
        }
        assertEquals("详情暂不可用", failed.detailsError)
        assertNull(failed.goods)
        assertEquals(PangguaiLoadStatus.LOADED, failed.attachmentsStatus)
        assertTrue(failed.attachments.isEmpty())
        assertEquals("", failed.attachmentsError)
        assertEquals("预约暂不可用", failed.reservesError)
        assertTrue(failed.reserves.isEmpty())

        // 只重试详情。
        api.detailsHandler = { _ -> PangguaiResult.Ok(goods("goods-A")) }
        query.retryDetails()
        val detailsRecovered = awaitSnapshot("详情单独重试成功") {
            it.detailsStatus == PangguaiLoadStatus.LOADED
        }
        assertEquals("goods-A", detailsRecovered.goods?.goodsId)
        assertEquals("", detailsRecovered.detailsError)
        assertEquals(2, api.detailsCalls.size)
        assertEquals(1, api.reservesCalls.size)
        assertEquals(1, api.attachmentsCalls.size)
        // 预约仍保持自己的错误，没有被连带清掉。
        assertEquals(PangguaiLoadStatus.ERROR, detailsRecovered.reservesStatus)
        assertEquals("预约暂不可用", detailsRecovered.reservesError)

        // 只重试预约。
        api.reservesHandler = { _ -> PangguaiResult.Ok(reserves) }
        query.retryReserves()
        val allRecovered = awaitSnapshot("预约单独重试成功") {
            it.reservesStatus == PangguaiLoadStatus.LOADED
        }
        assertEquals(reserves, allRecovered.reserves)
        assertEquals("", allRecovered.reservesError)
        assertEquals(2, api.reservesCalls.size)
        assertEquals(2, api.detailsCalls.size)
        assertEquals(1, api.attachmentsCalls.size)
        assertEquals(1, api.scanCalls.size)
        assertEquals(PangguaiLoadStatus.LOADED, allRecovered.detailsStatus)
        assertEquals("goods-A", allRecovered.goods?.goodsId)
        assertEquals(PangguaiLoadStatus.LOADED, allRecovered.attachmentsStatus)
        assertTrue(allRecovered.attachments.isEmpty())
        assertFalse(allRecovered.isBusy)
    }

    // ------------------------------------------------------------------ 快速切换与去重

    @Test
    fun fastDeviceSwitch_staleResponsesNeverOverwriteNewDeviceSnapshot() = queryTest {
        query.lookup(PangguaiTarget("NQT", "nqt-old"))
        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("旧设备的三个请求均已发起") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }
        val oldDetailsJob = api.detailsJob!!
        val oldAttachmentsJob = api.attachmentsJob!!
        val oldReservesJob = api.reservesJob!!

        // 新设备的三段响应各自使用不同的数据；新扫码先挂起，便于观察旧响应迟到。
        val bScanGate = CompletableDeferred<PangguaiResult<PangguaiScan>>()
        val newAttachments = listOf(PangguaiAttachItem("新耗材", "1.00", "新设备专用", "耗材", ""))
        val newReserves = listOf(PangguaiReserve("新预约", "仅新设备", "新店", "B号机", "1", "5"))
        api.scanHandler = { _, _ -> bScanGate.await() }
        api.detailsHandler = { id -> PangguaiResult.Ok(goods(id)) }
        api.attachmentsHandler = { _ -> PangguaiResult.Ok(newAttachments) }
        api.reservesHandler = { _ -> PangguaiResult.Ok(newReserves) }

        query.lookup(PangguaiTarget("SN", "sn-new"))
        val switched = query.snapshot
        assertEquals("SN", switched.lookupKey)
        assertEquals("sn-new", switched.lookupValue)
        assertTrue(switched.lookupBusy)
        assertNull(switched.scan)
        assertNull(switched.goods)
        assertEquals(PangguaiLoadStatus.IDLE, switched.detailsStatus)
        assertEquals(PangguaiLoadStatus.IDLE, switched.attachmentsStatus)
        assertEquals(PangguaiLoadStatus.IDLE, switched.reservesStatus)
        // 旧请求已经被取消。
        assertTrue(oldDetailsJob.isCancelled)
        assertTrue(oldAttachmentsJob.isCancelled)
        assertTrue(oldReservesJob.isCancelled)
        val switchStateIndex = states.lastIndex
        assertEquals(switched, states[switchStateIndex])

        // 旧请求迟到的成功响应——必须被彻底丢弃，不能覆盖新设备的查询中快照。
        api.detailsGate.complete(PangguaiResult.Ok(goods("goods-old")))
        api.attachmentsGate.complete(PangguaiResult.Ok(attachments))
        api.reservesGate.complete(PangguaiResult.Ok(reserves))
        repeat(20) { yield() }
        val stillSwitching = query.snapshot
        assertEquals("SN", stillSwitching.lookupKey)
        assertEquals("sn-new", stillSwitching.lookupValue)
        assertTrue(stillSwitching.lookupBusy)
        assertNull(stillSwitching.scan)
        assertNull(stillSwitching.goods)
        assertTrue(stillSwitching.attachments.isEmpty())
        assertTrue(stillSwitching.reserves.isEmpty())
        assertEquals(PangguaiLoadStatus.IDLE, stillSwitching.detailsStatus)
        assertEquals(PangguaiLoadStatus.IDLE, stillSwitching.attachmentsStatus)
        assertEquals(PangguaiLoadStatus.IDLE, stillSwitching.reservesStatus)
        // 新扫码确实已发起（挂在 bScanGate 上），旧扫码没有被重复调用。
        assertEquals(listOf("NQT" to "nqt-old", "SN" to "sn-new"), api.scanCalls)

        bScanGate.complete(PangguaiResult.Ok(scanB))
        val loaded = awaitSnapshot("新设备三个模块全部加载") {
            it.scan?.id == "goods-B" &&
                it.detailsStatus == PangguaiLoadStatus.LOADED &&
                it.attachmentsStatus == PangguaiLoadStatus.LOADED &&
                it.reservesStatus == PangguaiLoadStatus.LOADED
        }
        assertEquals("SN", loaded.lookupKey)
        assertEquals("sn-new", loaded.lookupValue)
        assertEquals("goods-B", loaded.scan?.id)
        assertEquals("goods-B", loaded.goods?.goodsId)
        assertEquals(newAttachments, loaded.attachments)
        assertEquals(newReserves, loaded.reserves)
        assertFalse(loaded.isBusy)
        assertEquals(listOf("goods-A", "goods-B"), api.detailsCalls)
        assertEquals(listOf("goods-A", "goods-B"), api.attachmentsCalls)
        assertEquals(listOf("goods-A", "goods-B"), api.reservesCalls)
        // 切换之后发出的任何快照都只属于新设备，旧条目的内容从未出现。
        val afterSwitch = states.drop(switchStateIndex)
        assertTrue(
            "旧设备结果出现在切换后的快照中: $afterSwitch",
            afterSwitch.none {
                it.scan?.id == "goods-A" ||
                    it.goods?.goodsId == "goods-old" ||
                    it.attachments == attachments ||
                    it.reserves == reserves
            },
        )
        assertEquals(stillSwitching, afterSwitch.first())
    }

    @Test
    fun lookupSameTargetWhileBusy_doesNotDuplicateScan_andRequerySucceedsAfterIdle() = queryTest {
        val target = PangguaiTarget("NQT", "same")
        query.lookup(target)
        awaitUntil("首个 scan 已发起") { api.scanCalls.size == 1 }
        val statesAfterFirstLookup = states.size

        query.lookup(target) // 扫码中
        repeat(5) { yield() }
        assertEquals(1, api.scanCalls.size)
        assertEquals(statesAfterFirstLookup, states.size)
        assertTrue(query.snapshot.lookupBusy)

        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("三个模块已发起") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }
        val statesAfterScan = states.size
        query.lookup(target) // 三个模块都 LOADING
        repeat(5) { yield() }
        assertEquals(1, api.scanCalls.size)
        assertEquals(1, api.detailsCalls.size)
        assertEquals(1, api.attachmentsCalls.size)
        assertEquals(1, api.reservesCalls.size)
        assertEquals(statesAfterScan, states.size)
        assertEquals(PangguaiLoadStatus.LOADING, query.snapshot.detailsStatus)
        assertTrue(query.snapshot.isBusy)

        // 全部结束（不再 busy）之后同一输入应可重新查询，而不是被永久去重。
        api.detailsGate.complete(PangguaiResult.Ok(goods("goods-A")))
        api.attachmentsGate.complete(PangguaiResult.Ok(attachments))
        api.reservesGate.complete(PangguaiResult.Ok(reserves))
        awaitSnapshot("首次查询完成") {
            !it.isBusy && it.detailsStatus == PangguaiLoadStatus.LOADED &&
                it.attachmentsStatus == PangguaiLoadStatus.LOADED &&
                it.reservesStatus == PangguaiLoadStatus.LOADED
        }
        query.lookup(target)
        awaitUntil("空闲后的再次查询会发起新的 scan") { api.scanCalls.size == 2 }
        awaitSnapshot("再次查询完成") {
            it.scan?.id == "goods-A" && it.detailsStatus == PangguaiLoadStatus.LOADED &&
                it.attachmentsStatus == PangguaiLoadStatus.LOADED &&
                it.reservesStatus == PangguaiLoadStatus.LOADED
        }
        assertEquals(2, api.scanCalls.size)
        assertEquals(2, api.detailsCalls.size)
        assertEquals(2, api.attachmentsCalls.size)
        assertEquals(2, api.reservesCalls.size)
    }

    // ------------------------------------------------------------------ 401 / 取消 / reset

    @Test
    fun unauthorizedFromSection_notifiesOnceClearsSnapshotAndCancelsOtherTasks() = queryTest {
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("三个请求均已发起") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }
        val detailsJob = api.detailsJob!!
        val attachmentsJob = api.attachmentsJob!!
        val reservesJob = api.reservesJob!!

        // 详情和附加项同时拿到 401：onUnauthorized 只能回调一次，其余任务被取消。
        api.detailsGate.complete(PangguaiResult.Err("会话已失效", code = 401, unauthorized = true))
        api.attachmentsGate.complete(PangguaiResult.Err("也过期了", code = 401, unauthorized = true))
        awaitUntil("收到 401 并清空快照") {
            unauthorized == 1 && query.snapshot == PangguaiDeviceSnapshot()
        }
        assertEquals(1, unauthorized)
        assertEquals(PangguaiDeviceSnapshot(), query.snapshot)
        assertTrue(detailsJob.isCancelled)
        assertTrue(attachmentsJob.isCancelled)
        assertTrue(reservesJob.isCancelled)

        val statesAfterAuth = states.size
        // 其余请求随后才返回（包括迟到的 401）：不能再发布快照，也不能再次回调 onUnauthorized。
        api.reservesGate.complete(PangguaiResult.Err("迟到的 401", code = 401, unauthorized = true))
        repeat(20) { yield() }
        assertEquals(statesAfterAuth, states.size)
        assertEquals(PangguaiDeviceSnapshot(), query.snapshot)
        assertEquals(1, unauthorized)
        assertEquals(1, api.detailsCalls.size)
        assertEquals(1, api.attachmentsCalls.size)
        assertEquals(1, api.reservesCalls.size)
        assertEquals(1, api.scanCalls.size)
    }

    @Test
    fun unauthorizedFromScan_clearsBusySnapshotAndNotifiesOnceWithoutStartingSections() = queryTest {
        api.scanHandler = { _, _ ->
            PangguaiResult.Err("登录已过期，请重新登录", code = 401, unauthorized = true)
        }
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        awaitUntil("扫码 401 已处理") { unauthorized == 1 && query.snapshot == PangguaiDeviceSnapshot() }
        assertEquals(1, unauthorized)
        assertEquals(PangguaiDeviceSnapshot(), query.snapshot)
        // busy 快照 -> 空快照，一共两次发布。
        assertEquals(2, states.size)
        assertTrue(states[0].lookupBusy)
        assertEquals(PangguaiDeviceSnapshot(), states[1])
        assertTrue(api.detailsCalls.isEmpty())
        assertTrue(api.attachmentsCalls.isEmpty())
        assertTrue(api.reservesCalls.isEmpty())
        assertEquals(1, api.scanCalls.size)
        repeat(10) { yield() }
        assertEquals(1, unauthorized)
        assertEquals(2, states.size)
    }

    @Test
    fun cancellationExceptionFromApi_isNotSwallowedIntoOrdinaryError() = queryTest {
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("三个请求均已发起") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }
        val detailsJob = api.detailsJob!!
        val statesBefore = states.size

        // 模拟 callAsync 在协程取消时从挂起点抛出 CancellationException。
        api.detailsGate.completeExceptionally(CancellationException("上游取消"))
        withTimeout(2_000) { detailsJob.join() }
        assertTrue("CancellationException 应让调用协程被取消，而不是变成普通 ERROR", detailsJob.isCancelled)
        assertEquals(PangguaiLoadStatus.LOADING, query.snapshot.detailsStatus)
        assertEquals("", query.snapshot.detailsError)
        assertNull(query.snapshot.goods)
        assertEquals(statesBefore, states.size)
        assertTrue(states.none { it.detailsStatus == PangguaiLoadStatus.ERROR })
        assertEquals(0, unauthorized)

        // 取消只终止自身；其他两个模块照常完成，详情保持 LOADING 而不是 ERROR。
        api.attachmentsGate.complete(PangguaiResult.Ok(attachments))
        api.reservesGate.complete(PangguaiResult.Ok(reserves))
        val rest = awaitSnapshot("其他模块仍可完成") {
            it.attachmentsStatus == PangguaiLoadStatus.LOADED &&
                it.reservesStatus == PangguaiLoadStatus.LOADED
        }
        assertEquals(attachments, rest.attachments)
        assertEquals(reserves, rest.reserves)
        assertEquals(PangguaiLoadStatus.LOADING, rest.detailsStatus)
        assertEquals("", rest.detailsError)
        assertNull(rest.goods)
        assertTrue(states.none { it.detailsStatus == PangguaiLoadStatus.ERROR })
    }

    @Test
    fun reset_cancelsPendingScanAndSectionResponses_soLateResultsAreNeverPublished() = queryTest {
        val target = PangguaiTarget("NQT", "nqt-1")

        // 1) 扫码还挂起时 reset：迟到的 scan 不再发起三个辅助请求，也不再发布快照。
        query.lookup(target)
        awaitUntil("scan 已发起") { api.scanCalls.size == 1 }
        val scanJob = api.scanJob!!
        query.reset()
        assertEquals(PangguaiDeviceSnapshot(), query.snapshot)
        assertTrue(scanJob.isCancelled)
        val statesAfterFirstReset = states.size
        api.scanGate.complete(PangguaiResult.Ok(scanA))
        repeat(20) { yield() }
        assertEquals(statesAfterFirstReset, states.size)
        assertEquals(PangguaiDeviceSnapshot(), query.snapshot)
        assertTrue(api.detailsCalls.isEmpty())
        assertTrue(api.attachmentsCalls.isEmpty())
        assertTrue(api.reservesCalls.isEmpty())

        // 2) 新一轮查询在三个辅助请求挂起时 reset：迟到的详情/附加项/预约都被丢弃。
        query.lookup(target)
        awaitUntil("新一轮的三个辅助请求已发起") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }
        assertEquals(PangguaiLoadStatus.LOADING, query.snapshot.detailsStatus)
        val detailsJob = api.detailsJob!!
        val attachmentsJob = api.attachmentsJob!!
        val reservesJob = api.reservesJob!!
        query.reset()
        assertEquals(PangguaiDeviceSnapshot(), query.snapshot)
        assertTrue(detailsJob.isCancelled)
        assertTrue(attachmentsJob.isCancelled)
        assertTrue(reservesJob.isCancelled)
        val statesAfterSecondReset = states.size
        api.detailsGate.complete(PangguaiResult.Ok(goods("goods-A")))
        api.attachmentsGate.complete(PangguaiResult.Ok(attachments))
        api.reservesGate.complete(PangguaiResult.Ok(reserves))
        repeat(30) { yield() }
        assertEquals(statesAfterSecondReset, states.size)
        assertEquals(PangguaiDeviceSnapshot(), query.snapshot)

        // 3) 已是空快照时 reset 不产生重复通知。
        query.reset()
        assertEquals(statesAfterSecondReset, states.size)
        assertEquals(2, api.scanCalls.size)
    }

    // ------------------------------------------------------------------ 扫码失败

    @Test
    fun scanFailure_setsLookupError_andRepeatedLookupAfterFailureRetries() = queryTest {
        api.scanHandler = { _, _ -> PangguaiResult.Err("未找到该设备") }
        query.lookup(PangguaiTarget("NQT", "missing"))
        val failed = awaitSnapshot("扫码失败") { !it.lookupBusy && it.lookupError.isNotEmpty() }
        assertEquals("未找到该设备", failed.lookupError)
        assertNull(failed.scan)
        assertFalse(failed.isBusy)
        assertEquals("NQT", failed.lookupKey)
        assertEquals("missing", failed.lookupValue)
        assertEquals(0, unauthorized)
        assertTrue(api.detailsCalls.isEmpty())
        assertTrue(api.attachmentsCalls.isEmpty())
        assertTrue(api.reservesCalls.isEmpty())
        assertEquals(1, api.scanCalls.size)

        // 失败后 snapshot 不再 busy，同一输入再次 lookup 必须真的重试而不是被去重吞掉。
        api.scanHandler = null // 回到 gate 驱动
        query.lookup(PangguaiTarget("NQT", "missing"))
        assertTrue(query.snapshot.lookupBusy)
        assertEquals("", query.snapshot.lookupError)
        awaitUntil("失败后重试会再次发起 scan") { api.scanCalls.size == 2 }
        assertEquals("NQT" to "missing", api.scanCalls.last())

        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("重试后的三个请求均已发起") {
            api.detailsCalls.size == 1 && api.attachmentsCalls.size == 1 && api.reservesCalls.size == 1
        }
        api.detailsGate.complete(PangguaiResult.Ok(goods("goods-A")))
        api.attachmentsGate.complete(PangguaiResult.Ok(attachments))
        api.reservesGate.complete(PangguaiResult.Ok(reserves))
        val recovered = awaitSnapshot("重试成功") {
            it.detailsStatus == PangguaiLoadStatus.LOADED &&
                it.attachmentsStatus == PangguaiLoadStatus.LOADED &&
                it.reservesStatus == PangguaiLoadStatus.LOADED
        }
        assertEquals("", recovered.lookupError)
        assertEquals("goods-A", recovered.scan?.id)
        assertEquals("goods-A", recovered.goods?.goodsId)
        assertEquals(attachments, recovered.attachments)
        assertEquals(reserves, recovered.reserves)
        assertFalse(recovered.isBusy)
    }

    // ------------------------------------------------------------------ 设备状态（健康检查 + 上次订单）

    @Test
    fun statusSection_publishesHealthAndLastOrder() = queryTest {
        api.healthHandler = {
            PangguaiResult.Ok(PangguaiHealth(healthy = false, faultDesc = "滤芯到期", msgId = "m-1"))
        }
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        awaitUntil("scan 请求已发起") { api.scanCalls.size == 1 }
        api.scanGate.complete(PangguaiResult.Ok(scanA))

        val loaded = awaitSnapshot("设备状态已加载") {
            it.statusStatus == PangguaiLoadStatus.LOADED
        }
        assertEquals(false, loaded.health?.healthy)
        assertEquals("滤芯到期", loaded.health?.faultDesc)
        assertEquals(listOf("goods-A"), api.healthCalls)
        // 默认的上次订单为空字符串，表示「这台机器没有历史记录」，不应写成一条空记录。
        assertNull(loaded.lastOrder)
    }

    @Test
    fun statusSection_healthFailureMarksOnlyItsOwnSection() = queryTest {
        api.healthHandler = { PangguaiResult.Err("健康检查服务不可用") }
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        awaitUntil("scan 请求已发起") { api.scanCalls.size == 1 }
        api.scanGate.complete(PangguaiResult.Ok(scanA))

        val failed = awaitSnapshot("设备状态失败") {
            it.statusStatus == PangguaiLoadStatus.ERROR
        }
        assertEquals("健康检查服务不可用", failed.statusError)
        assertNull(failed.health)
        // 其它三个模块不受影响，仍各自独立加载。
        assertEquals(PangguaiLoadStatus.LOADING, failed.detailsStatus)
        assertEquals(PangguaiLoadStatus.LOADING, failed.attachmentsStatus)
        assertEquals(PangguaiLoadStatus.LOADING, failed.reservesStatus)
    }

    @Test
    fun statusSection_lastOrderFailureKeepsTheHealthConclusion() = queryTest {
        api.lastOrderHandler = { PangguaiResult.Err("历史订单查询失败") }
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        awaitUntil("scan 请求已发起") { api.scanCalls.size == 1 }
        api.scanGate.complete(PangguaiResult.Ok(scanA))

        val loaded = awaitSnapshot("设备状态已加载") {
            it.statusStatus == PangguaiLoadStatus.LOADED
        }
        awaitUntil("上次订单请求已发起") { api.lastOrderCalls.size == 1 }
        assertEquals(PangguaiLoadStatus.LOADED, loaded.statusStatus)
        assertEquals("", loaded.statusError)
        assertNull(loaded.lastOrder)
    }

    @Test
    fun scanSuccess_startsStatusRequestToo() = queryTest {
        query.lookup(PangguaiTarget("NQT", "nqt-1"))
        awaitUntil("scan 请求已发起") { api.scanCalls.size == 1 }
        api.scanGate.complete(PangguaiResult.Ok(scanA))
        awaitUntil("设备状态请求与其他三个一起发起") { api.healthCalls.size == 1 }
        assertEquals(listOf("goods-A"), api.healthCalls)
    }
}
