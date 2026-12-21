package com.ptu.campus.data

/**
 * 第二课堂（wx.cezone.cn「2nd_classroom」系统）本机快照。
 *
 * 数据来源全部是 2026-12-21 微信内 H5 真实抓包（HAR）里的接口：
 *  - `sc_basic/student_score/…`：学分总览、按学期统计、按分类统计、分类排行；
 *  - `activity/…`：活动分页、活动详情、报名 / 收藏 / 签到状态、活动统计与进行中状态；
 *  - `basic/…`、`organizations/…`：学期、学年、活动分类与等级、系统公告未读数等静态字典。
 *
 * 设计口径：
 *  - 只读。本应用不代报名、不代签到、不提交评论；所有写操作一律引导回官方页面完成。
 *  - 网络层（[com.ptu.campus.net.SecondClassClient]）返回的是与接口字段一一对应的 DTO，
 *    这里存的是**已经算好的界面模型**：`Screen` 拿到手即可直接渲染，不做二次计算。
 *  - 整个对象可 JSON 往返（见 [Codec.scToJson] / [Codec.scFromJson]），落在 AppData 快照里，离线可看。
 */
data class SecondClassData(
    /** 是否已经完成过一次同步（离线也有内容）。 */
    val synced: Boolean = false,
    val updatedAt: Long = 0L,
    /** 同步失败原因；成功时为空。失败不会清空已有缓存。 */
    val error: String = "",
    /** 登录会话是否仍然有效：null = 未知（网络问题），false = 服务端明确拒绝。 */
    val sessionValid: Boolean? = null,
    /** 学生信息（schoolId / studentUserId 等），用于拼接口路径。 */
    val profile: ScProfile = ScProfile(),
    /** 学分总览（sc_basic/student_score/user/{uid}）。 */
    val score: ScScore = ScScore(),
    /** 学分按学年 / 学期的分项（sc_basic/student_score/stat/credit）。 */
    val creditStats: List<ScCreditStat> = emptyList(),
    /** 学分按活动分类的统计（sc_basic/student_score/stat/activity_cate）。 */
    val cateStats: List<ScCateStat> = emptyList(),
    /** 学分排行榜（sc_basic/student_score/rank/user），已按接口顺序保存。 */
    val rank: List<ScRankRow> = emptyList(),
    /** 活动列表缓存（按当前查询条件分页累加）。 */
    val activities: List<ScActivity> = emptyList(),
    /** 活动列表是否还有下一页。 */
    val hasMore: Boolean = false,
    /** 当前列表使用的学期 / 学年 id，便于界面回显筛选条件。 */
    val termId: String = "",
    val termName: String = "",
    val schoolYearId: String = "",
    val schoolYearName: String = "",
    /** 可选字典：学期、学年、活动分类、活动等级（来自 selectable 接口）。 */
    val terms: List<ScOption> = emptyList(),
    val schoolYears: List<ScOption> = emptyList(),
    val categories: List<ScOption> = emptyList(),
    val levels: List<ScOption> = emptyList(),
    /** 活动统计（activity/activity/stat）：报名数 / 收藏数 / 进行中与待办徽标。 */
    val stat: ScActivityStat = ScActivityStat(),
    /** 首页徽标：收藏数、待评论、公告未读、金牌课堂可选项、资料修改审核状态等。 */
    val badges: ScBadges = ScBadges(),
    /** 我发起 / 参与的活动里「进行中」的签到状态（sign_in_out/ing）。 */
    val checkIns: List<ScCheckIn> = emptyList(),
) {
    /** 是否有任何可展示内容。 */
    val hasCache: Boolean get() = synced && (score.total > 0.0 || activities.isNotEmpty() || creditStats.isNotEmpty())

    /** 学分完成度：0f..1f，要求为 0 时返回 0f。 */
    val completion: Float
        get() = when {
            score.required <= 0.0 -> 0f
            else -> (score.total / score.required).toFloat().coerceIn(0f, 1f)
        }

    /** 还差多少分毕业（要求 - 已得，不足 0 记 0）。 */
    val remaining: Double get() = (score.required - score.total).coerceAtLeast(0.0)
}

