package com.ptu.campus

import com.ptu.campus.net.CampusNetPortal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「校园网无法自动连接」的回归用例（纯逻辑，不碰 Android / 不碰网络）。
 *
 * 每一条都对应一个真实故障：
 * 1. `result` 的四种写法只认一种 → 明明登录成功却报「未识别响应」；
 * 2. `ret_code=2`（账号在别的设备在线）被当成「本机已认证」→ 用户看着「已在线」却上不了网；
 * 3. 注销请求不带账号密码 → AC 不认，注销无效，重登继续 ret_code=2，无限循环；
 * 4. 非认证端口（80 上的 a79 页面 / 运营商劫持页）的 HTML 被当成认证失败原因 → 诊断全是噪声；
 * 5. 探测到的「认证页」是运营商劫持页 → 把账号密码提交给错误的服务器。
 */
class CampusNetFlowTest {

    // ------------------------------------------------------------ 1. result / ret_code 解析

    @Test
    fun `result 的四种写法都能认出成功`() {
        val bodies = listOf(
            """dr1({"result":"1","msg":"认证成功"})""",          // 标准 JSONP
            """dr1({"result":1})""",                              // 上游脚本专门判断的兄弟写法
            """dr1({'result':'1'})""",                            // 单引号老 AC
            """{"result": 1, "msg": "ok"}""",                     // 非严格 JS 对象
        )
        bodies.forEach { body ->
            val r = CampusNetPortal.classify(body)
            assertTrue("应判成功：$body", r.ok)
            assertFalse(r.already)
        }
    }

    @Test
    fun `带引号与不带引号的 ret_code 都能读出来`() {
        assertEquals("2", CampusNetPortal.classify("""dr1({"result":"0","ret_code":"2"})""").retCode)
        assertEquals("2", CampusNetPortal.classify("""dr1({"result":"0","ret_code":2})""").retCode)
        assertEquals("4", CampusNetPortal.classify("""dr1({"result":"0","ret_code":4,"msg":"密码错误"})""").retCode)
    }

    @Test
    fun `field 不会被相邻字段与引号带偏`() {
        val json = """{"result":"0","ret_code":"4","msg":"认证失败","user_account":"2021001234"}"""
        assertEquals("0", CampusNetPortal.field(json, "result"))
        assertEquals("4", CampusNetPortal.field(json, "ret_code"))
        assertEquals("认证失败", CampusNetPortal.field(json, "msg"))
        assertEquals("2021001234", CampusNetPortal.field(json, "user_account"))
        assertNull(CampusNetPortal.field(json, "not_exists"))
    }

    // ------------------------------------------------------------ 2. 已在线 / 密码错

    @Test
    fun `ret_code 2 表示有旧会话而不是真正的成功`() {
        val r = CampusNetPortal.classify("""dr1({"result":"0","ret_code":"2","msg":"您已在线"})""")
        assertTrue("ok=true 只是说请求被受理", r.ok)
        assertTrue("必须标记 already，让上层去注销", r.already)
        assertTrue("必须标记 staleSession", r.staleSession)
        // AC 原文优先，别用模板话术覆盖
        assertEquals("您已在线", r.message)
    }

    @Test
    fun `ret_code 4 是账号或密码错并带出原文`() {
        val r = CampusNetPortal.classify("""dr1({"result":"0","ret_code":"4","msg":"账号密码不正确"})""")
        assertFalse(r.ok)
        assertTrue(r.message.contains("账号密码不正确"))
        assertTrue("要给用户补救提示", r.message.contains("运营商"))
    }

    @Test
    fun `IP 冲突被识别成无法通过重试解决的问题`() {
        val r = CampusNetPortal.classify("""dr1({"result":"0","ret_code":"9","msg":"该IP已被占用"})""")
        assertFalse(r.ok)
        assertTrue(r.ipConflict)
        assertTrue(CampusNetPortal.looksIpConflict("该IP已被占用"))
        assertTrue(CampusNetPortal.looksIpConflict("IP conflict"))
        assertFalse(CampusNetPortal.looksIpConflict("账号密码不正确"))
    }

    // ------------------------------------------------------------ 3. 注销 URL

    @Test
    fun `注销 URL 与登录 URL 只差 a 参数`() {
        val login = CampusNetPortal.eportalUrl("http://10.0.0.1:801", "2021001234", "pwd", "10.31.7.88", ts = 5L)
        val logout = CampusNetPortal.eportalLogoutWithCredsUrl("http://10.0.0.1:801", "2021001234", "pwd", "10.31.7.88", ts = 5L)
        assertEquals(login.replace("a=login", "a=logout"), logout)
        // 旧实现把账号密码清空，很多 AC 直接回 result=0，注销形同虚设。
        assertTrue(logout.contains("user_account=%2C0%2C2021001234%40telecom"))
        assertTrue(logout.contains("user_password=pwd"))
        assertTrue(logout.contains("wlan_user_ip=10.31.7.88"))
        assertTrue(logout.contains("a=logout"))
    }

    @Test
    fun `重登 URL 换了新的时间戳`() {
        val login = CampusNetPortal.eportalUrl("http://10.0.0.1:801", "a", "b", "10.0.0.2", ts = 1000L)
        val again = CampusNetPortal.eportalLoginUrlFresh("http://10.0.0.1:801", "a", "b", "10.0.0.2", ts = 1000L)
        assertTrue(login.contains("callback=dr1000"))
        assertTrue("同一秒内重登会拿到上一次的回放响应", again.contains("callback=dr2000"))
        assertTrue(again.contains("a=login"))
    }

