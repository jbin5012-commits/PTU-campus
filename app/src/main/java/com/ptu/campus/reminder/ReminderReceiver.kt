package com.ptu.campus.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ptu.campus.MainActivity
import com.ptu.campus.notify.NotifTheme

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "PTU 提醒"
        val text = intent.getStringExtra("text") ?: return
        val route = intent.getStringExtra("route")
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "作业与考试提醒", NotificationManager.IMPORTANCE_DEFAULT)
            ch.description = "作业截止 / 考试开考前的本地提醒，卡片样式跟随当前主题"
            ch.enableVibration(true)
            nm.createNotificationChannel(ch)
        }
        // 点击通知直达对应页面（作业 / 考试）
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (route != null) putExtra("route", route)
        }
        val contentIntent = PendingIntent.getActivity(
            context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // 卡片颜色 / 圆角 / 图标跟随 App 当前主题（晴空蓝 / 学院红，浅色 / 深色）
        val n = NotifTheme.build(
            ctx = context,
            channelId = CHANNEL_ID,
            title = title,
            text = text,
            bigText = text,
            contentIntent = contentIntent,
            priority = NotificationCompat.PRIORITY_DEFAULT,
            category = NotificationCompat.CATEGORY_REMINDER,
        )
        runCatching { NotificationManagerCompat.from(context).notify((System.currentTimeMillis() % 100000).toInt(), n) }
    }

    companion object {
        const val CHANNEL_ID = "ptu_reminders"
    }
}
