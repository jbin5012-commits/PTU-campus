package com.ptu.campus.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.wanxiao.WanxiaoDestination
import com.ptu.campus.wanxiao.WanxiaoLauncher

/** 一卡通：官方服务直达 + 最近一次同步的只读缓存；不伪造加载或错误状态。 */
@Composable
fun YktScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    val data = vm.data
    val card = data.ykt.card
    val trades = data.ykt.trades
    var showAll by remember { mutableStateOf(false) }
    val hasCache = card.total > 0.0 || trades.isNotEmpty()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(
            title = "一卡通",
            eyebrow = "CAMPUS CARD",
            subtitle = "余额与消费流水的本机只读缓存",
            onBack = onBack,
            modifier = Modifier.statusBarsPadding(),
        )
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl)) {
            DemoNote("充值、校园码与绑卡由完美校园官方 App 提供；本页不登录、不代收、不触碰资金。")
            Spacer(Modifier.height(t.spacing.lg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                Button(
                    onClick = { WanxiaoLauncher.open(ctx, WanxiaoDestination.RECHARGE) },
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                ) { Text("去充值", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                OutlinedButton(
                    onClick = { WanxiaoLauncher.open(ctx, WanxiaoDestination.CAMPUS_CODE) },
                    modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                ) { Text("校园码", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Spacer(Modifier.height(t.spacing.xl))

            if (!hasCache) {
                PtuCard(Modifier.fillMaxWidth()) {
                    EmptyState(
                        title = "还没有本地缓存",
                        message = "余额与流水来自最近一次同步。可前往官方 App 查看实时账户信息。",
                        actionLabel = "打开官方一卡通",
                        onAction = { WanxiaoLauncher.open(ctx, WanxiaoDestination.RECHARGE) },
                        icon = Icons.Outlined.AccountBalanceWallet,
                    )
                }
            } else {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("卡内余额 · 缓存", fontSize = t.type.caption, color = p.textDim)
                    Spacer(Modifier.height(t.spacing.xs))
                    Text("¥${"%.2f".format(card.total)}", fontSize = t.type.display, fontWeight = FontWeight.Bold, color = p.accent)
                    if (card.mainFare > 0 || card.subsidyFare > 0) {
                        Text("主账户 ¥${"%.2f".format(card.mainFare)} · 补贴 ¥${"%.2f".format(card.subsidyFare)}", fontSize = t.type.caption, color = p.textDim)
                    }
                    if (card.holder.isNotBlank()) Text("持卡人 ${card.holder}", fontSize = t.type.caption, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (data.ykt.updatedAt > 0L) {
                        val updated = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(data.ykt.updatedAt))
                        Text("更新于 $updated", fontSize = t.type.caption, color = p.textDim)
                    }
                }
                if (trades.isNotEmpty()) {
                    Spacer(Modifier.height(t.spacing.lg))
                    PtuCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("消费流水", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
                            Text("${trades.size} 笔", fontSize = t.type.caption, color = p.textDim)
                        }
                        if (trades.size > 20) {
                            TextButton(onClick = { showAll = !showAll }, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                                Text(if (showAll) "收起" else "展开全部", color = p.accent)
                            }
                        }
                        val shown = if (showAll) trades else trades.take(20)
                        shown.forEach { trade ->
                            Row(Modifier.fillMaxWidth().padding(vertical = t.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(end = t.spacing.sm)) {
                                    Text(trade.name.ifBlank { "一卡通交易" }, fontSize = t.type.body, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOf(trade.time.ifBlank { "时间未记录" }, trade.channel).filter { it.isNotBlank() }.joinToString(" · "),
                                        fontSize = t.type.caption, color = p.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    (if (trade.income) "+" else "-") + "¥${"%.2f".format(trade.amount)}",
                                    fontSize = t.type.body, fontWeight = FontWeight.Bold, color = if (trade.income) p.green else p.text,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(t.spacing.lg))
            Text("数据来源：最近一次完美校园同步 · 只读展示，本应用不写入账户、不代收", fontSize = t.type.caption, color = p.textDim, lineHeight = t.type.caption * 1.5)
        }
    }
}
