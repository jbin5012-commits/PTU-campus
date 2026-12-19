package com.ptu.campus.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.ptu.campus.data.Repository
import com.ptu.campus.util.TimeUtils
import java.time.ZoneId

/**
 * 本地提醒排程：
 * - 作业：未提交且未截止的，按截止时间排序取最近 8 条，按用户设置的提前量提醒（默认 1 小时，可改为提前一天等）；
 * - 考试：未开考的，按开考时间排序取最近 8 场，同样按用户设置的提前量提醒；
 * - 提前量为 0 表示关闭该类提醒；
 * - 每次重排先取消旧的全部槽位，再写入新槽位（AlarmManager.RTC_WAKEUP + setAndAllowWhileIdle，休眠也触发）。
 */
object ReminderScheduler {
    private const val BASE_ASSIGN = 4200
    private const val BASE_EXAM = 4400
    private const val MAX_ASSIGN = 8
    private const val MAX_EXAM = 8

    fun rescheduleAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val data = Repository(context).load()
        val now = System.currentTimeMillis()

        for (i in 0 until MAX_ASSIGN) am.cancel(pending(context, BASE_ASSIGN + i, null))
        for (i in 0 until MAX_EXAM) am.cancel(pending(context, BASE_EXAM + i, null))

        val assignLead = data.assignmentLeadMinutes.coerceAtLeast(0)
        if (assignLead > 0) {
            val leadMs = assignLead * 60_000L
            TimeUtils.pendingAssignments(data).filter { it.dueAt > now }.take(MAX_ASSIGN).forEachIndexed { i, a ->
                val triggerAt = maxOf(now + 5000L, a.dueAt - leadMs)
                val intent = Intent(context, ReminderReceiver::class.java)
                    .putExtra("title", "作业提醒 · ${a.subject}")
                    .putExtra("text", "《${a.title}》将于 ${TimeUtils.dueLabel(a.dueAt)} 截止")
                    // 带上条目 id：点通知直达统一待办并高亮该条，而不是只打开列表。
                    .putExtra("route", "assignment:${a.id}")
                runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending(context, BASE_ASSIGN + i, intent)) }
            }
        }

        val examLead = data.examLeadMinutes.coerceAtLeast(0)
        if (examLead > 0) {
            val leadMs = examLead * 60_000L
            val exams = data.exams.mapNotNull { e ->
                val startAt = TimeUtils.examDateTime(e.date, e.start)
                    ?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: return@mapNotNull null
                if (startAt <= now) null else e to startAt
            }.sortedBy { it.second }.take(MAX_EXAM)
            exams.forEachIndexed { i, (e, startAt) ->
                val triggerAt = maxOf(now + 5000L, startAt - leadMs)
                val intent = Intent(context, ReminderReceiver::class.java)
                    .putExtra("title", "考试提醒 · ${e.name}")
                    .putExtra("text", "${e.date} ${e.start}-${e.end} 在 ${e.room} 开考（座位 ${e.seat.ifEmpty { "待定" }}）")
                    .putExtra("route", "exam:${e.id}")
                runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending(context, BASE_EXAM + i, intent)) }
            }
        }
    }

    private fun pending(context: Context, requestCode: Int, intent: Intent?): PendingIntent {
        val i = intent ?: Intent(context, ReminderReceiver::class.java)
        return PendingIntent.getBroadcast(
            context, requestCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
