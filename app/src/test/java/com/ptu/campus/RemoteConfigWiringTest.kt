package com.ptu.campus

import com.ptu.campus.remote.RemoteConfig
import com.ptu.campus.remote.RemoteConfigPolicy
import com.ptu.campus.remote.RemoteConfigStore
import com.ptu.campus.remote.RemoteFeatureGate
import com.ptu.campus.remote.ServiceLinks
import com.ptu.campus.ui.v2.V2Catalog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 远程配置的**接线**测试（1.9.5 第二阶段）：不只验证解析器，还验证配置真的被界面消费。
 *
 * 覆盖四件事：
 * - `service_links` 的每个 id 都有页面在调用，且默认地址与远程覆盖都走同一个解析入口；
 * - 状态发布：拉取成功后写的是可观察状态，页面读它就能拿到新值；
 * - 学校功能页与服务页 / 今天页共用同一份功能开关（列表、主推卡片、点击回调一致）；
 * - 原生协议客户端的 id 不会出现在 `service_links` 里（那里没有安全的网页消费点）。
 *
 * 其中两条是「源码约束」测试：断言页面确实调用了对应的解析函数，而不是又写回字符串常量。
 * 这类断言在重构时最先报警，成本低、指向明确。
 */
class RemoteConfigWiringTest {

    @After
    fun clearStore() {
        RemoteConfigStore.resetForTest()
    }

    // ---------------- 1. service_links 的真实消费点 ----------------

    @Test
    fun `a every declared service link is a real page entry with a safe default`() {
        // 默认表与消费点清单必须一一对应（顺序也一致，配置文件的写法以此为准）。
        assertEquals(ServiceLinks.ALL, RemoteConfigPolicy.DEFAULT_SERVICE_LINKS.keys.toList())
        for (id in ServiceLinks.ALL) {
            val fallback = RemoteConfigPolicy.DEFAULT_SERVICE_LINKS.getValue(id)
            assertTrue("$id 的包内默认地址必须自己合法: $fallback", RemoteConfigPolicy.isSafeServiceUrl(fallback))
            assertEquals("没有配置时 $id 用包内默认", fallback, ServiceLinks.url(null, id))
        }
        // 原生协议客户端 / 登录页没有安全的网页消费点，绝不能留在表里当假开关。
        val removed = listOf(
            "library", "school-library", "jw", "school-jw", "campusnet", "ykt",
            "secondclass", "volunteer", "zyh", "cpdaily", "pangguai", "youxi", "laundry",
        )
        for (id in removed) {
            assertNull("$id 是原生协议端点，不能有远程覆盖", ServiceLinks.url(null, id))
            assertNull("$id 不应出现在 DEFAULT_SERVICE_LINKS", RemoteConfigPolicy.DEFAULT_SERVICE_LINKS[id])
        }
    }

    @Test
    fun `b a legal remote url replaces the packaged default`() {
        val remote = RemoteConfig(
            serviceLinks = mapOf(
                ServiceLinks.OFFICIAL_SITE to "https://www.ptu.edu.cn/v2/",
                ServiceLinks.SMART_CAMPUS to "https://one.ptu.edu.cn/portal",
                ServiceLinks.PAY_PLATFORM to "https://pay.ptu.edu.cn:8443/",
            ),
        )
        assertEquals("https://www.ptu.edu.cn/v2/", ServiceLinks.url(remote, ServiceLinks.OFFICIAL_SITE))
        assertEquals("https://one.ptu.edu.cn/portal", ServiceLinks.url(remote, ServiceLinks.SMART_CAMPUS))
        assertEquals("https://pay.ptu.edu.cn:8443/", ServiceLinks.url(remote, ServiceLinks.PAY_PLATFORM))

        // 同一份配置走 JSON 解析链路，结果必须一致（否则「线上配置」与「单测构造」会分叉）。
        val parsed = RemoteConfigPolicy.parse(RemoteConfigStore.toJson(remote))
        assertNotNull(parsed)
        assertEquals("https://www.ptu.edu.cn/v2/", ServiceLinks.url(parsed, ServiceLinks.OFFICIAL_SITE))
        assertEquals("https://one.ptu.edu.cn/portal", ServiceLinks.url(parsed, ServiceLinks.SMART_CAMPUS))
        assertEquals("https://pay.ptu.edu.cn:8443/", ServiceLinks.url(parsed, ServiceLinks.PAY_PLATFORM))
    }

