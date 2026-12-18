package com.ptu.campus.ui.screens

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.widget.PickupBarWidgetProvider
import com.ptu.campus.widget.WidgetDailyProvider
import com.ptu.campus.widget.WidgetNextProvider
import com.ptu.campus.widget.WidgetTodayProvider
import com.ptu.campus.widget.WidgetTomorrowProvider
import com.ptu.campus.widget.WidgetWeekProvider
import com.ptu.campus.widget.Widgets

private data class WidgetSpec(
    val name: String,
    val size: String,
    val desc: String,
    val provider: Class<*>,
)

@Composable
fun WidgetsScreen(vm: AppViewModel, onBack: () -> Unit, onPreview: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    val specs = listOf(
        WidgetSpec("常用功能 4×2", "4×2", "下节课程 + 学习通、空教室、身份码快捷入口", WidgetTodayProvider::class.java),
        WidgetSpec("每日课表列表", "4×4", "今天一天的课程列表，含时间地点", WidgetDailyProvider::class.java),
        WidgetSpec("一周网格课表", "4×4", "一周 7 天 × 8 节全部课程", WidgetWeekProvider::class.java),
        WidgetSpec("明日预告", "4×2", "明天的课程安排", WidgetTomorrowProvider::class.java),
        WidgetSpec("极简下节提醒", "2×2", "只显示下一节课，最小占地", WidgetNextProvider::class.java),
        WidgetSpec("取件码快捷条", "4×1", "菜鸟码 / 淘宝码 / 拼多多码 / 淘宝待取 / 拼多多待取 / 京东待取 / 小红书待取，点一下直达", PickupBarWidgetProvider::class.java),
    )

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(
            title = "桌面小组件",
            eyebrow = "HOME SCREEN WIDGETS",
            subtitle = "课表与取件入口，放到系统桌面",
            modifier = Modifier.statusBarsPadding(),
            onBack = onBack,
        )
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl)) {
            DemoNote("小组件随课表 / 作业数据自动刷新；点「添加到桌面」后由系统桌面确认。取件码快捷条可直达对应平台。")
            Spacer(Modifier.height(t.spacing.md))
            OutlinedButton(
                onClick = onPreview,
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                shape = RoundedCornerShape(t.radii.medium),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = p.accent),
            ) { Text("预览全部渲染效果", fontSize = t.type.body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.height(t.spacing.md))
            specs.forEachIndexed { idx, spec ->
                PtuCard(
                    Modifier.fillMaxWidth().padding(vertical = t.spacing.xs),
                    padding = PaddingValues(t.spacing.lg),
                ) {
                    Text(
                        spec.name,
                        fontSize = t.type.body,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(t.spacing.xs))
                    Text(spec.size, fontSize = t.type.caption, color = p.accent, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(t.spacing.xs))
                    Text(
                        spec.desc,
                        fontSize = t.type.caption,
                        color = p.textDim,
                    )
                    Spacer(Modifier.height(t.spacing.md))
                    GlassButton(
                        text = "添加到桌面",
                        onClick = { requestPin(ctx, spec.provider, idx) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(t.spacing.md))
            OutlinedButton(
                onClick = {
                    Widgets.updateAll(ctx)
                    vm.note("已刷新全部小组件")
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                shape = RoundedCornerShape(t.radii.medium),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = p.accent),
            ) { Text("刷新小组件数据", fontSize = t.type.body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

private fun requestPin(ctx: Context, provider: Class<*>, requestCode: Int) {
    val mgr = AppWidgetManager.getInstance(ctx)
    if (Build.VERSION.SDK_INT >= 26 && mgr.isRequestPinAppWidgetSupported) {
        val intent = Intent(ctx, provider)
        val pi = PendingIntent.getBroadcast(
            ctx, 8000 + requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        mgr.requestPinAppWidget(ComponentName(ctx, provider), null, pi)
    } else {
        android.widget.Toast.makeText(ctx, "桌面不支持一键添加，请在桌面长按 → 小组件中手动添加", android.widget.Toast.LENGTH_LONG).show()
    }
}
