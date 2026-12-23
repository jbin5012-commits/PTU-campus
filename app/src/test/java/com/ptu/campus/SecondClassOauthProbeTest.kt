package com.ptu.campus

import com.ptu.campus.net.SecondClassOauthProbe
import com.ptu.campus.net.SecondClassOauthProbe.Candidate
import com.ptu.campus.net.SecondClassOauthProbe.Candidate.Source
import com.ptu.campus.net.SecondClassOauthWeb
import com.ptu.campus.net.SecondClassWechatOauth
import com.ptu.campus.ui.screens.AuthPhase
import com.ptu.campus.ui.screens.AuthPhasePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第二课堂微信授权探针的回归测试（1.9.4）。
 *
 * 现场：`PROBE_CODE_JS` / `GREP_RENDERED_CODE_JS` 只按正则捞 `code`，不校验域名与 state，
 * 于是 `document.referrer` 里的旧 code、站点自己的统计参数都被当成「本次授权结果」，
 * 一次授权被一个死码锁死（微信的 code 只能用一次）。
 *
 * 这里的断言覆盖：外部域名拒绝、缺 state=dskt 拒绝、code/state 不同源拒绝、
 * 旧 generation 的延迟回调失效、微信深链返回后继续等待、超时后可重试。
 */
class SecondClassOauthProbeTest {

    private val official = "https://wx.cezone.cn/wechat/"

    private fun candidate(url: String, source: Source = Source.LOCATION) = Candidate(source, url)

    // ---------------- 微信「请在微信客户端打开」壳页 ----------------

    @Test
    fun wechatClientGateIsRecognisedOnAuthorizeHost() {
        // 2026-12-23 实测：这个地址在非微信内核里只会回一段「请在微信客户端打开」的壳页。
        val gate = "https://open.weixin.qq.com/connect/oauth2/authorize" +
            "?appid=wxaf284e19fd510986&redirect_uri=https%3A%2F%2Fwx.cezone.cn%2Fwechat%2F" +
            "&response_type=code&scope=snsapi_userinfo&state=dskt#wechat_redirect"
        assertTrue(SecondClassOauthWeb.isWechatClientGate(gate))
        assertTrue(SecondClassOauthWeb.wechatGateHint(gate).contains("学号 + 密码"))
        // 首跳会 301 到这里，同样要认。
        assertTrue(
            SecondClassOauthWeb.isWechatClientGate(
                "https://open.weixin.qq.com/connect/oauth2/authorize?appid=wx1&connect_redirect=1",
            ),
        )
    }

    @Test
    fun wechatClientGateDoesNotMatchOtherPages() {
        // 官方 H5 入口、回调页、外部域名都不是「微信客户端壳页」：不能因为这条判定把它们判死。
        assertFalse(SecondClassOauthWeb.isWechatClientGate(SecondClassWechatOauth.authEntryUrl()))
        assertFalse(SecondClassOauthWeb.isWechatClientGate("$official?code=abc&state=dskt"))
        assertFalse(SecondClassOauthWeb.isWechatClientGate("https://open.weixin.qq.com/"))
        assertFalse(
            SecondClassOauthWeb.isWechatClientGate(
                "https://evil.example.com/connect/oauth2/authorize?appid=x",
            ),
        )
        assertFalse(SecondClassOauthWeb.isWechatClientGate(""))
        assertFalse(SecondClassOauthWeb.isWechatClientGate(null))
        assertEquals("", SecondClassOauthWeb.wechatGateHint(SecondClassWechatOauth.authEntryUrl()))
    }

