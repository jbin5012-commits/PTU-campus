package com.ptu.campus.ui.v2

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.PhotoCamera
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
import com.ptu.campus.ui.cardScrimBrush
import com.ptu.campus.ui.rememberImagePicker
import com.ptu.campus.ui.rememberUriImage

// 固定清单的存取与拖拽逻辑在 V2ServicePinning.kt（loadPinnedIds / savePinnedIds /
// loadQuickIds / saveQuickIds），读的是同一个 ptu_v2_prefs 与同一个 pinned_services 键，
// 老用户已排好的顺序不会丢；保存时按用户实际顺序落盘，不再被目录顺序重排。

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
    // 编辑面板打开时默认停在哪个页签：0=全部服务，1=快捷查询。
    var editTab by remember { mutableStateOf(0) }
    var reveal by rememberSaveable { mutableStateOf(false) }
    // 网格与快捷查询的清单都按「用户保存的顺序」渲染，改完立刻重排并落盘。
    var pinnedIds by remember { mutableStateOf(loadPinnedIds(ctx)) }
    var quickIds by remember { mutableStateOf(loadQuickIds(ctx)) }
    // 远程功能开关：关掉的服务在这里统一过滤，服务页网格 / 快捷查询 / 更多服务三处一起隐藏。
    // 读的是 Compose 状态，冷启动网络拉取完成后本页自动重组。
    val remoteConfig = com.ptu.campus.remote.remoteConfig()
    val pinned = pinnedIds.mapNotNull { V2Catalog.byId(it) }
        .filter { com.ptu.campus.remote.RemoteFeatureGate.isVisible(remoteConfig, it) }
    // 快捷查询的候选池含目录外的补充入口，所以用池子按 id 取，而不是只查 V2Catalog.byId。
    val quickPoolIds = remember { quickPool().associateBy { it.id } }
    val quick = quickIds.mapNotNull { quickPoolIds[it] }
        .filter { com.ptu.campus.remote.RemoteFeatureGate.isVisible(remoteConfig, it) }
    // 身份卡换背景：卡面上的小按钮直接打开相册，选完立即回写并提示；恢复默认走同一套 vm 方法。
    val pickIdCard = rememberImagePicker { uri ->
        vm.setIdCardImageUri(uri)
        vm.note("身份卡背景已更新为自定义图片")
    }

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
                val results = (if (query.isBlank()) V2Catalog.all() else V2Catalog.search(query))
                    // 搜索也不能把已经关掉的服务找出来。
                    .filter { com.ptu.campus.remote.RemoteFeatureGate.isVisible(remoteConfig, it) }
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
                    backgroundUri = data.idCardImageUri,
                    scrim = data.idCardScrim,
                    fit = data.idCardFit,
                    onPickBackground = pickIdCard,
                    onResetBackground = {
                        vm.setIdCardImageUri("")
                        vm.note("身份卡背景已恢复默认波浪图")
                    },
                    onToggleReveal = { reveal = !reveal },
                    onIdentity = { onOpen(Route.Identity) },
                    onPayment = { onOpen(Route.Payment) },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            item(key = "svc_all_header") {
                // 校内系统单独一条汇总入口：8 宫格只放 8 项，学校类功能放不进网格，
                // 单列一行保证「教务 / 图书馆 / 校园卡 / 第二课堂」不用翻「更多服务」就能找到。
                V2Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    padding = PaddingValues(vertical = 2.dp),
                ) {
                    V2ListRow(
                        title = V2Catalog.schoolHub.label,
                        subtitle = V2Catalog.schoolHub.subtitle,
                        icon = V2Catalog.schoolHub.icon,
                        iconColor = V2Catalog.schoolHub.color,
                        onClick = { onOpen(V2Catalog.schoolHub.route) },
                    )
                }
                V2SectionHeader(
                    title = "全部服务",
                    action = "编辑",
                    onAction = { editTab = 0; editing = true },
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
                                onAction = { editTab = 0; editing = true },
                            )
                        }
                    }
                }
            }
            item(key = "svc_quick") {
                Column(Modifier.padding(top = 4.dp)) {
                    // 快捷查询也能编辑：入口固定在标题右侧，点开直接停在「快捷查询」页签。
                    V2SectionHeader(
                        title = "快捷查询",
                        action = "编辑",
                        onAction = { editTab = 1; editing = true },
                        trailingIcon = false,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    V2Card(padding = PaddingValues(vertical = 2.dp)) {
                        if (quick.isEmpty()) {
                            V2EmptyState(
                                icon = Icons.Rounded.AddCircleOutline,
                                title = "快捷查询是空的",
                                message = "点标题右侧「编辑」挑几项常查的入口，服务页会按你排的顺序显示。",
                                actionText = "编辑快捷查询",
                                onAction = { editTab = 1; editing = true },
                            )
                        } else {
                            quick.forEachIndexed { i, svc ->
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
    }

    if (moreOpen) {
        V2DialogSurface(onDismiss = { moreOpen = false }, title = "更多服务") {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("常用入口之外的其它功能，全部保留在这里。", fontSize = 12.sp, color = p.secondary, modifier = Modifier.padding(bottom = 6.dp))
                // 同一个开关也管「更多服务」里的重复入口（洗衣房 / 第二课堂 / 志愿汇都在这里再来一次）。
                V2Catalog.more.filter { com.ptu.campus.remote.RemoteFeatureGate.isVisible(remoteConfig, it) }.forEach { svc ->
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
        V2ServiceEditSheet(
            pinned = pinnedIds,
            quick = quickIds,
            initialTab = editTab,
            onDismiss = { editing = false },
            onSave = { p2, q2 ->
                pinnedIds = p2
                quickIds = q2
                savePinnedIds(ctx, p2)
                saveQuickIds(ctx, q2)
                editing = false
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IdentityCard(
    nickname: String,
    studentNo: String,
    @Suppress("UNUSED_PARAMETER") avatarUri: String,
    campus: String,
    reveal: Boolean,
    onPickBackground: () -> Unit,
    onResetBackground: () -> Unit,
    onToggleReveal: () -> Unit,
    onIdentity: () -> Unit,
    onPayment: () -> Unit,
    modifier: Modifier = Modifier,
    backgroundUri: String = "",
    scrim: Float = 0.6f,
    fit: String = "crop",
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
    // 自定义背景图按 720px 采样解码（卡面约 390x162dp，2x 屏足够清晰且省内存）。
    val customBg = rememberUriImage(backgroundUri, 720)
    Column(modifier.fillMaxWidth()) {
    // 参考稿：卡面约 2.4:1，深蓝波浪；卡内只有「身份卡 + 二维码角标」、昵称与学号，
    // 两枚胶囊是独立的白色卡片，浮在深色卡下方而不是压在卡内。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(390f / 162f)
            .clip(RoundedCornerShape(22.dp)),
    ) {
        // 底图：用户自定义图片优先，没有则用内置波浪图。
        if (customBg != null) {
            if (fit == "fit") Box(Modifier.matchParentSize().background(Color(0xFF0B1526)))
            Image(
                bitmap = customBg,
                contentDescription = "身份卡背景",
                contentScale = if (fit == "fit") ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.card_wave),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
        // 左上压暗渐变，保证白色文字在波浪图上可读；右下保持原图的高光。
        // 强度随「身份卡背景」里的压暗滑杆变化，scrim=0 时仍保留极轻挡光。
        Box(
            Modifier.matchParentSize().background(cardScrimBrush(fit, scrim)),
        )
        Column(Modifier.matchParentSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Badge, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("身份卡", fontSize = 14.sp, color = Color.White, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                Spacer(Modifier.weight(1f))
                // 换背景图：半透明圆钮贴在二维码角标左侧；已有自定义图时长按恢复默认波浪图。
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                        .combinedClickable(
                            onClick = onPickBackground,
                            onLongClick = { if (backgroundUri.isNotBlank()) onResetBackground() else onPickBackground() },
                        )
                        .semantics { contentDescription = "更换身份卡背景图" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (backgroundUri.isNotBlank()) Icons.Rounded.PhotoCamera else Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(2.dp))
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