    @Test
    fun `老的无凭据注销地址仍可用`() {
        val url = CampusNetPortal.eportalLogoutUrl("http://10.0.0.1:801", "10.31.7.88", 42L)
        assertTrue(url.contains("a=logout"))
        assertTrue(url.contains("wlan_user_ip=10.31.7.88"))
    }

    // ------------------------------------------------------------ 4. 非认证端口

    @Test
    fun `a79 登录页不会被当成认证失败原因`() {
        val page = """<html><head><title>Dr.COM</title></head><body>
            <form action="/a79.htm" method="post">
              <input name="DDDDD"><input name="upass" type="password">
            </form></body></html>"""
        val r = CampusNetPortal.classify(page, "http://10.0.0.1")
        assertFalse(r.ok)
        assertTrue("必须标记 notEportal 让守护换端口", r.notEportal)
    }

    @Test
    fun `404 与劫持页不污染诊断`() {
        listOf(
            "<html><body>404 Not Found</body></html>",
            "<html><body><h1>中国移动 WiFi 登录</h1></body></html>",
            """{"error":"not found"}""",
        ).forEach { body ->
            val r = CampusNetPortal.classify(body)
            assertFalse(body, r.ok)
            assertTrue("应标记 notEportal：$body", r.notEportal)
        }
    }

    @Test
    fun `真正的 a79 结果页仍能判定`() {
        assertTrue(CampusNetPortal.classify("<html>Dr.COMWebLoginID_3.htm</html>").ok)
        assertFalse(CampusNetPortal.classify("<html>Dr.COMWebLoginID_2.htm</html>").ok)
        // 失败页里也常写「认证成功」的说明文字：失败标记必须优先。
        val fail = """<html><body>Dr.COMWebLoginID_2.htm
            <p>若您看到「认证成功」说明已在线</p></body></html>"""
        assertFalse(CampusNetPortal.classify(fail).ok)
    }

    @Test
    fun `ACSetting 的 Msg 行两种引号都认`() {
        assertTrue(CampusNetPortal.classify("Msg=00;time=0;msga='认证成功';").ok)
        assertTrue(CampusNetPortal.classify("""Msg=0;time=0;msga="认证成功";""").ok)
        val r = CampusNetPortal.classify("Msg=01;time=0;msga='无法获取用户认证账号！';")
        assertFalse(r.ok)
        assertEquals("无法获取用户认证账号！", r.message)
    }

    // ------------------------------------------------------------ 5. 认证页候选与内网校验

    @Test
    fun `只有内网主机才有资格当认证页`() {
        assertTrue(CampusNetPortal.isIntranetHost("192.168.115.8"))
        assertTrue(CampusNetPortal.isIntranetHost("10.31.7.88"))
        assertTrue(CampusNetPortal.isIntranetHost("172.16.0.1"))
        assertTrue(CampusNetPortal.isIntranetHost("100.64.1.1"))
        assertTrue(CampusNetPortal.isIntranetHost("auth.edu.cn"))
        // 公网劫持页 / 运营商门户 / 抓包工具体
        assertFalse(CampusNetPortal.isIntranetHost("www.baidu.com"))
        assertFalse(CampusNetPortal.isIntranetHost("8.8.8.8"))
        assertFalse(CampusNetPortal.isIntranetHost("mitmproxy"))
        assertFalse(CampusNetPortal.isIntranetHost(""))
    }

    @Test
    fun `a79 表单页按 80 端口推导`() {
        assertEquals("http://10.0.0.1/a79.htm", CampusNetPortal.a79PortalUrl("http://10.0.0.1:801"))
        assertEquals("http://10.0.0.1/a79.htm", CampusNetPortal.a79PortalUrl("http://10.0.0.1:801/eportal/"))
        assertEquals("10.0.0.1", CampusNetPortal.hostOf("http://10.0.0.1:801/eportal/?c=Portal"))
    }

    // ------------------------------------------------------------ 6. 只读本机 IP，不伪造 IP

    @Test
    fun `没有本机 IP 时不改写也不猜`() {
        // 认证客户端在 IP 为空时会**跳过提交**，所以这里锁住「空 IP 原样返回」的语义，
        // 避免有人再加一个「用配置里的 IP 兜底」——那正是拿别人 IP 认证的老 bug。
        val url = "http://10.0.0.1/a79.htm?wlanuserip=10.31.219.65"
        assertEquals(url, CampusNetPortal.rewriteWlanUserIp(url, ""))
        assertEquals(url, CampusNetPortal.rewriteWlanUserIp(url, "   "))
        assertNotNull(CampusNetPortal.wlanUserIpOf(url))
    }

    @Test
    fun `认证页推导的候选顺序稳定且有限`() {
        val a = CampusNetPortal.origins("http://10.0.0.1/a79.htm")
        val b = CampusNetPortal.origins("http://10.0.0.1/eportal/")
        assertEquals(a, b)
        assertEquals(a.size, a.distinct().size)
        assertTrue(a.size <= CampusNetPortal.MAX_ORIGINS)
        assertTrue(a.first().endsWith(":${CampusNetPortal.EPORTAL_PORT}"))
    }

    // ------------------------------------------------------------ 7. 退避

    @Test
    fun `退避不会无限增长也不会为零`() {
        assertEquals(5_000L, CampusNetPortal.backoffMs(1))
        assertEquals(60_000L, CampusNetPortal.backoffMs(10))
        assertEquals(5_000L, CampusNetPortal.backoffMs(0))
        assertEquals(5_000L, CampusNetPortal.backoffMs(-3))
    }
}
