package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import android.content.Context
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 学习通（超星）真实客户端。
 *
 * 协议来自官方网页登录流程与 2026-12 真实账号实测：
 *  - 登录：GET passport2.chaoxing.com/login?fid=<fid> 取会话 → POST /fanyalogin
 *          （fid、uname=AES(账号)、password=AES(密码)、refer、t=true…；AES-128-CBC/PKCS7，固定 key/iv）
 *          成功 {"status":true,"url":"https%3A%2F%2Fi.chaoxing.com"}，会话走 Set-Cookie；
 *          失败 {"status":false,"msg2":"用户名或密码错误"}。旧 /api/login 已对真实账号失效，不再使用。
 *          随后 GET passport2.chaoxing.com/api/cookies?fid=<fid> 把会话同步到业务域（best effort）。
 *  - 会话校验：GET mooc1-api.chaoxing.com/mycourse/studentcourse，未登录 302 到 passport2 登录页。
 *  - 课程：GET mooc2-ans.chaoxing.com/mooc2-ans/visit/courses/list（HTML 课程卡片，14 门实测）。
 *  - 作业：GET mooc1-api.chaoxing.com/phone/moocAnalysis/workList?courseId=&classId=（HTML <dt> 列表）；
 *          未提交项的截止时间逐个 GET 详情页 work/phone/task-work?... 取 aria-label="截止时间…"。
 *  - 考试：GET mooc1-api.chaoxing.com/phone/moocAnalysis/examList?courseId=&classId=（HTML <tr>，只含已发布/已交任务）。
 *
 * 返回体解析在 [ChaoxingParser]（纯函数，单测覆盖）；本类只负责会话、请求与聚合。
 */
class ChaoxingClient private constructor(context: Context) {

    private val store = CookieStore(context.applicationContext)

    /** 截止时间缓存：键为 courseId|detailPath，值为截止时间戳；只缓存 >0 的结果。 */
    private val deadlineCache = DeadlineCache(context.applicationContext)

    /** 最近一次 sync 的网络耗时与请求计数，供界面显示。 */
    @Volatile var lastElapsedMs: Long = 0L
    @Volatile var lastDetailFetched: Int = 0
    @Volatile var lastDetailCached: Int = 0

