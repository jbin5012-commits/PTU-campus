package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuSwitch
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.wanxiao.qr.WanxiaoAutoManager
import kotlinx.coroutines.launch

/**
 * 独立账号卡片：用户本人手机号 + 短信验证码建立独立会话，
 * 之后由前台服务按 15 分钟周期同步校园卡并续取本机动态码材料。
 * 只显示脱敏手机号与状态，不展示会话、密钥或原始响应。
 */
@Composable
fun WanxiaoIndependentAccountCard(modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val state by WanxiaoAutoManager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }

    PtuCard(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("独立账号 · 自动续期", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (state.hasAccount) "本人手机号独立会话 · ${state.maskedPhone}" else "本人手机号短信登录 · 不读取官方登录态",
                    fontSize = 11.sp,
                    color = p.textDim,
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(20.dp)).background(p.accentSoft)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text(
                    when {
                        state.busy -> "同步中"
                        !state.hasAccount -> "未登录"
                        state.enabled -> "续期中"
                        else -> "已暂停"
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.accent,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(state.status, fontSize = 12.sp, color = if (state.status.contains("异常") || state.status.contains("失败") || state.status.contains("过期")) p.danger else p.textDim, lineHeight = 18.sp)

        if (state.hasAccount) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动续期", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Text("前台服务每 15 分钟同步一次，失败自动退避重试", fontSize = 10.sp, color = p.textDim, lineHeight = 15.sp)
                }
                PtuSwitch(checked = state.enabled, onCheckedChange = { WanxiaoAutoManager.setAutoRenew(it) })
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { scope.launch { WanxiaoAutoManager.renewNow() } },
                    enabled = !state.busy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent),
                ) { Text(if (state.busy) "同步中…" else "立即同步", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { WanxiaoAutoManager.logout() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("退出并擦除", fontSize = 12.sp, color = p.danger) }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "会话用 Android Keystore 加密保存在应用私有目录（不随备份导出），动态码密钥只在内存中；退出会同时清掉本机材料。",
                fontSize = 10.sp,
                color = p.textDim,
                lineHeight = 15.sp,
            )
        } else {
            Spacer(Modifier.height(10.dp))
            if (!expanded) {
                Button(
                    onClick = { expanded = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent),
                ) { Text("用本人手机号独立登录", fontSize = 13.sp) }
            } else {
                PtuTextField(
                    value = phone,
                    onValueChange = { phone = it.filter { c -> c.isDigit() }.take(11) },
                    label = "本人手机号",
                    placeholder = "11 位手机号",
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PtuTextField(
                        value = code,
                        onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
                        label = "短信验证码",
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { scope.launch { WanxiaoAutoManager.sendSms(phone) } },
                        enabled = !state.busy && phone.length == 11,
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("获取验证码", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        scope.launch {
                            WanxiaoAutoManager.login(phone, code)
                            code = ""
                        }
                    },
                    enabled = !state.busy && phone.length == 11 && code.length >= 4,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent),
                ) { Text(if (state.busy) "正在登录…" else "登录并获取本机材料", fontSize = 13.sp) }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { expanded = false }, modifier = Modifier.fillMaxWidth()) {
                    Text("收起", fontSize = 11.sp, color = p.textDim)
                }
                Text(
                    "登录只用于本人账号：发送验证码会给本人手机发短信；会话仅保存在本机加密目录，可随时退出擦除。",
                    fontSize = 10.sp,
                    color = p.textDim,
                    lineHeight = 15.sp,
                )
            }
        }
    }
}