    @Test
    fun wechatClientGateIsCheckedAfterRealCallback() {
        // 顺序约束：`grab()` 必须在壳页判定之前，否则带 code 的回调页会被当成壳页判死。
        val src = java.io.File(
            "src/main/java/com/ptu/campus/ui/screens/SecondClassLoginScreen.kt",
        ).readText()
        // 文件里有两个 `onPageFinished`：会话恢复用的 WebView 在前，授权用的在
        // `createAuthWebView` 里（后出现）。必须锚定后者，否则断言落在不相干的方法体上。
        val authWebView = src.substringAfter("fun createAuthWebView", "")
        val finished = authWebView.substringAfter("override fun onPageFinished", "")
            .substringBefore("override fun onReceivedError")
        assertTrue("createAuthWebView 里应能找到 onPageFinished", finished.isNotBlank())
        val grabAt = finished.indexOf("if (grab(url)) return")
        val gateAt = finished.indexOf("isWechatClientGate")
        assertTrue("onPageFinished 必须先 grab 再判壳页", grabAt in 0 until gateAt)
    }

    // ---------------- 严格校验：域名 / state / 同源 ----------------

    @Test
    fun externalDomainCodeIsRejected() {
        // 外部域名带齐了 code + state，看起来最像真的——仍然必须拒绝。
        assertNull(
            SecondClassOauthProbe.accept(
                listOf(candidate("https://evil.example.com/cb?code=0a1B2c3D4e5F6g7H&state=dskt")),
            ),
        )
        // 只差一个字母的子域也不行：判定必须是精确白名单。
        assertNull(SecondClassOauthProbe.accept(listOf(candidate("https://wx.cezone.cn.evil.com/?code=abc&state=dskt"))))
        // 微信授权页自己的地址（`response_type=code`）不是结果。
        assertNull(SecondClassOauthProbe.accept(listOf(candidate(SecondClassWechatOauth.authorizeUrl()))))
        // 官方域名但路径不是回调落点（`/somewhere/?code=…`）—— 只要 query 合法就算回调，
        // 这条与 1.9.2 的行为保持一致（官方前端也可能把 code 挂在自己的路径上）。
        assertNotNull(SecondClassOauthProbe.accept(listOf(candidate("$official?code=ok1&state=dskt"))))
    }

    @Test
    fun missingStateIsRejected() {
        // 站点自己的统计码 / 分享码：没有 state=dskt。
        assertNull(SecondClassOauthProbe.accept(listOf(candidate("$official?code=share123"))))
        // state 值不对（上次授权残留的其它 state）。
        assertNull(SecondClassOauthProbe.accept(listOf(candidate("$official?code=abc&state=other"))))
        // hash 路由里的 state 不算：官方前端只把 state 放在查询串。
        assertNull(SecondClassOauthProbe.accept(listOf(candidate("$official#/ptu/login?code=abc&state=dskt"))))
    }

    @Test
    fun codeAndStateFromDifferentUrlsAreRejected() {
        // 候选 1：地址栏只有 code（state 在另一条 URL 上）→ 拒绝。
        // 候选 2：referrer 里是完整的一对，但那是**另一个**来源的旧会话 —— 也不能用来交付 code？
        // 实际上 callbackMark 只认单条 URL：只要同一条 URL 里 code+state 齐全就是可交付的回调，
        // 但两个候选**不能拼**成一对。这里验证「不拼接」：
        assertNull(
            SecondClassOauthProbe.accept(
                listOf(
                    candidate("$official?code=fromLocation"),
                    candidate("$official?state=dskt", Source.REFERRER),
                ),
            ),
        )
        // 而单条 URL 里 code 与 state 都齐时正常接受。
        val ok = SecondClassOauthProbe.accept(listOf(candidate("$official?code=ok1&state=dskt")))
        assertEquals("ok1", ok?.code)
    }

    @Test
    fun firstTrustworthyCandidateWinsAndJunkIsSkipped() {
        val accepted = SecondClassOauthProbe.accept(
            listOf(
                candidate(""), // 空
                candidate("https://example.com/?code=bad&state=dskt"), // 外部域名
                candidate("$official?code=fine&state=dskt"), // 合格
                candidate("$official?code=later&state=dskt"), // 不会被采用
            ),
        )
        assertEquals("fine", accepted?.code)
        // 一个都不合格 → null（调用方继续等待，而不是判定失败）。
        assertNull(
            SecondClassOauthProbe.accept(
                listOf(
                    candidate("https://example.com/?code=bad&state=dskt"),
                    candidate("$official?code=nostate"),
                    candidate("null"),
                ),
            ),
        )
    }

