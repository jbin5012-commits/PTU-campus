package com.ptu.campus.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Backup
import com.ptu.campus.data.Activation
import com.ptu.campus.data.ActivationStore
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import com.ptu.campus.data.Crypto
import com.ptu.campus.data.Exam
import com.ptu.campus.data.FontImportResult
import com.ptu.campus.data.FontImporter
import com.ptu.campus.data.FontStyle
import com.ptu.campus.data.HotWaterInfo
import com.ptu.campus.data.IdentityInfo
import com.ptu.campus.data.NetConfig
import com.ptu.campus.data.Parcel
import com.ptu.campus.data.Repository
import com.ptu.campus.data.UserFont
import com.ptu.campus.data.UserFonts
import com.ptu.campus.data.WanxiaoAuth
import com.ptu.campus.net.CampusNetService
import com.ptu.campus.net.ActivationClient
import com.ptu.campus.net.ChaoxingClient
import com.ptu.campus.net.CloudPayClient
import com.ptu.campus.net.JwClient
import com.ptu.campus.net.JwParser
import com.ptu.campus.net.Kd100Client
import com.ptu.campus.net.ParcelTracker
import com.ptu.campus.net.AnnouncementChecker
import com.ptu.campus.net.RemoteCheckPolicy
import com.ptu.campus.net.UpdateChecker
import com.ptu.campus.net.WanxiaoClient
import com.ptu.campus.net.WanxiaoEnergyClient
import com.ptu.campus.net.WanxiaoEnergyParser
import com.ptu.campus.net.WeatherClient
import com.ptu.campus.net.YktClient
import com.ptu.campus.sync.AutoSync
import com.ptu.campus.sync.RealtimeState
import com.ptu.campus.sync.RealtimeSync
import com.ptu.campus.sync.RealtimeSyncService
import com.ptu.campus.sync.SyncScheduler
import com.ptu.campus.sync.SyncState
import com.ptu.campus.util.CrashLog
import com.ptu.campus.util.TimeUtils
import org.json.JSONObject
import com.ptu.campus.reminder.ReminderScheduler
import com.ptu.campus.widget.Widgets
import com.ptu.campus.wanxiao.qr.WanxiaoAutoManager
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 学习通面板的瞬时状态（不落盘；账号信息落在 AppData）。 */
data class CxPanelState(
    val busy: Boolean = false,
    val stage: String = "",
    val courses: List<ChaoxingClient.CxCourse> = emptyList(),
    val error: String = "",
    val hint: String = "",
)

/** 正方教务面板瞬时状态。 */
data class JwPanelState(
    val busy: Boolean = false,
    val stage: String = "",
    val error: String = "",
    val hint: String = "",
    /** 最近一次空教室查询结果。 */
    val rooms: List<JwParser.JwRoomRow> = emptyList(),
    val roomsLoading: Boolean = false,
    val roomsLabel: String = "",
    val roomsTotal: Int = 0,
)

