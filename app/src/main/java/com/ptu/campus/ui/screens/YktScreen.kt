package com.ptu.campus.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.net.YktClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar

/**
 * 一卡通面板：余额卡 + 近期消费流水 + 官方 App 充值入口。
 * 余额与流水来自完美校园 YKT H5 接口（只读）；充值官方仅支持 App 内完成，本页呼起官方 App。
 */
@Composable
fun YktScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val data = vm.data
    val ctx = LocalContext.current
    val card = data.ykt.card
    val trades = data.ykt.trades
    var showAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("一卡通", onBack = onBack)

        if (!data.wanxiaoAuth.isValid) {
            PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("先登录完美校园", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(8.dp))
                Text("一卡通余额与消费流水通过完美校园登录态读取，登录后点下方按钮即可拉取。", fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp)
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onBack, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text("去登录完美校园", fontSize = 13.sp) }
            }
            return@Column
        }

        if (vm.yktBusy) {
            PtuCard(Modifier.fillMaxWidth().padding(16.dp)) { Text("正在拉取一卡通数据…", fontSize = 14.sp, color = p.textDim) }
        }
        if (vm.yktError.isNotBlank()) {
            PtuCard(Modifier.fillMaxWidth().padding(16.dp)) { Text(vm.yktError, fontSize = 13.sp, color = p.danger, lineHeight = 18.sp) }
        }

        // 余额卡
        PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("卡内余额", fontSize = 12.sp, color = p.textDim)
                    Spacer(Modifier.height(2.dp))
                    Text("¥${"%.2f".format(card.total)}", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = p.accent)
                    if (card.mainFare > 0 || card.subsidyFare > 0) {
                        Spacer(Modifier.height(2.dp))
                        Text("主账户 ¥${"%.2f".format(card.mainFare)} · 补贴 ¥${"%.2f".format(card.subsidyFare)}", fontSize = 11.sp, color = p.textDim)
                    }
                    if (card.holder.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text("持卡人：${card.holder}", fontSize = 11.sp, color = p.textDim)
                    }
                    if (data.ykt.updatedAt > 0L) {
                        Spacer(Modifier.height(2.dp))
                        Text("更新于 ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA).format(java.util.Date(data.ykt.updatedAt))}", fontSize = 10.sp, color = p.textDim.copy(alpha = 0.7f))
                    }
                }
                Button(
                    onClick = { vm.yktSync() }, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text(if (vm.yktBusy) "刷新中…" else "刷新", fontSize = 13.sp) }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { openYktApp(ctx, "chargeMoney") },
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f),
                ) { Text("充值（官方 App）", fontSize = 13.sp) }
                OutlinedButton(
                    onClick = { vm.yktSync() },
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f),
                ) { Text("刷新余额", fontSize = 13.sp) }
            }
            Spacer(Modifier.height(4.dp))
            Text("充值由完美校园官方 App 收银台完成，本应用不代收、不触碰资金。", fontSize = 10.sp, color = p.textDim.copy(alpha = 0.8f))
        }

        Spacer(Modifier.height(12.dp))

        // 消费流水
        PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("消费流水（近 ${trades.size} 笔）", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
                if (trades.size > 20) {
                    TextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "收起" else "展开全部", color = p.accent, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            val shown = if (showAll) trades else trades.take(20)
            if (shown.isEmpty()) {
                Text("暂无消费记录，点「刷新余额」拉取近期流水", fontSize = 12.sp, color = p.textDim)
            } else {
                shown.forEachIndexed { idx, t ->
                    if (idx > 0) Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.name.ifBlank { "一卡通交易" }, fontSize = 13.sp, color = p.text, maxLines = 1)
                            Spacer(Modifier.height(2.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(t.time.ifBlank { "—" }, fontSize = 11.sp, color = p.textDim)
                                if (t.channel.isNotBlank()) Text("· ${t.channel}", fontSize = 11.sp, color = p.textDim)
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                (if (t.income) "+" else "-") + "¥${"%.2f".format(t.amount)}",
                                fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                color = if (t.income) p.green else p.text,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("数据来源：完美校园 YKT H5 接口 · 仅读取余额与流水，不写入账户", fontSize = 10.sp, color = p.textDim, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** 呼起完美校园官方 App 的指定页面（深链）；未安装则提示。 */
private fun openYktApp(ctx: Context, page: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("wanxiao://17wanxiao.com?page=$page")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { ctx.startActivity(intent) }.onFailure {
        vmPrompt(ctx, "未检测到完美校园 App，请先在应用商店安装")
    }
}

private fun vmPrompt(ctx: Context, text: String) {
    // 无 ViewModel 上下文时用 Toast 兜底
    android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).show()
}
