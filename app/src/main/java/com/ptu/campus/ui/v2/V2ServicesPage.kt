package com.ptu.campus.ui.v2

import android.content.Context
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.R
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.UserAvatar

private const val V2_PREFS = "ptu_v2_prefs"
private const val KEY_PINNED = "pinned_services"
private const val MAX_PINNED = 8

private fun loadPinned(ctx: Context): List<String> {
    val raw = ctx.getSharedPreferences(V2_PREFS, Context.MODE_PRIVATE).getString(KEY_PINNED, null)
        ?: return V2Catalog.primary.map { it.id }
    val ids = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val known = ids.mapNotNull { V2Catalog.byId(it) }.distinctBy { it.id }
    // 悠洗是后加的入口：盘上还有胖乖那一格、且从没有悠洗时，用悠洗顶替胖乖（胖乖仍在更多服务里）。
    // 不比对整串默认值——旧版存的是 perfectcampus / campusnet，与早期默认串的大小写和 id 并不一致，
    // 比对整串会让老用户的网格永远停在胖乖那一格。
    val ids2 = known.map { it.id }
    val migrated = if ("pangguai" in ids2 && "youxi" !in ids2) {
        ids2.map { if (it == "pangguai") "youxi" else it }
    } else {
        ids2
    }
    // 参考稿「全部服务」是两行四列：多出来的入口退回「··· → 更多服务」，
    // 但保留用户已选的先后顺序，编辑对话框里重新勾选就会被读回。
    return migrated.take(MAX_PINNED).ifEmpty { V2Catalog.primary.map { it.id } }
}

private fun savePinned(ctx: Context, ids: List<String>) {
    ctx.getSharedPreferences(V2_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_PINNED, ids.joinToString(",")).apply()
}

/**
 * 服务（V2）：深色身份卡（真实昵称 / 脱敏学号，点眼睛切换）+ 身份码 / 付款码两个玻璃按钮；
 * 全部服务四列网格（默认 8 项，可编辑，持久化）；快捷查询三行；右上「更多」列出其余全部入口；
 * 搜索覆盖全部服务。身份卡上的昵称 / 学号为空时如实显示占位，不写死示例数据。
 */
