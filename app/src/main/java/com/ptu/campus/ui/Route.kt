package com.ptu.campus.ui

import com.ptu.campus.data.WebLoginKind

sealed class Route {
    data class Tab(val index: Int) : Route()
    object Rooms : Route()
    object CampusNet : Route()
    object PerfectCampus : Route()
    object Ykt : Route()
    object Chaoxing : Route()
    object Jw : Route()
    /** 图书馆：馆藏检索 + 空间预约（静音舱 / 研讨室）。 */
    object Library : Route()
    /** 图书馆统一认证 WebView 登录页。 */
    object LibraryLogin : Route()
    object Timetable : Route()
    /** 旧版（V1）课表页只做自查入口，不出现在任何菜单里。 */
    object TimetableV1 : Route()
    object Grades : Route()
    object Nfc : Route()
    object Identity : Route()
    object Payment : Route()
    object Import : Route()
    object Calendar : Route()
    object Assignments : Route()
    object Exams : Route()
    /** 统一待办；focusId 非空时高亮提醒对应的作业/考试。 */
    data class Todo(val focusId: String = "") : Route()
    object FontPicker : Route()
    object Licenses : Route()
    /** 同步健康中心：所有数据源的登录 / 同步状态。 */
    object SyncHealth : Route()
    /** 反馈诊断：本机生成脱敏诊断文本，用户确认后自行复制。 */
    object Diagnostics : Route()
    object PickupCodes : Route()
    object Cpdaily : Route()
    object Express : Route()
    /** 第二课堂：学分 / 活动 / 排行只读浏览（wx.cezone.cn）。 */
    object SecondClass : Route()
    /** 第二课堂官方 H5 登录（WebView，只用来产出 Authorization 与 Cookie）。 */
    object SecondClassLogin : Route()
    /** 志愿汇：志愿服务时长 / 益币 / 排行只读浏览（api.zyh365.com）。 */
    object Zyh : Route()
    /** 志愿汇账号密码登录。 */
    object ZyhLogin : Route()
    /** 胖乖生活：短信登录与饮水 / 洗烘设备只读查询。 */
    object Pangguai : Route()
    /** 悠洗：洗衣机 / 烘干机实时状态只读查询。 */
    object Youxi : Route()
    /** 洗衣房：悠洗与胖乖合并后的统一入口，页内切两家设备。 */
    object Laundry : Route()
    /** 学校功能合集：教务、图书馆、校园卡、第二课堂等校内系统的集中入口。 */
    object SchoolHub : Route()
    object Widgets : Route()
    object WidgetPreview : Route()
    object About : Route()
    object Author : Route()
    object Sponsor : Route()
    /** 用户协议全文 / 隐私政策全文。 */
    object Agreement : Route()
    object Privacy : Route()
    /** url 非空时 WebView 直接加载该地址（如联网后探测到的强制门户认证页）。 */
    data class WebLogin(val kind: WebLoginKind, val url: String = "") : Route()
}

/** 底部主导航顺序；[Route.Timetable] 和外部入口都归并到「课表」页签。 */
object MainTab {
    const val HOME = 0
    const val TIMETABLE = 1
    const val STUDY = 2
    const val LIFE = 3
    const val ME = 4
    const val COUNT = 5
}
