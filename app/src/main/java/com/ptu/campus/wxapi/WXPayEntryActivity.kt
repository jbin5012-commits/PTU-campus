package com.ptu.campus.wxapi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.ptu.campus.youxi.YouxiWechatPayBridge
import com.ptu.campus.youxi.YouxiWechatPayLauncher
import com.tencent.mm.opensdk.constants.ConstantsAPI
import com.tencent.mm.opensdk.modelbase.BaseReq
import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler

/**
 * 微信 OpenSDK 的支付结果回调入口：包名与类名必须固定为 `<applicationId>.wxapi.WXPayEntryActivity`，
 * 并在清单里声明 exported。只转发结果给 [YouxiWechatPayBridge]，不在这里改订单状态——
 * 是否已支付仍以悠洗 `/washer/order/state` 的 `payState == 1` 为准。
 */
class WXPayEntryActivity : Activity(), IWXAPIEventHandler {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) {
            finish()
            return
        }
        val api = YouxiWechatPayLauncher.create(this, YouxiWechatPayBridge.pendingAppId)
        val handled = api != null && runCatching { api.handleIntent(intent, this) }.getOrDefault(false)
        if (!handled) finish()
    }

    override fun onReq(req: BaseReq?) {
        // 支付回调只会走 onResp；其他请求不在此处理。
        finish()
    }

    override fun onResp(resp: BaseResp?) {
        if (resp != null && resp.type == ConstantsAPI.COMMAND_PAY_BY_WX) {
            YouxiWechatPayBridge.deliver(resp.errCode, resp.errStr)
        }
        finish()
    }
}