    @Test
    fun probePayloadIsParsedThenStrictlyChecked() {
        // PROBE_CODE_JS 的回报：{"src":"referrer","url":"…"}，且被 evaluateJavascript 再编码一层。
        val referrerRaw = "\"{\\\"src\\\":\\\"referrer\\\",\\\"url\\\":\\\"https://evil.example.com/?code=old1&state=dskt\\\"}\""
        val parsed = SecondClassWechatOauth.parseProbe(referrerRaw)
        assertNotNull(parsed)
        assertEquals(Source.REFERRER, parsed!!.source)
        // 解析成功不代表可信：外部域名照样被拒。
        assertNull(SecondClassOauthProbe.accept(listOf(parsed)))

        val good = SecondClassWechatOauth.parseProbe(
            "\"{\\\"src\\\":\\\"location\\\",\\\"url\\\":\\\"$official?code=live1&state=dskt\\\"}\"",
        )
        assertEquals("live1", SecondClassOauthProbe.accept(listOf(good!!))?.code)

        // 空回报 / null / 垃圾：解析阶段就返回 null，不产生任何候选。
        assertNull(SecondClassWechatOauth.parseProbe("\"\""))
        assertNull(SecondClassWechatOauth.parseProbe("null"))
        assertNull(SecondClassWechatOauth.parseProbe("<html>"))
        assertNull(SecondClassWechatOauth.parseProbe(null))
    }

    @Test
    fun probeScriptOnlyReportsCandidatesAndDoesNotTrustThem() {
        // 探针本身必须只回报 URL（由 callbackMark 统一判定），不能再「就地返回 code」。
        val js = SecondClassWechatOauth.PROBE_CODE_JS
        assertTrue("探针必须回报完整地址而不是捕获到的 code", js.contains("o.url=h"))
        assertTrue("探针必须回报来源，便于调用方判断优先级", js.contains("o.src='location'"))
        assertTrue(js.contains("o.src='referrer'"))
        // 不能再出现「直接返回捕获组」的老写法（那正是绕过 state/域名校验的入口）：
        // 旧的 `location.search.match(/code=([^&]+)/)` + `return m[1]` 必须彻底消失。
        assertFalse("探针不能再把捕获组当 code 直接返回", js.contains("return m[1]"))
        assertFalse("探针不能再自己解析 code 参数", js.contains("code=([^&#]+)"))
        // 有 code 时也只能回报整条地址。
        assertTrue(js.contains("return JSON.stringify(o)"))
    }

    // ---------------- generation：取消 / 重试 / 切入口后旧回调失效 ----------------

    @Test
    fun staleGenerationCannotChangeCurrentState() {
        val old = SecondClassOauthProbe.Attempt.of(41L)
        val current = SecondClassOauthProbe.Attempt.of(42L)
        // 旧代的延迟回调（白屏复查 / evaluateJavascript）对新的一次尝试没有任何权限。
        assertFalse(current.accepts(old.generation))
        assertTrue(current.accepts(current.generation))
        assertTrue(current.isStale(old.generation))
        // 新一代的确认同理：旧尝试也不应该认它（两个方向都要关门）。
        assertFalse(old.accepts(current.generation))
    }

    @Test
    fun everyStartGetsAFreshGeneration() {
        val a = SecondClassOauthProbe.Attempt.start()
        val b = SecondClassOauthProbe.Attempt.start()
        val c = SecondClassOauthProbe.Attempt.start()
        assertTrue(a.generation < b.generation && b.generation < c.generation)
        assertFalse(a.accepts(b.generation))
        assertFalse(b.accepts(c.generation))
    }

    // ---------------- 1.9.4 修复：旧 WebView 的异步回调必须真正失效 ----------------

