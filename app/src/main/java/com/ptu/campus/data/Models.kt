package com.ptu.campus.data

import com.ptu.campus.shared.CourseRules
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Course(
    val id: String,
    val name: String,
    val teacher: String = "",
    val room: String = "",
    val weekday: Int,          // 1..7
    val startPeriod: Int,      // 1-based
    val endPeriod: Int,
    val weekStart: Int = 1,
    val weekEnd: Int = 16,
    val parity: String = "ALL", // ALL / ODD / EVEN
    val source: String = "",
    val colorIndex: Int = 0,
    /** 精确周次（如实验课的第 3、5、7 周）；非空时优先于 weekStart..weekEnd + 单双周。 */
    val weeks: List<Int> = emptyList(),
    /** 实验平台自动导入时附带的实验信息：实验室 / 实验项目 / 分组批次。 */
    val labCenter: String = "",
    val labProject: String = "",
    val labGroup: String = "",
) {
    fun activeInWeek(w: Int): Boolean {
        if (weeks.isNotEmpty()) return w in weeks
        if (w < weekStart || w > weekEnd) return false
        return when (parity) {
            "ODD" -> w % 2 == 1
            "EVEN" -> w % 2 == 0
            else -> true
        }
    }

    fun parityLabel(): String = CourseRules.parityLabel(parity)

    val isLab: Boolean
        get() = labCenter.isNotBlank() || labProject.isNotBlank() || labGroup.isNotBlank() || name.contains("实验")

    /** 展示用的周次文字；连续周次折叠为范围，零散周次逐周列出。 */
    fun weeksLabel(): String = CourseRules.weeksLabel(
        weekStart = weekStart, weekEnd = weekEnd, parity = parity,
        weeksCsv = weeks.joinToString(","),
    )

    companion object {
        const val SOURCE_LAB = "实验平台"
    }
}

data class Exam(
    val id: String,
    val name: String,
    val date: String,        // yyyy-MM-dd
    val start: String,       // HH:mm
    val end: String,
    val room: String,
    val seat: String = "",
    val method: String = "闭卷",
    val teacher: String = "",
    val campus: String = "紫霄校区",
    /** 考试来源：教务 / 学习通 / 手动 …；旧数据为空时按 id 前缀推断。 */
    val source: String = "",
)

data class Assignment(
    val id: String,
    val subject: String,
    val title: String,
    val dueAt: Long,
    val source: String = "学习通",
    val submitted: Boolean = false,
)

data class Parcel(
    val id: String,
    val platform: String,      // 淘宝 / 拼多多 / 京东 / 顺丰 / 如意邻里
    val carrier: String,       // ZTO / YTO / SF / JD ...
    val tracking: String,
    val status: String,        // PICKUP / TRANSIT / SIGNED
    val station: String,
    val pickupCode: String = "",
    val summary: String = "",
    val timeText: String = "",
) {
    fun statusLabel(): String = when (status) {
        "PICKUP" -> "待取件"
        "TRANSIT" -> "运输中"
        "DELIVERING" -> "派件中"
        "PROBLEM" -> "派送异常"
        "RETURN" -> "已退回"
        else -> "已签收"
    }
}

data class NetConfig(
    /**
     * 认证页地址。**故意不带 `wlanuserip`**：那个参数必须填本机在校园网里的地址，
     * 写死成抓包里的 `10.31.219.65` 会让 AC 判成「IP 被占用」而拒绝认证。
     * 提交前由 [com.ptu.campus.net.CampusNetPortal.rewriteWlanUserIp] 换成本机真实地址。
     */
    val portalUrl: String = "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core",
    val gateway: String = "",
    val account: String = "",
    val passwordEnc: String = "",
    val autoLogin: Boolean = false,
    val backgroundGuard: Boolean = false,
    val checkIntervalSec: Int = 30,
    /** 校园 Wi-Fi 名称关键字；SSID 命中才自动认证，避免在宿舍/热点上误提交账号。 */
    val ssidKeyword: String = "PTU",
    /**
     * 运营商后缀：`telecom` / `cmcc` / `unicom` / `campus`。
     * Dr.COM 门户把「服务类型」编进 `user_account=,0,<学号>@<运营商>`，选错会报账号不存在。
     */
    val carrier: String = "telecom",
)

data class WaterBill(
    val id: String,
    val time: String,
    val amount: Double,
    val machine: String,
    val location: String,
)

data class WanxiaoAuth(
    val token: String = "",
    val deviceId: String = "",
    val phone: String = "",
    val accountId: String = "",
    val school: String = "",
    val displayName: String = "",
) {
    val isValid: Boolean get() = token.isNotBlank()
}

data class HotWaterInfo(
    val balance: Double = 0.0,
    val room: String = "",
    val updatedAt: String = "",
    val bills: List<WaterBill> = emptyList(),
    val isDemo: Boolean = false,
)

data class WxMeterDay(
    val date: String = "",
    val use: Double = 0.0,
)

data class WxMeterMonth(
    val month: String = "",
    val use: Double = 0.0,
)

