package com.ptu.campus.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ptu.campus.MainActivity
import com.ptu.campus.data.AppData
import com.ptu.campus.notify.NotifTheme
import org.json.JSONArray
import org.json.JSONObject

/**
 * 数据变化提醒的本机实现：保存基线、去重、发通知。
 *
 * 规则：
 *  - 首次同步只建立基线，不通知；
 *  - 每条变化有稳定 id，发过一次就记进本机「已通知」集合，重复同步 / 重启 / 后台重跑都不会再发；
 *  - 总开关或分类开关关闭时仍然更新基线与已通知集合，这样重新开启不会补发一堆旧变化；
 *  - 只在本机处理，不上传任何内容。
 */
object ChangeAlerts {
    private const val PREFS = "ptu_change_alerts"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_BASELINE = "baseline"
    private const val KEY_NOTIFIED = "notified"
    private const val MAX_NOTIFIED = 400
    const val CHANNEL_ID = "ptu_changes"
    private val LOCK = Any()

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ENABLED, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, on).apply()
        if (!on) runCatching { NotificationManagerCompat.from(ctx).cancelAll() }
    }

    fun isKindEnabled(ctx: Context, kind: ChangeKind): Boolean =
        prefs(ctx).getBoolean("kind_${kind.key}", true)

    fun setKindEnabled(ctx: Context, kind: ChangeKind, on: Boolean) {
        prefs(ctx).edit().putBoolean("kind_${kind.key}", on).apply()
    }

    /** 是否已经建立过基线（用于界面提示「首次同步不会通知」）。 */
    fun hasBaseline(ctx: Context): Boolean = prefs(ctx).getString(KEY_BASELINE, null) != null

    /** 丢弃基线，下次同步重新建立（清空数据 / 换账号时调用）。 */
    fun resetBaseline(ctx: Context) {
        prefs(ctx).edit().remove(KEY_BASELINE).remove(KEY_NOTIFIED).apply()
    }

    /**
     * 每完成一次同步后调用：建立 / 更新基线，并把「新出现的且没通知过」的变化推送出去。
     *
     * @return 本次真正推送出去的事件
     */
    fun check(ctx: Context, data: AppData, now: Long = System.currentTimeMillis()): List<ChangeEvent> {
        synchronized(LOCK) {
            return runCatching { checkLocked(ctx, data, now) }.getOrDefault(emptyList())
        }
    }

    private fun checkLocked(ctx: Context, data: AppData, now: Long): List<ChangeEvent> {
        val p = prefs(ctx)
        val baseline = decodeSnapshot(p.getString(KEY_BASELINE, null))
        val current = ChangeDetector.Snapshot(
            courses = ChangeDetector.courseSnapshot(data.courses),
            exams = ChangeDetector.examSnapshot(data.exams),
            assignments = ChangeDetector.assignmentSnapshot(data.assignments),
            grades = ChangeDetector.gradeSnapshot(data.grades),
        )
        // 无论是否通知，先把基线推到最新：下次比较只针对「这次之后」的变化
        p.edit().putString(KEY_BASELINE, encodeSnapshot(current)).apply()
        if (baseline == null) return emptyList() // 首次同步只建基线

        val candidates = ChangeDetector.diffAll(baseline, current, data.assignments, data.grades, now)
        if (candidates.isEmpty()) return emptyList()

        val notified = decodeNotified(p.getString(KEY_NOTIFIED, null)).toMutableSet()
        val fresh = candidates.filter { it.id !in notified }
        if (fresh.isEmpty()) return emptyList()
        // 不论是否允许通知都记为「已通知」，避免开启开关后补发历史变化
        notified.addAll(fresh.map { it.id })
        p.edit().putString(KEY_NOTIFIED, encodeNotified(notified)).apply()

        if (!isEnabled(ctx)) return emptyList()
        val allowed = fresh.filter { isKindEnabled(ctx, it.kind) }
        if (allowed.isEmpty()) return emptyList()
        val sent = post(ctx, allowed)
        return sent
    }

    /** 每类最多 [ChangeDetector.MAX_PER_KIND] 条，其余合并成一条汇总。 */
    private fun post(ctx: Context, events: List<ChangeEvent>): List<ChangeEvent> {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return emptyList()
        ensureChannel(nm)
        val sent = ArrayList<ChangeEvent>()
        events.groupBy { it.kind }.forEach { (kind, list) ->
            list.take(ChangeDetector.MAX_PER_KIND).forEach { e -> if (notifyOne(ctx, e)) sent.add(e) }
            val rest = list.size - ChangeDetector.MAX_PER_KIND
            if (rest > 0) {
                val summary = ChangeEvent(
                    id = "${kind.key}|summary|${list.first().id}",
                    kind = kind,
                    title = "${kind.label}还有 $rest 条变化",
                    body = "点击查看${kind.label}列表",
                    route = kind.fallbackRoute,
                )
                if (notifyOne(ctx, summary)) sent.add(summary)
            }
        }
        return sent
    }

    // Lint 看不到 canNotify() 里的权限检查，这里显式声明：未授权时直接返回，不会调用 notify。
    @android.annotation.SuppressLint("MissingPermission")
    private fun notifyOne(ctx: Context, e: ChangeEvent): Boolean {
        // Android 13+ 通知属于运行时权限：没有授权就静默跳过，绝不因为发不出通知而崩溃。
        if (!canNotify(ctx)) return false
        val launch = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("route", e.route)
        }
        val code = e.id.hashCode() and 0x7FFFFFFF
        val contentIntent = PendingIntent.getActivity(
            ctx, code, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotifTheme.build(
            ctx = ctx,
            channelId = CHANNEL_ID,
            title = e.title,
            text = e.body,
            bigText = e.body,
            contentIntent = contentIntent,
            priority = NotificationCompat.PRIORITY_DEFAULT,
            category = NotificationCompat.CATEGORY_STATUS,
        )
        // 同一条变化沿用同一个通知 id：即使用户没点掉，也不会堆出重复卡片
        return runCatching {
            NotificationManagerCompat.from(ctx).notify(code, n)
            true
        }.getOrElse { false }
    }

    /** 通知权限是否可用；低版本系统默认可用。 */
    fun canNotify(ctx: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                ctx, android.Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        }
    }.getOrDefault(false)

    private fun ensureChannel(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val ch = NotificationChannel(CHANNEL_ID, "数据变化提醒", NotificationManager.IMPORTANCE_DEFAULT)
        ch.description = "课表、考试、作业、成绩发生变化时的本地提醒（首次同步不会提醒）"
        nm.createNotificationChannel(ch)
    }

    // ---------------- 持久化 ----------------

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun encodeSnapshot(s: ChangeDetector.Snapshot): String = JSONObject().apply {
        put("courses", JSONObject(s.courses))
        put("exams", JSONObject(s.exams))
        put("assignments", JSONArray(s.assignments.toList()))
        put("grades", JSONArray(s.grades.toList()))
    }.toString()

    private fun decodeSnapshot(text: String?): ChangeDetector.Snapshot? {
        if (text.isNullOrBlank()) return null
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        fun map(key: String): Map<String, String> {
            val o = root.optJSONObject(key) ?: return emptyMap()
            val out = LinkedHashMap<String, String>()
            o.keys().forEach { k -> out[k] = o.optString(k) }
            return out
        }
        fun set(key: String): Set<String> {
            val a = root.optJSONArray(key) ?: return emptySet()
            val out = LinkedHashSet<String>()
            for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
            return out
        }
        return ChangeDetector.Snapshot(
            courses = map("courses"),
            exams = map("exams"),
            assignments = set("assignments"),
            grades = set("grades"),
        )
    }

    private fun encodeNotified(ids: Set<String>): String =
        JSONArray(ids.toList().takeLast(MAX_NOTIFIED)).toString()

    private fun decodeNotified(text: String?): Set<String> {
        if (text.isNullOrBlank()) return emptySet()
        val a = runCatching { JSONArray(text) }.getOrNull() ?: return emptySet()
        val out = LinkedHashSet<String>()
        for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
        return out
    }
}
