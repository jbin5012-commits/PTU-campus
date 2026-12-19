package com.ptu.campus.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.widget.RemoteViews
import com.ptu.campus.MainActivity
import com.ptu.campus.R
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Course
import com.ptu.campus.data.Repository
import com.ptu.campus.util.TimeUtils
import java.time.LocalDate
import kotlin.math.max

enum class WidgetKind { TODAY, DAILY, WEEK, TOMORROW, NEXT }

object Widgets {
    fun updateAll(context: Context) {
        val mgr = AppWidgetManager.getInstance(context) ?: return
        // 同一次刷新里多个小组件共用一份快照，避免每个实例都重新解析整库 JSON。
        var snapshot: AppData? = null
        pairs().forEach { (cls, kind) ->
            val ids = mgr.getAppWidgetIds(ComponentName(context, cls))
            ids.forEach { id ->
                val data = snapshot ?: Repository(context).load().also { snapshot = it }
                updateOne(context, mgr, id, kind, data)
            }
        }
    }

    fun updateOne(context: Context, mgr: AppWidgetManager, id: Int, kind: WidgetKind, data: AppData? = null) {
        val opts = mgr.getAppWidgetOptions(id)
        val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250).coerceIn(110, 600)
        val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, if (kind == WidgetKind.NEXT) 110 else 250).coerceIn(110, 600)
        val bmp = WidgetRenderer.render(context, kind, wDp, hDp, data)
        val rv = RemoteViews(context.packageName, R.layout.widget_image)
        rv.setImageViewBitmap(R.id.widget_image, bmp)
        rv.setOnClickPendingIntent(R.id.widget_image, launch(context, kind))
        rv.setOnClickPendingIntent(R.id.widget_refresh, refresh(context, kind))
        mgr.updateAppWidget(id, rv)
    }

    private fun pairs() = listOf(
        WidgetTodayProvider::class.java to WidgetKind.TODAY,
        WidgetDailyProvider::class.java to WidgetKind.DAILY,
        WidgetWeekProvider::class.java to WidgetKind.WEEK,
        WidgetTomorrowProvider::class.java to WidgetKind.TOMORROW,
        WidgetNextProvider::class.java to WidgetKind.NEXT,
    )

    private fun launch(context: Context, kind: WidgetKind): PendingIntent {
        val route = when (kind) {
            WidgetKind.TODAY -> "home"
            WidgetKind.DAILY, WidgetKind.WEEK, WidgetKind.TOMORROW, WidgetKind.NEXT -> "home"
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = "com.ptu.campus.WIDGET_" + kind.name
            putExtra("route", route)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context, 5000 + kind.ordinal, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun refresh(context: Context, kind: WidgetKind): PendingIntent {
        val intent = Intent(context, classFor(kind)).apply {
            action = ACTION_REFRESH
            data = android.net.Uri.parse("ptu://widget/" + kind.name)
        }
        return PendingIntent.getBroadcast(
            context, 7000 + kind.ordinal, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun classFor(kind: WidgetKind): Class<*> = when (kind) {
        WidgetKind.TODAY -> WidgetTodayProvider::class.java
        WidgetKind.DAILY -> WidgetDailyProvider::class.java
        WidgetKind.WEEK -> WidgetWeekProvider::class.java
        WidgetKind.TOMORROW -> WidgetTomorrowProvider::class.java
        WidgetKind.NEXT -> WidgetNextProvider::class.java
    }

    const val ACTION_REFRESH = "com.ptu.campus.APPWIDGET_REFRESH"
}

abstract class BaseWidgetProvider : AppWidgetProvider() {
    abstract val kind: WidgetKind
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        var snapshot: AppData? = null
        appWidgetIds.forEach { id ->
            val data = snapshot ?: Repository(context).load().also { snapshot = it }
            Widgets.updateOne(context, appWidgetManager, id, kind, data)
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        Widgets.updateOne(context, appWidgetManager, appWidgetId, kind)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == Widgets.ACTION_REFRESH) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(context, this::class.java))
            var snapshot: AppData? = null
            ids.forEach { id ->
                val data = snapshot ?: Repository(context).load().also { snapshot = it }
                Widgets.updateOne(context, mgr, id, kind, data)
            }
        }
    }
}