/** 一块表（电或水）的实时读数。kind: 0 电(kWh) / 1 水(t)。 */
data class WxMeter(
    val kind: Int = 0,
    val name: String = "",
    val deviceName: String = "",
    val mac: String = "",
    val price: Double = 0.0,
    /** 剩余量（odd）。 */
    val odd: Double = 0.0,
    /** 自购剩余（sumbuy）。 */
    val sumBuy: Double = 0.0,
    /** 补贴剩余（sumsub）。 */
    val sumSub: Double = 0.0,
    val todayUse: Double = 0.0,
    /** 累计用量（getbindroom.detaillist.use）。 */
    val totalUse: Double = 0.0,
    val status: String = "",
    val week: List<WxMeterDay> = emptyList(),
    val months: List<WxMeterMonth> = emptyList(),
    /** SWAE 首页 isshowpay=1 才显示「去缴费」；学校未开放时官方 H5 也不显示充值按钮。 */
    val showPay: Boolean = false,
    /** SWAE charge_switch=1 时 H5 显示电费说明弹窗（不等同于支付开关）。 */
    val chargeSwitch: Boolean = false,
    val projectCode: String = "",
    val accode: String = "",
    val ecardAccCode: String = "",
    /** 单笔限额（分？仅在接口给出正数时有意义），0 表示未提供。 */
    val moneyCeiling: Double = 0.0,
) {
    /** 官方 H5 是否对该房间展示线上购电/购水入口。 */
    val canBuyOnline: Boolean get() = showPay
}

data class WxRecharge(
    val time: String = "",
    val name: String = "",
    val kind: Int = 0,
    val quantity: Double = 0.0,
    val fare: Double = 0.0,
    val orderId: String = "",
    val chargeType: Int = 0,
)

data class WxRechargeMonth(
    val month: String = "",
    val totalFare: Double = 0.0,
    val totalQuantity: Double = 0.0,
    val items: List<WxRecharge> = emptyList(),
)

data class WxUseDay(
    val date: String = "",
    val use: Double = 0.0,
    val firstCollect: String = "",
    val lastCollect: String = "",
)

data class WxUseMonth(
    val month: String = "",
    val kind: Int = 0,
    val monthUse: Double = 0.0,
    val days: List<WxUseDay> = emptyList(),
)

/** 正方教务成绩（百分制 / 五级制原始文本均保留，展示时不做四舍五入丢精度）。 */
data class Grade(
    val id: String = "",
    val name: String = "",
    val code: String = "",
    val credit: String = "",
    val score: String = "",
    val gpa: String = "",
    val category: String = "",
    val nature: String = "",
    val term: String = "",
    val examType: String = "",
) {
    val numericScore: Double? get() = score.trim().toDoubleOrNull()
    val passed: Boolean? get() = numericScore?.let { it >= 60.0 } ?: when (score.trim()) {
        "优秀", "良好", "中等", "及格", "合格", "通过" -> true
        "不及格", "不合格", "未通过", "缺考", "旷考" -> false
        else -> null
    }
}

/** 完美校园一卡通余额与消费流水（官方 YKT H5 接口）。 */
data class YktCard(
    val mainFare: Double = 0.0,
    val subsidyFare: Double = 0.0,
    val outId: String = "",
    val dpCode: String = "",
    val status: String = "",
    val holder: String = "",
    val school: String = "",
) {
    val total: Double get() = mainFare + subsidyFare
    val isBlank: Boolean get() = mainFare == 0.0 && subsidyFare == 0.0 && outId.isBlank() && status.isBlank()
}

data class YktTrade(
    val id: String = "",
    val time: String = "",
    val name: String = "",
    val amount: Double = 0.0,
    val income: Boolean = false,
    val channel: String = "",
    val balanceAfter: String = "",
    val remark: String = "",
)

data class YktAccount(
    val card: YktCard = YktCard(),
    val trades: List<YktTrade> = emptyList(),
    val updatedAt: Long = 0L,
    val warning: String = "",
)

/** 首页天气（Open-Meteo 免密钥接口，莆田校区）。 */
data class WeatherDay(
    val date: String = "",
    val code: Int = 0,
    val high: Double = 0.0,
    val low: Double = 0.0,
)

data class WeatherNow(
    val temp: Double = 0.0,
    val feelsLike: Double = 0.0,
    val humidity: Int = 0,
    val windKph: Double = 0.0,
    val code: Int = 0,
    val isDay: Boolean = true,
    val high: Double = 0.0,
    val low: Double = 0.0,
    val days: List<WeatherDay> = emptyList(),
    val updatedAt: Long = 0L,
)

/** 完美校园智能水电（H5 SWAE 协议）最近一次同步结果；存本机，离线可看。 */
data class WanxiaoEnergy(
    val updatedAt: String = "",
    val roomFullName: String = "",
    val roomVerify: String = "",
    val accountNum: String = "",
    val meters: List<WxMeter> = emptyList(),
    val recharge: List<WxRechargeMonth> = emptyList(),
    val useMonths: List<WxUseMonth> = emptyList(),
    val isDemo: Boolean = false,
) {
    val isEmpty: Boolean get() = meters.isEmpty() && recharge.isEmpty() && useMonths.isEmpty()
    fun meter(kind: Int): WxMeter? = meters.firstOrNull { it.kind == kind }
}

data class IdentityInfo(
    val name: String = "",
    val studentNo: String = "",
    val college: String = "",
    val major: String = "",
    val className: String = "",
    val campusCode: String = "",
    val paymentCode: String = "",
    val codeUpdatedAt: Long = 0L,
    val loggedIn: Boolean = false,
    /** 码值来源：""=未录入，"nfc"=NFC 读卡，"manual"=手动录入，"official"=官方渠道登录 */
    val codeSource: String = "",
    /** NFC 读卡时的卡片信息：标签类型 / UID / 技术列表 / ATR */
    val tagType: String = "",
    val tagUid: String = "",
    val tagTech: String = "",
)

