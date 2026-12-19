package com.ptu.campus.util

import com.ptu.campus.data.Course
import com.ptu.campus.shared.TimetableImport
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Android compatibility wrapper around the shared KMP parser.
 *
 * The actual JSON / CSV parsing and week rules live in :shared so the SwiftUI
 * client accepts exactly the same timetable files as the Android app.
 */
object TimetableImporter {
    data class Result(val courses: List<Course>, val errors: List<String>)

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun parse(text: String, source: String): Result {
        val batch = TimetableImport.parse(text)
        return Result(
            courses = batch.lessons.mapIndexed { index, lesson ->
                Course(
                    id = "",
                    name = lesson.name,
                    teacher = lesson.teacher,
                    room = lesson.room,
                    weekday = lesson.weekday,
                    startPeriod = lesson.startPeriod,
                    endPeriod = lesson.endPeriod,
                    weekStart = lesson.weekStart,
                    weekEnd = lesson.weekEnd,
                    parity = lesson.parity,
                    source = source,
                    colorIndex = index % 10,
                    weeks = parseWeeksCsv(lesson.weeksCsv),
                    labCenter = lesson.labCenter,
                    labProject = lesson.labProject,
                    labGroup = lesson.labGroup,
                )
            },
            errors = batch.errors,
        )
    }

    private fun parseWeeksCsv(csv: String): List<Int> =
        csv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }

    /** 从给定的教务/学习通数据地址抓取（需要本人 Cookie 或公开导出地址）。 */
    fun fetch(url: String, cookie: String, source: String): Result {
        if (url.isBlank()) return Result(emptyList(), listOf("请填写数据地址"))
        return try {
            val req = Request.Builder().url(url.trim()).apply {
                if (cookie.isNotBlank()) header("Cookie", cookie.trim())
                header("User-Agent", "PTUCampus/1.0")
            }.build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return Result(emptyList(), listOf("HTTP ${resp.code}：拉取失败（${resp.message}）"))
                parse(body, source)
            }
        } catch (e: Exception) {
            Result(emptyList(), listOf("拉取失败：${e.javaClass.simpleName} ${e.message ?: ""}"))
        }
    }
}
