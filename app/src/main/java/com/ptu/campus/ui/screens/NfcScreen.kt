package com.ptu.campus.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ptu.campus.data.IdentityInfo
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.ErrorState
import com.ptu.campus.ui.LoadingState
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.NfcHardware
import com.ptu.campus.ui.NfcReading
import com.ptu.campus.ui.NfcReader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuSwitch
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.ui.label
import com.ptu.campus.ui.rememberNfcReader
import com.ptu.campus.util.TimeUtils
import java.time.Instant
import java.time.ZoneId

/**
 * NFC 读卡页：
 *  - 顶部 NFC 硬件状态（未开 → 一键去系统设置；无硬件 → 明说）
 *  - 「开始读卡」开关：开启后把手机背面贴到校园卡 / 手环 / 另一台手机的 NFC 标签上
 *  - 读到标签：展示卡片类型、UID、技术列表、是否可写、ATR；把 NDEF 文本 / URI 候选逐条列出
 *  - 每条候选可「写入校园身份码」→ 覆盖 IdentityInfo.campusCode 并记录码源（nfc）与卡片信息
 *  - 非 NDEF 标签（只有 UID 的饭卡 / 门禁卡）：可把 UID 作为身份码写入
 *  - 下方保留「手动录入」入口（读不到卡时的兜底）
 */
