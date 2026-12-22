package com.ptu.campus.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import com.ptu.campus.net.SecondClassOauthWeb
import com.ptu.campus.net.SecondClassWechatOauth
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import com.ptu.campus.wechat.WechatLauncher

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
 *    与 `onPageStarted` 同时兜住——一见到带 `state=dskt` 的 `code` 就取走，并立刻换成真实 openId
 *    （[AppViewModel.loginSecondClassWithWechatCode] → `POST /basic/wechat/{appid}/greet`）。
 *    官方 H5 会在几毫秒内把 `?code` 从地址栏删掉，所以只有这一跳允许 `stopLoading()`
 *    （[SecondClassOauthWeb.shouldStopDocument]）；入口页与授权页一律正常渲染。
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
                        "先点下面的「微信授权登录」，在本页内嵌的官方微信授权页里点「允许」；完成后会自动回到本页，再填学号与身份证号后六位。授权只用来确认账号归属，不会读取聊天等任何其它信息。"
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
                // 首屏地址：空串表示从官方 H5 入口进（重新走一遍是唯一可靠的「重来」，
                // 上次落到的 open.weixin 地址里 state 早已被消费，直接复用只会又白一次）。
                val entryUrl = remember { arrayOf("") }
                // 授权页当前落在哪，用来判断「重试」是原地刷新还是退回入口。
                val shownUrl = remember { arrayOf("") }
                if (authorizing) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.accentSoft).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                            Text(
                                "正在官方页面里打开微信授权；看到「允许」点一下，成功后会自动回到本页",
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
                                        entryUrl = entryUrl[0],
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
                                        onStarted = { url -> shownUrl[0] = url },
                                    ).also { authWebView = it }
                                },
                                update = { authWebView = it },
                            )
                        }
                        if (busy || vm.scLoginBusy) {
                            Text(
                                "已拿到微信授权码，正在向学校服务器确认账号…",
                                color = p.textDim,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        // 三条出路都摆在页面上：原地重试、退回官方入口重来、放弃。
                        // 白框里没有任何按钮是 1.9.2 用户最主要的困惑来源。
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            GlassButton(
                                "重试",
                                onClick = {
                                    error = ""
                                    authWebView?.let { view ->
                                        // 上一跳本身失败（网络/证书）时 reload 最省事；
                                        // 否则从官方入口重来，避免复用已被消费的 state。
                                        if (SecondClassOauthWeb.shouldReenterFromEntry(shownUrl[0])) {
                                            entryUrl[0] = ""
                                            view.loadUrl(SecondClassWechatOauth.authEntryUrl())
                                        } else {
                                            view.reload()
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            GlassButton(
                                "换一条路重试",
                                onClick = {
                                    error = ""
                                    // 直接进官方授权页，绕开 H5 自己的第一跳（入口页脚本没跑起来时用）。
                                    entryUrl[0] = SecondClassWechatOauth.authorizeUrl()
                                    authWebView?.loadUrl(entryUrl[0])
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        GlassButton(
                            "取消授权",
                            onClick = {
                                authorizing = false
                                entryUrl[0] = ""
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
 * 关键点（都是 1.9.2 踩过的坑）：
 *
 *  - **必须用 Activity 上下文**。`applicationContext` 起 WebView，微信的回调页拿不到
 *    能承接授权的窗口，很多机型直接报 `ERR_CONNECTION_CLOSED`。
 *  - 默认 UA 只补微信标记，不整串替换：微信侧按 UA 判断是不是微信内核。
 *    补丁走 [SecondClassOauthWeb.applyWechatUa]，重复调用不会拼出两段 `MicroMessenger`。
 *  - **只停回调页**。1.9.2 原来在 `onPageStarted` 里对每一个地址都 `stopLoading()`，
 *    官方 H5 入口与微信授权页的正文一帧都没画出来，用户看到的就是白屏；
 *    现在只有「地址里真的带回了 `code` / `errcode`」的那一跳才停
 *    （[SecondClassOauthWeb.shouldStopDocument]），其它地址一律正常渲染。
 *  - 停不住、或者页面压根没内容时，还有三条兜底：探针脚本
 *    [SecondClassWechatOauth.PROBE_CODE_JS] 扫 `location.href` / `document.referrer`；
 *    把官方 H5 自己渲染出来的 `?code=` 地址从页面上认出来；以及空白文档检测
 *    （[BLANK_DOCUMENT_JS]）——宁可报一条能操作的中文错误，也不留白框。
 *  - `weixin://` 一类只在微信里认识的地址交给 [WechatLauncher]，自己不去加载
 *    （不交给微信就是 `ERR_UNKNOWN_URL_SCHEME` 白页）。
 *
 * @param entryUrl 首屏地址。传空串表示从官方 H5 入口重进（不再复用上次的授权地址）。
 */
@SuppressLint("SetJavaScriptEnabled")
private fun createAuthWebView(
    ctx: Context,
    entryUrl: String,
    onCode: (String) -> Unit,
    onError: (String) -> Unit,
    onStarted: (String) -> Unit = {},
): WebView {
    val settled = arrayOf(false)
    return WebView(ctx).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            // 取当前 UA 再补标记：WebSettings 可能已经被写过一次，applyWechatUa 保证只补一段。
            userAgentString = SecondClassOauthWeb.applyWechatUa(userAgentString)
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
            val mark = SecondClassOauthWeb.callbackMark(url) ?: return false
            if (mark.errorCode.isNotBlank()) {
                fail("微信未完成授权（${mark.errorCode}）：${mark.errorMessage.ifBlank { "可能已取消授权" }}")
                return true
            }
            deliver(mark.code)
            return true
        }

        /**
         * 页面已经加载完，但正文是空的 —— 这正是用户看到的「白屏」。
         *
         * 官方 H5 是异步渲染的，`onPageFinished` 时 body 可能还没填内容，所以等一小会儿
         * 再确认一次；仍然空白才报错，避免把慢一点的正常页面误判成白屏。
         *
         * 必须定义在 `webViewClient` 之前：匿名 `WebViewClient` 里要直接调用它。
         */
        fun probeBlank(view: WebView, url: String?) {
            view.evaluateJavascript(BLANK_DOCUMENT_JS) { raw ->
                if (!SecondClassOauthWeb.looksBlank(raw)) return@evaluateJavascript
                view.postDelayed({
                    if (settled[0]) return@postDelayed
                    view.evaluateJavascript(BLANK_DOCUMENT_JS) { again ->
                        if (settled[0]) return@evaluateJavascript
                        if (SecondClassOauthWeb.looksBlank(again)) {
                            fail(SecondClassOauthWeb.blankPageHint(url))
                        }
                    }
                }, BLANK_RECHECK_MS)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (grab(url)) return true
                // 微信自己的 scheme（`wx…://`、`weixin://`）只有微信客户端认得：交给系统打开，
                // 本 WebView 不加载它，否则只剩一个白页 + `ERR_UNKNOWN_URL_SCHEME`。
                // 其它 scheme 一律放行给 WebView 自己判断（`javascript:` / `data:` 要靠它执行）。
                if (WechatLauncher.isWechatScheme(url)) {
                    val opened = WechatLauncher.openUrl(ctx, url)
                    fail(
                        if (opened) {
                            "微信正在接管这一步；完成后回到本页即可。如果微信没有打开授权页，请点「重试」。"
                        } else {
                            "这一步需要微信客户端，但手机上没找到微信。请装好微信后再点「重试」。"
                        },
                    )
                    return true
                }
                return false
            }

            @Deprecated("旧 WebView 回调")
            override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean =
                shouldOverrideUrlLoading(view, FakeRequest(url.orEmpty()))

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (grab(url)) return
                // 只有带授权结果的回调页才停文档：code 已在地址里取走，再让官方 H5 跑起来只会
                // 把它 replace 掉。入口页 / 授权页停了就是白屏（1.9.2 的 bug）。
                if (SecondClassOauthWeb.shouldStopDocument(url)) {
                    view.stopLoading()
                    return
                }
                onStarted(url.orEmpty())
                super.onPageStarted(view, url, favicon)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (settled[0]) return
                if (grab(url)) return
                view.evaluateJavascript(SecondClassWechatOauth.PROBE_CODE_JS) { raw ->
                    val code = SecondClassOauthWeb.unquote(raw).trim()
                    if (code.isNotBlank()) {
                        deliver(code)
                        return@evaluateJavascript
                    }
                    // 官方 H5 自己把 code 交给后端后，会把 `?code=…` 的地址渲染在页面上。
                    view.evaluateJavascript(GREP_RENDERED_CODE_JS) { rawUrl ->
                        val found = SecondClassOauthWeb.unquote(rawUrl).trim()
                        if (found.isNotBlank()) {
                            deliver(found)
                            return@evaluateJavascript
                        }
                        probeBlank(view, url)
                    }
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                err: WebResourceError,
            ) {
                if (!request.isForMainFrame) return
                fail(describeLoadError(request.url.toString(), err.errorCode, err.description?.toString().orEmpty()))
            }

            /** HTTP 4xx/5xx 也是主文档失败：错误页本身可能是空的，这里补一句能读懂的说明。 */
            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse,
            ) {
                if (!request.isForMainFrame) return
                val reason = errorResponse.reasonPhrase.orEmpty()
                fail(
                    "授权页返回 HTTP ${errorResponse.statusCode}" +
                        (if (reason.isBlank()) "" else "（$reason）") +
                        "。学校 / 微信侧暂时不可用，请稍后点「重试」。",
                )
            }

            /** 证书不对就停下：绝不 `proceed()`，否则等于在自己的登录流程里接受一次中间人。 */
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                fail("授权页的 HTTPS 证书校验失败（${error.primaryError}），为安全起见已中止。请换一个网络后重试。")
            }
        }

        // 默认从官方 H5 入口进，由它自己拼授权地址（redirect_uri 与公众号白名单同域，
        // 见 SecondClassWechatOauth）；entryUrl 只在「换一条路」时用来直达授权页。
        loadUrl(entryUrl.ifBlank { SecondClassWechatOauth.authEntryUrl() })
    }
}

/** 兼容旧 `shouldOverrideUrlLoading(view, url: String?)` 重载：只用来复用新的判定逻辑。 */
private class FakeRequest(private val url: String) : WebResourceRequest {
    override fun getUrl(): Uri = Uri.parse(url)
    override fun isForMainFrame(): Boolean = true
    override fun isRedirect(): Boolean = false
    override fun hasGesture(): Boolean = false
    override fun getMethod(): String = "GET"
    override fun getRequestHeaders(): MutableMap<String, String> = HashMap()
}

/**
 * 主文档加载失败时说人话。
 *
 * `onReceivedError` 给的是 `ERR_*` 英文常量，用户看不懂；这里按最常见的几种给出动作，
 * 其余带上网址主机，方便用户判断是哪一段断了。
 */
private fun describeLoadError(url: String, code: Int, description: String): String {
    val host = SecondClassOauthWeb.hostOf(url).ifBlank { "授权页" }
    val advice = when (code) {
        WebViewClient.ERROR_HOST_LOOKUP,
        WebViewClient.ERROR_CONNECT,
        WebViewClient.ERROR_TIMEOUT,
        WebViewClient.ERROR_IO,
        -> "网络不通或对方服务器没有响应，请切换 Wi-Fi / 移动数据后点「重试」。"
        WebViewClient.ERROR_UNSUPPORTED_SCHEME,
        // net::ERR_UNKNOWN_URL_SCHEME 的错误码是 -10。WebViewClient 在所有已发布 SDK 里都没有
        // 公开这个常量，引用它编译期就报未解析，所以这里按数值匹配，行为与系统一致。
        -10,
        -> "这一跳需要微信客户端接手，请确认手机里装了微信后点「重试」。"
        WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ->
            "与 $host 的安全连接握手失败，请检查系统时间或换一个网络后重试。"
        else -> ""
    }
    val base = "打开 $host 失败" + if (description.isBlank()) "" else "：$description"
    return if (advice.isBlank()) "$base，请点「重试」。" else "$base。$advice"
}

/** 空白文档探针：正文、可见文本都为空白才算空白（有些页面把文字放在 iframe/图片上）。 */
private const val BLANK_DOCUMENT_JS: String =
    "(function(){try{var b=document.body;if(!b)return '';" +
        "var t=(b.innerText||b.textContent||'').replace(/\\s+/g,'');" +
        "return t.length?'x':'';}catch(e){return '';}})()"

/** 等待异步渲染的时间：官方 H5 是 Vue 应用，首帧可能晚于 `onPageFinished`。 */
private const val BLANK_RECHECK_MS = 1_500L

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