    @Test
    fun `c an illegal remote url falls back to the packaged default`() {
        val bad = listOf(
            "http://www.ptu.edu.cn/",
            "javascript:alert(1)",
            "https://www.ptu.edu.cn@evil.com/",
            "https://www.ptu.edu.cn:/",
            "https://\\evil.com/",
        )
        for (url in bad) {
            // 手工构造的 RemoteConfig（绕过解析）也必须回退：effectiveServiceUrl 自己再校验一次。
            val config = RemoteConfig(serviceLinks = mapOf(ServiceLinks.OFFICIAL_SITE to url))
            assertEquals(
                "非法覆盖 $url 必须回退到包内默认",
                RemoteConfigPolicy.DEFAULT_SERVICE_LINKS.getValue(ServiceLinks.OFFICIAL_SITE),
                ServiceLinks.url(config, ServiceLinks.OFFICIAL_SITE),
            )
            // 走 JSON 时这一条直接不进 map。
            val json = """{"version":1,"service_links":{"official-site":"$url"}}"""
            val parsed = RemoteConfigPolicy.parse(json)
            assertNull("$url 不该被解析进 serviceLinks", parsed?.serviceLinks?.get(ServiceLinks.OFFICIAL_SITE))
        }
        // https://evil.com/ 是合法 URL，但不在官方 id 上做额外主机约束——正确行为是「被采用」，
        // 这里单独说明：service_links 的信任边界是「https + 合法主机」，不是白名单主机。
        // 真正的白名单只用在赞赏码（raw.githubusercontent.com）与更新下载地址上。
        assertEquals(
            "https://evil.com/",
            ServiceLinks.url(RemoteConfig(serviceLinks = mapOf(ServiceLinks.OFFICIAL_SITE to "https://evil.com/")), ServiceLinks.OFFICIAL_SITE),
        )
    }

    @Test
    fun `d official entry screens actually call the resolver`() {
        val about = source("ui/screens/AboutScreen.kt")
        assertTrue("关于页未接入智慧校园覆盖", about.contains("rememberServiceUrl(ServiceLinks.SMART_CAMPUS)"))
        assertTrue("关于页未接入官网覆盖", about.contains("rememberServiceUrl(ServiceLinks.OFFICIAL_SITE)"))
        assertTrue("按钮必须用解析后的地址", about.contains("OfficialLinkButton(\"打开智慧校园服务平台\", smartCampusUrl)"))
        assertTrue("按钮必须用解析后的地址", about.contains("OfficialLinkButton(\"打开莆田学院官网\", officialSiteUrl)"))
        assertFalse("关于页不能再写死 oss.ptu.edu.cn", about.contains("\"https://oss.ptu.edu.cn/\""))
        assertFalse("关于页不能再写死 www.ptu.edu.cn", about.contains("\"https://www.ptu.edu.cn/\""))

        val identity = source("ui/screens/IdentityScreen.kt")
        assertTrue(identity.contains("rememberServiceUrl(com.ptu.campus.remote.ServiceLinks.OFFICIAL_SITE)"))
        assertTrue(identity.contains("rememberServiceUrl(com.ptu.campus.remote.ServiceLinks.PAY_PLATFORM)"))
        assertTrue(identity.contains("OfficialLinkButton(\"打开莆田学院官网\", officialSiteUrl)"))
        assertTrue(identity.contains("OfficialLinkButton(\"打开官方缴费平台\", payPlatformUrl)"))
        assertFalse("身份码页不能再写死官网地址", identity.contains("\"https://www.ptu.edu.cn/\""))
        assertFalse("身份码页不能再写死缴费地址", identity.contains("\"https://sfpt.ptu.edu.cn/\""))
    }

    // ---------------- 2. 状态发布 ----------------

    @Test
    fun `e publishing a config notifies readers of the same snapshot`() {
        assertNull("冷启动没有缓存时应当是「无配置」", RemoteConfigStore.snapshot())
        val next = RemoteConfig(
            featureFlags = mapOf("second_class" to false),
            serviceLinks = mapOf(ServiceLinks.OFFICIAL_SITE to "https://www.ptu.edu.cn/x/"),
            qqGroup = "123456",
            sponsorCodeUrl = "https://raw.githubusercontent.com/x/y.png",
        )
        RemoteConfigStore.publish(next)
        assertEquals("发布后 snapshot 立即可见", next, RemoteConfigStore.snapshot())
        assertEquals("observe 与 snapshot 是同一份状态", next, RemoteConfigStore.observe())
        // 页面读到的开关、群号、赞赏码都来自这同一份状态。
        assertFalse(RemoteFeatureGate.isVisible(RemoteConfigStore.observe(), "secondclass"))
        assertEquals("123456", RemoteConfigPolicy.effectiveQqGroup(RemoteConfigStore.observe()))
        assertEquals("https://www.ptu.edu.cn/x/", ServiceLinks.url(RemoteConfigStore.observe(), ServiceLinks.OFFICIAL_SITE))

        RemoteConfigStore.resetForTest()
        assertNull("reset 后回到无配置", RemoteConfigStore.snapshot())
    }

