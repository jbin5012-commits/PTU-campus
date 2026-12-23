package com.ptu.campus

import com.ptu.campus.remote.RemoteConfig
import com.ptu.campus.remote.RemoteConfigPolicy
import com.ptu.campus.remote.RemoteFeatureGate
import com.ptu.campus.remote.ServiceLinks
import com.ptu.campus.ui.AuthorSupportConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 远程配置的纯逻辑单测（1.9.5）。
 *
 * 覆盖用户要求的每一类行为：
 * - 合法配置被正确解析；
 * - 未知字段被忽略、缺失字段回落默认；
 * - 损坏 JSON / 错误 version 整份丢弃；
 * - 单个坏链接只丢那一条；
 * - 功能开关缺失默认开启、显式 false 隐藏入口；
 * - https 接受，http / javascript / 空串 / 乱码 / 相对路径一律拒绝；
 * - 赞赏码只认 raw.githubusercontent.com；
 * - 非法赞赏码与空群号回退包内默认。
 *
 * 这些都是纯函数断言，不触网、不依赖 Android 运行时（org.json 由 testImplementation 提供真实实现）。
 */
class RemoteConfigPolicyTest {

    // ---------------- 整份解析 ----------------

    @Test
    fun `a well formed config is parsed field by field`() {
        val config = RemoteConfigPolicy.parse(
            """
            {
              "version": 1,
              "feature_flags": {
                "today_campus": true,
                "second_class": false,
                "volunteer": true,
                "pangguai": false,
                "library": true,
                "youxi_laundry": false
              },
              "service_links": {
                "official-site": "https://www.ptu.edu.cn/",
                "pay-platform": "https://sfpt.ptu.edu.cn/"
              },
              "author": {
                "qq_group": "586395070",
                "sponsor_code_url": "https://raw.githubusercontent.com/jbin5012-commits/PTU-campus/main/app/src/main/res/drawable/sponsor_code.jpg"
              }
            }
            """.trimIndent(),
        )

        assertNotNull("合法配置不应被丢弃", config)
        val c = config!!
        assertEquals(false, c.featureFlags["second_class"])
        assertEquals(true, c.featureFlags["today_campus"])
        assertEquals("https://sfpt.ptu.edu.cn/", c.serviceLinks[ServiceLinks.PAY_PLATFORM])
        assertEquals("586395070", c.qqGroup)
        assertTrue(c.sponsorCodeUrl.startsWith("https://raw.githubusercontent.com/"))
    }

    @Test
    fun `b unknown fields are ignored and the rest still applies`() {
        val config = RemoteConfigPolicy.parse(
            """
            {
              "version": 1,
              "whatever": {"nested": [1, 2, 3]},
              "feature_flags": {"library": false, "not_a_real_flag": false},
              "service_links": {"official-site": "https://www.ptu.edu.cn/", "not_a_service": "https://evil.example.com/", "library": "https://mptu.ic.libtop.com/"}
            }
            """.trimIndent(),
        )!!

        assertEquals(false, config.featureFlags["library"])
        // 未知 flag 被忽略：既不报错也不进入 map。
        assertNull(config.featureFlags["not_a_real_flag"])
        assertEquals("https://www.ptu.edu.cn/", config.serviceLinks[ServiceLinks.OFFICIAL_SITE])
        // 未知服务标识被忽略，避免远程塞入任意入口。
        assertNull(config.serviceLinks["not_a_service"])
        // 原生协议客户端的 id（图书馆 libtop）不再是合法服务键：远程写进来也读不到。
        assertNull(config.serviceLinks["library"])
    }

    @Test
    fun `c broken json is rejected as a whole`() {
        assertNull(RemoteConfigPolicy.parse(null))
        assertNull(RemoteConfigPolicy.parse(""))
        assertNull(RemoteConfigPolicy.parse("   "))
        assertNull(RemoteConfigPolicy.parse("{"))
        assertNull(RemoteConfigPolicy.parse("[]"))
        assertNull(RemoteConfigPolicy.parse("null"))
        assertNull(RemoteConfigPolicy.parse("not json at all"))
    }