@Composable
fun NfcScreen(vm: AppViewModel, onBack: () -> Unit, onOpenIdentity: () -> Unit = {}) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val id = vm.data.identity

    var hw by remember { mutableStateOf(NfcReader.hardware(ctx)) }
    var scanning by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf<NfcReading?>(null) }
    var err by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(emptyList<NfcReading>()) }
    var savedMsg by remember { mutableStateOf("") }

    // 回到前台时刷新硬件状态（用户可能刚去系统设置打开了 NFC）
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) hw = NfcReader.hardware(ctx)
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // 只有 NFC 就绪且用户打开开关时才注册前台读卡
    rememberNfcReader(
        enabled = scanning && hw == NfcHardware.READY,
        onReading = { r ->
            err = ""
            last = r
            savedMsg = ""
            history = (listOf(r) + history).take(10)
        },
        onError = { msg -> err = msg; scanning = false },
    )

    fun applyReading(r: NfcReading, code: String, how: String) {
        vm.setIdentity(
            id.copy(
                campusCode = code,
                loggedIn = true,
                codeUpdatedAt = System.currentTimeMillis(),
                codeSource = "nfc",
                tagType = r.type,
                tagUid = r.uid,
                tagTech = r.tech,
            ),
        )
        savedMsg = "已写入校园身份码（$how）：$code"
        vm.note("校园身份码已从 NFC 更新")
    }

    fun applyPayment(r: NfcReading, code: String) {
        val cur = vm.data.identity
        vm.setIdentity(
            cur.copy(
                paymentCode = code,
                loggedIn = true,
                codeUpdatedAt = System.currentTimeMillis(),
                codeSource = if (cur.codeSource.isBlank()) "nfc" else cur.codeSource,
                tagType = r.type, tagUid = r.uid, tagTech = r.tech,
            ),
        )
        savedMsg = "已写入付款码（NDEF 文本）：$code"
        vm.note("付款码已从 NFC 更新")
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(
            title = "NFC 读卡", eyebrow = "NEAR FIELD COMMUNICATION",
            subtitle = "读取标签并写入本机身份码", onBack = onBack,
            modifier = Modifier.statusBarsPadding(),
        )
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl)) {

            // ---- 硬件状态 ----
            PtuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Nfc, contentDescription = null, tint = p.accent, modifier = Modifier.size(24.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("NFC 状态", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                        Text(
                            hw.label(),
                            fontSize = 12.sp,
                            color = when (hw) { NfcHardware.READY -> p.green; NfcHardware.DISABLED -> p.amber; else -> p.danger },
                        )
                    }
                    when (hw) {
                        NfcHardware.DISABLED -> OutlinedButton(
                            onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                            shape = RoundedCornerShape(10.dp),
                        ) { Text("去开启", fontSize = 12.sp) }
                        NfcHardware.READY -> {
                            PtuSwitch(
                                checked = scanning,
                                onCheckedChange = { scanning = it; if (!it) err = "" },
                            )
                        }
                        else -> {}
                    }
                }
                if (hw == NfcHardware.READY) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (scanning) "正在读卡：把手机背面贴到校园卡 / 手环 / 另一台手机（NFC 标签）上，读到后自动停在下方结果。"
                        else "打开右侧开关开始读卡。读卡只在打开开关且停留在本页时生效，离开页面自动关闭。",
                        fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                    )
                }
            }
            if (err.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                PtuCard(Modifier.fillMaxWidth()) {
                    ErrorState(
                        message = err,
                        onRetry = {
                            err = ""
                            if (hw == NfcHardware.READY) scanning = true
                            else if (hw == NfcHardware.DISABLED) runCatching {
                                ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        retryLabel = if (hw == NfcHardware.DISABLED) "去开启 NFC" else "重新读卡",
                    )
                }
            }

            // ---- 当前已绑定的身份码 ----
            Spacer(Modifier.height(12.dp))
            PtuCard(Modifier.fillMaxWidth(), onClick = onOpenIdentity) {
                Text("当前校园身份码", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (id.campusCode.isBlank()) "还没有绑定。读到 NFC 标签后在这里确认写入。"
                    else "${id.campusCode} · 来源：${sourceLabel(id.codeSource)}" + (if (id.codeUpdatedAt > 0) " · " + fmt(id.codeUpdatedAt) else ""),
                    fontSize = 12.sp, color = if (id.campusCode.isBlank()) p.textDim else p.text, lineHeight = 17.sp,
                )
                if (id.tagUid.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text("卡片：${id.tagType} · UID ${id.tagUid}", fontSize = 11.sp, color = p.textDim, lineHeight = 15.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text("轻触查看身份码页 ›", fontSize = 11.sp, color = p.accent)
            }

            // ---- 本次读卡结果 ----
            if (err.isBlank() && last == null) {
                Spacer(Modifier.height(t.spacing.lg))
                PtuCard(Modifier.fillMaxWidth()) {
                    if (scanning && hw == NfcHardware.READY) {
                        LoadingState("等待靠近 NFC 标签", modifier = Modifier.fillMaxWidth())
                    } else {
                        EmptyState(
                            title = when (hw) {
                                NfcHardware.READY -> "准备读取校园卡或标签"
                                NfcHardware.DISABLED -> "NFC 尚未开启"
                                else -> "当前设备无法读卡"
                            },
                            message = when (hw) {
                                NfcHardware.READY -> "开启读卡后，将卡片或另一台手机贴近手机背面。"
                                NfcHardware.DISABLED -> "前往系统设置开启 NFC，再返回本页。"
                                else -> "仍可在身份码页手动录入官方码值。"
                            },
                            actionLabel = when (hw) {
                                NfcHardware.READY -> "开始读卡"
                                NfcHardware.DISABLED -> "去开启 NFC"
                                else -> "手动录入身份码"
                            },
                            onAction = {
                                when (hw) {
                                    NfcHardware.READY -> scanning = true
                                    NfcHardware.DISABLED -> runCatching {
                                        ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                    else -> onOpenIdentity()
                                }
                            },
                            icon = Icons.Outlined.Nfc,
                        )
                    }
                }
            }
            if (err.isBlank() && last != null) {
                val r = last!!
                Spacer(Modifier.height(12.dp))
                SectionLabel("本次读到")
                PtuCard(Modifier.fillMaxWidth()) {
                    NfcField("卡片类型", r.type.ifBlank { "—" })
                    NfcField("UID", r.uid.ifBlank { "—" })
                    NfcField("技术", r.tech.ifBlank { "—" })
                    NfcField("可写", if (r.writable) "是（未写入任何内容，仅读取）" else "否 / 非 NDEF")
                    if (r.atr.isNotBlank()) NfcField("ATR", r.atr)
                    NfcField("时间", fmt(r.at))
                }
                Spacer(Modifier.height(10.dp))
                if (r.texts.isNotEmpty()) {
                    Text("标签里的 NDEF 文本（选一条写入校园身份码）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(6.dp))
                    r.texts.forEachIndexed { i, t ->
                        PtuCard(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(t, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, lineHeight = 19.sp)
                            Spacer(Modifier.height(6.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { applyReading(r, t, "NDEF 第 ${i + 1} 条") },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = PtuTheme.tokens.spacing.touch),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                                ) { Text("写入校园身份码", fontSize = 12.sp) }
                                OutlinedButton(
                                    onClick = { applyPayment(r, t) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = PtuTheme.tokens.spacing.touch),
                                    shape = RoundedCornerShape(10.dp),
                                ) { Text("写入付款码", fontSize = 12.sp) }
                            }
                        }
                    }
                } else {
                    PtuCard(Modifier.fillMaxWidth()) {
                        Text("这张标签没有 NDEF 文本记录（或是空标签）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.amber)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "校园卡 / 门禁卡常见这种只有 UID 的卡。可以用卡片 UID 作为身份码写入；也可以先在另一台手机 / 可写标签上写好 NDEF 文本，再来读。",
                            fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { applyReading(r, r.uid, "卡片 UID") },
                            enabled = r.uid.isNotBlank(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                        ) { Text("用 UID 作为校园身份码", fontSize = 12.sp) }
                    }
                }
                if (savedMsg.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    PtuCard(Modifier.fillMaxWidth()) { Text(savedMsg, fontSize = 12.sp, color = p.green, lineHeight = 17.sp) }
                }
            }

            // ---- 本次会话读到的其它标签 ----
            if (history.size > 1) {
                Spacer(Modifier.height(12.dp))
                SectionLabel("本次会话读过的标签")
                PtuCard(Modifier.fillMaxWidth()) {
                    history.drop(1).forEach { h ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = t.spacing.touch).clickable { last = h; savedMsg = "" }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${h.type} · ${h.uid}", fontSize = 12.sp, color = p.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(
                                    if (h.texts.isEmpty()) "无 NDEF 文本" else h.texts.joinToString(" | ").take(80),
                                    fontSize = 11.sp, color = p.textDim, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                            Text(fmt(h.at).substringAfter(" "), fontSize = 10.sp, color = p.textDim)
                        }
                    }
                }
            }

            // ---- 说明 ----
            Spacer(Modifier.height(14.dp))
            PtuCard(Modifier.fillMaxWidth()) {
                Text("NFC 在这里做什么", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(6.dp))
                Text(
                    "· 读取校园卡 / 手环 / 手机 NFC 标签里的 NDEF 文本或 URI，把它作为校园身份码保存，身份码页离线生成 Code128 条码与全屏展示。\n" +
                        "· 只读取，不向标签写入任何内容；ReaderMode 仅在本页打开开关时生效。\n" +
                        "· 读不到文本的卡片（只有 UID）可以把 UID 当码值；饭卡余额、门禁权限等卡片扇区数据不在本页读取。\n" +
                        "· 付款码也可以从 NFC 标签写入（如官方 App 写入的付款码标签）。",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { scanning = false; last = null; history = emptyList(); savedMsg = ""; err = "" }) {
                Text("清空本次读卡记录", fontSize = 12.sp, color = p.textDim)
            }
        }
    }
}

@Composable
private fun NfcField(label: String, value: String) {
    val p = PtuTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, fontSize = 12.sp, color = p.textDim, modifier = Modifier.width(70.dp))
        Text(value, fontSize = 12.sp, color = p.text, modifier = Modifier.weight(1f))
    }
}

private fun sourceLabel(s: String): String = when (s) {
    "nfc" -> "NFC 读卡"
    "manual" -> "手动录入"
    "official" -> "官方渠道"
    "" -> "未记录"
    else -> s
}

private fun fmt(ms: Long): String =
    TimeUtils.cnDateTime(java.time.LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()))
