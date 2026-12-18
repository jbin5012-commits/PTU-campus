package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.net.JwParser
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import com.ptu.campus.net.JwClient
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults

/**
 * 正方教务（教学管理信息服务平台）面板：
 *  - 未登录：智慧莆院账号 + 密码 → 自动过滑块 → WebVPN → 教务单点 → 拉课表/考试/实践课
 *  - 已登录：显示同步结果，可刷新、重新同步、退出
 */
@Composable
fun JwScreen(vm: AppViewModel, onBack: () -> Unit, onOpenRooms: () -> Unit = {}, onOpenTimetable: () -> Unit = {}, onOpenGrades: () -> Unit = {}) {
    val p = PtuTheme.palette
    val data = vm.data
    val jw = vm.jw
    var user by remember(data.jwUser) { mutableStateOf(data.jwUser) }
    var pwd by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var showPractice by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("教务系统", onBack = onBack, actions = {
            if (data.jwLoggedIn) {
                IconButton(onClick = { vm.jwSync() }, enabled = !jw.busy) {
                    Icon(Icons.Outlined.Sync, contentDescription = "重新同步", tint = p.text)
                }
            }
        })
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {

            if (!data.jwLoggedIn) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("用智慧莆院账号登录教务", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "莆田学院「教学管理信息服务平台」（正方）在校内网，校外要经 WebVPN。这里会走完整链路：统一身份认证（自动识别滑块拼图）→ WebVPN → 教务单点 → 读取课表与考试。登录后空教室改为向教务实时查询。",
                        fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = user, onValueChange = { user = it }, singleLine = true,
                    label = { Text("学号（智慧莆院账号）", fontSize = 12.sp) }, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pwd, onValueChange = { pwd = it }, singleLine = true,
                    label = { Text("智慧莆院密码", fontSize = 12.sp) }, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { TextButton(onClick = { showPwd = !showPwd }) { Text(if (showPwd) "隐藏" else "显示", fontSize = 11.sp) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { vm.jwLogin(user, pwd) }, enabled = !jw.busy, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text(if (jw.busy) "登录中…" else "登录并同步课表与考试", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }

                if (jw.busy && jw.stage.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(jw.stage, fontSize = 12.sp, color = p.textDim, lineHeight = 17.sp)
                }
                if (jw.error.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    PtuCard(Modifier.fillMaxWidth()) { Text(jw.error, fontSize = 12.sp, color = p.danger, lineHeight = 17.sp) }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "说明：账号与密码只用于向学校统一认证提交，密码用 Android Keystore 加密后保存在本机；滑块验证码先自动识别，识别不通过会自动弹出图片让你手动拖动滑块。",
                    fontSize = 10.sp, color = p.textDim, lineHeight = 15.sp,
                )
            } else {
                PtuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clip(RoundedCornerShape(50)).background(p.greenSoft).padding(horizontal = 8.dp, vertical = 3.dp)) {
                            Text("已登录", fontSize = 11.sp, color = p.green, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(data.jwUser.ifBlank { "教务账号" }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    }
                    Spacer(Modifier.height(8.dp))
                    if (data.jwStudentName.isNotBlank()) InfoLine("姓名", data.jwStudentName)
                    if (data.jwClassInfo.isNotBlank()) InfoLine("班级", data.jwClassInfo)
                    if (data.jwXnm.isNotBlank()) InfoLine("学期", termLabel(data.jwXnm, data.jwXqm))
                    InfoLine("上次同步", if (data.jwLastSync > 0) TimeUtils.cnDateTime(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(data.jwLastSync), java.time.ZoneId.systemDefault())) else "—")
                    val mine = data.courses.count { it.source == AppViewModel.JW_SOURCE }
                    val jwExams = data.exams.count { it.id.startsWith("jw") }
                    InfoLine("已同步", "$mine 个课表条目 · $jwExams 场考试 · ${data.jwPracticeCount} 门实践课")
                }
                if (jw.busy) {
                    Spacer(Modifier.height(10.dp))
                    Text(jw.stage.ifBlank { "同步中…" }, fontSize = 12.sp, color = p.textDim)
                }
                if (jw.error.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    PtuCard(Modifier.fillMaxWidth()) { Text(jw.error, fontSize = 12.sp, color = p.danger, lineHeight = 17.sp) }
                }
                if (jw.hint.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    PtuCard(Modifier.fillMaxWidth()) { Text(jw.hint, fontSize = 11.sp, color = p.amber, lineHeight = 16.sp) }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.jwSync() }, enabled = !jw.busy, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    ) { Text("重新同步", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(onClick = onOpenTimetable, modifier = Modifier.weight(1f)) { Text("查看课表", fontSize = 13.sp, color = p.text) }
                    OutlinedButton(onClick = onOpenRooms, modifier = Modifier.weight(1f)) { Text("空教室", fontSize = 13.sp, color = p.text) }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onOpenGrades, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accentSoft, contentColor = p.accent),
                ) {
                    Text(
                        if (data.grades.isNotEmpty()) "查看成绩 · ${data.grades.size} 门" + (if (data.gradesTerm.isNotBlank()) " · ${data.gradesTerm}" else "") else "查询本学期成绩",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                }

                if (data.jwPracticeNames.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    PtuCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { showPractice = !showPractice }.padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("实践课 / 网络课", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                                Text("无固定节次，不进周课表，仅列出", fontSize = 10.sp, color = p.textDim)
                            }
                            Text("${data.jwPracticeCount} 门", fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                            Icon(if (showPractice) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = p.textDim)
                        }
                        if (showPractice) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                data.jwPracticeNames.forEach { name ->
                                    Text("· $name", fontSize = 12.sp, color = p.text, lineHeight = 20.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                TextButton(onClick = { vm.jwLogout() }) { Text("退出教务登录并移除已同步的课表/考试", fontSize = 12.sp, color = p.danger) }
            }

            Spacer(Modifier.height(16.dp))
            PtuCard(Modifier.fillMaxWidth()) {
                Text("这个账号同步了什么", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(6.dp))
                Text(
                    "· 课表：按周次/星期/节次写入课程表（来源标记「正方教务」），支持单双周与连续周段，散周会被拆成多段。\n" +
                        "· 考试：写入考试安排，自动参与考试提醒与学习页待考统计。\n" +
                        "· 空教室：进入空教室页面时按校区/周次/星期/节次实时向教务查询。\n" +
                        "· 实践课/网络课：没有固定节次的只做清单展示。",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
                )
            }
        }
    }

    // 手动滑块验证码：自动识别失败时弹出
    val ch = vm.captcha
    if (ch != null) {
        ManualCaptchaDialog(ch, onSubmit = { x -> vm.jwSubmitCaptcha(x) }, onCancel = { vm.jwCancelCaptcha() })
    }
}

/** 手动滑块：底图上叠加拼图块，拖动滑杆（或直接拖拼图）对齐缺口后点「确认」。 */
@Composable
private fun ManualCaptchaDialog(ch: JwClient.CaptchaChallenge, onSubmit: (Int) -> Unit, onCancel: () -> Unit) {
    val p = PtuTheme.palette
    var dx by remember(ch.token) { mutableStateOf(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imgW = with(density) { (ch.width * 1.2f).toDp() }
    val imgH = with(density) { (ch.height * 1.2f).toDp() }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = p.surface,
        title = { Text("拖动滑块完成验证", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column {
                Text("自动识别没通过，请把拼图块拖到缺口位置（对齐后点「确认」）。", fontSize = 12.sp, color = p.textDim, lineHeight = 17.sp)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.width(imgW).height(imgH).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE5E7EB))) {
                    Image(bitmap = ch.background.asImageBitmap(), contentDescription = "验证码底图", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                    Image(
                        bitmap = ch.jigsaw.asImageBitmap(), contentDescription = "拼图块", contentScale = ContentScale.FillBounds,
                        modifier = Modifier.offset { IntOffset((dx * 1.2f).toInt(), 0) }.width(with(density) { (ch.jigsaw.width * 1.2f).toDp() }).height(imgH),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Slider(
                    value = dx,
                    onValueChange = { dx = it },
                    valueRange = 0f..ch.maxDx.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent),
                )
                Text("x = ${dx.toInt()} / ${ch.maxDx} px", fontSize = 11.sp, color = p.textDim)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(dx.toInt().coerceIn(0, ch.maxDx)) }) { Text("确认", color = p.accent, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("取消登录", color = p.textDim) } },
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    val p = PtuTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, fontSize = 12.sp, color = p.textDim, modifier = Modifier.width(64.dp))
        Text(value, fontSize = 12.sp, color = p.text, modifier = Modifier.weight(1f))
    }
}

private fun termLabel(xnm: String, xqm: String): String {
    val y = xnm.toIntOrNull() ?: return "$xnm 学年 第$xqm 学期"
    val n = when (xqm) { "3", "1" -> "第1学期"; "12", "2" -> "第2学期"; else -> "第$xqm 学期" }
    return "$y-${y + 1} 学年 $n"
}
