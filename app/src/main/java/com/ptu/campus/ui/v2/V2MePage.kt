package com.ptu.campus.ui.v2

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.Backup
import com.ptu.campus.sync.RealtimeSync
import com.ptu.campus.sync.SyncScheduler
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.UserAvatar
import com.ptu.campus.ui.rememberImagePicker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 我的（V2）：大标题 + 通知 + 身份码；个人资料卡（真实昵称 / 头像 / 绑定状态）；
 * 关联账号真实状态 + 立即同步，点行进入账号页保留登录 / 重新授权 / 退出；
 * 数据与偏好三行；更多入口保留同步健康、诊断、关于、关于作者、赞助作者；
 * 参考稿里没有独立的「外观」小节，外观三段（浅色 / 深色 / 自动）与其余设置一起收进个性化对话框。
 */
@Composable
fun V2MePage(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = v2Palette()
    val data = vm.data
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var editProfile by remember { mutableStateOf(false) }
    var syncSettings by remember { mutableStateOf(false) }
    var personalize by remember { mutableStateOf(false) }
    var editHours by remember { mutableStateOf(false) }
    val kd = vm.kdLoggedIn()

    val anyBound = data.jwLoggedIn || data.chaoxingLoggedIn || data.wanxiaoLoggedIn || data.identity.loggedIn
    val loggedInAny = anyBound || kd
    // 参考稿副标题是「学院 · 编辑资料」：有学院用学院，没有就退回班级 / 校区，最后才提示编辑。
    val profileDetail = listOf(
        data.identity.college.ifBlank {
            data.identity.className.ifBlank {
                data.jwClassInfo.ifBlank { data.campus.ifBlank { "校园身份未绑定" } }
            }
        },
        "编辑资料",
    ).filter { it.isNotBlank() }.joinToString(" · ")
    val ctx = LocalContext.current
    val realtimeOn = remember(data) { runCatching { RealtimeSync.isEnabled(ctx) }.getOrDefault(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(
            start = V2Metrics.hMargin,
            end = V2Metrics.hMargin,
            top = 6.dp,
            bottom = V2Metrics.contentClearance + navBottom,
        ),
    ) {
        item(key = "me_header") {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                V2IconButton(Icons.Rounded.Notifications, "通知与公告", onClick = { vm.loadAnnouncement(true) })
                Spacer(Modifier.width(2.dp))
                V2IconButton(Icons.Rounded.QrCode2, "校园身份码", onClick = { onOpen(Route.Identity) })
            }
            Text(
                "我的",
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Bold,
                color = p.text,
                modifier = Modifier.padding(bottom = 14.dp),
            )
        }
        item(key = "me_profile") {
            V2Card(onClick = { editProfile = true }, modifier = Modifier.padding(bottom = 18.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 参考稿：圆形头像 + 昵称 + 蓝色认证徽标，第二行是「学院 · 编辑资料」，没有状态标签。
                    UserAvatar(
                        name = data.nickname,
                        avatarUri = data.avatarUri,
                        size = 54.dp,
                        ring = true,
                        onClick = { editProfile = true },
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                data.nickname.ifBlank { "同学" },
                                fontSize = 19.sp,
                                lineHeight = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(5.dp))
                            // 参考稿昵称后的小徽标：登录后点亮，未登录保持灰色。
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = if (loggedInAny) "已绑定校园账号" else "未绑定校园账号",
                                tint = if (loggedInAny) p.accent else p.tertiary.copy(alpha = 0.5f),
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            // 志愿时长：紧跟认证徽标，点一下即可改成自己填的数字（仅本机显示）。
                            VolunteerHoursPill(
                                hours = vm.volunteerHoursText(),
                                edited = data.volunteerHours.isNotBlank(),
                                onClick = { editHours = true },
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            profileDetail,
                            fontSize = V2Metrics.captionSp,
                            color = p.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "编辑个人资料", tint = p.tertiary, modifier = Modifier.size(20.dp))
                }
            }
        }
        item(key = "me_accounts") {
            Column(Modifier.padding(bottom = 16.dp)) {
                // 参考稿把「立即同步」放在小节标题右侧，卡片里只保留账号行。
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("关联账号", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !vm.syncingAll) { vm.backgroundSyncNow(false) }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = if (vm.syncingAll) p.secondary else p.accent,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (vm.syncingAll) "同步中…" else "立即同步",
                            fontSize = V2Metrics.captionSp,
                            fontWeight = FontWeight.Medium,
                            color = if (vm.syncingAll) p.secondary else p.accent,
                        )
                    }
                }
                V2Card(padding = PaddingValues(vertical = 2.dp)) {
                    V2ListRow(
                        title = "正方教务",
                        subtitle = when {
                            data.jwLoggedIn && data.jwLastSync > 0L -> "${data.jwStudentName.ifBlank { "已登录" }} · 上次同步 ${stamp(data.jwLastSync)}"
                            data.jwLoggedIn -> data.jwStudentName.ifBlank { "已登录，可同步课表、成绩与考试" }
                            else -> "登录后同步课表、成绩与考试"
                        },
                        icon = Icons.Rounded.School,
                        iconColor = p.indigo,
                        trailingText = if (data.jwLoggedIn) "已登录" else "未登录",
                        trailingColor = if (data.jwLoggedIn) p.green else p.tertiary,
                        onClick = { onOpen(Route.Jw) },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "学习通",
                        subtitle = if (data.chaoxingLoggedIn) data.cxUser.ifBlank { "已登录，可同步作业与考试" } else "登录后同步课程作业与考试",
                        icon = Icons.Rounded.MenuBook,
                        iconColor = p.red,
                        trailingText = if (data.chaoxingLoggedIn) "已登录" else "未登录",
                        trailingColor = if (data.chaoxingLoggedIn) p.green else p.tertiary,
                        onClick = { onOpen(Route.Chaoxing) },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "完美校园",
                        subtitle = if (data.wanxiaoLoggedIn) data.wanxiaoAccount.ifBlank { "已登录，可查看宿舍水电" } else "登录后查看宿舍水电与账单",
                        icon = Icons.Rounded.WaterDrop,
                        iconColor = p.teal,
                        trailingText = if (data.wanxiaoLoggedIn) "已登录" else "未登录",
                        trailingColor = if (data.wanxiaoLoggedIn) p.green else p.tertiary,
                        onClick = { onOpen(Route.PerfectCampus) },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "快递100",
                        subtitle = if (kd) "已登录，可追踪包裹物流" else "登录后追踪快递物流",
                        icon = Icons.Rounded.LocalShipping,
                        iconColor = p.pink,
                        trailingText = if (kd) "已登录" else "未登录",
                        trailingColor = if (kd) p.green else p.tertiary,
                        onClick = { onOpen(Route.Express) },
                    )
                    if (data.jwLastSync > 0L || data.cxLastSync > 0L) {
                        V2RowDivider()
                        Text(
                            "上次同步 ${stamp(maxOf(data.jwLastSync, data.cxLastSync))}",
                            fontSize = 11.5.sp,
                            color = p.tertiary,
                            modifier = Modifier.padding(start = 62.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        )
                    }
                }
            }
        }
        item(key = "me_data") {
            Column(Modifier.padding(bottom = 16.dp)) {
                Text("数据与偏好", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                V2Card(padding = PaddingValues(vertical = 2.dp)) {
                    V2ListRow(
                        title = "成绩查询",
                        subtitle = if (data.grades.isNotEmpty()) "已缓存 ${data.grades.size} 条成绩 · ${data.gradesTerm.ifBlank { "全部学期" }}" else "查看各学期成绩与绩点",
                        icon = Icons.Rounded.Assessment,
                        iconColor = p.green,
                        onClick = { onOpen(Route.Grades) },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "同步设置",
                        subtitle = "自动同步 · 实时同步 · 间隔与上次时间",
                        icon = Icons.Rounded.Sync,
                        iconColor = p.blue,
                        trailingText = if (realtimeOn) "实时" else "",
                        onClick = { syncSettings = true },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "个性化设置",
                        subtitle = "字体、壁纸、备份、缓存、引导与重置",
                        icon = Icons.Rounded.Tune,
                        iconColor = p.purple,
                        onClick = { personalize = true },
                    )
                }
            }
        }
        item(key = "me_more") {
            Column {
                Text("更多", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                V2Card(padding = PaddingValues(vertical = 2.dp)) {
                    V2ListRow(
                        title = "同步健康",
                        subtitle = "所有数据源的登录、同步与失败原因",
                        icon = Icons.Rounded.Sync,
                        iconColor = p.green,
                        onClick = { onOpen(Route.SyncHealth) },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "诊断反馈",
                        subtitle = "本机生成脱敏诊断文本",
                        icon = Icons.Rounded.BugReport,
                        iconColor = p.orange,
                        onClick = { onOpen(Route.Diagnostics) },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "关于 PTU",
                        subtitle = "版本、开源许可与项目信息",
                        icon = Icons.Rounded.Info,
                        iconColor = p.secondary,
                        onClick = { onOpen(Route.About) },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "关于作者",
                        subtitle = "作者简介、项目地址与交流群",
                        icon = Icons.Rounded.Person,
                        iconColor = p.indigo,
                        onClick = { onOpen(Route.Author) },
                    )
                    V2RowDivider()
                    V2ListRow(
                        title = "赞助作者",
                        subtitle = "自愿支持项目维护",
                        icon = Icons.Rounded.FavoriteBorder,
                        iconColor = p.pink,
                        onClick = { onOpen(Route.Sponsor) },
                    )
                }
            }
        }
    }

    if (editProfile) {
        EditProfileDialog(vm) { editProfile = false }
    }
    if (syncSettings) {
        SyncSettingsDialog(vm) { syncSettings = false }
    }
    if (personalize) {
        PersonalizeDialog(vm, onOpen) { personalize = false }
    }
    if (editHours) {
        VolunteerHoursDialog(vm) { editHours = false }
    }
}