/** 学生基本信息；`studentUserId` 是所有接口路径里的 `{studentUserId}`。 */
data class ScProfile(
    val studentUserId: String = "",
    val schoolId: String = "",
    val name: String = "",
    val studentNo: String = "",
    val className: String = "",
    val college: String = "",
    val grade: String = "",
    val sysNo: String = "2nd_classroom",
)

/** 学分总览。字段缺失时保持 0，界面统一按 0 处理。 */
data class ScScore(
    val total: Double = 0.0,
    val required: Double = 0.0,
    /** 已审核通过的学分（部分学校把它当作「有效学分」）。 */
    val audited: Double = 0.0,
    /** 待审核学分。 */
    val pending: Double = 0.0,
    /** 活动类学分 / 课程类学分，接口有给就存，没有就 0。 */
    val activity: Double = 0.0,
    val course: Double = 0.0,
    /** 原始 JSON（诊断用，界面不展示）。 */
    val raw: String = "",
)

/** 按学年 / 学期的学分分解（sc_basic/student_score/stat/credit）。 */
data class ScCreditStat(
    val id: String = "",
    val name: String = "",
    val total: Double = 0.0,
    val required: Double = 0.0,
    /** 学年统计里带出来的学期明细。 */
    val children: List<ScCreditStat> = emptyList(),
)

/** 按活动分类的学分统计（sc_basic/student_score/stat/activity_cate）。 */
data class ScCateStat(
    val id: String = "",
    val name: String = "",
    val score: Double = 0.0,
    val count: Int = 0,
    /** 接口有给上限就存，用于进度条。 */
    val max: Double = 0.0,
    val color: String = "",
)

/** 排行榜一行。`rank` 为 0 表示接口没返回名次。 */
data class ScRankRow(
    val rank: Int = 0,
    val name: String = "",
    val studentNo: String = "",
    val score: Double = 0.0,
    val className: String = "",
    /** true = 本人。 */
    val me: Boolean = false,
)

/** 下拉字典项（学期 / 学年 / 分类 / 等级）。 */
data class ScOption(
    val id: String = "",
    val name: String = "",
    val extra: String = "",
)

/**
 * 活动。字段命名贴近接口：
 *  - `signUpState` 报名状态枚举；[signUpStateText] 给界面用中文；
 *  - `activityState` / `status` 活动阶段（未开始 / 进行中 / 已结束）。
 */
data class ScActivity(
    val id: String = "",
    val title: String = "",
    val summary: String = "",
    val cover: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val signUpStart: String = "",
    val signUpEnd: String = "",
    /** 活动分类 / 等级名称，用于胶囊标签。 */
    val cateName: String = "",
    val levelName: String = "",
    /** 主办方（学院 / 社团）。 */
    val orgName: String = "",
    val place: String = "",
    /** 可获得的第二课堂学分。 */
    val score: Double = 0.0,
    /** 报名人数 / 名额上限，0 表示不限。 */
    val joined: Int = 0,
    val capacity: Int = 0,
    /** 报名状态原始枚举值。 */
    val signUpState: Int = -1,
    /** 我是否已收藏。 */
    val collected: Boolean = false,
    /** 我是否已报名。 */
    val signedUp: Boolean = false,
    /** 我是否已签到。 */
    val checkedIn: Boolean = false,
    /** 详情接口是否已拉过（详情页据此决定要不要再请求）。 */
    val detailed: Boolean = false,
) {
    /** 报名状态中文；未知枚举回退到「待开放」。 */
    val signUpStateText: String
        get() = when (signUpState) {
            0 -> "可报名"
            1 -> "已报名"
            2 -> "待审核"
            3 -> "审核未通过"
            4 -> "已截止"
            5 -> "名额已满"
            else -> if (signedUp) "已报名" else "待开放"
        }

    /** 名额使用率 0f..1f；不限名额返回 0f。 */
    val fillRate: Float
        get() = when {
            capacity <= 0 -> 0f
            else -> (joined.toFloat() / capacity).coerceIn(0f, 1f)
        }

    /** 是否已结束（按活动结束时间粗判，无时间则为 false）。 */
    val ended: Boolean
        get() {
            val t = parseApiTime(endTime)
            return t > 0L && t < System.currentTimeMillis()
        }

    /** 是否正在进行（开始时间已到、结束时间未到）。 */
    val running: Boolean
        get() {
            val s = parseApiTime(startTime)
            val e = parseApiTime(endTime)
            val now = System.currentTimeMillis()
            return s in 1..now && (e <= 0L || e > now)
        }

    val key: String get() = id.ifBlank { title + startTime }
}

