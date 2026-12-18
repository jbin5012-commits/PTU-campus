package com.ptu.campus.wanxiao

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** 完美校园官方 App 包名。 */
const val WANXIAO_PKG = "com.newcapec.mobile.ncp"

/**
 * 完美校园官方 App 直达表：只做一键跳转，不登录、不代收、不触碰资金。
 * 深链统一 wanxiao://17wanxiao.com?page=…，由官方 SchemeTransferActivity 接收；
 * 页面名取自官方 5.8.36 APK 字符串表（chargeMoney / virtualEcard / bindEcard）。
 */
enum class WanxiaoDestination(
    val key: String,
    val title: String,
    val subtitle: String,
    val mark: String,
    val appUris: List<String>,
) {
    RECHARGE(
        key = "recharge", title = "一卡通充值", subtitle = "官方 App 充值页（收银台在官方 App 内完成）",
        mark = "充", appUris = listOf("wanxiao://17wanxiao.com?page=chargeMoney"),
    ),
    CAMPUS_CODE(
        key = "campus_code", title = "校园码 / 付款码", subtitle = "官方 App 虚拟卡校园码页（动态码由官方生成）",
        mark = "码", appUris = listOf("wanxiao://17wanxiao.com?page=virtualEcard"),
    ),
    SCAN(
        key = "scan", title = "扫一扫", subtitle = "打开官方 App，用首页右上角扫一扫",
        mark = "扫", appUris = emptyList(),
    ),
    LIFE_PAY(
        key = "life_pay", title = "水电缴费 / 云缴费", subtitle = "打开官方 App，在首页进入生活缴费",
        mark = "缴", appUris = emptyList(),
    ),
    BIND_CARD(
        key = "bind_card", title = "绑定 / 解绑校园卡", subtitle = "官方 App 绑卡页",
        mark = "绑", appUris = listOf("wanxiao://17wanxiao.com?page=bindEcard"),
    ),
    HOME(
        key = "home", title = "完美校园首页", subtitle = "打开官方 App",
        mark = "完", appUris = emptyList(),
    );

    companion object {
        val jumpDestinations: List<WanxiaoDestination> = listOf(RECHARGE, CAMPUS_CODE, SCAN, LIFE_PAY, BIND_CARD, HOME)
    }
}

object WanxiaoLauncher {
    /**
     * 打开官方 App 对应页面。
     * 顺序：深链（限定官方包名）→ 拉起官方 App 首页 → 应用商店/下载页，逐级降级。
     */
    fun open(context: Context, dest: WanxiaoDestination) {
        for (uri in dest.appUris) {
            if (tryDeepLink(context, uri)) return
        }
        if (tryOpenHome(context)) return
        val storeOk = tryOpenUri(context, "market://details?id=$WANXIAO_PKG", pkg = null)
            || tryOpenUri(context, "https://a.app.qq.com/o/simple.jsp?pkgname=$WANXIAO_PKG", pkg = null)
        Toast.makeText(
            context,
            if (storeOk) "本机未安装完美校园，已打开下载页" else "打不开完美校园：未安装且无法跳转商店",
            Toast.LENGTH_SHORT,
        ).show()
    }

    /** 深链：ACTION_VIEW + 限定官方包名，resolveActivity 判空后才启动。 */
    private fun tryDeepLink(context: Context, uri: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(WANXIAO_PKG)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) == null) {
                false
            } else {
                context.startActivity(intent)
                true
            }
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    private fun tryOpenUri(context: Context, uri: String, pkg: String?): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            if (!pkg.isNullOrEmpty()) intent.setPackage(pkg)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) == null) {
                false
            } else {
                context.startActivity(intent)
                true
            }
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    /** 拉起官方 App：getLaunchIntentForPackage 为空时再按 LAUNCHER category 查一遍。 */
    private fun tryOpenHome(context: Context): Boolean {
        return try {
            val pm = context.packageManager
            val launch = pm.getLaunchIntentForPackage(WANXIAO_PKG)
                ?: pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(WANXIAO_PKG), 0,
                ).firstOrNull()?.activityInfo?.let { ai ->
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(ai.packageName, ai.name)
                }
            if (launch == null) {
                false
            } else {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(launch)
                true
            }
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }
}
