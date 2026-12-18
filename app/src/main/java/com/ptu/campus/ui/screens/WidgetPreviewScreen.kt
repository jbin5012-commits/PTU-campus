package com.ptu.campus.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.widget.WidgetKind
import com.ptu.campus.widget.WidgetRenderer

private data class PreviewItem(
    val name: String,
    val kind: WidgetKind,
    val widthDp: Int,
    val heightDp: Int,
    val bitmap: Bitmap,
)

@Composable
fun WidgetPreviewScreen(onBack: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    val items = remember(ctx) {
        listOf(
            PreviewItem("常用功能 4×2", WidgetKind.TODAY, 320, 150,
                WidgetRenderer.render(ctx, WidgetKind.TODAY, 320, 150)),
            PreviewItem("每日课表列表 4×4", WidgetKind.DAILY, 320, 290,
                WidgetRenderer.render(ctx, WidgetKind.DAILY, 320, 290)),
            PreviewItem("一周网格课表 4×4", WidgetKind.WEEK, 320, 290,
                WidgetRenderer.render(ctx, WidgetKind.WEEK, 320, 290)),
            PreviewItem("明日预告 4×2", WidgetKind.TOMORROW, 320, 150,
                WidgetRenderer.render(ctx, WidgetKind.TOMORROW, 320, 150)),
            PreviewItem("极简下节提醒 2×2", WidgetKind.NEXT, 160, 150,
                WidgetRenderer.render(ctx, WidgetKind.NEXT, 160, 150)),
        )
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(
            title = "小组件预览",
            eyebrow = "WIDGET PREVIEW",
            subtitle = "由桌面小组件同一套渲染代码生成",
            modifier = Modifier.statusBarsPadding(),
            onBack = onBack,
        )
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl)) {
            DemoNote("展示当前登录后的课表数据；桌面实际尺寸随系统网格与缩放变化。")
            Spacer(Modifier.height(t.spacing.md))
            items.forEach { item ->
                PtuCard(
                    Modifier.fillMaxWidth().padding(vertical = t.spacing.xs),
                    padding = PaddingValues(t.spacing.lg),
                ) {
                    Text(
                        item.name,
                        fontSize = t.type.body,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("${item.widthDp}×${item.heightDp} dp", fontSize = t.type.caption, color = p.textDim)
                    Spacer(Modifier.height(t.spacing.md))
                    Image(
                        bitmap = item.bitmap.asImageBitmap(),
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .fillMaxWidth(if (item.kind == WidgetKind.NEXT) 0.55f else 1f)
                            .height(item.heightDp.dp),
                    )
                }
            }
        }
    }
}