/**
 * 剪贴板兜底复制的上限（字符数）。
 * Android 的 ClipData 走 Binder，事务上限约 1MB；超过就只写文件，不进剪贴板。
 */
private const val CLIPBOARD_SAFE_CHARS = 200_000

/**
 * 昵称后、认证徽标旁的志愿时长胶囊。
 *
 * `edited` 为 true 表示当前值是用户手填的（本机覆盖），用描边样式与接口值区分开，
 * 视觉上仍然跟徽标同一行，不抢头像和昵称的位置。
 */
@Composable
private fun VolunteerHoursPill(hours: String, edited: Boolean, onClick: () -> Unit) {
    val p = v2Palette()
    val ink = if (edited) p.accent else p.tertiary
    Row(
        modifier = Modifier
            .heightIn(min = 22.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.accent.copy(alpha = if (p.dark) 0.16f else 0.09f))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$hours h",
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            maxLines = 1,
        )
    }
}

/** 手动改志愿时长；留空即清除覆盖，回到志愿汇同步回来的真实时长。 */
@Composable
private fun VolunteerHoursDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val p = v2Palette()
    val data = vm.data
    // 已有手动值时展示它；否则留空并提示「当前为接口值」，避免把真实值预填成一个可被误解的输入。
    var text by remember { mutableStateOf(data.volunteerHours) }
    val fieldColors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
        focusedTextColor = p.text,
        unfocusedTextColor = p.text,
        focusedBorderColor = p.accent,
        unfocusedBorderColor = p.hairline,
        cursorColor = p.accent,
        focusedLabelColor = p.accent,
        unfocusedLabelColor = p.secondary,
    )
    V2DialogSurface(onDismiss = onDismiss, title = "志愿时长") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "显示在昵称旁的认证徽标后面。只改本机显示，不影响志愿汇里的真实记录。",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = p.secondary,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { raw ->
                    // 只允许「数字 + 至多一个小数点」，并限一位小数。
                    val cleaned = raw.filter { it.isDigit() || it == '.' }
                    val dot = cleaned.indexOf('.')
                    val ok = if (dot < 0) cleaned.take(6) else {
                        cleaned.substring(0, dot + 1) + cleaned.substring(dot + 1).filter { it.isDigit() }.take(1)
                    }
                    text = ok.take(8)
                },
                label = { Text(if (data.volunteerHours.isBlank()) "小时（留空 = 志愿汇实际时长）" else "小时") },
                placeholder = { Text(vm.volunteerHoursText()) },
                singleLine = true,
                colors = fieldColors,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                V2PillButtonOutline("取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                V2PillButton(
                    "保存",
                    onClick = { vm.setVolunteerHours(text); onDismiss() },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { vm.setVolunteerHours(""); onDismiss() }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    "恢复为志愿汇实际时长",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = p.accent,
                )
            }
        }
    }
}

