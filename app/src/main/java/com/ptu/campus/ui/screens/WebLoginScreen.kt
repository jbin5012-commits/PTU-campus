package com.ptu.campus.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Exam
import com.ptu.campus.data.WebLoginKind
import com.ptu.campus.data.AppData
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuDialog
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import org.json.JSONArray
import org.json.JSONTokener
import java.util.Calendar
import androidx.compose.runtime.rememberCoroutineScope
import com.ptu.campus.data.WanxiaoAuth
import com.ptu.campus.net.WanxiaoClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

/**
 * 内嵌官方登录页（WebView）。
 * 学号/密码/验证码/扫码都在学校或平台的官方页面里完成，本应用不保存账号密码，只保留官方页面的 Cookie 登录态。
 * 登录成功后：
 *  - 学习通：读取当前官方页面上的作业条目，导入「未交作业」
 *  - 教务系统：记录已登录，空教室/考试页面解锁
 *  - 完美校园：记录已登录，热水数据走官方 App / 官网
 *  - 校园网：在认证页里完成认证
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginScreen(vm: AppViewModel, kind: WebLoginKind, onBack: () -> Unit, portalUrlOverride: String = "") {
    if (kind == WebLoginKind.WANXIAO) {
        WanxiaoLoginScreen(vm, onBack)
        return
    }
    val p = PtuTheme.palette
    val ctx = LocalContext.current

    var portalInput by remember(kind) { mutableStateOf(vm.data.jwPortalUrl) }
    var url by remember(kind, portalUrlOverride) {
        mutableStateOf(
            when {
                portalUrlOverride.isNotBlank() -> portalUrlOverride
                kind == WebLoginKind.JIAOWU -> vm.data.jwPortalUrl
                else -> kind.startUrl
            }
        )
    }
    var needJwUrl by remember(kind) { mutableStateOf(kind == WebLoginKind.JIAOWU && vm.data.jwPortalUrl.isBlank()) }
    var status by remember(kind) { mutableStateOf("官方页面加载中…") }
    var webview by remember(kind) { mutableStateOf<WebView?>(null) }
    var busy by remember(kind) { mutableStateOf(false) }
    // 智慧树：CookieManager 里是否已有登录态（只读页面探测，不暴露值）
    var zhsLoggedIn by remember(kind) { mutableStateOf(kind == WebLoginKind.ZHIHUISHU && hasZhsSession()) }
    var confirmZhsLogout by remember(kind) { mutableStateOf(false) }

    fun extractAssignments(v: WebView) {
        if (busy) return
        busy = true
        status = "正在读取官方页面…"
        v.evaluateJavascript(EXTRACT_JS) { result ->
            val items = parseExtracted(result)
            busy = false
            if (items.isEmpty()) {
                status = "当前页面没有读到作业条目，请在学习通里进入「作业 / 待办」页后再点一次"
            } else {
                vm.mergeChaoxingAssignments(items)
                status = "已读取 ${items.size} 条作业并写入「未交作业」"
            }
        }
    }

    /** 智慧树学生端：抽取「学习任务 / 作业 / 考试」条目，写入统一待办（来源=智慧树）。 */
    fun extractZhs(v: WebView) {
        if (busy) return
        busy = true
        status = "正在读取智慧树页面…"
        v.evaluateJavascript(ZHS_EXTRACT_JS) { result ->
            val out = parseZhsExtracted(result)
            busy = false
            if (out.isEmpty) {
                status = "本页没有读到任务条目，请在智慧树里打开「我的任务 / 考试」后再点一次"
            } else {
                vm.mergeZhihuishuItems(out.assignments, out.exams)
                status = "已读取 ${out.size} 条智慧树待办（${out.assignments.size} 作业 / ${out.exams.size} 考试）"
            }
        }
    }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        TopBar(kind.title, onBack = onBack)

        if (needJwUrl) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(18.dp))
                Text("教务系统地址", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(8.dp))
                Text(
                    "先填学校教务系统（正方/强智等）的登录地址，再在应用内用教务账号登录。地址从学校教务处官网进入后复制。",
                    fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = portalInput,
                    onValueChange = { portalInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("https://...", fontSize = 13.sp) },
                )
                Spacer(Modifier.height(14.dp))
                WebAction("打开教务系统", true, Modifier.fillMaxWidth()) {
                    val u = portalInput.trim().let { if (it.startsWith("http")) it else "https://$it" }
                    if (u.isNotBlank() && u != "https://") {
                        vm.setJwPortalUrl(u)
                        url = u
                        needJwUrl = false
                    } else {
                        vm.note("先填写教务系统地址")
                    }
                }
            }
            return@Column
        }

        // 状态条
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.height(8.dp).padding(end = 6.dp))
            Text(status, fontSize = 12.sp, color = p.textDim, maxLines = 2, modifier = Modifier.weight(1f))
            Text(
                "外部打开",
                fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        runCatching {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.userAgentString = settings.userAgentString + " PTUCampus/1.0"
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString() ?: return false
                            if (!u.startsWith("http")) {
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
                                return true
                            }
                            return false
                        }

                        override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                            val u = loadedUrl.orEmpty()
                            if (u.isNotBlank()) url = u
                            CookieManager.getInstance().flush()
                            val isLoginPage = u.contains("passport") || (u.contains("login") && u.contains("chaoxing")) || u.contains("cas") || u.contains("/sso")
                            when (kind) {
                                WebLoginKind.CHAOXING -> {
                                    if (!isLoginPage && u.contains("chaoxing")) {
                                        status = "检测到学习通登录态，正在读取本页作业…"
                                        view?.let { extractAssignments(it) }
                                    } else {
                                        status = "在下方学习通官方页面登录（支持验证码 / 扫码）"
                                    }
                                }
                                WebLoginKind.JIAOWU -> status = "登录成功后点「我已登录」；空教室与考试页面随即解锁"
                                WebLoginKind.WANXIAO -> status = "在完美校园官方页面登录；余额、水单、充值请在官方 App 内操作"
                                WebLoginKind.PORTAL -> status = "在认证页输入校园网账号密码完成认证"
                                WebLoginKind.ZHIHUISHU -> {
                                    val live = detectZhsSession(u)
                                    if (live) zhsLoggedIn = true
                                    status = if (live || zhsLoggedIn) {
                                        "智慧树已登录 · 会话已保存，下次进入无需重新登录"
                                    } else {
                                        "在下方智慧树官方页面登录（账号密码 / 知到 App 扫码均可）"
                                    }
                                }
                            }
                        }
                    }
                    loadUrl(url)
                    webview = this
                }
            },
            update = { v -> webview = v },
        )

        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (kind) {
                WebLoginKind.CHAOXING -> {
                    WebAction("读取作业", true, Modifier.weight(1f), primary = true) {
                        webview?.let { extractAssignments(it) }
                    }
                    WebAction("已登录 · 完成", true, Modifier.weight(1f)) {
                        // Cookie 读取本身是同步的；导入 + 落盘 + 标记已登录取在 ViewModel 的 IO 协程里做，
                        // 这里只交 Cookie 串，不再无条件 setChaoxingLoggedIn(true)。
                        val header = cxCookieHeader()
                        vm.cxImportWebSession(header)
                        if (header.isBlank()) vm.note("还没有检测到学习通登录态，请先在下方页面完成登录")
                        onBack()
                    }
                }
                WebLoginKind.JIAOWU -> {
                    WebAction("我已登录 · 保存状态", true, Modifier.weight(1f)) {
                        vm.setJwLoggedIn(true)
                        vm.note("教务已登录，空教室与考试已解锁")
                        onBack()
                    }
                }
                WebLoginKind.WANXIAO -> {
                    WebAction("完成登录", true, Modifier.weight(1f)) {
                        vm.setWanxiaoLoggedIn(true)
                        onBack()
                    }
                    WebAction("打开完美校园 App", true, Modifier.weight(1f), primary = true) {
                        val launched = runCatching {
                            ctx.packageManager.getLaunchIntentForPackage("com.newcapec.mobile.ncp")?.let {
                                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(it); true
                            } ?: false
                        }.getOrDefault(false)
                        if (!launched) {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.17wanxiao.com")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                            vm.note("未安装完美校园 App，已打开官方网站")
                        }
                    }
                }
                WebLoginKind.PORTAL -> {
                    WebAction("完成", true, Modifier.weight(1f)) { onBack() }
                }
                WebLoginKind.ZHIHUISHU -> {
                    WebAction("读取待办", true, Modifier.weight(1f)) {
                        webview?.let { extractZhs(it) }
                    }
                    WebAction(if (zhsLoggedIn) "退出登录" else "已登录 · 完成", true, Modifier.weight(1f), primary = true) {
                        if (zhsLoggedIn) {
                            confirmZhsLogout = true
                        } else {
                            zhsLoggedIn = hasZhsSession()
                            vm.note(if (zhsLoggedIn) "智慧树会话已保存" else "还没有检测到智慧树登录态")
                            if (zhsLoggedIn) onBack()
                        }
                    }
                }
            }
        }
    }

    if (confirmZhsLogout) {
        PtuDialog(
            onDismissRequest = { confirmZhsLogout = false },
            title = "退出智慧树？",
            text = "将清除本机保存的智慧树网页登录态（Cookie）。课件、任务记录都在智慧树服务器上，不会受影响；下次进入需要重新登录。",
            confirmLabel = "退出登录",
            onConfirm = {
                confirmZhsLogout = false
                clearZhsSession()
                zhsLoggedIn = false
                status = "已退出智慧树，可在下方重新登录"
                webview?.loadUrl(AppData.ZHIHUISHU_LOGIN)
                vm.note("已退出智慧树")
            },
        )
    }
}

