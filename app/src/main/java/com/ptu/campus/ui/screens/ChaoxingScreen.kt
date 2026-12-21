package com.ptu.campus.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.TimeUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 学习通真实账号面板：
 *  - 登录：passport2 /api/login（schoolid + 学号/手机号 + 密码），会话 Cookie 落本机。
 *  - 同步：mooc1-api 手机接口拉课程 → 逐课程拉作业 / 考试，写入本地作业与考试库。
 *  - 兜底：学校开验证码时走「网页模式」在官方页面登录，登录态 Cookie 自动导回本客户端。
 */
@Composable
fun ChaoxingScreen(vm: AppViewModel, onBack: () -> Unit, onOpenWeb: () -> Unit) {
    val p = PtuTheme.palette
    val data = vm.data
    val cx = vm.cx
    var fid by rememberSaveable(data.cxFid) { mutableStateOf(data.cxFid) }
    var user by rememberSaveable(data.cxUser) { mutableStateOf(data.cxUser) }
    var pwd by remember { mutableStateOf("") }

    LaunchedEffect(data.chaoxingLoggedIn) {
        if (data.chaoxingLoggedIn && vm.cx.courses.isEmpty()) vm.cxLoadCourses()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar(
            "学习通",
            onBack = onBack,
            actions = {
                IconButton(onClick = onOpenWeb) {
                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = "网页模式", tint = p.textDim)
                }
            },
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "用学习通账号直接登录，同步真实课程列表、作业（待做 / 待批阅 / 已完成）与截止时间；数据实时来自超星服务器。",
                fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
            )

            if (cx.busy) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = p.accent)
                        Spacer(Modifier.width(10.dp))
                        Text(cx.stage.ifBlank { "处理中…" }, fontSize = 13.sp, color = p.text)
                    }
                }
            }
            if (cx.error.isNotBlank()) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("提示", fontSize = 12.sp, color = p.textDim)
                    Spacer(Modifier.height(4.dp))
                    Text(cx.error, fontSize = 13.sp, color = p.danger, lineHeight = 18.sp)
                    if (cx.hint.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(cx.hint, fontSize = 11.sp, color = p.textDim)
                    }
                }
            }

            if (!data.chaoxingLoggedIn) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("登录学习通", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "密码只在本机（AndroidKeyStore AES）加密保存，登录与同步直连超星服务器。",
                        fontSize = 11.sp, color = p.textDim,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = fid,
                        onValueChange = { fid = it },
                        label = { Text("学校 ID（fid）", fontSize = 12.sp) },
                        placeholder = { Text("例 2187", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "不知道 fid？在网页版学习通登录页 URL 里的 schoolid=数字 就是；或先用「网页模式」登录一次。",
                        fontSize = 10.sp, color = p.textDim, lineHeight = 14.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it },
                        label = { Text("学号 / 手机号", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pwd,
                        onValueChange = { pwd = it },
                        label = { Text("学习通密码", fontSize = 12.sp) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { vm.cxLogin(fid, user, pwd) },
                        enabled = !cx.busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    ) { Text("登录并同步", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = onOpenWeb, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Text("网页模式登录（支持验证码 / 扫码）", fontSize = 13.sp)
                    }
                }
            } else {
                PtuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("已登录", fontSize = 12.sp, color = p.green)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                (if (data.cxUser.isNotBlank()) data.cxUser else "学习通账号") +
                                    if (data.cxFid.isNotBlank()) " · fid ${data.cxFid}" else "",
                                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                            )
                        }
                        if (data.cxLastSync > 0L) {
                            Text(
                                "上次同步 " + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(data.cxLastSync)),
                                fontSize = 11.sp, color = p.textDim,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.cxSync() },
                            enabled = !cx.busy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                        ) { Text("同步作业 / 考试", fontSize = 13.sp) }
                        OutlinedButton(onClick = { vm.cxLoadCourses() }, enabled = !cx.busy, shape = RoundedCornerShape(12.dp)) {
                            Text("刷新课程", fontSize = 13.sp)
                        }
                        OutlinedButton(onClick = { vm.cxLogout() }, shape = RoundedCornerShape(12.dp)) {
                            Text("退出登录", fontSize = 13.sp)
                        }
                    }
                    if (cx.hint.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(cx.hint, fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
                    }
                }

                val courses = if (cx.courses.isNotEmpty()) cx.courses else emptyList()
                if (courses.isNotEmpty()) {
                    SectionLabel("学习通课程 · ${courses.size} 门")
                    PtuCard(Modifier.fillMaxWidth()) {
                        courses.take(12).forEachIndexed { i, c ->
                            if (i > 0) Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    c.name.ifBlank { "课程 ${c.courseId}" },
                                    fontSize = 13.sp, color = p.text,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                )
                                Text("courseId ${c.courseId}", fontSize = 10.sp, color = p.textDim)
                            }
                        }
                        if (courses.size > 12) {
                            Spacer(Modifier.height(6.dp))
                            Text("…共 ${courses.size} 门", fontSize = 11.sp, color = p.textDim)
                        }
                    }
                }

                val cxAssignments = data.assignments.filter { it.source == "学习通" }
                if (cxAssignments.isNotEmpty()) {
                    SectionLabel("学习通作业 · ${cxAssignments.size} 项")
                    PtuCard(Modifier.fillMaxWidth()) {
                        cxAssignments
                            .sortedWith(compareBy({ it.submitted }, { it.dueAt }))
                            .take(8)
                            .forEachIndexed { i, a ->
                                if (i > 0) Spacer(Modifier.height(8.dp))
                                Column {
                                    Text(
                                        a.title,
                                        fontSize = 13.sp, color = if (a.submitted) p.textDim else p.text,
                                        maxLines = 1,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        (if (a.submitted) "已提交 · " else "待做 · ") + a.subject + " · " +
                                            if (a.dueAt > 0L) TimeUtils.dueLabel(a.dueAt) else "截止时间未公布",
                                        fontSize = 11.sp, color = p.textDim,
                                    )
                                }
                            }
                        if (cxAssignments.size > 8) Text("…共 ${cxAssignments.size} 项", fontSize = 11.sp, color = p.textDim)
                    }
                }

                Text(
                    "学校若开启了验证码登录，点右上角「网页模式」在官方页面完成登录，会话会自动带回这里，再点同步即可。",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
