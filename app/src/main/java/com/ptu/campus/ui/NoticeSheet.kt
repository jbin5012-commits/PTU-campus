package com.ptu.campus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ptu.campus.net.AnnouncementChecker

/**
 * 主题化公告弹窗：与首页 / 学习 / 生活页同一套玻璃拟态语言。
 * - 晴空蓝：蓝白玻璃卡 + 蓝色渐变胶囊按钮 + 淡蓝插画头图区；
 * - 学院红：红白玻璃卡 + 红色渐变胶囊按钮 + 淡红插画头图区；
 * - 深浅色模式均跟随 [PtuTheme.palette]。
 */
@Composable
fun AnnouncementDialog(
    ann: AnnouncementChecker.Announcement,
    offline: Boolean = false,
    onKnow: () -> Unit,
) {
    val p = PtuTheme.palette
    val dark = p.dark
    val shape = RoundedCornerShape(p.cardRadius)
    val accentEnd = p.accentEnd
    val headerTint = when (p.styleId) {
        "campus" -> if (dark) listOf(Color(0xFF42222A), Color(0xFF2A1B1E)) else listOf(Color(0xFFFFE4E4), Color(0xFFFBD3D6))
        "mochi" -> if (dark) listOf(Color(0xFF34473A), Color(0xFF2F241D)) else listOf(Color(0xFFE8F1E2), Color(0xFFF7EAD3))
        "crane" -> if (dark) listOf(Color(0xFF43231F), Color(0xFF241917)) else listOf(Color(0xFFFBE9E2), Color(0xFFF6EBDF))
        else -> if (dark) listOf(Color(0xFF23345F), Color(0xFF1A2440)) else listOf(Color(0xFFE3EEFF), Color(0xFFD3E2FF))
    }

    Dialog(
        onDismissRequest = { if (!ann.force) onKnow() },
        properties = DialogProperties(
            dismissOnBackPress = !ann.force,
            dismissOnClickOutside = !ann.force,
        ),
    ) {
        Box(
            Modifier.fillMaxWidth().heightIn(max = 640.dp).clip(shape)
                .background(if (dark) p.surface.copy(alpha = 0.98f) else Color.White.copy(alpha = 0.94f))
                .androidxBorder(p),
        ) {
            Column {
                // ---- 头图区：主题渐变 + 塔楼/纸箱插画 + 标题 ----
                Box(
                    Modifier.fillMaxWidth().height(128.dp)
                        .background(Brush.verticalGradient(headerTint)),
                ) {
                    PagodaScene(Modifier.align(Alignment.CenterEnd).width(190.dp).height(128.dp))
                    Column(Modifier.align(Alignment.CenterStart).padding(start = 22.dp)) {
                        Row(
                            Modifier.clip(RoundedCornerShape(50)).background(if (dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.72f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Campaign, contentDescription = null, tint = p.accent, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("校园公告", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("莆田学院", color = p.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("PTU CAMPUS", color = p.textDim, fontSize = 10.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }

                // ---- 正文 ----
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (ann.force || offline) {
                            Row(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(if (ann.force) p.dangerSoft else p.accentSoft.copy(alpha = 0.8f))
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(if (ann.force) p.danger else p.accent))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    listOfNotNull(if (ann.force) "重要公告" else null, if (offline) "离线副本" else null).joinToString(" · "),
                                    color = if (ann.force) p.danger else p.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Text(ann.title.trim(), fontSize = 21.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, color = p.text)
                        Text(ann.content.trim(), fontSize = 15.sp, lineHeight = 26.sp, color = p.text.copy(alpha = 0.88f))
                    }
                }

                // ---- 底部：主题渐变胶囊按钮 ----
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)) {
                    GlassDivider(Modifier.padding(bottom = 14.dp))
                    Box(
                        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(p.accent, accentEnd)))
                            .androidxClickable(onKnow),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("知道了", color = p.onAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** 玻璃高光描边。 */
private fun Modifier.androidxBorder(p: PtuPalette): Modifier =
    border(1.dp, if (p.dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.85f), RoundedCornerShape(p.cardRadius))

private fun Modifier.androidxClickable(onClick: () -> Unit): Modifier = clickable(onClick = onClick)

@Suppress("unused")
private val unusedPadding = PaddingValues(0.dp)
