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
    object Timetable : Route()
    object Grades : Route()
    object Nfc : Route()
    object Identity : Route()
    object Payment : Route()
    object Import : Route()
    object Calendar : Route()
    object Assignments : Route()
    object Exams : Route()
    object PickupCodes : Route()
    object Cpdaily : Route()
    object Express : Route()
    object Widgets : Route()
    object WidgetPreview : Route()
    object About : Route()
    /** 用户协议全文 / 隐私政策全文。 */
    object Agreement : Route()
    object Privacy : Route()
    /** url 非空时 WebView 直接加载该地址（如联网后探测到的强制门户认证页）。 */
    data class WebLogin(val kind: WebLoginKind, val url: String = "") : Route()
}
