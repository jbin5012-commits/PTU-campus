package com.ptu.campus.wanxiao.capture

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 本应用进程内的实时码桥。UI 订阅 [state]，AccessibilityService 写入识别结果。
 *
 * 有意不做 SharedPreferences/文件/数据库/网络：动态码只活在这一分钟，进程被回收后
 * 自动消失，下次由官方 App 前台画面重新识别。不要在这里添加日志或上报。
 */
object OfficialCampusCodeStore {
    private val _state = MutableStateFlow(OfficialCaptureState())
    val state: StateFlow<OfficialCaptureState> = _state.asStateFlow()

    @Synchronized
    private fun update(transform: (OfficialCaptureState) -> OfficialCaptureState) {
        _state.value = transform(_state.value)
    }

    fun onServiceConnected(supported: Boolean) =
        update { OfficialCodePolicy.connected(it, supported) }

    fun onServiceDisconnected() = update(OfficialCodePolicy::disconnected)

    fun onOfficialForeground(nowMillis: Long = System.currentTimeMillis()) =
        update { OfficialCodePolicy.markWaiting(it, nowMillis) }

    fun onQrDecoded(payload: String, observedAt: Long = System.currentTimeMillis()) =
        update { OfficialCodePolicy.publish(it, payload, observedAt) }

    /** 画面里没解出二维码：不改动已缓存码的有效期，只报告这一帧的结果。 */
    fun onNoQr() = update { OfficialCodePolicy.outcome(it, OfficialCaptureOutcome.NO_QR) }

    fun onFailure(outcome: OfficialCaptureOutcome, errorCode: Int?) =
        update { OfficialCodePolicy.outcome(it, outcome, errorCode) }
}
