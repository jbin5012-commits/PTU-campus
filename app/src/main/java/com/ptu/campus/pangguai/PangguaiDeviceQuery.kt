package com.ptu.campus.pangguai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 每个只读结果模块独立的加载状态；空列表是明确的成功结果，不冒充失败或未加载。 */
enum class PangguaiLoadStatus { IDLE, LOADING, LOADED, ERROR }

/** 单次扫码查询的设备快照；所有字段只来自接口真实返回。 */
data class PangguaiDeviceSnapshot(
    val lookupKey: String = "",
    val lookupValue: String = "",
    val lookupBusy: Boolean = false,
    val lookupError: String = "",
    val scan: PangguaiScan? = null,
    val detailsStatus: PangguaiLoadStatus = PangguaiLoadStatus.IDLE,
    val goods: PangguaiGoods? = null,
    val detailsError: String = "",
    val attachmentsStatus: PangguaiLoadStatus = PangguaiLoadStatus.IDLE,
    val attachments: List<PangguaiAttachItem> = emptyList(),
    val attachmentsError: String = "",
    val reservesStatus: PangguaiLoadStatus = PangguaiLoadStatus.IDLE,
    val reserves: List<PangguaiReserve> = emptyList(),
    val reservesError: String = "",
    val statusStatus: PangguaiLoadStatus = PangguaiLoadStatus.IDLE,
    val health: PangguaiHealth? = null,
    val lastOrder: PangguaiLastOrder? = null,
    val statusError: String = "",
) {
    val isBusy: Boolean
        get() = lookupBusy ||
            detailsStatus == PangguaiLoadStatus.LOADING ||
            attachmentsStatus == PangguaiLoadStatus.LOADING ||
            reservesStatus == PangguaiLoadStatus.LOADING ||
            statusStatus == PangguaiLoadStatus.LOADING
}

/**
 * 胖乖设备只读查询编排器（不依赖 Android，可直接在 JVM 单测中驱动）。
 *
 * - 扫码返回设备 id 后，详情、附加项、可预约服务三个独立接口并行执行；
 * - 详情先返回先展示，任一辅助接口失败只影响自己的错误状态，并可单独重试；
 * - 每次切换设备/清空输入都会 cancel 旧 Job 并递增代次，旧响应不能覆盖新设备；
 * - 401 会取消其余任务并通知上层过期；取消不会被吞成普通错误。
 */
