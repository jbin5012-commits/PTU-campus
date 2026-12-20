package com.ptu.campus.data

import android.content.Context

/**
 * 激活记录的本地存储（v1.7.0）。
 *
 * 只存 `{code, activated_at, expires_at_ts}` 和上一次静默校验的时间戳；
 * 不存 note 等后台备注（那些不参与任何逻辑，也不该出现在用户设备上）。
 */
class ActivationStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun record(): Activation.Record? = Activation.Record.fromJson(prefs.getString(KEY_RECORD, null))

    fun save(record: Activation.Record) {
        prefs.edit().putString(KEY_RECORD, record.toJson()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_RECORD).apply()
    }

    /** 按本地有效期判断是否放行（离线可用）。到点即失效，不依赖网络。 */
    fun isActive(nowSec: Long = System.currentTimeMillis() / 1_000L): Boolean =
        record()?.activeAt(nowSec) == true

    fun lastCheckAt(): Long = prefs.getLong(KEY_LAST_CHECK_AT, 0L)

    fun markChecked(at: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_CHECK_AT, at).apply()
    }

    /** 距上次静默校验是否已经超过 [Activation.MIN_CHECK_INTERVAL_MS]。 */
    fun mayCheckSilently(
        now: Long = System.currentTimeMillis(),
        lastAt: Long = lastCheckAt(),
    ): Boolean = now - lastAt >= Activation.MIN_CHECK_INTERVAL_MS

    companion object {
        const val PREF_NAME = "ptu_activation"
        const val KEY_RECORD = "record"
        const val KEY_LAST_CHECK_AT = "last_check_at"
    }
}