class WidgetTodayProvider : BaseWidgetProvider() { override val kind = WidgetKind.TODAY }
class WidgetDailyProvider : BaseWidgetProvider() { override val kind = WidgetKind.DAILY }
class WidgetWeekProvider : BaseWidgetProvider() { override val kind = WidgetKind.WEEK }
class WidgetTomorrowProvider : BaseWidgetProvider() { override val kind = WidgetKind.TOMORROW }
class WidgetNextProvider : BaseWidgetProvider() { override val kind = WidgetKind.NEXT }

object WidgetRenderer {
    private val INK = 0xFF111827.toInt()
    private val DIM = 0xFF6B7280.toInt()
    private val LINE = 0xFFE5E7EB.toInt()
    private val SOFT = 0xFFF1F3F7.toInt()
    private val ACCENT = 0xFF2563EB.toInt()
    private val PASTEL = intArrayOf(
        0xFFE3ECFF.toInt(), 0xFFDDF3E4.toInt(), 0xFFFDEFC8.toInt(), 0xFFF1E4FF.toInt(),
        0xFFFDE2E8.toInt(), 0xFFD9F3F7.toInt(), 0xFFE0E7FF.toInt(), 0xFFFEE2D5.toInt(),
    )
    private val PASTEL_FG = intArrayOf(
        0xFF1E3A8A.toInt(), 0xFF14532D.toInt(), 0xFF78350F.toInt(), 0xFF581C87.toInt(),
        0xFF881337.toInt(), 0xFF0E4A5A.toInt(), 0xFF312E81.toInt(), 0xFF7C2D12.toInt(),
    )

