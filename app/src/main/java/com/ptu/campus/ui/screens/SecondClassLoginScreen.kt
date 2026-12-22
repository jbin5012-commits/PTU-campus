package com.ptu.campus.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ptu.campus.net.SecondClassClient
import com.ptu.campus.net.SecondClassWechatOauth
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar

/**
 * 给系统默认 UA 补的微信标记。
 *
 * 官方 H5（`wx.cezone.cn`）与微信授权页都按 UA 判断是不是微信内核，
 * 1.9.2 首版把整串 UA 换成官方 H5 的字符串（缺 `Dalvik/2.1.0 (Linux; U; Android …)` 段），
 * 微信侧直接回空文档，WebView 就停在白屏。
 */
private const val WECHAT_UA_SUFFIX = " MicroMessenger/8.0.80.3220(0x28005033) WeChat/arm64 Weixin NetType/WIFI"

/**
 * 第二课堂登录页（1.9.2 改为走微信网页授权）。
 *
 * 1.9.1 的失败原因在官方包还原后已经明确：`/basic/user/student/bind` 同时校验
 * `openId` 与 `headImg`，而当时传的是本机生成的伪 openId 与固定占位头像，
 * 服务端只能回「身份信息不匹配」。
 *
 * 现在的顺序与官方 H5 完全一致：
 *
 * 1. 点「微信授权登录」→ 用受控 WebView 打开**官方 H5 入口** `wx.cezone.cn/wechat/#ptu`；
 *    官方 H5 发现地址栏没有 `code`，会自己 `location.replace` 到
 *    `open.weixin.qq.com/connect/oauth2/authorize?...&redirect_uri=https%3A%2F%2Fwx.cezone.cn%2Fwechat%2F&state=dskt`。
 *    （1.9.2 首版经 `s.docx/ptu` 中转，该域名 2026-12-22 已 NXDOMAIN，页面上报
 *    `net::ERR_CONNECTION_CLOSED`。）
 * 2. 微信里点「允许」→ 跳回 `wx.cezone.cn/wechat/?code=…&state=dskt`：`shouldOverrideUrlLoading`
 *    与 APK 自带的 WebView 客户端同时兜住——一见到 `code` 就取走，并立刻换成真实 openId
 *    （[AppViewModel.loginSecondClassWithWechatCode] → `POST /basic/wechat/{appid}/greet`）。
 *    官方 H5 会在几毫秒内把 `?code` 从地址栏删掉，所以我们在 `onPageStarted` 先把文档停住。
 * 3. 万一官方 H5 抢先跑完（它自己会 `window.location = <后端返回地址>`，带着 `?code` 和
 *    `studentUserId`），探针脚本还能从 `location.href` / `document.referrer` 里捞回 code；
 *    捞不到就退回到下面「从本机旧版微信授权找回」那条路。
 * 4. 学生填学号 + 身份证后六位 → `POST /basic/user/student/bind` 带真实 `openId` / `headImg` → token。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SecondClassLoginScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    var studentNo by rememberSaveable { mutableStateOf("") }
    var idNo by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var authorizing by remember { mutableStateOf(false) }
    var authWebView by remember { mutableStateOf<WebView?>(null) }
    var recovering by remember { mutableStateOf(false) }
    var recoveryStage by remember { mutableStateOf("") }
    var recoveryWebView by remember { mutableStateOf<WebView?>(null) }
    val appCtx = LocalContext.current.applicationContext
    // LocalContext.current 只能在 @Composable 里读，工厂 lambda 不是 composable 作用域。
    val activityCtx = LocalContext.current

    LaunchedEffect(Unit) {
        vm.refreshSecondClassSessionFlag()
        // 上次授权已成功、但学生还没填学号就退出了页面：恢复成「已授权」状态。
        if (vm.scWechat == null && vm.secondClassWechatOpenId().isNotBlank()) {
            vm.restoreSecondClassWechat()
        }
    }
    val working = busy || vm.scLoginBusy || recovering || authorizing
    val wechat = vm.scWechat

    Column(Modifier.fillMaxSize().background(p.bg)) {
        TopBar("第二课堂登录", onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (vm.scHasSession) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.greenSoft).padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = p.green, modifier = Modifier.size(20.dp))
                        Text("第二课堂已登录", color = p.green, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (vm.scBusy) "正在同步学分与活动…" else "会话已保存在本机。返回第二课堂页面即可查看已同步的数据；如果长时间没更新，点下面的「重新同步」。",
                        color = p.textDim,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
                GlassButton("重新同步", onClick = { vm.syncSecondClass() }, enabled = !vm.scBusy, modifier = Modifier.fillMaxWidth())
                GlassButton("返回第二课堂", onClick = onBack, modifier = Modifier.fillMaxWidth())
                GlassButton(
                    "退出并重新登录",
                    onClick = { vm.secondClassSignOut(); busy = false; error = "" },
                    enabled = !vm.scBusy,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    if (wechat != null) "第 2 步 · 填写学号" else "第 1 步 · 微信授权",
                    color = p.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (wechat != null) {
                        "微信授权已完成，接下来只需填写学号与身份证号后六位，学校接口就会把这次授权绑到你的学分账号上。学号与证件号不落盘。"
                    } else {
                        "先点下面的「微信授权登录」，在微信里同意授权；回到本页后再填学号与身份证号后六位。授权只用来确认账号归属，不会读取聊天等任何其它信息。"
                    },
                    color = p.textDim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                if (wechat != null) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.greenSoft).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = p.green, modifier = Modifier.size(18.dp))
                        Text(
                            if (wechat.nickname.isNotBlank()) "已授权：${wechat.nickname}" else "微信授权已完成",
                            color = p.green,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                PtuTextField(
                    value = studentNo,
                    onValueChange = { v ->
                        studentNo = v.filterNot { it.isWhitespace() }.take(20)
                        error = ""
                    },
                    label = "学号",
                    placeholder = "例如 2023…",
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth(),
                )
                PtuTextField(
                    value = idNo,
                    onValueChange = { v ->
                        idNo = v.filter { it.isDigit() || it == 'x' || it == 'X' }.take(6)
                        error = ""
                    },
                    label = "身份证号后六位",
                    placeholder = "例如 12345X",
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error.isNotBlank()) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.amberSoft).padding(12.dp),
                    ) {
                        Text(error, color = p.danger, fontSize = 13.sp, lineHeight = 19.sp)
                        if (error.contains("身份信息不匹配") || error.contains("其他微信用户")) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "服务端把「微信授权 + 学号 + 证件后六位」当成一个人来核对：常见原因是学号与证件对不上，" +
                                    "或者这个学号早在官方微信里绑过另一个微信。前者请核对后重试，" +
                                    "后者请用下面的「从本机旧版微信授权找回」复用旧的授权记录。",
                                color = p.text,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                }
                // 第 1 步：微信网页授权。授权页必须在微信内置浏览器里完成，所以这里直接开 WebView；
                // 一旦回跳地址里出现 code，就立刻取走（官方 H5 紧接着会把 ?code 从地址栏删掉）。
                GlassButton(
                    when {
                        authorizing -> "等待微信授权…"
                        wechat != null -> "重新微信授权"
                        else -> "微信授权登录"
                    },
                    onClick = {
                        error = ""
                        authorizing = true
                    },
                    enabled = !working && !vm.scLoginBusy,
                    modifier = Modifier.fillMaxWidth(),
                )
                val pendingCode = remember { arrayOf("") }
                // 上次停在白屏时记录下来，下次优先直接跳 open.weixin.qq.com（见 shippedUrl）。
                val prefs = remember { appCtx.getSharedPreferences("ptu_second_class_auth", Context.MODE_PRIVATE) }
                val shippedUrl = remember { arrayOf(prefs.getString("oauth_redirect", "").orEmpty()) }
                if (authorizing) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.accentSoft).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                            Text(
                                "正在打开微信授权页；看到「授权 / 允许」点一下，完成会自动返回",
                                color = p.textDim,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        Box(Modifier.fillMaxWidth().height(360.dp).clip(RoundedCornerShape(10.dp))) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { _ ->
                                    // 必须用 Activity 上下文：applicationContext 起 WebView 时
                                    // 既没有能弹授权的窗口，也读不到微信内嵌的账号态。
                                    createAuthWebView(
                                        ctx = activityCtx,
                                        shippedUrl = shippedUrl,
                                        prefs = prefs,
                                        onCode = { code ->
                                            authorizing = false
                                            busy = true
                                            vm.loginSecondClassWithWechatCode(code) { message ->
                                                busy = false
                                                if (message != null) error = message
                                            }
                                        },
                                        onError = { message ->
                                            authorizing = false
                                            error = message
                                        },
                                    ).also { authWebView = it }
                                },
                                update = { authWebView = it },
                            )
                        }
                        GlassButton(
                            "页面空白？换一条路重试",
                            onClick = {
                                error = ""
                                authWebView?.loadUrl(SecondClassWechatOauth.authorizeUrl())
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        GlassButton(
                            "取消授权",
                            onClick = {
                                authorizing = false
                                authWebView?.apply {
                                    stopLoading()
                                    loadUrl("about:blank")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                // 第 2 步：填学号完成绑定。
                GlassButton(
                    when {
                        busy || vm.scLoginBusy -> "正在绑定…"
                        wechat == null -> "请先完成微信授权"
                        else -> "绑定并同步"
                    },
                    onClick = {
                        when {
                            wechat == null -> error = "请先点「微信授权登录」，完成微信授权后再填学号"
                            studentNo.isBlank() -> error = "请输入学号"
                            idNo.isBlank() -> error = "请输入身份证号后六位"
                            else -> {
                                error = ""
                                busy = true
                                vm.loginSecondClassBind(studentNo, idNo) { message ->
                                    busy = false
                                    if (message != null) error = message
                                }
                            }
                        }
                    },
                    enabled = !busy && !vm.scLoginBusy,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (recovering) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.accentSoft).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                        Text(
                            recoveryStage.ifBlank { "正在读取旧版微信授权…" },
                            color = p.textDim,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                    // 只借用系统的 wx.cezone.cn localStorage，不显示页面。静态 JS 资源不会被 H5 路由重定向。
                    Box(Modifier.fillMaxWidth().height(1.dp)) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        userAgentString = SecondClassClient.UA
                                    }
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    var handled = false
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageFinished(view: WebView, url: String?) {
                                            if (handled) return
                                            handled = true
                                            val script = """(function(){try{return {wxUser:localStorage.getItem('wxUser'),lgInfo:localStorage.getItem('lgInfo'),tokenConfig:localStorage.getItem('token.config')};}catch(e){return {error:String(e)};}})()"""
                                            view.evaluateJavascript(script) { raw ->
                                                recoveryStage = "正在用官方授权恢复会话…"
                                                vm.recoverSecondClassLegacySession(raw.orEmpty()) { message ->
                                                    recovering = false
                                                    recoveryStage = ""
                                                    error = message.orEmpty()
                                                }
                                            }
                                        }

                                        override fun onReceivedError(
                                            view: WebView,
                                            request: WebResourceRequest,
                                            err: WebResourceError,
                                        ) {
                                            if (handled || !request.isForMainFrame) return
                                            handled = true
                                            recovering = false
                                            recoveryStage = ""
                                            error = "读取旧版本地授权失败：${err.description}"
                                        }
                                    }
                                    loadUrl(SecondClassClient.WEB_BASE + "/wechat/static/js/manifest.30fd544bd544e5d45576.js")
                                    recoveryWebView = this
                                }
                            },
                            update = { recoveryWebView = it },
                        )
                    }
                }
                GlassButton(
                    when {
                        recovering -> "正在找回旧版授权…"
                        else -> "从本机旧版微信授权找回"
                    },
                    onClick = {
                        if (!working) {
                            error = ""
                            recoveryStage = "正在读取旧版微信授权…"
                            recovering = true
                        }
                    },
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "找回只读取本机旧版 WebView 里的 wxUser.openId（不会把 openId 或旧 token 写入日志），再用它向学校官方接口换新会话；登录成功后本机只保存新 token 与学生 id。若提示「身份信息不匹配」，请核对学号与身份证号后六位。",
                    color = p.textDim,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
            }

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.accentSoft).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = p.accent, modifier = Modifier.size(16.dp))
                Text(
                    "本应用对第二课堂只读：报名、签到、评价、收藏仍请到官方页面由本人操作。会话失效时会提示重新登录。",
                    color = p.textDim,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            recoveryWebView?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            recoveryWebView = null
            authWebView?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            authWebView = null
        }
    }
}

/**
 * 建一个只用来完成微信网页授权的 WebView。
 *
 * 关键点（都是 1.9.2 首版踩过的坑）：
 *
 *  - **必须用 Activity 上下文**。`applicationContext` 起 WebView，微信的回调页拿不到
 *    能承接授权的窗口，很多机型直接报 `ERR_CONNECTION_CLOSED`。
 *  - 默认 UA 只补微信标记，不整串替换：微信侧按 UA 判断是不是微信内核。
 *  - `onPageStarted` 里 `stopLoading()` + 取 code。官方 H5 一进回调页就
 *    `location.replace` 把 `?code` 抹掉，再异步发 `/greet`；我们抢在这一跳之前把文档停住，
 *    code 就还在 URL 上。停住的那一帧只是空白，拿到 code 立刻由 App 关掉这个 WebView。
 *  - 停不住的时候（不同内核行为不一）还有两条兜底：探针脚本
 *    [SecondClassWechatOauth.PROBE_CODE_JS] 扫 `location.href` / `document.referrer`，
 *    以及把官方 H5 自己渲染出来的 `?code=` 地址从页面上认出来。
 */
