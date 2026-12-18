package com.ptu.campus.wanxiao.qr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 真机桥接收到官方 App 材料后，经仅签名权限可调用的显式广播送到这里。
 * 不改写官方 App 的存储或身份码设置，不包含日志、提示文本或持久化。
 */
class WanxiaoMaterialReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action != ACTION) return
        when (intent.getStringExtra(EXTRA_EXPIRED)?.trim()?.lowercase()) {
            "true" -> {
                WanxiaoLocalCodeStore.expire()
                return
            }
            "false" -> Unit
            else -> return
        }
        WanxiaoLocalCodeStore.ingestHex(
            dHex = intent.getStringExtra(EXTRA_D),
            eHex = intent.getStringExtra(EXTRA_E),
            snrHex = intent.getStringExtra(EXTRA_SNR),
            diffText = intent.getStringExtra(EXTRA_DIFF),
            timeDiffText = intent.getStringExtra(EXTRA_TIME_DIFF),
        )
    }

    companion object {
        const val ACTION = "com.ptu.campus.action.WANXIAO_MATERIAL"
        const val EXTRA_D = "d"
        const val EXTRA_E = "e"
        const val EXTRA_SNR = "snr"
        const val EXTRA_DIFF = "diff"
        const val EXTRA_TIME_DIFF = "timeDiff"
        const val EXTRA_EXPIRED = "expired"
    }
}
