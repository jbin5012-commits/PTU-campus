package com.ptu.campus.wanxiao.capture

/** 最近一次截屏/识别结果；与当前缓存的动态码分开，失败帧不会伪造或延长旧码。 */
enum class OfficialCaptureOutcome {
    IDLE,
    WAITING,
    CAPTURED,
    NO_QR,
    SECURE_WINDOW,
    RATE_LIMITED,
    UNSUPPORTED,
    ERROR,
}

/**
 * 官方校园码的本机快照。只保留原始二维码 payload；不保存截图、账号、密码或密钥。
 * expiresAt 按手机壁钟的整分钟边界估算，真正是否可付款仍由官方收款端校验。
 */
data class OfficialCaptureState(
    val payload: String? = null,
    val capturedAt: Long = 0L,
    val expiresAt: Long = 0L,
    val serviceConnected: Boolean = false,
    val outcome: OfficialCaptureOutcome = OfficialCaptureOutcome.IDLE,
    val errorCode: Int? = null,
) {
    fun activeCode(nowMillis: Long): String? =
        payload?.takeIf { it.isNotBlank() && nowMillis >= capturedAt && nowMillis < expiresAt }

    fun remainingSeconds(nowMillis: Long): Long =
        if (activeCode(nowMillis) == null) 0L else ((expiresAt - nowMillis + 999L) / 1000L)
}

/**
 * 纯 Kotlin 状态机，可在 JVM 单测中直接验证。
 *
 * 防旧码规则：
 *  - 同一枚仍有效的码重复识别时，不刷新 capturedAt/expiresAt；
 *  - 已过期的旧码即使仍在下一帧里，也不续期、不重新展示；
 *  - 只有识别到不同的 payload 才开启新有效期；
 *  - 截屏失败/没找到二维码不更改已缓存码的有效期。
 */
object OfficialCodePolicy {
    const val PERIOD_MS: Long = 60_000L

    fun windowEnd(nowMillis: Long): Long =
        (Math.floorDiv(nowMillis, PERIOD_MS) + 1L) * PERIOD_MS

    fun connected(
        state: OfficialCaptureState,
        supported: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ): OfficialCaptureState =
        if (!supported) {
            state.copy(
                serviceConnected = true,
                outcome = OfficialCaptureOutcome.UNSUPPORTED,
                errorCode = null,
            )
        } else {
            state.copy(
                serviceConnected = true,
                outcome = if (state.activeCode(nowMillis) != null) {
                    OfficialCaptureOutcome.CAPTURED
                } else {
                    OfficialCaptureOutcome.WAITING
                },
                errorCode = null,
            )
        }

    /** 保留内存中的旧码作为“已见过”的哨兵，只把连接状态改回未连接。 */
    fun disconnected(state: OfficialCaptureState): OfficialCaptureState =
        state.copy(
            serviceConnected = false,
            outcome = OfficialCaptureOutcome.IDLE,
            errorCode = null,
        )

    fun publish(state: OfficialCaptureState, payload: String, observedAt: Long): OfficialCaptureState {
        if (payload.isBlank()) return outcome(state, OfficialCaptureOutcome.NO_QR)
        val sameAsSeen = state.payload == payload
        val stillActive = state.activeCode(observedAt) != null
        return when {
            sameAsSeen && stillActive ->
                state.copy(outcome = OfficialCaptureOutcome.CAPTURED, errorCode = null)
            sameAsSeen ->
                // 旧码已经过期，但官方画面还停在上一枚：绝不能给它续一分钟。
                state.copy(outcome = OfficialCaptureOutcome.WAITING, errorCode = null)
            else -> state.copy(
                payload = payload,
                capturedAt = observedAt,
                expiresAt = windowEnd(observedAt),
                outcome = OfficialCaptureOutcome.CAPTURED,
                errorCode = null,
            )
        }
    }

    fun outcome(
        state: OfficialCaptureState,
        newOutcome: OfficialCaptureOutcome,
        errorCode: Int? = null,
    ): OfficialCaptureState = state.copy(outcome = newOutcome, errorCode = errorCode)

    fun markWaiting(state: OfficialCaptureState, nowMillis: Long): OfficialCaptureState =
        if (state.activeCode(nowMillis) == null) {
            state.copy(outcome = OfficialCaptureOutcome.WAITING, errorCode = null)
        } else {
            state
        }
}
