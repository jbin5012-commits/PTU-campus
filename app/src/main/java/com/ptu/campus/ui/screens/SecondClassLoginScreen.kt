package com.ptu.campus.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ptu.campus.net.SecondClassClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar

/**
 * 第二课堂官方 H5 登录页。
 *
 * 只做一件事：**在官方页面里把登录走完，然后把凭据收回来**。
 *
 * 为什么必须用 WebView 而不是原生登录：第二课堂的登录分两跳——微信授权 / 统一身份认证，
 * 第二跳会重定向回 `wx.cezone.cn` 并由前端 JS 自己调 `/basic/empower/student/switch/login`
 * 换出 `Authorization` 头。这个头是**前端生成**的，不在任何 Cookie 或跳转 URL 里；
 * 唯一能拿到它的地方就是浏览器发出的请求头，所以这里挂 [WebViewClient.shouldInterceptRequest]
 * 把每个请求的 `Authorization` / `Cookie` 读出来交给 [AppViewModel.captureSecondClassSession]。
 *
 * 抓到之后**不关页面**：用户可能还要在网页里报名。页头会出现「已获取会话」，
 * 点「完成」回到原生页面看数据。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SecondClassLoginScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    var webView by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableStateOf(0) }
    var title by remember { mutableStateOf("第二课堂") }
    var captured by remember { mutableStateOf(vm.scHasSession) }
    var captureHint by remember { mutableStateOf("") }

    // 进页面先刷新一次会话标记：可能上次已经登录过，直接显示「已获取」。
    LaunchedEffect(Unit) {
        vm.refreshSecondClassSessionFlag()
        captured = vm.scHasSession
    }

    Column(Modifier.background(p.bg)) {
        TopBar(title, onBack = onBack, actions = {
            GlassIconButton(
                icon = Icons.Outlined.Refresh,
                contentDescription = "重新加载",
                onClick = { webView?.reload() },
            )
        })

        if (!captured) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(p.accentSoft)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "请在下面用学校账号登录一次；登录成功后本页会自动收起提示。",
                    color = p.accent,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(p.greenSoft)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = p.green, modifier = Modifier.size(16.dp))
                Text(
                    if (captureHint.isNotBlank()) captureHint else "已获取第二课堂会话，可以返回查看数据",
                    color = p.green,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.weight(1f),
                )
                GlassButton("完成", onClick = onBack, height = 34.dp)
            }
        }

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = p.accent,
                trackColor = p.surfaceAlt,
            )
        } else {
            Spacer(Modifier.height(2.dp))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            // H5 用的是 https + 独立域名，不需要混内容；关掉更安全。
                            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            // 官方页面按 UA 判断「是不是在微信里」，用默认 UA 会被挡在微信引导页。
                            userAgentString = SecondClassClient.UA
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest,
                            ): WebResourceResponse? {
                                val headers = request.requestHeaders ?: emptyMap()
                                val auth = headers["Authorization"]
                                    ?: headers.entries.firstOrNull { it.key.equals("Authorization", true) }?.value
                                val cookie = headers["Cookie"]
                                    ?: headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value
                                if (!auth.isNullOrBlank() || !cookie.isNullOrBlank()) {
                                    // 只有看起来真的是第二课堂的四段签名才收，避免把别的站点的 JWT 写进去。
                                    if (auth.isNullOrBlank() || com.ptu.campus.net.SecondClassAuth.looksLike(auth)) {
                                        vm.captureSecondClassSession(auth.orEmpty(), cookie.orEmpty())
                                        if (!captured) {
                                            captured = true
                                            captureHint = "已自动获取会话，正在同步…"
                                        }
                                    }
                                }
                                // 顺手从 URL 里认学生 id / 学校 id（路径和查询串里都出现过）。
                                val url = request.url?.toString().orEmpty()
                                extractIdentity(url)?.let { (uid, sid) ->
                                    vm.captureSecondClassIdentity(uid, sid)
                                }
                                return null // 不拦响应，页面照常加载
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                progress = 0
                                extractIdentity(url.orEmpty())?.let { (uid, sid) ->
                                    vm.captureSecondClassIdentity(uid, sid)
                                }
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                progress = 100
                                title = view.title?.takeIf { it.isNotBlank() } ?: "第二课堂"
                                // 页面切完之后 Cookie 已经落到系统 CookieManager，
                                // 即使这次请求没带 Authorization，Cookie 也能让接口走通。
                                val cookie = CookieManager.getInstance().getCookie(SecondClassClient.WEB_BASE)
                                    ?: CookieManager.getInstance().getCookie(SecondClassClient.BASE)
                                if (!cookie.isNullOrBlank()) {
                                    vm.captureSecondClassSession("", cookie)
                                    if (!captured && vm.scHasSession) {
                                        captured = true
                                        captureHint = "已获取网页会话，正在同步…"
                                    }
                                }
                            }
                        }
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun onReceivedTitle(view: WebView, t: String?) {
                                if (!t.isNullOrBlank()) title = t
                            }
                        }
                        loadUrl(SecondClassClient.homeUrl(vm.secondClassSchoolId()))
                        webView = this
                    }
                },
            )

            if (progress in 0..20) {
                Box(Modifier.fillMaxSize().background(p.bg.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = p.accent, trackColor = p.surfaceAlt)
                        Spacer(Modifier.height(12.dp))
                        Text("正在打开官方页面", color = p.textDim, fontSize = 12.sp)
                    }
                }
            }
        }

        Column(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp).navigationBarsPadding()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    "返回查看数据",
                    onClick = onBack,
                    enabled = vm.scHasSession,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    "重新同步",
                    onClick = {
                        vm.syncSecondClass()
                        captured = vm.scHasSession
                    },
                    enabled = vm.scHasSession && !vm.scBusy,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "本应用只读取页面里的会话头与 Cookie，不发任何写操作；账号密码始终只在官方页面里输入，不经过本应用。",
                fontSize = 10.sp,
                color = p.textDim,
                lineHeight = 15.sp,
            )
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                loadUrl("about:blank")
                destroy()
            }
            webView = null
        }
    }
}

/**
 * 从 URL 里认出学生 id 与学校 id。
 *
 * 抓包里这两种 id 出现在三类位置：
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
