package com.ptu.campus.ui

import com.ptu.campus.data.AppData
import com.ptu.campus.sync.SyncHealthEntry
import com.ptu.campus.sync.SyncHealthStatus
import com.ptu.campus.sync.SyncModule

/**
 * 登录态与状态的统一推导：同步健康中心和反馈诊断都从这里取，避免两处规则不一致。
 *
 * 登录态为 null 表示该模块不需要登录（例如快递按单号查询）。
 */
object SyncHealthLookup {

    /** 各模块是否已登录；[zhsLogged] 由调用方读 Cookie 得到（读 Cookie 是 IO）。 */
    fun loginState(id: String, data: AppData, pangguaiLoggedIn: Boolean, zhsLogged: Boolean?): Boolean? = when (id) {
        SyncModule.CX -> data.chaoxingLoggedIn
        SyncModule.JW -> data.jwLoggedIn
        SyncModule.WX -> data.wanxiaoLoggedIn
        SyncModule.PARCEL -> null
        SyncModule.NET -> data.net.account.isNotBlank()
        SyncModule.ZHS -> zhsLogged
        SyncModule.PANG -> pangguaiLoggedIn
        else -> null
    }

    /** 结合登录态与本地同步记录得出展示状态。 */
    fun resolve(logged: Boolean?, entry: SyncHealthEntry?): SyncHealthStatus = when {
        entry != null && entry.running -> SyncHealthStatus.SYNCING
        logged == false -> SyncHealthStatus.NOT_LOGGED_IN
        entry != null && entry.status != SyncHealthStatus.UNKNOWN -> entry.status
        logged == true -> SyncHealthStatus.OK
        else -> SyncHealthStatus.UNKNOWN
    }

    fun loginLabel(logged: Boolean?): String = when (logged) {
        true -> "已登录"
        false -> "未登录"
        null -> "无需登录"
    }
}
