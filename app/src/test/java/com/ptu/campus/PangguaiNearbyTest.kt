package com.ptu.campus

import com.ptu.campus.pangguai.LocationGate
import com.ptu.campus.pangguai.LocationSnapshot
import com.ptu.campus.pangguai.PangguaiAppointment
import com.ptu.campus.pangguai.PangguaiClient
import com.ptu.campus.pangguai.PangguaiLastOrder
import com.ptu.campus.pangguai.PangguaiNearbyApi
import com.ptu.campus.pangguai.PangguaiNearbyClient
import com.ptu.campus.pangguai.PangguaiNearbyDevice
import com.ptu.campus.pangguai.PangguaiNearbyLookup
import com.ptu.campus.pangguai.PangguaiNearbyOrigin
import com.ptu.campus.pangguai.PangguaiNearbyOutcome
import com.ptu.campus.pangguai.PangguaiNearbyPayload
import com.ptu.campus.pangguai.PangguaiNearbyRequest
import com.ptu.campus.pangguai.PangguaiNearbyRules
import com.ptu.campus.pangguai.PangguaiResult
import com.ptu.campus.pangguai.parseAppointments
import com.ptu.campus.pangguai.parseNearbyPayload
import com.ptu.campus.pangguai.planShops
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 「附近设备」的回归测试。
 *
 * 覆盖四件事：
 * 1. 门店设备列表请求真的打到 `/appointNew/newNearByList`，且拼接了 `shopId` 并带上签名头；
 * 2. 响应解析对已知结构、未知结构、空列表三种情况给出不同结论（未知结构绝不能伪装成空列表）；
 * 3. 距离的 haversine 计算与 m/km 文案；
 * 4. 401 会被上层识别为「未授权」，而不是普通网络错误。
 *
 * 全部走本地 MockWebServer / 假实现，不访问真实胖乖服务。
 */
class PangguaiNearbyTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client(token: String = "tok_nearby") = PangguaiClient(
        baseUrl = server.url("/").toString().trimEnd('/'),
        token = token,
        http = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build(),
        clock = { 1700000000000L },
        brand = "OnePlus",
        androidRelease = "17",
        deviceId = "",
    )

    private fun ok(data: String) = MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json; charset=utf-8")
        .setBody("""{"code":0,"msg":"成功","data":$data}""")

    // ---------------- 请求签名 / 路径 ----------------

    @Test
    fun shopDevices_posts_to_newNearByList_with_shopId_and_signed_headers() = runBlocking {
        server.enqueue(ok("""{"items":[{"goodsId":"9001","name":"3F 洗衣机 A"}]}"""))
        val api = PangguaiNearbyClient(client())
        val result = api.shopDevices("1234")
        assertTrue(result is PangguaiResult.Ok)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/appointNew/newNearByList", recorded.path)
        // 目录登记的 required_form 只有 shopId，请求体也只应该带它（外加签名用的 token）。
        assertEquals("shopId=1234&token=tok_nearby", recorded.body.readUtf8())
        // 与 PangguaiClient 其它接口同一套签名头，缺一个服务端就会拒。
        assertEquals("tok_nearby", recorded.getHeader("Authorization"))
        assertEquals("1.153.0", recorded.getHeader("Version"))
        assertEquals("android_app", recorded.getHeader("channel"))
        assertEquals("1700000000000", recorded.getHeader("timestamp"))
        assertNotNull(recorded.getHeader("sign"))
    }

    @Test
    fun appointmentList_posts_page_and_pageSize() = runBlocking {
        server.enqueue(ok("""{"items":[{"id":"o1","goodsId":"g1","shop":{"shopId":"77","name":"XX 洗衣房"}}]}"""))
        val api = PangguaiNearbyClient(client())
        val result = api.appointmentHistory()
        assertTrue(result is PangguaiResult.Ok)

        val recorded = server.takeRequest()
        assertEquals("/shower/appoint/list", recorded.path)
        assertEquals("page=1&pageSize=10&token=tok_nearby", recorded.body.readUtf8())
    }

    @Test
    fun recentDevice_posts_empty_form_to_lastOrder() = runBlocking {
        server.enqueue(ok("""{"goodsId":"g1","orderNo":"2026"}"""))
        val api = PangguaiNearbyClient(client())
        assertTrue(api.recentDevice() is PangguaiResult.Ok)

        val recorded = server.takeRequest()
        assertEquals("/shower/goods/lastOrder", recorded.path)
        // 只有 token，没有设备参数：这个接口就是「上次用过哪台设备」。
        assertEquals("token=tok_nearby", recorded.body.readUtf8())
    }

    // ---------------- 响应解析 ----------------

    @Test
    fun parseNearbyPayload_reads_items_array() {
        val payload = parseNearbyPayload(
            JSONObject(
                """{"items":[
                    {"goodsId":"9001","name":"3F 洗衣机 A","categoryCode":"wash","shopId":"1234",
                     "shopName":"3F 洗衣房","online":true,"latitude":25.4598,"longitude":119.0105},
                    {"goodsId":"9002","name":"3F 烘干机 B","categoryCode":"dry","online":false}
                ]}""",
            ),
            fallbackShopId = "1234",
        )
        assertNotNull(payload)
        assertTrue(payload!!.recognized)
        assertEquals(2, payload.devices.size)

        val first = payload.devices[0]
        assertEquals("9001", first.goodsId)
        assertEquals("3F 洗衣机 A", first.displayName)
        assertEquals("1234", first.shopId)
        assertEquals("3F 洗衣房", first.shopName)
        assertEquals(true, first.online)
        assertEquals(25.4598, first.latitude!!, 1e-9)
        assertEquals(119.0105, first.longitude!!, 1e-9)
        assertEquals("洗衣机", first.categoryLabel)

        // 第二台没有 shopId，应当继承查询时用的门店号；没有坐标就不能编一个出来。
        assertEquals("1234", payload.devices[1].shopId)
        assertNull(payload.devices[1].latitude)
        assertNull(payload.devices[1].longitude)
        assertEquals(false, payload.devices[1].online)
        assertEquals("烘干机", payload.devices[1].categoryLabel)
    }

    @Test
    fun parseNearbyPayload_accepts_bare_array() {
        val payload = parseNearbyPayload(
            JSONArray("""[{"goodsId":"1","name":"A"}]"""),
            fallbackShopId = "9",
        )
        assertTrue(payload!!.recognized)
        assertEquals(1, payload.devices.size)
    }

    @Test
    fun parseNearbyPayload_unknown_shape_is_recognized_false_not_empty_success() {
        // 结构变了：既不是数组也没有已知的列表键。必须返回 recognized=false，
        // 否则界面会把「接口改了」误报成「这家店没有设备」。
        val payload = parseNearbyPayload(
            JSONObject("""{"resultCode":"0","payload":{"machinesOfShop":[]}}"""),
            fallbackShopId = "1234",
        )
        assertNotNull(payload)
        assertFalse(payload!!.recognized)
        assertTrue(payload.devices.isEmpty())
    }

    @Test
    fun parseNearbyPayload_null_and_primitive_degrade_to_null() {
        // 连容器都不是，谈不上「解析成空列表」；调用方会把它计入 unrecognized。
        assertNull(parseNearbyPayload(null, "1"))
        assertNull(parseNearbyPayload("oops", "1"))
        assertNull(parseNearbyPayload(42, "1"))
    }

    @Test
    fun parseNearbyPayload_empty_items_is_recognized_true() {
        val payload = parseNearbyPayload(JSONObject("""{"items":[]}"""), "1234")
        assertTrue(payload!!.recognized)
        assertTrue(payload.devices.isEmpty())
    }

    @Test
    fun parseNearbyPayload_drops_rows_without_goodsId() {
        // 没有 goodsId 就没法进详情流程，整行丢弃而不是留一个点不动的空壳。
        val payload = parseNearbyPayload(
            JSONObject("""{"items":[{"name":"无 ID"},{"goodsId":"7","name":"有 ID"}]}"""),
            "1",
        )
        assertEquals(1, payload!!.devices.size)
        assertEquals("7", payload.devices[0].goodsId)
    }

    @Test
    fun parseNearbyPayload_rejects_half_coordinates() {
        // 只有纬度没有经度：不能当成「距离 0」，必须两个都成立才算有坐标。
        val payload = parseNearbyPayload(
            JSONObject("""{"items":[{"goodsId":"1","latitude":25.4}]}"""),
            "1",
        )
        assertNull(payload!!.devices[0].latitude)
        assertNull(payload.devices[0].longitude)
        assertEquals("", payload.devices[0].distanceText(PangguaiNearbyOrigin(25.4, 119.0)))
    }

    @Test
    fun parseNearbyPayload_treats_zero_zero_as_no_coordinates() {
        val payload = parseNearbyPayload(
            JSONObject("""{"items":[{"goodsId":"1","latitude":0,"longitude":0}]}"""),
            "1",
        )
        assertNull(payload!!.devices[0].latitude)
        assertNull(payload.devices[0].longitude)
    }

    @Test
    fun parseAppointments_reads_shopId_from_nested_shop() {
        val list = parseAppointments(
            JSONObject(
                """{"items":[
                    {"id":"o1","goodsId":"g1","deviceName":"洗衣机 1","shop":{"shopId":"77","name":"XX 洗衣房"}},
                    {"id":"o2","shopName":"YY 浴室","shopId":"88"}
                ],"total":2}""",
            ),
        )
        // `parseAppointments` 返回可空（只有 data 不是对象/数组时才 null），
        // 这里断言的就是「这份合法负载必须解析出两条」——所以先 requireNotNull 再断言，后续按非空用。
        val items = requireNotNull(list) { "合法的 items 负载不应解析成 null" }
        assertEquals(2, items.size)
        assertEquals("77", items[0].shopId)
        assertEquals("XX 洗衣房", items[0].shopName)
        assertEquals("g1", items[0].goodsId)
        assertEquals("88", items[1].shopId)
    }

    @Test
    fun parseAppointments_missing_items_is_empty_list_not_failure() {
        assertTrue(parseAppointments(JSONObject("""{"total":0}""")).orEmpty().isEmpty())
        // data 根本不是对象/数组（结构异常）时才返回 null，调用方降级成空列表。
        assertNull(parseAppointments(null))
        assertTrue(parseAppointments(JSONArray("[]")).orEmpty().isEmpty())
    }

    // ---------------- 距离 ----------------

    @Test
    fun distance_is_haversine_and_formats_meters_and_kilometers() {
        // 纬度相差 0.001° ≈ 111.19 m（经度相同）。
        val meters = PangguaiNearbyRules.distanceMeters(25.0000, 119.0000, 25.0010, 119.0000)
        assertNotNull(meters)
        assertEquals(111.2, meters!!, 0.5)
        assertEquals("111 m", PangguaiNearbyRules.formatDistance(meters))

        // 0.01° ≈ 1111.9 m，超过 1 km 改用一位小数的 km。
        val oneK = PangguaiNearbyRules.distanceMeters(25.0000, 119.0000, 25.0100, 119.0000)!!
        assertEquals("1.1 km", PangguaiNearbyRules.formatDistance(oneK))
    }

    @Test
    fun distance_of_identical_points_is_zero_meters() {
        val meters = PangguaiNearbyRules.distanceMeters(25.4598, 119.0105, 25.4598, 119.0105)!!
        assertEquals(0.0, meters, 1e-6)
        assertEquals("0 m", PangguaiNearbyRules.formatDistance(meters))
    }

    @Test
    fun distance_rejects_invalid_coordinates() {
        assertNull(PangguaiNearbyRules.distanceMeters(Double.NaN, 1.0, 2.0, 3.0))
        assertNull(PangguaiNearbyRules.distanceMeters(91.0, 1.0, 2.0, 3.0))
        assertNull(PangguaiNearbyRules.distanceMeters(1.0, 181.0, 2.0, 3.0))
        assertEquals("", PangguaiNearbyRules.formatDistance(null))
        assertEquals("", PangguaiNearbyRules.formatDistance(-1.0))
    }

    @Test
    fun device_distanceText_is_blank_without_origin() {
        val device = device(goodsId = "1", lat = 25.0, lng = 119.0)
        assertEquals("", device.distanceText(null))
        assertEquals("0 m", device.distanceText(PangguaiNearbyOrigin(25.0, 119.0)))
    }

    @Test
    fun sortByDistance_puts_nearest_first_and_unknown_last() {
        val sorted = PangguaiNearbyRules.sortByDistance(
            devices = listOf(
                device("far", 25.0500, 119.0),
                device("unknown", null, null),
                device("near", 25.0010, 119.0),
            ),
            origin = PangguaiNearbyOrigin(25.0, 119.0),
        )
        assertEquals(listOf("near", "far", "unknown"), sorted.map { it.goodsId })
    }

    @Test
    fun sortByDistance_without_origin_keeps_server_order() {
        val devices = listOf(device("b", null, null), device("a", null, null))
        assertEquals(
            listOf("b", "a"),
            PangguaiNearbyRules.sortByDistance(devices, origin = null).map { it.goodsId },
        )
    }

    @Test
    fun merge_dedupes_by_goodsId_and_caps_at_max() {
        val merged = PangguaiNearbyRules.merge(
            listOf(device("1"), device("1"), device("2"), device("")),
        )
        assertEquals(listOf("1", "2"), merged.map { it.goodsId })

        val many = (1..PangguaiNearbyRules.MAX_DEVICES + 5).map { device(it.toString()) }
        assertEquals(PangguaiNearbyRules.MAX_DEVICES, PangguaiNearbyRules.merge(many).size)
    }

    // ---------------- 类别文案 / 权限 / 门店策划 ----------------

    @Test
    fun categoryLabel_prefers_server_name_then_falls_back_to_code() {
        assertEquals("洗衣机", PangguaiNearbyRules.categoryLabel("wash", ""))
        assertEquals("烘干机", PangguaiNearbyRules.categoryLabel("dryer", ""))
        assertEquals("淋浴", PangguaiNearbyRules.categoryLabel("shower_room", ""))
        assertEquals("饮水机", PangguaiNearbyRules.categoryLabel("water", ""))
        // 服务端给了名称就以它为准（哪怕编码不认识）。
        assertEquals("滚筒洗衣机", PangguaiNearbyRules.categoryLabel("xyz", "滚筒洗衣机"))
        // 编码也不认识就不猜。
        assertEquals("", PangguaiNearbyRules.categoryLabel("unknown_code", ""))
    }

    @Test
    fun permissionGate_distinguishes_first_ask_from_permanently_denied() {
        assertEquals(LocationGate.OPEN, PangguaiNearbyRules.permissionGate(true, false, false))
        // 从未申请过时 canAskAgain 常为 false，必须先看 askedBefore，否则会误判成「去设置」。
        assertEquals(LocationGate.REQUEST_PERMISSION, PangguaiNearbyRules.permissionGate(false, false, false))
        assertEquals(LocationGate.REQUEST_AGAIN, PangguaiNearbyRules.permissionGate(false, true, true))
        assertEquals(LocationGate.OPEN_SETTINGS, PangguaiNearbyRules.permissionGate(false, true, false))
    }

    @Test
    fun sanitizeShopId_keeps_digits_only_and_caps_length() {
        assertEquals("1234", PangguaiNearbyRules.sanitizeShopId(" 12-34 "))
        assertEquals("", PangguaiNearbyRules.sanitizeShopId("abc"))
    }

    @Test
    fun planShops_priorises_manual_then_last_then_history() {
        val history = PangguaiResult.Ok(
            listOf(
                appointment(shopId = "77"),
                appointment(shopId = "88"),
                appointment(shopId = "1234"),
                appointment(shopId = "99"),
            ),
        )
        val shops = planShops(
            PangguaiNearbyRequest(location = null, manualShopId = "1234", lastShopId = "55"),
            history,
        )
        // 手填 > 上次 > 历史；去重后不超过上限。
        assertEquals(listOf("1234", "55", "77"), shops)
    }

    @Test
    fun planShops_returns_empty_when_no_real_source() {
        assertTrue(planShops(PangguaiNearbyRequest(location = null), PangguaiResult.Err("x")).isEmpty())
        // "0" 是无效门店号，不能拿它去撞接口。
        assertTrue(
            planShops(PangguaiNearbyRequest(location = null, manualShopId = "0"), PangguaiResult.Err("x"))
                .isEmpty(),
        )
    }

    @Test
    fun locationSnapshot_rejects_invalid_and_zero_zero() {
        assertNull(LocationSnapshot.of(0.0, 0.0))
        assertNull(LocationSnapshot.of(Double.NaN, 1.0))
        assertNull(LocationSnapshot.of(95.0, 1.0))
        assertNotNull(LocationSnapshot.of(25.4598, 119.0105, accuracyMeters = 35f))
    }

    // ---------------- 编排器 ----------------

    @Test
    fun lookup_queries_every_planned_shop_and_sorts_by_distance() = runBlocking {
        val api = FakeNearbyApi(
            history = PangguaiResult.Ok(listOf(appointment("77"), appointment("88"))),
            devices = mapOf(
                "77" to payload(listOf(device("far", 25.0500, 119.0))),
                "88" to payload(listOf(device("near", 25.0010, 119.0))),
            ),
        )
        val lookup = PangguaiNearbyLookup(
            api = api,
            locate = { LocationSnapshot.of(25.0, 119.0) },
            locateError = { null },
        )
        val outcome = lookup.refresh(PangguaiNearbyRequest(location = null))
        val loaded = outcome as? PangguaiNearbyOutcome.Loaded ?: error("expected Loaded, got $outcome")
        assertEquals(listOf("77", "88"), loaded.shops)
        assertEquals(listOf("near", "far"), loaded.devices.map { it.goodsId })
        assertNotNull(loaded.origin)
    }

    @Test
    fun lookup_without_any_shop_reports_need_shop() = runBlocking {
        val lookup = PangguaiNearbyLookup(
            api = FakeNearbyApi(history = PangguaiResult.Ok(emptyList())),
            locate = { null },
            locateError = { null },
        )
        val outcome = lookup.refresh(PangguaiNearbyRequest(location = null))
        assertTrue(outcome is PangguaiNearbyOutcome.NeedShop)
    }

    @Test
    fun lookup_permission_denied_stops_before_any_request() = runBlocking {
        val api = FakeNearbyApi()
        val lookup = PangguaiNearbyLookup(
            api = api,
            locate = { null },
            locateError = { PangguaiNearbyOutcome.PermissionDenied(LocationGate.REQUEST_PERMISSION) },
        )
        val outcome = lookup.refresh(PangguaiNearbyRequest(location = null))
        assertTrue(outcome is PangguaiNearbyOutcome.PermissionDenied)
        assertEquals(0, api.historyCalls)
    }

    @Test
    fun lookup_manual_shop_skips_location_entirely() = runBlocking {
        var located = false
        val api = FakeNearbyApi(
            history = PangguaiResult.Ok(emptyList()),
            devices = mapOf("1234" to payload(listOf(device("1")))),
        )
        val lookup = PangguaiNearbyLookup(
            api = api,
            locate = { located = true; null },
            locateError = { null },
        )
        val outcome = lookup.refresh(PangguaiNearbyRequest(location = null, manualShopId = "1234"))
        assertTrue(outcome is PangguaiNearbyOutcome.Loaded)
        // 手填门店号已经足够定位要查的门店，没必要再要权限。
        assertFalse(located)
    }

    @Test
    fun lookup_unknown_format_marks_note_but_keeps_recognized_rows() = runBlocking {
        val api = FakeNearbyApi(
            history = PangguaiResult.Ok(emptyList()),
            devices = mapOf(
                "1" to PangguaiNearbyPayload(listOf(device("keep")), recognized = true),
                "2" to PangguaiNearbyPayload(emptyList(), recognized = false),
            ),
        )
        val lookup = PangguaiNearbyLookup(
            api = api,
            locate = { null },
            locateError = { null },
        )
        val outcome = lookup.refresh(
            PangguaiNearbyRequest(location = null, manualShopId = "1", lastShopId = "2"),
        )
        val loaded = outcome as? PangguaiNearbyOutcome.Loaded ?: error("expected Loaded, got $outcome")
        assertEquals(listOf("keep"), loaded.devices.map { it.goodsId })
        assertTrue(loaded.note.contains("格式"))
    }

    // ---------------- 401 ----------------

    @Test
    fun http401_surfaces_as_unauthorized_from_shop_devices() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"msg":"unauthorized"}"""))
        val result = PangguaiNearbyClient(client()).shopDevices("1234")
        val err = result as? PangguaiResult.Err ?: error("HTTP 401 must fail")
        assertTrue(err.unauthorized)
    }

    @Test
    fun envelope401_surfaces_as_unauthorized_from_shop_devices() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"code":401,"msg":"token失效","data":null}"""),
        )
        val err = PangguaiNearbyClient(client()).shopDevices("1234") as? PangguaiResult.Err
            ?: error("code 401 must fail")
        assertTrue(err.unauthorized)
        assertEquals(401, err.code)
    }

    @Test
    fun lookup_propagates_unauthorized_without_swallowing_it() = runBlocking {
        // 编排器必须把 unauthorized 原样带上，让控制器去走会话过期流程（清内存会话+清凭证），
        // 而不是当成普通错误：普通错误只是提示，绝不会动登录态。
        val api = FakeNearbyApi(
            history = PangguaiResult.Ok(emptyList()),
            devices = emptyMap(),
            shopError = PangguaiResult.Err("登录已过期，请重新登录", 401, unauthorized = true),
        )
        val lookup = PangguaiNearbyLookup(
            api = api,
            locate = { null },
            locateError = { null },
        )
        val outcome = lookup.refresh(PangguaiNearbyRequest(location = null, manualShopId = "1234"))
        val failed = outcome as? PangguaiNearbyOutcome.Failed ?: error("expected Failed, got $outcome")
        assertTrue(failed.unauthorized)
    }

    @Test
    fun lookup_non_unauthorized_error_is_not_unauthorized() = runBlocking {
        val api = FakeNearbyApi(
            history = PangguaiResult.Ok(emptyList()),
            devices = emptyMap(),
            shopError = PangguaiResult.Err("网络超时"),
        )
        val outcome = PangguaiNearbyLookup(
            api = api,
            locate = { null },
            locateError = { null },
        ).refresh(PangguaiNearbyRequest(location = null, manualShopId = "1234"))
        // 单店失败不推翻整轮：结果仍是 Loaded，只是列表为空并带上「格式可能已更新」的说明。
        val loaded = outcome as? PangguaiNearbyOutcome.Loaded ?: error("expected Loaded, got $outcome")
        assertTrue(loaded.devices.isEmpty())
        assertTrue(loaded.note.contains("格式"))
    }

    // ---------------- 测试辅助 ----------------

    private fun device(
        goodsId: String,
        lat: Double? = null,
        lng: Double? = null,
    ) = PangguaiNearbyDevice(
        goodsId = goodsId,
        name = "设备 $goodsId",
        categoryCode = "wash",
        categoryName = "",
        shopId = "1234",
        shopName = "",
        online = null,
        statusText = "",
        latitude = lat,
        longitude = lng,
    )

    private fun payload(devices: List<PangguaiNearbyDevice>) =
        PangguaiNearbyPayload(devices = devices, recognized = true)

    private fun appointment(shopId: String) = PangguaiAppointment(
        appointOrderId = "o-$shopId",
        goodsId = "g-$shopId",
        deviceName = "设备",
        shopName = "门店 $shopId",
        shopId = shopId,
    )

    private class FakeNearbyApi(
        private val history: PangguaiResult<List<PangguaiAppointment>> = PangguaiResult.Ok(emptyList()),
        private val devices: Map<String, PangguaiNearbyPayload> = emptyMap(),
        private val shopError: PangguaiResult.Err? = null,
    ) : PangguaiNearbyApi {
        var historyCalls = 0
            private set

        override suspend fun recentDevice(): PangguaiResult<PangguaiLastOrder> =
            PangguaiResult.Err("未实现")

        override suspend fun appointmentHistory(): PangguaiResult<List<PangguaiAppointment>> {
            historyCalls++
            return history
        }

        override suspend fun shopDevices(shopId: String): PangguaiResult<PangguaiNearbyPayload> {
            shopError?.let { return it }
            val payload = devices[shopId] ?: return PangguaiResult.Err("该门店没有返回设备")
            return PangguaiResult.Ok(payload)
        }
    }
}
