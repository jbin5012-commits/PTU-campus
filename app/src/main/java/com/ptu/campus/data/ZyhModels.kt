package com.ptu.campus.data

/**
 * 志愿汇（zyh365）本机快照。
 *
 * 数据来源全部是 2026-12-22 真机抓包（`api.zyh365.com_2026_12_22_21_13_24.har`）里
 * 已经验证过的接口：
 *  - `volunteer/login_app.do`                  账号密码登录；
 *  - `volunteerinfo/getvolunteerbyId.do`       汇总（三项时长 / 益币 / 排名 / 地区）；
 *  - `volunteer/historyHours.do`               荣誉时数明细（分页）；
 *  - `activity/hoursList.do`                   按年份的活动（信用）时数。
 *
 * 设计口径和 [SecondClassData] 一致：
 *  - **只读**。报名、签到、时长申报一律回官方 App / 小程序，本应用不代做；
 *  - 网络层返回与接口字段一一对应的数据，这里存的是**已经算好的界面模型**；
 *  - 整份对象可 JSON 往返（见 [ZyhCodec.toJson] / [ZyhCodec.fromJson]），落 AppData 快照，离线可看。
 */
data class ZyhData(
    /** 是否已经完成过一次同步（离线也有内容）。 */
    val synced: Boolean = false,
    val updatedAt: Long = 0L,
    /** 同步失败原因；成功时为空。失败不清空已有缓存。 */
    val error: String = "",
    /** 会话是否仍然有效：null = 未知（网络问题），false = 服务端明确拒绝。 */
    val sessionValid: Boolean? = null,
    /** 志愿者本体信息（来自 getvolunteerbyId 的 `info`）。 */
    val profile: ZyhProfile = ZyhProfile(),
    /** 汇总时长（小时）。 */
    val summary: ZyhSummary = ZyhSummary(),
    /** `nav` 数组：培训时长 / 信用时数 / 荣誉时数 / 公益益币 / 个人排名。 */
    val nav: List<ZyhNavItem> = emptyList(),
    /** 荣誉时数明细。 */
    val history: List<ZyhHoursRow> = emptyList(),
    /** 荣誉时数明细总条数（接口字段名 `totoalcount`，服务端拼写如此）。 */
    val historyTotal: Int = 0,
    /** 按年份的活动时数。 */
    val activity: List<ZyhHoursRow> = emptyList(),
    /** 当前明细/活动列表所查询的年份。 */
    val year: Int = 0,
    /** 明细列表是否还有下一页。 */
    val hasMore: Boolean = false,
)

/** 志愿者资料。字段全部来自 `getvolunteerbyId.do` 的 `data.info`。 */
data class ZyhProfile(
    val zyzid: String = "",
    /** 实名（服务端已打码，如 `*金彬`）。 */
    val realName: String = "",
    /** 用户名（服务端已打码，如 `罗*彬`）。 */
    val username: String = "",
    val nickname: String = "",
    val mobile: String = "",
    val sex: String = "",
    val birthday: String = "",
    val provinceName: String = "",
    val cityName: String = "",
    val countyName: String = "",
    /** 志愿者编号（`vcode`）。 */
    val vcode: String = "",
    /** 注册时间（毫秒）。 */
    val createTime: Long = 0L,
    val avatar: String = "",
    val description: String = "",
    /** 星级（`star_level`）。 */
    val starLevel: Int = 0,
)

/** 汇总时长，单位小时。 */
data class ZyhSummary(
    /** 总时长（`hours_totalduration`）。 */
    val total: Double = 0.0,
    /** 信用时数（`hours_system`）。 */
    val system: Double = 0.0,
    /** 荣誉时数（`hours_history`）。 */
    val history: Double = 0.0,
    /** 培训时长（`trainTime`）。 */
    val train: Double = 0.0,
    /** 公益益币（`points`）。 */
    val points: Double = 0.0,
    /** 个人排名（可能是 `10000+` 这类字符串）。 */
    val ranking: String = "",
)

/** `nav` 里的一项。 */
data class ZyhNavItem(
    val name: String = "",
    val value: String = "",
    val url: String = "",
)

/** 一条时长记录：明细与活动列表共用。 */
data class ZyhHoursRow(
    /** 记录 id（`_id`）。 */
    val id: String = "",
    val title: String = "",
    /** 组织名（`deptName`）。 */
    val deptName: String = "",
    val deptId: String = "",
    val hours: Double = 0.0,
    /** 入账时间（`create_time`，毫秒）。 */
    val createTime: Long = 0L,
    /** 录入人（`createUser`）。 */
    val createUser: String = "",
    /** 类型码：4 = 荣誉时数。 */
    val type: Int = 0,
    /** 志愿者姓名（明细里带）。 */
    val volunteerName: String = "",
)

/** 登录结果，交给 [com.ptu.campus.net.ZyhSessionStore] 落盘。 */
data class ZyhLoginOutcome(
    val ok: Boolean,
    val token: String = "",
    val at: String = "",
    val rt: String = "",
    val zyzid: String = "",
    val shareToken: String = "",
    val nickname: String = "",
    val mobile: String = "",
    val message: String = "",
)
