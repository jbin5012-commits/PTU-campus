package com.ptu.campus.wanxiao.capture

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.ptu.campus.wanxiao.WANXIAO_PKG
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 独立的官方校园码采集器（Android 11+）。
 *
 * 只在完美校园 App 位于前台时，用系统截屏能力读取整屏像素并解出屏幕上的二维码，
 * 将原始文本放进进程内的 [OfficialCampusCodeStore]。不读取控件/窗口文本，不调用
 * 完美校园的登录或业务接口，不保存截图，不写日志，不向任何网络位置发送码值。
 *
 * 用户必须在系统无障碍设置里手动开启本服务；系统/WMS 仍可因安全窗口拒绝截屏。
 */
class WanxiaoCodeCaptureService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var worker: ExecutorService? = null

    @Volatile
    private var destroyed = false

    @Volatile
    private var screenshotInFlight = false

    @Volatile
    private var screenInteractive = true

    private var connected = false
    private var officialVisible = false
    private var receiverRegistered = false

    private val powerManager: PowerManager? by lazy { getSystemService(PowerManager::class.java) }
    private val keyguardManager: KeyguardManager? by lazy { getSystemService(KeyguardManager::class.java) }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (destroyed) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    mainHandler.removeCallbacks(pollTask)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    screenInteractive = powerManager?.isInteractive != false
                    ensureOfficialPolling()
                }
            }
        }
    }

    private val pollTask = object : Runnable {
        override fun run() {
            if (destroyed || !connected || !officialVisible) return
            if (!canCaptureNow()) return
            pollOnce()
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        destroyed = false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            // takeScreenshot 从 Android 11 才提供；低版本只显示说明，不尝试任何兜底采集。
            OfficialCampusCodeStore.onServiceConnected(supported = false)
            return
        }
        connected = true
        screenInteractive = powerManager?.isInteractive != false
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(screenReceiver, filter)
        }
        receiverRegistered = true
        worker = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "wanxiao-code-capture").apply { isDaemon = true }
        }
        OfficialCampusCodeStore.onServiceConnected(supported = true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (destroyed || !connected || event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }
        val pkg = event.packageName?.toString() ?: return
        // 状态栏/通知栏/系统弹窗不改变“官方 App 是否仍在背后”的判断。
        if (pkg == SYSTEM_UI_PACKAGE) return
        if (pkg == WANXIAO_PKG) {
            if (!officialVisible) {
                officialVisible = true
                OfficialCampusCodeStore.onOfficialForeground()
                ensureOfficialPolling()
            }
        } else if (officialVisible) {
            officialVisible = false
            mainHandler.removeCallbacks(pollTask)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        if (destroyed) return
        destroyed = true
        connected = false
        officialVisible = false
        mainHandler.removeCallbacks(pollTask)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        worker?.shutdownNow()
        worker = null
        OfficialCampusCodeStore.onServiceDisconnected()
    }

    private fun ensureOfficialPolling() {
        if (destroyed || !connected || !officialVisible || !canCaptureNow()) return
        mainHandler.removeCallbacks(pollTask)
        mainHandler.post(pollTask)
    }

    private fun canCaptureNow(): Boolean =
        screenInteractive &&
            powerManager?.isInteractive != false &&
            keyguardManager?.isKeyguardLocked != true

    private fun pollOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (screenshotInFlight) return
        val executor = worker ?: return
        screenshotInFlight = true
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    handleScreenshot(screenshot)
                }

                override fun onFailure(errorCode: Int) {
                    val outcome = when (errorCode) {
                        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> OfficialCaptureOutcome.SECURE_WINDOW
                        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> OfficialCaptureOutcome.RATE_LIMITED
                        else -> OfficialCaptureOutcome.ERROR
                    }
                    OfficialCampusCodeStore.onFailure(outcome, errorCode)
                    screenshotInFlight = false
                }
            })
        } catch (_: Exception) {
            OfficialCampusCodeStore.onFailure(OfficialCaptureOutcome.ERROR, null)
            screenshotInFlight = false
        }
    }

    private fun handleScreenshot(screenshot: ScreenshotResult) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        var hardwareBuffer: HardwareBuffer? = null
        var hardwareBitmap: Bitmap? = null
        var softwareBitmap: Bitmap? = null
        try {
            if (destroyed) return
            val buffer = screenshot.hardwareBuffer
            hardwareBuffer = buffer
            val hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
            hardwareBitmap = hardware
            if (hardware == null) {
                OfficialCampusCodeStore.onFailure(OfficialCaptureOutcome.ERROR, null)
                return
            }
            val width = hardware.width
            val height = hardware.height
            if (width <= 0 || height <= 0) {
                OfficialCampusCodeStore.onFailure(OfficialCaptureOutcome.ERROR, null)
                return
            }
            // wrapHardwareBuffer 返回只读硬件位图；画进普通 ARGB 位图后再读取像素供 ZXing 解码。
            val software = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            softwareBitmap = software
            Canvas(software).drawBitmap(hardware, 0f, 0f, null)
            val pixels = IntArray(width * height)
            software.getPixels(pixels, 0, width, 0, 0, width, height)
            val payload = OfficialQrDecoder.decodeArgb(pixels, width, height)
            if (!destroyed) {
                if (payload == null) {
                    OfficialCampusCodeStore.onNoQr()
                } else {
                    // 原样传递二维码文本；有效期由观察时间确定，不在这里拼码或改码。
                    OfficialCampusCodeStore.onQrDecoded(payload, System.currentTimeMillis())
                }
            }
        } catch (_: Exception) {
            if (!destroyed) OfficialCampusCodeStore.onFailure(OfficialCaptureOutcome.ERROR, null)
        } finally {
            runCatching { softwareBitmap?.recycle() }
            runCatching { hardwareBitmap?.recycle() }
            runCatching { hardwareBuffer?.close() }
            screenshotInFlight = false
        }
    }

    private companion object {
        const val POLL_INTERVAL_MS = 1_200L
        const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    }
}
