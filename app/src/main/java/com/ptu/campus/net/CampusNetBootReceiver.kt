package com.ptu.campus.net

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ptu.campus.data.Repository

/**
 * 开机 / 应用更新后恢复校园网守护。
 *
 * 之前只有 [com.ptu.campus.PtuApp.onCreate] 会拉起守护，而 `Application.onCreate` 在用户
 * 主动点开 App 之前根本不会跑：早上开机连上校园网，App 没被点开过，守护也就不存在，
 * 于是「不会自动连接」。这里补上 BOOT_COMPLETED / MY_PACKAGE_REPLACED / USER_UNLOCKED，
 * 并顺带在 Wi-Fi 状态变化时戳一下（Android 8+ 后台启动前台服务受限，失败就静默忽略，
 * 等用户打开 App 时再恢复）。
 */
class CampusNetBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_USER_UNLOCKED,
            "android.net.conn.CONNECTIVITY_CHANGE",
            -> Unit
            else -> return
        }
        val app = context.applicationContext
        runCatching {
            val cfg = Repository(app).load().net
            if (cfg.autoLogin || cfg.backgroundGuard) CampusNetService.start(app)
        }
    }
}
