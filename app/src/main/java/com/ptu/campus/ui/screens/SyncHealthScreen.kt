package com.ptu.campus.ui.screens

import android.webkit.CookieManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.data.WebLoginKind
import com.ptu.campus.sync.SyncHealth
import com.ptu.campus.sync.SyncHealthEntry
import com.ptu.campus.sync.SyncHealthStatus
import com.ptu.campus.sync.SyncModule
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuDialog
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 同步健康中心：一个页面看齐所有数据源的登录 / 同步状态。
 *
 * 状态只来自本机（SharedPreferences + 各模块登录态），不上传服务器；
 * 失败原因在写入时就已脱敏（手机号 / token / cookie / 长票据都打码）。
 */
@Composable
fun SyncHealthScreen(vm: AppViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val data = vm.data
    var tick by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<Map<String, SyncHealthEntry>>(emptyMap()) }
    var zhsLogged by remember { mutableStateOf<Boolean?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    // 状态从本机读取；Cookie 查询属于 IO，放到后台线程。
    LaunchedEffect(tick, vm.syncStamp, vm.syncingAll) {
        entries = withContext(Dispatchers.IO) {
            runCatching { SyncHealth.snapshot(ctx) }.getOrDefault(emptyMap())
        }
        zhsLogged = withContext(Dispatchers.IO) {
            runCatching {
                CookieManager.getInstance().getCookie(AppData.ZHIHUISHU_HOME)?.isNotBlank() == true
            }.getOrDefault(false)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("同步健康中心", onBack = onBack)
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = 36.dp)) {
            PtuCard(Modifier.fillMaxWidth(), color = p.accentSoft) {
                Column {
                    Text("状态只保存在本机", fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "这里显示各模块是否已登录、最后一次成功同步、最后一次尝试和失败原因。" +
                            "不会上传任何账号、密码、Cookie 或 Token；失败原因已做脱敏。",
                        fontSize = t.type.caption, color = p.textDim, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TextButton(
                            onClick = { vm.backgroundSyncNow(); tick++ },
                            enabled = !vm.syncingAll,
                            modifier = Modifier.height(44.dp),
                        ) {
                            Text(if (vm.syncingAll) "正在同步…" else "立即同步一次", color = p.accent)
                        }
                        TextButton(onClick = { tick++ }, modifier = Modifier.height(44.dp)) {
                            Text("刷新状态", color = p.textDim)
                        }
                    }
                }
            }

            SectionLabel("各模块状态")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SyncHealth.modules.forEach { module ->
                    val entry = entries[module.id]
                    val logged = loginState(module.id, data, vm, zhsLogged)
                    ModuleCard(
                        module = module,
                        entry = entry,
                        logged = logged,
                        onFix = { onOpen(routeFor(module.id)) },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "「立即同步一次」与手动刷新不受后台退避影响；后台任务的失败次数会在下一次成功后被清空。",
                fontSize = t.type.eyebrow, color = p.textDim, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { confirmClear = true }, modifier = Modifier.height(44.dp)) {
                Text("清除本机同步记录", color = p.textDim, fontSize = t.type.caption)
            }
        }
    }

    if (confirmClear) {
        PtuDialog(
            onDismissRequest = { confirmClear = false },
            title = "清除本机同步记录？",
            text = "只删除这个页面展示的时间与失败原因，不会退出登录，也不会删除课表、作业等数据。",
            confirmLabel = "清除",
            onConfirm = {
                confirmClear = false
                runCatching { SyncHealth.clear(ctx) }
                tick++
                vm.note("已清除本机同步记录")
            },
        )
    }
}

