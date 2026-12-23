package com.ptu.campus

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Course
import com.ptu.campus.data.Exam
import com.ptu.campus.data.FontRepair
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
import com.ptu.campus.util.InstallStats
import com.ptu.campus.ui.Agreement
import com.ptu.campus.widget.Widgets
import com.ptu.campus.wanxiao.qr.WanxiaoAutoManager
import kotlin.concurrent.thread

class PtuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        repository = Repository(this)
        // 匿名安装数上报：自起后台线程、自带 4s 延迟与幂等标记，任何异常内部吞掉，
        // 不参与下面的启动链路。开关见 InstallStats.INSTALL_STATS_ENABLED。
        // 只在已接受现行隐私政策后上报：新装用户先看到协议弹窗，同意后才写本地协议标记，
        // 下一次启动才轮到它。这样「用户知情」永远早于「数据离开设备」。
        if (Agreement.agreedVersion(this) >= Agreement.AGREEMENT_VERSION) {
            runCatching { InstallStats.report(this) }
        }
        // 字体自检：升级后残留的旧内置字体 id、已被删除或损坏的用户字体，都在 UI 首次读取数据前
        // 安全回退到默认字体；只做文件存在 + 文件头检查（不解析字体），不会拖慢冷启动。
        runCatching { FontRepair.run(this, repository) }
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
        // 今日校园：界面会立即读取其状态，初始化仍留在主线程；两个服务恢复只做轻量绑定。
        runCatching { CpdailyManager.init(this) }
        runCatching { CpdailyAutoService.sync(this) }
        // 完美校园：恢复用户本人独立账号的加密会话与可选前台续期
        runCatching { WanxiaoAutoManager.init(this) }
        // 远程配置：同步读一次本地缓存（毫秒级），让首屏直接拿到上一份有效配置；
        // 真正的网络拉取在下面那个后台线程里跑，同一进程只拉一次，失败静默。
        runCatching { com.ptu.campus.remote.RemoteConfigStore.warmUp(this) }
        // 冷启动只保留 UI 首帧必需任务。桌面小组件重绘、本地提醒重排、后台同步调度、
        // 守护服务恢复和整库读取都放到单线程后台顺序执行，避免在 Application.onCreate 阻塞首帧。
        val app = this
        thread(start = true, isDaemon = true, name = "ptu-startup") {
            // 上次进程被系统结束时可能留下「同步中」的记录，开机收敛掉，避免健康中心一直转圈
            runCatching { com.ptu.campus.sync.SyncHealth.clearStaleRunning(app) }
            runCatching { Widgets.updateAll(app) }
            runCatching { ReminderScheduler.rescheduleAll(app) }
            // 自动同步：按设置的间隔（默认 2 小时）周期同步学习通 / 正方教务 / 完美校园；仅在有网且电量不低时跑
            runCatching { SyncScheduler.schedule(app) }
            // 实时同步：用户打开过开关则恢复前台轮询服务
            runCatching { RealtimeSyncService.sync(app) }
            // 已开启自动认证/后台守护的，进程拉起后恢复前台守护（系统限制后台启动时静默失败，回到 App 保存配置即恢复）
            runCatching { CampusNetService.sync(app, repository.load().net) }
            // 远程配置：后台拉一次（不含任何随机参数），拿到后写缓存 + 更新进程内快照。
            // 页面下次重组时自然生效；拉取失败 / 超时 / 404 / 坏 JSON 都静默沿用缓存或默认值。
            runCatching { com.ptu.campus.remote.RemoteConfigStore.fetchOnce(app) }
        }
    }

    companion object {
        lateinit var repository: Repository
    }
}
