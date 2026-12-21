package com.ptu.campus.ui.v2

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.Route

/** V2 五个页签的顺序：今天 / 日程 / 待办 / 服务 / 我的。 */
object V2Tab {
    const val TODAY = 0
    const val SCHEDULE = 1
    const val TODO = 2
    const val SERVICES = 3
    const val ME = 4
    const val COUNT = 5

    val labels = listOf("今天", "日程", "待办", "服务", "我的")
    val icons: List<ImageVector> = listOf(
        Icons.Filled.Home,
        Icons.Filled.CalendarMonth,
        Icons.Filled.FormatListBulleted,
        Icons.Filled.GridView,
        Icons.Filled.Person,
    )
}

/**
 * V2 主壳：页面铺满（含系统栏区域），底部是悬浮的五等分胶囊玻璃底栏。
 * 每页滚动内容自己预留 [V2Metrics.contentClearance] 的底部空间，保证最后一项不被底栏遮住。
 */
@Composable
fun V2Shell(
    tab: Int,
    onSelect: (Int) -> Unit,
    vm: AppViewModel,
    onOpen: (Route) -> Unit,
    savedTabs: SaveableStateHolder,
) {
    val selected = tab.takeIf { it in 0 until V2Tab.COUNT } ?: 0
    Box(Modifier.fillMaxSize()) {
        savedTabs.SaveableStateProvider("v2_tab_$selected") {
            when (selected) {
                V2Tab.TODAY -> V2TodayPage(vm = vm, onOpen = onOpen, onSelectTab = onSelect)
                V2Tab.SCHEDULE -> V2SchedulePage(vm = vm, onOpen = onOpen)
                V2Tab.TODO -> V2TodoPage(vm = vm, onOpen = onOpen)
                V2Tab.SERVICES -> V2ServicesPage(vm = vm, onOpen = onOpen)
                else -> V2MePage(vm = vm, onOpen = onOpen)
            }
        }
        V2TabBar(
            tab = selected,
            onSelect = onSelect,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/**
 * 五等分悬浮胶囊：距左右 20dp、高 66dp、位于系统导航区上方。
 * 参考稿的选中态是「白色胶囊 + 蓝色实心图标与文字」，其余项是深灰实心图标；
 * 底栏本身在浅色下几乎与背景同色，只靠一层极轻的投影与背景分开，不用描边。
 */
@Composable
fun V2TabBar(tab: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = v2Palette()
    val shape = RoundedCornerShape(50)
    val barFill = if (p.dark) Color(0xFF1C1C1E).copy(alpha = 0.94f) else Color(0xFFF7F7F9).copy(alpha = 0.97f)
    val indicatorColor = if (p.dark) Color(0xFF2C2C2E) else Color(0xFFFFFFFF)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = V2Metrics.tabBarMargin, end = V2Metrics.tabBarMargin, bottom = V2Metrics.tabBarBottom),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(V2Metrics.tabBarHeight)
                .shadow(
                    elevation = 14.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.10f),
                    spotColor = Color.Black.copy(alpha = 0.08f),
                )
                .clip(shape)
                .background(barFill)
                .border(1.dp, if (p.dark) Color(0x22FFFFFF) else Color(0x0F000000), shape)
                .padding(horizontal = 6.dp, vertical = 5.dp),
        ) {
            val itemWidth = maxWidth / V2Tab.COUNT
            val indicatorX by animateDpAsState(
                targetValue = itemWidth * tab,
                animationSpec = tween(durationMillis = 150),
                label = "v2_tab_indicator",
            )
            Box(
                modifier = Modifier
                    // 指示器位置随选中项动画：用 lambda 重载，偏移只触发 layer 位移，不触发整层重组与重排。
                    .offset { IntOffset(indicatorX.roundToPx(), 0) }
                    .width(itemWidth)
                    .fillMaxHeight()
                    .padding(horizontal = 2.dp)
                    .clip(RoundedCornerShape(50))
                    .background(indicatorColor),
            )
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                V2Tab.labels.forEachIndexed { i, label ->
                    val sel = i == tab
                    val tint by animateColorAsState(
                        targetValue = if (sel) p.accent else p.secondary,
                        animationSpec = tween(durationMillis = 150),
                        label = "v2_tab_tint_$i",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .selectable(
                                selected = sel,
                                role = Role.Tab,
                                onClick = { onSelect(i) },
                            )
                            .semantics {
                                contentDescription = "$label，底部导航"
                                stateDescription = if (sel) "已选中" else "未选中"
                            }
                            .padding(top = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            V2Tab.icons[i],
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(23.dp),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            label,
                            fontSize = 10.5.sp,
                            lineHeight = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                            color = tint,
                            maxLines = 1,
                            softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