@Composable
private fun WebAction(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (primary) p.accent else p.surfaceAlt)
            .clickable { if (enabled) onClick() else Unit }
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (primary) p.onAccent else p.text,
            maxLines = 1,
        )
    }
}

/** 读取页面文字节点里带「作业/测试/截止」的条目。 */
private const val EXTRACT_JS = """
(function(){
  try {
    var out = [], seen = {};
    var nodes = document.querySelectorAll('a,li,div,p,span');
    for (var i = 0; i < nodes.length && out.length < 60; i++) {
      var el = nodes[i];
      if (el.children.length > 5) continue;
      var t = (el.innerText || '').replace(/\s+/g, ' ').trim();
      if (t.length < 3 || t.length > 90) continue;
      if (!/(作业|测试|测验|待做|未交|未提交|截止)/.test(t)) continue;
      if (seen[t]) continue;
      seen[t] = 1;
      var m = t.match(/(\d{4}[-/]\d{1,2}[-/]\d{1,2}(\s+\d{1,2}:\d{2})?)|(\d{1,2}月\d{1,2}日\s*(\d{1,2}:\d{2})?)/);
      out.push({title: t, due: m ? m[0] : ''});
    }
    return JSON.stringify(out);
  } catch (e) { return '[]'; }
})()
"""

