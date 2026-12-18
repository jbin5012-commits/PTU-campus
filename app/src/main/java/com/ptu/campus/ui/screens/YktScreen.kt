package com.ptu.campus.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import com.ptu.campus.wanxiao.WanxiaoDestination
import com.ptu.campus.wanxiao.WanxiaoLauncher

/**
 * 一卡通：纯跳转页 + 最近一次同步的只读展示。
 * 充值、校园码、绑卡全部交给完美校园官方 App，本页不登录、不代收、不触碰资金。
 */
@Composable
fun YktScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val data = vm.data
    val card = data.ykt.card
    val trades = data.ykt.trades
    var showAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("一卡通", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            DemoNote("一卡通的充值、校园码与绑卡由完美校园官方 App 提供，本页只做一键跳转；下方余额与流水为最近一次同步的只读缓存。")
            Spacer(Modifier.height(12.dp))

            PtuCard(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { WanxiaoLauncher.open(ctx, WanxiaoDestination.RECHARGE) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                        modifier = Modifier.weight(1f),
                    ) { Text("去充值", fontSize = 13.sp) }
                    OutlinedButton(
                        onClick = { WanxiaoLauncher.open(ctx, WanxiaoDestination.CAMPUS_CODE) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text("校园码", fontSize = 13.sp) }
                }
            }

            if (card.total <= 0.0 && trades.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("还没有本地缓存", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "余额与流水需要完美校园登录态才能拉取；本页不再提供登录入口，用上面的按钮进官方 App 查看实时数据即可。",
                        fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                    )
                }
            } else {
                Spacer(Modifier.height(12.dp))
                PtuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("卡内余额（缓存）", fontSize = 12.sp, color = p.textDim)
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
                                Text("更新于 ${java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(data.ykt.updatedAt))}", fontSize = 10.sp, color = p.textDim.copy(alpha = 0.7f))
                            }
                        }
                    }
                }

                if (trades.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    PtuCard(Modifier.fillMaxWidth()) {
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
            Text(
                "数据来源：最近一次完美校园同步的本地缓存 · 只读展示，本应用不写入账户、不代收",
                fontSize = 10.sp, color = p.textDim, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