@Composable
private fun ModuleCard(
    module: SyncModule,
    entry: SyncHealthEntry?,
    logged: Boolean?,
    onFix: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val status = resolveStatus(logged, entry)
    val (tint, bg) = statusColors(status, p)
    PtuCard(Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(module.title, fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.text)
                    Text(module.detail, fontSize = t.type.eyebrow, color = p.textDim)
                }
                PtuStatusBadge(status.label, tint, bg)
            }
            Spacer(Modifier.height(8.dp))
            KeyValueLine("登录状态", when (logged) {
                true -> "已登录"
                false -> "未登录"
                null -> "无需登录"
            }, if (logged == false) p.danger else p.textDim)
            KeyValueLine("最后成功", timeLabel(entry?.lastSuccessAt ?: 0L), p.textDim)
            KeyValueLine("最后尝试", timeLabel(entry?.lastAttemptAt ?: 0L), p.textDim)
            if (!entry?.lastError.isNullOrBlank()) {
                KeyValueLine("失败原因", entry?.lastError.orEmpty(), p.danger)
            }
            if (!module.autoSync) {
                KeyValueLine("同步方式", "该模块没有定时同步，只按需手动查询", p.textDim)
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onFix, modifier = Modifier.height(44.dp)) {
                Text(actionLabel(module.id, logged, status), color = p.accent)
            }
        }
    }
}

@Composable
private fun KeyValueLine(key: String, value: String, valueColor: androidx.compose.ui.graphics.Color) {
    val t = PtuTheme.tokens
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.Top) {
        Text(key, fontSize = t.type.eyebrow, color = PtuTheme.palette.textDim, modifier = Modifier.width(72.dp))
        Spacer(Modifier.width(t.spacing.xs))
        Text(value, fontSize = t.type.eyebrow, color = valueColor, lineHeight = 17.sp, modifier = Modifier.weight(1f))
    }
}

/** 结合登录态与本地同步记录得出展示状态。 */
private fun resolveStatus(logged: Boolean?, entry: SyncHealthEntry?): SyncHealthStatus = when {
    entry != null && entry.running -> SyncHealthStatus.SYNCING
    logged == false -> SyncHealthStatus.NOT_LOGGED_IN
    entry != null && entry.status != SyncHealthStatus.UNKNOWN -> entry.status
    logged == true -> SyncHealthStatus.OK
    else -> SyncHealthStatus.UNKNOWN
}

private fun statusColors(
    status: SyncHealthStatus,
    p: com.ptu.campus.ui.PtuPalette,
): Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> = when (status) {
    SyncHealthStatus.OK -> p.green to p.greenSoft
    SyncHealthStatus.SYNCING -> p.accent to p.accentSoft
    SyncHealthStatus.NOT_LOGGED_IN -> p.textDim to p.surfaceAlt
    SyncHealthStatus.EXPIRED -> p.danger to p.dangerSoft
    SyncHealthStatus.FAILED -> p.danger to p.dangerSoft
    SyncHealthStatus.UNKNOWN -> p.textDim to p.surfaceAlt
}

/** null 表示该模块不需要登录（快递按单号查询）。 */
private fun loginState(id: String, data: AppData, vm: AppViewModel, zhs: Boolean?): Boolean? = when (id) {
    SyncModule.CX -> data.chaoxingLoggedIn
    SyncModule.JW -> data.jwLoggedIn
    SyncModule.WX -> data.wanxiaoLoggedIn
    SyncModule.PARCEL -> null
    SyncModule.NET -> data.net.account.isNotBlank()
    SyncModule.ZHS -> zhs
    SyncModule.PANG -> vm.pangguai.ui.loggedIn
    else -> null
}

private fun routeFor(id: String): Route = when (id) {
    SyncModule.CX -> Route.Chaoxing
    SyncModule.JW -> Route.Jw
    SyncModule.WX -> Route.PerfectCampus
    SyncModule.PARCEL -> Route.Express
    SyncModule.NET -> Route.CampusNet
    SyncModule.ZHS -> Route.WebLogin(WebLoginKind.ZHIHUISHU)
    SyncModule.PANG -> Route.Pangguai
    else -> Route.Tab(com.ptu.campus.ui.MainTab.ME)
}

private fun actionLabel(id: String, logged: Boolean?, status: SyncHealthStatus): String = when {
    logged == false -> "去登录"
    status == SyncHealthStatus.EXPIRED -> "重新登录"
    status == SyncHealthStatus.FAILED -> "打开后重试"
    id == SyncModule.PARCEL -> "查看快递"
    id == SyncModule.NET -> "校园网设置"
    else -> "打开"
}

private fun timeLabel(at: Long): String {
    if (at <= 0L) return "—"
    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
    return sdf.format(Date(at))
}
