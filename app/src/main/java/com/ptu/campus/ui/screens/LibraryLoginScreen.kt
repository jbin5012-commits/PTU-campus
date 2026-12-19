package com.ptu.campus.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ptu.campus.net.LibtopClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import kotlinx.coroutines.launch
import org.json.JSONTokener

/**
 * 图书馆登录页：走智慧莆院统一认证（校方 CAS 页面）。
 * 用户在官方页面里输入账号密码/扫码；成功后官网前端会用 ticket 换票并把
 * "Bearer …" 写进自己的 sessionStorage，这里只读取该会话再调用 /auth/info 校验后加密保存。
 * 本应用不接触账号密码，也不伪造登录态。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LibraryLoginScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val scope = rememberCoroutineScope()
    val handler = remember { Handler(Looper.getMainLooper()) }

    var status by remember { mutableStateOf("正在打开智慧莆院统一认证…") }
    var busy by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableStateOf(0) }
    var webview by remember { mutableStateOf<WebView?>(null) }
    var failed by remember { mutableStateOf(false) }

    // 登录成功后自动返回；失败保留页面和提示，允许重新加载或重新登录。
    fun adopt(raw: String, v: WebView) {
        if (busy) return
        busy = true
        failed = false
        status = "已获取登录凭证，正在校验…"
        scope.launch {
            val err = vm.library.adoptToken(raw)
            if (err.isEmpty()) {
                status = "登录成功"
                vm.note("图书馆登录成功")
                busy = false
                onBack()
            } else {
                busy = false
                failed = true
                status = "登录校验失败：$err。可点「重新加载」重新登录。"
            }
        }
    }

    /** 轮询读取官网前端写入 sessionStorage 的 authorization；读到就交给 adopt。 */
    fun poll(v: WebView, attempt: Int) {
        if (busy || failed) return
        v.evaluateJavascript(READ_TOKEN_JS) { result ->
            val token = decodeJsString(result)
            if (token.startsWith("Bearer ") && token.length > 16) {
                adopt(token, v)
            } else if (attempt < MAX_POLLS) {
                handler.postDelayed({ if (webview === v) poll(v, attempt + 1) }, POLL_INTERVAL_MS)
            } else if (!failed) {
                status = "暂未检测到登录会话。若已登录成功，可点「重新加载」；或返回后重新进入。"
            }
        }
    }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        TopBar("图书馆登录", onBack = onBack)

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(status, fontSize = 12.sp, color = if (failed) p.danger else p.textDim, lineHeight = 17.sp, modifier = Modifier.weight(1f))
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
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.setSupportMultipleWindows(false)
                    settings.userAgentString = settings.userAgentString + " PTUCampus/1.0"
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString() ?: return false
                            return !u.startsWith("http")
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            if (!busy) status = "正在加载官方登录页…"
                        }

                        override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                            val v = view ?: return
                            val u = loadedUrl.orEmpty()
                            CookieManager.getInstance().flush()
                            val host = runCatching { Uri.parse(u).host }.getOrNull().orEmpty()
                            when {
                                busy -> Unit
                                host.endsWith("libtop.com") -> {
                                    status = "已进入图书馆页面，正在读取登录会话…"
                                    handler.postDelayed({ if (webview === v && !busy) poll(v, 0) }, 600)
                                }
                                u.isBlank() -> Unit
                                else -> status = "请在官方页面完成智慧莆院统一认证（账号密码 / 短信 / 扫码）"
                            }
                        }
                    }
                    loadUrl(LibtopClient.CAS_LOGIN)
                    webview = this
                }
            },
            update = { v -> webview = v },
        )

        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "官方页面登录 · 本应用不保存账号密码",
                fontSize = 11.sp,
                color = p.textDim,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.height(t.spacing.xs))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.surfaceAlt)
                    .clickable(enabled = !busy) {
                        failed = false
                        busy = false
                        reloadKey++
                        status = "正在重新加载官方登录页…"
                        webview?.loadUrl(LibtopClient.CAS_LOGIN)
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("重新加载", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1)
            }
        }
    }

    DisposableEffect(reloadKey) {
        onDispose { handler.removeCallbacksAndMessages(null) }
    }
}

/** 从 evaluateJavascript 的结果（JSON 字符串字面量）里取出纯文本。 */
private fun decodeJsString(result: String?): String {
    if (result.isNullOrBlank() || result == "null") return ""
    return runCatching { (JSONTokener(result).nextValue() as? String) ?: "" }.getOrDefault("")
}

private const val POLL_INTERVAL_MS = 400L
private const val MAX_POLLS = 25

/** 官网 SPA 登录成功后把 "Bearer …" 存进 sessionStorage；同时兼容 localStorage。 */
private const val READ_TOKEN_JS = """
(function(){
  try {
    var a = window.sessionStorage.getItem('authorization');
    if (!a) { a = window.localStorage.getItem('authorization'); }
    return a || '';
  } catch (e) { return ''; }
})()
"""