    fun render(ctx: Context, kind: WidgetKind, widthDp: Int, heightDp: Int, preloaded: AppData? = null): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val w = max(1, (widthDp * d).toInt())
        val h = max(1, (heightDp * d).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFFFFFFF.toInt())
        val data = preloaded ?: Repository(ctx).load()
        val s = d
        when (kind) {
            WidgetKind.TODAY -> drawToday(c, data, w, h, s)
            WidgetKind.DAILY -> drawDaily(c, data, w, h, s)
            WidgetKind.WEEK -> drawWeek(c, data, w, h, s)
            WidgetKind.TOMORROW -> drawTomorrow(c, data, w, h, s)
            WidgetKind.NEXT -> drawNext(c, data, w, h, s)
        }
        return bmp
    }

    private fun paint(sizeDp: Float, color: Int, density: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizeDp * density
            this.color = color
            textAlign = align
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun emptyMessage(data: AppData, list: List<Course>) = when {
        data.courses.isEmpty() -> "尚未导入课表"
        list.isEmpty() -> "今日无课"
        else -> "今日课程已结束"
    }

    @Suppress("UNUSED_PARAMETER")
    private fun header(c: Canvas, data: AppData, w: Int, s: Float, left: String, right: String) {
        c.drawText(left, 14 * s, 24 * s, paint(12f, DIM, s, true))
        c.drawText(right, w - 14 * s, 24 * s, paint(11f, DIM, s, false, Paint.Align.RIGHT))
    }

    private fun drawToday(c: Canvas, data: AppData, w: Int, h: Int, s: Float) {
        val today = LocalDate.now()
        val list = TimeUtils.coursesOn(data, today)
        header(c, data, w, s, "今天 / ${TimeUtils.dayPrefix(today)}", TimeUtils.weekLabel(data, today))
        val lw = w * 0.60f
        val next = TimeUtils.currentOrNext(list, java.time.LocalTime.now(), data)
        if (next != null) {
            c.drawText(next.name, 14 * s, 56 * s, paint(16f, INK, s, true))
            c.drawText(TimeUtils.courseTimeLabel(next, data), 14 * s, 78 * s, paint(12f, INK, s))
            c.drawText(next.room, 14 * s, 98 * s, paint(11f, DIM, s))
            val others = list.size - 1
            c.drawText(if (others > 0) "其他 $others 节课" else "今日仅此一节", 14 * s, h - 14 * s, paint(10f, DIM, s))
        } else {
            c.drawText(emptyMessage(data, list), 14 * s, 66 * s, paint(16f, INK, s, true))
        }
        // 2x2 shortcuts on the right
        val gap = 6 * s
        val cellW = (w - lw - 14 * s - gap) / 2f
        val cellH = (h - 26 * s - gap) / 2f
        val labels = listOf("学习通", "空教室", "身份码", "敬请期待")
        for (i in 0 until 4) {
            val cx = lw + (i % 2) * (cellW + gap)
            val cy = 30 * s + (i / 2) * (cellH + gap)
            val bg = if (i == 3) SOFT else 0xFFFFFFFF.toInt()
            c.drawRoundRect(RectF(cx, cy, cx + cellW, cy + cellH), 14 * s, 14 * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
            c.drawRoundRect(RectF(cx, cy, cx + cellW, cy + cellH), 14 * s, 14 * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = LINE; style = Paint.Style.STROKE; strokeWidth = 1 * s
            })
            val dotColor = if (i == 3) 0xFFB0B7C3.toInt() else ACCENT
            c.drawCircle(cx + cellW / 2f, cy + cellH * 0.36f, 8 * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor })
            c.drawText(labels[i], cx + cellW / 2f, cy + cellH * 0.78f, paint(10f, if (i == 3) DIM else INK, s, true, Paint.Align.CENTER))
        }
        c.drawLine(14 * s, 28 * s, 0f + 14 * s + 22 * s, 28 * s, Paint().apply { color = ACCENT; strokeWidth = 2 * s })
    }

    private fun drawDaily(c: Canvas, data: AppData, w: Int, h: Int, s: Float) {
        val today = LocalDate.now()
        val list = TimeUtils.coursesOn(data, today)
        header(c, data, w, s, "今天 / ${TimeUtils.dayPrefix(today)}", TimeUtils.weekLabel(data, today))
        if (list.isEmpty()) {
            c.drawText(emptyMessage(data, list), 16 * s, h / 2f, paint(14f, DIM, s, true))
            return
        }
        val top = 36 * s
        val rowH = (h - top - 8 * s) / list.size.coerceAtMost(4)
        list.take(4).forEachIndexed { i, course ->
            val y = top + i * rowH
            val t1 = paint(11f, INK, s, true)
            c.drawText(TimeUtils.courseTimeLabel(course, data).substringBefore("-"), 14 * s, y + rowH * 0.40f, t1)
            c.drawText(TimeUtils.courseTimeLabel(course, data).substringAfter("-"), 14 * s, y + rowH * 0.62f, paint(9f, DIM, s))
            val barColor = PASTEL[Math.floorMod(course.colorIndex, PASTEL.size)]
            c.drawRoundRect(RectF(72 * s, y + rowH * 0.16f, 76 * s, y + rowH * 0.80f), 2 * s, 2 * s,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = barColor; })
            c.drawRoundRect(RectF(72 * s, y + rowH * 0.16f, 76 * s, y + rowH * 0.80f), 2 * s, 2 * s,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = PASTEL_FG[Math.floorMod(course.colorIndex, PASTEL_FG.size)]; style = Paint.Style.FILL })
            c.drawText(course.name, 84 * s, y + rowH * 0.40f, paint(13f, INK, s, true))
            c.drawText("${course.room} · ${course.teacher}", 84 * s, y + rowH * 0.64f, paint(10f, DIM, s))
            if (i < list.take(4).size - 1) {
                c.drawLine(14 * s, y + rowH * 0.90f, w - 14 * s, y + rowH * 0.90f, Paint().apply { color = LINE; strokeWidth = 1 * s })
            }
        }
    }

    private fun drawWeek(c: Canvas, data: AppData, w: Int, h: Int, s: Float) {
        val today = LocalDate.now()
        val week = TimeUtils.weekOf(data, today)
        header(c, data, w, s, TimeUtils.weekLabel(data, today), "${TimeUtils.cnDate(today)} ${TimeUtils.dayPrefix(today)}")
        val left = 12 * s
        val top = 34 * s
        val colW = (w - left - 10 * s) / 7f
        val rows = TimeUtils.periodCount(data)
        val cellH = (h - top - 26 * s) / rows
        for (d in 0 until 7) {
            c.drawText(TimeUtils.WEEKDAY_CN[d], left + d * colW + colW / 2f, top + 12 * s, paint(10f, if (d + 1 == TimeUtils.weekdayIndex(today)) ACCENT else DIM, s, true, Paint.Align.CENTER))
        }
        val gridTop = top + 18 * s
        for (r in 0 until rows) {
            for (d in 0 until 7) {
                val x = left + d * colW
                val y = gridTop + r * cellH
                c.drawRoundRect(RectF(x + 1 * s, y + 1 * s, x + colW - 1 * s, y + cellH - 1 * s), 4 * s, 4 * s,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SOFT })
            }
        }
        data.courses.filter { week in 1..data.totalWeeks && it.activeInWeek(week) }.forEach { course ->
            val col = (course.weekday - 1).coerceIn(0, 6)
            val r0 = (course.startPeriod - 1).coerceIn(0, rows - 1)
            val r1 = (course.endPeriod - 1).coerceIn(r0, rows - 1)
            val x = left + col * colW
            val y0 = gridTop + r0 * cellH
            val y1 = gridTop + (r1 + 1) * cellH
            val bg = PASTEL[Math.floorMod(course.colorIndex, PASTEL.size)]
            val fg = PASTEL_FG[Math.floorMod(course.colorIndex, PASTEL_FG.size)]
            c.drawRoundRect(RectF(x + 1 * s, y0 + 1 * s, x + colW - 1 * s, y1 - 1 * s), 4 * s, 4 * s,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
            val label = course.name.take(if (colW > 28 * s) 4 else 2)
            c.drawText(label, x + colW / 2f, y0 + (y1 - y0).coerceAtMost(cellH * 2) / 2f + 3 * s,
                paint(8f, fg, s, true, Paint.Align.CENTER))
        }
    }

    private fun drawTomorrow(c: Canvas, data: AppData, w: Int, h: Int, s: Float) {
        val date = LocalDate.now().plusDays(1)
        val list = TimeUtils.coursesOn(data, date)
        header(c, data, w, s, "明天 / ${TimeUtils.dayPrefix(date)}", TimeUtils.compactDate(date))
        if (list.isEmpty()) {
            c.drawText(if (data.courses.isEmpty()) "尚未导入课表" else "明天没有课", 16 * s, 64 * s, paint(16f, INK, s, true))
            c.drawText("可以安排自己的时间啦", 16 * s, 84 * s, paint(11f, DIM, s))
            return
        }
        list.take(2).forEachIndexed { i, course ->
            val y = 54 * s + i * 32 * s
            c.drawText(TimeUtils.courseTimeLabel(course, data), 14 * s, y, paint(10f, DIM, s))
            c.drawRoundRect(RectF(96 * s, y - 11 * s, 100 * s, y + 3 * s), 2 * s, 2 * s,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PASTEL_FG[Math.floorMod(course.colorIndex, PASTEL_FG.size)] })
            c.drawText(course.name, 108 * s, y, paint(13f, INK, s, true))
            c.drawText(course.room, 108 * s, y + 15 * s, paint(10f, DIM, s))
        }
        if (list.size > 2) {
            c.drawText("共 ${list.size} 节课", w - 14 * s, h - 12 * s, paint(10f, DIM, s, false, Paint.Align.RIGHT))
        }
    }

    private fun drawNext(c: Canvas, data: AppData, w: Int, h: Int, s: Float) {
        val today = LocalDate.now()
        val list = TimeUtils.coursesOn(data, today)
        header(c, data, w, s, "今天 / ${TimeUtils.dayPrefix(today)}", TimeUtils.weekLabel(data, today))
        val next = TimeUtils.currentOrNext(list, java.time.LocalTime.now(), data)
        if (next == null) {
            c.drawText(emptyMessage(data, list), 12 * s, h * 0.48f, paint(14f, INK, s, true))
            return
        }
        c.drawText(next.name, 12 * s, h * 0.44f, paint(13f, INK, s, true))
        c.drawText(TimeUtils.courseTimeLabel(next, data), 12 * s, h * 0.44f + 18 * s, paint(11f, INK, s))
        c.drawText(next.room, 12 * s, h * 0.44f + 34 * s, paint(10f, DIM, s))
        c.drawLine(12 * s, 28 * s, 34 * s, 28 * s, Paint().apply { color = ACCENT; strokeWidth = 2 * s })
    }
}