    @Test
    fun `d missing or unsupported version drops the whole document`() {
        assertNull("缺 version 视为损坏", RemoteConfigPolicy.parse("""{"feature_flags":{"library":false}}"""))
        assertNull("版本不认识", RemoteConfigPolicy.parse("""{"version":2}"""))
        assertNull("版本是字符串", RemoteConfigPolicy.parse("""{"version":"1"}"""))
        assertNull("版本是浮点", RemoteConfigPolicy.parse("""{"version":1.5}"""))
        assertNull("版本是布尔", RemoteConfigPolicy.parse("""{"version":true}"""))
        assertNull("版本是 null", RemoteConfigPolicy.parse("""{"version":null}"""))
        assertEquals(
            "version=1 正常放行",
            emptyMap<String, Boolean>(),
            RemoteConfigPolicy.parse("""{"version":1}""")!!.featureFlags,
        )
    }

    @Test
    fun `e missing sections fall back to empty values`() {
        val config = RemoteConfigPolicy.parse("""{"version":1}""")!!
        assertTrue(config.featureFlags.isEmpty())
        assertTrue(config.serviceLinks.isEmpty())
        assertEquals("", config.qqGroup)
        assertEquals("", config.sponsorCodeUrl)
    }

    // ---------------- 功能开关 ----------------

    @Test
    fun `f a missing flag counts as enabled`() {
        assertTrue(
            "没下发这个 flag 时必须保持可用（fail-open）",
            RemoteConfigPolicy.isFeatureEnabled(RemoteConfigPolicy.EMPTY, "library"),
        )
        assertTrue(
            "整份配置缺失时也不能藏入口",
            RemoteConfigPolicy.isFeatureEnabled(null, "library"),
        )
    }

    @Test
    fun `g an explicit false flag hides the entry`() {
        val config = RemoteConfig(featureFlags = mapOf("library" to false))
        assertFalse(RemoteConfigPolicy.isFeatureEnabled(config, "library"))

        // 服务页 / 首页用的是同一个 gate：服务 id 映射到同一个 flag。
        assertFalse(RemoteFeatureGate.isVisible(config, "library"))
        assertFalse(RemoteFeatureGate.isVisible(config, "school-library"))
        // 没被关的服务照常可见。
        assertTrue(RemoteFeatureGate.isVisible(config, "jw"))
        assertTrue(RemoteFeatureGate.isVisible(config, "zyh"))
    }

    @Test
    fun `h every gated service id maps to a known flag`() {
        // 保证映射表里的 flag 都在白名单内，不会出现「配了但永远读不到」的孤儿键。
        val gated = listOf(
            "cpdaily", "cpdaily-check", "school-cpdaily",
            "secondclass", "zyh", "pangguai",
            "library", "school-library",
            "laundry", "youxi", "youxi-query",
        )
        for (id in gated) {
            val flag = RemoteFeatureGate.flagOf(id)
            assertNotNull("$id 应当受某个 flag 控制", flag)
            assertTrue("$id 映射的 flag=$flag 必须在白名单内", flag in RemoteConfigPolicy.FEATURE_FLAGS)
        }
        // 不受控的入口永远可见。
        assertNull(RemoteFeatureGate.flagOf("jw"))
        assertTrue(RemoteFeatureGate.isVisible(RemoteConfig(featureFlags = emptyMap()), "jw"))
    }

    @Test
    fun `i batch filtering keeps order and drops only disabled items`() {
        val config = RemoteConfig(featureFlags = mapOf("second_class" to false, "volunteer" to false))
        val out = RemoteFeatureGate.visible(config, listOf("jw", "secondclass", "zyh", "library")) { it }
        assertEquals(listOf("jw", "library"), out)
    }

