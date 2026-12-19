package com.ptu.campus.shared.wanxiao

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 校园网 Dr.COM a79 认证页解析（Android util/CampusNetClient.PortalForm 的等价实现）。 */
class WanxiaoPortalTest {

    // 莆田学院 Dr.COM 认证页的骨架（input 顺序、hidden 字段、action 都用真实页面的形态）
    private val portalHtml = """
        <html><head><title>认证</title></head><body>
        <div style="display:none"><form name="search"></form></div>
        <form name="loginForm" action="/a79.htm?wlanacname=PTXY-Core" method="post" onsubmit="return checkForm(this);">
          <input type="text" name="DDDDD" value="" placeholder="请输入用户名">
          <input type="password" name="upass" value="">
          <input type="hidden" name="wlanacname" value="PTXY-Core">
          <input type="hidden" name="wlanuserip" value="10.31.219.65">
          <input type="hidden" name="wlanacIp" value="192.168.115.8">
          <input type="hidden" name="0MKKey" value="123456">
          <input type="submit" name="Submit" value="登录">
        </form>
        </body></html>
    """.trimIndent()

    private val portalUrl = WanxiaoSpec.DEFAULT_PORTAL_URL

    @Test
    fun parse_picks_form_with_password_input() {
        val form = PortalFormParser.parse(portalHtml, portalUrl)
            ?: error("应当解析到登录表单")
        assertEquals("http://192.168.115.8/a79.htm?wlanacname=PTXY-Core", form.action)
        assertEquals(listOf("DDDDD", "upass", "wlanacname", "wlanuserip", "wlanacIp", "0MKKey"), form.fields.map { it.name })
        assertEquals(listOf("text", "password", "hidden", "hidden", "hidden", "hidden"), form.fields.map { it.type })
    }

    @Test
    fun fill_replaces_account_password_and_keeps_hidden_values() {
        val form = PortalFormParser.parse(portalHtml, portalUrl)!!
        val filled = form.fill("2026132053", "p@ss")
        assertEquals(
            listOf(
                "DDDDD" to "2026132053",
                "upass" to "p@ss",
                "wlanacname" to "PTXY-Core",
                "wlanuserip" to "10.31.219.65",
                "wlanacIp" to "192.168.115.8",
                "0MKKey" to "123456",
            ),
            filled,
        )
    }

    @Test
    fun fill_falls_back_to_first_text_box_when_no_username_like_name() {
        val html = """<form action="/login"><input name="foo" type="text" value="x"><input type="password" name="p"></form>"""
        val form = PortalFormParser.parse(html, "http://10.0.0.1/a79.htm")!!
        assertEquals(listOf("foo" to "acct", "p" to "pw"), form.fill("acct", "pw"))
    }

    @Test
    fun parse_resolves_relative_and_absolute_actions() {
        val cases = mapOf(
            """<form action="a79.htm"><input type="password" name="p"></form>""" to "http://192.168.115.8/a79.htm",
            """<form action="/a79.htm"><input type="password" name="p"></form>""" to "http://192.168.115.8/a79.htm",
            """<form action="https://1.1.1.1/x"><input type="password" name="p"></form>""" to "https://1.1.1.1/x",
        )
        for ((html, expected) in cases) {
            val form = PortalFormParser.parse(html, portalUrl)!!
            assertEquals(expected, form.action)
        }
        // 没有 action 属性 → 用页面自身地址
        val noAction = PortalFormParser.parse("""<form><input type="password" name="p"></form>""", portalUrl)!!
        assertEquals(portalUrl, noAction.action)
    }

    @Test
    fun resolve_url_edge_cases() {
        val base = "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core"
        assertEquals("http://192.168.115.8/ok.htm", PortalFormParser.resolveUrl(base, "/ok.htm"))
        assertEquals("http://192.168.115.8/ok.htm", PortalFormParser.resolveUrl(base, "ok.htm"))
        assertEquals("http://192.168.115.8/a79.htm?x=1", PortalFormParser.resolveUrl(base, "?x=1"))
        assertEquals("http://192.168.115.8/a79.htm", PortalFormParser.resolveUrl(base, ""))
        assertEquals("https://e.com/p", PortalFormParser.resolveUrl(base, "https://e.com/p"))
        assertEquals("http://e.com/p", PortalFormParser.resolveUrl(base, "//e.com/p"))
        // 去掉查询串后按目录解析
        assertEquals("http://192.168.115.8/sub/b.htm", PortalFormParser.resolveUrl("http://192.168.115.8/sub/a.htm?q=1", "b.htm"))
    }

    @Test
    fun missing_password_form_returns_null() {
        assertNull(PortalFormParser.parse("<html><body>系统维护中</body></html>", portalUrl))
        assertNull(PortalFormParser.parse("""<form><input type="text" name="u"></form>""", portalUrl))
    }

    @Test
    fun success_and_failure_markers() {
        assertTrue(PortalFormParser.isSuccess("<html>认证成功</html>"))
        assertTrue(PortalFormParser.isSuccess("<script>LogonOk();</script>"))
        assertTrue(PortalFormParser.isSuccess("http://1.1.1.1/success.jsp"))
        assertFalse(PortalFormParser.isSuccess("<html>密码错误，请重试</html>"))
        assertEquals("密码错误", PortalFormParser.extractMessage("<div><span>密码错误</span></div>"))
        assertEquals(
            "账号或密码不对",
            PortalFormParser.extractMessage("""<font id="msg" class="red">账号或密码不对</font>"""),
        )
        assertEquals("认证失败", PortalFormParser.extractMessage("<p>认证失败，请检查账号</p>"))
        assertNull(PortalFormParser.extractMessage("<html>unknown</html>"))
    }

    @Test
    fun logout_markers() {
        assertTrue(PortalFormParser.isLogoutSuccess("注销成功"))
        assertTrue(PortalFormParser.isLogoutSuccess("http://192.168.115.8/logout.jsp"))
        assertFalse(PortalFormParser.isLogoutSuccess("认证成功"))
    }

    @Test
    fun ssid_keyword_matching() {
        assertTrue(PortalFormParser.matchesSsid("PTU-Campus", "PTU"))
        assertTrue(PortalFormParser.matchesSsid("ptu-wifi", "PTXY,PTU"))
        assertTrue(PortalFormParser.matchesSsid("x-PTU-5G", "PTXY | PTU"))
        assertFalse(PortalFormParser.matchesSsid("ChinaNet-1234", "PTU"))
        assertFalse(PortalFormParser.matchesSsid(null, "PTU"))
        assertFalse(PortalFormParser.matchesSsid("PTU", ""))
    }

    @Test
    fun looks_like_portal_detection() {
        assertTrue(PortalFormParser.looksLikePortal(portalHtml))
        assertTrue(PortalFormParser.looksLikePortal("<html><script>window.location='/a79.htm'</script></html>"))
        assertTrue(PortalFormParser.looksLikePortal("<html>上网认证</html>"))
        assertFalse(PortalFormParser.looksLikePortal("Microsoft Connect Test"))
    }

    @Test
    fun spec_defaults_match_android() {
        assertEquals(
            "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core&wlanuserip=10.31.219.65",
            WanxiaoSpec.DEFAULT_PORTAL_URL,
        )
        assertEquals("https://app.17wanxiao.com/campus/", WanxiaoSpec.BASE)
        assertEquals("66666666", WanxiaoSpec.DES_IV)
        val err = assertFailsWith<WanxiaoError> { throw WanxiaoError.input("缺少账号") }
        assertEquals(WanxiaoError.Kind.INPUT, err.kind)
    }
}
