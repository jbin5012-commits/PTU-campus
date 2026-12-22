package com.ptu.campus.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ptu.campus.net.SecondClassClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar

/**
 * 第二课堂原生登录页（1.9.1 重写）。
 *
 * 为什么不再是 WebView：
 *  - 官方 H5 在 `wx.cezone.cn/wechat/#/ptu/login`，进入 `checkLogin` 后走微信 OAuth
 *    （open.weixin.qq.com/connect/oauth2/authorize）。open.weixin 的页面在非真实微信客户端里
 *    即使把 UA 伪装成 MicroMessenger，也只会停在空白页 /「请在微信客户端打开链接」，
 *    因为没有微信客户端注入的授权环境 —— 这正是「点登录后页面空白」的根因。
 *  - 2026-12-22 已从官方 H5 还原出两段关键协议：
 *    1. `Authorization = base64(ts:random:md5(secret + url + ts + random):token)`，
 *       每个请求现签（见 [com.ptu.campus.net.SecondClassAuth.signUrl]）；
 *    2. 学生登录接口 `POST /basic/user/student/bind`：学号 + 身份证后六位 + 头像 →
 *       返回带 `token` 的用户对象（见 [com.ptu.campus.net.SecondClassLoginClient]）。
 *  - 因此本页直接让用户输入学号与身份证后六位，调用学校自己的登录接口拿 token，
 *    再用还原出的签名算法访问只读接口。学号 / 证件号不落盘，只保存在本机的是 token。
 *  - 但 bind 只对「尚未绑定微信」的学号放行。已经绑过的学号只认当时微信 OAuth 得到的真实
 *    openId，本机生成的标识会被「学号已被其他微信用户绑定」挡回。这类账号走页面的
 *    「从本机旧版微信授权找回」：旧版 WebView 容器里可能还留着 wxUser.openId，
 *    用官方 `/basic/user/wechat?openId=` 换一份新 token（见 [AppViewModel.recoverSecondClassLegacySession]）。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SecondClassLoginScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    var studentNo by rememberSaveable { mutableStateOf("") }
    var idNo by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var recovering by remember { mutableStateOf(false) }
    var recoveryStage by remember { mutableStateOf("") }
    var recoveryWebView by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(Unit) { vm.refreshSecondClassSessionFlag() }
    val working = busy || vm.scLoginBusy || recovering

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
                Text("使用学号登录", color = p.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "学号如果从未绑定过微信，可以直接填学号与身份证号后六位调用官方学生登录接口。已经绑定过微信的学号只认当时微信授权留下的真实 openId，请用下面的「从本机旧版微信授权找回」。",
                    color = p.textDim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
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
                        if (error.contains("已被其他微信用户绑定")) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "这个学号在官方微信里绑定过了。服务器只认当时的微信授权，表单生成的本机标识会被拒绝；点下面的按钮读取旧版容器里留下的授权。",
                                color = p.text,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                }
                GlassButton(
                    if (busy || vm.scLoginBusy) "正在登录…" else "登录并同步",
                    onClick = {
                        if (studentNo.isBlank()) {
                            error = "请输入学号"
                        } else if (idNo.isBlank()) {
                            error = "请输入身份证号后六位"
                        } else {
                            error = ""
                            busy = true
                            vm.loginSecondClass(studentNo, idNo) { message ->
                                busy = false
                                if (message != null) error = message
                            }
                        }
                    },
                    enabled = !working,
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
        }
    }
}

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