/** 完美校园智能水电面板的瞬时状态（数据落在 AppData.wanxiaoEnergy）。 */
data class WanxiaoPanelState(
    val busy: Boolean = false,
    val stage: String = "",
    val error: String = "",
    /** 云缴费项目列表（购水/购电/充值等）。 */
    val payProjects: List<com.ptu.campus.net.CloudPayClient.PayProject> = emptyList(),
    /** 最近一次下单结果（含 cashDeskData，用于呼起官方收银台）。 */
    val payOrder: com.ptu.campus.net.CloudPayClient.Order? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)

    var data by mutableStateOf(repo.load())
        private set

    /** 本进程内本地写入的版本号（仅主线程读写）：异步重载落回主线程时，用来丢弃被新写入超越的旧快照。 */
    private var dataRevision = 0L

    var snack by mutableStateOf<String?>(null)
        private set

    var cx by mutableStateOf(CxPanelState())
        private set

    var jw by mutableStateOf(JwPanelState())
        private set

    var wanxiao by mutableStateOf(WanxiaoPanelState())
        private set

    /** 字体导入的忙碌状态：导入期间禁用入口，避免重复点击并发导入。 */
    var fontBusy by mutableStateOf(false)
        private set

    /** 导入进度/阶段文案（复制字节数、解析中…）。 */
    var fontBusyLabel by mutableStateOf("")
        private set

    /** 新手引导是否正在显示：首次启动自动弹一次，之后只能从「我的」重新打开。 */
    var showOnboarding by mutableStateOf(false)
        private set

    /** 首次进入时按本机标记决定是否弹引导；已看过就不打扰。 */
    fun maybeShowOnboarding() {
        val ctx = getApplication<Application>()
        if (!OnboardingState.isDone(ctx)) showOnboarding = true
    }

    /** 关闭引导并记下「已看过」，跳过后不再自动弹出。 */
    fun dismissOnboarding() {
        showOnboarding = false
        OnboardingState.markDone(getApplication())
    }

    /** 「我的」里的重新查看入口。 */
    fun reopenOnboarding() {
        showOnboarding = true
    }

    // ==== 激活码（v1.7.0）====

    private val activationStore = ActivationStore(app)

    /** 本地激活记录：只用于离线放行与展示，是否有效一律以服务器返回为准。 */
    var activationRecord by mutableStateOf(activationStore.record())
        private set

    /** 手动校验中（按钮转圈、禁用输入）。 */
    var activationBusy by mutableStateOf(false)
        private set

    /** 上一次校验给用户的一句话。 */
    var activationMessage by mutableStateOf("")
        private set

    var activationMessageOk by mutableStateOf(false)
        private set

    /** 静默复核中：只防重复，不显示 loading。 */
    private var activationRefreshing = false

    private var lastManualActivationAt = 0L

    private fun nowSec(): Long = System.currentTimeMillis() / 1_000L

    /** 需要显示激活页：本地没有记录，或本地记录已过有效期。 */
    val activationRequired: Boolean
        get() = activationRecord?.activeAt(nowSec()) != true

    /**
     * 启动 / 回到前台调用：本地有效期先放行，满足间隔才后台静默复核一次。
     * 接口不可达（429 / 5xx / 网络失败）时保持现状，不把用户降级。
     * 本地记录已经过期时不再打接口（门禁自己会拦），把过期记录留着只是为了让激活页说明白原因。
     */
    fun refreshActivation() {
        val record = activationRecord ?: return
        if (!record.activeAt(nowSec())) return
        if (activationRefreshing || !activationStore.mayCheckSilently()) return
        activationRefreshing = true
        activationStore.markChecked()
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { ActivationClient.verify(record.code) }.getOrNull()
            withContext(Dispatchers.Main) {
                activationRefreshing = false
                if (result is Activation.Result.Ok) applyVerified(record.code, result.response, silent = true)
            }
        }
    }

    /** 激活页 / 「我的」里提交激活码。连点会本地节流，避免把 40 次/分的配额打满。 */
    fun submitActivationCode(raw: String) {
        val input = raw.trim()
        if (activationBusy) return
        if (input.isEmpty()) {
            activationMessageOk = false
            activationMessage = "请输入激活码"
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastManualActivationAt < Activation.MIN_MANUAL_INTERVAL_MS) {
            activationMessageOk = false
            activationMessage = "操作太频繁，请稍后再试"
            return
        }
        lastManualActivationAt = now
        activationBusy = true
        activationMessage = ""
        activationMessageOk = false
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { ActivationClient.verify(input) }.getOrNull()
                ?: Activation.Result.NetworkError("校验失败")
            withContext(Dispatchers.Main) {
                activationBusy = false
                if (result is Activation.Result.Ok) {
                    applyVerified(input, result.response, silent = false)
                } else {
                    activationMessageOk = false
                    activationMessage = Activation.message(result)
                }
            }
        }
    }

    /** 接口结论落地：valid+active/expiring 保存记录；其它情况撤掉本地记录并给出原因。 */
    private fun applyVerified(input: String, response: Activation.Response, silent: Boolean) {
        var activated = false
        if (response.valid && response.reason.activatable) {
            val record = Activation.recordFrom(input, response, nowSec())
            activationStore.save(record)
            activationRecord = record
            activationMessageOk = true
            activated = true
            if (!silent) {
                activationMessage = Activation.messageFor(response)
            } else if (response.reason == Activation.Reason.EXPIRING) {
                // 静默复核只在快到期时打扰一次。
                snack = Activation.messageFor(response)
            }
        } else {
            activationMessageOk = false
            activationMessage = Activation.messageFor(response)
            if (Activation.shouldDowngrade(activationRecord?.code, input, silent)) {
                activationStore.clear()
                activationRecord = null
            }
        }
        activationResultSeq += 1
        activationResultActivated = activated
    }

    // ==== 今日校园解锁 ====

    /**
     * 今日校园「完整模式」是否已解锁：激活码有效期内为 true，离页不重算。
     * 激活码只负责解锁今日校园模块，其它页面不受影响。
     */
    val cpdailyUnlocked: Boolean
        get() = activationRecord?.activeAt(nowSec()) == true

    /** 每次校验结束自增：对话框据此只消费一次「成功 / 失败」结论，不会被重组反复触发。 */
    var activationResultSeq by mutableIntStateOf(0)
        private set

    var activationResultActivated by mutableStateOf(false)
        private set

    /** 最近一次导入成功、等待用户确认的字体（用于解析后预览）。 */
    var fontPreview by mutableStateOf<UserFont?>(null)
        private set

    /** 图书馆（馆藏检索 + 空间预约）面板；会话 token 独立加密保存，状态不落盘。 */
    val library = LibraryController(app, viewModelScope)

    /** 胖乖生活：短信登录与设备资料只读查询，会话 token 独立加密保存。 */
    val pangguai = PangguaiController(app, viewModelScope)

    /** 悠洗：洗衣机 / 烘干机实时状态只读查询，会话令牌独立加密保存。 */
    val youxi = YouxiController(app, viewModelScope)

    val lib get() = library.library
    val opac get() = library.opac

    /** 手动滑块验证码：自动识别失败时抛给界面展示。 */
    var captcha by mutableStateOf<JwClient.CaptchaChallenge?>(null)
        private set
    /** 每次后台同步结束自增，界面（「我的」自动同步卡片）据此重读 SyncState。 */
    var syncStamp by mutableLongStateOf(0L)
        private set
    private var manualCaptcha: JwClient.ManualCaptcha? = null

    private fun newManual(): JwClient.ManualCaptcha = JwClient.ManualCaptcha().also { m ->
        m.onAsk = { ch ->
            viewModelScope.launch(Dispatchers.Main) { captcha = ch }
        }
        manualCaptcha = m
    }

    /** 界面提交用户滑到的 x 像素。 */
    fun jwSubmitCaptcha(x: Int) {
        captcha = null
        manualCaptcha?.submit(x)
    }

    /** 界面取消手动验证码。 */
    fun jwCancelCaptcha() {
        captcha = null
        manualCaptcha?.cancel()
    }

    fun set(transform: (AppData) -> AppData) {
        val previous = data
        val next = transform(previous)
        // 相同的快照不重复序列化 / 落盘；例如连点同一个主题或重复保存相同设置。
        if (next == previous) return
        val widgetsDirty = widgetsFingerprint(next) != widgetsFingerprint(previous)
        data = next
        dataRevision++
        repo.save(next)
        // 只有课程 / 学期这类小组件真正展示的数据变化才重绘桌面小组件；改头像、昵称、皮肤不再连累它。
        // 位图渲染与 JSON 读取放到 IO 线程，不阻塞当前界面操作。
        if (widgetsDirty) refreshWidgetsAsync()
    }

    /** 小组件重绘是派生展示，不应占用主线程；失败不影响页面数据。 */
    private fun refreshWidgetsAsync() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) { runCatching { Widgets.updateAll(app) } }
    }

    /** 小组件渲染只读取这些字段：课程列表、学期起止与自定义节次时间（时间影响上下课展示）。 */
    private fun widgetsFingerprint(d: AppData): Int =
        listOf(d.courses, d.semesterStart, d.totalWeeks, d.periodTimes).hashCode()

    fun note(msg: String) {
        snack = msg
    }

    fun clearNote() {
        snack = null
    }

    // ---------------- 学习通（超星）真实账号 ----------------

    /**
     * 学习通会话代次：登录 / 退出 / 导入网页会话时 +1。
     *
     * 后台实时同步、进度条与手动同步各自 new 一个 [ChaoxingClient]，异步结果可能乱序回来；
     * 与落盘 Cookie 的代次同源（App 冷启动后从 [ChaoxingClient.loginEpoch] 恢复，进程内不归零）：
     * 只有「发起时代次 == 落盘时代次」才允许写 `chaoxingLoggedIn`，晚到的旧任务不会把
     * 刚登录的状态覆盖成未登录（也不会把刚退出的状态改回已登录）。
     */
    private var cxEpoch = runCatching { ChaoxingClient.open(app).loginEpoch() }.getOrDefault(0L)

    private fun bumpCxEpoch(): Long = (++cxEpoch)

    fun cxLogin(fidRaw: String, userRaw: String, pwdRaw: String) {
        val fid = fidRaw.trim()
        val user = userRaw.trim()
        val pwd = pwdRaw
        if (fid.isBlank() || user.isBlank() || pwd.isBlank()) {
            cx = cx.copy(error = "学校 ID、账号、密码都要填")
            return
        }
        val app = getApplication<Application>()
        // 已有可用会话（例如启动时恢复的 Cookie）就不必再走一次明文登录。
        if (!data.chaoxingLoggedIn) refreshCxSession()
        cx = cx.copy(busy = true, stage = "正在登录学习通…", error = "")
        val epoch = bumpCxEpoch()
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { ChaoxingClient.open(app).login(fid, user, pwd) }
                    .getOrElse { ChaoxingClient.LoginOutcome(false, it.message ?: "网络错误") }
            }
            // 登录期间又点了登录 / 网页导入：本次结果作废（同代次继续）。
            if (epoch != cxEpoch) return@launch
            if (!outcome.ok) {
                cx = cx.copy(busy = false, stage = "", error = outcome.message)
                return@launch
            }
            // 登录成功：校准落盘代次，使旧代次的同步任务（如启动时拉起的那一路）结果被丢弃。
            refreshCxSession()
            set { d ->
                d.copy(
                    chaoxingLoggedIn = true,
                    cxFid = fid,
                    cxUser = user,
                    cxPasswordEnc = Crypto.encrypt(pwd),
                )
            }
            cx = cx.copy(stage = "登录成功，正在同步课程与作业…")
            runSync(app, epoch)
        }
    }

    fun cxSync() {
        if (!data.chaoxingLoggedIn) {
            cx = cx.copy(error = "还没有登录学习通")
            return
        }
        val app = getApplication<Application>()
        cx = cx.copy(busy = true, stage = "正在同步学习通作业与考试…", error = "")
        val epoch = cxEpoch
        viewModelScope.launch { runSync(app, epoch) }
    }

    fun cxLogout() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { ChaoxingClient.open(app).logout() }
                refreshCxSession()
            }
        }
        markHealthLoggedOut(com.ptu.campus.sync.SyncModule.CX)
        cx = CxPanelState()
        set { d ->
            d.copy(
                chaoxingLoggedIn = false,
                cxPasswordEnc = "",
                cxLastSync = 0L,
                cxCourseCount = 0,
                assignments = d.assignments.filterNot { it.source == "学习通" && it.id.startsWith("cx") },
            )
        }
        rescheduleReminders()
    }

    /** 网页模式登录成功后调用：把 WebView 的会话 Cookie 交给手机接口客户端。 */
    fun cxImportWebSession(cookieHeader: String) {
        val app = getApplication<Application>()
        if (cookieHeader.isBlank()) {
            cx = cx.copy(error = "网页页面上还没有登录态，请先在学习通官方页面完成登录")
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { ChaoxingClient.open(app).importCookieHeader(cookieHeader) }
            }
            refreshCxSession()
            // 网页会话同样要落盘登录态：Cookie 进 jar 之后立刻标记已登录，否则下次重启 / 换页又回到未登录。
            val has = runCatching { ChaoxingClient.open(app).hasCookies() }.getOrDefault(false)
            if (has) {
                set { d -> d.copy(chaoxingLoggedIn = true) }
                cx = cx.copy(error = "", hint = "已接管网页登录会话，会话已保存在本机")
                runSync(app)
            } else {
                cx = cx.copy(error = "网页登录态导入失败，请在学习通页面重新登录一次")
            }
        }
    }

    /**
     * 用落盘代次校准内存代次：登录 / 退出 / 导入网页会话都会让 [ChaoxingClient.loginEpoch] +1，
     * 这里只「追平或超过」，不回落，保证任何异步任务都能用 `epoch != cxEpoch` 判断自己是否过时。
     */
    @Synchronized
    private fun refreshCxSession() {
        val disk = runCatching { ChaoxingClient.open(getApplication()).loginEpoch() }.getOrDefault(0L)
        if (disk > cxEpoch) cxEpoch = disk
    }

    /** 只读课程列表，登录后用于展示课程名；失败不影响已登录状态。 */
    fun cxLoadCourses() {
        if (!data.chaoxingLoggedIn) return
        val app = getApplication<Application>()
        val epoch = cxEpoch
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { ChaoxingClient.open(app).courses() }.getOrDefault(emptyList())
            }
            if (epoch != cxEpoch) return@launch
            cx = cx.copy(courses = list)
            if (list.isNotEmpty()) set { d -> d.copy(cxCourseCount = list.size) }
        }
    }

    private suspend fun runSync(app: Application, epoch: Long = cxEpoch, allowRelogin: Boolean = true) {
        val client = withContext(Dispatchers.IO) { ChaoxingClient.open(app) }
        var outcome = withContext(Dispatchers.IO) {
            runCatching { client.sync() }
                .getOrElse {
                    ChaoxingClient.SyncOutcome(
                        ok = false, assignments = emptyList(), exams = emptyList(),
                        courses = emptyList(), errors = listOf(it.message ?: "网络错误"),
                        syncedAt = System.currentTimeMillis(),
                    )
                }
        }
        // 会话过期兜底：本机存了账号密码就自动重登一次，再同步；网页模式导入的会话没有密码，跳过。
        if (!outcome.ok && outcome.sessionExpired && allowRelogin) {
            val d = data
            val pwd = Crypto.decrypt(d.cxPasswordEnc)
            if (d.cxFid.isNotBlank() && d.cxUser.isNotBlank() && pwd.isNotBlank()) {
                cx = cx.copy(busy = true, stage = "会话已过期，正在重新登录…")
                val relogin = withContext(Dispatchers.IO) {
                    runCatching { client.login(d.cxFid, d.cxUser, pwd) }
                        .getOrElse { ChaoxingClient.LoginOutcome(false, it.message ?: "网络错误") }
                }
                if (relogin.ok) {
                    // 重登成功：会话换了代，本次收尾按新代次继续落盘。
                    bumpCxEpoch()
                    outcome = withContext(Dispatchers.IO) {
                        runCatching { client.sync() }
                            .getOrElse {
                                ChaoxingClient.SyncOutcome(
                                    ok = false, assignments = emptyList(), exams = emptyList(),
                                    courses = emptyList(), errors = listOf(it.message ?: "网络错误"),
                                    syncedAt = System.currentTimeMillis(),
                                )
                            }
                    }
                } else {
                    outcome = outcome.copy(errors = listOf(relogin.message))
                }
            }
        }
        // 期间发生过登录 / 退出 / 导入网页会话：本次结果已过时，直接丢弃，绝不改登录态。
        if (epoch != cxEpoch) return
        if (!outcome.ok) {
            val msg = outcome.errors.firstOrNull() ?: "同步失败"
            if (outcome.sessionExpired) {
                // 只有服务端明确说会话失效才登出本地登录态。
                cx = cx.copy(busy = false, stage = "", error = msg, hint = "需要重新登录学习通后才能继续同步")
                set { d -> d.copy(chaoxingLoggedIn = false) }
                markHealthLoggedOut(com.ptu.campus.sync.SyncModule.CX)
            } else {
                // 暂时不可用（断网 / 超时 / 5xx / 解析异常）：保留本地会话，给可重试提示。
                cx = cx.copy(
                    busy = false, stage = "", error = msg,
                    hint = "本地登录状态已保留，网络恢复后点「同步作业 / 考试」即可重试",
                )
            }
            return
        }
        val modelAssignments = outcome.assignments.map {
            Assignment(
                id = it.id, subject = it.subject, title = it.title, dueAt = it.dueAt,
                source = "学习通", submitted = it.submitted,
            )
        }
        val modelExams = outcome.exams.map { e ->
            val start = Date(e.startAt)
            val end = Date(if (e.endAt > 0) e.endAt else e.startAt)
            Exam(
                id = e.id,
                name = e.name,
                date = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(start),
                start = SimpleDateFormat("HH:mm", Locale.CHINA).format(start),
                end = SimpleDateFormat("HH:mm", Locale.CHINA).format(end),
                room = e.room,
                method = "超星考试",
                source = "学习通",
            )
        }
        set { d ->
            val keptAssignments = d.assignments.filterNot { it.source == "学习通" && it.id.startsWith("cx") }
            val merged = (modelAssignments + keptAssignments).distinctBy { it.subject + "|" + it.title }
            d.copy(
                chaoxingLoggedIn = true,
                assignments = merged,
                exams = (d.exams.filterNot { it.id.startsWith("cxe") } + modelExams)
                    .distinctBy { it.name + "|" + it.date + "|" + it.start },
                cxLastSync = outcome.syncedAt,
                cxCourseCount = outcome.courses.size,
            )
        }
        cx = CxPanelState(
            busy = false,
            courses = outcome.courses,
            error = outcome.errors.firstOrNull().orEmpty(),
            hint = if (outcome.errors.isNotEmpty()) "部分课程读取失败，已同步其余课程" else "",
        )
        rescheduleReminders()
        val pending = modelAssignments.count { !it.submitted }
        note("学习通同步完成：${outcome.courses.size} 门课程，待做 $pending 项 / 已交 ${modelAssignments.size - pending} 项 · 耗时 ${client.lastElapsedMs}ms（详情取 ${client.lastDetailFetched} / 缓存命中 ${client.lastDetailCached}）")
    }

    fun setTheme(mode: String) {
        set { it.copy(themeMode = mode) }
        refreshNotificationTheme()
    }

    fun setUiStyle(id: String) {
        set { it.copy(uiStyle = id) }
        refreshNotificationTheme()
    }

    /**
     * 切换界面字体；只影响本应用排版，不改系统字体设置。
     * 旧版随包字体 id、未知 id、已被删除的用户字体都会安全回退到默认字体。
     */
    fun setFontStyle(id: String) {
        val next = FontStyle.normalize(id, data.userFonts)
        if (next == data.fontStyle) return
        set { it.copy(fontStyle = next) }
    }

    fun dismissFontPreview() {
        fontPreview = null
    }

    /** 用户字体占用的私有目录体积（展示用）。 */
    fun userFontBytes(): Long {
        val app = getApplication<Application>()
        return UserFonts.totalBytes(app, data.userFonts)
    }

    /**
     * 通过系统文件选择器（SAF）导入字体：复制到私有目录 → 真实解析 → 中文覆盖检查 → 自动切换。
     * 全程在 IO 线程，失败只提示原因，不动现有字体与设置。
     */
    fun importUserFont(uri: Uri) {
        if (fontBusy) return
        val app = getApplication<Application>()
        val existing = data.userFonts
        fontBusy = true
        fontBusyLabel = "正在读取字体…"
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                FontImporter.import(app, uri, existing) { copied ->
                    fontBusyLabel = "正在复制字体… ${copied / 1024} KB"
                }
            }.getOrElse { FontImportResult.Failure("导入失败：${it.javaClass.simpleName}") }
            withContext(Dispatchers.Main) {
                fontBusy = false
                fontBusyLabel = ""
                when (result) {
                    is FontImportResult.Success -> {
                        val font = result.font
                        set { d ->
                            if (d.userFonts.any { it.id == font.id }) d
                            else d.copy(userFonts = d.userFonts + font)
                        }
                        fontPreview = font
                        note("已导入「${font.label}」，确认预览后可切换使用")
                    }
                    is FontImportResult.Failure -> note(result.reason)
                }
            }
        }
    }

    /** 预览确认：把刚刚导入的字体设为当前界面字体。 */
    fun useFontPreview() {
        val font = fontPreview ?: return
        setFontStyle(font.styleId)
        fontPreview = null
        note("界面字体已切换为${font.label}")
    }

    /** 删除已导入字体：先让设置不再引用它（正在使用则切回默认），再删磁盘文件。 */
    fun deleteUserFont(rawId: String) {
        val font = data.userFonts.firstOrNull { it.id == rawId } ?: return
        set { d ->
            d.copy(
                fontStyle = if (d.fontStyle == font.styleId) FontCatalog.DEFAULT else d.fontStyle,
                userFonts = d.userFonts.filterNot { it.id == rawId },
            )
        }
        if (fontPreview?.id == rawId) fontPreview = null
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) { runCatching { UserFonts.delete(app, font) } }
        note("已删除字体「${font.label}」，界面已切回默认字体")
    }

    /** 主题 / 深浅切换后，让正在展示的常驻通知（实时同步、校园网守护）立即按新主题重绘。 */
    private fun refreshNotificationTheme() {
        val app = getApplication<Application>()
        runCatching { com.ptu.campus.sync.RealtimeSyncService.refreshTheme(app) }
        runCatching { com.ptu.campus.net.CampusNetService.refreshTheme(app) }
    }
    fun setNickname(name: String) = set { it.copy(nickname = name.trim().ifBlank { "PTUer" }.take(20)) }
    fun setAvatarUri(uri: String) = set { it.copy(avatarUri = uri) }
    fun setWallpaperUri(uri: String) = set { it.copy(wallpaperUri = uri) }
    fun setWallpaperPreset(id: String) = set { it.copy(wallpaperPreset = id) }
    /** 壁纸薄纱强度：-1f 回到按皮肤/暗色自动计算的默认值，0f..1f 为手动覆盖。 */
    fun setWallpaperScrim(v: Float) = set { it.copy(wallpaperScrim = if (v < 0f) -1f else v.coerceIn(0f, 1f)) }

    /** 身份卡背景图（相册图片 URI，空则恢复内置波浪图）。 */
    fun setIdCardImageUri(uri: String) {
        val previous = data.idCardImageUri
        set { it.copy(idCardImageUri = uri) }
        if (previous != uri) deleteGeneratedIdCardCrop(getApplication(), previous)
    }
    /** 身份卡压暗强度 0f..1f：越高白字越清楚，越低越能看清背景图。 */
    fun setIdCardScrim(v: Float) = set { it.copy(idCardScrim = v.coerceIn(0f, 1f)) }
    /** 身份卡背景图显示方式：crop 铺满 / fit 完整显示。 */
    fun setIdCardFit(fit: String) = set { it.copy(idCardFit = if (fit == "fit") "fit" else "crop") }

    // ---------------- 正方教务（智慧莆院 SSO + WebVPN） ----------------

    /** 登录教务并立即同步课表与考试。 */
    fun jwLogin(userRaw: String, pwdRaw: String) {
        val user = userRaw.trim(); val pwd = pwdRaw
        if (user.isBlank() || pwd.isBlank()) { jw = jw.copy(error = "学号和智慧莆院密码都要填"); return }
        val app = getApplication<Application>()
        captcha = null
        jw = jw.copy(busy = true, stage = "正在登录智慧莆院 → WebVPN → 教务…", error = "", hint = "")
        viewModelScope.launch {
            val client = withContext(Dispatchers.IO) { JwClient.open(app) }
            val manual = newManual()
            val outcome = withContext(Dispatchers.IO) {
                runCatching { client.login(user, pwd, manual) }.getOrElse { JwClient.Outcome(false, it.message ?: "网络错误") }
            }
            captcha = null
            if (!outcome.ok) { jw = jw.copy(busy = false, stage = "", error = outcome.message); return@launch }
            set { d -> d.copy(jwLoggedIn = true, jwUser = user, jwPasswordEnc = Crypto.encrypt(pwd)) }
            runJwSync(app, allowRelogin = false)
        }
    }

    /** 手动同步：课表 + 考试。会话失效时用本机保存的账号密码自动重登一次。 */
    fun jwSync() {
        if (!data.jwLoggedIn) { jw = jw.copy(error = "还没有登录教务系统"); return }
        val app = getApplication<Application>()
        jw = jw.copy(busy = true, stage = "正在同步教务课表与考试…", error = "")
        viewModelScope.launch { runJwSync(app, allowRelogin = true) }
    }

    fun jwLogout() {
        val app = getApplication<Application>()
        viewModelScope.launch { withContext(Dispatchers.IO) { runCatching { JwClient.open(app).logout() } } }
        markHealthLoggedOut(com.ptu.campus.sync.SyncModule.JW)
        jw = JwPanelState()
        set { d ->
            d.copy(
                jwLoggedIn = false, jwPasswordEnc = "", jwLastSync = 0L,
                jwPracticeCount = 0, jwPracticeNames = emptyList(),
                courses = d.courses.filterNot { it.source == JW_SOURCE },
                exams = d.exams.filterNot { it.id.startsWith("jw") },
            )
        }
        rescheduleReminders()
    }

    private suspend fun runJwSync(app: Application, allowRelogin: Boolean) {
        val client = withContext(Dispatchers.IO) { JwClient.open(app) }
        var attempt = withContext(Dispatchers.IO) { syncJwOnce(client) }
        if (!attempt.ok && allowRelogin) {
            val d = data; val pwd = Crypto.decrypt(d.jwPasswordEnc)
            if (d.jwUser.isNotBlank() && pwd.isNotBlank()) {
                jw = jw.copy(stage = "教务会话已过期，正在重新登录…")
                val manual = newManual()
                val relogin = withContext(Dispatchers.IO) {
                    runCatching { client.login(d.jwUser, pwd, manual) }.getOrElse { JwClient.Outcome(false, it.message ?: "网络错误") }
                }
                captcha = null
                if (relogin.ok) attempt = withContext(Dispatchers.IO) { syncJwOnce(client) }
                else { jw = jw.copy(busy = false, stage = "", error = relogin.message); return }
            }
        }
        if (!attempt.ok) { jw = jw.copy(busy = false, stage = "", error = attempt.message); return }
        val rows = attempt.rows
        val practice = attempt.practice
        val now = System.currentTimeMillis()
        set { d ->
            val keep = d.courses.filterNot { it.source == JW_SOURCE }
            val imported = rows.mapIndexed { i, r ->
                Course(
                    id = "jw$now" + "_$i", name = r.name, teacher = r.teacher, room = r.room,
                    weekday = r.weekday, startPeriod = r.startPeriod, endPeriod = r.endPeriod,
                    weekStart = r.weekStart, weekEnd = r.weekEnd, parity = r.parity,
                    source = JW_SOURCE, colorIndex = (r.name.hashCode() and 0x7fffffff) % 10,
                )
            }
            val merged = (keep + imported).distinctBy { it.name + "|" + it.weekday + "|" + it.startPeriod + "|" + it.weekStart + "|" + it.weekEnd + "|" + it.parity }
            val keptExams = d.exams.filterNot { it.id.startsWith("jw") }
            val jwExams = attempt.exams.mapIndexed { i, e ->
                Exam(id = "jw${now}_$i", name = e.name, date = e.date, start = e.start, end = e.end, room = e.room, seat = e.seat, method = e.method, teacher = e.teacher, campus = e.campus.ifBlank { d.campus }, source = "教务")
            }
            d.copy(
                courses = merged,
                exams = (keptExams + jwExams).distinctBy { it.name + "|" + it.date + "|" + it.start },
                jwLoggedIn = true, jwLastSync = now,
                jwXnm = attempt.xnm, jwXqm = attempt.xqm,
                jwStudentName = attempt.studentName, jwClassInfo = attempt.classInfo,
                jwPracticeCount = practice.size,
                jwPracticeNames = practice.map { it.name + " · " + it.weeks + if (it.teacher.isNotBlank()) " · " + it.teacher else "" },
            )
        }
        rescheduleReminders()
        jw = jw.copy(
            busy = false, stage = "", error = "",
            hint = if (attempt.dropped > 0) "有 ${attempt.dropped} 条课表记录的周次无法用单双周表达，已跳过" else "",
        )
        val extra = if (practice.isNotEmpty()) "，另有 ${practice.size} 门实践/网络课（无固定节次）" else ""
        note("教务同步完成：${rows.size} 个课表条目，${attempt.exams.size} 场考试$extra")
    }

    private data class JwAttempt(
        val ok: Boolean, val message: String = "", val rows: List<JwParser.JwCourseRow> = emptyList(),
        val practice: List<JwParser.JwPracticeRow> = emptyList(), val exams: List<JwParser.JwExamRow> = emptyList(),
        val dropped: Int = 0, val xnm: String = "", val xqm: String = "", val studentName: String = "", val classInfo: String = "",
    )

    /** 教务一次同步：先试当前学年学期（优先与 App 的学期名一致），空课表再试其它学期。 */
    private fun syncJwOnce(client: JwClient): JwAttempt {
        return try {
            val options = JwParser.termOptions()
            // 优先按 App 当前学期名匹配
            val preferred = options.firstOrNull { data.semesterName.contains(it.third.substringBefore(" ")) && data.semesterName.contains(it.third.substringAfter(" ")) }
            val ordered = (listOfNotNull(preferred) + options).distinct()
            var chosen: Triple<String, String, String>? = null
            var kbJson = ""; var examJson = ""; var courseRes = JwParser.ParseResult<JwParser.JwCourseRow>(emptyList(), 0)
            for (t in ordered.take(3)) {
                val raw = client.timetable(t.first, t.second)
                val res = JwParser.parseCourses(raw)
                if (res.rows.isNotEmpty()) {
                    chosen = t; kbJson = raw; courseRes = res
                    examJson = runCatching { client.exams(t.first, t.second) }.getOrDefault("")
                    break
                }
            }
            if (chosen == null) chosen = ordered.first()
            val xs = runCatching { JSONObject(kbJson).optJSONObject("xsxx") }.getOrNull()
            val exams = JwParser.parseExams(examJson)
            val practice = JwParser.parsePractice(kbJson)
            JwAttempt(
                ok = true, rows = courseRes.rows, practice = practice, exams = exams, dropped = courseRes.dropped,
                xnm = chosen.first, xqm = chosen.second,
                studentName = xs?.optString("XM").orEmpty(),
                classInfo = listOf(xs?.optString("BJMC").orEmpty(), xs?.optString("ZYMC").orEmpty(), xs?.optString("XNMC").orEmpty(), xs?.optString("XQMMC").orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
            )
        } catch (e: Exception) {
            JwAttempt(false, e.message ?: "教务同步失败")
        }
    }

    /** 教务真实空教室查询：校区 → 学年学期 → 周次 → 星期 → 节次。 */
    fun jwQueryRooms(campus: String, week: Int, weekday: Int, periods: Set<Int>) {
        if (!data.jwLoggedIn) return
        val app = getApplication<Application>()
        val xnm = data.jwXnm.ifBlank { JwParser.termOptions().first().first }
        val xqm = data.jwXqm.ifBlank { JwParser.termOptions().first().second }
        val xqh = if (campus.contains("学园")) JwClient.XQH_XUEYUAN else JwClient.XQH_ZIXIAO
        val label = "$campus · 第${week}周 周${TimeUtils.WEEKDAY_CN.getOrElse(weekday - 1) { "" }} · " + periods.sorted().joinToString(",") { "第${it}节" }
        jw = jw.copy(roomsLoading = true, rooms = emptyList(), roomsTotal = 0, roomsLabel = label, error = "")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { JwParser.parseRooms(JwClient.open(app).rooms(xqh, xnm, xqm, week, weekday, periods)) }
            }
            val rows = result.getOrNull()
            if (rows == null) {
                jw = jw.copy(roomsLoading = false, rooms = emptyList(), roomsTotal = 0, error = "空教室查询失败：" + (result.exceptionOrNull()?.message ?: "会话可能已过期，请重新登录教务"))
            } else {
                jw = jw.copy(roomsLoading = false, rooms = rows, roomsTotal = rows.size, error = "")
                note("空教室查询完成：$label 共 ${rows.size} 间")
            }
        }
    }

    companion object { const val JW_SOURCE = "正方教务" }

    // ---------------- 自动同步（后台 JobScheduler + 前台立即同步） ----------------

    var syncingAll by mutableStateOf(false)
        private set
    /** 手动刷新去抖：4 秒内的重复点击直接忽略，避免同一数据源被并发请求。 */
    private val MANUAL_SYNC_DEBOUNCE_MS = 4_000L
    private var lastManualSyncAt = 0L
    /** 短时间多次数据变更只跑最后一次提醒重排。 */
    private var reminderJob: Job? = null

    /** 立即在后台线程跑一次全量同步（学习通 / 教务 / 完美校园），完成后从磁盘重载数据。 */
    fun backgroundSyncNow(silent: Boolean = false) {
        if (syncingAll) return
        // 手动刷新不受后台退避影响，但要挡住短时间连点造成的重复请求
        val now = System.currentTimeMillis()
        if (now - lastManualSyncAt < MANUAL_SYNC_DEBOUNCE_MS) {
            if (!silent) note("刚刚已经刷新过，请稍候再试")
            return
        }
        lastManualSyncAt = now
        syncingAll = true
        val app = getApplication<Application>()
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) { runCatching { AutoSync.runAll(app, force = true) }.getOrElse { emptyList() } }
                val rev = dataRevision
                val loaded = withContext(Dispatchers.IO) { repo.load() }
                if (rev != dataRevision) return@launch
                val changed = widgetsFingerprint(loaded) != widgetsFingerprint(data)
                data = loaded
                if (changed) refreshWidgetsAsync()
                syncStamp = System.currentTimeMillis()
                val done = res.filter { it.message != "未登录，跳过" && it.message != "未绑定水电账号，跳过" }
                if (!silent && done.isNotEmpty()) {
                    note(done.joinToString("；") { "${it.source} ${if (it.ok) "✓" else "✗"} ${it.message}" })
                }
            } finally {
                syncingAll = false
            }
        }
    }

    fun setAutoSyncEnabled(on: Boolean) {
        SyncScheduler.setEnabled(getApplication(), on)
        if (on) backgroundSyncNow(silent = true)
    }

    fun setAutoSyncInterval(hours: Int) = SyncScheduler.setIntervalHours(getApplication(), hours)

    // ---------------- 实时同步（前台服务按源轮询） ----------------

    fun setRealtimeSyncEnabled(on: Boolean) {
        val app = getApplication<Application>()
        RealtimeSync.setEnabled(app, on)
        if (on) {
            // 立即在后台线程跑一轮全量，避免等第一个周期
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { AutoSync.runAll(app) } }
                val rev = dataRevision
                val loaded = withContext(Dispatchers.IO) { repo.load() }
                if (rev != dataRevision) return@launch
                val changed = widgetsFingerprint(loaded) != widgetsFingerprint(data)
                data = loaded
                if (changed) refreshWidgetsAsync()
                syncStamp = System.currentTimeMillis()
                note("实时同步已开启：学习通 / 教务 / 水电 / 快递按周期自动刷新")
            }
        } else {
            note("实时同步已关闭，恢复后台定时同步（每 ${SyncScheduler.intervalHours(app)} 小时）")
        }
    }

    fun setRealtimeIntervalSec(sec: Int) {
        RealtimeSync.setIntervalSec(getApplication(), sec)
        syncStamp = System.currentTimeMillis()
    }

    /** 实时服务写盘后回调：ViewModel 重载数据让界面立刻刷新。 */
    private val realtimeListener: () -> Unit = {
        viewModelScope.launch(Dispatchers.Main) {
            // JSON 解析放到 IO 线程，避免每轮实时同步在主线程上解析整库造成掉帧。
            val rev = dataRevision
            val loaded = withContext(Dispatchers.IO) { repo.load() }
            if (rev != dataRevision) return@launch
            val old = data
            data = loaded
            if (widgetsFingerprint(data) != widgetsFingerprint(old)) {
                refreshWidgetsAsync()
            }
            syncStamp = System.currentTimeMillis()
        }
    }

    init {
        RealtimeState.addListener(realtimeListener)
        // 冷启动：Cookie 已落盘就不该再显示「未登录」。先本地恢复，再后台向服务端校验一次。
        restoreCxSessionOnStart()
    }

    /**
     * 启动时的学习通会话恢复。
     *
     * 之前完全没有这一步：`chaoxingLoggedIn` 只由登录成功的登录 —— 只要登录时那次落盘没成功
     * （或者用户是在网页模式里登录的），重启后界面一律显示未登录，而 Cookie 其实还在。
     *
     * 顺序固定为「先恢复、后校验」：
     *  1. 读持久化 Cookie；有 Cookie 就先把登录态恢复成已登录（不等网络）；
     *  2. 再起一个后台协程做三态校验，只有服务端**明确**回到 passport2 登录页才置为未登录；
     *     网络错误 / 超时 / 5xx 一律保持已登录（否则一断网就"自动退出"）。
     */
    private fun restoreCxSessionOnStart() {
        val app = getApplication<Application>()
        refreshCxSession()
        val hasCookies = runCatching { ChaoxingClient.open(app).hasCookies() }.getOrDefault(false)
        if (!hasCookies) return
        val stamp = data.cxLastSync
        if (!data.chaoxingLoggedIn) set { d -> d.copy(chaoxingLoggedIn = true) }
        val epoch = cxEpoch
        viewModelScope.launch {
            val check = withContext(Dispatchers.IO) {
                runCatching { ChaoxingClient.open(app).checkSession() }
                    .getOrDefault(ChaoxingClient.SessionCheck.UNKNOWN)
            }
            if (epoch != cxEpoch) return@launch
            // 启动校验期间如果已经完成过一次同步（有新数据），以那次结果为准。
            if (data.cxLastSync != stamp) return@launch
            if (check.isExpired) {
                set { d -> d.copy(chaoxingLoggedIn = false) }
                markHealthLoggedOut(com.ptu.campus.sync.SyncModule.CX)
            }
            // OK / UNKNOWN 都保持本地恢复出来的登录态（UNKNOWN = 暂时不可用，保留会话、不清 Cookie）。
            if (data.chaoxingLoggedIn && cx.courses.isEmpty()) cxLoadCourses()
        }
    }

    override fun onCleared() {
        pangguai.onCleared()
        youxi.onCleared()
        library.onCleared()
        RealtimeState.removeListener(realtimeListener)
        super.onCleared()
    }

    // ---------------- 快递100 账号（手机号 + 短信验证码） ----------------

    /** 拉取图形验证码图片字节（发短信前必须先过图形码）。 */
    suspend fun kdFetchCaptcha(phone: String): Kd100Client.KdResult<ByteArray> = withContext(Dispatchers.IO) {
        runCatching { Kd100Client.fetchCaptcha(getApplication(), phone) }
            .getOrElse { Kd100Client.KdResult(false, message = it.message ?: it.javaClass.simpleName) }
    }

    suspend fun kdSendSms(phone: String, validcode: String): Kd100Client.KdResult<String> = withContext(Dispatchers.IO) {
        runCatching { Kd100Client.sendSms(getApplication(), phone, validcode) }
            .getOrElse { Kd100Client.KdResult(false, message = it.message ?: it.javaClass.simpleName) }
    }

    suspend fun kdLogin(phone: String, code: String): Kd100Client.KdResult<String> = withContext(Dispatchers.IO) {
        runCatching { Kd100Client.loginBySms(getApplication(), phone, code) }
            .getOrElse { Kd100Client.KdResult(false, message = it.message ?: it.javaClass.simpleName) }
    }

    fun kdLoggedIn(): Boolean = Kd100Client.isLoggedIn(getApplication())

    fun kdLogout() {
        Kd100Client.logout(getApplication())
        syncStamp = System.currentTimeMillis()
        note("已退出快递100 账号")
    }

    /**
     * 同步快递100 账号下的全平台包裹：拉 myquerylist → 合并进 parcels → 对新增/在途的逐个查最新轨迹。
     * 返回摘要文本；失败时 note 错误。
     */
    fun kdSyncAccount() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val listRes = Kd100Client.syncList(app)
                    if (!listRes.ok) return@runCatching "快递100：${listRes.message}"
                    val items = listRes.value.orEmpty()
                    var added = 0
                    var changed = 0
                    var failed = 0
                    var mergedList: List<Parcel> = data.parcels
                    val m = Kd100Client.mergeAccount(mergedList, items)
                    mergedList = m.first
                    added = m.second
                    // 对所有在途/新包裹查轨迹（并行度 4，避免一次性打爆接口）
                    val targets = mergedList.filter { it.tracking.length >= 8 && (it.status == "TRANSIT" || it.status == "DELIVERING" || it.status == "PICKUP") }
                    val results = java.util.Collections.synchronizedList(ArrayList<Pair<String, ParcelTracker.TrackResult>>())
                    val executor = java.util.concurrent.Executors.newFixedThreadPool(4)
                    try {
                        val futures = targets.map { p ->
                            executor.submit {
                                val r = runCatching { ParcelTracker.query(p.tracking, "", "") }.getOrNull()
                                if (r != null) results.add(p.tracking to r)
                            }
                        }
                        futures.forEach { runCatching { it.get(25, java.util.concurrent.TimeUnit.SECONDS) } }
                    } finally {
                        executor.shutdownNow()
                    }
                    for ((num, r) in results) {
                        if (!r.ok) { failed++; continue }
                        val before = mergedList.firstOrNull { it.tracking.equals(num, true) }
                        val hint = before?.platform?.ifBlank { r.carrierName } ?: r.carrierName
                        val merged2 = ParcelTracker.merge(mergedList, r, hint)
                        // 保留账号列表带出的平台名与取件码；驿站占位名换成真实轨迹解析出的驿站
                        mergedList = merged2.map { item ->
                            if (!item.tracking.equals(num, true) || before == null) item
                            else item.copy(
                                platform = before.platform.ifBlank { item.platform },
                                pickupCode = before.pickupCode.ifBlank { item.pickupCode },
                                station = if (before.station.isBlank() || before.station == "待轨迹确认" || before.station == "未知驿站 / 待确认") item.station else before.station,
                            )
                        }
                        val after = mergedList.firstOrNull { it.tracking.equals(num, true) }
                        if (after != null && before?.status != after.status) changed++
                    }
                    set { d -> d.copy(parcels = mergedList) }
                    "快递100 已同步：账号 ${items.size} 件（新增 $added）· 轨迹 ${results.size} 件（状态变化 $changed）" + if (failed > 0) " · $failed 件查询失败" else ""
                }.getOrElse { "快递100 同步失败：${it.message ?: it.javaClass.simpleName}" }
            }
            syncStamp = System.currentTimeMillis()
            note(msg)
        }
    }

    /** 打开 App 时静默补一次：距上次同步超过 15 分钟才跑，避免每次切前台都打接口。 */
    fun foregroundAutoSync() {
        val app = getApplication<Application>()
        if (RealtimeSync.isEnabled(app)) return
        if (!SyncScheduler.isEnabled(app)) return
        val last = SyncState.lastRun(app)
        if (System.currentTimeMillis() - last < 15 * 60_000L) return
        backgroundSyncNow(silent = true)
    }

    fun addCourse(course: Course) = set { d ->
        d.copy(courses = d.courses + course.copy(id = "u" + System.currentTimeMillis()))
    }

    fun removeCourse(id: String) = set { d -> d.copy(courses = d.courses.filterNot { it.id == id }) }

    fun addCourses(list: List<Course>, replaceSource: String? = null) = set { d ->
        val base = if (replaceSource != null) d.courses.filterNot { it.source == replaceSource } else d.courses
        fun key(c: Course) = listOf(c.name, c.weekday, c.startPeriod, c.endPeriod, c.weeksLabel(), c.parity, c.source, c.labProject).joinToString("|")
        val existing = base.map { key(it) }.toHashSet()
        val added = list.filterNot { existing.contains(key(it)) }
            .mapIndexed { i, c -> c.copy(id = "i" + System.currentTimeMillis() + "_" + i) }
        d.copy(courses = base + added)
    }

    fun setAssignments(list: List<Assignment>) {
        set { d -> d.copy(assignments = list) }
        rescheduleReminders()
    }

    /** 学习通页面采集结果：替换上一次采集的条目，保留用户自己手动添加的条目。 */
    fun mergeChaoxingAssignments(list: List<Assignment>) {
        set { d ->
            val kept = d.assignments.filterNot { it.source == "学习通" && it.id.startsWith("cx") }
            val titles = kept.map { it.title }.toHashSet()
            val added = list.filterNot { it.title in titles }
                .mapIndexed { i, a -> a.copy(id = "cx" + System.currentTimeMillis() + "_" + i) }
            d.copy(assignments = added + kept)
        }
        rescheduleReminders()
    }

    fun toggleSubmitted(id: String) {
        set { d ->
            d.copy(assignments = d.assignments.map { if (it.id == id) it.copy(submitted = !it.submitted) else it })
        }
        rescheduleReminders()
    }

    /**
     * 合并用户导入的外部平台待办（智慧树等）。只替换同来源、id 以 ext 开头的旧导入条目，
     * 保留手动/学习通数据与已勾选的完成状态；随后重排截止提醒。
     */
    fun importExternalTodos(result: com.ptu.campus.util.ExternalTodoImporter.Result) {
        val stamp = System.currentTimeMillis()
        set { d ->
            val oldPending = d.assignments.filter { it.source == result.source && it.id.startsWith("ext") }
            val doneKeys = oldPending.filter { it.submitted }.map { it.subject + "|" + it.title }.toHashSet()
            val keptAssignments = d.assignments.filterNot { it.source == result.source && it.id.startsWith("ext") }
            val newAssignments = result.assignments.mapIndexed { i, a ->
                a.copy(id = "ext" + stamp + "_" + i, submitted = a.submitted || (a.subject + "|" + a.title) in doneKeys)
            }
            val newAssignmentKeys = newAssignments.map { it.subject + "|" + it.title }.toHashSet()
            val deduped = keptAssignments.filterNot { it.source == result.source && (it.subject + "|" + it.title) in newAssignmentKeys }
            val keptExams = d.exams.filterNot { it.source == result.source && it.id.startsWith("ext") }
            val newExams = result.exams.mapIndexed { i, e -> e.copy(id = "ext" + stamp + "_e" + i) }
            d.copy(assignments = deduped + newAssignments, exams = keptExams + newExams)
        }
        rescheduleReminders()
        note("已导入「${result.source}」${result.assignments.size} 项作业、${result.exams.size} 场考试")
    }

    /**
     * 合并智慧树学生端 WebView 读到的待办。
     *
     * 与 [importExternalTodos] 的区别：这里按 id 前缀 `zhs` 覆盖同来源旧条目（页面每次读到的就是全量），
     * 并保留用户已勾选的完成状态。只处理作业与考试，不动课表。
     */
    fun mergeZhihuishuItems(assignments: List<Assignment>, exams: List<Exam>) {
        set { d ->
            val oldSubmitted = d.assignments.filter { it.id.startsWith("zhs") && it.submitted }
                .associateBy { it.id.substringBefore('_') + "|" + it.title }
            val keptA = d.assignments.filterNot { it.id.startsWith("zhs") }
            val mergedA = assignments.map { a ->
                a.copy(submitted = oldSubmitted.containsKey(a.id + "|" + a.title))
            }
            val keptE = d.exams.filterNot { it.id.startsWith("zhs") && it.id.endsWith("e") }
            d.copy(assignments = keptA + mergedA, exams = keptE + exams)
        }
        rescheduleReminders()
        note("已读取智慧树 ${assignments.size} 项作业、${exams.size} 场考试")
    }

    fun addAssignment(a: Assignment) {
        set { d -> d.copy(assignments = d.assignments + a.copy(id = "a" + System.currentTimeMillis())) }
        rescheduleReminders()
    }

    fun removeAssignment(id: String) {
        set { d -> d.copy(assignments = d.assignments.filterNot { it.id == id }) }
        rescheduleReminders()
    }

    fun setExams(list: List<Exam>) {
        set { d -> d.copy(exams = list) }
        rescheduleReminders()
    }

    fun setParcels(list: List<Parcel>) = set { d -> d.copy(parcels = list) }

    fun addParcel(p: Parcel) = set { d -> d.copy(parcels = listOf(p) + d.parcels) }

    fun removeParcel(id: String) = set { d -> d.copy(parcels = d.parcels.filterNot { it.id == id }) }

    // ---------------- 快递物流查询（快递100 公共接口，自动判到达） ----------------

    /** 单号查询结果面板状态：查询中 / 结果 / 错误 / 自动识别到的公司候选。 */
    data class TrackPanel(
        val busy: Boolean = false,
        val number: String = "",
        val company: String = "",
        val result: ParcelTracker.TrackResult? = null,
        val carriers: List<ParcelTracker.Carrier> = emptyList(),
        val error: String = "",
    )

    var track by mutableStateOf(TrackPanel())
        private set

    /**
     * 按单号查询物流：company 为空先 autoComNum 自动识别快递公司，再拉轨迹。
     * 成功后把结果合并进包裹列表（同单号更新；新单号插入），并按最新轨迹判定 PICKUP / SIGNED / TRANSIT。
     * phone 为收件人手机后四位（顺丰必填）。
     */
    fun trackParcel(numberRaw: String, company: String = "", phone: String = "") {
        val number = numberRaw.trim()
        if (number.length < 8) {
            track = TrackPanel(error = "单号长度不足（至少 8 位）")
            return
        }
        if (track.busy) return
        track = TrackPanel(busy = true, number = number, company = company)
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val candidates = if (company.isBlank()) ParcelTracker.detect(number) else listOf(ParcelTracker.Carrier(company, ParcelTracker.nameOf(company)))
                    var r = ParcelTracker.query(number, company, phone)
                    // 自动识别的第一家公司查不到轨迹时，依次试其余候选公司
                    if (!r.ok && company.isBlank() && candidates.size > 1) {
                        for (c in candidates.drop(1)) {
                            val r2 = ParcelTracker.query(number, c.code, phone)
                            if (r2.ok) { r = r2; break }
                        }
                    }
                    candidates to r
                }.getOrElse { emptyList<ParcelTracker.Carrier>() to ParcelTracker.TrackResult(false, number = number, message = it.message ?: it.javaClass.simpleName) }
            }
            val (cands, r) = res
            if (r.ok) {
                set { d -> d.copy(parcels = ParcelTracker.merge(d.parcels, r, r.carrierName.ifBlank { "单号查询" })) }
                track = TrackPanel(busy = false, number = r.number, company = r.carrierCode, result = r, carriers = cands)
                val label = when (r.status) { "PICKUP" -> "已到达驿站，待取件"; "SIGNED" -> "已签收"; "TRANSIT" -> "运输中"; "DELIVERING" -> "派件中"; "PROBLEM" -> "派送异常"; else -> r.status }
                note("${r.carrierName} ${r.number.takeLast(4)}：$label")
            } else {
                track = TrackPanel(busy = false, number = number, company = company, carriers = cands, error = r.message.ifBlank { "查询失败" })
            }
        }
    }

    fun clearTrack() { track = TrackPanel() }

    /** 手动重新按指定公司查（公司选择芯片 / 顺丰填手机后四位后调用）。 */
    fun trackParcelAs(number: String, company: String, phone: String = "") {
        if (track.busy) return
        trackParcel(number, company, phone)
    }

    fun setNet(cfg: NetConfig) {
        set { d -> d.copy(net = cfg) }
        // 保存后立即生效：autoLogin / backgroundGuard 任一开启即启动前台守护，否则停止
        CampusNetService.sync(getApplication(), cfg)
    }

    fun setIdentity(info: IdentityInfo) = set { d -> d.copy(identity = info) }

    fun setChaoxingLoggedIn(v: Boolean) = set { d -> d.copy(chaoxingLoggedIn = v) }
    fun setJwLoggedIn(v: Boolean) = set { d -> d.copy(jwLoggedIn = v) }
    fun setJwPortalUrl(url: String) = set { d -> d.copy(jwPortalUrl = url.trim()) }
    fun setWanxiaoLoggedIn(v: Boolean, account: String = "") = set { d ->
        d.copy(wanxiaoLoggedIn = v, wanxiaoAccount = if (account.isNotBlank()) account else d.wanxiaoAccount)
    }

    /** 保存完美校园真实登录态：token 来自 exchangeSecretkey + loginnew/短信登录的 session。 */
    fun setWanxiaoAuth(auth: WanxiaoAuth) = set { d ->
        d.copy(
            wanxiaoAuth = auth,
            wanxiaoLoggedIn = auth.isValid,
            wanxiaoAccount = if (auth.phone.isNotBlank()) auth.phone else d.wanxiaoAccount,
        )
    }

    fun clearWanxiaoAuth() = set { d ->
        d.copy(wanxiaoAuth = WanxiaoAuth(), wanxiaoLoggedIn = false, wanxiaoEnergy = com.ptu.campus.data.WanxiaoEnergy())
    }.also { markHealthLoggedOut(com.ptu.campus.sync.SyncModule.WX) }

    /** 登录态失效 / 主动退出时，把同步健康中心的该模块收敛为「未登录」（保留历史成功时间）。 */
    private fun markHealthLoggedOut(moduleId: String) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { com.ptu.campus.sync.SyncHealth.markLoggedOut(app, moduleId) }
        }
    }

    fun setHotWater(info: HotWaterInfo) = set { d -> d.copy(hotWater = info) }

    // ---------------- 完美校园 · 智能水电（真实读数/账单） ----------------

    /** 独立账号的会话只在内存/Keystore 中；ViewModel 不复制、不落盘。 */
    private fun wanxiaoSession(): String? = WanxiaoAutoManager.currentSession()

    /** 水电/一卡通账户号：优先用独立账号档案，其次用上次成功同步缓存的卡号。 */
    private fun wanxiaoOutId(raw: String = ""): String =
        raw.trim().ifBlank { WanxiaoAutoManager.currentOutId() }
            .ifBlank { data.wanxiaoAuth.accountId.trim() }

    /**
     * 用独立短信登录会话拉取智能水电真实数据：绑定房间 → 电/水读数 → 充值记录 → 近两月日用量。
     * outId 优先取登录档案；首次可手动传入并会被安全档案记住。
     */
    fun wanxiaoSyncEnergy(outIdRaw: String = "") {
        val token = wanxiaoSession().orEmpty()
        if (token.isBlank()) {
            wanxiao = WanxiaoPanelState(busy = false, error = "先在上方用本人手机号独立登录，再同步水电")
            return
        }
        val outId = wanxiaoOutId(outIdRaw)
        if (outId.isBlank()) {
            wanxiao = WanxiaoPanelState(busy = false, error = "独立账号缺少校园卡账户号，请填写水电账户")
            return
        }
        if (wanxiao.busy) return
        wanxiao = wanxiao.copy(busy = true, error = "", stage = "正在授权智能水电…")
        viewModelScope.launch {
            val now = java.util.Calendar.getInstance()
            val nowMonth = "%04d-%02d".format(now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH) + 1)
            val prev = (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.MONTH, -1) }
            val prevMonth = "%04d-%02d".format(prev.get(java.util.Calendar.YEAR), prev.get(java.util.Calendar.MONTH) + 1)
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    // 带缓存的 H5 会话 + 并发 SWAE：授权只做一次，其余请求并行
                    WanxiaoEnergyClient.syncCached(token, outId, nowMonth, prevMonth, stamp)
                }.getOrElse { WanxiaoClient.Result(false, message = it.message ?: it.javaClass.simpleName) }
            }
            if (res.ok && res.value != null) {
                val energy = res.value!!
                WanxiaoAutoManager.rememberOutId(outId)
                set { d ->
                    d.copy(
                        wanxiaoEnergy = energy,
                        wanxiaoAuth = d.wanxiaoAuth.copy(accountId = outId),
                        wanxiaoAccount = outId,
                        wanxiaoLoggedIn = true,
                    )
                }
                wanxiao = WanxiaoPanelState(busy = false, error = "", stage = "")
                val e = energy.meter(0); val w = energy.meter(1)
                note("智能水电已更新：电余 ${e?.odd ?: 0.0} kWh / 水余 ${w?.odd ?: 0.0} t · 耗时 ${WanxiaoEnergyClient.lastElapsedMs}ms" + if (WanxiaoEnergyClient.lastSessionReused) "（复用会话）" else "")
            } else {
                wanxiao = WanxiaoPanelState(busy = false, error = res.message.ifBlank { "同步失败" }, stage = "")
            }
        }
    }

    fun wanxiaoClearEnergy() = set { d -> d.copy(wanxiaoEnergy = com.ptu.campus.data.WanxiaoEnergy()) }

    /** 查某月某类（0 电 / 1 水）的逐日用量，写入缓存供界面展开。 */
    fun wanxiaoLoadUseMonth(kind: Int, month: String) {
        val d0 = data
        val token = wanxiaoSession().orEmpty()
        val outId = wanxiaoOutId()
        val room = d0.wanxiaoEnergy.roomVerify
        if (token.isBlank() || outId.isBlank() || room.isBlank()) return
        if (wanxiao.busy) return
        wanxiao = wanxiao.copy(busy = true, error = "", stage = "正在查询 ${month} 日用量…")
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    // 复用缓存会话（10 分钟），不再每次展开月份都重新 authorize
                    WanxiaoEnergyClient.useMonthCached(token, outId, room, kind, month)
                }.getOrElse { WanxiaoClient.Result(false, message = it.message ?: it.javaClass.simpleName) }
            }
            if (res.ok && res.value != null) {
                val u = res.value!!
                set { d ->
                    val rest = d.wanxiaoEnergy.useMonths.filterNot { it.kind == kind && it.month == month }
                    d.copy(wanxiaoEnergy = d.wanxiaoEnergy.copy(useMonths = (listOf(u) + rest).take(12)))
                }
                wanxiao = WanxiaoPanelState(busy = false, error = "", stage = "")
            } else {
                wanxiao = WanxiaoPanelState(busy = false, error = res.message.ifBlank { "查询失败" }, stage = "")
            }
        }
    }

    /** 云缴费：拉取当前完美校园账号的可用缴费项目（购水/购电/充值等）。 */
    fun wanxiaoPayProjects() {
        val token = wanxiaoSession().orEmpty()
        if (token.isBlank()) {
            wanxiao = WanxiaoPanelState(busy = false, error = "先在上方用本人手机号独立登录，再拉缴费项目")
            return
        }
        if (wanxiao.busy) return
        wanxiao = wanxiao.copy(busy = true, error = "", stage = "正在拉取缴费项目…")
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { CloudPayClient.payProjects(token) }
                    .getOrElse { WanxiaoClient.Result(false, message = it.message ?: it.javaClass.simpleName) }
            }
            if (res.ok && res.value != null) {
                wanxiao = wanxiao.copy(busy = false, stage = "", error = "", payProjects = res.value!!)
                note("已拉取 ${res.value!!.size} 个缴费项目")
            } else {
                wanxiao = wanxiao.copy(busy = false, error = res.message.ifBlank { "拉取缴费项目失败" }, stage = "")
            }
        }
    }

    /**
     * 云缴费下单：选择缴费项目 + 金额 → 下单 → 返回 cashDeskData，界面据此呼起官方收银台完成真实付款。
     * 购水/购电用房间号（roomVerify）作为缴费账户，类型 0；通用缴费用学号/工号，类型 1。
     */
    suspend fun wanxiaoCreateOrder(
        projectId: String,
        amountYuan: Double,
        thirdAccount: String,
        thirdAccountType: String,
        thirdAccountName: String,
    ): com.ptu.campus.net.CloudPayClient.Order? {
        val token = wanxiaoSession().orEmpty()
        if (token.isBlank()) {
            wanxiao = WanxiaoPanelState(busy = false, error = "先在上方用本人手机号独立登录")
            return null
        }
        if (wanxiao.busy) return null
        var project: com.ptu.campus.net.CloudPayClient.PayProject? = null
        for (p in wanxiao.payProjects) if (p.id == projectId) { project = p; break }
        val interurl = project?.interurl?.ifBlank { "substituted_pay" } ?: "substituted_pay"
        wanxiao = wanxiao.copy(busy = true, error = "", stage = "正在下单…")
        val res = runCatching {
            withContext(Dispatchers.IO) {
                CloudPayClient.createOrder(
                    token = token,
                    projectId = projectId,
                    subPayProId = project?.subPayProId ?: "",
                    interurl = interurl,
                    thirdAccount = thirdAccount,
                    thirdAccountType = thirdAccountType,
                    thirdAccountName = thirdAccountName,
                    amountYuan = amountYuan,
                )
            }
        }.getOrElse { WanxiaoClient.Result(false, message = it.message ?: it.javaClass.simpleName) }
        if (res.ok && res.value != null) {
            val order = res.value!!
            wanxiao = wanxiao.copy(busy = false, stage = "", error = "", payOrder = order)
            note("下单成功：${order.orderName} ¥${order.orderAmt.removePrefix("-")}，正在呼起收银台")
            return order
        }
        wanxiao = wanxiao.copy(busy = false, error = res.message.ifBlank { "下单失败" }, stage = "")
        return null
    }

    fun setCampus(campus: String) = set { d -> d.copy(campus = campus) }

    fun setPeriodTimes(list: List<String>) = set { d -> d.copy(periodTimes = list.filter { it.isNotBlank() }) }

    fun setSemester(start: String, weeks: Int, name: String) = set { d ->
        d.copy(semesterStart = start, totalWeeks = weeks, semesterName = name)
    }

    // ---------------- 成绩查询（正方教务 N305005） ----------------

    /** 拉取当前学期成绩并写入本地缓存；失败时保留上次成绩。 */
    fun jwLoadGrades(xnm: String = "", xqm: String = "") {
        if (!data.jwLoggedIn) { note("还没有登录教务系统"); return }
        if (jw.busy) return
        val app = getApplication<Application>()
        val d0 = data
        val selected = JwParser.termOptions().firstOrNull { it.first == xnm && it.second == xqm }
        val termXnm = selected?.first ?: d0.jwXnm.ifBlank { JwParser.termOptions().first().first }
        val termXqm = selected?.second ?: d0.jwXqm.ifBlank { JwParser.termOptions().first().second }
        jw = jw.copy(busy = true, stage = "正在查询成绩…", error = "", hint = "")
        viewModelScope.launch {
            val res: Pair<JwParser.ParseResult<JwParser.JwGradeRow>, String> = withContext(Dispatchers.IO) {
                runCatching {
                    val client = JwClient.open(app)
                    var raw = client.grades(termXnm, termXqm)
                    var parsed = JwParser.parseGrades(raw)
                    if (parsed.rows.isEmpty()) {
                        // 会话可能过期：用本机保存的账号密码重登一次再查
                        val pwd = Crypto.decrypt(d0.jwPasswordEnc)
                        if (d0.jwUser.isNotBlank() && pwd.isNotBlank()) {
                            val relogin = client.login(d0.jwUser, pwd)
                            if (relogin.ok) {
                                raw = client.grades(termXnm, termXqm)
                                parsed = JwParser.parseGrades(raw)
                            }
                        }
                    }
                    parsed to ""
                }.getOrElse { JwParser.ParseResult<JwParser.JwGradeRow>(emptyList(), 0) to (it.message ?: "成绩查询失败") }
            }
            val rows = res.first.rows
            if (rows.isEmpty()) {
                // Single-cache policy: an empty result replaces the cache with an explicitly tagged
                // empty result for the requested term, never leaving another term's grades visible.
                if (GradeCachePolicy.shouldReplaceOnEmptyResponse(res.second.isNotBlank())) set { d -> d.copy(
                    grades = emptyList(), gradesUpdatedAt = System.currentTimeMillis(),
                    gradesTerm = "", gradesXnm = termXnm, gradesXqm = termXqm,
                ) }
                jw = jw.copy(busy = false, stage = "", error = res.second.ifBlank { "本学期暂无成绩，或成绩尚未公布" })
                return@launch
            }
            val grades = rows.map {
                com.ptu.campus.data.Grade(
                    id = it.id, name = it.name, code = it.code, credit = it.credit, score = it.score,
                    gpa = it.gpa, category = it.category, nature = it.nature, term = it.term, examType = it.examType,
                )
            }
            set { d -> d.copy(
                grades = grades,
                gradesUpdatedAt = System.currentTimeMillis(),
                gradesTerm = grades.firstOrNull()?.term.orEmpty(),
                gradesXnm = termXnm,
                gradesXqm = termXqm,
            ) }
            jw = jw.copy(busy = false, stage = "", error = "", hint = "成绩已更新：共 ${grades.size} 门")
            note("成绩查询完成：${grades.size} 门课程")
        }
    }

    /** 清空本地成绩缓存（不影响教务系统数据）。 */
    fun clearGrades() = set { d -> d.copy(
        grades = emptyList(), gradesUpdatedAt = 0L, gradesTerm = "", gradesXnm = "", gradesXqm = "",
    ) }

    // ---------------- 一卡通（完美校园 YKT 接口，只读） ----------------

    var yktBusy by mutableStateOf(false)
        private set
    var yktError by mutableStateOf("")
        private set

    /** 同步一卡通余额与近期消费流水；未登录完美校园时提示。 */
    fun yktSync() {
        val token = wanxiaoSession().orEmpty()
        if (token.isBlank()) { yktError = "先在完美校园页用本人手机号独立登录，再同步一卡通"; return }
        if (yktBusy) return
        yktBusy = true
        yktError = ""
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { YktClient.account(token) }.getOrElse { WanxiaoClient.Result(false, message = it.message ?: it.javaClass.simpleName) }
            }
            val acc = res.value
            if (res.ok && acc != null) {
                set { d ->
                    d.copy(
                        ykt = com.ptu.campus.data.YktAccount(
                            card = com.ptu.campus.data.YktCard(
                                mainFare = acc.card.mainFare, subsidyFare = acc.card.subsidyFare,
                                outId = acc.card.outId, dpCode = acc.card.dpCode, status = acc.card.status,
                                holder = acc.card.holder, school = acc.card.school,
                            ),
                            trades = acc.trades.map {
                                com.ptu.campus.data.YktTrade(
                                    id = it.id, time = it.time, name = it.name, amount = it.amount,
                                    income = it.income, channel = it.channel, balanceAfter = it.balanceAfter, remark = it.remark,
                                )
                            },
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                }
                yktBusy = false
                note("一卡通已更新：余额 ¥${"%.2f".format(acc.card.total)}，${acc.trades.size} 笔流水")
            } else {
                yktBusy = false
                yktError = res.message.ifBlank { "一卡通查询失败" }
            }
        }
    }

    // ---------------- 首页天气（Open-Meteo） ----------------

    var weatherBusy by mutableStateOf(false)
        private set

    /** 刷新天气；失败静默保留旧缓存（界面不弹错误，只在卡片上标注离线时间）。 */
    private var lastWeatherAttempt = 0L
    fun refreshWeather(automatic: Boolean = false) {
        val now = System.currentTimeMillis()
        if (automatic && (now - (data.weather?.updatedAt ?: 0L) in 0L until 900_000L ||
                now - lastWeatherAttempt in 0L until 60_000L)) return
        if (weatherBusy) return
        lastWeatherAttempt = now
        weatherBusy = true
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { WeatherClient.fetch() }.getOrNull() }
            weatherBusy = false
            val v = res?.value ?: return@launch
            set { d ->
                d.copy(
                    weather = com.ptu.campus.data.WeatherNow(
                        temp = v.temp, feelsLike = v.feelsLike, humidity = v.humidity, windKph = v.windKph,
                        code = v.code, isDay = v.isDay, high = v.high, low = v.low,
                        days = v.days.map { com.ptu.campus.data.WeatherDay(it.date, it.code, it.high, it.low) },
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    // ---------------- 第二课堂（wx.cezone.cn，只读） ----------------

    /**
     * 同步编排器按需创建：只有真的打开过第二课堂才会建线程池，
     * 冷启动不会被这个模块拖慢。
     */
    private var scSync: com.ptu.campus.net.SecondClassSync? = null

    private fun secondClassSync(): com.ptu.campus.net.SecondClassSync =
        scSync ?: com.ptu.campus.net.SecondClassSync(getApplication()).also { scSync = it }

    private val scStore by lazy { com.ptu.campus.net.SecondClassSessionStore(getApplication()) }

    /** 是否正在同步（页面禁用刷新按钮、显示转圈）。 */
    var scBusy by mutableStateOf(false)
        private set

    /** 是否已经拿到会话（Authorization 或 Cookie 至少有一个）。 */
    var scHasSession by mutableStateOf(false)
        private set

    /** 正在拉详情的活动 id；空串表示没有。 */
    var scDetailBusy by mutableStateOf("")
        private set

    /** 最近一次「载入更多」/ 换筛选的失败原因（页面顶部横幅用）。 */
    var scNotice by mutableStateOf("")
        private set

    /** 启动时同步一次会话标记，避免首帧误显示「未登录」。 */
    fun refreshSecondClassSessionFlag() {
        scHasSession = scStore.hasAuth() || scStore.cookieHeader().isNotBlank()
    }

    /**
     * 全量刷新第二课堂。
     *
     * @param silent 自动刷新时为 true：失败不弹提示条，只写进快照的 `error`。
     */
    fun syncSecondClass(silent: Boolean = false) {
        if (scBusy) return
        refreshSecondClassSessionFlag()
        val sync = secondClassSync()
        val cached = data.secondClass
        if (!sync.canSync(cached)) {
            scBusy = false
            if (!silent) note("还没有第二课堂会话：请点「登录」在官方页面授权一次")
            return
        }
        scBusy = true
        scNotice = ""
        viewModelScope.launch {
            val merged = withContext(Dispatchers.IO) {
                runCatching { sync.refresh(cached) }.getOrElse { e ->
                    cached.copy(error = "同步失败：${e.message ?: e.javaClass.simpleName}")
                }
            }
            scBusy = false
            set { d -> d.copy(secondClass = merged) }
            // 会话被服务端明确拒绝：清掉本地凭据，界面立刻变成「需要重新登录」。
            if (merged.sessionValid == false) {
                sync.signOut()
                scHasSession = false
            }
            if (!silent) {
                when {
                    merged.error.isNotBlank() -> note(merged.error)
                    merged.synced -> note("第二课堂已刷新")
                }
            }
        }
    }

    /**
     * 冷启动 / 进入页面时的「按需刷新」：数据 5 分钟内不重复打接口，
     * 已经解锁过就直接同步，没解锁就什么都不做（页面自己显示登录引导）。
     */
    fun syncSecondClassIfStale() {
        refreshSecondClassSessionFlag()
        if (!scHasSession) return
        val now = System.currentTimeMillis()
        val fresh = now - data.secondClass.updatedAt in 0L until 5 * 60_000L
        if (data.secondClass.synced && fresh) return
        syncSecondClass(silent = data.secondClass.synced)
    }

    /** 活动列表翻页：追加到已有列表尾部。 */
    fun secondClassLoadMore(page: Int) {
        if (scBusy) return
        val cached = data.secondClass
        val sync = secondClassSync()
        scBusy = true
        scNotice = ""
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                runCatching { sync.loadMore(cached, page) }.getOrElse { cached }
            }
            scBusy = false
            set { d -> d.copy(secondClass = next) }
            if (!next.error.isNullOrBlank()) scNotice = next.error
        }
    }

    /**
     * 活动列表换筛选条件（学期 / 分类 / 报名状态 / 排序）：重置到第 1 页。
     * 空串表示「全部」，与官方 H5 一致——不选就不带该参数。
     */
    fun secondClassQuery(
        termId: String = "",
        bigCateId: String = "",
        smallCateId: String = "",
        signUpState: String = "",
        orderBy: Int = 0,
        type: Int = -1,
    ) {
        if (scBusy) return
        val cached = data.secondClass
        val sync = secondClassSync()
        scBusy = true
        scNotice = ""
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    sync.activities(
                        cached,
                        page = 1,
                        termId = termId,
                        bigCateId = bigCateId,
                        smallCateId = smallCateId,
                        signUpState = signUpState,
                        orderBy = orderBy,
                        type = type,
                    )
                }.getOrNull()
            }
            scBusy = false
            if (res == null || !res.ok || res.value == null) {
                scNotice = res?.message?.ifBlank { null } ?: "查询失败"
                if (res?.unauthorized == true) {
                    secondClassSignOut()
                }
                return@launch
            }
            val (list, hasMore) = res.value
            set { d ->
                d.copy(
                    secondClass = d.secondClass.copy(
                        activities = list,
                        hasMore = hasMore,
                        termId = termId,
                        schoolYearId = if (termId.isBlank()) d.secondClass.schoolYearId else termId,
                        error = "",
                    ),
                )
            }
        }
    }

    /** 拉一条活动详情并写回列表里对应的那一行。 */
    fun secondClassDetail(activityId: String) {
        if (scDetailBusy.isNotBlank() || activityId.isBlank()) return
        val cached = data.secondClass
        val sync = secondClassSync()
        scDetailBusy = activityId
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { sync.detail(cached, activityId) }.getOrNull()
            }
            scDetailBusy = ""
            val act = res?.value
            if (res?.ok != true || act == null) {
                scNotice = res?.message?.ifBlank { null } ?: "活动详情加载失败"
                return@launch
            }
            set { d ->
                d.copy(
                    secondClass = d.secondClass.copy(
                        activities = d.secondClass.activities.map { if (it.id == activityId) act else it },
                    ),
                )
            }
        }
    }

    /** 换排行分类（`activityCateId` 为空 = 全部）。 */
    fun secondClassRank(cateId: String) {
        val cached = data.secondClass
        val sync = secondClassSync()
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { sync.rank(cached, cateId) }.getOrNull() }
            val rows = res?.value
            if (res?.ok != true || rows == null) {
                scNotice = res?.message?.ifBlank { null } ?: "排行榜加载失败"
                return@launch
            }
            set { d -> d.copy(secondClass = d.secondClass.copy(rank = rows)) }
        }
    }

    /** 换学年重算学分分项。 */
    fun secondClassCreditYear(yearId: String) {
        val cached = data.secondClass
        val sync = secondClassSync()
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { sync.creditStats(cached, yearId) }.getOrNull() }
            val rows = res?.value
            if (res?.ok != true || rows == null) {
                scNotice = res?.message?.ifBlank { null } ?: "学分分项加载失败"
                return@launch
            }
            set { d -> d.copy(secondClass = d.secondClass.copy(creditStats = rows, schoolYearId = yearId)) }
        }
    }

    /**
     * WebView 拦到官方请求时回传：Authorization 与 Cookie 都存下来，
     * 顺手把路径里的学生 id / 学校 id 认出来（省得用户手填）。
     */
    fun captureSecondClassSession(authorization: String, cookie: String) {
        val before = scStore.hasAuth()
        secondClassSync().captureSession(authorization, cookie)
        refreshSecondClassSessionFlag()
        // 第一次拿到凭据：立刻同步一次，用户从登录页返回就能看到数据。
        if (!before && scHasSession) syncSecondClass(silent = true)
    }

    /** 从网页 URL / 接口路径里认出学生 id 与学校 id。 */
    fun captureSecondClassIdentity(studentUserId: String, schoolId: String) {
        secondClassSync().captureIdentity(studentUserId, schoolId)
        refreshSecondClassSessionFlag()
    }

    /** 手动粘贴 Authorization（WebView 拦不到时的兜底通道）。 */
    fun importSecondClassAuth(raw: String): Boolean {
        val parts = com.ptu.campus.net.SecondClassAuth.parse(raw) ?: return false
        scStore.saveAuth(parts)
        refreshSecondClassSessionFlag()
        syncSecondClass(silent = true)
        return true
    }

    /** 第二课堂原生登录是否正在进行（登录页禁用按钮）。 */
    var scLoginBusy by mutableStateOf(false)
        private set

    /**
     * 微信网页授权换到的身份，等学生补齐「学号 + 身份证后六位」后再 bind。
     *
     * 官方 H5 是「先授权拿 openId，再在登录表单里填学号」，这里同序：
     * WebView 回跳拿到 `code` → [loginSecondClassWithWechatCode] 换 openId →
     * 界面据此提示「已授权，请填写学号」，再走 [loginSecondClassBind]。
     */
    var scWechat by mutableStateOf<com.ptu.campus.net.SecondClassWechatOauth.WechatUser?>(null)
        private set

    /** 微信授权成功后取回的真实 openId；没授权过返回空串。 */
    fun secondClassWechatOpenId(): String = scStore.openId()

    /**
     * 上次已完成微信授权（openId 已落盘）但还没绑定：回到登录页时恢复「已授权」状态。
     * 微信昵称/头像当时没有持久化，这里只恢复 openId，界面据此不再要求重新授权。
     */
    fun restoreSecondClassWechat() {
        val openId = scStore.openId()
        if (openId.isNotBlank() && com.ptu.campus.net.SecondClassWebSession.looksLikeOpenId(openId)) {
            scWechat = com.ptu.campus.net.SecondClassWechatOauth.WechatUser(openId = openId)
        }
    }

    /**
     * 用微信授权回跳地址里的 `code` 换 openId 与头像。
     *
     * 这是官方 H5 的 `getToken`：`POST /basic/wechat/{appid}/greet {appid, code}`。
     * 服务端持 AppSecret 完成 code → openId，客户端不需要 AppSecret。
     * 成功后 openId 立刻落盘（后续 bind 与重登都要用），并保存微信昵称/头像供界面显示。
     */
    fun loginSecondClassWithWechatCode(code: String, onResult: (String?) -> Unit) {
        if (scLoginBusy) return
        scLoginBusy = true
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { com.ptu.campus.net.SecondClassLoginClient().exchangeWechatCode(code) }
                    .getOrElse { e ->
                        com.ptu.campus.net.SecondClassLoginClient.Outcome(
                            false,
                            message = "微信授权失败：${e.message ?: e.javaClass.simpleName}",
                        )
                    }
            }
            scLoginBusy = false
            val wx = outcome.wechat
            if (outcome.ok && wx != null) {
                scWechat = wx
                scStore.saveOpenId(wx.openId)
                note("微信授权成功，请填写学号完成绑定")
                onResult(null)
            } else {
                onResult(outcome.message.ifBlank { "微信授权失败，请重试" })
            }
        }
    }

    /**
     * 用「已授权的微信身份 + 学号 + 身份证后六位」完成绑定（官方 bind 接口）。
     *
     * 与 1.9.1 的区别：openId 与 headImg 都来自微信，不再用本机伪标识与占位头像，
     * 所以服务端能真正核对上这个人。
     */
    fun loginSecondClassBind(no: String, idNo: String, onResult: (String?) -> Unit) {
        val wx = scWechat?.takeIf { it.isUsable }
            ?: com.ptu.campus.net.SecondClassWechatOauth.WechatUser(openId = scStore.openId()).takeIf { it.isUsable }
        if (wx == null) {
            onResult("请先点「微信授权登录」，完成微信授权后再填学号")
            return
        }
        startSecondClassLogin(
            block = { com.ptu.campus.net.SecondClassLoginClient().bindWithWechat(no, idNo, wx) },
            onResult = onResult,
            onSuccess = { scWechat = null },
        )
    }

    /**
     * 第二课堂原生登录：学号 + 身份证后六位 → 官方 `/basic/user/student/bind` → token。
     *
     * 成功后把 token 与学生 id 落盘，刷新会话标记并立刻同步一次；
     * [onResult] 在主线程回调：`null` 表示成功，否则是可以直接展示的中文失败原因。
     */
    fun loginSecondClass(no: String, idNo: String, onResult: (String?) -> Unit) {
        startSecondClassLogin(
            block = { com.ptu.campus.net.SecondClassLoginClient().bindStudent(no, idNo) },
            onResult = onResult,
        )
    }

    /**
     * 用官方微信授权留下的真实 openId 换新 token。
     *
     * 已经绑定过微信的学号只认它，原生表单造不出这个 openId；
     * openId 来自旧版 WebView 容器里的 `wxUser` / `lgInfo`（见 [recoverSecondClassLegacySession]）。
     */
    fun loginSecondClassByOpenId(openId: String, onResult: (String?) -> Unit) {
        startSecondClassLogin(
            block = { com.ptu.campus.net.SecondClassLoginClient().recoverByOpenId(openId) },
            onResult = onResult,
        )
    }

    /**
     * 解析旧版 WebView 的 localStorage 快照并尝试恢复会话。
     *
     * 优先用真实 openId 调官方接口换新 token；没有 openId 但有旧 token 与学生 id 时直接导入，
     * 交给随后的同步验证。两者都没有时回调里给出可读原因，界面继续保留手动登录。
     */
    fun recoverSecondClassLegacySession(rawStorageResult: String, onResult: (String?) -> Unit) {
        val found = com.ptu.campus.net.SecondClassWebSession.parseLocalStorage(rawStorageResult)
        if (found.openId.isNotBlank()) {
            loginSecondClassByOpenId(found.openId, onResult)
            return
        }
        if (found.token.isNotBlank() && found.userId.isNotBlank()) {
            scStore.saveToken(found.token)
            scStore.saveIdentity(
                found.userId,
                found.schoolId.ifBlank { com.ptu.campus.net.SecondClassClient.DEFAULT_SCHOOL_ID },
            )
            refreshSecondClassSessionFlag()
            set { d -> d.copy(secondClass = d.secondClass.copy(sessionValid = true, error = "")) }
            note("已找回旧版第二课堂会话，正在验证…")
            syncSecondClass(silent = true)
            onResult(null)
            return
        }
        onResult("本机旧版容器里没有找到微信授权记录。如果换过手机、重装或清过应用数据，这份记录已经不在本机。")
    }

    private fun startSecondClassLogin(
        block: () -> com.ptu.campus.net.SecondClassLoginClient.Outcome,
        onResult: (String?) -> Unit,
        onSuccess: () -> Unit = {},
    ) {
        if (scLoginBusy) return
        scLoginBusy = true
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse { e ->
                    com.ptu.campus.net.SecondClassLoginClient.Outcome(
                        false,
                        message = "登录失败：${e.message ?: e.javaClass.simpleName}",
                    )
                }
            }
            scLoginBusy = false
            val account = outcome.account
            if (outcome.ok && account != null) {
                scStore.saveToken(account.token)
                scStore.saveIdentity(
                    account.userId,
                    account.schoolId.ifBlank { com.ptu.campus.net.SecondClassClient.DEFAULT_SCHOOL_ID },
                )
                onSuccess()
                refreshSecondClassSessionFlag()
                // 清掉旧快照里的失效状态，随后同步会用新 token 重新签名。
                set { d -> d.copy(secondClass = d.secondClass.copy(sessionValid = true, error = "")) }
                note("第二课堂登录成功，正在同步…")
                syncSecondClass(silent = true)
                onResult(null)
            } else {
                onResult(outcome.message.ifBlank { "登录失败，请稍后重试" })
            }
        }
    }

    /** 手动填学生 id / 学校 id（官方 H5 的 URL 里能直接看到）。 */
    fun setSecondClassIdentity(studentUserId: String, schoolId: String) {
        scStore.saveIdentity(studentUserId, schoolId)
        refreshSecondClassSessionFlag()
        val d = data.secondClass
        set { app ->
            app.copy(
                secondClass = d.copy(
                    profile = d.profile.copy(
                        studentUserId = studentUserId.ifBlank { d.profile.studentUserId },
                        schoolId = schoolId.ifBlank { d.profile.schoolId },
                    ),
                ),
            )
        }
    }

    fun secondClassUid(): String = scStore.studentUserId()
    fun secondClassSchoolId(): String =
        scStore.schoolId().ifBlank { com.ptu.campus.net.SecondClassClient.DEFAULT_SCHOOL_ID }
    fun secondClassLastSyncAt(): Long = scStore.lastSyncAt()

    /** 退出第二课堂：清凭据与快照数据（学习记录本身留在服务器，重登即可恢复）。 */
    fun secondClassSignOut() {
        secondClassSync().signOut()
        scHasSession = false
        scNotice = ""
        set { d ->
            d.copy(
                secondClass = com.ptu.campus.data.SecondClassData(
                    profile = d.secondClass.profile,
                    error = "",
                    sessionValid = null,
                ),
            )
        }
        note("已退出第二课堂")
    }

    // ---------------- 远程更新 / 公告 / 协议状态 ----------------

    /** 待展示的新版本信息（有值时 RemoteDialogs 入队更新弹窗）。 */
    var remoteUpdate: UpdateChecker.ReleaseInfo? by mutableStateOf(null)
        private set
    var remoteUpdateForced by mutableStateOf(false)
        private set
    var minimumSupportedVersion by mutableStateOf("")
        private set
    var forceUpdateMessage by mutableStateOf("")
        private set
    var forceUpdateOffline by mutableStateOf(false)
        private set
    var forceUpdateError by mutableStateOf("")
        private set
    /** 待展示的公告（有值时 RemoteDialogs 入队公告弹窗）。 */
    var remoteAnnouncement: AnnouncementChecker.Announcement? by mutableStateOf(null)
        private set
    /** 手动检查结果反馈（"" 无 / "已是最新" / "检查失败：…"）。 */
    var remoteCheckStatus: String by mutableStateOf("")
        private set
    /** 是否正在检查，用于按钮置灰。 */
    var remoteChecking by mutableStateOf(false)
        private set

    /**
     * 检查更新。
     * @param manual true 为设置页手动入口，不受 30 分钟限制，结果写入 [remoteCheckStatus]。
     */
    fun checkUpdate(manual: Boolean) {
        if (remoteChecking || remoteSessionActive) return
        val app = getApplication<Application>()
        val current = com.ptu.campus.BuildConfig.VERSION_NAME
        remoteChecking = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (manual) UpdateChecker.fetchLatest(current, manual = true)
                    else UpdateChecker.autoCheck(app, current)
                }.getOrElse { UpdateChecker.CheckResult.Failed("网络请求失败：${it.message ?: "网络错误"}") }
            }
            handleUpdateResult(result, manual)
            remoteChecking = false
        }
    }

    private fun handleUpdateResult(result: UpdateChecker.CheckResult, manual: Boolean) {
        when (result) {
            is UpdateChecker.CheckResult.Update -> {
                if (remoteUpdate?.version != result.info.version) {
                    remoteDownloadActive = false
                }
                remoteUpdate = result.info
                forceUpdateOffline = false
                forceUpdateError = ""
                remoteCheckStatus = if (manual) "发现新版本 ${result.info.version}" else ""
            }
            is UpdateChecker.CheckResult.UpToDate -> {
                // 自动检查暂无新包时保留强制更新已拿到的安装包信息，避免从安装器返回后入口消失。
                if (remoteUpdateForced && !manual && remoteUpdate != null) return
                remoteUpdate = null
                forceUpdateOffline = remoteUpdateForced
                if (remoteUpdateForced) forceUpdateError = "更新服务暂未提供可用安装包"
                remoteCheckStatus = if (manual) "已是最新版本" else ""
            }
            is UpdateChecker.CheckResult.Failed -> {
                if (remoteUpdateForced && !manual && remoteUpdate != null) return
                remoteUpdate = null
                forceUpdateOffline = remoteUpdateForced
                if (remoteUpdateForced) forceUpdateError = result.message
                remoteCheckStatus = if (manual) "检查失败：${result.message.ifBlank { "未知错误" }}" else ""
            }
        }
    }

    private fun applyForcePolicy(announcement: AnnouncementChecker.Announcement?) {
        val current = com.ptu.campus.BuildConfig.VERSION_NAME
        minimumSupportedVersion = announcement?.minSupportedVersion.orEmpty()
        forceUpdateMessage = announcement?.forceUpdateMessage.orEmpty()
        remoteUpdateForced = AnnouncementChecker.isBelowMinimum(current, minimumSupportedVersion)
        forceUpdateOffline = remoteUpdateForced && remoteUpdate == null
        if (!remoteUpdateForced) {
            forceUpdateError = ""
        } else if (forceUpdateOffline && forceUpdateError.isBlank()) {
            forceUpdateError = "尚未获取到安装包，请重试连接"
        }
    }

    var announcementBusy by mutableStateOf(false)
        private set
    var announcementOffline by mutableStateOf(false)
        private set
    private var remoteSessionActive = false
    private var launchRetryJob: Job? = null
    private var launchFailureCount = 0
    /** 强制更新正在下载或已下载待安装：ON_RESUME 不得重启远程会话，否则会清掉可安装包入口。 */
    private var remoteDownloadActive = false

    fun setRemoteDownloadActive(active: Boolean) {
        remoteDownloadActive = active
    }

    /**
     * 启动及 ON_RESUME 共用入口；升级和连续失败重试绕过节流。
     * @param scheduled true 表示由 10/30/60 秒退避定时器触发；前台触发在等待期内直接返回，不重置计时。
     */
    fun checkOnLaunch(scheduled: Boolean = false) {
        if (remoteDownloadActive) return
        if (remoteSessionActive || remoteChecking || announcementBusy) return
        if (!scheduled && !RemoteCheckPolicy.shouldAllowForegroundCheck(
                launchRetryJob?.isActive == true, remoteUpdateForced, launchFailureCount)
        ) return
        if (!remoteUpdateForced && (remoteAnnouncement != null || remoteUpdate != null)) return
        launchRetryJob = null
        remoteSessionActive = true
        remoteChecking = true
        announcementBusy = true
        val app = getApplication<Application>()
        val current = com.ptu.campus.BuildConfig.VERSION_NAME
        applyForcePolicy(AnnouncementChecker.cached(app))
        val forcedAtStart = remoteUpdateForced
        val versionChanged = UpdateChecker.hasVersionChanged(app, current)
        val force = remoteUpdateForced ||
            RemoteCheckPolicy.shouldBypassThrottle(versionChanged, launchFailureCount)
        // 启动/前台检查真正发出网络请求时，公告配置一并刷新：
        // 远端把 min_supported_version 提高后，客户端最迟在下一次 30 分钟检查就能发现，而不是被 1 小时节流挡住。
        val forceAnnouncement = force || UpdateChecker.shouldAutoCheck(
            UpdateChecker.lastCheckMs(app), System.currentTimeMillis(), versionChanged = false, force = false,
        )
        viewModelScope.launch {
            try {
                coroutineScope {
                    val updateDeferred = async(Dispatchers.IO) {
                        runCatching {
                            UpdateChecker.autoCheck(
                                app, current, force = force, ignoreSkipped = remoteUpdateForced,
                            )
                        }
                            .getOrElse { UpdateChecker.CheckResult.Failed("网络请求失败：${it.message ?: it.javaClass.simpleName}") }
                    }
                    val announcementDeferred = async(Dispatchers.IO) {
                            runCatching { AnnouncementChecker.fetch(app, manual = false, force = forceAnnouncement) }
                            .getOrElse { AnnouncementChecker.Result.Failed(it.message ?: "网络错误") }
                    }
                    val updateResult = updateDeferred.await()
                    remoteChecking = false
                    handleUpdateResult(updateResult, manual = false)
                    val announcementResult = announcementDeferred.await()
                    handleAnnouncementResult(announcementResult, manual = false)
                    var effectiveUpdateResult = updateResult
                    // 新配置刚把当前版本纳入强制范围时，原请求可能受跳过列表影响，立即补一次强制检查。
                    if (remoteUpdateForced && !forcedAtStart && updateResult !is UpdateChecker.CheckResult.Update) {
                        remoteChecking = true
                        effectiveUpdateResult = withContext(Dispatchers.IO) {
                            runCatching {
                                UpdateChecker.autoCheck(app, current, force = true, ignoreSkipped = true)
                            }.getOrElse { UpdateChecker.CheckResult.Failed("网络请求失败：${it.message ?: it.javaClass.simpleName}") }
                        }
                        handleUpdateResult(effectiveUpdateResult, manual = false)
                        remoteChecking = false
                    }
                    // 公告离线副本仍展示，但不算刷新成功：不提交 last_seen_version，继续按退避重试。
                    val failed = effectiveUpdateResult is UpdateChecker.CheckResult.Failed ||
                        announcementResult is AnnouncementChecker.Result.Failed ||
                        (announcementResult as? AnnouncementChecker.Result.Show)?.offline == true
                    if (failed) {
                        launchFailureCount += 1
                        scheduleLaunchRetry()
                    } else {
                        // 两项检查都完成后才记录版本；失败时下轮仍按升级入口补查。
                        UpdateChecker.markVersionSeen(app, current)
                        launchFailureCount = 0
                        launchRetryJob?.cancel()
                        launchRetryJob = null
                    }
                }
            } finally {
                remoteChecking = false
                announcementBusy = false
                remoteSessionActive = false
            }
        }
    }

    private fun scheduleLaunchRetry() {
        val wait = RemoteCheckPolicy.retryDelayMs(launchFailureCount) ?: return
        launchRetryJob = viewModelScope.launch {
            delay(wait)
            launchRetryJob = null
            checkOnLaunch(scheduled = true)
        }
    }

    fun loadAnnouncement(manual: Boolean) {
        if (announcementBusy || remoteSessionActive || remoteAnnouncement != null || remoteUpdate != null) return
        announcementBusy = true
        val app = getApplication<Application>()
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    runCatching { AnnouncementChecker.fetch(app, manual) }
                        .getOrElse { AnnouncementChecker.Result.Failed("") }
                }
                handleAnnouncementResult(result, manual)
            } finally {
                announcementBusy = false
            }
        }
    }

    private fun handleAnnouncementResult(result: AnnouncementChecker.Result, manual: Boolean) {
        when (result) {
            is AnnouncementChecker.Result.Show -> {
                announcementOffline = result.offline
                remoteAnnouncement = result.announcement
            }
            is AnnouncementChecker.Result.None -> if (manual) note("暂无公告")
            is AnnouncementChecker.Result.Failed -> if (manual) note("公告加载失败：${result.message.ifBlank { "未知错误" }}")
        }
        if (result !is AnnouncementChecker.Result.Failed) {
            applyForcePolicy(AnnouncementChecker.cached(getApplication()))
        }
    }

    /** 更新弹窗消失（用户选择稍后/跳过/关闭）。 */
    fun dismissRemoteUpdate() {
        if (!remoteUpdateForced) remoteUpdate = null
    }

    /** 公告弹窗消失（用户点了「知道了」）：清状态并把该公告 id 记为已读，避免下次启动重复弹出。 */
    fun dismissRemoteAnnouncement() {
        val id = remoteAnnouncement?.id
        remoteAnnouncement = null
        if (id != null) AnnouncementChecker.markRead(getApplication(), id)
    }

    // ---------------- 提醒提前量 ----------------

    /** 设置作业提醒提前量（分钟，0=关闭），保存后立即重排本地闹钟。 */
    fun setAssignmentLead(minutes: Int) {
        val v = minutes.coerceIn(0, 7 * 24 * 60)
        set { d -> d.copy(assignmentLeadMinutes = v) }
        rescheduleReminders()
        note(if (v == 0) "作业提醒已关闭" else "作业提醒已改为提前 ${formatLead(v)}")
    }

    /** 设置考试提醒提前量（分钟，0=关闭），保存后立即重排本地闹钟。 */
    fun setExamLead(minutes: Int) {
        val v = minutes.coerceIn(0, 7 * 24 * 60)
        set { d -> d.copy(examLeadMinutes = v) }
        rescheduleReminders()
        note(if (v == 0) "考试提醒已关闭" else "考试提醒已改为提前 ${formatLead(v)}")
    }

    private fun formatLead(min: Int): String = when {
        min % 1440 == 0 -> "${min / 1440} 天"
        min % 60 == 0 -> "${min / 60} 小时"
        else -> "$min 分钟"
    }

    // ---------------- 诊断：崩溃日志 ----------------

    fun crashLogText(): String = runCatching { CrashLog.readAll(getApplication()) }.getOrDefault("")
    fun crashLogCount(): Int = runCatching { CrashLog.crashFileCount(getApplication()) }.getOrDefault(0)
    fun clearCrashLogs(): Int = runCatching { CrashLog.clear(getApplication()) }.getOrDefault(0)
    fun recordNonFatal(label: String, t: Throwable) {
        runCatching {
            CrashLog.record(
                getApplication(),
                CrashLog.Meta(
                    version = com.ptu.campus.BuildConfig.VERSION_NAME,
                    device = android.os.Build.BOARD, model = android.os.Build.MODEL,
                    sdk = android.os.Build.VERSION.SDK_INT.toString(), manufacturer = android.os.Build.MANUFACTURER,
                ),
                t, label,
            )
        }
    }

    fun rescheduleReminders() {
        val app = getApplication<Application>()
        // 整库读取与 AlarmManager 重排移到 IO；用单个 Job 合并短时间内连续触发的重排。
        reminderJob?.cancel()
        reminderJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching { ReminderScheduler.rescheduleAll(app) }
        }
    }

    /** 导出当前普通数据（已脱敏：不含账号、密码密文、Token、取件码、学号宿舍与设备编码）。 */
    fun exportBackup(): String = Backup.exportText(data)

    /**
     * 从 JSON 备份恢复。返回结构化的成功/失败原因，失败时原数据一定保持不变。
     *
     * 恢复后的一致性处理：
     *  - 凭据与登录态在 [Backup] 里已被清掉，因此不会带回旧账号或失效 Cookie；
     *  - 同步健康记录、变化提醒基线、提醒队列全部重建，避免「上一次的失败状态」和重复提醒；
     *  - 字体自检跑一遍，备份里存在但文件已丢失的用户字体自动回退默认字体。
     */
    fun importBackup(text: String): Backup.Import {
        val result = runCatching { Backup.parse(text) }
            .getOrElse { Backup.Import.Failed(it.message ?: "备份解析失败") }
        val parsed = (result as? Backup.Import.Ok)?.data ?: return result
        val ctx = getApplication<Application>()
        runCatching {
            data = parsed
            dataRevision++
            repo.save(parsed)
            refreshWidgetsAsync()
            com.ptu.campus.sync.SyncHealth.clear(ctx)
            com.ptu.campus.reminder.ChangeAlerts.resetBaseline(ctx)
            com.ptu.campus.data.FontRepair.run(ctx, repo)
            data = repo.load()
            dataRevision++
            runCatching { CampusNetService.stop(getApplication()) }
            rescheduleReminders()
        }.onFailure {
            // 备份已在写入前完成校验；这里只可能是副作用失败，数据本身已经落盘。
            return Backup.Import.Failed("备份已写入，但恢复后续步骤失败：${it.message ?: it.javaClass.simpleName}")
        }
        return Backup.Import.Ok(data)
    }

    /** 清空全部本地数据并回到全新安装状态。 */
    fun resetAll() {
        repo.reset()
        data = repo.load()
        dataRevision++
        refreshWidgetsAsync()
        runCatching { CampusNetService.stop(getApplication()) }
        runCatching { JwClient.open(getApplication()).logout() }
        rescheduleReminders()
    }

    // ---------------- 志愿汇（api.zyh365.com，只读） ----------------

    private var zyhSyncer: com.ptu.campus.net.ZyhSync? = null

    private val zyhStore by lazy { com.ptu.campus.net.ZyhSessionStore(getApplication()) }

    private fun zyhSync(): com.ptu.campus.net.ZyhSync =
        zyhSyncer ?: com.ptu.campus.net.ZyhSync(getApplication(), zyhStore).also { zyhSyncer = it }

    /** 是否已登录（token/at/zyzid 三件套齐全）。 */
    var zyhHasSession by mutableStateOf(false)
        private set

    /**
     * 整页刷新计数。
     *
     * 登录页返回时不会重组 [com.ptu.campus.ui.screens.ZyhScreen]（它一直留在返回栈里），
     * `LaunchedEffect(Unit)` 也就不会重跑，登录成功后页面停在「先登录志愿汇」；
     * 这里让登录页主动把计数加一，页面据此重跑一次会话恢复。
     */
    var zyhEpoch by mutableIntStateOf(0)
        private set

    /** 正在拉数据。 */
    var zyhBusy by mutableStateOf(false)
        private set

    /** 正在登录。 */
    var zyhLoginBusy by mutableStateOf(false)
        private set

    /** 已登录账号的手机号（打码后展示）。 */
    var zyhMobile by mutableStateOf("")
        private set

    /** 当前查看的活动时数年份。 */
    var zyhYear by mutableStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR))
        private set

    fun refreshZyhSessionFlag() {
        zyhHasSession = zyhStore.hasSession()
        zyhMobile = zyhStore.mobile()
    }

    /** 空快照常量：重复 `copy()` 不会产出新对象，比较时也不会每次新建 data class。 */
    private val emptyZyh = com.ptu.campus.data.ZyhData()

    /**
     * 志愿汇登录态的唯一来源：凭据在不在。
     *
     * 之前页面用的是 `ZyhData.sessionValid` / `ZyhData.synced` 这组**同步结果**，
     * 而它们只在一次成功的网络刷新里才会变成「已登录」；于是登录成功但同步慢、
     * 同步失败、或重启后还没同步时，页面一律回到「未登录」
     * （见 [com.ptu.campus.data.ZyhUiGate]）。
     */
    fun zyhLoggedIn(): Boolean =
        com.ptu.campus.data.ZyhUiGate.loggedIn(zyhHasSession, data.zyh)

    /**
     * 志愿汇原生登录。
     *
     * 走到这里说明用户已经主动填了账号密码：成功后凭据落
     * [com.ptu.campus.net.ZyhSessionStore]（不进 AppData、不进备份），
     * 紧接着同步一次，页面不用再点刷新。
     */
    fun loginZyh(account: String, password: String, onResult: (String?) -> Unit) {
        if (zyhLoginBusy) return
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            onResult("请输入手机号/账号与密码")
            return
        }
        zyhLoginBusy = true
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { com.ptu.campus.net.ZyhClient().login(user, password) }
                    .getOrElse { e ->
                        com.ptu.campus.data.ZyhLoginOutcome(
                            ok = false,
                            message = "登录失败：${e.message ?: e.javaClass.simpleName}",
                        )
                    }
            }
            zyhLoginBusy = false
            if (outcome.ok) {
                // 登录成功就立刻把页面从「未登录」翻过来；不能等 syncZyh 的结果——
                // 汇总接口慢或失败都会让页面一直停在登录卡上。
                refreshZyhSessionFlag()
                zyhEpoch += 1
                note("志愿汇登录成功")
                syncZyh(silent = true)
                onResult(null)
            } else {
                onResult(outcome.message.ifBlank { "登录失败，请检查账号密码" })
            }
        }
    }

    /** 全量刷新：资料 + 汇总 + 荣誉时数首页 + 当年活动时数。 */
    fun syncZyh(silent: Boolean = false) {
        if (zyhBusy) return
        refreshZyhSessionFlag()
        val sync = zyhSync()
        val cached = data.zyh
        if (!sync.canSync()) {
            // 没有凭据就是真没登录：清掉上一位用户的残留快照，免得页面按旧时长渲染。
            if (cached != emptyZyh) set { d -> d.copy(zyh = emptyZyh) }
            if (!silent) note("还没有志愿汇会话：请先登录")
            return
        }
        zyhBusy = true
        viewModelScope.launch {
            val merged = withContext(Dispatchers.IO) {
                runCatching { sync.refresh(cached, zyhYear) }.getOrElse { e ->
                    cached.copy(error = "同步失败：${e.message ?: e.javaClass.simpleName}")
                }
            }
            zyhBusy = false
            set { d -> d.copy(zyh = merged) }
            if (merged.sessionValid == false) {
                zyhHasSession = false
                zyhStore.clearAuth()
            }
            // 只有「同步真的把快照变成新鲜可渲染」才递增 epoch。否则页面上的
            // LaunchedEffect(vm.zyhEpoch) 会再调一次 syncZyhIfStale()，而失败时 needsSync()
            // 仍为真 —— 又是一轮同步，弱网下就是死循环。
            if (com.ptu.campus.data.ZyhSyncPlan.bumpsEpochAfterSync(cached, merged)) zyhEpoch += 1
            if (!silent) {
                when {
                    merged.error.isNotBlank() -> note(merged.error)
                    merged.synced -> note("志愿汇已刷新")
                }
            }
        }
    }

    /**
     * 进入页面时按需刷新：10 分钟内不重复打接口。
     *
     * 1.9.4 的 bug：这里原来是 `zyhEpoch += 1` 打头，页面又是
     * `LaunchedEffect(vm.zyhEpoch) { vm.syncZyhIfStale() }` —— effect 重启后再进来一次，
     * 又加一，数据新鲜时也会无限循环请求。现在先判定再决定动不动 epoch：
     *  - 没有凭据 / 凭据已作废：只刷新登录态，不动 epoch、不打网络；
     *  - 数据新鲜：直接返回，**不动 epoch**，effect 只执行这一次；
     *  - 需要同步：打一次接口，同步完成后由 [syncZyh] 递增 epoch，页面据此渲染结果。
     */
    fun syncZyhIfStale() {
        refreshZyhSessionFlag()
        when (com.ptu.campus.data.ZyhSyncPlan.next(zyhHasSession, data.zyh)) {
            com.ptu.campus.data.ZyhSyncPlan.Kind.NO_SESSION -> return
            com.ptu.campus.data.ZyhSyncPlan.Kind.FRESH -> return
            com.ptu.campus.data.ZyhSyncPlan.Kind.SYNC -> syncZyh(silent = data.zyh.synced)
        }
    }

    /** 荣誉时数翻页。 */
    fun zyhLoadMore() {
        if (zyhBusy) return
        val cached = data.zyh
        if (!cached.hasMore) return
        val page = cached.history.size / 10 + 1
        zyhBusy = true
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                runCatching { zyhSync().loadMore(cached, page) }.getOrElse { cached }
            }
            zyhBusy = false
            set { d -> d.copy(zyh = next) }
        }
    }

    /** 切换活动时数年份。 */
    fun zyhSetYear(year: Int) {
        if (zyhBusy || year == zyhYear) return
        zyhYear = year
        val cached = data.zyh
        zyhBusy = true
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                runCatching { zyhSync().activityYear(cached, year) }
                    .getOrElse { cached.copy(error = "活动时数加载失败：${it.message}") }
            }
            zyhBusy = false
            set { d -> d.copy(zyh = next) }
        }
    }

    /** 退出志愿汇：清凭据与快照。 */
    fun zyhSignOut() {
        zyhSync().signOut()
        zyhHasSession = false
        zyhMobile = ""
        set { d -> d.copy(zyh = emptyZyh) }
        note("已退出志愿汇")
    }

    /**
     * 设定「我的」页展示的志愿时长（小时）。
     *
     * 纯本机展示值：不写进志愿汇快照，也不影响任何同步。传空串清除覆盖，
     * 回到志愿汇接口返回的真实时长。
     *
     * 现在只在**没登录志愿汇**时才允许写：登录之后「我的」页必须显示接口回来的时长，
     * 否则 1.9.3 留下的手填数字会把真实值盖住（用户看到的「时长还是登录前的」）。
     */
    fun setVolunteerHours(raw: String) {
        if (zyhLoggedIn()) {
            set { d -> d.copy(volunteerHours = "") }
            note("已登录志愿汇：时长以志愿汇记录为准")
            return
        }
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == ".") {
            set { d -> d.copy(volunteerHours = "") }
            note("已恢复为志愿汇实际时长")
            return
        }
        val num = trimmed.toDoubleOrNull()
        if (num == null || num < 0 || num.isNaN() || num.isInfinite()) {
            note("请输入不小于 0 的数字")
            return
        }
        // 规范化：去掉前导零与多余小数位，避免 "0128.5" / "128.500" 这类输入原样上屏。
        val v = if (num == 0.0 || num % 1.0 == 0.0) num.toLong().toString() else String.format("%.1f", num)
        set { d -> d.copy(volunteerHours = v) }
        note("志愿时长已更新为 ${v}h（仅本机显示）")
    }

    /** 「我的」页展示用的志愿时长文本：已登录志愿汇就只看真实值，未登录才用旧的手填值。 */
    fun volunteerHoursText(): String {
        if (!zyhLoggedIn()) {
            val manual = data.volunteerHours
            if (manual.isNotBlank()) return manual
        }
        val s = data.zyh.summary
        val v = s.total
        return if (v % 1.0 == 0.0) v.toLong().toString() else String.format("%.1f", v)
    }
}
