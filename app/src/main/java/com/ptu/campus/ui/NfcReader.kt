package com.ptu.campus.ui

import android.app.Activity
import android.content.Context
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.ptu.campus.util.NfcParser
import java.lang.ref.WeakReference

/** 一次 NFC 读卡结果（瞬时状态，不落盘；用户点「写入身份码」后才写入 IdentityInfo）。 */
data class NfcReading(
    val at: Long,
    val type: String,
    val uid: String,
    val tech: String,
    val writable: Boolean,
    val atr: String,
    /** NDEF 文本 / URI 候选，按记录顺序。 */
    val texts: List<String>,
)

/** NFC 硬件状态。 */
enum class NfcHardware { UNKNOWN, READY, DISABLED, UNSUPPORTED }

/**
 * 读取 NFC 标签的 Compose 桥接。
 *
 * 用 ReaderMode（前台调度）：只在本页处于前台且用户打开「开始读卡」时启用，离开页面或关闭开关立即 disable，
 * 不驻留后台、不拦截系统其它 NFC 用途。读卡在 Binder 线程完成 NDEF 解析后切回主线程回调。
 */
object NfcReader {
    internal const val TAG = "PTU_NFC"

    fun hardware(ctx: Context): NfcHardware {
        val adapter = NfcAdapter.getDefaultAdapter(ctx.applicationContext)
            ?: return if (ctx.packageManager.hasSystemFeature("android.hardware.nfc")) NfcHardware.DISABLED else NfcHardware.UNSUPPORTED
        return if (adapter.isEnabled) NfcHardware.READY else NfcHardware.DISABLED
    }

    /** 读取标签：NDEF 候选 + 卡片元数据。阻塞在 Binder 线程，由 ReaderMode 回调线程调用。 */
    fun read(tag: Tag): NfcReading {
        val texts = NfcParser.readNdef(tag)
        return NfcReading(
            at = System.currentTimeMillis(),
            type = NfcParser.describeType(tag),
            uid = NfcParser.uidHex(tag),
            tech = NfcParser.techList(tag).joinToString("/"),
            writable = NfcParser.isWritable(tag),
            atr = runCatching { NfcParser.atrHex(tag) }.getOrDefault(""),
            texts = texts,
        )
    }
}

/**
 * 在 Compose 页面里注册 NFC ReaderMode。
 *
 * @param enabled 是否正在读卡（由页面上的开关控制）
 * @param onReading 读到一张标签后回调（主线程）
 * @param onError 读卡注册失败时回调
 */
@Composable
fun rememberNfcReader(enabled: Boolean, onReading: (NfcReading) -> Unit, onError: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val activity = ctx.findActivity()
    val callbackRef = remember { arrayOfNulls<(NfcReading) -> Unit>(1) }
    callbackRef[0] = onReading
    val errorRef = remember { arrayOfNulls<(String) -> Unit>(1) }
    errorRef[0] = onError

    DisposableEffect(enabled, activity) {
        if (!enabled || activity == null) return@DisposableEffect onDispose { }
        val adapter = NfcAdapter.getDefaultAdapter(activity)
        if (adapter == null) {
            errorRef[0]?.invoke("这台设备没有 NFC 硬件，无法读卡")
            return@DisposableEffect onDispose { }
        }
        if (!adapter.isEnabled) {
            errorRef[0]?.invoke("NFC 已关闭：到系统「设置 → 更多连接 / NFC」打开后回到本页")
            return@DisposableEffect onDispose { }
        }
        val main = Handler(Looper.getMainLooper())
        val act: Activity = activity
        val cb: NfcAdapter.ReaderCallback = NfcAdapter.ReaderCallback { tag ->
            val r = runCatching { NfcReader.read(tag) }.getOrNull() ?: return@ReaderCallback
            Log.i(NfcReader.TAG, "tag type=${r.type} uid=${r.uid} texts=${r.texts.size}")
            main.post { callbackRef[0]?.invoke(r) }
        }
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or
            NfcAdapter.FLAG_READER_NFC_BARCODE
        val opts = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250) }
        val ok = runCatching {
            adapter.enableReaderMode(act, cb, flags, opts)
            true
        }.getOrElse {
            Log.w(NfcReader.TAG, "enableReaderMode failed: ${it.message}")
            false
        }
        if (!ok) errorRef[0]?.invoke("无法启动 NFC 读卡：系统 NFC 服务不可用")
        onDispose {
            runCatching { adapter.disableReaderMode(act) }
        }
    }
}

/** 从 Context 链里找 Activity（Compose 的 LocalContext 可能是 ContextWrapper）。 */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c != null) {
        if (c is Activity) return c
        c = (c as? android.content.ContextWrapper)?.baseContext
    }
    return null
}

/** 硬件状态文案。 */
fun NfcHardware.label(): String = when (this) {
    NfcHardware.READY -> "NFC 已开启，可以读卡"
    NfcHardware.DISABLED -> "系统 NFC 未开启"
    NfcHardware.UNSUPPORTED -> "这台设备没有 NFC 硬件"
    NfcHardware.UNKNOWN -> "NFC 状态未知"
}
