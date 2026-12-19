package com.ptu.campus.cpdaily

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.ptu.campus.MainActivity
import com.ptu.campus.notify.NotifTheme

/** 结果通知：签到成功 / 需要人工处理时弹一条，点击直达今日校园模块。 */
object CpdailyNotifier {
    const val RESULT_CHANNEL = "ptu_cpdaily_result"
    private const val RESULT_ID = 4401

    fun result(ctx: Context, title: String, text: String) {
        val app = ctx.applicationContext
        runCatching {
            val nm = app.getSystemService(NotificationManager::class.java) ?: return
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val ch = NotificationChannel(RESULT_CHANNEL, "今日校园查寝提醒", NotificationManager.IMPORTANCE_HIGH)
                ch.description = "查寝时段提醒，以及签到成功或失败时的通知"
                nm.createNotificationChannel(ch)
            }
            val intent = Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("route", "cpdaily")
            }
            val pi = PendingIntent.getActivity(
                app, 44, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotifTheme.build(
                ctx = app,
                channelId = RESULT_CHANNEL,
                title = title,
                text = text.lineSequence().firstOrNull().orEmpty(),
                bigText = text,
                contentIntent = pi,
                ongoing = false,
                silent = false,
                autoCancel = true,
                priority = NotificationCompat.PRIORITY_HIGH,
                category = NotificationCompat.CATEGORY_MESSAGE,
            )
            nm.notify(RESULT_ID, n)
        }
    }
}