    // ---------------- 链接校验 ----------------

    @Test
    fun `j https urls are accepted`() {
        assertTrue(RemoteConfigPolicy.isSafeServiceUrl("https://jwgl.ptu.edu.cn/"))
        assertTrue(RemoteConfigPolicy.isSafeServiceUrl("https://mptu.ic.libtop.com/path?x=1#y"))
        assertTrue(RemoteConfigPolicy.isSafeServiceUrl("HTTPS://EXAMPLE.COM/"))
        // 显式端口只要在 1..65535 内仍算合法（连接目标仍是同一个主机）。
        assertTrue(RemoteConfigPolicy.isSafeServiceUrl("https://a.ptu.edu.cn:443/"))
        assertTrue(RemoteConfigPolicy.isSafeServiceUrl("https://a.ptu.edu.cn:8443/portal"))
    }

    @Test
    fun `k unsafe urls are rejected`() {
        val bad = listOf(
            null,
            "",
            "   ",
            "http://jwgl.ptu.edu.cn/",
            "javascript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "file:///etc/passwd",
            "weixin://dl/business",
            "//jwgl.ptu.edu.cn/",
            "jwgl.ptu.edu.cn",
            "https://",
            "https:///path",
            "https://.com/",
            "https://com./",
            "https://exa mple.com/",
            "https://example.com/\n<script>",
        )
        for (url in bad) {
            assertFalse("应当拒绝: $url", RemoteConfigPolicy.isSafeServiceUrl(url))
        }
    }

    @Test
    fun `k2 host port userinfo backslash and forged-host forms are rejected`() {
        val bad = listOf(
            // 空端口：URI 会把 `a.com:` 解析成 host=a.com、port=-1，只看 host 会漏过去。
            "https://a.com:/",
            "https://a.com:",
            // 多段端口 / 端口越界 / 非数字端口。
            "https://a.com:80:80/",
            "https://a.com:99999/",
            "https://a.com:65536/",
            "https://a.com:0/",
            "https://a.com:-1/",
            "https://a.com:abc/",
            // userinfo：主机判定与实际连接目标会不一致。
            "https://user:pw@a.com/",
            "https://user@a.com/",
            "https://a.com%2f@b.com/",
            "https://raw.githubusercontent.com@evil.com/a.png",
            // 反斜杠：部分解析器当成 '/'。
            "https://a.com\\@b.com/",
            "https://a.com\\/evil.com/",
            "https:\\a.com\\",
            // 非法主机：下划线、空 label、连续点、以 '-' 开头、尾点、IPv6 字面量。
            "https://exa_mple.com/",
            "https://a..com/",
            "https://-a.com/",
            "https://a-.com/",
            "https://a.com./",
            "https://[::1]/",
            "https://[2001:db8::1]/",
            // 伪造主机：把真主机塞进 path / fragment / 二次 scheme。
            "https://a.com#@b.com",
            "https://https://evil.com/",
            "https://a.com.evil.com@a.com/",
        )
        for (url in bad) {
            assertFalse("应当拒绝: $url", RemoteConfigPolicy.isSafeServiceUrl(url))
        }
    }

    @Test
    fun `k3 sponsor host cannot be forged through ports subdomains or escapes`() {
        val bad = listOf(
            "https://raw.githubusercontent.com:8443/a.png",
            "http://raw.githubusercontent.com/a.png",
            "https://raw.githubusercontent.com./a.png",
            "https://raw.githubusercontent.com.evil.com/a.png",
            "https://evil.raw.githubusercontent.com/a.png",
            "https://raw.githubusercontent.com@evil.com/a.png",
            "https://raw.githubusercontent.com%2f@evil.com/a.png",
            "https://evil.com/?u=https://raw.githubusercontent.com/a.png",
            "https://evil.com/#https://raw.githubusercontent.com/a.png",
            "https://raw.githubusercontent.com\\@evil.com/a.png",
        )
        for (url in bad) {
            assertFalse("赞赏码必须拒绝: $url", RemoteConfigPolicy.isAllowedSponsorUrl(url))
        }
        // 大小写不敏感，但必须严格是这一个主机。
        assertTrue(RemoteConfigPolicy.isAllowedSponsorUrl("https://RAW.GITHUBUSERCONTENT.COM/a.png"))
    }

