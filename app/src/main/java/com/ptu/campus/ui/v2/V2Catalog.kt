package com.ptu.campus.ui.v2

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DryCleaning
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.LocalLibrary
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.ptu.campus.ui.Route

/** 服务页 / 今天页 / 搜索共用的入口清单；每一项都对应一个已有真实路由。 */
data class V2Service(
    val id: String,
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: Route,
    val color: Color,
    val keywords: String = "",
)

object V2Catalog {
    val library = V2Service(
        "library", "图书馆", "馆藏检索与空间预约", Icons.Rounded.LocalLibrary, Route.Library,
        Color(0xFFF5A00C), "图书 借书 座位 预约 静音舱 研讨室",
    )
    val jw = V2Service(
        "jw", "教务系统", "课表同步、考场与成绩", Icons.Rounded.School, Route.Jw,
        Color(0xFF7B57E6), "正方 教务 课表 选课 考试 成绩",
    )
    val rooms = V2Service(
        "rooms", "空教室", "按时段查空闲教室", Icons.Rounded.MeetingRoom, Route.Rooms,
        Color(0xFF18A5C4), "自习 教室 教学楼 空闲",
    )
    val campusNet = V2Service(
        "campusnet", "校园网", "自动认证与网络守护", Icons.Rounded.Wifi, Route.CampusNet,
        Color(0xFF1B82F7), "上网 宽带 认证 wifi 网络",
    )
    val express = V2Service(
        "express", "快递物流", "单号追踪与驿站状态", Icons.Rounded.LocalShipping, Route.Express,
        Color(0xFF7B57E6), "快递 包裹 物流 单号 驿站 菜鸟",
    )
    val cpdaily = V2Service(
        "cpdaily", "今日校园", "查寝时段提醒与考勤", Icons.Rounded.Assignment, Route.Cpdaily,
        Color(0xFFE84C9A), "查寝 考勤 签到 辅导猫",
    )
    val perfect = V2Service(
        "perfectcampus", "完美校园", "宿舍水电与热水账单", Icons.Rounded.Book, Route.PerfectCampus,
        Color(0xFF1B82F7), "水电 电费 水费 热水 充值 缴费",
    )
    val pangguai = V2Service(
        "pangguai", "胖乖生活", "饮水与洗烘设备查询", Icons.Rounded.LocalLaundryService, Route.Pangguai,
        Color(0xFF34B85A), "洗衣 洗烘 饮水 设备",
    )
    val youxi = V2Service(
        "youxi", "悠洗洗衣", "周边洗衣机烘干机实时状态", Icons.Rounded.DryCleaning, Route.Youxi,
        Color(0xFF1B82F7), "洗衣 洗衣机 烘干机 洗衣房 悠洗 ulife",
    )

    /**
     * 「洗衣房」：胖乖生活与悠洗合并后的唯一入口。
     *
     * 两家都是洗衣 / 烘干 / 饮水设备，用户不该先分品牌再找设备，所以目录层只留这一项，
     * 点进去在同一个页面里切「悠洗 / 胖乖」，仍各自用原来的登录态与查询逻辑。
     *
     * id 沿用手写死的 `"laundry"`：老版本「快捷查询」里已经存过这个 id（当时指向胖乖），
     * 沿用同一个 id 才能让老用户的快捷查询原位升级到合并后的洗衣房，而不是变成空位。
     */
    val laundry = V2Service(
        "laundry", "洗衣房", "悠洗、胖乖的洗衣机与烘干机", Icons.Rounded.DryCleaning, Route.Laundry,
        Color(0xFF1B82F7), "洗衣 洗烘 烘干 洗衣机 洗衣房 饮水 悠洗 ulife 胖乖",
    )

    /** 第二课堂：学分、活动与排行（wx.cezone.cn），读 `SecondClass` 的缓存。 */
    val secondClass = V2Service(
        "secondclass", "第二课堂", "学分进度、活动与排行", Icons.Rounded.Assessment, Route.SecondClass,
        Color(0xFF18A5C4), "第二课堂 学分 活动 排行 素质拓展 素拓 sc",
    )

