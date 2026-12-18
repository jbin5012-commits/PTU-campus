package com.ptu.campus.notify

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.ptu.campus.R
import com.ptu.campus.data.Repository
import com.ptu.campus.ui.normalizedStyleId
import com.ptu.campus.ui.paperNotifActionRes
import com.ptu.campus.ui.paperNotifCardRes
import com.ptu.campus.ui.paletteFor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 系统通知主题：与 App 内的两套设计（晴空蓝 / 学院红）及深色模式保持一致。
 *
 * - 读取 Repository 里的 themeMode / uiStyle，跟随系统深色时按系统 uiMode 解析；
 * - 通知卡片用自定义 RemoteViews：圆角渐变底 + 主题描边 + 主题色圆角图标 + 主题色文字层级；
 * - 状态栏小图标通过 setColor(accent) 让系统着色为当前主题主色。
 * 颜色全部来自 [paletteFor]，主题切换后下一条通知立即生效。
 */
object NotifTheme {
    data class Tokens(
        val style: String,
        val dark: Boolean,
        val accent: Int,
        val accentEnd: Int,
        val onAccent: Int,
        val text: Int,
        val dim: Int,
    )

    fun resolve(ctx: Context): Tokens {
        val data = runCatching { Repository(ctx).load() }.getOrNull()
        val mode = data?.themeMode ?: "system"
        val style = normalizedStyleId(data?.uiStyle ?: "sky")
        val dark = when (mode) {
            "light" -> false
            "dark" -> true
            else -> (ctx.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        val p = paletteFor(style, dark)
        return Tokens(
            style = style,
            dark = dark,
            accent = p.accent.toArgbInt(),
            accentEnd = p.accentEnd.toArgbInt(),
            onAccent = p.onAccent.toArgbInt(),
            text = p.text.toArgbInt(),
            dim = p.textDim.toArgbInt(),
        )
    }

    private fun androidx.compose.ui.graphics.Color.toArgbInt(): Int = android.graphics.Color.argb(
        (alpha * 255f + 0.5f).toInt(), (red * 255f + 0.5f).toInt(), (green * 255f + 0.5f).toInt(), (blue * 255f + 0.5f).toInt(),
    )

    fun cardBgRes(t: Tokens): Int = when {
        paperNotifCardRes(t.style, t.dark) != null -> paperNotifCardRes(t.style, t.dark)!!
        t.style == "campus" && t.dark -> R.drawable.notif_bg_campus_dark
        t.style == "campus" -> R.drawable.notif_bg_campus_light
        t.dark -> R.drawable.notif_bg_sky_dark
        else -> R.drawable.notif_bg_sky_light
    }

    fun actionBgRes(t: Tokens): Int = when {
        paperNotifActionRes(t.style, t.dark) != null -> paperNotifActionRes(t.style, t.dark)!!
        t.style == "campus" && t.dark -> R.drawable.notif_action_campus_dark
        t.style == "campus" -> R.drawable.notif_action_campus_light
        t.dark -> R.drawable.notif_action_sky_dark
        else -> R.drawable.notif_action_sky_light
    }

    /** 主题色圆角方形图标：主题渐变底 + 白色课表卡片线稿。 */
    fun iconBitmap(ctx: Context, t: Tokens): Bitmap {
        val px = (40 * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val f = px.toFloat()
        val radius = f * 0.28f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, f, f, t.accent, t.accentEnd, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(0f, 0f, f, f), radius, radius, paint)
        // 顶部高光
        paint.shader = LinearGradient(0f, 0f, 0f, f * 0.55f, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(0f, 0f, f, f), radius, radius, paint)
        // 白色课表卡片
        paint.shader = null
        paint.color = 0xFFFFFFFF.toInt()
        val l = f * 0.27f
        val tp = f * 0.30f
        val r = f * 0.73f
        val b = f * 0.74f
        c.drawRoundRect(RectF(l, tp, r, b), f * 0.08f, f * 0.08f, paint)
        // 卡片内的主题色刻线（两行两列圆点）
        paint.color = t.accent
        val dot = f * 0.045f
        for (row in 0 until 2) for (col in 0 until 2) {
            val cx = l + (r - l) * (0.30f + col * 0.40f)
            val cy = tp + (b - tp) * (0.42f + row * 0.30f)
            c.drawCircle(cx, cy, dot, paint)
        }
        paint.color = t.accent
        c.drawRoundRect(RectF(l + (r - l) * 0.18f, tp + (b - tp) * 0.16f, r - (r - l) * 0.18f, tp + (b - tp) * 0.24f), dot, dot, paint)
        return bmp
    }

    /**
     * 构建一条主题化通知。
     * @param bigText 展开态正文（默认同 text）
     * @param actions 操作按钮（目前主题样式支持一个主操作胶囊）
     */
    fun build(
        ctx: Context,
        channelId: String,
        title: String,
        text: String,
        contentIntent: PendingIntent? = null,
        ongoing: Boolean = false,
        silent: Boolean = false,
        onlyAlertOnce: Boolean = false,
        autoCancel: Boolean = true,
        bigText: String = text,
        priority: Int? = null,
        category: String? = null,
        action: Pair<String, PendingIntent>? = null,
        foregroundImmediate: Boolean = false,
        showWhen: Boolean = true,
    ): Notification {
        val t = resolve(ctx)
        val time = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date())
        val collapsed = cardView(ctx, t, R.layout.notif_card, title, text, time, action)
        val expanded = cardView(ctx, t, R.layout.notif_card_big, title, bigText, time, action)

        val b = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(t.accent)
            .setColorized(false)
            .setContentTitle(title)
            .setContentText(text)
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setAutoCancel(autoCancel)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setShowWhen(showWhen)
            .setWhen(System.currentTimeMillis())
            .setCategory(category ?: NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(
                if (foregroundImmediate) NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE else NotificationCompat.FOREGROUND_SERVICE_DEFAULT
            )
        if (silent) b.setSilent(true)
        if (priority != null) b.setPriority(priority)
        if (contentIntent != null) b.setContentIntent(contentIntent)
        return b.build()
    }

    private fun cardView(
        ctx: Context,
        t: Tokens,
        layout: Int,
        title: String,
        body: String,
        time: String,
        action: Pair<String, PendingIntent>?,
    ): RemoteViews {
        val rv = RemoteViews(ctx.packageName, layout)
        rv.setImageViewBitmap(R.id.notif_icon, iconBitmap(ctx, t))
        rv.setInt(R.id.notif_root, "setBackgroundResource", cardBgRes(t))
        rv.setTextViewText(R.id.notif_app, "PTU · 校园")
        rv.setTextViewText(R.id.notif_title, title)
        rv.setTextViewText(R.id.notif_text, body)
        rv.setTextViewText(R.id.notif_time, time)
        rv.setTextColor(R.id.notif_app, t.accent)
        rv.setTextColor(R.id.notif_title, t.text)
        rv.setTextColor(R.id.notif_text, t.dim)
        rv.setTextColor(R.id.notif_time, t.dim)
        if (action != null) {
            rv.setViewVisibility(R.id.notif_action, android.view.View.VISIBLE)
            rv.setTextViewText(R.id.notif_action, action.first)
            rv.setTextColor(R.id.notif_action, t.onAccent)
            rv.setInt(R.id.notif_action, "setBackgroundResource", actionBgRes(t))
            rv.setOnClickPendingIntent(R.id.notif_action, action.second)
        } else {
            rv.setViewVisibility(R.id.notif_action, android.view.View.GONE)
        }
        return rv
    }

    @Suppress("unused")
    private fun highlight(text: String, color: Int): CharSequence {
        val s = SpannableString(text)
        s.setSpan(ForegroundColorSpan(color), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    @Suppress("unused")
    private val bold: Typeface = Typeface.DEFAULT_BOLD
}
