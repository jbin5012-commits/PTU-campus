package com.ptu.campus.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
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
    val ctx = LocalContext.current
    val items = remember {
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
        TopBar("小组件预览", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            DemoNote("预览由桌面小组件同一套渲染代码生成，展示当前登录后的课表数据；桌面实际尺寸随网格与缩放变化。")
            Spacer(Modifier.height(12.dp))
            items.forEach { item ->
                PtuCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(item.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Text("${item.widthDp}×${item.heightDp} dp", fontSize = 11.sp, color = p.textDim)
                    Spacer(Modifier.height(8.dp))
                    Image(
                        bitmap = item.bitmap.asImageBitmap(),
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(if (item.kind == WidgetKind.NEXT) 0.55f else 1f)
                            .height(item.heightDp.dp),
                    )
                }
            }
        }
    }
}