/**
 * 智慧树学生端抽取。
 *
 * 在线学堂是 Vue SPA，任务卡片通常是 <li>/<div class="..."> 包着「课程名 + 任务名 + 截止时间」。
 * 这里按文字启发式扫描：课程名取最近的标题节点，任务名取带「章/节/测验/作业/考试/视频」的条目，
 * 截止时间用与 [parseDue] 相同的四种格式。解析失败返回 []，不影响页面本身。
 */
private const val ZHS_EXTRACT_JS = """
(function(){
  try {
    var out = [], seen = {};
    var course = '';
    var heads = document.querySelectorAll('h1,h2,h3,.course-name,.courseName,[class*=courseName]');
    for (var h = 0; h < heads.length; h++) {
      var ht = (heads[h].innerText || '').replace(/\s+/g, ' ').trim();
      if (ht.length >= 2 && ht.length <= 40) { course = ht; break; }
    }
    if (!course) {
      var t0 = (document.title || '').replace(/\s+/g, ' ').trim();
      if (t0 && t0.length <= 40) course = t0;
    }
    var nodes = document.querySelectorAll('li,div,section,a,span,p,td');
    for (var i = 0; i < nodes.length && out.length < 80; i++) {
      var el = nodes[i];
      if (el.children && el.children.length > 6) continue;
      var t = (el.innerText || '').replace(/\s+/g, ' ').trim();
      if (t.length < 3 || t.length > 120) continue;
      if (!/(作业|测验|测试|考试|章节|学习任务|视频|讨论|待完成|未完成|已完成|进行中)/.test(t)) continue;
      if (seen[t]) continue;
      seen[t] = 1;
      var m = t.match(/(\d{4}[-/]\d{1,2}[-/]\d{1,2}(\s+\d{1,2}:\d{2}(:\d{2})?)?)|(\d{1,2}月\d{1,2}日\s*(\d{1,2}:\d{2})?)/);
      out.push({
        course: course,
        title: t.length > 80 ? t.substring(0, 80) : t,
        due: m ? m[0] : '',
        kind: /(考试|测验)/.test(t) ? 'exam' : 'work'
      });
    }
    return JSON.stringify(out);
  } catch (e) { return '[]'; }
})()
"""