    @Test
    fun staleGenerationCannotTriggerFail() {
        // 旧 WebView（gen=7）出厂后用户点了「重试」，现在生效的是 gen=8。
        var current = 8L
        val stale = SecondClassOauthProbe.GenerationGuard(7L) { current }
        assertFalse("旧代次的 fail 必须被拒绝", stale.settle())
        assertFalse(stale.isSettled)
        // 新代次照常可以报错。
        val fresh = SecondClassOauthProbe.GenerationGuard(8L) { current }
        assertTrue(fresh.settle())
        assertTrue(fresh.isSettled)
        // 同一代次只能结一次：交付过之后迟到的 fail 也不能再改状态。
        assertFalse(fresh.settle())
        current = 9L
        assertFalse("代次一变，正在等待的那一代立刻作废", SecondClassOauthProbe.GenerationGuard(8L) { current }.settle())
    }

    @Test
    fun staleProbeCannotDeliverCode() {
        var current = 21L
        val oldGuard = SecondClassOauthProbe.GenerationGuard(20L) { current }
        // 白屏复查 / evaluateJavascript 的迟到结果先问 guard，再决定要不要交付。
        assertFalse(oldGuard.stillCurrent())
        assertFalse("旧代次不能交付 code", oldGuard.settle())
        val live = SecondClassOauthProbe.GenerationGuard(21L) { current }
        assertTrue(live.stillCurrent())
        // 交付本身走严格校验：即便 guard 放行，非官方 / 缺 state 的 code 仍然交不出去。
        assertNull(SecondClassOauthProbe.accept("https://evil.example/cb?code=old&state=dskt"))
        assertNull(SecondClassOauthProbe.accept("$official?code=old"))
    }

    @Test
    fun staleOnStartedCannotChangeCurrentPhase() {
        // onStarted 的消费者只在「当前代次」时才改 phase，这里用同一套判断复现。
        var currentAttempt = 5
        var phase = AuthPhase.WAITING
        fun onStarted(armed: Int, value: String) {
            if (armed != currentAttempt) return
            phase = if (SecondClassOauthProbe.isHandoffSignal(value)) {
                AuthPhasePolicy.afterHandoff()
            } else {
                AuthPhasePolicy.afterReturn(phase)
            }
        }
        // 旧 WebView（armed=4）迟到的 onStarted：不允许改任何状态。
        onStarted(4, SecondClassOauthProbe.handoffSignal())
        assertEquals(AuthPhase.WAITING, phase)
        currentAttempt = 6
        onStarted(5, "https://open.weixin.qq.com/connect/oauth2/authorize")
        assertEquals("旧代次不能把新授权拉回别的状态", AuthPhase.WAITING, phase)
    }

    @Test
    fun freshGenerationStillAcceptsTheHandoffMarker() {
        val marker = SecondClassOauthProbe.handoffSignal()
        // 新代次可以正常接受 HANDOFF_MARKER。
        var current = 31L
        val guard = SecondClassOauthProbe.GenerationGuard(31L) { current }
        assertTrue(guard.stillCurrent())
        assertTrue(SecondClassOauthProbe.isHandoffSignal(marker))
        assertEquals(AuthPhase.HANDOFF, AuthPhasePolicy.afterHandoff())
        // 交接标记不是 URL：绝不能被 loadUrl 当地址用。
        assertFalse(SecondClassOauthProbe.isWechatHandoff(marker))
        assertFalse(marker.startsWith("http"))
        // 交接后回到 WAITING（用户从微信返回，继续等官方回调）。
        assertEquals(AuthPhase.WAITING, AuthPhasePolicy.afterReturn(AuthPhase.HANDOFF))
        // 交接全程都不能是失败态。
        assertFalse(AuthPhasePolicy.isFailure(AuthPhase.HANDOFF))
        assertTrue(AuthPhasePolicy.isWaiting(AuthPhase.HANDOFF))
    }

    // ---------------- 深链：交给微信不算失败 ----------------