internal class PangguaiDeviceQuery(
    private val scope: CoroutineScope,
    private val api: PangguaiApi,
    private val onState: (PangguaiDeviceSnapshot) -> Unit,
    private val onUnauthorized: () -> Unit,
) {
    private var generation = 0L
    private var detailsToken = 0L
    private var attachmentsToken = 0L
    private var reservesToken = 0L
    private var statusToken = 0L
    private var scanJob: Job? = null
    private var detailsJob: Job? = null
    private var attachmentsJob: Job? = null
    private var reservesJob: Job? = null
    private var statusJob: Job? = null

    var snapshot: PangguaiDeviceSnapshot = PangguaiDeviceSnapshot()
        private set

    fun lookup(target: PangguaiTarget) {
        // 同一设备仍在查询/加载时，连续点击不重复发请求；主动收藏重新查询会先 reset。
        if (snapshot.isBusy && snapshot.lookupKey == target.key && snapshot.lookupValue == target.value) return
        val queryGeneration = ++generation
        cancelSectionJobs()
        scanJob?.cancel()
        scanJob = null
        publish(
            PangguaiDeviceSnapshot(
                lookupKey = target.key,
                lookupValue = target.value,
                lookupBusy = true,
            ),
        )
        scanJob = scope.launch {
            val result = read { api.scanDevice(target.key, target.value) }
            if (queryGeneration != generation) return@launch
            when (result) {
                is PangguaiResult.Ok -> {
                    val id = result.value.id
                    publish(
                        snapshot.copy(
                            lookupBusy = false,
                            lookupError = "",
                            scan = result.value,
                            detailsStatus = PangguaiLoadStatus.LOADING,
                            goods = null,
                            detailsError = "",
                            attachmentsStatus = PangguaiLoadStatus.LOADING,
                            attachments = emptyList(),
                            attachmentsError = "",
                            reservesStatus = PangguaiLoadStatus.LOADING,
                            reserves = emptyList(),
                            reservesError = "",
                            statusStatus = PangguaiLoadStatus.LOADING,
                            health = null,
                            lastOrder = null,
                            statusError = "",
                        ),
                    )
                    // 四个请求只依赖扫码拿到的设备 id，彼此独立，全部并行；详情先到先显示。
                    launchDetails(queryGeneration, id)
                    launchAttachments(queryGeneration, id)
                    launchReserves(queryGeneration, id)
                    launchStatus(queryGeneration, id)
                }
                is PangguaiResult.Err -> handleFailure(queryGeneration, result.unauthorized) {
                    publish(snapshot.copy(lookupBusy = false, lookupError = result.message))
                }
            }
        }
    }

    fun retryDetails() {
        val id = snapshot.scan?.id ?: return
        if (snapshot.detailsStatus == PangguaiLoadStatus.LOADING || !snapshot.hasCurrentQuery()) return
        publish(snapshot.copy(detailsStatus = PangguaiLoadStatus.LOADING, detailsError = ""))
        launchDetails(generation, id)
    }

    fun retryAttachments() {
        val id = snapshot.scan?.id ?: return
        if (snapshot.attachmentsStatus == PangguaiLoadStatus.LOADING || !snapshot.hasCurrentQuery()) return
        publish(snapshot.copy(attachmentsStatus = PangguaiLoadStatus.LOADING, attachmentsError = ""))
        launchAttachments(generation, id)
    }

    fun retryReserves() {
        val id = snapshot.scan?.id ?: return
        if (snapshot.reservesStatus == PangguaiLoadStatus.LOADING || !snapshot.hasCurrentQuery()) return
        publish(snapshot.copy(reservesStatus = PangguaiLoadStatus.LOADING, reservesError = ""))
        launchReserves(generation, id)
    }

    fun retryStatus() {
        val id = snapshot.scan?.id ?: return
        if (snapshot.statusStatus == PangguaiLoadStatus.LOADING || !snapshot.hasCurrentQuery()) return
        publish(snapshot.copy(statusStatus = PangguaiLoadStatus.LOADING, statusError = ""))
        launchStatus(generation, id)
    }

    private fun PangguaiDeviceSnapshot.hasCurrentQuery(): Boolean =
        lookupKey.isNotBlank() && lookupValue.isNotBlank() && !lookupBusy

    private fun launchDetails(queryGeneration: Long, id: String) {
        val token = ++detailsToken
        detailsJob?.cancel()
        detailsJob = scope.launch {
            val result = read { api.deviceDetails(id) }
            if (queryGeneration != generation || token != detailsToken) return@launch
            when (result) {
                is PangguaiResult.Ok -> publish(
                    snapshot.copy(
                        detailsStatus = PangguaiLoadStatus.LOADED,
                        goods = result.value,
                        detailsError = "",
                    ),
                )
                is PangguaiResult.Err -> handleFailure(queryGeneration, result.unauthorized) {
                    publish(
                        snapshot.copy(
                            detailsStatus = PangguaiLoadStatus.ERROR,
                            goods = null,
                            detailsError = result.message,
                        ),
                    )
                }
            }
        }
    }

    private fun launchAttachments(queryGeneration: Long, id: String) {
        val token = ++attachmentsToken
        attachmentsJob?.cancel()
        attachmentsJob = scope.launch {
            val result = read { api.deviceAttachments(id) }
            if (queryGeneration != generation || token != attachmentsToken) return@launch
            when (result) {
                is PangguaiResult.Ok -> publish(
                    snapshot.copy(
                        attachmentsStatus = PangguaiLoadStatus.LOADED,
                        attachments = result.value,
                        attachmentsError = "",
                    ),
                )
                is PangguaiResult.Err -> handleFailure(queryGeneration, result.unauthorized) {
                    publish(
                        snapshot.copy(
                            attachmentsStatus = PangguaiLoadStatus.ERROR,
                            attachments = emptyList(),
                            attachmentsError = result.message,
                        ),
                    )
                }
            }
        }
    }

    private fun launchReserves(queryGeneration: Long, id: String) {
        val token = ++reservesToken
        reservesJob?.cancel()
        reservesJob = scope.launch {
            val result = read { api.deviceReserves(id) }
            if (queryGeneration != generation || token != reservesToken) return@launch
            when (result) {
                is PangguaiResult.Ok -> publish(
                    snapshot.copy(
                        reservesStatus = PangguaiLoadStatus.LOADED,
                        reserves = result.value,
                        reservesError = "",
                    ),
                )
                is PangguaiResult.Err -> handleFailure(queryGeneration, result.unauthorized) {
                    publish(
                        snapshot.copy(
                            reservesStatus = PangguaiLoadStatus.ERROR,
                            reserves = emptyList(),
                            reservesError = result.message,
                        ),
                    )
                }
            }
        }
    }

    /**
     * 设备状态：先查健康检查，再尽力补一条上次使用记录。
     *
     * 健康检查是这一节的主结论，失败就整节失败；上次订单只是补充信息，
     * 它单独失败时不覆盖已经拿到的健康结论，避免「查不到历史」把「设备正常」也一起吞掉。
     */
    private fun launchStatus(queryGeneration: Long, id: String) {
        val token = ++statusToken
        statusJob?.cancel()
        statusJob = scope.launch {
            val healthResult = read { api.deviceHealth(id) }
            if (queryGeneration != generation || token != statusToken) return@launch
            if (healthResult is PangguaiResult.Err) {
                handleFailure(queryGeneration, healthResult.unauthorized) {
                    publish(
                        snapshot.copy(
                            statusStatus = PangguaiLoadStatus.ERROR,
                            health = null,
                            lastOrder = null,
                            statusError = healthResult.message,
                        ),
                    )
                }
                return@launch
            }
            val health = (healthResult as PangguaiResult.Ok).value
            publish(
                snapshot.copy(
                    statusStatus = PangguaiLoadStatus.LOADED,
                    health = health,
                    statusError = "",
                ),
            )
            val orderResult = read { api.deviceLastOrder(id) }
            if (queryGeneration != generation || token != statusToken) return@launch
            if (orderResult is PangguaiResult.Ok) {
                val order = orderResult.value
                if (order.orderNo.isNotBlank()) {
                    publish(snapshot.copy(lastOrder = order))
                }
            }
        }
    }

    private inline fun handleFailure(
        queryGeneration: Long,
        unauthorized: Boolean,
        onOrdinaryError: () -> Unit,
    ) {
        if (queryGeneration != generation) return
        // 任何模块返回 401 都表示会话过期，与 Err 的 message 文案无关。
        if (unauthorized) {
            failAuth()
        } else {
            onOrdinaryError()
        }
    }

    private suspend fun <T> read(block: suspend () -> PangguaiResult<T>): PangguaiResult<T> {
        val result = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PangguaiResult.Err("服务暂时不可用，请稍后重试")
        }
        return result
    }

    private fun failAuth() {
        generation++
        cancelSectionJobs()
        scanJob?.cancel()
        scanJob = null
        publish(PangguaiDeviceSnapshot())
        onUnauthorized()
    }

    /** 输入改变、切换设备或退出登录时调用：取消旧任务，使迟到响应彻底失效。 */
    fun reset() {
        generation++
        cancelSectionJobs()
        scanJob?.cancel()
        scanJob = null
        if (snapshot != PangguaiDeviceSnapshot()) publish(PangguaiDeviceSnapshot())
    }

    private fun cancelSectionJobs() {
        detailsToken++
        attachmentsToken++
        reservesToken++
        statusToken++
        detailsJob?.cancel()
        attachmentsJob?.cancel()
        reservesJob?.cancel()
        statusJob?.cancel()
        detailsJob = null
        attachmentsJob = null
        reservesJob = null
        statusJob = null
    }

    private fun publish(next: PangguaiDeviceSnapshot) {
        snapshot = next
        onState(next)
    }
}