@SuppressLint("SetJavaScriptEnabled")
private fun createAuthWebView(
    ctx: Context,
    shippedUrl: Array<String>,
    prefs: android.content.SharedPreferences,
    onCode: (String) -> Unit,
    onError: (String) -> Unit,
): WebView {
    val settled = arrayOf(false)
    return WebView(ctx).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            userAgentString = userAgentString + WECHAT_UA_SUFFIX
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        // 官方页面可能弹「即将离开」之类的确认框，没有 WebChromeClient 会静默吞掉。
        webChromeClient = object : WebChromeClient() {}

        fun deliver(code: String) {
            if (settled[0] || code.isBlank()) return
            settled[0] = true
            stopLoading()
            onCode(code)
        }

        fun fail(message: String) {
            if (settled[0]) return
            settled[0] = true
            stopLoading()
            onError(message)
        }

        /** 返回 true 表示这个 URL 已经被处理（授权完成 / 授权被拒）。 */
        fun grab(url: String?): Boolean {
            val cb = SecondClassWechatOauth.parseCallback(url)
            if (cb.errorCode.isNotBlank()) {
                fail("微信未完成授权（${cb.errorCode}）：${cb.errorMessage}")
                return true
            }
            if (!cb.isSuccess) return false
            deliver(cb.code)
            return true
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                grab(request.url.toString())

            @Deprecated("旧 WebView 回调")
            override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean = grab(url)

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (url.orEmpty().startsWith("https://open.weixin.qq.com/")) {
                    // 记住真正落到的授权地址，下次网络抖动时可以直接复用这一跳。
                    shippedUrl[0] = url.orEmpty()
                    prefs.edit().putString("oauth_redirect", url.orEmpty()).apply()
                }
                if (grab(url)) return
                // 抢在官方 H5 的 location.replace 之前把文档停住，让 ?code 留在地址栏。
                view.stopLoading()
                super.onPageStarted(view, url, favicon)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (grab(url)) return
                view.evaluateJavascript(SecondClassWechatOauth.PROBE_CODE_JS) { raw ->
                    val code = raw?.trim()?.trim('"').orEmpty()
                    if (code.isNotBlank() && code != "null") {
                        deliver(code)
                        return@evaluateJavascript
                    }
                    // 官方 H5 自己把 code 交给后端后，会把 `?code=…` 的地址渲染在页面上。
                    view.evaluateJavascript(GREP_RENDERED_CODE_JS) { rawUrl ->
                        val found = rawUrl?.trim()?.trim('"').orEmpty()
                        if (found.isNotBlank() && found != "null") deliver(found)
                    }
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                err: WebResourceError,
            ) {
                if (!request.isForMainFrame) return
                fail("打开微信授权页失败：${err.description}")
            }
        }

        // 优先复用上次落到的 open.weixin 深链；否则从官方 H5 入口进去，
        // 由它自己拼授权地址（redirect_uri 与公众号白名单同域，见 SecondClassWechatOauth）。
        loadUrl(shippedUrl[0].ifBlank { SecondClassWechatOauth.authEntryUrl() })
    }
}