private fun parseExtracted(raw: String): List<Assignment> {
    val text = runCatching {
        val v = JSONTokener(raw).nextValue()
        if (v is String) v else raw
    }.getOrDefault("[]")
    val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
    val now = System.currentTimeMillis()
    val out = mutableListOf<Assignment>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val title = o.optString("title").trim()
        if (title.isEmpty() || title.length < 3) continue
        val due = parseDue(o.optString("due"))
        out.add(
            Assignment(
                id = "cx" + (title.hashCode() and 0x7fffffff) + "_" + i,
                subject = "学习通",
                title = if (title.length > 60) title.take(60) else title,
                dueAt = due,
                source = "学习通",
                submitted = false,
            )
        )
    }
    return out.distinctBy { it.title }
}

/**
 * 解析 [ZHS_EXTRACT_JS] 的结果。
 *
 * 只保留带截止时间的条目：没有时间的「已完成」「进行中」之类是状态标签，不该进待办。
 * 考试（kind=exam）放进 [Exam]，其余按作业进 [Assignment]，来源统一标「智慧树」，
 * id 用 title 的稳定哈希，重复读取不会产生重复条目。
 */
private fun parseZhsExtracted(raw: String): ZhsExtracted {
    val text = runCatching {
        val v = JSONTokener(raw).nextValue()
        if (v is String) v else raw
    }.getOrDefault("[]")
    val arr = runCatching { JSONArray(text) }.getOrNull() ?: return ZhsExtracted()
    val assignments = mutableListOf<Assignment>()
    val exams = mutableListOf<Exam>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val title = o.optString("title").trim()
        if (title.length < 3) continue
        val due = parseDue(o.optString("due"))
        if (due <= 0L) continue
        val course = o.optString("course").trim().ifBlank { "智慧树" }
        val isExam = o.optString("kind") == "exam"
        val hash = "zhs" + Integer.toHexString(title.hashCode() and 0x7fffffff)
        if (isExam) {
            val cal = Calendar.getInstance().apply { timeInMillis = due }
            val fmtDate = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
            val fmtTime = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
            exams.add(
                Exam(
                    id = hash + "e",
                    name = title.take(60),
                    date = fmtDate.format(cal.time),
                    start = fmtTime.format(cal.time),
                    end = "",
                    room = "",
                    method = "智慧树考试",
                    source = "智慧树",
                )
            )
        } else {
            assignments.add(
                Assignment(
                    id = hash,
                    subject = course.take(24),
                    title = title.take(60),
                    dueAt = due,
                    source = "智慧树",
                    submitted = false,
                )
            )
        }
    }
    return ZhsExtracted(
        assignments = assignments.distinctBy { it.id },
        exams = exams.distinctBy { it.id },
    )
}