    /** 志愿汇：志愿服务时长、益币与排行（api.zyh365.com），读 `Zyh` 的缓存。 */
    val zyh = V2Service(
        "zyh", "志愿汇", "志愿服务时长、益币与排行", Icons.Rounded.FavoriteBorder, Route.Zyh,
        Color(0xFFE8503C), "志愿汇 志愿 服务 时长 荣誉时数 活动时数 益币 公益 zyh",
    )

    /** 学校功能合集：校内系统的集中入口页（教务 / 图书馆 / 校园卡 / 第二课堂 …）。 */
    val schoolHub = V2Service(
        "school-hub", "学校功能", "教务、图书馆、校园卡与第二课堂合集", Icons.Rounded.Apartment, Route.SchoolHub,
        Color(0xFF7B57E6), "学校 校内 合集 教务 图书馆 一卡通 第二课堂",
    )

    /** 服务页「全部服务」的默认 8 项，顺序与 V2 参考图一致；洗衣房占合并后的那一格。 */
    val primary: List<V2Service> = listOf(library, jw, rooms, campusNet, express, cpdaily, perfect, laundry)

    /**
     * 「学校」功能合集：教务与学校自建系统。
     * 只放真正由学校（或学校采购的系统）提供的入口，第三方商业服务不进这一组。
     */
    val school: List<V2Service> = listOf(
        V2Service("school-jw", "正方教务", "课表同步、考场与成绩", Icons.Rounded.School, Route.Jw, Color(0xFF7B57E6), "正方 教务 课表 选课 考试 成绩"),
        V2Service("school-library", "图书馆", "馆藏检索与空间预约", Icons.Rounded.LocalLibrary, Route.Library, Color(0xFFF5A00C), "图书 借书 座位 预约 静音舱 研讨室"),
        V2Service("school-rooms", "空教室", "按时段查空闲教室", Icons.Rounded.MeetingRoom, Route.Rooms, Color(0xFF18A5C4), "自习 教室 教学楼 空闲"),
        V2Service("school-ykt", "一卡通", "校园卡余额与近期流水", Icons.Rounded.CreditCard, Route.Ykt, Color(0xFF1B82F7), "一卡通 校园卡 余额 消费 流水"),
        V2Service("school-perfect", "完美校园", "宿舍水电与热水账单", Icons.Rounded.Book, Route.PerfectCampus, Color(0xFF1B82F7), "水电 电费 水费 热水 充值 缴费"),
        V2Service("school-cpdaily", "今日校园", "查寝时段提醒与考勤", Icons.Rounded.Assignment, Route.Cpdaily, Color(0xFFE84C9A), "查寝 考勤 签到 辅导猫"),
        V2Service("school-chaoxing", "学习通", "课程作业与考试同步", Icons.Rounded.MenuBook, Route.Chaoxing, Color(0xFFF2544B), "学习通 超星 作业 网课"),
        V2Service("school-cnet", "校园网", "自动认证与网络守护", Icons.Rounded.Wifi, Route.CampusNet, Color(0xFF1B82F7), "上网 宽带 认证 wifi 网络"),
        secondClass,
        zyh,
        V2Service("school-calendar", "校历", "学期周次与日期对照", Icons.Rounded.EventNote, Route.Calendar, Color(0xFFF5A00C), "校历 周次 开学"),
        V2Service("school-import", "导入课表 / 考试", "从教务或文件导入", Icons.Rounded.Inventory2, Route.Import, Color(0xFF18A5C4), "导入 课表 考试"),
    )

    /** 今天页「常用服务」一行四项。 */
    val homeRow: List<V2Service> = listOf(library, jw, rooms, campusNet)

    /** 服务页「快捷查询」三行。 */
    val quick: List<V2Service> = listOf(
        V2Service("cpdaily-check", "查寝记录", "查寝时段提醒与考勤记录", Icons.Rounded.Bedtime, Route.Cpdaily, Color(0xFFF5A00C), "查寝 考勤"),
        V2Service("energy", "宿舍水电", "余量、账单与充值记录", Icons.Rounded.Bolt, Route.PerfectCampus, Color(0xFF1CB5CF), "水电 电费 水费"),
        V2Service("youxi-query", "洗衣房", "见洗衣机、烘干机有没有空机、还剩多久", Icons.Rounded.DryCleaning, Route.Laundry, Color(0xFF1B82F7), "洗衣 洗衣机 烘干机 洗衣房 空闲 悠洗 胖乖"),
        secondClass,
        zyh,
    )