/** 活动统计（activity/activity/stat?statType&type）。 */
data class ScActivityStat(
    val signUpCount: Int = 0,
    val collectCount: Int = 0,
    val joinedCount: Int = 0,
    val commentCount: Int = 0,
    /** 报名后待签到数。 */
    val waitingCheckIn: Int = 0,
    /** 报名后待评论数。 */
    val waitingComment: Int = 0,
    /** 进行中 / 未开始 / 已结束 三档计数。 */
    val runningCount: Int = 0,
    val upcomingCount: Int = 0,
    val finishedCount: Int = 0,
)

/** 首页徽标与零散状态接口。 */
data class ScBadges(
    val collectCount: Int = 0,
    val waitingComment: Int = 0,
    val bulletinUnread: Int = 0,
    val goldenClassChoice: Int = 0,
    val suggestReply: Int = 0,
    /** 资料修改审核结果：0 未申请 / 1 审核中 / 2 通过 / 3 驳回。 */
    val profileModifyAuth: Int = 0,
    /** 是否开启了活动加分。 */
    val activityBonusPoints: Boolean = false,
    /** 是否必须选金牌课堂。 */
    val goldenClassRequired: Boolean = false,
)

/**
 * 一条进行中的签到（`activity/sign_up/sign_in_out/ing/type/{0|1}`）。
 * type=0 是「已报名待签到」，type=1 是「已签到待签退」。
 */
data class ScCheckIn(
    val activityId: String = "",
    val title: String = "",
    /** 0 = 待签到，1 = 待签退。 */
    val type: Int = 0,
    val startTime: String = "",
    val endTime: String = "",
    val place: String = "",
) {
    val hint: String get() = if (type == 1) "待签退" else "待签到"
}

/**
 * 把接口里的几种时间写法统一成毫秒时间戳；解析不了返回 0。
 *
 * 由于本机没有 java.time.desugaring 之外的额外依赖，只用 [java.time.LocalDate] /
 * [java.time.LocalDateTime] 的标准 ISO 解析，长度不足时右侧补零：
 * `2026-12-21` / `2026-12-21 09:30` / `2026-12-21 09:30:00` / `2026/12/21 09:30:00`
 * / ISO `2026-12-21T09:30:00` 都能吃下。
 */
internal fun parseApiTime(raw: String): Long {
    val s = raw.trim().replace('T', ' ').replace('/', '-')
    if (s.isEmpty() || s.startsWith("0000")) return 0L
    // 13 位毫秒时间戳
    if (s.length == 13 && s.all { it.isDigit() }) return s.toLong()
    val date = s.take(10)
    if (date.length < 10) return 0L
    return runCatching {
        val time = s.trim().substring(10).trim()
        val clock = when {
            time.isEmpty() -> "00:00"
            time.length == 4 -> "${time.take(2)}:${time.drop(2)}"
            else -> time.take(5)
        }
        java.time.LocalDateTime.parse("$date $clock".replace(' ', 'T'))
            .atZone(java.time.ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }.getOrDefault(0L)
}