    @Test
    fun wechatHandoffIsNotAFailure() {
        assertTrue(SecondClassOauthProbe.isWechatHandoff("weixin://wap/pay?prepayid=1"))
        assertTrue(SecondClassOauthProbe.isWechatHandoff("wx${SecondClassWechatOauth.DEFAULT_APP_ID}://oauth?state=dskt"))
        assertFalse(SecondClassOauthProbe.isWechatHandoff("https://open.weixin.qq.com/connect/oauth2/authorize"))
        assertFalse(SecondClassOauthProbe.isWechatHandoff("about:blank"))
        assertFalse(SecondClassOauthProbe.isWechatHandoff(null))

        // 状态机：交接 → HANDOFF（继续等），不是 FAILED。
        val afterHandoff = AuthPhasePolicy.afterHandoff()
        assertEquals(AuthPhase.HANDOFF, afterHandoff)
        assertFalse(AuthPhasePolicy.isFailure(afterHandoff))
        assertTrue("交接之后仍然在等待官方回调", AuthPhasePolicy.isWaiting(afterHandoff))
    }

    @Test
    fun afterReturningFromWechatWeKeepWaiting() {
        assertEquals(AuthPhase.WAITING, AuthPhasePolicy.afterReturn(AuthPhase.HANDOFF))
        // 已经超时 / 已取消 / 已完成：从微信返回不会把它们悄悄变回「等待」。
        assertEquals(AuthPhase.TIMEOUT, AuthPhasePolicy.afterReturn(AuthPhase.TIMEOUT))
        assertEquals(AuthPhase.IDLE, AuthPhasePolicy.afterReturn(AuthPhase.IDLE))
        assertEquals(AuthPhase.DONE, AuthPhasePolicy.afterReturn(AuthPhase.DONE))
        // 深链信号是显式的，不靠比较提示文案。
        assertTrue(SecondClassOauthProbe.isHandoffSignal(SecondClassOauthProbe.handoffSignal()))
        assertFalse(SecondClassOauthProbe.isHandoffSignal(SecondClassOauthProbe.HANDOFF_HINT))
        assertFalse(SecondClassOauthProbe.isHandoffSignal(null))
    }

    @Test
    fun timeoutIsTheOnlyPathToFailureAndItOffersRetry() {
        assertTrue(AuthPhasePolicy.shouldTimeOut(AuthPhase.WAITING))
        assertTrue(AuthPhasePolicy.shouldTimeOut(AuthPhase.HANDOFF))
        assertFalse("已经取消就不再判超时", AuthPhasePolicy.shouldTimeOut(AuthPhase.IDLE))
        assertFalse("已经拿到 code 就不再判超时", AuthPhasePolicy.shouldTimeOut(AuthPhase.DONE))
        assertTrue(AuthPhasePolicy.isFailure(AuthPhase.TIMEOUT))

        val message = SecondClassOauthProbe.probeTimeoutMessage()
        assertTrue(message, message.contains("重试"))
        assertTrue("超时文案要说清是在等什么", message.contains("微信"))
        assertTrue(SecondClassOauthProbe.authorizeTimeoutMs > 0L)
        assertEquals(
            SecondClassOauthProbe.AUTHORIZE_TIMEOUT_SECONDS * 1000L,
            SecondClassOauthProbe.authorizeTimeoutMs,
        )
    }

    // ---------------- 证书错误：继续 fail-closed ----------------

    @Test
    fun sslErrorsAreStillNeverAccepted() {
        // 探针改造不能顺带放宽证书：授权页只接受系统信任链，SslErrorHandler 必须 cancel()。
        val src = java.io.File(
            "src/main/java/com/ptu/campus/ui/screens/SecondClassLoginScreen.kt",
        ).readText()
        val ssl = src.substringAfter("override fun onReceivedSslError", "")
        assertTrue("证书错误必须统一 cancel()", ssl.contains("handler.cancel()"))
        assertFalse("绝不允许 proceed() 放行证书错误", ssl.contains("handler.proceed()"))
    }

    // ---------------- 既有严格判定保持不变 ----------------

    @Test
    fun callbackMarkStillRejectsShareCodesAndHashRoutes() {
        assertNull(SecondClassOauthWeb.callbackMark("$official?code=share123"))
        assertNull(SecondClassOauthWeb.callbackMark("$official#/ptu/login?code=abc&state=dskt"))
        assertNull(SecondClassOauthWeb.callbackMark("https://example.com/cb?code=abc&state=dskt"))
        val ok = SecondClassOauthWeb.callbackMark("$official?code=0a1B2c3D4e5F6g7H&state=dskt")
        assertEquals("0a1B2c3D4e5F6g7H", ok?.code)
    }

