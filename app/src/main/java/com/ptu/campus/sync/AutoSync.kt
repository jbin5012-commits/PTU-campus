package com.ptu.campus.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import android.util.Log
import com.ptu.campus.data.Repository
import com.ptu.campus.net.ChaoxingClient
import com.ptu.campus.net.Kd100Client
import com.ptu.campus.net.JwClient
import com.ptu.campus.net.JwParser
import com.ptu.campus.net.ParcelTracker
import com.ptu.campus.net.WanxiaoClient
import com.ptu.campus.net.WanxiaoEnergyClient
import com.ptu.campus.net.YktClient
import com.ptu.campus.reminder.ReminderScheduler
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Crypto
import com.ptu.campus.data.Exam
import com.ptu.campus.widget.Widgets
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 后台自动同步引擎：不依赖 UI / ViewModel，供 JobService 调用。
 *
 * 三个数据源各自独立、互不阻塞，任一失败不影响其它：
 *  - 学习通：会话失效且本机有账号密码 → 自动重登 → 拉课程 / 作业 / 考试 → 写回 AppData
 *  - 正方教务：会话失效且本机有智慧莆院账号密码 → 自动重登（SSO + WebVPN）→ 拉课表 / 考试 / 实践课 → 写回 AppData
 *  - 完美校园：用已保存的 token 拉智能水电读数 / 用量 → 写回 AppData
 * 写完统一重排提醒、刷新桌面小组件，并记录每个源的上次同步时间与结果（SyncState）。
 *
 * 并发：JobService 在进程内主线程串行调用；这里再加一把进程级锁，和手动同步互斥。
 */
object AutoSync {
    const val TAG = "PTU_SYNC"
    private val lock = Any()

    data class Result(val source: String, val ok: Boolean, val message: String)

    /** 立即同步全部已登录数据源。阻塞调用，放后台线程 / JobService。 */
    fun runAll(ctx: Context, only: String? = null, force: Boolean = false): List<Result> {
        val app = ctx.applicationContext
        synchronized(lock) {
            val repo = Repository(app)
            val d = repo.load()
            // 四个数据源互不依赖：并发执行，总耗时 = 最慢的那个源，而不是四个相加。
            // Repository.update 有进程级锁，各源写回时串行合并，不会互相覆盖。
            // 每个数据源同时写一条同步健康记录（moduleId → 展示名 → 任务）。
            val tasks = ArrayList<Triple<String, String, () -> Result>>()
            if (only == null || only == "cx") tasks.add(Triple(SyncModule.CX, "学习通") { runCx(app, repo, d) })
            if (only == null || only == "jw") tasks.add(Triple(SyncModule.JW, "正方教务") { runJw(app, repo, d) })
            if (only == null || only == "wx") tasks.add(Triple(SyncModule.WX, "完美校园") { runWx(app, repo, d) })
            if (only == null || only == "parcel") tasks.add(Triple(SyncModule.PARCEL, "快递物流") { runParcels(repo, d) })
            val out = ArrayList<Result>()
            if (tasks.size == 1) {
                val (key, name, fn) = tasks[0]
                out.add(observed(app, key, name, force, fn))
            } else if (tasks.size > 1) {
                val pool = java.util.concurrent.Executors.newFixedThreadPool(tasks.size) { r -> Thread(r, "ptu-autosync").apply { isDaemon = true } }
                try {
                    val futures = tasks.map { (key, name, fn) -> pool.submit(java.util.concurrent.Callable { observed(app, key, name, force, fn) }) }
                    tasks.forEachIndexed { i, (key, name, _) ->
                        val got = runCatching { futures[i].get(120, java.util.concurrent.TimeUnit.SECONDS) }
                        val r = got.getOrElse { Result(name, false, it.cause?.message ?: it.message ?: it.javaClass.simpleName) }
                        if (got.isFailure) {
                            // 超时/异常时 future 里那条记录可能还停在「同步中」，补一条失败结论。
                            runCatching {
                                val token = SyncHealth.begin(app, key)
                                SyncHealth.finish(app, key, token, SyncOutcome(false, r.message))
                            }
                        }
                        out.add(r)
                    }
                } finally {
                    pool.shutdownNow()
                }
            }
            runCatching { Widgets.updateAll(app) }
            runCatching { ReminderScheduler.rescheduleAll(app) }
            SyncState.recordRun(app, out)
            // 数据变化提醒：首次同步只建基线；之后每类变化只通知一次（去重集合持久化在本机）
            runCatching { com.ptu.campus.reminder.ChangeAlerts.check(app, repo.load()) }
            out.forEach { Log.i(TAG, "${it.source} ok=${it.ok} ${it.message}") }
            return out
        }
    }

