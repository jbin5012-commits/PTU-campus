package com.ptu.campus.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.FontImportRules
import com.ptu.campus.data.UserFont
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.FontCatalog
import com.ptu.campus.ui.FontOption
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuDialog
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.ui.UI_STYLES
import com.ptu.campus.ui.currentWallpaperKey
import com.ptu.campus.ui.rememberImagePicker
import com.ptu.campus.ui.rememberUriImage
import com.ptu.campus.ui.wallpaperSummary
import kotlin.math.roundToInt

/** 深度外观页里的壁纸皮肤缩略色（与「我的 → 页面壁纸」的圆形按钮同源）。 */
private fun wallpaperStyleColors(styleId: String): List<Color> = when (styleId) {
    "campus" -> listOf(Color(0xFFFFE1DE), Color(0xFFD33A45))
    "mochi" -> listOf(Color(0xFFFDF4E4), Color(0xFF5F8D63))
    "crane" -> listOf(Color(0xFFFBF2E6), Color(0xFFB3261E))
    else -> listOf(Color(0xFFD7E4FF), Color(0xFF3E7BFA))
}

/**
 * 界面字体：系统字体 + 用户自行导入的字体。
 *
 * v1.7.0 起不再随包内置字体，导入走系统文件选择器（SAF），
 * 文件复制到 App 私有目录后真实解析并预览，确认后才切换。
 */
