package com.ptu.campus

import com.ptu.campus.net.CampusNetPortal
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 校园网认证的纯逻辑契约（Dr.COM eportal + a79）。
 *
 * 这些用例锁的是「自动认证连不上」的四个真实原因：
 * 1. `wlanuserip` 写死成别人抓包里的地址 → AC 判「IP 被占用」；
 * 2. `user_account` 少了 `,0,` 前缀或 `@运营商` 后缀 → 报账号不存在；
 * 3. 只认页面表单、不认 `result`/`ret_code` 结构化返回 → 明明成功却判失败；
 * 4. 失败后死等网络事件，不再重试 → 热点抖动一次就整晚不认证。
 */
class CampusNetPortalTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    // ---------------------------------------------------------------- 账号参数

    @Test
    fun `账号参数带 0 前缀与运营商后缀`() {
        assertEquals(",0,2021001234@telecom", CampusNetPortal.accountParam("2021001234", "telecom"))
        assertEquals(",0,2021001234@cmcc", CampusNetPortal.accountParam("2021001234", "cmcc"))
        assertEquals(",0,2021001234@unicom", CampusNetPortal.accountParam("2021001234", "unicom"))
    }

    @Test
    fun `校园网套餐不加后缀`() {
        assertEquals("2021001234", CampusNetPortal.accountParam("2021001234", "campus"))
    }

    @Test
    fun `账号已带 at 后缀时不再重复拼`() {
        assertEquals("2021001234@telecom", CampusNetPortal.accountParam("2021001234@telecom", "telecom"))
    }

    @Test
    fun `运营商写法归一`() {
        assertEquals("telecom", CampusNetPortal.normalizeCarrier("中国电信"))
        assertEquals("telecom", CampusNetPortal.normalizeCarrier("CT"))
        assertEquals("cmcc", CampusNetPortal.normalizeCarrier("移动"))
        assertEquals("unicom", CampusNetPortal.normalizeCarrier("中国联通"))
        assertEquals("campus", CampusNetPortal.normalizeCarrier("校园网"))
        assertEquals("telecom", CampusNetPortal.normalizeCarrier(""))
        assertEquals("telecom", CampusNetPortal.normalizeCarrier("看不懂的写法"))
    }

    // ---------------------------------------------------------------- 本机 IP 改写

    @Test
    fun `wlanuserip 换成本机地址`() {
        val url = "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core&wlanuserip=10.31.219.65"
        val out = CampusNetPortal.rewriteWlanUserIp(url, "10.31.7.88")
        assertTrue(out.contains("wlanuserip=10.31.7.88"))
        assertFalse(out.contains("10.31.219.65"))
        assertTrue(out.contains("wlanacname=PTXY-Core"))
    }

    @Test
    fun `wlan_user_ip 下划线写法也认`() {
        val url = "http://10.0.0.1/eportal/?c=Portal&wlan_user_ip=1.1.1.1&x=2"
        val out = CampusNetPortal.rewriteWlanUserIp(url, "10.31.7.88")
        assertEquals("http://10.0.0.1/eportal/?c=Portal&wlan_user_ip=10.31.7.88&x=2", out)
    }

    @Test
    fun `没有 IP 参数时原样返回`() {
        val url = "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core"
        assertEquals(url, CampusNetPortal.rewriteWlanUserIp(url, "10.31.7.88"))
    }

    @Test
    fun `IP 为空时不改写`() {
        val url = "http://192.168.115.8/a79.htm?wlanuserip=10.31.219.65"
        assertEquals(url, CampusNetPortal.rewriteWlanUserIp(url, ""))
    }

    @Test
    fun `能读出已有的 wlanuserip`() {
        assertEquals("10.31.219.65", CampusNetPortal.wlanUserIpOf("http://a/a79.htm?wlanuserip=10.31.219.65&b=1"))
        assertNull(CampusNetPortal.wlanUserIpOf("http://a/a79.htm?b=1"))
    }

    // ---------------------------------------------------------------- origin 推导

    @Test
    fun `未写端口时 eportal 的 801 排在 80 前面`() {
        val list = CampusNetPortal.origins("http://192.168.115.8/a79.htm?wlanacname=PTXY-Core")
        // 学校 eportal 固定在 801；旧实现先打 80，拿到 a79 的 HTML 当「未识别响应」塞进诊断。
        assertEquals("http://192.168.115.8:801", list[0])
        assertTrue(list.contains("http://192.168.115.8"))
        assertTrue(list.size <= CampusNetPortal.MAX_ORIGINS)
    }

    @Test
    fun `候选端口互不重复且覆盖 80 801 8080`() {
        val list = CampusNetPortal.origins("http://10.1.2.3/eportal/")
        assertEquals(list.size, list.distinct().size)
        assertEquals("http://10.1.2.3:801", list[0])
        assertTrue(list.any { it == "http://10.1.2.3" })
        assertTrue(list.any { it == "http://10.1.2.3:8080" })
    }

    @Test
    fun `显式端口排在第一位`() {
        val list = CampusNetPortal.origins("http://10.1.2.3:801/eportal/")
        assertEquals("http://10.1.2.3:801", list[0])
    }

    @Test
    fun `非法地址不产生候选`() {
        assertTrue(CampusNetPortal.origins("").isEmpty())
        assertTrue(CampusNetPortal.origins("not a url").isEmpty())
    }

    @Test
    fun `AC 名从 URL 取，取不到用默认值`() {
        assertEquals("PTXY-Core", CampusNetPortal.acName("http://1.2.3.4/a79.htm?wlanacname=PTXY-Core"))
        assertEquals("PTXY-Core", CampusNetPortal.acName("http://1.2.3.4/a79.htm"))
        assertEquals("PTXY-Core", CampusNetPortal.acName(""))
    }

    // ---------------------------------------------------------------- 响应判定

    @Test
    fun `result 为 1 即成功`() {
        val r = CampusNetPortal.classify("""dr1699999999999({"result":"1","msg":"认证成功"})""")
        assertTrue(r.ok)
        assertFalse(r.already)
        assertEquals("认证成功", r.message)
    }

    @Test
    fun `result 为数字 1 也算成功`() {
        assertTrue(CampusNetPortal.classify("""dr1({"result":1})""").ok)
    }

    @Test
    fun `ret_code 为 2 表示已在线`() {
        val r = CampusNetPortal.classify("""dr1({"result":"0","ret_code":"2","msg":"您已在线"})""")
        assertTrue(r.ok)
        assertTrue(r.already)
    }

    @Test
    fun `ret_code 为 4 表示账号或密码错`() {
        val r = CampusNetPortal.classify("""dr1({"result":"0","ret_code":"4","msg":"账号或密码错误"})""")
        assertFalse(r.ok)
        assertEquals("4", r.retCode)
    }

    @Test
    fun `ACSetting 的 Msg 00 表示成功`() {
        assertTrue(CampusNetPortal.classify("Msg=00;time=0;msga='认证成功';").ok)
    }

    @Test
    fun `ACSetting 的失败码带出原文`() {
        val r = CampusNetPortal.classify("Msg=01;time=0;msga='无法获取用户认证账号！';")
        assertFalse(r.ok)
        assertEquals("无法获取用户认证账号！", r.message)
    }

    @Test
    fun `页面标记也能判定`() {
        assertTrue(CampusNetPortal.classify("<html>Dr.COMWebLoginID_3.htm</html>").ok)
        assertFalse(CampusNetPortal.classify("<html>Dr.COMWebLoginID_2.htm</html>").ok)
    }

    @Test
    fun `空响应与乱码响应不判成功`() {
        assertFalse(CampusNetPortal.classify("").ok)
        assertFalse(CampusNetPortal.classify("<html>502 Bad Gateway</html>").ok)
    }

    @Test
    fun `IP 被占用的提示被识别`() {
        val r = CampusNetPortal.classify("""dr1({"result":"0","ret_code":"9","msg":"该IP已被占用"})""")
        assertFalse(r.ok)
        assertTrue(r.message.contains("IP") || r.message.contains("占用"))
    }

    // ---------------------------------------------------------------- 认证页指纹

    @Test
    fun `Dr COM 表单页被认成认证页`() {
        assertTrue(CampusNetPortal.looksPortalHtml("""<form><input name="DDDDD"><input name="upass" type="password"></form>"""))
        assertTrue(CampusNetPortal.looksPortalHtml("""<script>location.href='/eportal/?c=Portal'</script>"""))
        assertFalse(CampusNetPortal.looksPortalHtml("""{"status":"ok"}"""))
    }

    // ---------------------------------------------------------------- 退避

    @Test
    fun `退避 5 15 30 60 封顶`() {
        assertEquals(5_000L, CampusNetPortal.backoffMs(1))
        assertEquals(15_000L, CampusNetPortal.backoffMs(2))
        assertEquals(30_000L, CampusNetPortal.backoffMs(3))
        assertEquals(60_000L, CampusNetPortal.backoffMs(4))
        assertEquals(60_000L, CampusNetPortal.backoffMs(99))
    }

    // ---------------------------------------------------------------- 真实请求形状

    @Test
    fun `eportal 登录 URL 参数齐全且账号已编码`() {
        val url = CampusNetPortal.eportalUrl(
            origin = "http://192.168.115.8:801",
            account = "2021001234",
            password = "p@ss word",
            clientIp = "10.31.7.88",
            acName = "PTXY-Core",
            carrier = "telecom",
            ts = 1699999999999L,
        )
        assertTrue(url.startsWith("http://192.168.115.8:801/eportal/?c=Portal&a=login"))
        assertTrue(url.contains("callback=dr1699999999999"))
        assertTrue(url.contains("login_method=1"))
        // ,0,2021001234@telecom 必须整段被 URL 编码
        assertTrue(url.contains("user_account=%2C0%2C2021001234%40telecom"))
        assertTrue(url.contains("user_password=p%40ss+word"))
        assertTrue(url.contains("wlan_user_ip=10.31.7.88"))
        assertTrue(url.contains("wlan_user_mac=000000000000"))
        assertTrue(url.contains("wlan_ac_name=PTXY-Core"))
        assertTrue(url.contains("jsVersion=3.0"))
    }

    @Test
    fun `登录请求真的发到 eportal 且带回 result 1`() {
        server.enqueue(MockResponse().setBody("""dr123({"result":"1","msg":"认证成功"})"""))
        val url = CampusNetPortal.eportalUrl(
            origin = server.url("/").toString().trimEnd('/'),
            account = "2021001234",
            password = "secret",
            clientIp = "10.31.7.88",
            ts = 123L,
        )
        val body = okhttp3.OkHttpClient()
            .newCall(okhttp3.Request.Builder().url(url).build())
            .execute().use { it.body?.string().orEmpty() }
        val req: RecordedRequest = server.takeRequest()
        assertTrue(req.path!!.startsWith("/eportal/?"))
        assertTrue(req.path!!.contains("a=login"))
        assertTrue(CampusNetPortal.classify(body).ok)
    }

    @Test
    fun `注销 URL 指向 logout`() {
        val url = CampusNetPortal.eportalLogoutUrl("http://10.0.0.1:801", "10.31.7.88", 42L)
        assertTrue(url.contains("a=logout"))
        assertTrue(url.contains("wlan_user_ip=10.31.7.88"))
    }
}