/** 智慧树页面抽出的待办：作业与考试分开，交给 ViewModel 合并。 */
private class ZhsExtracted(
    val assignments: List<Assignment> = emptyList(),
    val exams: List<Exam> = emptyList(),
) {
    val isEmpty: Boolean get() = assignments.isEmpty() && exams.isEmpty()
    val size: Int get() = assignments.size + exams.size
}

private fun parseDue(s: String): Long {
    val t = s.trim()
    if (t.isEmpty()) return 0L
    val now = Calendar.getInstance()
    val candidates = listOf(
        Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})\s+(\d{1,2}):(\d{2})"""),
        Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})"""),
        Regex("""(\d{1,2})月(\d{1,2})日\s*(\d{1,2}):(\d{2})"""),
        Regex("""(\d{1,2})月(\d{1,2})日"""),
    )
    val m = candidates.firstOrNull { it.containsMatchIn(t) }?.find(t) ?: return 0L
    val cal = Calendar.getInstance()
    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
    return when (m.groupValues.size) {
        6 -> {
            cal.set(m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[3].toInt(), m.groupValues[4].toInt(), m.groupValues[5].toInt())
            cal.timeInMillis
        }
        4 -> {
            if (t.contains("月")) {
                cal.set(now.get(Calendar.YEAR), m.groupValues[1].toInt() - 1, m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.groupValues[4].toInt())
            } else {
                cal.set(m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[3].toInt(), 23, 59)
            }
            cal.timeInMillis
        }
        3 -> {
            if (t.contains("月")) {
                cal.set(now.get(Calendar.YEAR), m.groupValues[1].toInt() - 1, m.groupValues[2].toInt(), 23, 59)
            } else {
                cal.set(m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[3].toInt(), 23, 59)
            }
            cal.timeInMillis
        }
        2 -> {
            cal.set(now.get(Calendar.YEAR), m.groupValues[1].toInt() - 1, m.groupValues[2].toInt(), 23, 59)
            cal.timeInMillis
        }
        else -> 0L
    }
}


