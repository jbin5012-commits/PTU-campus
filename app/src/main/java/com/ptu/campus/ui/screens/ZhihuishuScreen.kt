package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.WebLoginKind
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuDialog
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar

/**
 * 智慧树独立页面。
 *
 * 不做通用浏览器，而是一页「账号 + 待办」：
 * 未登录时只有一张说明卡和一个登录入口；已登录时显示会话状态、已同步的待办与退出按钮。
 * 真正的网页登录仍然走 [WebLoginScreen]（智慧树是 CAS 单点，票据只能在浏览器里换出来），
 * 但用户平时看到的是这一页，不需要面对一个裸 WebView。
 */
@Composable
fun ZhihuishuScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens

    // 每次进入重算一次：Cookie 可能在别处被清掉。
    var loggedIn by rememberSaveable { mutableStateOf(hasZhsSession()) }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }

    // 浏览模式直接复用通用网页登录页，它自带「读取待办 / 退出登录」。
    if (browsing) {
        WebLoginScreen(
            vm = vm,
            kind = WebLoginKind.ZHIHUISHU,
            onBack = {
                browsing = false
                loggedIn = hasZhsSession()
            },
        )
        return
    }

    val zhsAssignments = remember(vm.data.assignments) {
        vm.data.assignments.filter { it.id.startsWith("zhs") }
    }
    val pending = remember(zhsAssignments) { zhsAssignments.count { !it.submitted } }
    val zhsExams = remember(vm.data.exams) {
        vm.data.exams.filter { it.id.startsWith("zhs") && it.id.endsWith("e") }
    }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        TopBar("智慧树", onBack = onBack) {
            Box(
                Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50))
                    .background(if (loggedIn) p.greenSoft else p.surfaceAlt)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    if (loggedIn) "已登录" else "未登录",
                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = if (loggedIn) p.green else p.textDim,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = t.spacing.page, end = t.spacing.page,
                top = t.spacing.sm, bottom = t.spacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            item(key = "zhs_hero") { ZhihuishuHero() }

            item(key = "zhs_account") {
                ZhihuishuAccountCard(
                    loggedIn = loggedIn,
                    pending = pending,
                    examCount = zhsExams.size,
                    onBrowse = { browsing = true },
                    onLogout = { confirmLogout = true },
                )
            }

            if (zhsAssignments.isNotEmpty()) {
                item(key = "zhs_todo_title") { SectionLabel("已同步的待办") }
                items(zhsAssignments.take(8)) { a -> ZhihuishuTodoRow(a) }
                if (zhsAssignments.size > 8) {
                    item(key = "zhs_todo_more") {
                        Text(
                            "共 ${zhsAssignments.size} 项，其余在学习页的「未交作业」里。",
                            fontSize = 11.5.sp, color = p.textDim,
                        )
                    }
                }
            }

            item(key = "zhs_footer") {
                Text(
                    "智慧树（知到）为第三方服务。登录态保存在本机，可随时退出；课件与学习记录都在智慧树服务器上，退出不影响成绩。",
                    fontSize = t.type.caption, lineHeight = 18.sp, color = p.textDim,
                )
            }
        }
    }

    if (confirmLogout) {
        PtuDialog(
            onDismissRequest = { confirmLogout = false },
            title = "退出智慧树？",
            text = "将清除本机保存的网页登录态，下次进入需要重新登录。已同步到本机的待办不会被删除。",
            confirmLabel = "退出登录",
            onConfirm = {
                confirmLogout = false
                clearZhsSession()
                loggedIn = false
                vm.note("已退出智慧树")
            },
        )
    }
}

/** 顶部说明卡：说清楚这是什么、为什么走网页。 */
@Composable
private fun ZhihuishuHero() {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(t.radii.small)).background(p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.MenuBook, contentDescription = null, tint = p.accent, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(t.spacing.sm))
            Column(Modifier.weight(1f)) {
                Text("智慧树 · 知到", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text)
                Text("在线课程、章节任务与考试", fontSize = 11.5.sp, color = p.textDim)
            }
        }
        Spacer(Modifier.height(t.spacing.sm))
        Text(
            "智慧树用统一身份认证单点登录，登录票据只能在浏览器里换出来，所以这里用官方网页版登录，再把页面上的课程任务读成本机待办。",
            fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
        )
    }
}

/** 账号卡：登录前是入口，登录后是会话状态 + 退出。 */
@Composable
private fun ZhihuishuAccountCard(
    loggedIn: Boolean,
    pending: Int,
    examCount: Int,
    onBrowse: () -> Unit,
    onLogout: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (loggedIn) p.green else p.textDim))
            Spacer(Modifier.width(7.dp))
            Text(
                if (loggedIn) "网页版已登录，会话长期保存" else "还没有登录智慧树",
                fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(t.spacing.xs))
        Text(
            if (loggedIn) {
                "本机已同步 $pending 项未完成作业、$examCount 场考试。进入网页版可刷新，也可以直接看课件。"
            } else {
                "进入官方网页版登录一次即可，之后不用重复登录。会话只存在本机，随时可以退出。"
            },
            fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(t.spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
            OutlinedButton(onClick = onBrowse, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (loggedIn) "进入网页版" else "登录智慧树", fontSize = 13.sp)
            }
            if (loggedIn) {
                TextButton(onClick = onLogout) {
                    Icon(Icons.Outlined.Logout, contentDescription = null, tint = p.danger, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("退出登录", fontSize = 13.sp, color = p.danger)
                }
            }
        }
        if (loggedIn) {
            Spacer(Modifier.height(t.spacing.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = p.green, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    "会话由系统 Cookie 保存，重启应用后仍然有效",
                    fontSize = 11.sp, color = p.textDim,
                )
            }
        }
    }
}

/** 单条待办：标题 + 来源课程 + 状态。 */
@Composable
private fun ZhihuishuTodoRow(a: Assignment) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth().clickable { }, padding = PaddingValues(t.spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(t.radii.small))
                    .background(if (a.submitted) p.greenSoft else p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (a.submitted) Icons.Outlined.CheckCircle else Icons.Outlined.Sync,
                    contentDescription = null,
                    tint = if (a.submitted) p.green else p.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(t.spacing.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    a.title,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.text,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (a.subject.isNotBlank()) {
                    Text(
                        a.subject,
                        fontSize = 11.sp, color = p.textDim,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                if (a.submitted) "已完成" else "待完成",
                fontSize = 11.sp, fontWeight = FontWeight.Medium,
                color = if (a.submitted) p.green else p.accent,
            )
        }
    }
}
