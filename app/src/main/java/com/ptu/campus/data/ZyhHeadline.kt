package com.ptu.campus.data

/**
 * 志愿汇入口摘要：给「学校功能」卡片用的一句话，例如
 * 「总时长 12.5h · 信用 10h · 荣誉 2.5h」。
 *
 * 规则与 [SecondClassSummary] 一致：没同步过或会话失效返回空串，
 * 让调用方回退到「未登录 · 点此登录」。
 */
object ZyhHeadline {
    fun text(d: ZyhData): String {
        if (!d.synced) return ""
        if (d.sessionValid == false) return ""
        val s = d.summary
        val parts = mutableListOf<String>()
        parts += "总时长 ${fmt(s.total)}h"
        if (s.system > 0) parts += "信用 ${fmt(s.system)}h"
        if (s.history > 0) parts += "荣誉 ${fmt(s.history)}h"
        return parts.joinToString(" · ")
    }

    private fun fmt(v: Double): String =
        if (v % 1.0 == 0.0) v.toLong().toString() else String.format("%.1f", v)
}
