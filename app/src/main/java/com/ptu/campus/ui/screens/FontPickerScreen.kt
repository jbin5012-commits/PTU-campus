package com.ptu.campus.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("界面字体", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 36.dp)) {
            Text(
                "字体只影响本应用界面，不修改系统字体。默认字体跟随手机系统（接近 iOS 的排版观感），" +
                    "不占安装包体积；需要其它字体时请自行导入 .ttf / .otf 文件。",
                fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
            )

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