    // ---------------- 学习通 ----------------

    /**
     * 包一层同步健康记录：开始时标记「同步中」，结束时写入结论。
     *
     * 记录写入由 [SyncHealth] 用单调 token 裁决，旧任务晚返回时不会把新状态回滚；
     * 任何异常都不会影响同步本身的结果。
     */
    private fun observed(app: Context, key: String, name: String, force: Boolean, fn: () -> Result): Result {
        // 退避期内直接跳过：不写健康记录、不发请求（手动刷新 force=true 跳过该限制）
        if (!force) {
            val entry = SyncHealth.entry(app, key)
            val now = System.currentTimeMillis()
            if (entry != null && SyncPolicy.shouldSkip(entry.failures, entry.status, entry.lastAttemptAt, now)) {
                Log.i(TAG, "$key skipped: ${SyncPolicy.backoffHint(entry.failures, entry.lastAttemptAt, now)}")
                return Result(name, true, "退避中，稍后重试")
            }
        }
        val token = SyncHealth.begin(app, key)
        val result = runCatching(fn).getOrElse { Result(name, false, it.message ?: it.javaClass.simpleName) }
        runCatching { SyncHealth.finish(app, key, token, SyncOutcome(result.ok, result.message)) }
        return result
    }

    private fun runCx(app: Context, repo: Repository, @Suppress("UNUSED_PARAMETER") dLoaded: com.ptu.campus.data.AppData): Result {
        // 快照是 runAll 开头读的；登录可能刚好在它之后完成（密码由 KeyStore 加密，此时读不到明文），
        // 所以这里进锁重读一次，和 Repository.update 共用同一把进程级锁，避免「拿旧快照判未登录」。
        val d = repo.load()
        if (!d.chaoxingLoggedIn && d.cxUser.isBlank()) return Result("学习通", true, "未登录，跳过")
        val client = ChaoxingClient.open(app)
        // 代次快照：同步期间若有人重新登录 / 主动退出，本次结果已过时，不允许改登录态。
        val epoch = client.loginEpoch()
        var outcome = runCatching { client.sync() }.getOrElse {
            ChaoxingClient.SyncOutcome(false, emptyList(), emptyList(), emptyList(), listOf(it.message ?: "网络错误"), System.currentTimeMillis())
        }
        // 只有服务端**明确**判定会话失效才谈重登；断网 / 超时 / 5xx 直接按可重试失败处理，
        // 既不去拿网络问题换密码重登，也绝不把本地登录态抹掉。
        // 以前：任何 ok=false 都会先尝试重登、失败就 chaoxingLoggedIn=false —— 弱网一次即被踢下线。
        if (!outcome.ok) {
            if (outcome.sessionExpired) {
                val pwd = Crypto.decrypt(d.cxPasswordEnc)
                if (d.cxFid.isNotBlank() && d.cxUser.isNotBlank() && pwd.isNotBlank()) {
                    val relogin = runCatching { client.login(d.cxFid, d.cxUser, pwd) }.getOrElse { ChaoxingClient.LoginOutcome(false, it.message ?: "网络错误") }
                    if (relogin.ok) {
                        outcome = runCatching { client.sync() }.getOrElse {
                            ChaoxingClient.SyncOutcome(false, emptyList(), emptyList(), emptyList(), listOf(it.message ?: "网络错误"), System.currentTimeMillis())
                        }
                    } else {
                        if (client.loginEpoch() == epoch) repo.update { it.copy(chaoxingLoggedIn = false) }
                        return Result("学习通", false, "重登失败：${relogin.message}")
                    }
                }
                if (!outcome.ok) {
                    // 重登后仍被服务端判失效：确定过期，落库为未登录。
                    if (client.loginEpoch() == epoch) repo.update { it.copy(chaoxingLoggedIn = false) }
                    return Result("学习通", false, outcome.errors.firstOrNull() ?: "会话已过期")
                }
            } else {
                // 暂时不可用：保留本地登录态，只回报失败（供同步健康中心退避与提示）。
                return Result("学习通", false, outcome.errors.firstOrNull() ?: "网络暂时不可用，稍后重试")
            }
        }
        if (!outcome.ok) return Result("学习通", false, outcome.errors.firstOrNull() ?: "同步失败")
        // 期间重新登录 / 导入网页会话 / 退出：这份数据属于旧会话，丢弃（绝不回写）。
        if (client.loginEpoch() != epoch) return Result("学习通", false, "会话已更新，本次结果丢弃")
        val modelAssignments = outcome.assignments.map {
            Assignment(id = it.id, subject = it.subject, title = it.title, dueAt = it.dueAt, source = "学习通", submitted = it.submitted)
        }
        val sdfD = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val sdfT = SimpleDateFormat("HH:mm", Locale.CHINA)
        val modelExams = outcome.exams.map { e ->
            val start = Date(e.startAt)
            val end = Date(if (e.endAt > 0) e.endAt else e.startAt)
            Exam(
                id = e.id, name = e.name, date = sdfD.format(start), start = sdfT.format(start), end = sdfT.format(end),
                room = e.room, method = "超星考试",
                source = "学习通",
            )
        }
        repo.update { cur ->
            val kept = cur.assignments.filterNot { it.source == "学习通" && it.id.startsWith("cx") }
            val merged = (modelAssignments + kept).distinctBy { it.subject + "|" + it.title }
            cur.copy(
                chaoxingLoggedIn = true,
                assignments = merged,
                exams = (cur.exams.filterNot { it.id.startsWith("cxe") } + modelExams).distinctBy { it.name + "|" + it.date + "|" + it.start },
                cxLastSync = outcome.syncedAt,
                cxCourseCount = outcome.courses.size,
            )
        }
        val pending = modelAssignments.count { !it.submitted }
        return Result("学习通", true, "${outcome.courses.size} 门课，待做 $pending / 已交 ${modelAssignments.size - pending}")
    }

