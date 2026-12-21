package com.ptu.campus.youxi

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 悠洗只读查询编排器（不依赖 Android，可直接在 JVM 单测中驱动）。
 *
 * 每次刷新并行发起四个互相独立的只读请求：周边设备、洗涤状态码表、账号信息、商城等级。
 * - 任一请求先回先展示，单节失败只影响自己的错误状态并可单独重试；
 * - 切换设备类型 / 退出登录会 cancel 全部旧任务并递增代次，迟到响应不能覆盖新结果；
 * - 任意请求返回 401 视为会话过期：立刻取消其余请求并通知上层重新登录。
 */
internal class YouxiDeviceQuery(
    private val scope: CoroutineScope,
    private val api: YouxiApi,
    private val onState: (YouxiDeviceSnapshot) -> Unit,
    private val onUnauthorized: () -> Unit,
) {
    private var generation = 0L
    private var devicesToken = 0L
    private var dictToken = 0L
    private var userToken = 0L
    private var devicesJob: Job? = null
    private var dictJob: Job? = null
    private var userJob: Job? = null

    var snapshot: YouxiDeviceSnapshot = YouxiDeviceSnapshot()
        private set

    /** 同一类型且仍在加载时不重复发请求；主动刷新会先 [reset] 清掉旧结果。 */
    fun refresh(deviceType: Int = snapshot.deviceType) {
        val type = if (deviceType in YouxiDeviceType.ALL) deviceType else YouxiDeviceType.WASHER
        if (snapshot.isBusy && snapshot.deviceType == type) return
        val gen = ++generation
        cancelJobs()
        // 立刻进入「加载中」：界面据此显示骨架并禁用重复刷新，
        // 同时也让 `isBusy` 在请求真正发出前就为真。
        publish(
            YouxiDeviceSnapshot(
                deviceType = type,
                devicesStatus = YouxiLoadStatus.LOADING,
                dictStatus = YouxiLoadStatus.LOADING,
                userStatus = YouxiLoadStatus.LOADING,
            ),
        )
        launchDevices(gen, type)
        launchDict(gen)
        launchUser(gen)
    }

    fun retryDevices() {
        val type = snapshot.deviceType
        if (snapshot.devicesStatus == YouxiLoadStatus.LOADING) return
        publish(snapshot.copy(devicesStatus = YouxiLoadStatus.LOADING, devicesError = ""))
        launchDevices(generation, type)
    }

    fun retryStates() {
        if (snapshot.dictStatus == YouxiLoadStatus.LOADING) return
        publish(snapshot.copy(dictStatus = YouxiLoadStatus.LOADING, dictError = ""))
        launchDict(generation)
    }

    fun retryUser() {
        if (snapshot.userStatus == YouxiLoadStatus.LOADING) return
        publish(snapshot.copy(userStatus = YouxiLoadStatus.LOADING, userError = ""))
        launchUser(generation)
    }

    private fun launchDevices(gen: Long, type: Int) {
        val token = ++devicesToken
        devicesJob?.cancel()
        devicesJob = scope.launch {
            val result = read { api.devices(type) }
            if (gen != generation || token != devicesToken) return@launch
            when (result) {
                is YouxiResult.Ok -> publish(
                    snapshot.copy(
                        devicesStatus = YouxiLoadStatus.LOADED,
                        devices = result.value,
                        devicesError = "",
                    ),
                )

                is YouxiResult.Err -> handleFailure(gen, result.unauthorized, onOrdinaryError = {
                    publish(
                        snapshot.copy(
                            devicesStatus = YouxiLoadStatus.ERROR,
                            devices = emptyList(),
                            devicesError = result.message,
                        ),
                    )
                })
            }
        }
    }

    private fun launchDict(gen: Long) {
        val token = ++dictToken
        dictJob?.cancel()
        dictJob = scope.launch {
            val result = read { api.states() }
            if (gen != generation || token != dictToken) return@launch
            when (result) {
                is YouxiResult.Ok -> publish(
                    snapshot.copy(
                        dictStatus = YouxiLoadStatus.LOADED,
                        // 空表等价于「服务端没给码表」：保留内置回退，不让状态一栏变成「未知状态」。
                        states = result.value.ifEmpty { YouxiStateDict.defaults },
                        dictError = "",
                    ),
                )

                is YouxiResult.Err -> handleFailure(gen, result.unauthorized, onOrdinaryError = {
                    // 码表失败不阻塞设备列表：界面继续用内置码表着色，只提示字典不可用。
                    publish(
                        snapshot.copy(
                            dictStatus = YouxiLoadStatus.ERROR,
                            states = YouxiStateDict.defaults,
                            dictError = result.message,
                        ),
                    )
                })
            }
        }
    }

    /**
     * 账号信息是主结论、商城等级是补充信息：
     * 前者失败整节报错；后者失败只保留用户信息，不把已拿到的余额也一起判失败。
     */
    private fun launchUser(gen: Long) {
        val token = ++userToken
        userJob?.cancel()
        userJob = scope.launch {
            val userResult = read { api.userInfo() }
            if (gen != generation || token != userToken) return@launch
            if (userResult is YouxiResult.Err) {
                handleFailure(gen, userResult.unauthorized, onOrdinaryError = {
                    publish(
                        snapshot.copy(
                            userStatus = YouxiLoadStatus.ERROR,
                            user = null,
                            marketUser = null,
                            userError = userResult.message,
                        ),
                    )
                })
                return@launch
            }
            val user = (userResult as YouxiResult.Ok).value
            publish(
                snapshot.copy(
                    userStatus = YouxiLoadStatus.LOADED,
                    user = user,
                    userError = "",
                ),
            )
            val market = read { api.marketUser() }
            if (gen != generation || token != userToken) return@launch
            if (market is YouxiResult.Ok && market.value.rankName.isNotBlank()) {
                publish(snapshot.copy(marketUser = market.value))
            }
        }
    }

    /**
     * 失败分流：过期交给上层重新登录，其余落到本区块错误态。
     *
     * 刻意写成具名参数 + 非内联：调用点的 lambda 里 [result] 是外部变量，
     * 若参数也叫 result 或内联展开，`result.message` 会解析到 lambda 参数（Unit）而编译失败。
     */
    private fun handleFailure(gen: Long, unauthorized: Boolean, onOrdinaryError: () -> Unit) {
        if (gen != generation) return
        if (unauthorized) failAuth() else onOrdinaryError()
    }

    private suspend fun <T> read(block: suspend () -> YouxiResult<T>): YouxiResult<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        YouxiResult.Err("服务暂时不可用，请稍后重试")
    }

    private fun failAuth() {
        generation++
        cancelJobs()
        publish(YouxiDeviceSnapshot(deviceType = snapshot.deviceType))
        onUnauthorized()
    }

    /** 退出登录 / 切换类型 / 页面离开时调用：取消在途任务，迟到响应彻底失效。 */
    fun reset() {
        generation++
        cancelJobs()
        val blank = YouxiDeviceSnapshot(deviceType = snapshot.deviceType)
        if (snapshot != blank) publish(blank)
    }

    private fun cancelJobs() {
        devicesToken++
        dictToken++
        userToken++
        devicesJob?.cancel()
        dictJob?.cancel()
        userJob?.cancel()
        devicesJob = null
        dictJob = null
        userJob = null
    }

    private fun publish(next: YouxiDeviceSnapshot) {
        snapshot = next
        onState(next)
    }
}
