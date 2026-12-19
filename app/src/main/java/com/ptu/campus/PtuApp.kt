package com.ptu.campus

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Course
import com.ptu.campus.data.Exam
import com.ptu.campus.data.HotWaterInfo
import com.ptu.campus.data.IdentityInfo
import com.ptu.campus.data.NetConfig
import com.ptu.campus.data.Parcel
import com.ptu.campus.data.Repository
import com.ptu.campus.net.CampusNetService
import com.ptu.campus.cpdaily.CpdailyAutoService
import com.ptu.campus.cpdaily.CpdailyManager
import com.ptu.campus.reminder.ReminderScheduler
import com.ptu.campus.sync.SyncScheduler
import com.ptu.campus.sync.RealtimeSyncService
import com.ptu.campus.util.CrashLog
import com.ptu.campus.widget.Widgets
import com.ptu.campus.wanxiao.qr.WanxiaoAutoManager

class PtuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        repository = Repository(this)
        // 崩溃日志收集：任何未捕获异常都落盘，用户可随时在「我的 → 诊断」复制反馈
        CrashLog.install(
            this,
            CrashLog.Meta(
                version = BuildConfig.VERSION_NAME,
                device = android.os.Build.BOARD,
                model = android.os.Build.MODEL,
                sdk = android.os.Build.VERSION.SDK_INT.toString(),
                manufacturer = android.os.Build.MANUFACTURER,
            ),
        )
        Widgets.updateAll(this)
        ReminderScheduler.rescheduleAll(this)
        // 自动同步：按设置的间隔（默认 2 小时）周期同步学习通 / 正方教务 / 完美校园；仅在有网且电量不低时跑
        runCatching { SyncScheduler.schedule(this) }
        // 实时同步：用户打开过开关则恢复前台轮询服务
        runCatching { RealtimeSyncService.sync(this) }
        // 已开启自动认证/后台守护的，进程拉起后恢复前台守护（系统限制后台启动时静默失败，回到 App 保存配置即恢复）
        runCatching { CampusNetService.sync(this, repository.load().net) }
        // 今日校园自动查寝：初始化状态存储，并按持久化开关恢复前台调度服务
        runCatching { CpdailyManager.init(this) }
        runCatching { CpdailyAutoService.sync(this) }
        // 完美校园：恢复用户本人独立账号的加密会话与可选前台续期
        runCatching { WanxiaoAutoManager.init(this) }
    }

    companion object {
        lateinit var repository: Repository
    }
}