    // ---------------- 正方教务 ----------------

    private fun runJw(app: Context, repo: Repository, d: com.ptu.campus.data.AppData): Result {
        if (!d.jwLoggedIn && d.jwUser.isBlank()) return Result("正方教务", true, "未登录，跳过")
        val client = JwClient.open(app)
        var attempt = syncJw(client, d)
        if (!attempt.ok) {
            val pwd = Crypto.decrypt(d.jwPasswordEnc)
            if (d.jwUser.isNotBlank() && pwd.isNotBlank()) {
                val relogin = runCatching { client.login(d.jwUser, pwd) }.getOrElse { JwClient.Outcome(false, it.message ?: "网络错误") }
                if (relogin.ok) attempt = syncJw(client, d)
                else return Result("正方教务", false, "重登失败：${relogin.message}")
            }
        }
        if (!attempt.ok) return Result("正方教务", false, attempt.message)
        val now = System.currentTimeMillis()

        // 成绩查询：教务已登录，期末查成绩是刚需，随课表同步一起拉取；失败不影响课表。
        var gradeRows: List<JwParser.JwGradeRow> = emptyList()
        var gradeNote = ""
        runCatching {
            val gRaw = client.grades(attempt.xnm, attempt.xqm)
            val g = JwParser.parseGrades(gRaw)
            if (g.rows.isNotEmpty()) {
                gradeRows = g.rows
                gradeNote = "，${g.rows.size} 门成绩"
            }
        }.onFailure { gradeNote = "，成绩暂未公布或查询失败" }

        repo.update { cur ->
            val keep = cur.courses.filterNot { it.source == "正方教务" }
            val imported = attempt.rows.mapIndexed { i, r ->
                com.ptu.campus.data.Course(
                    id = "jw${now}_$i", name = r.name, teacher = r.teacher, room = r.room,
                    weekday = r.weekday, startPeriod = r.startPeriod, endPeriod = r.endPeriod,
                    weekStart = r.weekStart, weekEnd = r.weekEnd, parity = r.parity,
                    source = "正方教务", colorIndex = (r.name.hashCode() and 0x7fffffff) % 10,
                )
            }
            val merged = (keep + imported).distinctBy { it.name + "|" + it.weekday + "|" + it.startPeriod + "|" + it.weekStart + "|" + it.weekEnd + "|" + it.parity }
            val keptExams = cur.exams.filterNot { it.id.startsWith("jw") }
            val jwExams = attempt.exams.mapIndexed { i, e ->
                Exam(id = "jw${now}_$i", name = e.name, date = e.date, start = e.start, end = e.end, room = e.room, seat = e.seat, method = e.method, teacher = e.teacher, campus = e.campus.ifBlank { cur.campus })
            }
            cur.copy(
                courses = merged,
                exams = (keptExams + jwExams).distinctBy { it.name + "|" + it.date + "|" + it.start },
                jwLoggedIn = true, jwLastSync = now,
                jwXnm = attempt.xnm, jwXqm = attempt.xqm,
                jwStudentName = attempt.studentName, jwClassInfo = attempt.classInfo,
                jwPracticeCount = attempt.practice.size,
                jwPracticeNames = attempt.practice.map { it.name + " · " + it.weeks + if (it.teacher.isNotBlank()) " · " + it.teacher else "" },
                grades = gradeRows.map {
                    com.ptu.campus.data.Grade(
                        id = it.id, name = it.name, code = it.code, credit = it.credit, score = it.score,
                        gpa = it.gpa, category = it.category, nature = it.nature, term = it.term, examType = it.examType,
                    )
                },
                gradesUpdatedAt = now,
                gradesTerm = gradeRows.firstOrNull()?.term.orEmpty(),
                gradesXnm = attempt.xnm,
                gradesXqm = attempt.xqm,
            )
        }
        return Result("正方教务", true, "${attempt.rows.size} 个课表条目，${attempt.exams.size} 场考试，${attempt.practice.size} 门实践课$gradeNote")
    }

