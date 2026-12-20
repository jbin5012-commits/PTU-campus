package com.ptu.campus.shared.chaoxing

/** 学习通（超星）课程卡片。 */
data class CxCourse(
    val courseId: String,
    val classId: String,
    val name: String,
    val teacher: String = "",
)

/**
 * 学习通作业。
 *
 * - `submitted = false`：列表里 status=1（「做作业」），`dueAt` 需另取详情页；
 * - `submitted = true`：status=3/4（待批阅 / 已完成），`dueAt` 取列表日期。
 */
data class CxAssignment(
    val id: String,
    val subject: String,
    val title: String,
    val dueAt: Long,
    val submitted: Boolean = false,
    /** taskrefId，用于详情页去重；没有则为空。 */
    val taskRef: String = "",
    /** 详情页相对路径（含 enc_task），用于取真实截止时间。 */
    val detailPath: String = "",
    /** 已提交时的得分文本，未提交为空。 */
    val score: String = "",
    /** 列表里显示的日期文本（可能是「长期有效」或提交日期）。 */
    val listDate: String = "",
)

/** 学习通考试。列表接口只返回「已发布任务」，status=3/4 都表示已交卷。 */
data class CxExam(
    val id: String,
    val name: String,
    val subject: String,
    val startAt: Long,
    val endAt: Long,
    val room: String,
)

/** 一次同步的结果；课程拉取失败也算失败，但单课程失败只进 `errors`。 */
data class CxSyncOutcome(
    val ok: Boolean,
    val assignments: List<CxAssignment>,
    val exams: List<CxExam>,
    val courses: List<CxCourse>,
    val errors: List<String>,
    val syncedAt: Long,
)

/** 登录结果。 */
data class CxLoginOutcome(val ok: Boolean, val message: String)