    @Test
    fun `l one bad link does not drop the others`() {
        val config = RemoteConfigPolicy.parse(
            """
            {
              "version": 1,
              "service_links": {
                "official-site": "http://www.ptu.edu.cn/",
                "image/png": "https://www.ptu.edu.cn/",
                "campusnet": "javascript:alert(1)",
                "smart-campus": "https://oss.ptu.edu.cn/"
              }
            }
            """.trimIndent(),
        )!!

        assertNull("http 那条被丢弃", config.serviceLinks[ServiceLinks.OFFICIAL_SITE])
        assertNull("未知 id 那条被丢弃", config.serviceLinks["image/png"])
        assertNull("javascript: 那条被丢弃", config.serviceLinks["campusnet"])
        assertEquals("https 那条保留", "https://oss.ptu.edu.cn/", config.serviceLinks[ServiceLinks.SMART_CAMPUS])
    }

    @Test
    fun `m effective service url prefers remote then falls back`() {
        val config = RemoteConfig(serviceLinks = mapOf(ServiceLinks.OFFICIAL_SITE to "https://new.ptu.edu.cn/"))
        assertEquals("https://new.ptu.edu.cn/", RemoteConfigPolicy.effectiveServiceUrl(config, ServiceLinks.OFFICIAL_SITE))
        // 没覆盖的用包内默认。
        assertEquals(
            RemoteConfigPolicy.DEFAULT_SERVICE_LINKS[ServiceLinks.SMART_CAMPUS],
            RemoteConfigPolicy.effectiveServiceUrl(config, ServiceLinks.SMART_CAMPUS),
        )
        // 完全不认识的服务返回 null，调用方沿用原来的路由 / Intent。
        assertNull(RemoteConfigPolicy.effectiveServiceUrl(config, "grades"))
        assertNull(RemoteConfigPolicy.effectiveServiceUrl(config, "library"))
        // 配置整份缺失时仍然是包内默认。
        assertEquals(
            RemoteConfigPolicy.DEFAULT_SERVICE_LINKS[ServiceLinks.PAY_PLATFORM],
            RemoteConfigPolicy.effectiveServiceUrl(null, ServiceLinks.PAY_PLATFORM),
        )
    }

    // ---------------- 赞赏码 ----------------

    @Test
    fun `n sponsor code only accepts raw githubusercontent`() {
        assertTrue(
            RemoteConfigPolicy.isAllowedSponsorUrl(
                "https://raw.githubusercontent.com/jbin5012-commits/PTU-campus/main/a.png",
            ),
        )
        // http、别的主机、子域名伪装、userinfo 伪装全部拒绝。
        assertFalse(RemoteConfigPolicy.isAllowedSponsorUrl("http://raw.githubusercontent.com/a.png"))
        assertFalse(RemoteConfigPolicy.isAllowedSponsorUrl("https://evil.example.com/a.png"))
        assertFalse(
            RemoteConfigPolicy.isAllowedSponsorUrl("https://raw.githubusercontent.com.evil.com/a.png"),
        )
        assertFalse(
            RemoteConfigPolicy.isAllowedSponsorUrl("https://evil.com/?u=raw.githubusercontent.com"),
        )
        assertFalse(RemoteConfigPolicy.isAllowedSponsorUrl(""))
        assertFalse(RemoteConfigPolicy.isAllowedSponsorUrl(null))
    }