    private data class JwAttempt(
        val ok: Boolean, val message: String = "", val rows: List<JwParser.JwCourseRow> = emptyList(),
        val practice: List<JwParser.JwPracticeRow> = emptyList(), val exams: List<JwParser.JwExamRow> = emptyList(),
        val xnm: String = "", val xqm: String = "", val studentName: String = "", val classInfo: String = "",
    )

    private fun syncJw(client: JwClient, data: com.ptu.campus.data.AppData): JwAttempt {
        return try {
            val options = JwParser.termOptions()
            val preferred = options.firstOrNull { data.semesterName.contains(it.third.substringBefore(" ")) && data.semesterName.contains(it.third.substringAfter(" ")) }
            val ordered = (listOfNotNull(preferred) + options).distinct()
            var chosen: Triple<String, String, String>? = null
            var kbJson = ""; var examJson = ""
            var courseRes = JwParser.ParseResult<JwParser.JwCourseRow>(emptyList(), 0)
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
            JwAttempt(
                ok = true, rows = courseRes.rows, practice = JwParser.parsePractice(kbJson), exams = JwParser.parseExams(examJson),
                xnm = chosen.first, xqm = chosen.second,
                studentName = xs?.optString("XM").orEmpty(),
                classInfo = listOf(xs?.optString("BJMC").orEmpty(), xs?.optString("ZYMC").orEmpty(), xs?.optString("XNMC").orEmpty(), xs?.optString("XQMMC").orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
            )
        } catch (e: Exception) {
            JwAttempt(false, e.message ?: "教务同步失败")
        }
    }

    // ---------------- 完美校园 · 智能水电 ----------------

    private fun runWx(app: Context, repo: Repository, d: com.ptu.campus.data.AppData): Result {
        // 只使用本应用独立短信登录得到的会话；不再读取旧官方 H5 登录令牌。
        val token = com.ptu.campus.wanxiao.qr.WanxiaoAutoManager.currentSession()
        if (token.isNullOrBlank()) return Result("完美校园", true, "未独立登录，跳过")
        val outId = com.ptu.campus.wanxiao.qr.WanxiaoAutoManager.currentOutId()
            .ifBlank { d.wanxiaoAuth.accountId }.trim()
        if (outId.isBlank()) return Result("完美校园", true, "未绑定水电账号，跳过")
        val cal = Calendar.getInstance()
        val nowMonth = "%04d-%02d".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
        val prev = (cal.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
        val prevMonth = "%04d-%02d".format(prev.get(Calendar.YEAR), prev.get(Calendar.MONTH) + 1)
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())
        val res = runCatching {
            // 走带缓存的 H5 会话：authorize 只做一次，后续刷新直接并发打 SWAE；会话失效时自动重建。
            WanxiaoEnergyClient.syncCached(token, outId, nowMonth, prevMonth, stamp)
        }.getOrElse { WanxiaoClient.Result(false, message = it.message ?: it.javaClass.simpleName) }
        if (res.ok && res.value != null) {
            val energy = res.value!!
            repo.update { cur ->
                cur.copy(wanxiaoEnergy = energy, wanxiaoAuth = cur.wanxiaoAuth.copy(accountId = outId), wanxiaoAccount = cur.wanxiaoAccount.ifBlank { outId })
            }
            val e = energy.meter(0); val w = energy.meter(1)
            // 一卡通余额：用同一独立会话顺带拉余额与流水，失败不影响水电结果
            var yktNote = ""
            val yktRes = runCatching { YktClient.account(token) }.getOrNull()
            if (yktRes != null && yktRes.ok && yktRes.value != null) {
                val acc = yktRes.value!!
                repo.update { cur ->
                    cur.copy(ykt = com.ptu.campus.data.YktAccount(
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
                    ))
                }
                yktNote = "，一卡通 ¥${"%.2f".format(acc.card.total)}"
            }
            val yktTail = if (yktNote.isNotBlank()) " · 一卡通余额已更新" else ""
            return Result("完美校园", true, "电余 ${e?.odd ?: 0.0} kWh / 水余 ${w?.odd ?: 0.0} t · 耗时 ${WanxiaoEnergyClient.lastElapsedMs}ms" + if (WanxiaoEnergyClient.lastSessionReused) "（复用会话）" else "" + yktTail)
        }
        // 独立会话过期由 WanxiaoAutoManager 的 TSM 续期状态提示，不能凭一次业务接口失败清除登录态。
        return Result("完美校园", false, res.message.ifBlank { "同步失败" })
    }

    // ---------------- 快递物流（在途/待取包裹自动查最新轨迹，到达驿站自动置待取） ----------------

    private fun runParcels(repo: Repository, d: com.ptu.campus.data.AppData): Result {
        val app = repo.appContext()
        // ① 已登录快递100 账号：先拉「我的查件」全平台列表并入包裹列表（新增/更新承运商，保留已有取件码与状态）。
        var list = d.parcels
        var added = 0
        var accountNote = ""
        var authLost = false
        if (Kd100Client.isLoggedIn(app)) {
            val kd = runCatching { Kd100Client.syncList(app) }.getOrNull()
            if (kd == null) {
                accountNote = "快递100 列表读取异常"
            } else if (kd.ok) {
                val merged = Kd100Client.mergeAccount(list, kd.value.orEmpty())
                list = merged.first
                added = merged.second
                accountNote = "快递100 账号 ${kd.value.orEmpty().size} 件（新增 $added）"
            } else if (kd.code == "AUTH") {
                authLost = true
                accountNote = "快递100 登录已失效，请重新登录"
            } else {
                accountNote = "快递100 列表失败：${kd.message}"
            }
        }
        val active = list.filter { it.tracking.length >= 8 && (it.status == "TRANSIT" || it.status == "PICKUP" || it.status == "DELIVERING") }
        if (active.isEmpty()) {
            if (list !== d.parcels) repo.update { it.copy(parcels = list) }
            return Result("快递物流", !authLost && accountNote != "快递100 列表读取异常", if (accountNote.isNotBlank()) "$accountNote；无在途包裹" else "无在途包裹，跳过")
        }
        var changed = 0
        var failed = 0
        for (p in active) {
            val r = runCatching { ParcelTracker.query(p.tracking, if (p.carrier.isBlank()) "" else ParcelTracker.codeOf(p.carrier), "") }.getOrNull()
            if (r == null || !r.ok) { failed++; continue }
            val beforeItem = list.firstOrNull { it.id == p.id }
            val before = beforeItem?.status
            // 自动查询只更新状态与轨迹摘要，保留已有的驿站名、平台名与取件码
            val merged = ParcelTracker.merge(list, r, p.platform)
            val after = merged.firstOrNull { it.tracking.equals(p.tracking, true) }
            list = merged.map { item ->
                if (item.tracking.equals(p.tracking, true) && beforeItem != null) {
                    item.copy(
                        station = if (beforeItem.station.isBlank() || beforeItem.station == "未知驿站 / 待确认" || beforeItem.station == "待轨迹确认") item.station else beforeItem.station,
                        pickupCode = beforeItem.pickupCode.ifBlank { item.pickupCode },
                        platform = beforeItem.platform,
                    )
                } else item
            }
            if (after != null && after.status != before) changed++
        }
        repo.update { cur ->
            // 其它源（如快递100 账号列表）在本轮期间可能已写入新包裹：按单号合并，只覆盖本轮刷新过的条目
            val touched = active.map { it.tracking.uppercase() }.toSet()
            val latestByNum = list.associateBy { it.tracking.uppercase() }
            val kept = cur.parcels.filterNot { it.tracking.uppercase() in touched }
            val refreshed = cur.parcels.filter { it.tracking.uppercase() in touched }.map { latestByNum[it.tracking.uppercase()] ?: it }
            cur.copy(parcels = refreshed + kept.filter { it.tracking.uppercase() !in refreshed.map { r -> r.tracking.uppercase() }.toSet() })
        }
        val head = if (accountNote.isNotBlank()) "$accountNote；" else ""
        return Result("快递物流", failed == 0 && !authLost, head + "${active.size} 件在途，状态更新 $changed 件" + if (failed > 0) "，$failed 件查询失败" else "")
    }
}

/**
 * 定时调度：JobScheduler + 周期任务（默认 2 小时，电量不低时触发、联网即可）。
 * 另加一个一次性任务在每次「立即同步」后重排，用于 App 被杀后系统到点仍能拉起。
 */
object SyncScheduler {
    private const val JOB_ID = 0x50545501
    const val PREFS = "ptu_auto_sync"
    const val KEY_ENABLED = "enabled"
    const val KEY_INTERVAL_HOURS = "interval_hours"