@Composable
fun V2ServicesPage(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = v2Palette()
    val ctx = LocalContext.current
    val data = vm.data
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var moreOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var reveal by rememberSaveable { mutableStateOf(false) }
    var pinnedIds by remember { mutableStateOf(loadPinned(ctx)) }
    val pinned = pinnedIds.mapNotNull { V2Catalog.byId(it) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(
            start = V2Metrics.hMargin,
            end = V2Metrics.hMargin,
            top = 4.dp,
            bottom = V2Metrics.contentClearance + navBottom,
        ),
    ) {
        item(key = "svc_header") {
            // 参考稿：两个圆形气泡先占一行、贴右；「服务」大标题单独一行在它们下面。
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                V2IconButton(Icons.Rounded.Search, if (searchOpen) "关闭服务搜索" else "搜索服务", onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) query = ""
                })
                Spacer(Modifier.width(2.dp))
                V2IconButton(Icons.Rounded.MoreHoriz, "更多服务", onClick = { moreOpen = true })
            }
            Text(
                "服务",
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Bold,
                color = p.text,
                modifier = Modifier.padding(bottom = 14.dp),
            )
        }

        if (searchOpen) {
            item(key = "svc_search") {
                Column(Modifier.padding(bottom = 12.dp)) {
                    V2SearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索全部服务，例如 空教室、快递、成绩",
                    )
                }
            }
        }

        if (searchOpen) {
            item(key = "svc_search_list") {
                val results = if (query.isBlank()) V2Catalog.all() else V2Catalog.search(query)
                Column {
                    Text(
                        if (query.isBlank()) "全部服务 · ${results.size} 项" else "找到 ${results.size} 项服务",
                        fontSize = V2Metrics.captionSp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.secondary,
                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                    )
                    if (results.isEmpty()) {
                        V2Card {
                            V2EmptyState(
                                icon = Icons.Rounded.Search,
                                title = "没有找到「${query.trim()}」",
                                message = "试试「图书馆」「空教室」「快递」「成绩」「同步」等关键词。",
                            )
                        }
                    } else {
                        V2Card(padding = PaddingValues(vertical = 2.dp)) {
                            results.forEachIndexed { i, svc ->
                                if (i > 0) V2RowDivider()
                                V2ListRow(
                                    title = svc.label,
                                    subtitle = svc.subtitle,
                                    icon = svc.icon,
                                    iconColor = svc.color,
                                    onClick = { onOpen(svc.route) },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            item(key = "svc_identity_card") {
                IdentityCard(
                    nickname = data.nickname,
                    studentNo = data.identity.studentNo.ifBlank { data.identity.tagUid },
                    avatarUri = data.avatarUri,
                    campus = data.campus,
                    reveal = reveal,
                    onToggleReveal = { reveal = !reveal },
                    onIdentity = { onOpen(Route.Identity) },
                    onPayment = { onOpen(Route.Payment) },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            item(key = "svc_all_header") {
                V2SectionHeader(
                    title = "全部服务",
                    action = "编辑",
                    onAction = { editing = true },
                    trailingIcon = false,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            item(key = "svc_grid") {
                Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    pinned.chunked(4).forEachIndexed { rowIdx, row ->
                        if (rowIdx > 0) Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { svc ->
                                ServiceGridItem(svc, Modifier.weight(1f)) { onOpen(svc.route) }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (pinned.isEmpty()) {
                        V2Card {
                            V2EmptyState(
                                icon = Icons.Rounded.AddCircleOutline,
                                title = "还没有固定服务",
                                message = "点右上角「编辑」选择常用服务，或点「···」查看全部入口。",
                                actionText = "编辑全部服务",
                                onAction = { editing = true },
                            )
                        }
                    }
                }
            }
            item(key = "svc_quick") {
                Column(Modifier.padding(top = 4.dp)) {
                    V2SectionHeader(title = "快捷查询", modifier = Modifier.padding(bottom = 6.dp))
                    V2Card(padding = PaddingValues(vertical = 2.dp)) {
                        V2Catalog.quick.forEachIndexed { i, svc ->
                            if (i > 0) V2RowDivider()
                            V2ListRow(
                                title = svc.label,
                                subtitle = svc.subtitle,
                                icon = svc.icon,
                                iconColor = svc.color,
                                onClick = { onOpen(svc.route) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (moreOpen) {
        V2DialogSurface(onDismiss = { moreOpen = false }, title = "更多服务") {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("常用入口之外的其它功能，全部保留在这里。", fontSize = 12.sp, color = p.secondary, modifier = Modifier.padding(bottom = 6.dp))
                V2Catalog.more.forEach { svc ->
                    V2ListRow(
                        title = svc.label,
                        subtitle = svc.subtitle,
                        icon = svc.icon,
                        iconColor = svc.color,
                        onClick = { moreOpen = false; onOpen(svc.route) },
                    )
                }
                Spacer(Modifier.height(6.dp))
                V2PillButtonOutline("关闭", onClick = { moreOpen = false }, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    if (editing) {
        PinnedServicesDialog(
            current = pinnedIds,
            onDismiss = { editing = false },
            onSave = { ids ->
                pinnedIds = ids
                savePinned(ctx, ids)
                editing = false
            },
        )
    }
}

@Composable
private fun IdentityCard(
    nickname: String,
    studentNo: String,
    avatarUri: String,
    campus: String,
    reveal: Boolean,
    onToggleReveal: () -> Unit,
    onIdentity: () -> Unit,
    onPayment: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 与 iOS 参考稿一致的版式：更薄的卡面、头像与昵称同一行、学号在下方、两枚胶囊在卡底。
    val masked = remember(studentNo) {
        when {
            studentNo.isBlank() -> "学号未绑定"
            studentNo.length >= 8 -> "${studentNo.take(4)} ···· ${studentNo.takeLast(4)}"
            studentNo.length >= 5 -> "${studentNo.take(2)} ···· ${studentNo.takeLast(2)}"
            else -> "···· $studentNo"
        }
    }
    val shown = if (reveal) studentNo.ifBlank { "学号未绑定" } else masked
    Column(modifier.fillMaxWidth()) {
    // 参考稿：卡面约 2.4:1，深蓝波浪；卡内只有「身份卡 + 二维码角标」、昵称与学号，
    // 两枚胶囊是独立的白色卡片，浮在深色卡下方而不是压在卡内。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(390f / 162f)
            .clip(RoundedCornerShape(22.dp)),
    ) {
        Image(
            painter = painterResource(R.drawable.card_wave),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        // 左上压暗渐变，保证白色文字在波浪图上可读；右下保持原图的高光。
        Box(
            Modifier.matchParentSize().background(
                Brush.linearGradient(
                    0f to Color(0xE6050F24),
                    0.62f to Color(0x8A050F24),
                    1f to Color(0x14050F24),
                ),
            ),
        )
        Column(Modifier.matchParentSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Badge, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("身份卡", fontSize = 14.sp, color = Color.White, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                Spacer(Modifier.weight(1f))
                // 参考稿右上角是二维码角标（点击进身份码），校区不再压在卡面上。
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable(onClick = onIdentity)
                        .semantics { contentDescription = if (campus.isBlank()) "校园身份码" else "校园身份码，${campus}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                nickname.ifBlank { "同学" },
                fontSize = 24.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    shown,
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.85f),
                    letterSpacing = 1.2.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleReveal)
                        .semantics { contentDescription = if (reveal) "隐藏学号" else "显示完整学号" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
        Spacer(Modifier.height(10.dp))
        // 参考稿两枚胶囊是独立白卡：左「校园身份码」、右「付款二维码」。
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CardPillButton("校园身份码", Icons.Rounded.QrCode2, onClick = onIdentity, modifier = Modifier.weight(1f))
            CardPillButton("付款二维码", Icons.Rounded.QrCode2, onClick = onPayment, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CardPillButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = v2Palette()
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .heightIn(min = 46.dp)
            .clip(shape)
            .background(p.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = p.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1)
    }
}

@Composable
private fun ServiceGridItem(svc: V2Service, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = v2Palette()
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 参考稿：44dp 圆角方块的彩色底 + 白色符号，标签 12.5sp 深色居中。
        V2IconTile(icon = svc.icon, color = svc.color, size = 46.dp, iconSize = 24.dp, radius = 14.dp)
        Spacer(Modifier.height(7.dp))
        Text(
            svc.label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Normal,
            color = p.text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PinnedServicesDialog(
    current: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val p = v2Palette()
    var selected by remember { mutableStateOf(current.toSet()) }
    V2DialogSurface(onDismiss = onDismiss, title = "编辑全部服务") {
        Column {
            Text(
                "勾选要固定在服务页网格里的入口，最多 $MAX_PINNED 项（已选 ${selected.size} 项）。其余入口仍可从「···」更多服务与搜索进入。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = p.secondary,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                V2Catalog.all().forEach { svc ->
                    val on = svc.id in selected
                    val full = !on && selected.size >= MAX_PINNED
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (full) {
                                    Modifier
                                } else {
                                    Modifier.clickable { selected = if (on) selected - svc.id else selected + svc.id }
                                },
                            )
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        V2IconTile(icon = svc.icon, color = svc.color, size = 32.dp, iconSize = 18.dp, radius = 9.dp)
                        Text(
                            svc.label,
                            fontSize = 15.sp,
                            color = if (full && !on) p.tertiary else p.text,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            if (on) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                            contentDescription = if (on) "已固定" else "未固定",
                            tint = if (on) p.accent else p.tertiary.copy(alpha = if (full) 0.4f else 1f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                V2PillButtonOutline("恢复默认", onClick = { selected = V2Catalog.primary.map { it.id }.toSet() }, modifier = Modifier.weight(1f))
                V2PillButton(
                    "保存",
                    onClick = { onSave(V2Catalog.all().map { it.id }.filter { it in selected }.take(MAX_PINNED)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
