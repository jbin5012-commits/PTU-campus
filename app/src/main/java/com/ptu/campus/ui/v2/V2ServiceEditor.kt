package com.ptu.campus.ui.v2

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 「服务」页的编辑面板：全部服务 2×4 网格（拖拽重排 / 拖出网格即移除）+ 快捷查询（拖拽重排 / 增删）。
 *
 * 交互照 iOS 主屏编辑态：
 * - 按住任意格子拖动即换位，第二行和第一行一样能拖；拖动中的格子浮起跟手，其它格子实时让位；
 * - 把格子拖到网格外（四边各留 34dp 容差，避免贴边手抖误删）松手即移除；
 * - 每格左上角的 ✕ 是「点一下就移除」的无拖拽入口，读屏用户也走这条路。
 *
 * 本面板只持有副本，点「保存」才通过 [V2ServiceEditSheet.onSave] 回传；
 * 顺序 = 网格顺序（前 4 个第一行、后 4 个第二行），不会再被目录顺序重排。
 */
@Composable
internal fun V2ServiceEditSheet(
    pinned: List<String>,
    quick: List<String>,
    onDismiss: () -> Unit,
    onSave: (pinned: List<String>, quick: List<String>) -> Unit,
    initialTab: Int = 0,
) {
    val p = v2Palette()
    // 入口不同、默认页签不同：「全部服务」标题上的编辑从网格进，「快捷查询」标题上的编辑直接进第二页签。
    var tab by remember { mutableStateOf(if (initialTab == 1) 1 else 0) }
    var pinnedIds by remember { mutableStateOf(normalizePinnedIds(pinned)) }
    var quickIds by remember { mutableStateOf(normalizeQuickIds(quick)) }
    val quickCandidates = remember { quickPool() }

    V2DialogSurface(onDismiss = onDismiss, title = "编辑服务") {
        Column(Modifier.fillMaxWidth()) {
            V2Segmented(
                options = listOf("全部服务", "快捷查询"),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .heightIn(max = 428.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (tab == 0) {
                    PinnedTab(
                        ids = pinnedIds,
                        onReplace = { pinnedIds = it },
                        onRemove = { pinnedIds = V2ServicePinning.remove(pinnedIds, it) },
                        onAdd = { id -> pinnedIds = V2ServicePinning.insertAt(pinnedIds, id, pinnedIds.size, SVC_MAX_PINNED) },
                    )
                } else {
                    QuickTab(
                        ids = quickIds,
                        pool = quickCandidates,
                        onReplace = { quickIds = it },
                        onRemove = { quickIds = V2ServicePinning.remove(quickIds, it) },
                        onAdd = { id -> quickIds = V2ServicePinning.insertAt(quickIds, id, quickIds.size, SVC_MAX_QUICK) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                V2PillButtonOutline(
                    "恢复默认",
                    onClick = {
                        if (tab == 0) pinnedIds = defaultPinnedIds() else quickIds = defaultQuickIds()
                    },
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = if (tab == 0) "恢复默认的全部服务八项" else "恢复默认的快捷查询四项"
                    },
                )
                V2PillButton(
                    "保存",
                    onClick = {
                        onSave(
                            normalizePinnedIds(pinnedIds),
                            normalizeQuickIds(quickIds),
                        )
                    },
                    modifier = Modifier.weight(1f).semantics { contentDescription = "保存服务页编辑结果" },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (tab == 0) "已选 ${pinnedIds.size}/$SVC_MAX_PINNED" else "已选 ${quickIds.size}/$SVC_MAX_QUICK",
                fontSize = 12.sp,
                color = p.secondary,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ---------------------------------------------------------------- 全部服务（2×4 网格）

private const val PINNED_COLUMNS = 4

/** 拖出判定：手指离网格外沿超过这么多才算「拖出」，贴着边缘拖不会误删。 */
private val GRID_EXIT_MARGIN: Dp = 34.dp
private val CELL_HEIGHT: Dp = 86.dp
private val CELL_GAP: Dp = 8.dp

@Composable
private fun PinnedTab(
    ids: List<String>,
    onReplace: (List<String>) -> Unit,
    onRemove: (String) -> Unit,
    onAdd: (String) -> Unit,
) {
    val p = v2Palette()
    val services = ids.mapNotNull { V2Catalog.byId(it) }
    val full = ids.size >= SVC_MAX_PINNED

    if (services.isEmpty()) {
        V2EmptyState(
            icon = Icons.Rounded.AddCircleOutline,
            title = "还没有固定服务",
            message = "从下面的「可选入口」里加几项，最多 $SVC_MAX_PINNED 项。",
            actionText = "加回默认八项",
            onAction = { onReplace(defaultPinnedIds()) },
        )
    } else {
        PinnedGrid(services = services, onReplace = onReplace, onRemove = onRemove)
    }

    Spacer(Modifier.height(8.dp))
    Text(
        "长按拖动排序；把图标拖出网格即移除。第二行建议放你最常用的 4 个。",
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = p.secondary,
        modifier = Modifier.padding(horizontal = 2.dp),
    )

    val remaining = V2Catalog.all().filter { it.id !in ids }
    if (remaining.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        V2SectionHeader(
            title = "可选入口",
            plainActionColor = p.tertiary,
            action = if (full) "已满 $SVC_MAX_PINNED 项" else "${remaining.size} 项",
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
        remaining.forEach { svc ->
            V2ListRow(
                title = svc.label,
                subtitle = svc.subtitle,
                onClick = { if (!full) onAdd(svc.id) },
                icon = svc.icon,
                iconColor = if (full) svc.color.copy(alpha = 0.4f) else svc.color,
                trailingText = if (full) "已满" else "添加",
                trailingColor = if (full) p.tertiary else p.accent,
                showChevron = false,
                modifier = Modifier.semantics {
                    contentDescription = if (full) "${svc.label}，网格已满，先移除一项" else "添加 ${svc.label} 到全部服务"
                },
            )
        }
    }
}

/**
 * 两行四列的固定网格（不滚动，所以拖拽只需在一次手指序列里算目标格）。
 *
 * 落位规则：浮动格子跟手，目标格 = 离「手指当前点」最近的格心；
 * 目标不同就立刻 `moveItem`，列表重排后原来那格让位（另一格被挤到手指下面），
 * 于是「第二行拖到第一行」「第一行拖到第二行最后一位」都自然成立。
 */
@Composable
private fun PinnedGrid(
    services: List<V2Service>,
    onReplace: (List<String>) -> Unit,
    onRemove: (String) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    var gridOrigin by remember { mutableStateOf(Offset.Zero) }
    var gridSize by remember { mutableStateOf(IntSize.Zero) }
    var cellWidthPx by remember { mutableStateOf(0f) }
    var cellHeightPx by remember { mutableStateOf(0f) }

    var dragIndex by remember { mutableStateOf(-1) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var grabCenter by remember { mutableStateOf(Offset.Zero) }
    var outside by remember { mutableStateOf(false) }

    val gapPx = with(density) { CELL_GAP.toPx() }
    val exitMarginPx = with(density) { GRID_EXIT_MARGIN.toPx() }
    val strideX = cellWidthPx + gapPx
    val strideY = cellHeightPx + gapPx

    // 拖动过程中每换一次位列表都会变：手势协程不能以列表为 key（会把自己取消掉），
    // 也不能捕获某一帧的列表（会拿着旧顺序算下标）。用 rememberUpdatedState + 一个稳定的
    // 尺寸数组把「最新值」递给协程，协程本身只启动一次。
    val liveIds = rememberUpdatedState(services.map { it.id })
    val metrics = remember { FloatArray(3) }
    metrics[0] = strideX
    metrics[1] = strideY
    metrics[2] = exitMarginPx

    fun centerOf(index: Int): Offset =
        Offset(
            (index % PINNED_COLUMNS) * strideX + cellWidthPx / 2f,
            (index / PINNED_COLUMNS) * strideY + cellHeightPx / 2f,
        )

    fun reset() {
        dragIndex = -1
        dragId = null
        dragOffset = Offset.Zero
        outside = false
    }

    val gestureModifier = Modifier
        .onGloballyPositioned { gridOrigin = it.positionInRoot() }
        .onSizeChanged { gridSize = it }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val sx = metrics[0]
                val sy = metrics[1]
                val ids = liveIds.value
                val local = down.position
                val col = if (sx > 0f) (local.x / sx).toInt() else -1
                val row = if (sy > 0f) (local.y / sy).toInt() else -1
                val idx = if (col in 0 until PINNED_COLUMNS && row >= 0) row * PINNED_COLUMNS + col else -1
                val inCell = idx >= 0 && idx < ids.size &&
                    local.x - col * sx <= cellWidthPx && local.y - row * sy <= cellHeightPx
                if (!inCell) {
                    // 空白处按下：等这一轮手指抬起，避免把点击穿透成拖动。
                    waitForRelease(down)
                    return@awaitEachGesture
                }
                val id = ids[idx]
                val pointerId = down.id
                // 先等长按再进拖动循环：面板外层是 verticalScroll，若这里在按下就消费位移，
                // 父容器永远滚不动；更糟的是「想滚动」的那一滑会被判成拖出网格而删掉一格。
                // 长按成立前把事件留给父容器（不 consume），超时/取消就交给它去滚。
                if (awaitLongPressOrCancellation(pointerId) == null) {
                    waitForRelease(down)
                    return@awaitEachGesture
                }
                dragIndex = idx
                dragId = id
                dragOffset = Offset.Zero
                grabCenter = centerOf(idx)
                outside = false
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)

                // 列宽/行高在首帧之后才拿到：格子还没有尺寸时拖动仍可进行，只是不做换位。
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    if (change == null || !change.pressed) {
                        break
                    }
                    val delta = change.positionChange()
                    dragOffset += delta
                    change.consume()
                    val cx = metrics[0]
                    val cy = metrics[1]
                    if (cx > 0f && cy > 0f) {
                        val curIds = liveIds.value
                        val finger = grabCenter + dragOffset
                        outside = distanceOutside(finger, gridSize, metrics[2]) > 0f
                        val tc = (finger.x / cx).toInt().coerceIn(0, PINNED_COLUMNS - 1)
                        val tr = (finger.y / cy).toInt().coerceAtLeast(0)
                        val target = (tr * PINNED_COLUMNS + tc).coerceIn(0, curIds.lastIndex)
                        val cur = curIds.indexOf(dragId)
                        if (cur >= 0 && target != cur) {
                            val next = V2ServicePinning.moveItem(curIds, cur, target)
                            if (next != curIds) {
                                onReplace(next)
                                dragIndex = target
                                // 换位后浮起格子的基点变成新槽位：仍用旧下标算，每交换一次就整块
                                // 往手指方向多跳一格（看起来直接脱手/像要删除）。
                                grabCenter = centerOf(target)
                                dragOffset = finger - grabCenter
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                }
                if (dragId != null && outside) {
                    onRemove(id)
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                reset()
            }
        }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cellWidth = (maxWidth - CELL_GAP * (PINNED_COLUMNS - 1)) / PINNED_COLUMNS
        // 手势挂在容器上而不是盖一层透明的 Box：格子里的 ✕ 是子节点，先拿到点击；
        // 拖动时由容器消费位移（子节点在同一轮事件里已经处理完自己的点击判定）。
        Column(Modifier.fillMaxWidth().then(gestureModifier)) {
            services.chunked(PINNED_COLUMNS).forEachIndexed { rowIdx, row ->
                if (rowIdx > 0) Spacer(Modifier.height(CELL_GAP))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                    row.forEachIndexed { colIdx, svc ->
                        val slot = rowIdx * PINNED_COLUMNS + colIdx
                        Box(
                            Modifier
                                .width(cellWidth)
                                .height(CELL_HEIGHT)
                                .onSizeChanged {
                                    if (it.width > 0) cellWidthPx = it.width.toFloat()
                                    if (it.height > 0) cellHeightPx = it.height.toFloat()
                                },
                        ) {
                            ServiceCell(
                                svc = svc,
                                slot = slot,
                                lifted = dragId == svc.id && dragIndex >= 0,
                                idle = dragId != null && dragId != svc.id,
                                drag = if (dragId == svc.id) dragOffset else Offset.Zero,
                                removeTarget = dragId == svc.id && outside,
                                onRemove = { onRemove(svc.id) },
                            )
                        }
                    }
                    repeat(PINNED_COLUMNS - row.size) { Spacer(Modifier.width(cellWidth)) }
                }
            }
        }
    }
}

@Composable
private fun ServiceCell(
    svc: V2Service,
    slot: Int,
    lifted: Boolean,
    idle: Boolean,
    drag: Offset,
    removeTarget: Boolean,
    onRemove: () -> Unit,
) {
    val p = v2Palette()
    val scale by animateFloatAsState(if (lifted) 1.08f else 1f, tween(140, easing = FastOutSlowInEasing), label = "cellScale")
    val lift by animateDpAsState(if (lifted) 8.dp else 0.dp, tween(140), label = "cellLift")
    val ring by animateColorAsState(if (removeTarget) p.red else Color.Transparent, tween(120), label = "cellRing")

    Box(
        Modifier
            .fillMaxWidth()
            .height(CELL_HEIGHT)
            .graphicsLayer {
                translationX = drag.x
                translationY = drag.y
                scaleX = scale
                scaleY = scale
                shadowElevation = lift.toPx()
                alpha = if (lifted) 1f else if (idle) 0.86f else 1f
            }
            .clip(RoundedCornerShape(16.dp))
            .background(if (lifted) p.card else Color.Transparent)
            .then(if (removeTarget) Modifier.border(2.dp, ring, RoundedCornerShape(16.dp)) else Modifier)
            .semantics {
                contentDescription = "${svc.label}，第 ${slot + 1} 位，按住拖动可换位"
                stateDescription = if (lifted) "已拎起" else "在网格中"
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            V2IconTile(icon = svc.icon, color = svc.color, size = 50.dp, iconSize = 25.dp, radius = 16.dp)
            Spacer(Modifier.height(5.dp))
            Text(
                svc.label,
                fontSize = 12.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                color = p.text,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(3.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(onClick = onRemove)
                .semantics { contentDescription = "从全部服务移除 ${svc.label}" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
        Text(
            "${slot + 1}",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (removeTarget) p.red else p.tertiary,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 7.dp),
        )
    }
}

// ---------------------------------------------------------------- 快捷查询

private val QUICK_ROW_HEIGHT: Dp = 56.dp
private val QUICK_ROW_GAP: Dp = 4.dp
private val QUICK_EXIT_MARGIN: Dp = 28.dp

@Composable
private fun QuickTab(
    ids: List<String>,
    pool: List<V2Service>,
    onReplace: (List<String>) -> Unit,
    onRemove: (String) -> Unit,
    onAdd: (String) -> Unit,
) {
    val p = v2Palette()
    val byId = remember(pool) { pool.associateBy { it.id } }
    val chosen = ids.mapNotNull { byId[it] }
    val full = ids.size >= SVC_MAX_QUICK

    if (chosen.isEmpty()) {
        V2EmptyState(
            icon = Icons.Rounded.AddCircleOutline,
            title = "快捷查询是空的",
            message = "从下面的候选里选 1-$SVC_MAX_QUICK 项，服务页会按这里的顺序显示。",
            actionText = "恢复默认四项",
            onAction = { onReplace(defaultQuickIds().filter { it in byId }) },
        )
    } else {
        QuickReorderList(services = chosen, onReplace = onReplace, onRemove = onRemove)
    }

    Spacer(Modifier.height(8.dp))
    Text(
        "按住任意一行上下拖动调整顺序；往列表外拖即移除。快捷查询最多 $SVC_MAX_QUICK 项。",
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = p.secondary,
        modifier = Modifier.padding(horizontal = 2.dp),
    )

    val remaining = pool.filter { it.id !in ids }
    if (remaining.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        V2SectionHeader(
            title = "可选入口",
            plainActionColor = p.tertiary,
            action = if (full) "已满 $SVC_MAX_QUICK 项" else "${remaining.size} 项",
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
        remaining.forEach { svc ->
            V2ListRow(
                title = svc.label,
                subtitle = svc.subtitle,
                onClick = { if (!full) onAdd(svc.id) },
                icon = svc.icon,
                iconColor = if (full) svc.color.copy(alpha = 0.4f) else svc.color,
                trailingText = if (full) "已满" else "添加",
                trailingColor = if (full) p.tertiary else p.accent,
                showChevron = false,
                modifier = Modifier.semantics {
                    contentDescription = if (full) "${svc.label}，快捷查询已满" else "添加 ${svc.label} 到快捷查询"
                },
            )
        }
    }
}

/** 竖向拖拽重排：行高固定，目标行 = 手指所在行；拖到列表上下 28dp 之外松手即移除。 */
@Composable
private fun QuickReorderList(
    services: List<V2Service>,
    onReplace: (List<String>) -> Unit,
    onRemove: (String) -> Unit,
) {
    val p = v2Palette()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    var origin by remember { mutableStateOf(Offset.Zero) }
    var listHeight by remember { mutableStateOf(0f) }
    var rowHeight by remember { mutableStateOf(0f) }

    var dragIndex by remember { mutableStateOf(-1) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var grabY by remember { mutableStateOf(0f) }
    var outside by remember { mutableStateOf(false) }
    val gapPx = QUICK_ROW_GAP.value * density.density
    val exitMarginPx = QUICK_EXIT_MARGIN.value * density.density
    // 行高要等首帧量完才有值：用 Compose 的 dp 值兜底，手势在组合期拿到的就是可用的常量，
    // 否则外层的 0f 会被 pointerInput 闭包捕获，拖动永远算出 idx = -1。
    val stridePx = (QUICK_ROW_HEIGHT + QUICK_ROW_GAP).value * density.density
    val stride = if (rowHeight > 0f) rowHeight + gapPx else stridePx

    // 拖动中列表每换一次位都会重组合：把「最新列表」递进协程，手势协程本身只启动一次。
    // 旧写法把 id 列表当 pointerInput 的 key，第一次 onReplace 就把协程取消了，
    // 于是第一行永远停在浮起状态、之后再也拖不动。
    val liveIds = rememberUpdatedState(services.map { it.id })

    val gesture = Modifier
        .onGloballyPositioned { origin = it.positionInRoot() }
        .onSizeChanged { listHeight = it.height.toFloat() }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val local = down.position
                val ids = liveIds.value
                val idx = if (stride > 0f) (local.y / stride).toInt() else -1
                val inRow = idx in ids.indices && local.y - idx * stride <= rowHeight && local.x <= size.width + 8f
                if (!inRow) {
                    waitForRelease(down)
                    return@awaitEachGesture
                }
                val id = ids[idx]
                val pointerId = down.id
                // 同样先等长按：否则外层 verticalScroll 抢不到手势，且滑动会被误判成拖出列表。
                if (awaitLongPressOrCancellation(pointerId) == null) {
                    waitForRelease(down)
                    return@awaitEachGesture
                }
                dragIndex = idx
                dragId = id
                dragOffset = Offset.Zero
                grabY = idx * stride + rowHeight / 2f
                outside = false
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    if (change == null || !change.pressed) break
                    val delta = change.positionChange()
                    dragOffset += delta
                    change.consume()
                    if (stride > 0f) {
                        val curIds = liveIds.value
                        val fingerY = grabY + dragOffset.y
                        outside = fingerY < -exitMarginPx || fingerY > listHeight + exitMarginPx
                        val target = (fingerY / stride).toInt().coerceIn(0, curIds.lastIndex.coerceAtLeast(0))
                        val cur = curIds.indexOf(dragId)
                        if (cur >= 0 && target != cur) {
                            val next = V2ServicePinning.moveItem(curIds, cur, target)
                            if (next != curIds) {
                                onReplace(next)
                                dragIndex = target
                                // 同网格：基点跟着新槽位走，否则每换位一次就整块多跳一行。
                                grabY = target * stride + rowHeight / 2f
                                dragOffset = Offset(0f, fingerY - grabY)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                }
                if (dragId != null && outside) {
                    onRemove(id)
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                dragIndex = -1
                dragId = null
                dragOffset = Offset.Zero
                outside = false
            }
        }

    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().then(gesture)) {
            services.forEachIndexed { i, svc ->
                if (i > 0) Spacer(Modifier.height(QUICK_ROW_GAP))
                val lifted = dragId == svc.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(QUICK_ROW_HEIGHT)
                        .onSizeChanged { if (it.height > 0) rowHeight = it.height.toFloat() }
                        .graphicsLayer {
                            if (lifted) {
                                translationY = dragOffset.y
                                scaleX = 1.02f
                                scaleY = 1.02f
                                shadowElevation = 8.dp.toPx()
                            }
                            alpha = if (dragId != null && !lifted) 0.72f else 1f
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                lifted && outside -> p.red.copy(alpha = 0.12f)
                                lifted -> p.card
                                else -> Color.Transparent
                            },
                        )
                        .padding(horizontal = 6.dp)
                        .semantics {
                            contentDescription = "${svc.label}，快捷查询第 ${i + 1} 位，按住拖动可换位"
                            stateDescription = if (lifted) "已拎起" else "在列表中"
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "${i + 1}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.tertiary,
                        modifier = Modifier.width(14.dp),
                        textAlign = TextAlign.Center,
                    )
                    V2IconTile(icon = svc.icon, color = svc.color, size = 34.dp, iconSize = 19.dp, radius = 10.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            svc.label,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            svc.subtitle,
                            fontSize = 11.5.sp,
                            color = p.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Rounded.DragIndicator, contentDescription = null, tint = p.tertiary, modifier = Modifier.size(20.dp))
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { onRemove(svc.id) }
                            .semantics { contentDescription = "从快捷查询移除 ${svc.label}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = null, tint = p.red, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 手势辅助

/** 点算在网格外多远（负数 = 在网格内 + 容差之内）。 */
private fun distanceOutside(point: Offset, size: IntSize, margin: Float): Float {
    val left = -margin
    val top = -margin
    val right = size.width + margin
    val bottom = size.height + margin
    val dx = maxOf(left - point.x, 0f, point.x - right)
    val dy = maxOf(top - point.y, 0f, point.y - bottom)
    return maxOf(dx, dy)
}

/**
 * 等这一次手指序列结束。
 * 从 `androidx.compose.foundation.gestures` 引 `waitForUpOrCancellation` 会带上实验注解，
 * 所以这里自己等：同一个 pointerId 不再出现或松开即可。
 */
private suspend fun AwaitPointerEventScope.waitForRelease(down: PointerInputChange) {
    val id = down.id
    var pressed = true
    while (pressed) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == id } ?: break
        pressed = change.pressed
    }
}
