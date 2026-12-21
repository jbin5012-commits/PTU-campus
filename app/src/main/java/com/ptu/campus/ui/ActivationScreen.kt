package com.ptu.campus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.ptu.campus.data.Activation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 激活码门禁页（v1.7.0）。
 *
 * 显示条件由 [AppViewModel.activationRequired] 决定：本地没有记录、或本地记录已到有效期。
 * 是否有效一律以服务器返回为准，这里只负责输入与展示。
 */
@Composable
fun ActivationGate(vm: AppViewModel) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val expired = vm.activationRecord != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.bg, p.surfaceAlt))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = t.spacing.page, vertical = t.spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(t.spacing.lg),
        ) {
            Spacer(Modifier.height(t.spacing.xxl))
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(p.accentSoft, androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Key, contentDescription = null, tint = p.accent, modifier = Modifier.size(28.dp))
            }
            Text(
                text = "激活 PTU Campus",
                fontSize = t.type.title,
                fontWeight = FontWeight.SemiBold,
                color = p.text,
            )
            Text(
                text = if (expired) {
                    "上一个激活码已到期。输入新的激活码即可继续使用，数据都还在本机。"
                } else {
                    "输入活动发放的激活码开始使用。激活码只用于校验有效期，不会上传任何个人数据。"
                },
                fontSize = t.type.body,
                color = p.textDim,
            )
            Spacer(Modifier.height(t.spacing.sm))
            ActivationForm(vm)
            Spacer(Modifier.height(t.spacing.sm))
            Text(
                text = "激活后离线也能用；联网时后台会静默复核一次有效期。" +
                    "如果服务器暂时连不上，会先按本地有效期放行，不会让你卡在转圈里。",
                fontSize = t.type.caption,
                color = p.textDim,
            )
        }
    }
}

/** 「我的」里的激活状态卡片：显示有效期、更换激活码入口。 */
@Composable
fun ActivationCard(vm: AppViewModel) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var showSheet by remember { mutableStateOf(false) }
    val record = vm.activationRecord

    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        PtuListRow(
            title = "激活状态",
            subtitle = activationStatusText(record),
            leadingIcon = Icons.Outlined.Key,
            onClick = { showSheet = true },
          )
    }
    if (showSheet) {
        Dialog(onDismissRequest = { if (!vm.activationBusy) showSheet = false }) {
            Surface(
                shape = RoundedCornerShape(t.radii.sheet),
                color = p.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(t.spacing.page),
                    verticalArrangement = Arrangement.spacedBy(t.spacing.md),
                ) {
                    Text("更换激活码", fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text)
                    Text(activationStatusText(record), fontSize = t.type.caption, color = p.textDim)
                    ActivationForm(vm) { showSheet = false }
                    TextButton(
                        onClick = { showSheet = false },
                        modifier = Modifier.heightIn(min = t.spacing.touch).fillMaxWidth(),
                    ) { Text("关闭", color = p.textDim) }
                }
            }
        }
    }
}

/** 输入框 + 提交按钮 + 结果提示；成功时回调 [onSuccess]。 */
@Composable
private fun ActivationForm(vm: AppViewModel, onSuccess: () -> Unit = {}) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var input by remember { mutableStateOf("") }
    val busy = vm.activationBusy

    Column(verticalArrangement = Arrangement.spacedBy(t.spacing.md)) {
        PtuTextField(
            value = input,
            onValueChange = { raw ->
                // 只做展示层处理：输入过程中不改写字符（避免自动格式化打断逐字输入/让光标乱跳），
                // 等 16 位都打齐了（或整段粘贴）才补齐横线；发送时仍以用户输入为准，由服务端归一化。
                val compact = raw.uppercase().filter { it.isLetterOrDigit() }.removePrefix("PTU")
                input = if (compact.length == 16) Activation.formatForDisplay(compact) else raw.uppercase()
            },
            label = "激活码",
            placeholder = "PTU-XXXX-XXXX-XXXX-XXXX",
            enabled = !busy,
            isError = vm.activationMessage.isNotEmpty() && !vm.activationMessageOk,
        )
        Button(
            onClick = { vm.submitActivationCode(input) },
            enabled = !busy && input.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = p.onAccent,
                )
                Spacer(Modifier.size(t.spacing.sm))
                Text("校验中…")
            } else {
                Text("激活")
            }
        }
        if (vm.activationMessage.isNotEmpty()) {
            Text(
                text = vm.activationMessage,
                fontSize = t.type.body,
                color = if (vm.activationMessageOk) p.green else p.danger,
                textAlign = TextAlign.Start,
            )
        }
    }
    // 激活成功（门禁从「需要」变为「不需要」）时清空输入、关掉弹窗。
    // 用「上一次是否被拦」判断，而不是直接看当前值：在「我的」里换码时本来就已是激活态，
    // 直接看当前值会让弹窗一打开就被关掉。
    var wasRequired by remember { mutableStateOf(vm.activationRequired) }
    LaunchedEffect(vm.activationRecord) {
        if (wasRequired && !vm.activationRequired) {
            input = ""
            onSuccess()
        }
        wasRequired = vm.activationRequired
    }
}

/** 有效期说明：永久 / 有效期至 x（剩 n 天）/ 未激活 / 已到期。今日校园解锁弹窗也用它。 */
internal fun activationStatusText(record: Activation.Record?): String {
    if (record == null) return "未激活，点击输入激活码"
    val now = System.currentTimeMillis() / 1_000L
    if (!record.activeAt(now)) return "激活码已到期，点击重新激活"
    val expires = record.expiresAtTs ?: return "已激活 · 永久有效"
    val days = record.daysLeft(now) ?: 0
    val date = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(expires * 1_000L))
    return "已激活 · 有效期至 $date（剩 $days 天）"
}
