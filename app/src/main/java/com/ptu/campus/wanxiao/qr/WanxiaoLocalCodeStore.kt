package com.ptu.campus.wanxiao.qr

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 只包含可显示的信息；真实的 dKey、eKey、snr 不进入 UI 状态。 */
data class LocalCodeView(
    val cQr: String,
    val cToken: String,
    val periodSeconds: Int,
    val totalSeconds: Int,
    val secOffset: Int,
    val minOffset: Int,
    val calculatedAtMs: Long,
) {
    val remainingSeconds: Int get() = (periodSeconds - totalSeconds).coerceAtLeast(1)
}

data class LocalCodeUiState(
    val hasMaterial: Boolean = false,
    val code: LocalCodeView? = null,
    val error: String? = null,
    val generation: Long = 0L,
)

/**
 * 自研前端的本机动态码存储。材料可从签名权限广播或本机独立 TSM 会话进入，只存在 RAM，
 * 不写文件、不落 SharedPreferences、不打印日志。清除或进程退出即丢失。
 */
object WanxiaoLocalCodeStore {
    private class Held(
        val dKey: ByteArray,
        val eKey: ByteArray,
        val snr: ByteArray,
        val diff: Float,
        val timeDiffMs: Long,
    ) {
        fun wipe() {
            dKey.fill(0)
            eKey.fill(0)
            snr.fill(0)
        }
    }

    private const val MAX_TIME_DIFF_MS = 7L * 24L * 60L * 60L * 1000L

    private val _state = MutableStateFlow(LocalCodeUiState())
    val state: StateFlow<LocalCodeUiState> = _state.asStateFlow()

    private var held: Held? = null

    /**
     * 接收桥接层刚从官方 App 取得的材料并立即用手机当前时间算一次。
     * 返回 false 时不替换已经持有的有效材料（过期事件请调用 [expire]）。
     */
    @Synchronized
    fun ingestHex(
        dHex: String?,
        eHex: String?,
        snrHex: String?,
        diffText: String?,
        timeDiffText: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        return try {
            val d = decodeHex(dHex, exactBytes = 16)
            val e = decodeHex(eHex, exactBytes = 16)
            val snrRaw = decodeHex(snrHex, exactBytes = null)
            require(snrRaw.size in 4..32 && snrRaw.size % 2 == 0)
            val diff = (diffText ?: return false).trim().toDouble()
            require(WanxiaoQrTotp.nativePeriodSeconds(diff) > 0)
            require(diff <= 3600.0)
            val rawTimeDiff = timeDiffText?.trim() ?: return false
            require(rawTimeDiff.matches(Regex("[+-]?\\d+")))
            val timeDiff = rawTimeDiff.toLong()
            require(timeDiff in -MAX_TIME_DIFF_MS..MAX_TIME_DIFF_MS)
            require(nowMs >= 0L && nowMs <= Long.MAX_VALUE - kotlin.math.abs(timeDiff))
            return install(d, e, snrRaw.copyOfRange(0, 4), diff.toFloat(), timeDiff, nowMs)
        } catch (_: Exception) {
            false
        }
    }

    /** 本机独立 TSM 链路直接交付二进制材料；接管后旧来源材料立即擦除。 */
    @Synchronized
    fun ingestBytes(
        d: ByteArray,
        e: ByteArray,
        snr: ByteArray,
        t3Minutes: Double,
        timeDiffMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        return try {
            require(d.size == 16 && e.size == 16 && snr.size in 4..32 && snr.size % 2 == 0)
            require(t3Minutes.isFinite() && WanxiaoQrTotp.nativePeriodSeconds(t3Minutes) > 0 && t3Minutes <= 3600.0)
            require(timeDiffMs in -MAX_TIME_DIFF_MS..MAX_TIME_DIFF_MS)
            require(nowMs >= 0L && nowMs <= Long.MAX_VALUE - kotlin.math.abs(timeDiffMs))
            install(d.copyOf(), e.copyOf(), snr.copyOfRange(0, 4), t3Minutes.toFloat(), timeDiffMs, nowMs)
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    private fun install(d: ByteArray, e: ByteArray, snr: ByteArray, diff: Float, timeDiff: Long, nowMs: Long): Boolean {
            val candidate = Held(d, e, snr, diff, timeDiff)
            val calculated = calculate(candidate, (nowMs + timeDiff).coerceAtLeast(0L))
            if (calculated == null) {
                candidate.wipe()
                return false
            }
            val old = held
            held = candidate
            old?.wipe()
            _state.value = LocalCodeUiState(
                hasMaterial = true,
                code = calculated,
                error = null,
                generation = _state.value.generation + 1L,
            )
            return true
    }

    /** 用经过校验的手机时钟重新计算；同一秒窗内的掩码也随时间变化。 */
    @Synchronized
    fun refresh(nowMs: Long = System.currentTimeMillis()): LocalCodeUiState {
        val material = held ?: return _state.value
        val calculated = calculate(material, (nowMs + material.timeDiffMs).coerceAtLeast(0L))
        val current = _state.value
        if (calculated != null) {
            if (calculated != current.code) {
                _state.value = current.copy(code = calculated, error = null)
            }
        } else if (current.error == null || current.code != null) {
            _state.value = current.copy(code = null, error = "本机动态码计算失败")
        }
        return _state.value
    }

    @Synchronized
    fun clear() {
        val old = held
        held = null
        old?.wipe()
        _state.value = LocalCodeUiState(generation = _state.value.generation + 1L)
    }

    @Synchronized
    fun expire() {
        val old = held
        held = null
        old?.wipe()
        _state.value = LocalCodeUiState(
            hasMaterial = false,
            code = null,
            error = "本机密钥已过期，请刷新或重新登录",
            generation = _state.value.generation + 1L,
        )
    }

    private fun calculate(material: Held, timestampMs: Long): LocalCodeView? {
        return try {
            val r = WanxiaoQrTotp.generate(
                dKey = material.dKey,
                eKey = material.eKey,
                snr = material.snr,
                timestampMs = timestampMs,
                diff = material.diff,
            )
            LocalCodeView(
                cQr = r.cQr,
                cToken = r.cToken,
                periodSeconds = r.periodSeconds,
                totalSeconds = r.totalSeconds,
                secOffset = r.secOffset,
                minOffset = r.minOffset,
                calculatedAtMs = r.timestampMs,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeHex(text: String?, exactBytes: Int?): ByteArray {
        val value = text?.trim() ?: throw IllegalArgumentException("missing material")
        require(value.length % 2 == 0 && value.matches(Regex("[0-9a-fA-F]+")))
        val result = ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
        if (exactBytes != null && result.size != exactBytes) {
            result.fill(0)
            throw IllegalArgumentException("wrong material size")
        }
        return result
    }
}
