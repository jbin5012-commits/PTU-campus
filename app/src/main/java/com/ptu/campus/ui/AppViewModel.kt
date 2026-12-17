package com.ptu.campus.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import com.ptu.campus.data.Crypto
import com.ptu.campus.data.Exam
import com.ptu.campus.data.HotWaterInfo
import com.ptu.campus.data.IdentityInfo
import com.ptu.campus.data.NetConfig
import com.ptu.campus.data.Parcel
import com.ptu.campus.data.Repository
import com.ptu.campus.data.WanxiaoAuth
import com.ptu.campus.net.CampusNetService
import com.ptu.campus.net.ChaoxingClient
import com.ptu.campus.net.JwClient
import com.ptu.campus.net.JwParser
import com.ptu.campus.net.Kd100Client
import com.ptu.campus.net.ParcelTracker
import com.ptu.campus.net.WanxiaoClient
import com.ptu.campus.net.WanxiaoEnergyClient
import com.ptu.campus.net.WanxiaoEnergyParser
import com.ptu.campus.sync.AutoSync
import com.ptu.campus.sync.RealtimeState
import com.ptu.campus.sync.RealtimeSync
import com.ptu.campus.sync.RealtimeSyncService
import com.ptu.campus.sync.SyncScheduler
import com.ptu.campus.sync.SyncState
import com.ptu.campus.util.TimeUtils
import org.json.JSONObject
import com.ptu.campus.reminder.ReminderScheduler
import com.ptu.campus.widget.Widgets
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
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
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)

    var data by mutableStateOf(repo.load())
        private set

    var snack by mutableStateOf<String?>(null)
        private set

    var cx by mutableStateOf(CxPanelState())
        private set

    var jw by mutableStateOf(JwPanelState())
        private set

    var wanxiao by mutableStateOf(WanxiaoPanelState())
        private set

    /** 手动滑块验证码：自动识别失败时抛给界面展示。 */
    var captcha by mutableStateOf<JwClient.CaptchaChallenge?>(null)
        private set
    /** 每次后台同步结束自增，界面（「我的」自动同步卡片）据此重读 SyncState。 */
    var syncStamp by mutableStateOf(0L)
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
        val next = transform(data)
        data = next
        repo.save(next)
        runCatching { Widgets.updateAll(getApplication()) }
    }

    fun note(msg: String) {
        snack = msg
    }

    fun clearNote() {
        snack = null
    }

    // ---------------- 学习通（超星）真实账号 ----------------

    fun cxLogin(fidRaw: String, userRaw: String, pwdRaw: String) {
        val fid = fidRaw.trim()
        val user = userRaw.trim()
        val pwd = pwdRaw
        if (fid.isBlank() || user.isBlank() || pwd.isBlank()) {
            cx = cx.copy(error = "学校 ID、账号、密码都要填")
            return
        }
        val app = getApplication<Application>()
        cx = cx.copy(busy = true, stage = "正在登录学习通…", error = "")
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { ChaoxingClient.open(app).login(fid, user, pwd) }
                    .getOrElse { ChaoxingClient.LoginOutcome(false, it.message ?: "网络错误") }
            }
            if (!outcome.ok) {
                cx = cx.copy(busy = false, stage = "", error = outcome.message)
                return@launch
            }
            set { d ->
                d.copy(
                    chaoxingLoggedIn = true,
                    cxFid = fid,
                    cxUser = user,
                    cxPasswordEnc = Crypto.encrypt(pwd),
                )
            }
            cx = cx.copy(stage = "登录成功，正在同步课程与作业…")
            runSync(app)
        }
    }

    fun cxSync() {
        if (!data.chaoxingLoggedIn) {
            cx = cx.copy(error = "还没有登录学习通")
            return
        }
        val app = getApplication<Application>()
        cx = cx.copy(busy = true, stage = "正在同步学习通作业与考试…", error = "")
        viewModelScope.launch { runSync(app) }
    }

    fun cxLogout() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { ChaoxingClient.open(app).logout() } }
        }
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
        if (cookieHeader.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { ChaoxingClient.open(app).importCookieHeader(cookieHeader) }
            }
            cx = cx.copy(hint = "已接管网页登录会话，可直接点「同步作业 / 考试」")
        }
    }

    /** 只读课程列表，登录后用于展示课程名；失败不影响已登录状态。 */
    fun cxLoadCourses() {
        if (!data.chaoxingLoggedIn) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { ChaoxingClient.open(app).courses() }.getOrDefault(emptyList())
            }
            cx = cx.copy(courses = list)
            if (list.isNotEmpty()) set { d -> d.copy(cxCourseCount = list.size) }
        }
    }

    private suspend fun runSync(app: Application, allowRelogin: Boolean = true) {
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
        if (!outcome.ok && allowRelogin) {
            val d = data
            val pwd = Crypto.decrypt(d.cxPasswordEnc)
            if (d.cxFid.isNotBlank() && d.cxUser.isNotBlank() && pwd.isNotBlank()) {
                cx = cx.copy(busy = true, stage = "会话已过期，正在重新登录…")
                val relogin = withContext(Dispatchers.IO) {
                    runCatching { client.login(d.cxFid, d.cxUser, pwd) }
                        .getOrElse { ChaoxingClient.LoginOutcome(false, it.message ?: "网络错误") }
                }
                if (relogin.ok) {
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
        if (!outcome.ok) {
            cx = cx.copy(busy = false, stage = "", error = outcome.errors.firstOrNull() ?: "同步失败")
            set { d -> d.copy(chaoxingLoggedIn = false) }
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

    fun setTheme(mode: String) = set { it.copy(themeMode = mode) }
    fun setUiStyle(id: String) = set { it.copy(uiStyle = id) }
    fun setNickname(name: String) = set { it.copy(nickname = name.trim().ifBlank { "PTUer" }.take(20)) }
    fun setAvatarUri(uri: String) = set { it.copy(avatarUri = uri) }
    fun setWallpaperUri(uri: String) = set { it.copy(wallpaperUri = uri) }
    fun setWallpaperPreset(id: String) = set { it.copy(wallpaperPreset = id) }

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
                Exam(id = "jw${now}_$i", name = e.name, date = e.date, start = e.start, end = e.end, room = e.room, seat = e.seat, method = e.method, teacher = e.teacher, campus = e.campus.ifBlank { d.campus })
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

    /** 立即在后台线程跑一次全量同步（学习通 / 教务 / 完美校园），完成后从磁盘重载数据。 */
    fun backgroundSyncNow(silent: Boolean = false) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { AutoSync.runAll(app) }.getOrElse { emptyList() } }
            data = repo.load()
            syncStamp = System.currentTimeMillis()
            val done = res.filter { it.message != "未登录，跳过" && it.message != "未绑定水电账号，跳过" }
            if (!silent && done.isNotEmpty()) {
                note(done.joinToString("；") { "${it.source} ${if (it.ok) "✓" else "✗"} ${it.message}" })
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
                data = repo.load()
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
            data = repo.load()
            syncStamp = System.currentTimeMillis()
        }
    }

    init {
        RealtimeState.addListener(realtimeListener)
    }

    override fun onCleared() {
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
        val existing = base.map { it.name + "|" + it.weekday + "|" + it.startPeriod + "|" + it.weekStart }.toHashSet()
        val added = list.filterNot { existing.contains(it.name + "|" + it.weekday + "|" + it.startPeriod + "|" + it.weekStart) }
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
    }

    fun setHotWater(info: HotWaterInfo) = set { d -> d.copy(hotWater = info) }

    // ---------------- 完美校园 · 智能水电（真实读数/账单） ----------------

    /**
     * 用已登录的完美校园 token 拉取智能水电真实数据：绑定房间 → 电/水读数 → 充值记录 → 近两月日用量。
     * outId 为空时取账号手机号/登录账号兜底；会话失效会把 wanxiaoLoggedIn 置 false 并给出提示。
     */
    fun wanxiaoSyncEnergy(outIdRaw: String = "") {
        val d0 = data
        val token = d0.wanxiaoAuth.token
        if (token.isBlank()) {
            wanxiao = WanxiaoPanelState(busy = false, error = "先登录完美校园，拿到会话 token 后再同步水电")
            return
        }
        val outId = outIdRaw.trim().ifBlank { d0.wanxiaoAuth.accountId.ifBlank { d0.wanxiaoAccount.ifBlank { d0.wanxiaoAuth.phone } } }
        if (outId.isBlank()) {
            wanxiao = WanxiaoPanelState(busy = false, error = "请填写水电账号（学号/工号）")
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
                set { d ->
                    d.copy(
                        wanxiaoEnergy = energy,
                        wanxiaoAuth = d.wanxiaoAuth.copy(accountId = outId),
                        wanxiaoAccount = d.wanxiaoAccount.ifBlank { outId },
                    )
                }
                wanxiao = WanxiaoPanelState(busy = false, error = "", stage = "")
                val e = energy.meter(0); val w = energy.meter(1)
                note("智能水电已更新：电余 ${e?.odd ?: 0.0} kWh / 水余 ${w?.odd ?: 0.0} t · 耗时 ${WanxiaoEnergyClient.lastElapsedMs}ms" + if (WanxiaoEnergyClient.lastSessionReused) "（复用会话）" else "")
            } else {
                if (res.code == "AUTH") set { d -> d.copy(wanxiaoLoggedIn = false) }
                wanxiao = WanxiaoPanelState(busy = false, error = res.message.ifBlank { "同步失败" }, stage = "")
            }
        }
    }

    fun wanxiaoClearEnergy() = set { d -> d.copy(wanxiaoEnergy = com.ptu.campus.data.WanxiaoEnergy()) }

    /** 查某月某类（0 电 / 1 水）的逐日用量，写入缓存供界面展开。 */
    fun wanxiaoLoadUseMonth(kind: Int, month: String) {
        val d0 = data
        val token = d0.wanxiaoAuth.token
        val outId = d0.wanxiaoAuth.accountId.ifBlank { d0.wanxiaoAccount.ifBlank { d0.wanxiaoAuth.phone } }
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
                if (res.code == "AUTH") set { d -> d.copy(wanxiaoLoggedIn = false) }
                wanxiao = WanxiaoPanelState(busy = false, error = res.message.ifBlank { "查询失败" }, stage = "")
            }
        }
    }

    fun setCampus(campus: String) = set { d -> d.copy(campus = campus) }

    fun setSemester(start: String, weeks: Int, name: String) = set { d ->
        d.copy(semesterStart = start, totalWeeks = weeks, semesterName = name)
    }

    fun rescheduleReminders() {
        runCatching { ReminderScheduler.rescheduleAll(getApplication()) }
    }

    /** 导出当前全部本地数据（JSON，与磁盘格式一致，含加密后的校园网密码）。 */
    fun exportBackup(): String = Codec.toJson(data)

    /** 从 JSON 备份恢复；格式不合法或解析异常返回 false，原数据保持不变。 */
    fun importBackup(text: String): Boolean {
        val parsed = runCatching { Codec.fromJson(text.trim()) }.getOrNull() ?: return false
        data = parsed
        repo.save(parsed)
        runCatching { Widgets.updateAll(getApplication()) }
        runCatching { CampusNetService.sync(getApplication(), parsed.net) }
        rescheduleReminders()
        return true
    }

    /** 清空全部本地数据并回到全新安装状态。 */
    fun resetAll() {
        repo.reset()
        data = repo.load()
        runCatching { Widgets.updateAll(getApplication()) }
        runCatching { CampusNetService.stop(getApplication()) }
        runCatching { JwClient.open(getApplication()).logout() }
        rescheduleReminders()
    }
}