data class AppData(
    val semesterStart: String = "2026-08-31",   // Monday of week 1
    val totalWeeks: Int = 20,
    /**
     * 自定义节次时间，元素形如 "08:30-09:15"，下标 0 为第 1 节。
     * 空表示用 TimeUtils.PERIOD_TIMES 默认值；页面上改一节时间会自动顺延后面各节。
     */
    val periodTimes: List<String> = emptyList(),
    val semesterName: String = "2026-2027学年 第1学期",
    val themeMode: String = "system",           // system / light / dark
    /** UI 风格：sky 原生极简 / campus 青春校园；旧值加载时会自动映射。 */
    val uiStyle: String = "sky",
    /**
     * 字体：default 系统默认 / sans 黑体 / serif 宋体 / mono 等宽 / `user:<id>` 用户导入。
     * 随包内置字体已在 v1.7.0 全部移除，旧 id 由 [FontStyle.normalize] 自动回退默认。
     */
    val fontStyle: String = "default",
    /** 用户自行导入的字体元数据（文件在私有目录，不上传、默认不进备份）。 */
    val userFonts: List<UserFont> = emptyList(),
    /** 用户自定义昵称（首页问候与「我的」展示，可随时改） */
    val nickname: String = "PTUer",
    /** 自定义头像：content:// 或 file:// URI，空则用昵称首字生成 */
    val avatarUri: String = "",
    /** 自定义壁纸：相册图片 URI，空则用内置壁纸（见 wallpaperPreset） */
    val wallpaperUri: String = "",
    /** 内置壁纸：auto 跟随皮肤 / plain 纯色 / 或某套皮肤的插画名 */
    val wallpaperPreset: String = "auto",
    /** 壁纸薄纱强度（0f..1f）；负数表示沿用按皮肤/暗色自动计算的默认值 */
    val wallpaperScrim: Float = -1f,
    /** 身份卡背景图：相册图片 URI，空则用内置波浪图 */
    val idCardImageUri: String = "",
    /** 身份卡压暗强度（0f..1f），保证卡面白字可读 */
    val idCardScrim: Float = 0.6f,
    /** 身份卡背景图显示方式：crop 铺满 / fit 完整显示 */
    val idCardFit: String = "crop",
    val courses: List<Course> = emptyList(),
    val exams: List<Exam> = emptyList(),
    val assignments: List<Assignment> = emptyList(),
    val parcels: List<Parcel> = emptyList(),
    val net: NetConfig = NetConfig(),
    val hotWater: HotWaterInfo = HotWaterInfo(),
    val identity: IdentityInfo = IdentityInfo(),
    val campus: String = "紫霄校区",
    val classroomOverrides: Map<String, String> = emptyMap(),
    val seededAt: Long = 0L,
    // —— 账号登录态：所有校园数据都要先登录对应官方系统后才显示 ——
    val chaoxingLoggedIn: Boolean = false,      // 学习通（作业）
    val jwLoggedIn: Boolean = false,            // 正方教务（空教室/考试）
    val jwPortalUrl: String = "",               // 教务系统登录地址（由用户填写）
    val wanxiaoLoggedIn: Boolean = false,       // 完美校园（热水）
    val wanxiaoAccount: String = "",
    val wanxiaoAuth: WanxiaoAuth = WanxiaoAuth(),
    /** 智能水电最近一次同步的真实读数与账单（本机缓存）。 */
    val wanxiaoEnergy: WanxiaoEnergy = WanxiaoEnergy(),
    // —— 学习通账号（手机接口 sync 用，密码 AndroidKeyStore 加密存储） ——
    /** 学习通学校 ID，默认莆田学院 2187（可改）。 */
    val cxFid: String = "2187",
    val cxUser: String = "",
    val cxPasswordEnc: String = "",
    val cxLastSync: Long = 0L,
    val cxCourseCount: Int = 0,
    // —— 正方教务（经智慧莆院 SSO + WebVPN）账号 ——
    val jwUser: String = "",
    val jwPasswordEnc: String = "",
    val jwLastSync: Long = 0L,
    val jwXnm: String = "",
    val jwXqm: String = "",
    val jwStudentName: String = "",
    val jwClassInfo: String = "",
    val jwPracticeCount: Int = 0,
    /** 教务课表里没有星期节次的实践 / 网络课，只用于展示。 */
    val jwPracticeNames: List<String> = emptyList(),
    /** 正方教务成绩缓存。 */
    val grades: List<Grade> = emptyList(),
    val gradesUpdatedAt: Long = 0L,
    val gradesTerm: String = "",
    val gradesXnm: String = "",
    val gradesXqm: String = "",
    /** 完美校园一卡通余额与近期消费。 */
    val ykt: YktAccount = YktAccount(),
    /** 作业 / 考试提醒提前量（分钟）；0 表示关闭该类提醒。 */
    val assignmentLeadMinutes: Int = 60,
    val examLeadMinutes: Int = 60,
    /** 最近一次成功的首页天气（离线仍显示）。 */
    val weather: WeatherNow? = null,
    /**
     * 志愿时长的手动值（小时，字符串原样保存，空串表示用接口值）。
     *
     * 「我的」页昵称旁的蓝色认证徽标后面展示志愿时长，用户点一下就能改成自己填的数字；
     * 这是纯本机展示覆盖，不改接口数据、不参与同步，清空即回到志愿汇返回的真实时长。
     */
    val volunteerHours: String = "",
    /**
     * 第二课堂（wx.cezone.cn）快照：学分明细、活动列表、字典与徽标。
     *
     * 只存**展示用**数据；Authorization / Cookie 属于凭据，落在
     * [com.ptu.campus.net.SecondClassSessionStore] 自己的 SharedPreferences 里，
     * 不进 AppData，避免被「导出备份」带走。
     */
    val secondClass: SecondClassData = SecondClassData(),
    /**
     * 志愿汇（api.zyh365.com）快照：总时长、荣誉时数明细、按年活动时数。
     *
     * 同 [secondClass]，这里只存展示数据；token / at / zyzid 三件套落在
     * [com.ptu.campus.net.ZyhSessionStore] 自己的 SharedPreferences 里，不进 AppData。
     */
    val zyh: ZyhData = ZyhData(),
) {
    companion object {
        const val DEFAULT_PORTAL_URL =
            "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core"
        /** 旧版默认认证页：把抓包里的 `wlanuserip` 写死了，载入时替换掉。 */
        const val LEGACY_PORTAL_URL =
            "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core&wlanuserip=10.31.219.65"
        const val CHAOXING_HOME = "https://i.chaoxing.com"
        const val WANXIAO_SITE = "https://www.17wanxiao.com"
        /** 智慧树学生端（网页版在线学堂），WebView 直接打开。 */
        const val ZHIHUISHU_HOME = "https://onlineweb.zhihuishu.com/onlinestudentweb/main"
        /** 智慧树登录入口（扫码登录 source=-999）。 */
        const val ZHIHUISHU_LOGIN = "https://passport.zhihuishu.com/login?source=-999"
    }
}