    // ---------------- 源码约束：回调入口逐个受守卫，旧 View 主动释放 ----------------

    @Test
    fun everyAsyncCallbackEntryIsGuardedAndTheOldWebViewIsReleased() {
        val src = java.io.File(
            "src/main/java/com/ptu/campus/ui/screens/SecondClassLoginScreen.kt",
        ).readText()

        // 1.9.4 的自校验写法必须彻底消失。
        assertFalse(
            "不能再用 attempt.accepts(attempt.generation) 自己校验自己",
            src.contains("attempt.accepts(attempt.generation)"),
        )

        // createAuthWebView 必须接受外部代次校验，并用它构造 guard。
        assertTrue(src.contains("isCurrentGeneration: () -> Boolean"))
        assertTrue(src.contains("SecondClassOauthProbe.GenerationGuard(attempt.generation)"))
        assertTrue("整体判断收敛到一个入口", src.contains("fun stillCurrent(): Boolean = guard.stillCurrent()"))
        assertTrue("交付与报错都必须先争取唯一结局", src.contains("if (code.isBlank() || !guard.settle()) return"))
        assertTrue(src.contains("if (!guard.settle()) return"))

        // 三个探针脚本的 evaluateJavascript 回调 + postDelayed 白屏复查都要过守卫。
        fun occurrences(haystack: String, needle: String): Int {
            var count = 0
            var from = haystack.indexOf(needle)
            while (from >= 0) {
                count += 1
                from = haystack.indexOf(needle, from + needle.length)
            }
            return count
        }

        // 文件末尾的帮助文档里也提到过 onPageFinished / onReceivedError，所以取**最后一次**
        // 出现的 `override fun onPageFinished` 作为真正的方法体起点。
        val pageFinishedAt = src.lastIndexOf("override fun onPageFinished")
        assertTrue("找不到 onPageFinished 实现", pageFinishedAt >= 0)
        val probeBlock = src.substring(pageFinishedAt)
            .substringBefore("override fun onReceivedError")
        assertEquals(
            "PROBE_CODE_JS / GREP_RENDERED_CODE_JS 各自一个回调，都要先问守卫",
            2,
            occurrences(probeBlock, "if (!stillCurrent() || !attempt.accepts(gen)) return@evaluateJavascript"),
        )
        val blankBlock = src.substringAfter("fun probeBlank", "").substringBefore("webViewClient = object")
        assertTrue(
            "BLANK_DOCUMENT_JS 的第一次回调要先问守卫",
            blankBlock.contains("if (!stillCurrent()) return@evaluateJavascript"),
        )
        assertEquals(
            "白屏复查的 postDelayed 与它的第二次 evaluateJavascript 也要过守卫",
            2,
            occurrences(blankBlock, "if (!stillCurrent() || !attempt.accepts(gen)) return@"),
        )

        // onStarted / onCode / onError 的调用点都在 createAuthWebView 里，且都在守卫之后。
        assertTrue(
            "深链分支必须先过守卫再回调 onStarted",
            src.contains("if (!stillCurrent()) return true") &&
                src.indexOf("if (!stillCurrent()) return true") < src.indexOf("onStarted(SecondClassOauthProbe.handoffSignal())"),
        )

        // 旧 WebView 离开组合时必须主动释放，而不是指望 key() 让回调自动失效。
        val release = src.substringAfter("onRelease = { view ->", "").substringBefore("},", missingDelimiterValue = "")
        assertTrue(release.contains("view.stopLoading()"))
        assertTrue(release.contains("view.loadUrl(\"about:blank\")"))
        assertTrue(release.contains("view.destroy()"))
        assertTrue("仍然要保留 key(authAttempt) 重建", src.contains("androidx.compose.runtime.key(authAttempt)"))
    }
}
