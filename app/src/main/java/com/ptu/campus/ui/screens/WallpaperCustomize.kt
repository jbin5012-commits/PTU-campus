package com.ptu.campus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.rememberUriImage
import com.ptu.campus.ui.idCardBackgroundSummary
import com.ptu.campus.ui.uiStyleOf
import com.ptu.campus.ui.wallpaperSummary
import kotlin.math.roundToInt

/**
 * 「页面壁纸」与「身份卡背景」的自定义控件集合。
 *
 * 只被深度外观页（FontPickerScreen）与身份码页（IdentityScreen）复用：
 * 所有回调由调用方接到 AppViewModel，这里不直接持有 vm，方便在两套页面里保持同一种交互。
 */

/** 当前壁纸选中键：`custom` / `auto` / `plain` / 某套皮肤 ID。 */
fun currentWallpaperKey(data: AppData): String = when {
    data.wallpaperUri.isNotBlank() -> "custom"
    data.wallpaperPreset.isBlank() || data.wallpaperPreset == "auto" -> "auto"
    data.wallpaperPreset == "plain" -> "plain"
    else -> uiStyleOf(data.wallpaperPreset).id
}

/** 壁纸选中键的中文标签。 */
fun wallpaperKeyLabel(key: String): String = when (key) {
    "custom" -> "自定义相册图片"
    "auto" -> "跟随皮肤"
    "plain" -> "纯色"
    else -> uiStyleOf(key).name
}

/** 薄纱强度滑杆：0f..1f 步进 0.05；[showAuto] 为真时会额外给出「自动」（沿用按皮肤/暗色计算的默认值）。 */
@Composable
fun ScrimSliderRow(
    title: String,
    scrim: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    showAuto: Boolean = true,
) {
    val p = PtuTheme.palette
    val auto = showAuto && scrim < 0f
    val shown = scrim.coerceIn(0f, 1f)
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Text(
                    if (auto) "自动（默认值）" else "强度 ${(shown * 100).roundToInt()}%" + if (label.isBlank()) "" else " · $label",
                    fontSize = 11.sp,
                    color = p.textDim,
                )
            }
            if (!auto) {
                TextButton(onClick = { onChange(-1f) }, modifier = Modifier.heightIn(min = 40.dp)) {
                    Text("自动", color = p.accent, fontSize = 12.sp)
                }
            }
        }
        Slider(
            value = if (auto) 0.5f else shown,
            onValueChange = { onChange(((it * 20f).roundToInt() / 20f).coerceIn(0f, 1f)) },
            valueRange = 0f..1f,
            steps = 19,
            colors = SliderDefaults.colors(
                thumbColor = if (auto) p.textDim else p.accent,
                activeTrackColor = if (auto) p.line else p.accent,
                inactiveTrackColor = p.surfaceAlt,
            ),
        )
    }
}

/**
 * 身份卡背景设置卡（放进 IdentityScreen 的「校园身份码」页签）。
 * 三件事：换图 / 恢复默认、压暗强度、铺满还是完整显示。
 */
@Composable
fun IdCardBackgroundCard(
    data: AppData,
    onPickImage: () -> Unit,
    onReset: () -> Unit,
    onScrim: (Float) -> Unit,
    onFit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val thumb = rememberUriImage(data.idCardImageUri, 720)
    val custom = data.idCardImageUri.isNotBlank()

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
        Text("身份卡背景", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
        Text(
            "服务页顶部那张深蓝身份卡可以换成自己的图片。图片只保存在本机，不上传、不进备份；压暗能保证卡面上的名字与学号始终看得清。",
            fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(120.dp)
                    .height(54.dp)
                    .clip(RoundedCornerShape(t.radii.small))
                    .background(p.surfaceAlt),
            ) {
                if (thumb != null) {
                    androidx.compose.foundation.Image(
                        bitmap = thumb,
                        contentDescription = "身份卡背景缩略图",
                        contentScale = if (data.idCardFit == "fit") ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(com.ptu.campus.R.drawable.card_wave),
                        contentDescription = "默认波浪背景",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                Box(Modifier.matchParentSize().background(cardScrimBrush(data.idCardFit, data.idCardScrim)))
            }
            Spacer(Modifier.width(t.spacing.md))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (custom) "已使用自定义图片" else "默认波浪图", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Text(idCardBackgroundSummary(data), fontSize = 11.sp, color = p.textDim)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            androidx.compose.material3.OutlinedButton(
                onClick = onPickImage,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
            ) { Text(if (custom) "更换图片" else "从相册选择", fontSize = 13.sp) }
            androidx.compose.material3.OutlinedButton(
                onClick = onReset,
                enabled = custom,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
            ) { Text("恢复默认", fontSize = 13.sp) }
        }
        ScrimSliderRow(title = "压暗强度", scrim = data.idCardScrim, onChange = onScrim, showAuto = false)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(t.radii.medium))
                .background(p.surfaceAlt)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            listOf("crop" to "铺满卡面", "fit" to "完整显示").forEach { (id, label) ->
                val sel = (data.idCardFit == "fit") == (id == "fit")
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(t.radii.small))
                        .background(if (sel) p.surface else Color.Transparent)
                        .clickable { onFit(id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) p.text else p.textDim,
                    )
                }
            }
        }
    }
}

/**
 * 身份卡压暗渐变：左上深、右下浅的固定版式，强度由 scrim（0f..1f）线性缩放。
 * scrim=0 也保留一层极轻的底部渐变，避免纯白照片上的白色名字完全看不清。
 */
fun cardScrimBrush(fit: String, scrim: Float): Brush {
    val s = scrim.coerceIn(0f, 1f)
    val top = (0.90f * s).coerceIn(0f, 0.9f)
    val mid = (0.54f * s).coerceIn(0f, 0.54f)
    val end = (0.08f * s).coerceIn(0f, 0.08f)
    // 完整显示模式下四周会露出底色，额外压一层整体薄纱。
    val base = if (fit == "fit") 0.10f + 0.25f * s else 0.06f + 0.10f * s
    return Brush.verticalGradient(
        0f to Color.Black.copy(alpha = top + base * 0.5f),
        0.55f to Color.Black.copy(alpha = mid + base * 0.3f),
        1f to Color.Black.copy(alpha = maxOf(end, 0.06f) + base),
    )
}