    fun isEnabled(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun intervalHours(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_INTERVAL_HOURS, 2).coerceIn(1, 24)

    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply()
        if (on) schedule(ctx) else cancel(ctx)
    }

    fun setIntervalHours(ctx: Context, hours: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_INTERVAL_HOURS, hours.coerceIn(1, 24)).apply()
        if (isEnabled(ctx)) schedule(ctx)
    }

    /** 重排周期任务（幂等：同一 JOB_ID 覆盖）。 */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val js = app.getSystemService(JobScheduler::class.java) ?: return
        if (!isEnabled(app)) return
        // 自适应间隔：用户设置的是基准值，夜间 / 息屏 / 低电量 / 临近截止各自增减，
        // 同时不超过 JobScheduler 允许的 15 分钟下限。
        val env = runCatching { SyncEnvironment.current(app) }.getOrDefault(SyncEnvironment(hourOfDay = 12))
        val minutes = runCatching {
            SyncPolicy.intervalMinutes(intervalHours(app) * 60, env)
        }.getOrDefault(intervalHours(app) * 60).coerceIn(15, 24 * 60)
        val intervalMs = minutes * 60_000L
        val info = JobInfo.Builder(JOB_ID, ComponentName(app, AutoSyncJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setRequiresBatteryNotLow(true)
            .setPeriodic(intervalMs)
            .setPersisted(true)
            .build()
        runCatching { js.schedule(info) }.onFailure { Log.w(AutoSync.TAG, "schedule failed: ${it.message}") }
    }

    fun cancel(ctx: Context) {
        val js = ctx.applicationContext.getSystemService(JobScheduler::class.java) ?: return
        runCatching { js.cancel(JOB_ID) }
    }

    /** 立即请求一次后台同步（不受周期窗口限制，下一次周期照常）。 */
    fun runNow(ctx: Context) {
        val app = ctx.applicationContext
        val js = app.getSystemService(JobScheduler::class.java) ?: return
        val info = JobInfo.Builder(JOB_ID + 1, ComponentName(app, AutoSyncJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setOverrideDeadline(1000L)
            .build()
        runCatching { js.schedule(info) }
    }
}

/** 各数据源最近一次后台同步结果（展示在「自动同步」卡片）。 */
object SyncState {
    private const val PREFS = "ptu_auto_sync_state"
    const val KEY_LAST_RUN = "last_run"
    const val KEY_LAST_SUMMARY = "last_summary"

    fun recordRun(ctx: Context, results: List<AutoSync.Result>) {
        val done = results.filter { it.message != "未登录，跳过" && it.message != "未绑定水电账号，跳过" && it.message != "无在途包裹，跳过" }
        val summary = (if (done.isEmpty()) results else done).joinToString("；") { "${it.source} ${if (it.ok) "✓" else "✗"} ${it.message}" }
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_RUN, System.currentTimeMillis())
            .putString(KEY_LAST_SUMMARY, summary)
            .apply()
    }

    fun lastRun(ctx: Context): Long = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_RUN, 0L)
    fun lastSummary(ctx: Context): String = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_SUMMARY, "").orEmpty()
}

/** JobService：系统到点或 runNow 请求时执行一次全量后台同步。 */
class AutoSyncJobService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        Thread {
            try {
                AutoSync.runAll(applicationContext)
            } catch (e: Throwable) {
                Log.w(AutoSync.TAG, "job failed: ${e.message}")
            } finally {
                // 每次跑完按当时的电量 / 时段 / 截止情况重排下一次，实现自适应间隔
                runCatching { SyncScheduler.schedule(applicationContext) }
                jobFinished(params, false)
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
