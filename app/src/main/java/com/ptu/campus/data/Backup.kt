package com.ptu.campus.data

import org.json.JSONObject

/**
 * 备份导出 / 导入的唯一入口：脱敏、校验、失败不破坏现有数据。
 *
 * 设计口径：
 *  - 导出只带「换机后仍然有意义」的普通数据（课表、考试、作业、成绩、主题、提醒与字体选择）；
 *  - 账号、密码密文、Token、Cookie、取件码、学号姓名、宿舍房间、一卡通卡号、NFC 卡信息、
 *    胖乖设备与校园网账号一律不进入备份文件；
 *  - 导入前先看版本与规模，再套用同一套 [sanitize]，因此「旧备份里的登录态」不会被恢复出来，
 *    不会出现错乱账号，也不会把用户重新带进「已登录但实际凭据不可用」的半残状态；
 *  - 用户导入的字体文件本身不在备份里，只保留元数据；恢复后文件缺失由 [FontRepair] 自动回退默认字体。
 */
object Backup {
    /** 与 [Codec.toJson] 写入的磁盘格式版本保持一致。 */
    const val SCHEMA = 7

    /** 能读取的最老备份版本；更老的结构已不再承诺兼容。 */
    const val MIN_SCHEMA = 2

    /** 单条记录的规模上限，用来挡住被截断/拼接坏的备份文件。 */
    private const val MAX_COURSES = 2000
    private const val MAX_EXAMS = 2000
    private const val MAX_ASSIGNMENTS = 20000
    private const val MAX_PARCELS = 5000
    private const val MAX_GRADES = 5000
    private const val MAX_TEXT = 8 * 1024 * 1024

    /** 导入结果；失败时一定带有可展示的中文原因。 */
    sealed interface Import {
        data class Ok(val data: AppData) : Import
        data class Failed(val reason: String) : Import
    }

    /** 生成可分享的备份文本（已脱敏）。 */
    fun exportText(data: AppData): String = Codec.toJson(sanitize(data))

    /** 校验并脱敏一段备份文本；任何异常都变成 [Import.Failed]，不抛给调用方。 */
    fun parse(text: String): Import {
        val raw = text.trim()
        if (raw.isEmpty()) return Import.Failed("备份内容为空")
        if (raw.length > MAX_TEXT) return Import.Failed("备份内容过大，可能不是本应用的备份文件")
        if (!raw.startsWith("{")) return Import.Failed("备份内容不是 JSON 对象")
        val root = runCatching { JSONObject(raw) }.getOrNull()
            ?: return Import.Failed("备份 JSON 解析失败，文件可能已损坏")
        // schema 缺失按 1 处理：老版本备份没有这个字段，但它已经不再兼容。
        val schema = runCatching { root.optInt("schema", 1) }.getOrDefault(1)
        if (schema > SCHEMA) return Import.Failed("备份来自更新版本的 App（格式 v$schema），请先升级")
        if (schema < MIN_SCHEMA) return Import.Failed("备份格式过旧（v$schema），已不再支持")
        if (!root.has("courses") && !root.has("exams") && !root.has("assignments")) {
            return Import.Failed("备份里没有课表/考试/作业数据")
        }
        val parsed = runCatching { Codec.fromJson(raw) }.getOrNull()
            ?: return Import.Failed("备份数据结构不完整，解析失败")
        val problem = inspect(parsed)
        if (problem != null) return Import.Failed(problem)
        return Import.Ok(sanitize(parsed))
    }

    /** 规模与字段合法性检查，返回 null 表示可以导入。 */
    private fun inspect(data: AppData): String? = when {
        data.courses.size > MAX_COURSES -> "课表记录异常（${data.courses.size} 条），疑似文件损坏"
        data.exams.size > MAX_EXAMS -> "考试记录异常（${data.exams.size} 条），疑似文件损坏"
        data.assignments.size > MAX_ASSIGNMENTS -> "作业记录异常（${data.assignments.size} 条），疑似文件损坏"
        data.parcels.size > MAX_PARCELS -> "包裹记录异常（${data.parcels.size} 条），疑似文件损坏"
        data.grades.size > MAX_GRADES -> "成绩记录异常（${data.grades.size} 条），疑似文件损坏"
        else -> null
    }

    /**
     * 去掉凭据与个人/设备数据。导出与导入都走这里，保证「文件里没有的东西」永远不会被恢复出来。
     * 保留：课表、考试、作业、成绩、包裹本身（不含取件码）、主题、提醒、学期、字体选择与字体元数据。
     */
    fun sanitize(data: AppData): AppData = data.copy(
        // 学习通
        chaoxingLoggedIn = false,
        cxUser = "",
        cxPasswordEnc = "",
        // 正方教务
        jwLoggedIn = false,
        jwUser = "",
        jwPasswordEnc = "",
        jwPortalUrl = "",
        jwStudentName = "",
        jwClassInfo = "",
        // 完美校园 / 一卡通 / 水电
        wanxiaoLoggedIn = false,
        wanxiaoAccount = "",
        wanxiaoAuth = WanxiaoAuth(),
        wanxiaoEnergy = WanxiaoEnergy(),
        ykt = YktAccount(),
        hotWater = HotWaterInfo(),
        // 校园网账号与网关
        net = NetConfig(),
        // 身份：姓名 / 学号 / 院系 / 付款码 / NFC 卡信息
        identity = IdentityInfo(),
        // 包裹保留，取件码属于敏感数据
        parcels = data.parcels.map { it.copy(pickupCode = "") },
        // 相册授权 URI 换机后指向不存在的文件，恢复时会渲染失败，直接在备份层去掉
        avatarUri = "",
        wallpaperUri = "",
        idCardImageUri = "",
        weather = null,
        // 志愿汇：时长、益币、排行属于个人在册数据，凭据另存 prefs；换机后重新登录同步即可
        zyh = ZyhData(),
    )
}
