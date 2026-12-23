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
import androidx.compose.runtime.mutableIntStateOf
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
import com.ptu.campus.net.SecondClassOauthProbe
import com.ptu.campus.net.SecondClassOauthWeb
import com.ptu.campus.net.SecondClassWechatOauth
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import com.ptu.campus.wechat.WechatLauncher
import kotlinx.coroutines.delay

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
    var authPhase by remember { mutableStateOf(AuthPhase.IDLE) }
    // 每一次「开始授权」都换一个新代号：取消、重试、换一条路之后，旧的延迟回调必须失效。
    var authAttempt by remember { mutableIntStateOf(0) }
    var authTimeout by remember { mutableStateOf("") }
    var authWebView by remember { mutableStateOf<WebView?>(null) }
    var recovering by remember { mutableStateOf(false) }
    var recoveryStage by remember { mutableStateOf("") }
    var recoveryWebView by remember { mutableStateOf<WebView?>(null) }
    val appCtx = LocalContext.current.applicationContext
    // LocalContext.current 只能在 @Composable 里读，工厂 lambda 不是 composable 作用域。
    val activityCtx = LocalContext.current

    /** 放弃当前这次授权（取消 / 重试 / 换一条路都走它）：换代号 + 停文档 + 清超时。 */
    fun abandonAttempt() {
        authAttempt += 1
        authTimeout = ""
        authWebView?.let { view ->
            view.stopLoading()
            view.loadUrl("about:blank")
        }
    }

    /**
     * 超时保护：只有**真的超时**才判定失败，并给出重试入口。
     *
     * 1.9.4 之前「跳到 weixin:// 就 fail」把常态当成了失败；现在深链只是交接，
     * 用户可能在微信里停留很久，所以改成一次性的总超时（[SecondClassOauthProbe.AUTHORIZE_TIMEOUT_SECONDS]）。
     */
    LaunchedEffect(authAttempt, authPhase) {
        if (!AuthPhasePolicy.isWaiting(authPhase)) return@LaunchedEffect
        val armed = authAttempt
        delay(SecondClassOauthProbe.authorizeTimeoutMs)
        // 期间用户取消 / 重试 / 换入口：这次超时已经不属于当前尝试。
        if (armed != authAttempt) return@LaunchedEffect
        if (!AuthPhasePolicy.shouldTimeOut(authPhase)) return@LaunchedEffect
        authPhase = AuthPhase.TIMEOUT
        authTimeout = SecondClassOauthProbe.probeTimeoutMessage()
    }

    val authorizing = AuthPhasePolicy.isWaiting(authPhase) || authPhase == AuthPhase.TIMEOUT
    val working = busy || vm.scLoginBusy || recovering || (authorizing && authPhase != AuthPhase.TIMEOUT)


    LaunchedEffect(Unit) {
        vm.refreshSecondClassSessionFlag()
        // 上次授权已成功、但学生还没填学号就退出了页面：恢复成「已授权」状态。
        if (vm.scWechat == null && vm.secondClassWechatOpenId().isNotBlank()) {
            vm.restoreSecondClassWechat()
        }
    }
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
                        authPhase == AuthPhase.TIMEOUT -> "重新微信授权"
                        authorizing -> "等待微信授权…"
                        wechat != null -> "重新微信授权"
                        else -> "微信授权登录"
                    },
                    onClick = {
                        error = ""
                        authTimeout = ""
                        abandonAttempt()
                        authPhase = AuthPhase.WAITING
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
                            if (authPhase != AuthPhase.TIMEOUT) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                            }
                            Text(
                                when (authPhase) {
                                    AuthPhase.HANDOFF -> SecondClassOauthProbe.HANDOFF_HINT
                                    AuthPhase.TIMEOUT -> authTimeout
                                    else -> "正在官方页面里打开微信授权；看到「允许」点一下，成功后会自动回到本页"
                                },
                                color = if (authPhase == AuthPhase.TIMEOUT) p.danger else p.textDim,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        Box(Modifier.fillMaxWidth().height(360.dp).clip(RoundedCornerShape(10.dp))) {
                            // key 绑定每次授权尝试：取消 / 重试 / 换入口都会换掉 WebView 本身，
                            // 旧 WebView 里还在飞的探针回调随之彻底作废。
                            androidx.compose.runtime.key(authAttempt) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { _ ->
                                    // 这个 WebView 绑定的代次。取消 / 重试 / 换入口都会让
                                    // authAttempt 前进，于是它的所有在飞回调自动作废。
                                    val armed = authAttempt
                                    // 必须用 Activity 上下文：applicationContext 起 WebView 时
                                    // 既没有能弹授权的窗口，也读不到微信内嵌的账号态。
                                    createAuthWebView(
                                        ctx = activityCtx,
                                        entryUrl = entryUrl[0],
                                        isCurrentGeneration = { armed == authAttempt },
                                        onCode = { code ->
                                            authPhase = AuthPhase.DONE
                                            authTimeout = ""
                                            busy = true
                                            vm.loginSecondClassWithWechatCode(code) { message ->
                                                busy = false
                                                if (message != null) error = message
                                            }
                                        },
                                        onError = { message ->
                                            authPhase = AuthPhase.FAILED
                                            error = message
                                        },
                                        onStarted = { url ->
                                            val handoff = SecondClassOauthProbe.isHandoffSignal(url)
                                            if (handoff) {
                                                // 深链交接：保持等待，不判失败（1.9.4 的 bug 就在这里）。
                                                authPhase = AuthPhasePolicy.afterHandoff()
                                            } else {
                                                shownUrl[0] = url
                                                // 用户从微信回来，继续等官方回调。
                                                authPhase = AuthPhasePolicy.afterReturn(authPhase)
                                            }
                                        },
                                    ).also { authWebView = it }
                                },
                                update = { authWebView = it },
                                onRelease = { view ->
                                    // 只靠 key() 换实例是不够的：旧 WebView 仍可能持有在飞的
                                    // evaluateJavascript / postDelayed 回调并调用 onError。
                                    // 离开组合时主动停机 + 清空文档 + 销毁。
                                    if (authWebView === view) authWebView = null
                                    runCatching { view.stopLoading() }
                                    runCatching { view.loadUrl("about:blank") }
                                    runCatching { view.destroy() }
                                },
                            )
                            }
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
                                    authTimeout = ""
                                    // 上一跳本身失败（网络/证书）时 reload 最省事；
                                    // 否则从官方入口重来，避免复用已被消费的 state。
                                    val reenter = SecondClassOauthWeb.shouldReenterFromEntry(shownUrl[0])
                                    abandonAttempt()
                                    authPhase = AuthPhase.WAITING
                                    if (reenter) entryUrl[0] = ""
                                    // WebView 由 key(authAttempt) 重建，新的一次会自己加载入口页。
                                },
                                modifier = Modifier.weight(1f),
                            )
                            GlassButton(
                                "换一条路重试",
                                onClick = {
                                    error = ""
                                    authTimeout = ""
                                    abandonAttempt()
                                    // 直接进官方授权页，绕开 H5 自己的第一跳（入口页脚本没跑起来时用）。
                                    entryUrl[0] = SecondClassWechatOauth.authorizeUrl()
                                    authPhase = AuthPhase.WAITING
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        GlassButton(
                            "取消授权",
                            onClick = {
                                abandonAttempt()
                                authPhase = AuthPhase.IDLE
                                entryUrl[0] = ""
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
    /**
     * 外部代次校验：这个 WebView 是否还是「当前这一次授权」。
     *
     * 1.9.4 的漏洞：内部拿 attempt 自己身上的代次去和它自己比，
     * 「自己校验自己」永远为 true。
     * 用户取消 / 重试 / 换入口之后，旧 WebView 的 `evaluateJavascript`、`postDelayed`
     * 回调仍然会跑完，把 `fail` 打到新的授权上，或者交付旧的 code。
     *
     * 现在由 Composable 侧注入一个只有它知道答案的判断：`authAttempt` 变了（或页面已经
     * 结束这次授权）就返回 false。默认值 `{ true }` 只服务于不关心代次的调用方。
     */
    isCurrentGeneration: () -> Boolean = { true },
): WebView {
    /**
     * 出厂时带着的那次授权尝试的代号。
     *
     * 1.9.4 的问题：`probeBlank` 用了 `postDelayed(1.5s)`，`evaluateJavascript` 的回调也是异步的。
     * 用户在这 1.5 秒里点「取消授权」「重试」「换一条路」之后，旧回调照样跑完，
     * 把 `fail()` 打到**新的**那次授权上——新授权直接被判死，或者旧 code 被交付。
     *
     * 现在：Composable 侧每次「开始 / 重试 / 换一条路 / 取消」都会 `key(authAttempt)` 重建
     * WebView，旧 View 连同它所有在飞的回调一起被丢弃；再加上这里的代号比对，
     * 回调一定落在它自己那一次尝试上。
     */
    val attempt = SecondClassOauthProbe.Attempt.start()

    /**
     * 这个 WebView 的回调还有效吗？
     *
     * 两个条件同时成立才算数：本次尝试没有被交付/报错过，并且外部仍然认为
     * 「当前代次」就是它（[isCurrentGeneration]）。判定逻辑在
     * [SecondClassOauthProbe.GenerationGuard] 里，单测可以直接覆盖。
     * 旧 generation 失效后：不更新 UI、不提交 code、不触发错误提示。
     */
    val guard = SecondClassOauthProbe.GenerationGuard(attempt.generation) {
        if (isCurrentGeneration()) attempt.generation else Long.MIN_VALUE
    }

    fun stillCurrent(): Boolean = guard.stillCurrent()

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
            // 旧 generation 的回调不能交付 code；同代也只能交付一次。
            if (code.isBlank() || !guard.settle()) return
            stopLoading()
            onCode(code)
        }

        fun fail(message: String) {
            // 旧 generation 的回调不能把新授权判死；同代也只能报一次错。
            if (!guard.settle()) return
            stopLoading()
            onError(message)
        }

        /**
         * 返回 true 表示这个 URL 已经被处理（授权完成 / 授权被拒）。
         *
         * 判定统一走 [SecondClassOauthProbe.accept] → [SecondClassOauthWeb.callbackMark]：
         * 官方域名 + `state=dskt` + code/state 同一 URL。旧 code（比如 referrer 里上一个会话的）
         * 因为过不了这道闸，会被安静地忽略掉，而不是锁死本次授权。
         */
        fun grab(url: String?): Boolean {
            val mark = SecondClassOauthProbe.accept(url) ?: return false
            if (mark.errorCode.isNotBlank()) {
                fail("微信未完成授权（${mark.errorCode}）：${mark.errorMessage.ifBlank { "可能已取消授权" }}")
                return true
            }
            deliver(mark.code)
            return true
        }

        /** 探针回报的候选：同样必须过严格校验才交付。 */
        fun grabProbe(raw: String?): Boolean {
            if (!stillCurrent()) return false
            val candidate = SecondClassWechatOauth.parseProbe(raw) ?: return false
            val mark = SecondClassOauthProbe.accept(listOf(candidate)) ?: return false
            if (mark.errorCode.isNotBlank()) return false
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
                if (!stillCurrent()) return@evaluateJavascript
                if (!SecondClassOauthWeb.looksBlank(raw)) return@evaluateJavascript
                val gen = attempt.generation
                view.postDelayed({
                    // 用户可能已经取消 / 重试 / 换一条路：这次延迟回调整体作废。
                    if (!stillCurrent() || !attempt.accepts(gen)) return@postDelayed
                    view.evaluateJavascript(BLANK_DOCUMENT_JS) { again ->
                        if (!stillCurrent() || !attempt.accepts(gen)) return@evaluateJavascript
                        if (SecondClassOauthWeb.looksBlank(again)) {
                            fail(SecondClassOauthWeb.blankPageHint(url))
                        }
                    }
                }, BLANK_RECHECK_MS)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // 旧代次的 WebView 即使还被系统回调到，也不许再驱动新授权（不改 phase、不交付 code）。
                if (!stillCurrent()) return true
                val url = request.url.toString()
                if (grab(url)) return true
                // 微信自己的 scheme（`wx…://`、`weixin://`）只有微信客户端认得：交给系统打开，
                // 本 WebView 不加载它，否则只剩一个白页 + `ERR_UNKNOWN_URL_SCHEME`。
                // 其它 scheme 一律放行给 WebView 自己判断（`javascript:` / `data:` 要靠它执行）。
                if (WechatLauncher.isWechatScheme(url)) {
                    // 1.9.4：原来这里无论微信能不能打开都 `fail()`，于是用户刚被送去微信、
                    // App 这边已经把授权判死，回来时探针也早就 settled 了。现在只做「交接」：
                    // 保持等待状态，用户从微信返回后继续等官方回调（带 code 的回跳那一跳）。
                    onStarted(SecondClassOauthProbe.handoffSignal())
                    if (!SecondClassOauthProbe.isWechatHandoff(url)) return false
                    WechatLauncher.openUrl(ctx, url)
                    return true
                }
                return false
            }

            @Deprecated("旧 WebView 回调")
            override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean =
                shouldOverrideUrlLoading(view, FakeRequest(url.orEmpty()))

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (!stillCurrent()) return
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
                if (!stillCurrent()) return
                if (grab(url)) return
                // 微信的「请在微信客户端打开」壳页：第三方 App 里永远走不过去，
                // 与其等 180 秒超时，不如当场说清楚并指向密码登录。
                // 判定放在 grab 之后：真有 code 的地址仍然优先被当成授权结果。
                if (SecondClassOauthWeb.isWechatClientGate(url)) {
                    fail(SecondClassOauthWeb.wechatGateHint(url))
                    return
                }
                val gen = attempt.generation
                view.evaluateJavascript(SecondClassWechatOauth.PROBE_CODE_JS) { raw ->
                    // 授权可能已被用户取消 / 重开：旧探针的结果一律丢弃，不 fail、不交付 code。
                    if (!stillCurrent() || !attempt.accepts(gen)) return@evaluateJavascript
                    if (grabProbe(raw)) return@evaluateJavascript
                    // 官方 H5 自己把 code 交给后端后，会把 `?code=…` 的地址渲染在页面上。
                    view.evaluateJavascript(GREP_RENDERED_CODE_JS) { rendered ->
                        if (!stillCurrent() || !attempt.accepts(gen)) return@evaluateJavascript
                        if (grabProbe(rendered)) return@evaluateJavascript
                        probeBlank(view, url)
                    }
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                err: WebResourceError,
            ) {
                if (!stillCurrent()) return
                if (!request.isForMainFrame) return
                fail(describeLoadError(request.url.toString(), err.errorCode, err.description?.toString().orEmpty()))
            }

            /** HTTP 4xx/5xx 也是主文档失败：错误页本身可能是空的，这里补一句能读懂的说明。 */
            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse,
            ) {
                if (!stillCurrent()) return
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
                // 证书错误即便发生在旧代次也要把 handler 关掉（安全）；
                // 但只有当前代次才允许把新授权改成 FAILED。
                if (!stillCurrent()) return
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
 * 微信授权这一步的状态机（单测见 `SecondClassOauthProbeTest`）。
 *
 * 1.9.4 用一个 `authorizing: Boolean` 表达四种情况，于是「交给微信」与「失败」分不开，
 * 深链一跳就判死；也没有超时，用户点完「允许」回来发现页面早就停在错误上。
 *
 *  - [IDLE]：还没开始（或用户取消）；
 *  - [WAITING]：正在官方页里等微信回调；
 *  - [HANDOFF]：已把这一步交给微信客户端，用户从微信返回后继续等官方回调——**不是失败**；
 *  - [TIMEOUT]：真的超时了，给出重试入口；
 *  - [DONE] / [FAILED]：拿到 code / 明确失败。
 */
internal enum class AuthPhase { IDLE, WAITING, HANDOFF, TIMEOUT, DONE, FAILED }

/**
 * 状态机的判定规则，全部集中在这里，方便 JVM 单测钉死「深链不是失败」。
 */
internal object AuthPhasePolicy {

    /** 交给微信之后应该进入的状态：保持等待，不判失败。 */
    fun afterHandoff(): AuthPhase = AuthPhase.HANDOFF

    /** 是否应该显示「失败」并结束这次授权。只有超时才成立（errcode / 证书 / HTTP 由别的分支处理）。 */
    fun isFailure(phase: AuthPhase): Boolean = phase == AuthPhase.TIMEOUT || phase == AuthPhase.FAILED

    /** 是否还在等官方回调（超时计时器只在这两个状态下生效）。 */
    fun isWaiting(phase: AuthPhase): Boolean = phase == AuthPhase.WAITING || phase == AuthPhase.HANDOFF

    /** 用户从微信回到页面：从 [AuthPhase.HANDOFF] 继续等，其它状态保持不动。 */
    fun afterReturn(phase: AuthPhase): AuthPhase = if (phase == AuthPhase.HANDOFF) AuthPhase.WAITING else phase

    /** 超时到点时是否要真的判定失败（用户已经取消 / 已拿到 code 就不再判）。 */
    fun shouldTimeOut(phase: AuthPhase): Boolean = isWaiting(phase)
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

/** 在已渲染的官方 H5 页面里认出 `?code=…&state=dskt` 形式的地址（兜底用）。
 *
 * 与 [SecondClassWechatOauth.PROBE_CODE_JS] 一样，**只回报整条地址**，
 * 由 [com.ptu.campus.net.SecondClassOauthProbe.accept] 走严格校验（官方域名 + state=dskt + 同源）。
 * 1.9.4 之前这里直接返回 code 本身，跳过了 state 与域名校验。
 */
private const val GREP_RENDERED_CODE_JS: String =
    "(function(){try{var a=document.querySelectorAll('a,input,textarea,code,pre');" +
        "for(var i=0;i<a.length;i++){var v=(a[i].value||a[i].getAttribute('href')||a[i].textContent||'');" +
        "if(/[?&]code=/.test(v)&&/state=dskt/.test(v))" +
        "return JSON.stringify({src:'rendered',url:v});}" +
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