    private val jar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = store.merge(cookies)

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store.all().filter { it.matches(url) }
    }

    private val http: OkHttpClient = HttpClients.builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .cookieJar(jar)
        .build()

    /** 判断「是否被重定向到登录页」需要关掉自动跟随。 */
    private val manualHttp: OkHttpClient = http.newBuilder().followRedirects(false).build()

    /**
     * 并发拉取课程 / 作业 / 考试的线程池（OkHttp 连接池 + CookieStore 同步写均线程安全）。
     *
     * 原来是 `private val`：每次 `ChaoxingClient.open()` 都新建一个 6 线程池，而客户端本身是
     * 一次同步用完即弃的，池却**从来没人 shutdown**——工作线程持有 executor 引用，池不会随客户端
     * 被回收。定时同步每跑一次就多留几条 `cx-sync` 线程。改成进程内共享一个池，线程数封顶 6。
     */
    private val pool: ExecutorService get() = sharedPool

    // ---------------- 数据模型 ----------------

    data class LoginOutcome(val ok: Boolean, val message: String)

    data class CxCourse(val courseId: String, val classId: String, val name: String, val teacher: String = "")

    /**
     * 会话校验的三态。
     *
     * 以前只有 Boolean：网络超时、5xx、DNS 失败与「服务端明确说未登录」被一律当成未登录，
     * 于是断网 / 弱网时同步一次就把本地登录态抹掉（界面自动退回未登录）。
     * 现在只有 [EXPIRED] 才允许登出，[UNKNOWN] 必须保留本地会话。
     */
    enum class SessionCheck(val loggedIn: Boolean?) {
        /** 服务端确认已登录。 */
        OK(true),

        /** 服务端明确回到登录页（302 → passport2 登录页）：确定失效。 */
        EXPIRED(false),

        /** 网络错误 / 超时 / 5xx / 响应不可判定：暂时不可用，保留本地会话。 */
        UNKNOWN(null),
        ;

        val isExpired: Boolean get() = this == EXPIRED
    }

    data class CxAssignment(
        val id: String,
        val subject: String,
        val title: String,
        val dueAt: Long,
        /** true = 已提交（待批阅 / 已完成），false = 待做。 */
        val submitted: Boolean = false,
        /** taskrefId，用于详情页去重；没有则为空。 */
        val taskRef: String = "",
        /** 详情页相对路径（含 enc_task），用于取真实截止时间。 */
        val detailPath: String = "",
        /** 已提交时的得分文本，未提交为空。 */
        val score: String = "",
        /** 列表里显示的日期文本（可能是「长期有效」或提交日期）。 */
        val listDate: String = "",
    )

    data class CxExam(
        val id: String,
        val name: String,
        val subject: String,
        val startAt: Long,
        val endAt: Long,
        val room: String,
    )

    data class SyncOutcome(
        val ok: Boolean,
        val assignments: List<CxAssignment>,
        val exams: List<CxExam>,
        val courses: List<CxCourse>,
        val errors: List<String>,
        val syncedAt: Long,
        /**
         * 服务端**明确**判定会话失效（302 → passport2 登录页）。
         *
         * 默认 false：网络异常、超时、5xx 甚至解析异常产生的失败都保留本地登录态，
         * 调用方据此决定「是否登出」，绝不能拿 ok=false 当未登录。
         */
        val sessionExpired: Boolean = false,
    )

    // ---------------- 会话 ----------------

    fun login(fid: String, user: String, pwd: String): LoginOutcome {
        if (fid.isBlank() || user.isBlank() || pwd.isBlank()) return LoginOutcome(false, "学校 ID、账号、密码都要填")
        val loginPage = "$PASSPORT/login?fid=$fid&refer=https%3A%2F%2Fi.chaoxing.com"
        val referer = loginPage
        // ① 先取登录页，拿 JSESSIONID / route，服务端按会话校验表单来源。
        runCatching { get(loginPage.toHttpUrl()) }
        // ② 账号与密码都做 AES-128-CBC/PKCS7（key=iv 固定）后 Base64，再走 fanyalogin 表单。
        val unameEnc = runCatching { CxAes.encrypt(user) }.getOrNull()
            ?: return LoginOutcome(false, "登录参数加密失败")
        val pwdEnc = runCatching { CxAes.encrypt(pwd) }.getOrNull()
            ?: return LoginOutcome(false, "登录参数加密失败")
        val form = okhttp3.FormBody.Builder()
            .add("fid", fid)
            .add("uname", unameEnc)
            .add("password", pwdEnc)
            .add("refer", "https%3A%2F%2Fi.chaoxing.com")
            .add("t", "true")
            .add("forbidotherlogin", "0")
            .add("validate", "")
            .add("doubleFactorLogin", "0")
            .add("independentId", "0")
            .add("independentNameId", "0")
            .build()
        val req = Request.Builder()
            .url("$PASSPORT/fanyalogin".toHttpUrl())
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("Origin", PASSPORT)
            .header("X-Requested-With", "XMLHttpRequest")
            .post(form)
            .build()
        // body.string() 之后显式 close：CookieJar.saveFromResponse 只在 body 关闭时回调，
        // 不关就等于「登录成功但 Cookie 没进 jar」，下一次请求立刻回到未登录。
        val text = runCatching {
            http.newCall(req).execute().use { resp ->
                try { resp.body?.string().orEmpty() } finally { resp.body?.close() }
            }
        }.getOrElse { return LoginOutcome(false, "网络错误：${it.message ?: it::class.java.simpleName}") }
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: return LoginOutcome(false, "登录接口返回异常：${text.take(80)}")
        val ok = obj.optBoolean("status", false) || obj.optString("status") == "true" || obj.optInt("status", 0) == 1
        if (!ok) {
            val msg = obj.optString("msg2").ifBlank { obj.optString("msg") }.ifBlank { "账号或密码错误" }
            return LoginOutcome(false, msg)
        }
        // ③ 登录成功：Cookie 必须以**同步**方式落盘，并让会话代次 +1。
        //    旧写法 fanyalogin 的响应体读完就 `use{}` 关了，OkHttp 的 CookieJar.saveFromResponse
        //    要等 body 关闭才回调，merge 又是异步 apply()；随后进入同步时若进程被杀 /
        //    WebView 刷新 / 另一路同步先读了旧 Cookie，登录就白做了。
        store.flush()
        // ④ 把 passport2 的会话同步到各业务域（部分账号该接口返回“无访问权限”，不阻断登录）。
        runCatching { get("$PASSPORT/api/cookies?fid=$fid".toHttpUrl()) }
        store.flush()
        when (checkSession()) {
            SessionCheck.OK -> Unit
            // 暂时不可用（断网 / 超时 / 5xx）不能把刚登录的会话否掉：Cookie 已落盘，等网好了直接用。
            SessionCheck.UNKNOWN -> {}
            SessionCheck.EXPIRED ->
                return LoginOutcome(false, "登录响应成功，但会话未生效（学校可能要求验证码或单点登录，请用网页模式）")
        }
        // 会话代次 +1：此前发起的同步 / 课程加载看到代次变化就会丢弃自己的旧结果。
        store.bumpEpoch()
        return LoginOutcome(true, "登录成功")
    }

    /** 退出登录：清 Cookie 并让会话代次 +1，正在跑的同步不会把「已退出」改回「已登录」。 */
    fun logout() {
        store.clear()
        store.flush()
        store.bumpEpoch()
    }

    /** 登录态代次：每次成功登录 / 退出登录自增，用来判断随后启动的异步任务是否已经过时。 */
    fun loginEpoch(): Long = store.epoch()

    fun clearDeadlineCache() = deadlineCache.clear()

    /**
     * 用 mooc1-api 的受保护页面判断会话是否仍然有效（三态）：
     *  - 已登录：200，或 302 到 i.mooc.chaoxing.com/space/index.shtml（实测）。
     *  - 未登录：302 到 passport2.chaoxing.com/login 或 passport2.chaoxing.com/mooc.jsp。
     *  - HTTP 5xx / 429：服务端暂时不可用，不能据此判未登录。
     *  - 网络异常（超时、DNS、TLS）：同样只是「暂时不可用」。
     */
    fun checkSession(): SessionCheck = try {
        val req = Request.Builder().url("$MOOC_API/mycourse/studentcourse").header("User-Agent", UA).build()
        manualHttp.newCall(req).execute().use { resp ->
            when {
                resp.code in 200..299 -> SessionCheck.OK
                resp.isRedirect -> {
                    val loc = resp.header("Location").orEmpty().lowercase()
                    // 已登录跳到个人空间；未登录跳到 passport2 登录页。注意登录后跳转串的 burl 里也会带 passport2，只看主机部分。
                    val host = runCatching { loc.toHttpUrl().host }.getOrDefault("")
                    when {
                        loc.isBlank() || host.isBlank() -> SessionCheck.UNKNOWN
                        host == "passport2.chaoxing.com" -> SessionCheck.EXPIRED
                        else -> SessionCheck.OK
                    }
                }
                resp.code == 401 || resp.code == 403 -> SessionCheck.EXPIRED
                else -> SessionCheck.UNKNOWN
            }
        }
    } catch (t: Throwable) {
        // IOException（超时 / 断网）/ TLS / 取消：本地会话照旧可用，不能据此登出。
        SessionCheck.UNKNOWN
    }

    fun sessionValid(): Boolean = checkSession() == SessionCheck.OK

    fun hasCookies(): Boolean = store.all().isNotEmpty()

    /**
     * 网页模式兜底：WebView 登录成功后把 CookieManager 里 i.chaoxing.com 的 Cookie 串导进来，
     * 手机接口复用同一会话（学校开验证码时走这条路）。
     */
    fun importCookieHeader(header: String) {
        if (header.isBlank()) return
        val cookies = header.split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) return@mapNotNull null
            val name = part.substring(0, i).trim()
            val value = part.substring(i + 1).trim()
            if (name.isEmpty()) return@mapNotNull null
            runCatching {
                Cookie.Builder().name(name).value(value).domain(".chaoxing.com").path("/").build()
            }.getOrNull()
        }
        store.merge(cookies)
        store.flush()
        store.bumpEpoch()
    }

    // ---------------- 课程 / 作业 / 考试 ----------------

    fun courses(): List<CxCourse> {
        val html = runCatching { get("$MOOC_ANS/mooc2-ans/visit/courses/list".toHttpUrl()) }.getOrDefault("")
        val parsed = ChaoxingParser.parseCourses(html)
        if (parsed.isNotEmpty()) return parsed
        val alt = runCatching { get("$MOOC_API/mycourse/studentcourse".toHttpUrl()) }.getOrDefault("")
        return ChaoxingParser.parseCourses(alt)
    }

    /** 拉取全部课程下的未交作业 + 考试；单课程失败只记错误，不影响其它课程。 */
    fun sync(maxCourses: Int = 24): SyncOutcome {
        val startedAt = System.currentTimeMillis()
        val errors = mutableListOf<String>()
        val check = checkSession()
        if (check.isExpired) {
            return SyncOutcome(
                false, emptyList(), emptyList(), emptyList(),
                listOf("学习通登录已过期，请重新登录"), System.currentTimeMillis(),
                sessionExpired = true,
            )
        }
        // 暂时不可用（断网 / 超时 / 5xx）：保留本地会话，只报可重试的错误。
        if (check == SessionCheck.UNKNOWN) {
            return SyncOutcome(
                false, emptyList(), emptyList(), emptyList(),
                listOf("网络暂时不可用，学习通登录状态已保留，请稍后重试"), System.currentTimeMillis(),
            )
        }
        val courses = runCatching { courses() }.getOrElse {
            errors += "课程列表读取失败：${it.message ?: it::class.java.simpleName}"
            emptyList()
        }
        val targets = courses.take(maxCourses)
        // ① 所有课程的作业列表 + 考试列表一次并发发出（原来 14 门课 × 2 = 28 个串行请求）。
        val errLock = Any()
        val workFs = targets.map { c ->
            c to pool.submit(Callable {
                runCatching {
                    get("$MOOC_API/phone/moocAnalysis/workList?courseId=${c.courseId}&classId=${c.classId}".toHttpUrl())
                }.getOrElse {
                    synchronized(errLock) { errors += "${c.name}：作业读取失败（${it.message ?: "网络错误"}）" }
                    ""
                }
            })
        }
        val examFs = targets.map { c ->
            c to pool.submit(Callable {
                runCatching {
                    get("$MOOC_API/phone/moocAnalysis/examList?courseId=${c.courseId}&classId=${c.classId}".toHttpUrl())
                }.getOrElse {
                    synchronized(errLock) { errors += "${c.name}：考试读取失败（${it.message ?: "网络错误"}）" }
                    ""
                }
            })
        }
        // ② 解析作业列表；未提交项的真实截止时间先查本地缓存，未命中才排队取详情页（每门课最多 MAX_DETAIL_FETCH 个，全部并发）。
        val parsedPerCourse = targets.mapIndexed { idx, c ->
            val workText = runCatching { workFs[idx].second.get(40, TimeUnit.SECONDS) }.getOrDefault("")
            c to if (workText.isNotBlank()) ChaoxingParser.parseAssignments(workText, c.name) else emptyList()
        }
        var cached = 0
        val assignments = mutableListOf<CxAssignment>()
        val detailFs = ArrayList<Triple<Int, Int, java.util.concurrent.Future<Long>>>()
        parsedPerCourse.forEach { (c, parsed) ->
            var perCourse = 0
            parsed.forEach assignmentLoop@{ a ->
                if (a.submitted || a.detailPath.isBlank()) {
                    assignments += a
                    return@assignmentLoop
                }
                val key = c.courseId + "|" + a.detailPath
                val hit = deadlineCache.get(key)
                if (hit > 0L) {
                    cached++
                    assignments += a.copy(dueAt = hit)
                    return@assignmentLoop
                }
                if (perCourse >= MAX_DETAIL_FETCH) {
                    assignments += a
                    return@assignmentLoop
                }
                perCourse++
                val slot = assignments.size
                assignments += a
                detailFs.add(Triple(slot, c.courseId.hashCode(), pool.submit(Callable {
                    val detail = runCatching {
                        val path = if (a.detailPath.startsWith("http")) a.detailPath.toHttpUrl()
                        else "$MOOC_API/${a.detailPath.trimStart('/')}".toHttpUrl()
                        get(path)
                    }.getOrDefault("")
                    val dl = ChaoxingParser.parseWorkDeadline(detail)
                    if (dl > 0L) deadlineCache.put(key, dl)
                    dl
                })))
            }
        }
        for ((slot, _, f) in detailFs) {
            val dl = runCatching { f.get(30, TimeUnit.SECONDS) }.getOrDefault(0L)
            if (dl > 0L) assignments[slot] = assignments[slot].copy(dueAt = dl)
        }
        val fetched = detailFs.size
        val exams = mutableListOf<CxExam>()
        targets.forEachIndexed { idx, c ->
            val examText = runCatching { examFs[idx].second.get(40, TimeUnit.SECONDS) }.getOrDefault("")
            if (examText.isNotBlank()) exams += ChaoxingParser.parseExams(examText, c.name)
        }
        lastElapsedMs = System.currentTimeMillis() - startedAt
        lastDetailFetched = fetched
        lastDetailCached = cached

        val dedupAssignments = assignments
            .filter { it.title.isNotBlank() }
            .distinctBy { it.subject + "|" + it.title }
        val dedupExams = exams
            .filter { it.name.isNotBlank() }
            .distinctBy { it.subject + "|" + it.name + "|" + it.startAt }
        return SyncOutcome(
            ok = true,
            assignments = dedupAssignments,
            exams = dedupExams,
            courses = courses,
            errors = errors.distinct().take(6),
            syncedAt = System.currentTimeMillis(),
        )
    }

    private fun get(url: HttpUrl): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
        http.newCall(req).execute().use { resp -> return resp.body?.string().orEmpty() }
    }

    companion object {
        private const val PASSPORT = "https://passport2.chaoxing.com"
        private const val MOOC_API = "https://mooc1-api.chaoxing.com"
        private const val MOOC_ANS = "https://mooc2-ans.chaoxing.com"
        private const val MAX_DETAIL_FETCH = 16
        const val UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Mobile Safari/537.36"

        /** 会话 Cookie 落到独立 SharedPreferences，进程重启后仍可复用。 */
        class CookieStore(context: Context) {
            private val prefs = context.getSharedPreferences("ptu_cx_session", Context.MODE_PRIVATE)

            /**
             * 登录态代次。SharedPreferences 是进程内共享实例，所以进度条 / 实时同步 / 退出登录
             * 各自 new 出来的客户端看到的是同一个代次，不需要再搞单例。
             */
            fun epoch(): Long = prefs.getLong(KEY_EPOCH, 0L)

            fun bumpEpoch(): Long = synchronized(this) {
                val next = epoch() + 1
                prefs.edit().putLong(KEY_EPOCH, next).apply()
                next
            }

            fun all(): List<Cookie> {
                val raw = prefs.getString(KEY, null) ?: return emptyList()
                val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
                val now = System.currentTimeMillis()
                return (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val name = o.optString("n")
                    val value = o.optString("v")
                    val domain = o.optString("d")
                    val path = o.optString("p", "/")
                    val expires = o.optLong("e", 0L)
                    if (name.isBlank() || domain.isBlank()) return@mapNotNull null
                    if (expires in 1..now) return@mapNotNull null
                    runCatching {
                        Cookie.Builder().name(name).value(value).domain(domain).path(path).apply {
                            if (expires > 0) expiresAt(expires)
                        }.build()
                    }.getOrNull()
                }
            }

            fun merge(cookies: List<Cookie>) {
                if (cookies.isEmpty()) return
                // 读-改-写必须串行：同步线程池里多路 Set-Cookie 并发时要互相合并且不能丢条。
                synchronized(this) {
                    val byKey = LinkedHashMap<String, Cookie>()
                    all().forEach { byKey[it.domain + "|" + it.path + "|" + it.name] = it }
                    cookies.forEach { byKey[it.domain + "|" + it.path + "|" + it.name] = it }
                    val arr = JSONArray()
                    byKey.values.forEach { c ->
                        arr.put(
                            JSONObject()
                                .put("n", c.name).put("v", c.value)
                                .put("d", c.domain).put("p", c.path)
                                .put("e", c.expiresAt)
                        )
                    }
                    prefs.edit().putString(KEY, arr.toString()).apply()
                }
            }

            fun clear() = prefs.edit().remove(KEY).apply()

            /** 立刻把待写的 Cookie 刷到磁盘：登录 / 导入网页会话 / 退出后马上可读，进程被杀也不丢。 */
            fun flush() = runCatching { prefs.edit().commit() }.isSuccess

            companion object {
                private const val KEY = "cookies_v1"
                const val KEY_EPOCH = "login_epoch"
            }
        }

        fun open(context: Context): ChaoxingClient = ChaoxingClient(context)

        /** 进程级共享，daemon 线程不阻塞退出；同步任务最多 6 个并发，两路同时同步也只占这 6 条。 */
        private val sharedPool: ExecutorService = Executors.newFixedThreadPool(6) { r ->
            Thread(r, "cx-sync").apply { isDaemon = true }
        }
    }

    /** 作业截止时间本地缓存：SharedPreferences 存 JSON 对象 { "courseId|detailPath": dueAt }，上限 400 条。 */
    class DeadlineCache(context: Context) {
        private val prefs = context.applicationContext.getSharedPreferences("ptu_cx_deadlines", Context.MODE_PRIVATE)

        @Synchronized
        fun get(key: String): Long = runCatching { JSONObject(prefs.getString(KEY, "{}") ?: "{}").optLong(key, 0L) }.getOrDefault(0L)

        @Synchronized
        fun put(key: String, dueAt: Long) {
            if (dueAt <= 0L) return
            val obj = runCatching { JSONObject(prefs.getString(KEY, "{}") ?: "{}") }.getOrElse { JSONObject() }
            obj.put(key, dueAt)
            if (obj.length() > 400) {
                val now = System.currentTimeMillis()
                val keys = obj.keys().asSequence().toList()
                // 先清掉已过期的，再按插入顺序裁掉最旧的
                keys.filter { obj.optLong(it) in 1 until now }.forEach { obj.remove(it) }
                val remain = obj.keys().asSequence().toList()
                remain.take((remain.size - 400).coerceAtLeast(0)).forEach { obj.remove(it) }
            }
            prefs.edit().putString(KEY, obj.toString()).apply()
        }

        @Synchronized
        fun clear() = prefs.edit().remove(KEY).apply()

        companion object { private const val KEY = "deadlines_v1" }
    }
}

/**
 * 超星 passport2 登录表单用的 AES：AES-128-CBC / PKCS7，key 与 iv 同为固定 16 字节 ASCII，
 * 输出标准 Base64。常量来自 passport2 登录页 login.js（2026-12 实测有效）。
 */
internal object CxAes {
    private val KEY = "u2oh6Vu^HWe4_AES".toByteArray(Charsets.UTF_8)
    private const val TRANSFORM = "AES/CBC/PKCS7Padding"

    fun encrypt(plain: String): String {
        val cipher = javax.crypto.Cipher.getInstance(TRANSFORM)
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(KEY, "AES"),
            javax.crypto.spec.IvParameterSpec(KEY),
        )
        val out = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return android.util.Base64.encodeToString(out, android.util.Base64.NO_WRAP)
    }
}