    @Test
    fun `o illegal sponsor url falls back to the packaged default`() {
        val bad = RemoteConfig(sponsorCodeUrl = "https://evil.example.com/a.png")
        assertEquals(AuthorSupportConfig.SPONSOR_CODE_URL_DEFAULT, RemoteConfigPolicy.effectiveSponsorUrl(bad))
        // 空配置同样回退。
        assertEquals(AuthorSupportConfig.SPONSOR_CODE_URL_DEFAULT, RemoteConfigPolicy.effectiveSponsorUrl(null))
        // 合法远程地址优先。
        val good = RemoteConfig(sponsorCodeUrl = "https://raw.githubusercontent.com/x/y/z.png")
        assertEquals("https://raw.githubusercontent.com/x/y/z.png", RemoteConfigPolicy.effectiveSponsorUrl(good))
    }

    @Test
    fun `p a non github sponsor url in json is dropped at parse time`() {
        val config = RemoteConfigPolicy.parse(
            """
            {"version":1,"author":{"qq_group":"123","sponsor_code_url":"https://evil.example.com/a.png"}}
            """.trimIndent(),
        )!!
        assertEquals("", config.sponsorCodeUrl)
        assertEquals("123", config.qqGroup)
    }

    // ---------------- QQ 群号 ----------------

    @Test
    fun `q qq group must be digits and falls back when invalid`() {
        assertEquals("586395070", RemoteConfigPolicy.effectiveQqGroup(null))
        assertEquals("586395070", RemoteConfigPolicy.effectiveQqGroup(RemoteConfig(qqGroup = "")))
        assertEquals("586395070", RemoteConfigPolicy.effectiveQqGroup(RemoteConfig(qqGroup = "   ")))
        assertEquals("123456", RemoteConfigPolicy.effectiveQqGroup(RemoteConfig(qqGroup = "123456")))

        // 非数字 / 超长在解析阶段就被丢掉。
        assertEquals("", RemoteConfigPolicy.parse("""{"version":1,"author":{"qq_group":"abc"}}""")!!.qqGroup)
        assertEquals("", RemoteConfigPolicy.parse("""{"version":1,"author":{"qq_group":"12-34"}}""")!!.qqGroup)
        assertEquals(
            "",
            RemoteConfigPolicy.parse("""{"version":1,"author":{"qq_group":"123456789012345678901"}}""")!!.qqGroup,
        )
    }

    // ---------------- 配置文件自身 ----------------

    @Test
    fun `r the shipped remote config is valid and safe`() {
        // 仓库根那份 remote-config.json 必须能通过自己的校验器：
        // 否则用户第一次拉取就会整份丢弃，等于配置没生效。
        val path = java.io.File("../remote-config.json")
        val file = if (path.exists()) path else java.io.File("remote-config.json")
        assertTrue("找不到 remote-config.json：${file.absolutePath}", file.exists())

        val config = RemoteConfigPolicy.parse(file.readText(Charsets.UTF_8))
        assertNotNull("仓库根的 remote-config.json 解析失败", config)
        val c = config!!
        for ((id, url) in c.serviceLinks) {
            assertTrue("service_links[$id] 不合法: $url", RemoteConfigPolicy.isSafeServiceUrl(url))
        }
        for ((flag, _) in c.featureFlags) {
            assertTrue("feature_flags 含未声明的 flag: $flag", flag in RemoteConfigPolicy.FEATURE_FLAGS)
        }
        if (c.sponsorCodeUrl.isNotBlank()) {
            assertTrue("sponsor_code_url 必须是 raw.githubusercontent.com", RemoteConfigPolicy.isAllowedSponsorUrl(c.sponsorCodeUrl))
        }
        // 这份配置默认不该关掉任何入口：1.9.5 的发布包行为与 1.9.4 一致。
        assertTrue("发布用的远程配置不应默认关闭任何功能", c.featureFlags.values.none { !it })
    }
}
