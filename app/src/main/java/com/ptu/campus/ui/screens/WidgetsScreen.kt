package com.ptu.campus.ui.screens

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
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
        TopBar("桌面小组件", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            DemoNote("小组件随课表 / 作业数据自动刷新；「取件码快捷条」点一下直达对应平台。点「添加到桌面」后由系统桌面弹窗确认。右上角「刷新」可手动重绘。")
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onPreview,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accentSoft, contentColor = p.accent),
            ) { Text("预览全部渲染效果", fontSize = 13.sp) }
            Spacer(Modifier.height(12.dp))
            specs.forEachIndexed { idx, spec ->
                PtuCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(spec.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                            Spacer(Modifier.height(2.dp))
                            Text(spec.desc, fontSize = 12.sp, color = p.textDim)
                        }
                        Text(spec.size, fontSize = 11.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { requestPin(ctx, spec.provider, idx) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    ) { Text("添加到桌面", fontSize = 13.sp) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    Widgets.updateAll(ctx)
                    vm.note("已刷新全部小组件")
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accentSoft, contentColor = p.accent),
            ) { Text("刷新小组件数据", fontSize = 13.sp) }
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
