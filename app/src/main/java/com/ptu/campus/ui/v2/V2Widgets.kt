package com.ptu.campus.ui.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 顶部圆形玻璃图标按钮（通知、头像、扫码、新增、搜索…），自带 48dp 触控区与读屏名称。 */
@Composable
fun V2IconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: Int = 0,
    filled: Boolean = false,
    /** 参考稿里通知等入口右上角是一个小红点；有角标数字时以数字为准。 */
    dot: Boolean = false,
) {
    val p = v2Palette()
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(V2Metrics.touch)
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .then(
                    if (filled) {
                        Modifier.clip(shape).background(p.accent)
                    } else {
                        // 参考稿的图标气泡是纯白实心 + 极轻投影；底栏已是玻璃，这里再用玻璃会脏。
                        Modifier
                            .shadow(
                                elevation = 6.dp,
                                shape = shape,
                                clip = false,
                                ambientColor = Color.Black.copy(alpha = if (p.dark) 0.5f else 0.07f),
                                spotColor = Color.Black.copy(alpha = if (p.dark) 0.5f else 0.06f),
                            )
                            .clip(shape)
                            .background(if (p.dark) Color(0xFF2C2C2E) else Color.White)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (filled) p.onAccent else p.text,
                modifier = Modifier.size(21.dp),
            )
        }
        if (badge > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 2.dp)
                    .heightIn(min = 17.dp)
                    .clip(CircleShape)
                    .background(p.red)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (badge > 99) "99+" else "$badge",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 12.sp,
                )
            }
        } else if (dot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 6.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(p.red),
            )
        }
    }
}

@Composable
fun V2SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    trailingIcon: Boolean = true,
    /** 动作不是可点按钮（例如「3 项 · 按日期」这类计数/排序展示）时传 null，保持纯文本样式。 */
    plainActionColor: Color? = null,
) {
    val p = v2Palette()
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            fontSize = V2Metrics.sectionSp,
            fontWeight = FontWeight.Bold,
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (action != null && plainActionColor != null) {
            Text(
                action,
                fontSize = V2Metrics.subSp,
                color = plainActionColor,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        } else if (action != null && onAction != null) {
            Row(
                modifier = Modifier
                    .heightIn(min = V2Metrics.touch)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(action, fontSize = V2Metrics.subSp, color = p.accent, fontWeight = FontWeight.Medium)
                if (trailingIcon) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** 圆角胶囊分段控件；选中块用高对比底色，轨道是浅灰内嵌底。 */
@Composable
fun V2Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = v2Palette()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(p.fill)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (sel) (if (p.dark) Color(0xFF48484A) else Color.White) else Color.Transparent,
                    )
                    .selectable(selected = sel, role = Role.Tab, onClick = { onSelect(i) })
                    .semantics {
                        stateDescription = if (sel) "已选中" else "未选中"
                    }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 14.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (sel) p.text else p.secondary,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 顶部搜索框：圆角内嵌底，左侧放大镜，右侧可选动作（扫码 / 清除）。 */
@Composable
fun V2SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
    trailingDescription: String = "",
    onTrailing: (() -> Unit)? = null,
) {
    val p = v2Palette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(p.fill)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = p.secondary, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, fontSize = 15.sp, color = p.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = p.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Normal,
                ),
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (trailingIcon != null && onTrailing != null) {
            Box(
                modifier = Modifier
                    .size(V2Metrics.touch)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onTrailing)
                    .semantics { contentDescription = trailingDescription },
                contentAlignment = Alignment.Center,
            ) {
                Icon(trailingIcon, contentDescription = null, tint = p.secondary, modifier = Modifier.size(20.dp))
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
    }
}

/** 服务入口的彩色圆角方块：约 40dp，白色符号。 */
@Composable
fun V2IconTile(
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    iconSize: Dp = 23.dp,
    radius: Dp = 12.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun V2Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

@Composable
fun V2EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val p = v2Palette()
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(p.fill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = p.secondary, modifier = Modifier.size(24.dp))
        }
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text, textAlign = TextAlign.Center)
        Text(message, fontSize = 13.sp, lineHeight = 19.sp, color = p.secondary, textAlign = TextAlign.Center)
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(p.accentSoft)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(actionText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
            }
        }
    }
}

/** 列表行：左侧彩色图标 + 标题/副标题 + 右侧值 + 箭头。整行 56dp 以上可点。 */
@Composable
fun V2ListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconColor: Color? = null,
    /** 参考稿的入口列表是「圆形彩色底 + 白色符号」，只有对话框里才用方形小图块。 */
    roundIcon: Boolean = true,
    trailingText: String? = null,
    trailingColor: Color? = null,
    showChevron: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val p = v2Palette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leading != null) {
            leading()
        } else if (icon != null) {
            if (roundIcon) {
                V2RoundIcon(icon, iconColor ?: p.accent, size = 34.dp, iconSize = 19.dp)
            } else {
                V2IconTile(icon, iconColor ?: p.accent, size = 34.dp, iconSize = 19.dp, radius = 9.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = V2Metrics.bodySp,
                fontWeight = FontWeight.Medium,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = V2Metrics.captionSp,
                    color = p.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Text(trailingText, fontSize = V2Metrics.subSp, color = trailingColor ?: p.secondary, maxLines = 1)
        }
        if (showChevron) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.tertiary, modifier = Modifier.size(20.dp))
        }
    }
}

/** 圆形实心图标（参考稿入口列表 / 动态行）：彩色圆 + 白色符号。 */
@Composable
fun V2RoundIcon(
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    iconSize: Dp = 19.dp,
) {
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun V2Hairline(modifier: Modifier = Modifier) {
    val p = v2Palette()
    Box(modifier.fillMaxWidth().height(1.dp).background(p.hairline))
}

/**
 * 卡片内分隔线（参考稿）：两侧各缩进 14dp，比通栏细线更轻。
 * 深色下用比卡片略亮的底色，浅色下用比卡片略暗的底色，保证在实色卡片上都看得出 1px。
 */
@Composable
fun V2RowDivider(modifier: Modifier = Modifier) {
    val p = v2Palette()
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(1.dp)
            .background(if (p.dark) Color(0xFF2C2C2E) else Color(0xFFECECF0)),
    )
}

@Composable
fun V2DialogSurface(
    onDismiss: () -> Unit,
    title: String,
    content: @Composable () -> Unit,
) {
    val p = v2Palette()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.card,
        titleContentColor = p.text,
        textContentColor = p.text,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = { content() },
        confirmButton = {},
    )
}

@Composable
fun V2PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = v2Palette().accent,
    contentColor: Color = Color.White,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .background(if (enabled) color else color.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = contentColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun V2PillButtonOutline(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = v2Palette()
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .background(p.fill)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** 页面内边距辅助：统一左右 18dp。 */
fun Modifier.v2PagePadding(): Modifier = this.padding(horizontal = V2Metrics.hMargin)

/** 页面内边距值：LazyColumn 的 contentPadding 用，与 [v2PagePadding] 保持一致。 */
@Composable
fun v2ScreenPadding(): PaddingValues = PaddingValues(horizontal = V2Metrics.hMargin)