    /** 其余入口：搜索、编辑与「更多服务」里可访问。 */
    val more: List<V2Service> = listOf(
        laundry,
        secondClass,
        zyh,
        schoolHub,
        V2Service("identity", "校园身份码", "门禁通行与校园身份凭证", Icons.Rounded.Badge, Route.Identity, Color(0xFF18A5C4), "身份码 门禁 条码"),
        V2Service("payment", "付款二维码", "食堂与校园商户快捷支付", Icons.Rounded.QrCode2, Route.Payment, Color(0xFF1B82F7), "付款码 支付 食堂 消费"),
        V2Service("pickup", "平台取件码", "一键直达淘宝、菜鸟、京东、拼多多", Icons.Rounded.QrCodeScanner, Route.PickupCodes, Color(0xFFE84C9A), "取件码 菜鸟 淘宝 京东 拼多多"),
        V2Service("grades", "成绩查询", "各学期成绩与绩点", Icons.Rounded.Assessment, Route.Grades, Color(0xFF34B85A), "成绩 绩点 学分 gpa"),
        V2Service("ykt", "一卡通", "校园卡余额与近期流水", Icons.Rounded.CreditCard, Route.Ykt, Color(0xFF1B82F7), "一卡通 校园卡 余额 消费 流水"),
        V2Service("chaoxing", "学习通", "课程作业与考试同步", Icons.Rounded.MenuBook, Route.Chaoxing, Color(0xFFF2544B), "学习通 超星 作业 网课"),
        V2Service("calendar", "校历", "学期周次与日期对照", Icons.Rounded.EventNote, Route.Calendar, Color(0xFFF5A00C), "校历 周次 开学"),
        V2Service("nfc", "NFC 读卡", "贴近校园卡读取卡号与信息", Icons.Rounded.Nfc, Route.Nfc, Color(0xFF5A5FF0), "nfc 读卡 校园卡"),
        V2Service("widgets", "桌面小组件", "课表与取件快捷桌面卡片", Icons.Rounded.Widgets, Route.Widgets, Color(0xFF7B57E6), "小组件 桌面 widget"),
        V2Service("health", "同步健康", "所有数据源的登录与同步状态", Icons.Rounded.Sync, Route.SyncHealth, Color(0xFF34B85A), "同步 健康 状态 账号"),
        V2Service("diagnostics", "诊断反馈", "本机生成脱敏诊断文本", Icons.Rounded.BugReport, Route.Diagnostics, Color(0xFFF5A00C), "诊断 反馈 日志"),
        V2Service("import", "导入课表 / 考试", "从教务或文件导入", Icons.Rounded.Inventory2, Route.Import, Color(0xFF18A5C4), "导入 课表 考试"),
        V2Service("fonts", "字体与个性化", "字体、壁纸与界面风格", Icons.Rounded.Tune, Route.FontPicker, Color(0xFF5A5FF0), "字体 个性化 壁纸 风格"),
        V2Service("about", "关于 PTU", "版本说明、开源许可与项目信息", Icons.Rounded.Info, Route.About, Color(0xFF8E8E93), "关于 版本 许可"),
        V2Service("author", "关于作者", "作者简介、项目地址与交流群", Icons.Rounded.Person, Route.Author, Color(0xFF6D7CFF), "作者 简介 交流群 qq github 关于作者"),
        V2Service("sponsor", "赞助作者", "自愿支持项目维护与开发成本", Icons.Rounded.FavoriteBorder, Route.Sponsor, Color(0xFFFF4FA3), "赞助 打赏 支持 donate sponsor 赞助码"),
    )

    fun all(): List<V2Service> = primary + more

    fun byId(id: String): V2Service? = all().firstOrNull { it.id == id } ?: quick.firstOrNull { it.id == id }

    /** 按名称 / 副标题 / 关键词匹配搜索。 */
    fun search(query: String): List<V2Service> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        // 合集里的条目有自己的 id，搜索仍按去重后的路由返回，避免同一条路由出现两次。
        return (all() + school + quick).distinctBy { it.route }.filter { s ->
            s.label.contains(q, ignoreCase = true) || s.subtitle.contains(q, ignoreCase = true) || s.keywords.contains(q, ignoreCase = true)
        }
    }
}
