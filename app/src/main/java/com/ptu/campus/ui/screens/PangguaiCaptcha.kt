package com.ptu.campus.ui.screens

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import kotlinx.coroutines.delay

/**
 * 复刻原 App `AliyunCaptchaManager` 的阿里云验证码 2.0 H5 流程。
 * 只给验证码页开放 JS 桥接；禁用文件访问并限制主框架跳转到阿里系域名。
 * 票据不落盘、不打印，校验完成后由控制器立即丢弃。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PangguaiCaptchaOverlay(
    ready: Boolean,
    onReady: () -> Unit,
    onVerify: (String) -> Unit,
    onClose: () -> Unit,
    onError: () -> Unit,
    onCancel: () -> Unit,
    onReload: () -> Unit = {},
) {
    val p = PtuTheme.palette
    val context = LocalContext.current
    val latestReady = rememberUpdatedState(ready)
    val latestOnReady = rememberUpdatedState(onReady)
    val latestOnVerify = rememberUpdatedState(onVerify)
    val latestOnClose = rememberUpdatedState(onClose)
    val latestOnError = rememberUpdatedState(onError)
    val latestOnReload = rememberUpdatedState(onReload)
    // 12s 只是“加载是否超时”的界面判断，关掉覆盖层才真正销毁 WebView。
    var timedOut by remember { mutableStateOf(false) }
    LaunchedEffect(ready) { if (ready) timedOut = false }

    val webView = remember(context) {
        WebView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val host = request?.url?.host?.lowercase().orEmpty()
                    val allowed = host == "alicdn.com" || host.endsWith(".alicdn.com") ||
                        host == "aliyuncs.com" || host.endsWith(".aliyuncs.com") ||
                        host == "aliyun.com" || host.endsWith(".aliyun.com")
                    return !allowed
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) latestOnError.value()
                }
            }
        }
    }

    DisposableEffect(webView) {
        val bridge = object {
            @JavascriptInterface
            fun captchaReady() {
                Handler(Looper.getMainLooper()).post { latestOnReady.value() }
            }

            @JavascriptInterface
            fun getCaptchaVerifyParam(param: String?) {
                if (!param.isNullOrBlank()) {
                    Handler(Looper.getMainLooper()).post { latestOnVerify.value(param) }
                }
            }

            @JavascriptInterface
            fun captchaClose(reason: String?) {
                Handler(Looper.getMainLooper()).post { latestOnClose.value() }
            }

            @JavascriptInterface
            fun captchaError(message: String?) {
                Handler(Looper.getMainLooper()).post { latestOnError.value() }
            }
        }
        webView.addJavascriptInterface(bridge, "QeCaptchaBridge")
        webView.loadDataWithBaseURL(
            "https://o.alicdn.com",
            CAPTCHA_HTML,
            "text/html",
            "utf-8",
            null,
        )
        onDispose {
            webView.removeJavascriptInterface("QeCaptchaBridge")
            webView.stopLoading()
            webView.destroy()
        }
    }

    LaunchedEffect(webView) {
        delay(12_000)
        if (!latestReady.value) timedOut = true
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))) {
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
        if (!ready) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                PtuCard(modifier = Modifier.widthIn(max = 320.dp)) {
                    Column(
                        modifier = Modifier.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (timedOut) {
                            Text(
                                "安全验证加载超时",
                                color = p.text,
                                fontSize = 15.sp,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                "请检查网络连接后重新加载；也可以取消后稍再获取验证码。",
                                color = p.textDim,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = p.accent,
                                strokeWidth = 3.dp,
                            )
                            Text("正在加载安全验证，请稍后手动拖动滑块…", color = p.text, fontSize = 15.sp, textAlign = TextAlign.Center)
                        }
                        Row(horizontalArrangement = Arrangement.Center) {
                            TextButton(onClick = { latestOnReload.value() }) {
                                Text("重新加载", color = p.accent)
                            }
                            TextButton(onClick = onCancel) {
                                Text("取消", color = p.textDim)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val CAPTCHA_HTML = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<script>
  window.AliyunCaptchaConfig = { region: "cn", prefix: "90dsv7" };
</script>
<script src="https://o.alicdn.com/captcha-frontend/aliyunCaptcha/AliyunCaptcha.js"></script>
<style>
  html, body { margin: 0; padding: 0; width: 100%; height: 100%; background: transparent; }
  #captcha-element { width: 0; height: 0; overflow: hidden; }
  #captcha-button { display: none; }
</style>
</head>
<body>
<div id="captcha-element"></div>
<button id="captcha-button" type="button"></button>
<script>
  var captcha;
  function postVerify(p) { try { window.QeCaptchaBridge.getCaptchaVerifyParam(p); } catch (e) {} }
  function postReady() { try { window.QeCaptchaBridge.captchaReady(); } catch (e) {} }
  function postClose(p) { try { window.QeCaptchaBridge.captchaClose(p); } catch (e) {} }
  function postError(p) { try { window.QeCaptchaBridge.captchaError(p); } catch (e) {} }
  var pageWidth = window.innerWidth || 375;
  var rem = pageWidth <= 360 ? Math.floor(pageWidth / 360 * 100) / 100 : 1;
  window.initAliyunCaptcha({
    SceneId: "1vll7svy",
    mode: "popup",
    element: "#captcha-element",
    button: "#captcha-button",
    language: "cn",
    timeout: 10000,
    rem: rem,
    success: function(captchaVerifyParam) {
      postVerify(captchaVerifyParam);
    },
    fail: function(result) {
      // 阿里云组件在单次校验失败后保留弹层供重试；只有 onError 才表示组件不可用。
      if (window.console) { console.log(result); }
    },
    getInstance: function(instance) {
      captcha = instance;
      postReady();
      if (captcha && captcha.show) {
        captcha.show();
      }
    },
    onError: function(errorInfo) {
      var msg = (errorInfo && errorInfo.msg) ? errorInfo.msg : "error";
      postError(msg);
    },
    onClose: function(reason) {
      postClose(reason || "");
    }
  });
</script>
</body>
</html>
""".trimIndent()