/** 在已渲染的官方 H5 页面里认出 `?code=…&state=dskt` 形式的地址（兜底用）。 */
private const val GREP_RENDERED_CODE_JS: String =
    "(function(){try{var a=document.querySelectorAll('a,input,textarea,code,pre');" +
        "for(var i=0;i<a.length;i++){var v=(a[i].value||a[i].getAttribute('href')||a[i].textContent||'');" +
        "var m=v.match(/[?&]code=([^&#\\s]+)/);if(m&&/state=dskt/.test(v))return m[1];}" +
        "return '';}catch(e){return '';}})()"

/**
 * 从 URL 里认出学生 id 与学校 id（保留给旧抓包兜底与单测）。
 *
 *  - 路径：`/student_score/user/{uid}`、`/student_user/{uid}`、`/user/{uid}`；
 *  - 查询串：`studentUserId=`、`userId=`、`schoolId=`；
 *  - 前端路由 hash：`#/ptu/login?schoolId=…`。
 */
internal fun extractIdentity(url: String): Pair<String, String>? {
    if (url.isBlank()) return null
    var uid = ""
    var sid = ""
    val patterns = listOf(
        Regex("""/(?:student_user|student_score/user|user)/([0-9a-fA-F]{32})"""),
        Regex("""[?&](?:studentUserId|userId)=([0-9a-fA-F]{32})"""),
    )
    patterns.forEach { re -> re.find(url)?.let { if (uid.isEmpty()) uid = it.groupValues[1] } }
    Regex("""[?&]schoolId=([0-9a-fA-F]{32})""").find(url)?.let { sid = it.groupValues[1] }
    if (uid.isEmpty() && sid.isEmpty()) return null
    return uid to sid
}