/** 账号登录/同步页面种类 */
enum class WebLoginKind(val title: String, val startUrl: String) {
    CHAOXING("学习通登录", AppData.CHAOXING_HOME),
    JIAOWU("教务系统登录", ""),
    WANXIAO("完美校园登录", AppData.WANXIAO_SITE),
    PORTAL("校园网认证", AppData.DEFAULT_PORTAL_URL),
    /** 智慧树 / 知到：官方网页版学生端（扫码或账号登录由官方页完成，本应用只保留 Cookie 会话）。 */
    ZHIHUISHU("智慧树", AppData.ZHIHUISHU_HOME),
}

// ---------------- JSON codec ----------------

private fun JSONObject.str(k: String, d: String = ""): String = optString(k, d)

object Codec {
    fun courseToJson(c: Course) = JSONObject().apply {
        put("id", c.id); put("name", c.name); put("teacher", c.teacher); put("room", c.room)
        put("weekday", c.weekday); put("startPeriod", c.startPeriod); put("endPeriod", c.endPeriod)
        put("weekStart", c.weekStart); put("weekEnd", c.weekEnd); put("parity", c.parity)
        put("source", c.source); put("colorIndex", c.colorIndex)
        if (c.weeks.isNotEmpty()) put("weeks", JSONArray().apply { c.weeks.forEach { put(it) } })
        if (c.labCenter.isNotBlank()) put("labCenter", c.labCenter)
        if (c.labProject.isNotBlank()) put("labProject", c.labProject)
        if (c.labGroup.isNotBlank()) put("labGroup", c.labGroup)
    }

