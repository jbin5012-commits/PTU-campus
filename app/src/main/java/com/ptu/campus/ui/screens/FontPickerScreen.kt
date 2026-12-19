package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.FontCatalog
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar

/** 字体选择：每行用该字体本身渲染，选择后立即写入 AppData.fontStyle 并全局生效。 */
@Composable
fun FontPickerScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val selected = FontCatalog.normalize(vm.data.fontStyle)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("界面字体", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 36.dp)) {
            Text(
                "字体只影响本应用界面，不修改系统字体。除系统自带的黑体 / 宋体 / 等宽外，其余 6 款为随包内置的开源中文字体，均可离线使用。",
                fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
            )
            SectionLabel("系统字体")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FontCatalog.options.filter { it.category == "系统" }.forEach { opt ->
                    FontRow(opt, selected == opt.id) { vm.setFontStyle(opt.id); vm.note("界面字体已切换为${opt.label}") }
                }
            }
            SectionLabel("内置开源字体")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FontCatalog.options.filter { it.category == "开源" }.forEach { opt ->
                    FontRow(opt, selected == opt.id) { vm.setFontStyle(opt.id); vm.note("界面字体已切换为${opt.label}") }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "字体版权：站酷快乐体、站酷小薇体、马善政楷书、龙藏体、刘建毛草、志莽行书均以 SIL Open Font License 1.1 分发，许可全文见「我的 → 关于 → 开源许可」，原文随应用存放在 assets/licenses/。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
            )
        }
    }
}

@Composable
private fun FontRow(opt: com.ptu.campus.ui.FontOption, selected: Boolean, onClick: () -> Unit) {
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
                )
                Spacer(Modifier.height(3.dp))
                Text(opt.description, fontSize = 11.sp, color = p.textDim)
            }
            Spacer(Modifier.height(0.dp))
            if (selected) {
                Icon(
                    Icons.Outlined.Check, contentDescription = "当前使用",
                    tint = p.onAccent, modifier = Modifier.clip(RoundedCornerShape(50)).background(p.accent).padding(4.dp),
                )
            }
        }
    }
}