private fun stamp(epoch: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(epoch))

@Composable
private fun EditProfileDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val p = v2Palette()
    val data = vm.data
    var name by remember { mutableStateOf(data.nickname) }
    val pick = rememberImagePicker { uri -> vm.setAvatarUri(uri) }
    val fieldColors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
        focusedTextColor = p.text,
        unfocusedTextColor = p.text,
        focusedBorderColor = p.accent,
        unfocusedBorderColor = p.hairline,
        cursorColor = p.accent,
        focusedLabelColor = p.accent,
        unfocusedLabelColor = p.secondary,
    )
    V2DialogSurface(onDismiss = onDismiss, title = "编辑个人资料") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                UserAvatar(name = name.ifBlank { "同学" }, avatarUri = data.avatarUri, size = 56.dp, ring = false)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    V2PillButtonOutline("从相册选择头像", onClick = { pick() }, modifier = Modifier.fillMaxWidth())
                    if (data.avatarUri.isNotBlank()) {
                        Text(
                            "恢复默认头像",
                            fontSize = 13.sp,
                            color = p.accent,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { vm.setAvatarUri("") }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(20) },
                label = { Text("昵称（最多 20 字）") },
                singleLine = true,
                colors = fieldColors,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                V2PillButtonOutline("取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                V2PillButton("保存", onClick = { vm.setNickname(name); onDismiss() }, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SyncSettingsDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val p = v2Palette()
    val ctx = LocalContext.current
    var auto by remember { mutableStateOf(SyncScheduler.isEnabled(ctx)) }
    var hours by remember { mutableIntStateOf(SyncScheduler.intervalHours(ctx)) }
    var realtime by remember { mutableStateOf(RealtimeSync.isEnabled(ctx)) }
    var secs by remember { mutableIntStateOf(RealtimeSync.intervalSec(ctx)) }
    V2DialogSurface(onDismiss = onDismiss, title = "同步设置") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动同步", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Text("按间隔在后台刷新课表、作业、考试等", fontSize = 12.sp, color = p.secondary)
                }
                Switch(
                    checked = auto,
                    onCheckedChange = { auto = it; vm.setAutoSyncEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = p.accent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = p.fill,
                        uncheckedBorderColor = p.hairline,
                    ),
                )
            }
            Text("自动同步间隔", fontSize = 12.sp, color = p.secondary)
            ChipRow(
                options = listOf(1, 2, 3, 6, 12, 24).map { it to "${it} 小时" },
                selectedValue = hours,
                enabled = auto,
                onSelect = { hours = it; vm.setAutoSyncInterval(it) },
            )
            V2Hairline(Modifier.padding(vertical = 2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("实时同步", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Text("前台低频轮询作业与考试变化，更耗电", fontSize = 12.sp, color = p.secondary)
                }
                Switch(
                    checked = realtime,
                    onCheckedChange = { realtime = it; vm.setRealtimeSyncEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = p.accent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = p.fill,
                        uncheckedBorderColor = p.hairline,
                    ),
                )
            }
            Text("实时同步间隔", fontSize = 12.sp, color = p.secondary)
            ChipRow(
                options = listOf(30, 60, 120, 300).map { it to "${it} 秒" },
                selectedValue = secs,
                enabled = realtime,
                onSelect = { secs = it; vm.setRealtimeIntervalSec(it) },
            )
            Text(
                "上次同步：教务 ${if (vm.data.jwLastSync > 0L) stamp(vm.data.jwLastSync) else "从未"} · 学习通 ${if (vm.data.cxLastSync > 0L) stamp(vm.data.cxLastSync) else "从未"}",
                fontSize = 12.sp,
                color = p.secondary,
            )
            V2PillButton("完成", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ChipRow(options: List<Pair<Int, String>>, selectedValue: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    val p = v2Palette()
    val rows = options.chunked(3)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (value, label) ->
                    val sel = value == selectedValue
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) p.accentSoft else p.fill)
                            .clickable(enabled = enabled) { onSelect(value) }
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            fontSize = 13.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (!enabled) p.tertiary else if (sel) p.accent else p.text,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalizeDialog(vm: AppViewModel, onOpen: (Route) -> Unit, onDismiss: () -> Unit) {
    val p = v2Palette()
    val clipboard = LocalClipboardManager.current
    val themeSel = when (vm.data.themeMode) {
        "light" -> 0
        "dark" -> 1
        else -> 2
    }
    var message by remember { mutableStateOf("") }
    var importOpen by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    // 导出的备份文本要先在内存里拿着，等用户选完保存位置再落盘，所以用 pending 中转。
    var pendingBackup by remember { mutableStateOf("") }
    /**
     * 导出走「另存为文件」而不是剪贴板：
     * 备份可达数 MB，塞进剪贴板会撞上 Binder 事务上限（TransactionTooLargeException），
     * 在 Android 12+ 上直接崩在系统进程里，用户看到的就是「导出备份异常」。
     */
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) {
            message = "已取消保存备份。"
            return@rememberLauncherForActivityResult
        }
        val payload = pendingBackup
        pendingBackup = ""
        val result = runCatching {
            require(payload.isNotEmpty()) { "备份内容为空" }
            ctx.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(payload.toByteArray(Charsets.UTF_8))
            } ?: error("无法写入所选位置")
        }
        message = result.fold(
            onSuccess = { "备份已保存（${payload.length} 字符）。文件已脱敏，不含账号、密码与取件码。" },
            onFailure = { "备份保存失败：${it.message ?: it.javaClass.simpleName}" },
        )
    }
    /** 导入也可以直接选文件，省掉用户手工复制几 MB 的 JSON。 */
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val read = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: error("无法读取所选文件")
        }
        read.fold(
            onSuccess = { text ->
                importText = text
                importOpen = true
                message = "已读取备份文件（${text.length} 字符），确认后点「校验并恢复」。"
            },
            onFailure = { message = "读取备份文件失败：${it.message ?: it.javaClass.simpleName}" },
        )
    }
    val fieldColors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
        focusedTextColor = p.text,
        unfocusedTextColor = p.text,
        focusedBorderColor = p.accent,
        unfocusedBorderColor = p.hairline,
        cursorColor = p.accent,
        focusedLabelColor = p.accent,
        unfocusedLabelColor = p.secondary,
    )
    V2DialogSurface(onDismiss = onDismiss, title = "个性化设置") {
        Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState())) {
            if (message.isNotBlank()) {
                Text(message, fontSize = 12.sp, lineHeight = 18.sp, color = p.accent, modifier = Modifier.padding(bottom = 6.dp))
            }
            Text(
                "外观",
                fontSize = V2Metrics.captionSp,
                fontWeight = FontWeight.SemiBold,
                color = p.secondary,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
            )
            V2Segmented(
                options = listOf("浅色", "深色", "自动"),
                selected = themeSel,
                onSelect = { vm.setTheme(listOf("light", "dark", "system")[it]) },
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            )
            SettingsActionRow("页面壁纸", "内置插画 / 纯色 / 相册图片", onClick = { onDismiss(); onOpen(Route.FontPicker) })
            SettingsActionRow("字体与界面", "字体包、字号与界面风格", onClick = { onDismiss(); onOpen(Route.FontPicker) })
            SettingsActionRow("桌面小组件", "课表与取件快捷桌面卡片", onClick = { onDismiss(); onOpen(Route.Widgets) })
            SettingsActionRow("导出备份", "生成脱敏 JSON 文件，保存到你自己选的位置", onClick = {
                // 生成失败只影响这一行提示，不再把异常抛给 Compose 运行时。
                val text = runCatching { vm.exportBackup() }
                text.fold(
                    onSuccess = { payload ->
                        message = ""
                        // 剪贴板只在小备份时做兜底复制，大备份一律走文件，避免事务超限。
                        if (payload.length <= CLIPBOARD_SAFE_CHARS) {
                            runCatching { clipboard.setText(AnnotatedString(payload)) }
                        }
                        pendingBackup = payload
                        saveBackup.launch("ptu-campus-backup.json")
                    },
                    onFailure = { message = "备份生成失败：${it.message ?: it.javaClass.simpleName}" },
                )
            })
            SettingsActionRow(
                if (importOpen) "收起导入备份" else "导入备份",
                "选择备份文件，或粘贴此前导出的文本校验恢复",
                onClick = { importOpen = !importOpen; message = "" },
            )
            if (importOpen) {
                Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    V2PillButtonOutline(
                        "从文件选择备份",
                        onClick = { runCatching { openBackup.launch(arrayOf("application/json", "text/plain", "*/*")) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        label = { Text("粘贴备份 JSON") },
                        minLines = 3,
                        maxLines = 5,
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        V2PillButtonOutline("清空", onClick = { importText = "" }, modifier = Modifier.weight(1f))
                        V2PillButton("校验并恢复", enabled = importText.isNotBlank(), onClick = {
                            when (val r = vm.importBackup(importText)) {
                                is Backup.Import.Ok -> { message = "备份已恢复。"; importText = ""; importOpen = false }
                                is Backup.Import.Failed -> message = r.reason
                            }
                        }, modifier = Modifier.weight(1f))
                    }
                }
            }
            SettingsActionRow(
                "清除成绩缓存",
                if (confirmClear) "再点一次确认清除已缓存的成绩" else "仅清除本机成绩缓存，不影响账号",
                tint = if (confirmClear) p.red else null,
                onClick = { if (confirmClear) { vm.clearGrades(); confirmClear = false; message = "已清除成绩缓存。" } else confirmClear = true },
            )
            SettingsActionRow("重新查看新手引导", "回到首次启动时的引导页", onClick = { onDismiss(); vm.reopenOnboarding() })
            SettingsActionRow("检查更新", "向发布页检查是否有新版本", onClick = { onDismiss(); vm.checkUpdate(true) })
            SettingsActionRow("用户协议", "查看服务条款全文", onClick = { onDismiss(); onOpen(Route.Agreement) })
            SettingsActionRow("隐私政策", "了解本机数据与权限说明", onClick = { onDismiss(); onOpen(Route.Privacy) })
            SettingsActionRow(
                "重置所有数据",
                if (confirmReset) "再点一次确认：清空本机全部数据与登录状态" else "清空本机全部数据、账号与缓存",
                tint = p.red,
                onClick = { if (confirmReset) { vm.resetAll(); onDismiss() } else confirmReset = true },
            )
            Spacer(Modifier.height(6.dp))
            V2PillButtonOutline("关闭", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SettingsActionRow(label: String, subtitle: String, tint: Color? = null, onClick: () -> Unit) {
    val p = v2Palette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tint ?: p.text, maxLines = 1)
            Text(subtitle, fontSize = 12.sp, color = p.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.tertiary, modifier = Modifier.size(18.dp))
    }
}