    fun courseFromJson(o: JSONObject) = Course(
        id = o.str("id"), name = o.str("name"), teacher = o.str("teacher"), room = o.str("room"),
        weekday = o.optInt("weekday", 1), startPeriod = o.optInt("startPeriod", 1),
        endPeriod = o.optInt("endPeriod", 2), weekStart = o.optInt("weekStart", 1),
        weekEnd = o.optInt("weekEnd", 16), parity = o.str("parity", "ALL"),
        source = o.str("source", ""), colorIndex = o.optInt("colorIndex", 0),
        weeks = o.optJSONArray("weeks")?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it > 0 }.distinct().sorted() } ?: emptyList(),
        labCenter = o.str("labCenter"), labProject = o.str("labProject"), labGroup = o.str("labGroup"),
    )

    fun examToJson(e: Exam) = JSONObject().apply {
        put("id", e.id); put("name", e.name); put("date", e.date); put("start", e.start)
        put("end", e.end); put("room", e.room); put("seat", e.seat); put("method", e.method)
        put("teacher", e.teacher); put("campus", e.campus); put("source", e.source)
    }

    fun examFromJson(o: JSONObject) = Exam(
        id = o.str("id"), name = o.str("name"), date = o.str("date"), start = o.str("start"),
        end = o.str("end"), room = o.str("room"), seat = o.str("seat"), method = o.str("method", "闭卷"),
        teacher = o.str("teacher"), campus = o.str("campus", "紫霄校区"),
        source = o.str("source", ""),
    )

    fun assignmentToJson(a: Assignment) = JSONObject().apply {
        put("id", a.id); put("subject", a.subject); put("title", a.title); put("dueAt", a.dueAt)
        put("source", a.source); put("submitted", a.submitted)
    }

    fun assignmentFromJson(o: JSONObject) = Assignment(
        id = o.str("id"), subject = o.str("subject"), title = o.str("title"),
        dueAt = o.optLong("dueAt", 0L), source = o.str("source", "学习通"), submitted = o.optBoolean("submitted", false),
    )

    fun parcelToJson(p: Parcel) = JSONObject().apply {
        put("id", p.id); put("platform", p.platform); put("carrier", p.carrier); put("tracking", p.tracking)
        put("status", p.status); put("station", p.station); put("pickupCode", p.pickupCode)
        put("summary", p.summary); put("timeText", p.timeText)
    }

    fun parcelFromJson(o: JSONObject) = Parcel(
        id = o.str("id"), platform = o.str("platform"), carrier = o.str("carrier"), tracking = o.str("tracking"),
        status = o.str("status", "TRANSIT"), station = o.str("station"), pickupCode = o.str("pickupCode"),
        summary = o.str("summary"), timeText = o.str("timeText"),
    )

    fun waterBillToJson(b: WaterBill) = JSONObject().apply {
        put("id", b.id); put("time", b.time); put("amount", b.amount); put("machine", b.machine); put("location", b.location)
    }

    fun waterBillFromJson(o: JSONObject) = WaterBill(
        id = o.str("id"), time = o.str("time"), amount = o.optDouble("amount", 0.0),
        machine = o.str("machine"), location = o.str("location"),
    )

    fun meterToJson(m: WxMeter) = JSONObject().apply {
        put("kind", m.kind); put("name", m.name); put("deviceName", m.deviceName); put("mac", m.mac)
        put("price", m.price); put("odd", m.odd); put("sumBuy", m.sumBuy); put("sumSub", m.sumSub)
        put("todayUse", m.todayUse); put("totalUse", m.totalUse); put("status", m.status)
        put("week", JSONArray().apply { m.week.forEach { put(JSONObject().apply { put("date", it.date); put("use", it.use) }) } })
        put("months", JSONArray().apply { m.months.forEach { put(JSONObject().apply { put("month", it.month); put("use", it.use) }) } })
        put("showPay", m.showPay); put("chargeSwitch", m.chargeSwitch); put("projectCode", m.projectCode)
        put("accode", m.accode); put("ecardAccCode", m.ecardAccCode); put("moneyCeiling", m.moneyCeiling)
    }

    fun meterFromJson(o: JSONObject): WxMeter {
        fun arr(key: String): List<JSONObject> {
            val a = o.optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        }
        return WxMeter(
            kind = o.optInt("kind", 0), name = o.str("name"), deviceName = o.str("deviceName"), mac = o.str("mac"),
            price = o.optDouble("price", 0.0), odd = o.optDouble("odd", 0.0), sumBuy = o.optDouble("sumBuy", 0.0),
            sumSub = o.optDouble("sumSub", 0.0), todayUse = o.optDouble("todayUse", 0.0), totalUse = o.optDouble("totalUse", 0.0),
            status = o.str("status"),
            week = arr("week").map { WxMeterDay(it.str("date"), it.optDouble("use", 0.0)) },
            months = arr("months").map { WxMeterMonth(it.str("month"), it.optDouble("use", 0.0)) },
            showPay = o.optBoolean("showPay", false), chargeSwitch = o.optBoolean("chargeSwitch", false),
            projectCode = o.str("projectCode"), accode = o.str("accode"), ecardAccCode = o.str("ecardAccCode"),
            moneyCeiling = o.optDouble("moneyCeiling", 0.0).takeIf { !it.isNaN() } ?: 0.0,
        )
    }

    fun gradeToJson(g: Grade) = JSONObject().apply {
        put("id", g.id); put("name", g.name); put("code", g.code); put("credit", g.credit); put("score", g.score)
        put("gpa", g.gpa); put("category", g.category); put("nature", g.nature); put("term", g.term); put("examType", g.examType)
    }

    fun gradeFromJson(o: JSONObject) = Grade(
        id = o.str("id"), name = o.str("name"), code = o.str("code"), credit = o.str("credit"), score = o.str("score"),
        gpa = o.str("gpa"), category = o.str("category"), nature = o.str("nature"), term = o.str("term"), examType = o.str("examType"),
    )

    fun yktToJson(y: YktAccount): JSONObject = JSONObject().apply {
        put("updatedAt", y.updatedAt); put("warning", y.warning)
        put("card", JSONObject().apply {
            put("mainFare", y.card.mainFare); put("subsidyFare", y.card.subsidyFare); put("outId", y.card.outId)
            put("dpCode", y.card.dpCode); put("status", y.card.status); put("holder", y.card.holder); put("school", y.card.school)
        })
        put("trades", JSONArray().apply {
            y.trades.forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id); put("time", t.time); put("name", t.name); put("amount", t.amount); put("income", t.income)
                    put("channel", t.channel); put("balanceAfter", t.balanceAfter); put("remark", t.remark)
                })
            }
        })
    }

    fun yktFromJson(o: JSONObject): YktAccount {
        val c = o.optJSONObject("card") ?: JSONObject()
        val arr = o.optJSONArray("trades") ?: JSONArray()
        return YktAccount(
            card = YktCard(
                mainFare = c.optDouble("mainFare", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                subsidyFare = c.optDouble("subsidyFare", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                outId = c.str("outId"), dpCode = c.str("dpCode"), status = c.str("status"),
                holder = c.str("holder"), school = c.str("school"),
            ),
            trades = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { t ->
                YktTrade(
                    id = t.str("id"), time = t.str("time"), name = t.str("name"), amount = t.optDouble("amount", 0.0),
                    income = t.optBoolean("income", false), channel = t.str("channel"), balanceAfter = t.str("balanceAfter"), remark = t.str("remark"),
                )
            },
            updatedAt = o.optLong("updatedAt", 0L), warning = o.str("warning"),
        )
    }

    fun weatherToJson(w: WeatherNow) = JSONObject().apply {
        put("temp", w.temp); put("feelsLike", w.feelsLike); put("humidity", w.humidity); put("windKph", w.windKph)
        put("code", w.code); put("isDay", w.isDay); put("high", w.high); put("low", w.low); put("updatedAt", w.updatedAt)
        put("days", JSONArray().apply {
            w.days.forEach { d -> put(JSONObject().apply { put("date", d.date); put("code", d.code); put("high", d.high); put("low", d.low) }) }
        })
    }

    fun weatherFromJson(o: JSONObject) = WeatherNow(
        temp = o.optDouble("temp", 0.0), feelsLike = o.optDouble("feelsLike", 0.0), humidity = o.optInt("humidity", 0),
        windKph = o.optDouble("windKph", 0.0), code = o.optInt("code", 0), isDay = o.optBoolean("isDay", true),
        high = o.optDouble("high", 0.0), low = o.optDouble("low", 0.0), updatedAt = o.optLong("updatedAt", 0L),
        days = o.optJSONArray("days")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { d ->
                WeatherDay(d.str("date"), d.optInt("code", 0), d.optDouble("high", 0.0), d.optDouble("low", 0.0))
            }
        } ?: emptyList(),
    )

    fun energyToJson(e: WanxiaoEnergy): JSONObject = JSONObject().apply {
        put("updatedAt", e.updatedAt); put("roomFullName", e.roomFullName); put("roomVerify", e.roomVerify)
        put("accountNum", e.accountNum); put("isDemo", e.isDemo)
        put("meters", JSONArray().apply { e.meters.forEach { put(meterToJson(it)) } })
        put("recharge", JSONArray().apply {
            e.recharge.forEach { g ->
                put(JSONObject().apply {
                    put("month", g.month); put("totalFare", g.totalFare); put("totalQuantity", g.totalQuantity)
                    put("items", JSONArray().apply {
                        g.items.forEach { r ->
                            put(JSONObject().apply {
                                put("time", r.time); put("name", r.name); put("kind", r.kind); put("quantity", r.quantity)
                                put("fare", r.fare); put("orderId", r.orderId); put("chargeType", r.chargeType)
                            })
                        }
                    })
                })
            }
        })
        put("useMonths", JSONArray().apply {
            e.useMonths.forEach { u ->
                put(JSONObject().apply {
                    put("month", u.month); put("kind", u.kind); put("monthUse", u.monthUse)
                    put("days", JSONArray().apply {
                        u.days.forEach { d ->
                            put(JSONObject().apply {
                                put("date", d.date); put("use", d.use); put("firstCollect", d.firstCollect); put("lastCollect", d.lastCollect)
                            })
                        }
                    })
                })
            }
        })
    }

    fun energyFromJson(o: JSONObject): WanxiaoEnergy {
        fun objects(key: String): List<JSONObject> {
            val a = o.optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        }
        return WanxiaoEnergy(
            updatedAt = o.str("updatedAt"), roomFullName = o.str("roomFullName"), roomVerify = o.str("roomVerify"),
            accountNum = o.str("accountNum"), isDemo = o.optBoolean("isDemo", false),
            meters = objects("meters").map { meterFromJson(it) },
            recharge = objects("recharge").map { g ->
                WxRechargeMonth(
                    month = g.str("month"), totalFare = g.optDouble("totalFare", 0.0), totalQuantity = g.optDouble("totalQuantity", 0.0),
                    items = (g.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()).map { r ->
                        WxRecharge(
                            time = r.str("time"), name = r.str("name"), kind = r.optInt("kind", 0), quantity = r.optDouble("quantity", 0.0),
                            fare = r.optDouble("fare", 0.0), orderId = r.str("orderId"), chargeType = r.optInt("chargeType", 0),
                        )
                    },
                )
            },
            useMonths = objects("useMonths").map { u ->
                WxUseMonth(
                    month = u.str("month"), kind = u.optInt("kind", 0), monthUse = u.optDouble("monthUse", 0.0),
                    days = (u.optJSONArray("days")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()).map { d ->
                        WxUseDay(d.str("date"), d.optDouble("use", 0.0), d.str("firstCollect"), d.str("lastCollect"))
                    },
                )
            },
        )
    }

    fun toJson(d: AppData): String {
        val root = JSONObject()
        root.put("schema", 7)
        root.put("semesterStart", d.semesterStart)
        root.put("totalWeeks", d.totalWeeks)
        root.put("periodTimes", JSONArray().apply { d.periodTimes.forEach { put(it) } })
        root.put("semesterName", d.semesterName)
        root.put("themeMode", d.themeMode)
        root.put("uiStyle", d.uiStyle)
        root.put("fontStyle", FontStyle.normalize(d.fontStyle, d.userFonts))
        root.put("userFonts", UserFontCodec.toArray(d.userFonts))
        root.put("nickname", d.nickname)
        root.put("avatarUri", d.avatarUri)
        root.put("wallpaperUri", d.wallpaperUri)
        root.put("wallpaperPreset", d.wallpaperPreset)
        root.put("wallpaperScrim", d.wallpaperScrim.toDouble())
        root.put("idCardImageUri", d.idCardImageUri)
        root.put("idCardScrim", d.idCardScrim.toDouble())
        root.put("idCardFit", d.idCardFit)
        root.put("campus", d.campus)
        root.put("seededAt", d.seededAt)
        root.put("courses", JSONArray().apply { d.courses.forEach { put(courseToJson(it)) } })
        root.put("exams", JSONArray().apply { d.exams.forEach { put(examToJson(it)) } })
        root.put("assignments", JSONArray().apply { d.assignments.forEach { put(assignmentToJson(it)) } })
        root.put("parcels", JSONArray().apply { d.parcels.forEach { put(parcelToJson(it)) } })
        root.put("net", JSONObject().apply {
            put("portalUrl", d.net.portalUrl); put("gateway", d.net.gateway); put("account", d.net.account)
            put("passwordEnc", d.net.passwordEnc); put("autoLogin", d.net.autoLogin)
            put("backgroundGuard", d.net.backgroundGuard); put("checkIntervalSec", d.net.checkIntervalSec)
            put("ssidKeyword", d.net.ssidKeyword)
            put("carrier", d.net.carrier)
        })
        root.put("hotWater", JSONObject().apply {
            put("balance", d.hotWater.balance); put("room", d.hotWater.room); put("updatedAt", d.hotWater.updatedAt)
            put("isDemo", d.hotWater.isDemo)
            put("bills", JSONArray().apply { d.hotWater.bills.forEach { put(waterBillToJson(it)) } })
        })
        root.put("identity", JSONObject().apply {
            put("name", d.identity.name); put("studentNo", d.identity.studentNo); put("college", d.identity.college)
            put("major", d.identity.major); put("className", d.identity.className)
            put("campusCode", d.identity.campusCode); put("paymentCode", d.identity.paymentCode)
            put("codeUpdatedAt", d.identity.codeUpdatedAt); put("loggedIn", d.identity.loggedIn)
            put("codeSource", d.identity.codeSource); put("tagType", d.identity.tagType)
            put("tagUid", d.identity.tagUid); put("tagTech", d.identity.tagTech)
        })
        root.put("chaoxingLoggedIn", d.chaoxingLoggedIn)
        root.put("jwLoggedIn", d.jwLoggedIn)
        root.put("jwPortalUrl", d.jwPortalUrl)
        root.put("wanxiaoLoggedIn", d.wanxiaoLoggedIn)
        root.put("wanxiaoAccount", d.wanxiaoAccount)
        root.put("wanxiaoAuth", JSONObject().apply {
            put("token", d.wanxiaoAuth.token); put("deviceId", d.wanxiaoAuth.deviceId)
            put("phone", d.wanxiaoAuth.phone); put("accountId", d.wanxiaoAuth.accountId)
            put("school", d.wanxiaoAuth.school); put("displayName", d.wanxiaoAuth.displayName)
        })
        root.put("wanxiaoEnergy", energyToJson(d.wanxiaoEnergy))
        root.put("cxFid", d.cxFid)
        root.put("cxUser", d.cxUser)
        root.put("cxPasswordEnc", d.cxPasswordEnc)
        root.put("cxLastSync", d.cxLastSync)
        root.put("cxCourseCount", d.cxCourseCount)
        root.put("jwUser", d.jwUser)
        root.put("jwPasswordEnc", d.jwPasswordEnc)
        root.put("jwLastSync", d.jwLastSync)
        root.put("jwXnm", d.jwXnm)
        root.put("jwXqm", d.jwXqm)
        root.put("jwStudentName", d.jwStudentName)
        root.put("jwClassInfo", d.jwClassInfo)
        root.put("jwPracticeCount", d.jwPracticeCount)
        root.put("jwPracticeNames", JSONArray().apply { d.jwPracticeNames.forEach { put(it) } })
        root.put("grades", JSONArray().apply { d.grades.forEach { put(gradeToJson(it)) } })
        root.put("gradesUpdatedAt", d.gradesUpdatedAt)
        root.put("gradesTerm", d.gradesTerm)
        root.put("gradesXnm", d.gradesXnm)
        root.put("gradesXqm", d.gradesXqm)
        root.put("ykt", yktToJson(d.ykt))
        root.put("assignmentLeadMinutes", d.assignmentLeadMinutes)
        root.put("examLeadMinutes", d.examLeadMinutes)
        root.put("volunteerHours", d.volunteerHours)
        d.weather?.let { root.put("weather", weatherToJson(it)) }
        root.put("secondClass", SecondClassCodec.toJson(d.secondClass))
        root.put("zyh", ZyhCodec.toJson(d.zyh))
        val ov = JSONObject()
        d.classroomOverrides.forEach { (k, v) -> ov.put(k, v) }
        root.put("classroomOverrides", ov)
        return root.toString()
    }

    fun fromJson(text: String): AppData {
        val root = JSONObject(text)
        fun arr(key: String): JSONArray = root.optJSONArray(key) ?: JSONArray()
        // v1.7.0：逐条跳过坏行（对象缺失 / 类型不对），一行脏数据不再让整库读不出来。
        // 各字段解析本身都走 opt*，所以只要条目是对象就能读出可用记录。
        fun objs(key: String): List<JSONObject> {
            val a = arr(key)
            return (0 until a.length()).mapNotNull { runCatching { a.optJSONObject(it) }.getOrNull() }
        }
        val courses = objs("courses").map { courseFromJson(it) }
        val exams = objs("exams").map { examFromJson(it) }
        val assignments = objs("assignments").map { assignmentFromJson(it) }
        val parcels = objs("parcels").map { parcelFromJson(it) }
        val net = root.optJSONObject("net")?.let { o ->
            NetConfig(
                // 旧版把抓包里的 wlanuserip 写进了默认认证页，读盘时换成不带 IP 的新默认值：
                // 拿别人的 IP 去认证必然被 AC 拒，用户也不会自己去改这一栏。
                portalUrl = o.str("portalUrl").let { u ->
                    if (u.isBlank() || u == AppData.LEGACY_PORTAL_URL) AppData.DEFAULT_PORTAL_URL else u
                },
                gateway = o.str("gateway"), account = o.str("account"),
                passwordEnc = o.str("passwordEnc"), autoLogin = o.optBoolean("autoLogin", false),
        backgroundGuard = o.optBoolean("backgroundGuard", false), checkIntervalSec = o.optInt("checkIntervalSec", 30),
        ssidKeyword = o.str("ssidKeyword").ifBlank { "PTU" },
        carrier = o.str("carrier").ifBlank { "telecom" },
            )
        } ?: NetConfig()
        val hw = root.optJSONObject("hotWater")?.let { o ->
            val billsArr = o.optJSONArray("bills") ?: JSONArray()
            HotWaterInfo(
                balance = o.optDouble("balance", 0.0), room = o.str("room"), updatedAt = o.str("updatedAt"),
                isDemo = o.optBoolean("isDemo", false),
                bills = (0 until billsArr.length())
                    .mapNotNull { runCatching { billsArr.optJSONObject(it) }.getOrNull() }
                    .map { waterBillFromJson(it) },
            )
        } ?: HotWaterInfo()
        val identity = root.optJSONObject("identity")?.let { o ->
            IdentityInfo(
                name = o.str("name"), studentNo = o.str("studentNo"),
                college = o.str("college"), major = o.str("major"), className = o.str("className"),
                campusCode = o.str("campusCode"), paymentCode = o.str("paymentCode"),
                codeUpdatedAt = o.optLong("codeUpdatedAt", 0L), loggedIn = o.optBoolean("loggedIn", false),
                codeSource = o.str("codeSource"), tagType = o.str("tagType"),
                tagUid = o.str("tagUid"), tagTech = o.str("tagTech"),
            )
        } ?: IdentityInfo()
        val ovJson = root.optJSONObject("classroomOverrides") ?: JSONObject()
        val ov = mutableMapOf<String, String>()
        ovJson.keys().forEach { k -> ov[k] = ovJson.optString(k) }
        // 用户字体元数据：坏条目只丢自己；旧版本的随包字体 id 在下面统一回退到默认字体。
        val userFonts = UserFontCodec.fromArray(root.optJSONArray("userFonts"))
        return AppData(
            semesterStart = root.str("semesterStart", "2026-08-31"),
            totalWeeks = root.optInt("totalWeeks", 20),
            periodTimes = arr("periodTimes").let { a ->
                (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
            },
            semesterName = root.str("semesterName", "2026-2027学年 第1学期"),
            themeMode = root.str("themeMode", "system"),
            uiStyle = root.str("uiStyle", "sky").ifBlank { "sky" },
            fontStyle = FontStyle.normalize(root.str("fontStyle", "default"), userFonts),
            userFonts = userFonts,
            nickname = root.str("nickname", "PTUer").ifBlank { "PTUer" },
            avatarUri = root.str("avatarUri", ""),
            wallpaperUri = root.str("wallpaperUri", ""),
            wallpaperPreset = root.str("wallpaperPreset", "auto").ifBlank { "auto" },
            wallpaperScrim = root.optDouble("wallpaperScrim", -1.0).toFloat().let { if (it.isNaN()) -1f else it },
            idCardImageUri = root.str("idCardImageUri", ""),
            idCardScrim = root.optDouble("idCardScrim", 0.6).toFloat().let { if (it.isNaN()) 0.6f else it.coerceIn(0f, 1f) },
            idCardFit = root.str("idCardFit", "crop").let { if (it == "fit") "fit" else "crop" },
            courses = courses, exams = exams, assignments = assignments, parcels = parcels,
            net = net, hotWater = hw, identity = identity,
            campus = root.str("campus", "紫霄校区"),
            classroomOverrides = ov,
            seededAt = root.optLong("seededAt", 0L),
            chaoxingLoggedIn = root.optBoolean("chaoxingLoggedIn", false),
            jwLoggedIn = root.optBoolean("jwLoggedIn", false),
            jwPortalUrl = root.str("jwPortalUrl", ""),
            wanxiaoLoggedIn = root.optBoolean("wanxiaoLoggedIn", false),
            wanxiaoAccount = root.str("wanxiaoAccount", ""),
            wanxiaoAuth = root.optJSONObject("wanxiaoAuth")?.let { o ->
                WanxiaoAuth(
                    token = o.str("token"), deviceId = o.str("deviceId"), phone = o.str("phone"),
                    accountId = o.str("accountId"), school = o.str("school"), displayName = o.str("displayName"),
                )
            } ?: WanxiaoAuth(),
            wanxiaoEnergy = root.optJSONObject("wanxiaoEnergy")?.let { energyFromJson(it) } ?: WanxiaoEnergy(),
            cxFid = root.str("cxFid", "2187").ifBlank { "2187" },
            cxUser = root.str("cxUser", ""),
            cxPasswordEnc = root.str("cxPasswordEnc", ""),
            cxLastSync = root.optLong("cxLastSync", 0L),
            cxCourseCount = root.optInt("cxCourseCount", 0),
            jwUser = root.str("jwUser", ""),
            jwPasswordEnc = root.str("jwPasswordEnc", ""),
            jwLastSync = root.optLong("jwLastSync", 0L),
            jwXnm = root.str("jwXnm", ""),
            jwXqm = root.str("jwXqm", ""),
            jwStudentName = root.str("jwStudentName", ""),
            jwClassInfo = root.str("jwClassInfo", ""),
            jwPracticeCount = root.optInt("jwPracticeCount", 0),
            jwPracticeNames = root.optJSONArray("jwPracticeNames")?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
            } ?: emptyList(),
            grades = root.optJSONArray("grades")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { gradeFromJson(it) }
            } ?: emptyList(),
            gradesUpdatedAt = root.optLong("gradesUpdatedAt", 0L),
            gradesTerm = root.str("gradesTerm", ""),
            gradesXnm = root.str("gradesXnm", ""),
            gradesXqm = root.str("gradesXqm", ""),
            ykt = root.optJSONObject("ykt")?.let { yktFromJson(it) } ?: YktAccount(),
            assignmentLeadMinutes = root.optInt("assignmentLeadMinutes", 60).coerceIn(0, 7 * 24 * 60),
        examLeadMinutes = root.optInt("examLeadMinutes", 60).coerceIn(0, 7 * 24 * 60),
        volunteerHours = root.optString("volunteerHours", ""),
            weather = root.optJSONObject("weather")?.let { weatherFromJson(it) },
        secondClass = root.optJSONObject("secondClass")?.let { SecondClassCodec.fromJson(it) } ?: SecondClassData(),
        zyh = root.optJSONObject("zyh")?.let { ZyhCodec.fromJson(it) } ?: ZyhData(),
        )
    }
}

// ---------------- 初始数据：空 ----------------

object Seed {
    /** 全新安装 / 重置后的状态：没有任何课程、作业、考试、包裹、水单 —— 数据全部来自登录后的官方系统。 */
    fun build(): AppData = AppData()
}