    @Test
    fun `f fetch publishes the new state and pages subscribe to it`() {
        val store = source("remote/RemoteConfigStore.kt")
        // 快照本身就是 Compose 状态：页面读 snapshot()/observe() 即订阅。
        assertTrue(store.contains("private val current = mutableStateOf<RemoteConfig?>(null)"))
        assertTrue("fetchOnce 成功后必须发布状态", store.contains("publish(next)"))
        assertTrue(store.contains("fun observe(): RemoteConfig? = current.value"))
        // 仍然只拉一次、仍然先写缓存再发布。
        assertTrue(store.contains("if (!started.compareAndSet(false, true)) return"))
        assertTrue(store.indexOf("writeCache(appCtx, next)") < store.indexOf("publish(next)"))

        // 四个页面都必须读这份状态（而不是各自持有副本或只读一次就 remember 住）。
        for (page in listOf(
            "ui/v2/V2TodayPage.kt",
            "ui/v2/V2ServicesPage.kt",
            "ui/screens/AuthorSupportScreens.kt",
        )) {
            val src = source(page)
            assertTrue("$page 必须订阅远程配置状态", src.contains("com.ptu.campus.remote.remoteConfig()"))
        }
        // 今天页的搜索结果按配置做 remember key，否则配置更新后搜索结果不会刷新。
        assertTrue(source("ui/v2/V2TodayPage.kt").contains("remember(q, remoteConfig)"))
        // 赞助码地址按配置重算，配置发布后重新尝试加载新图。
        val author = source("ui/screens/AuthorSupportScreens.kt")
        assertTrue(author.contains("val remoteUrl = com.ptu.campus.remote.RemoteConfigPolicy.effectiveSponsorUrl(remoteConfig)"))
        assertTrue(author.contains("var remote by remember(remoteUrl)"))
        assertTrue(author.contains("LaunchedEffect(remoteUrl)"))
    }

    // ---------------- 3. 学校功能页的功能开关 ----------------

    @Test
    fun `g school hub list drops entries whose flag is off`() {
        val all = RemoteFeatureGate.visible(null, V2Catalog.school) { it.id }
        assertEquals("没有配置时学校功能页保持完整", V2Catalog.school, all)

        val config = RemoteConfig(
            featureFlags = mapOf(
                "second_class" to false,
                "volunteer" to false,
                "today_campus" to false,
                "library" to false,
            ),
        )
        val visible = RemoteFeatureGate.visible(config, V2Catalog.school) { it.id }
        val ids = visible.map { it.id }
        assertFalse("second_class 关掉后不能留第二课堂", ids.contains("secondclass"))
        assertFalse("volunteer 关掉后不能留志愿汇", ids.contains("zyh"))
        assertFalse("today_campus 关掉后不能留今日校园", ids.contains("school-cpdaily"))
        assertFalse("library 关掉后不能留图书馆", ids.contains("school-library"))
        // 未受控的入口照旧，顺序不变。
        assertEquals(listOf("school-jw", "school-rooms", "school-ykt", "school-perfect", "school-chaoxing", "school-cnet", "school-calendar", "school-import"), ids)

        // 主推位用的是同一个判定：配置关掉后两张卡都不该出现。
        assertFalse(RemoteFeatureGate.isVisible(config, V2Catalog.secondClass))
        assertFalse(RemoteFeatureGate.isVisible(config, V2Catalog.zyh))
        // 只关一个时，另一个必须还在。
        val onlySc = RemoteConfig(featureFlags = mapOf("second_class" to false))
        assertFalse(RemoteFeatureGate.isVisible(onlySc, V2Catalog.secondClass))
        assertTrue(RemoteFeatureGate.isVisible(onlySc, V2Catalog.zyh))
    }

    @Test
    fun `h school hub screen keeps list and featured cards on the same filter`() {
        val src = source("ui/screens/SchoolHubScreen.kt")
        // 列表走统一过滤，而不是自己写一份 if。
        assertTrue(src.contains("RemoteFeatureGate.visible(config, V2Catalog.school) { it.id }"))
        // 两张主推卡片各自受对应 flag 控制。
        assertTrue(src.contains("if (secondClassVisible)"))
        assertTrue(src.contains("if (zyhVisible)"))
        assertTrue(src.contains("RemoteFeatureGate.isVisible(config, V2Catalog.secondClass)"))
        assertTrue(src.contains("RemoteFeatureGate.isVisible(config, V2Catalog.zyh)"))
        // 不能有绕过过滤的写死列表。
        assertFalse(src.contains("V2Catalog.school.filter {"))
        // 过滤后为空时不渲染空卡片。
        assertTrue(src.contains("if (entries.isNotEmpty())"))
    }

    private fun source(relative: String): String {
        val file = java.io.File("src/main/java/com/ptu/campus/$relative")
        assertTrue("找不到源码：${file.absolutePath}", file.exists())
        return file.readText(Charsets.UTF_8)
    }
}