@Composable
private fun WanxiaoLoginScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    var phone by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    // 不 remember：用户在完美校园页刚改过 deviceId 再点进来，发码和登录都必须用最新值。
    val deviceId = WanxiaoClient.deviceId(ctx)
    val usingOfficial = WanxiaoClient.isUsingOfficialDeviceId(ctx)
    var status by remember { mutableStateOf("输入手机号获取短信验证码，验证通过即登录（未注册手机号会自动注册）") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun sendSms() {
        if (busy) return
        if (phone.trim().length < 11) { status = "请先填写 11 位手机号"; return }
        busy = true
        status = "正在发送短信验证码…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { WanxiaoClient.sendSmsCode(phone.trim(), deviceId) }
                    .getOrElse { WanxiaoClient.Result(false, message = it.message ?: it.javaClass.simpleName) }
            }
            busy = false
            status = if (result.ok) "验证码已发送：${result.value.orEmpty()}" else "发送失败：${result.code} ${result.message}"
        }
    }

    fun login() {
        if (busy) return
        if (phone.trim().length < 11 || smsCode.trim().length < 4) { status = "请填写手机号和短信验证码"; return }
        busy = true
        status = "正在验证并登录…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { WanxiaoClient.loginWithSms(phone.trim(), smsCode.trim(), deviceId) }
                    .getOrElse { WanxiaoClient.Result(false, message = it.message ?: it.javaClass.simpleName) }
            }
            if (result.ok && result.value != null) {
                val lr = result.value
                val u = lr.user
                val outId = sequenceOf("ecardOutid", "authStuNo", "outid", "outId", "stuNo", "userSn", "account")
                    .map { u.optString(it) }.firstOrNull { it.isNotBlank() }.orEmpty()
                vm.setWanxiaoAuth(WanxiaoAuth(
                    token = lr.token, deviceId = deviceId, phone = phone.trim(),
                    accountId = outId, school = u.optString("customName_"),
                    displayName = u.optString("name"),
                ))
                busy = false
                vm.note("完美校园已登录")
                onBack()
            } else {
                busy = false
                status = "失败：${result.code} ${result.message}"
            }
        }
    }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        TopBar("完美校园登录", onBack = onBack)
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 30.dp).verticalScroll(rememberScrollState())) {
            Text(status, fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() }.take(11) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("手机号") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(smsCode, { smsCode = it.filter { c -> c.isDigit() }.take(6) }, Modifier.weight(1f), singleLine = true, label = { Text("短信验证码") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                WebAction(if (busy) "…" else "获取验证码", !busy) { sendSms() }
            }
            Spacer(Modifier.height(12.dp))
            WebAction(if (busy) "处理中…" else "短信登录", !busy, Modifier.fillMaxWidth(), primary = true) { login() }
            Spacer(Modifier.height(12.dp))
            Text(
                "当前 deviceId：$deviceId（" + (if (usingOfficial) "官方 App 标识，与官方 App 同设备，不会互挤" else "本机随机 UUID，登录会顶掉官方 App；可在完美校园页填入官方 App 的 deviceId") + "）",
                fontSize = 11.sp, color = if (usingOfficial) p.green else p.amber, lineHeight = 16.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text("协议端点 https://app.17wanxiao.com/campus/（appCode=M002）。登录成功后保存本次会话 session uuid，用于 H5 智能水电授权与 YKT 查询。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
        }
    }
}

// ---------------- 智慧树会话判定 ----------------

/**
 * 智慧树登录态 Cookie。
 *
 * 空白会话不是凭证，登录成功的标志是服务端下发 CASTGC 或 CASLOGIN
 * （passport.zhihuishu.com 的 CAS 单点登录票据）。只读名字，不读取、不打印值。
 */
private val ZHS_SESSION_COOKIES = setOf("CASTGC", "CASLOGIN", "JSESSIONID", "SESSION")

private const val ZHS_COOKIE_URL = "https://onlineweb.zhihuishu.com/onlinestudentweb/main"

/**
 * 是否已建立智慧树登录态。
 *
 * 纯本地读 CookieManager，不发请求：进入页面即可判断，离线也不阻塞。
 * 这里只看「有没有登录票据」，不校验有效性；票据过期时页面自己会退回登录页，
 * [detectZhsSession] 会在那时把状态纠正回来。
 */
internal fun hasZhsSession(): Boolean = runCatching {
    val cookies = CookieManager.getInstance().getCookie(ZHS_COOKIE_URL).orEmpty()
    cookies.split(';').map { it.substringBefore('=').trim() }.any { it in ZHS_SESSION_COOKIES }
}.getOrDefault(false)

/**
 * 按页面落点纠正登录态。
 *
 * 登录成功的判据有两个，任一成立即可：加载到了在线学堂主站（不是 passport 登录页），
 * 或 CookieManager 里出现了票据。登录页转场时 URL 会短暂停在 passport，
 * 所以只在明确落在 onlineweb 时才置真，避免把成功判成失败。
 */
internal fun detectZhsSession(url: String): Boolean {
    val landedOnPortal = url.contains("onlineweb.zhihuishu.com") &&
        !url.contains("/login", ignoreCase = true)
    return landedOnPortal || hasZhsSession()
}

/** 清除本机智慧树网页登录态，并同步清掉 WebView 内存里的会话与缓存凭据。 */
internal fun clearZhsSession() {
    runCatching {
        val mgr = CookieManager.getInstance()
        mgr.getCookie(ZHS_COOKIE_URL).orEmpty()
            .split(';')
            .mapNotNull { part ->
                val name = part.substringBefore('=', "").trim()
                if (name.isBlank()) null else name
            }
            .forEach { name ->
                // host-only 与带点域两种写法都要删，否则残留的域 Cookie 会让退出失效。
                mgr.setCookie(ZHS_COOKIE_URL, "$name=; Max-Age=0; path=/")
                mgr.setCookie(ZHS_COOKIE_URL, "$name=; Max-Age=0; path=/; domain=.zhihuishu.com")
                mgr.setCookie(ZHS_COOKIE_URL, "$name=; Max-Age=0; path=/; domain=passport.zhihuishu.com")
            }
        mgr.flush()
    }
}