@Composable
fun FontPickerScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val fonts = vm.data.userFonts
    val selected = FontCatalog.normalize(vm.data.fontStyle, fonts)
    var pendingDelete by remember { mutableStateOf<UserFont?>(null) }

    val importFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importUserFont(uri)
    }
    // 壁纸自定义图片：选完即生效；取消则保持原样。薄纱强度滑杆只在自定义图片时有意义。
    val pickWallpaper = rememberImagePicker { uri ->
        vm.setWallpaperUri(uri)
        vm.note("壁纸已更新为自定义图片")
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("外观与壁纸", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 36.dp)) {
            Text(
                "本页同时管理页面壁纸与界面字体：壁纸只影响 App 内的背景画面，不改动系统桌面。",
                fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
            )

            SectionLabel("页面壁纸")
            WallpaperSection(vm = vm, onPickCustom = pickWallpaper)

            if (vm.fontBusy) {
                Spacer(Modifier.height(10.dp))
                PtuCard(Modifier.fillMaxWidth(), color = p.accentSoft) {
                    Column {
                        Text(
                            vm.fontBusyLabel.ifBlank { "正在处理字体…" },
                            fontSize = 13.sp, color = p.text,
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent, trackColor = p.surfaceAlt)
                        Spacer(Modifier.height(6.dp))
                        Text("导入期间请勿离开页面，完成后会先给出预览。", fontSize = 11.sp, color = p.textDim)
                    }
                }
            }

            SectionLabel("系统字体")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FontCatalog.options.forEach { opt ->
                    FontRow(opt, selected == opt.id) {
                        vm.setFontStyle(opt.id)
                        vm.note("界面字体已切换为${opt.label}")
                    }
                }
            }

            SectionLabel("我导入的字体")
            if (fonts.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth(), color = p.surface) {
                    Column {
                        Text("还没有导入字体", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "支持 .ttf 和 .otf，单个文件不超过 ${FontImportRules.MAX_BYTES / 1048576} MB，" +
                                "最多保存 ${FontImportRules.MAX_FONTS} 款。导入后字体只保存在本机，不会上传，也不会进入备份。",
                            fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fonts.forEach { font ->
                        UserFontRow(
                            font = font,
                            family = FontCatalog.userFamily(ctx, font),
                            selected = selected == font.styleId,
                            onSelect = {
                                vm.setFontStyle(font.styleId)
                                vm.note("界面字体已切换为${font.label}")
                            },
                            onDelete = { pendingDelete = font },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            ImportButton(busy = vm.fontBusy) {
                runCatching {
                    importFont.launch(
                        arrayOf(
                            "font/ttf", "font/otf", "application/x-font-ttf",
                            "application/x-font-opentype", "application/octet-stream", "*/*",
                        )
                    )
                }.onFailure { vm.note("无法打开文件选择器") }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "字体只影响本应用界面，不修改系统字体。本页不再随包内置字体，默认字体跟随手机系统（接近 iOS 的排版观感），" +
                    "需要其它字体时请自行导入 .ttf / .otf 文件。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "不支持 .ttc 字体集合与 .woff / .woff2 网页字体；文件损坏、缺少常用中文字符或解析超时都会提示原因并保持默认字体。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "关于字体版权：本应用不再随包分发任何第三方字体文件。导入字体仅供本机个人使用，请自行确认所导入字体的授权范围；" +
                    "备份导出默认不包含字体文件，恢复备份后如字体缺失会自动回退默认字体。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
            )
        }
    }

    vm.fontPreview?.let { font ->
        FontPreviewDialog(
            font = font,
            family = FontCatalog.userFamily(ctx, font),
            onUse = { vm.useFontPreview() },
            onLater = { vm.dismissFontPreview() },
        )
    }

    pendingDelete?.let { font ->
        PtuDialog(
            onDismissRequest = { pendingDelete = null },
            title = "删除字体「${font.label}」？",
            text = if (selected == font.styleId) {
                "这是当前正在使用的字体，删除后界面会先切回默认字体，再移除字体文件。"
            } else {
                "删除后需要重新导入才能再次使用，其他设置不受影响。"
            },
            confirmLabel = "删除",
            onConfirm = {
                pendingDelete = null
                vm.deleteUserFont(font.id)
            },
        )
    }
}

@Composable
private fun WallpaperSection(vm: AppViewModel, onPickCustom: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val data = vm.data
    val chosen = currentWallpaperKey(data)
    // 没有自定义壁纸时返回空，避免每次重组都空跑一个解码任务。
    val thumb = rememberUriImage(data.wallpaperUri, 540)
    // 自定义单元格在最前面：已经选过图时直接显示缩略图，否则显示加号。
    val cells: List<Pair<String, String>> = buildList {
        add("custom" to "自定义")
        add("auto" to "跟随皮肤")
        UI_STYLES.forEach { add(it.id to it.name) }
        add("plain" to "纯色")
    }
    PtuCard(Modifier.fillMaxWidth()) {
        Column {
            Text(
                "当前：${wallpaperSummary(data)}",
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "自定义图片会叠加一层主题薄纱，保证卡片与文字可读；图片只保存在本机，不上传、不进备份。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
            )
            Spacer(Modifier.height(t.spacing.sm))
            val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f) 3 else 4
            cells.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                    row.forEach { (key, label) ->
                        Box(Modifier.weight(1f)) {
                            WallpaperCellButton(
                                key = key,
                                label = label,
                                selected = chosen == key,
                                thumb = if (key == "custom") thumb else null,
                                onClick = {
                                    when (key) {
                                        "custom" -> onPickCustom()
                                        "auto" -> {
                                            vm.setWallpaperUri("")
                                            vm.setWallpaperPreset("auto")
                                            vm.note("壁纸已切换为跟随皮肤")
                                        }
                                        "plain" -> {
                                            vm.setWallpaperUri("")
                                            vm.setWallpaperPreset("plain")
                                            vm.note("壁纸已切换为纯色背景")
                                        }
                                        else -> {
                                            vm.setWallpaperUri("")
                                            vm.setWallpaperPreset(key)
                                            vm.note("壁纸已切换为$label")
                                        }
                                    }
                                },
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(t.spacing.xs))
            }
            if (data.wallpaperUri.isNotBlank()) {
                Spacer(Modifier.height(t.spacing.xs))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(t.radii.small))
                            .background(p.surfaceAlt),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (thumb != null) {
                            androidx.compose.foundation.Image(
                                bitmap = thumb,
                                contentDescription = "自定义壁纸缩略图",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    }
                    Spacer(Modifier.width(t.spacing.md))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("正在使用自定义壁纸", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                        Text("图片只会留在本机相册里，App 只记住这张图的路径。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
                    }
                    TextButton(
                        onClick = {
                            vm.setWallpaperUri("")
                            vm.note("已恢复内置壁纸")
                        },
                        modifier = Modifier.heightIn(min = t.spacing.touch),
                    ) { Text("恢复内置", color = p.accent, fontSize = 13.sp) }
                }
                WallpaperScrimSlider(value = data.wallpaperScrim, onChange = vm::setWallpaperScrim)
            }
        }
    }
}

/** 深度外观页里的壁纸格子：方形预览 + 名称 + 选中描边。 */
@Composable
private fun WallpaperCellButton(
    key: String,
    label: String,
    selected: Boolean,
    thumb: androidx.compose.ui.graphics.ImageBitmap?,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val colors = if (key == "auto") wallpaperStyleColors("sky") else wallpaperStyleColors(key)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch).clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
                .clip(RoundedCornerShape(t.radii.small))
                .background(
                    Brush.linearGradient(
                        if (key == "plain") listOf(Color(0xFFEDEFF3), Color(0xFF9AA3B2))
                        else if (key == "custom") listOf(Color(0xFFE3E8F0), Color(0xFF7A8699))
                        else colors,
                    ),
                )
                .border(if (selected) 2.dp else 1.dp, if (selected) p.accent else p.line, RoundedCornerShape(t.radii.small)),
            contentAlignment = Alignment.Center,
        ) {
            if (key == "custom") {
                if (thumb != null) {
                    androidx.compose.foundation.Image(
                        bitmap = thumb,
                        contentDescription = "自定义壁纸预览",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(
                        Icons.Outlined.AddPhotoAlternate,
                        contentDescription = "从相册选壁纸",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(3.dp).size(16.dp).clip(CircleShape).background(p.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = "已选中", tint = Color.White, modifier = Modifier.size(11.dp))
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = t.type.eyebrow,
            color = if (selected) p.accent else p.textDim,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 壁纸薄纱强度：自定义图片时才出现，-1f 表示沿用按皮肤/暗色自动计算的默认值。 */
@Composable
private fun WallpaperScrimSlider(value: Float, onChange: (Float) -> Unit) {
    val p = PtuTheme.palette
    val auto = value < 0f
    val shown = if (auto) 0.55f else value
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text("薄纱强度", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Text(
                if (auto) "自动（按皮肤与深浅色）" else "强度 ${(shown * 100).roundToInt()}%",
                fontSize = 11.sp, color = p.textDim,
            )
        }
        if (!auto) {
            TextButton(onClick = { onChange(-1f) }, modifier = Modifier.heightIn(min = 40.dp)) {
                Text("自动", color = p.accent, fontSize = 12.sp)
            }
        }
    }
    androidx.compose.material3.Slider(
        value = shown,
        onValueChange = { onChange(((it * 20f).roundToInt() / 20f).coerceIn(0f, 1f)) },
        valueRange = 0f..1f,
        steps = 19,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = if (auto) p.textDim else p.accent,
            activeTrackColor = if (auto) p.line else p.accent,
            inactiveTrackColor = p.surfaceAlt,
        ),
    )
}

@Composable
private fun FontRow(opt: FontOption, selected: Boolean, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val family = FontCatalog.familyFor(opt.id)
    PtuCard(
        Modifier.fillMaxWidth(),
        onClick = onClick,
        color = if (selected) p.accentSoft else p.surface,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(opt.label, fontFamily = family, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(3.dp))
                Text(
                    "莆院课表 · 作业与考试 · 2026-2027 第1学期",
                    fontFamily = family, fontSize = 13.sp, color = p.textDim, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(opt.description, fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
            }
            if (selected) CheckBadge()
        }
    }
}

@Composable
private fun UserFontRow(
    font: UserFont,
    family: FontFamily,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = PtuTheme.palette
    PtuCard(
        Modifier.fillMaxWidth(),
        onClick = onSelect,
        color = if (selected) p.accentSoft else p.surface,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    font.label, fontFamily = family, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "导入字体 ABC abc 123",
                    fontFamily = family, fontSize = 13.sp, color = p.textDim, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "${font.format.uppercase()} · ${font.sizeLabel()} · 仅本机保存",
                    fontSize = 11.sp, color = p.textDim,
                )
            }
            TextButton(onClick = onDelete, modifier = Modifier.height(40.dp)) {
                Icon(
                    Icons.Outlined.DeleteOutline, contentDescription = "删除字体",
                    tint = p.danger, modifier = Modifier.height(20.dp),
                )
            }
            if (selected) CheckBadge()
        }
    }
}

@Composable
private fun CheckBadge() {
    val p = PtuTheme.palette
    Icon(
        Icons.Outlined.Check, contentDescription = "当前使用",
        tint = p.onAccent,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(p.accent).padding(4.dp),
    )
}

@Composable
private fun ImportButton(busy: Boolean, onClick: () -> Unit) {
    val p = PtuTheme.palette
    PtuCard(
        Modifier.fillMaxWidth(),
        onClick = { if (!busy) onClick() },
        color = if (busy) p.surfaceAlt else p.accentSoft,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Add, contentDescription = null,
                tint = if (busy) p.textDim else p.accent, modifier = Modifier.height(20.dp),
            )
            Spacer(Modifier.height(0.dp))
            Text(
                if (busy) "正在导入字体…" else "导入字体（.ttf / .otf）",
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                color = if (busy) p.textDim else p.accent, modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

/** 导入后的真实解析预览：字体名、文件信息 + 中英文数字样张。 */
@Composable
private fun FontPreviewDialog(font: UserFont, family: FontFamily, onUse: () -> Unit, onLater: () -> Unit) {
    val p = PtuTheme.palette
    AlertDialog(
        onDismissRequest = onLater,
        containerColor = p.surface,
        titleContentColor = p.text,
        textContentColor = p.textDim,
        title = { Text("字体预览", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text(font.label, fontFamily = family, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${font.format.uppercase()} · ${font.sizeLabel()} · 常用中文字符已通过校验",
                    fontSize = 11.sp, color = p.textDim,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "中文：莆院课表 高等数学 周二 1-2 节",
                    fontFamily = family, fontSize = 15.sp, color = p.text, lineHeight = 24.sp,
                )
                Text(
                    "English: PTU Campus 2026-2027",
                    fontFamily = family, fontSize = 15.sp, color = p.text, lineHeight = 24.sp,
                )
                Text(
                    "数字：0123456789 · 第 8 周 · 3.75",
                    fontFamily = family, fontSize = 15.sp, color = p.text, lineHeight = 24.sp,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "字体只在本机使用。粗体会自动合成，个别生僻字缺失时由系统字体补齐。",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onUse, modifier = Modifier.height(48.dp)) {
                Text("使用这款字体", color = p.accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onLater, modifier = Modifier.height(48.dp)) {
                Text("稍后", color = p.textDim)
            }
        },
    )
}
