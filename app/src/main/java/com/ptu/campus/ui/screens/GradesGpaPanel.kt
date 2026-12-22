package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.Grade
import com.ptu.campus.shared.jw.GpaCalculator
import com.ptu.campus.shared.jw.JwGradeRow
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Segmented
import java.util.Locale

/**
 * 成绩页的「绩点同步计算」面板。
 *
 * 存在的理由：成绩页原来那行「总绩点」是把教务返回的 `jd` 直接做算术平均
 * （`grades.mapNotNull { it.gpa.toDoubleOrNull() }.average()`）。这有两处硬伤：
 *
 *  1. 教务并不是每门课都给 `jd`——五级制、缺考、部分选修常常是空的。`mapNotNull` 把这些课
 *     静默跳过，于是「总绩点」既不是学分加权，也不是真正的全口径平均，只是「有值的那些课的
 *     算术平均」，和教务处盖章的数字必然对不上，而且差多少完全不透明。
 *  2. 学分被完全忽略了。一门 6 学分的高数挂科，对总绩点的影响应当远大于 0.5 学分的选修，
 *     算术平均把两者当同一回事。
 *
 * 这里改用 `GpaCalculator` 在本机按学分重算，并把「重算值 vs 教务值」的差额直接摆出来。
 * 差额不是错误提示，而是一个校准信号：一致说明口径对上了；不一致说明有课被教务的 `jd` 漏掉
 * 或者换算规则不同——两种结论对学生都是有用信息，所以永远展示而不是隐藏。
 *
 * 面板本身不发起网络请求：数据由 `GradesScreen` 已有的一次教务查询提供，切换规则只做本地重算，
 * 因此点规则、切换加权方式都是零网络、瞬时完成的。
 */

/** 规则选择与加权开关的持久化键，由页面层写入 SharedPreferences。 */
internal const val GPA_PREFS = "ptu_grades_gpa"
internal const val GPA_KEY_RULE = "rule_key"
internal const val GPA_KEY_WEIGHTED = "weighted"

/**
 * 把成绩页的 [Grade] 转成计算引擎的输入行。
 *
 * 不直接改 `Grade` 的原因：`Grade` 是持久化模型，字段增删要走 codec 与迁移；而引擎需要的是
 * 「原始分数 + 教务绩点」这两列文本，`Grade` 里已经全有了，转换一遍最省事。
 */
internal fun Grade.toJwRow(): JwGradeRow = JwGradeRow(
    id = "",
    name = name,
    code = code,
    credit = credit,
    score = score,
    gpa = gpa,
    category = category,
    nature = nature,
    term = term,
    examType = examType,
)

/** 教务里缺省的 term 统一显示成「未标注学期」，避免出现空标题的分组。 */
private fun termLabel(raw: String): String = raw.trim().ifBlank { "未标注学期" }

/** 四位规约：4.0 / 5.0 制两位小数，百分制保留两位小数（与教务处四舍五入口径一致）。 */
private fun fmt(value: Double?, digits: Int = 2): String =
    if (value == null || value.isNaN() || value.isInfinite()) "—"
    else String.format(Locale.CHINA, "%.${digits}f", value)

/** 差额带符号显示：教务口径下重算高 0.13 就写「+0.13」，低就写「-0.13」。 */
private fun fmtDelta(delta: Double?): String {
    if (delta == null || delta.isNaN() || delta.isInfinite()) return "—"
    val body = String.format(Locale.CHINA, "%.2f", kotlin.math.abs(delta))
    return when {
        kotlin.math.abs(delta) <= 0.005 -> "一致"
        delta > 0 -> "+$body"
        else -> "-$body"
    }
}

@Composable
fun GradesGpaPanel(
    grades: List<Grade>,
    ruleKey: String,
    weighted: Boolean,
    onRuleChange: (String) -> Unit,
    onWeightedChange: (Boolean) -> Unit,
    busy: Boolean,
    onSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens

    // 规则与加权开关由调用方持有（要跨页面重建保持），面板本身无状态，
    // 只有「展开哪一学期」这种纯视图状态留在本地。
    val rule = remember(ruleKey) { GpaCalculator.ruleFor(ruleKey) }
    val report = remember(grades, ruleKey) {
        GpaCalculator.compute(grades.map { it.toJwRow() }, rule)
    }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }

    val bucket = report.overall
    val headline = if (report.rule.mode.isGpa) report.rule.mode.short else "加权分"
    val primary = bucket.gpa
    val secondary = bucket.mean

    PtuCard(modifier.fillMaxWidth()) {
        // ---- 标题行 ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("绩点同步计算", fontSize = t.type.body, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(2.dp))
                Text(
                    "按学分重算 · ${report.rule.mode.label}",
                    fontSize = t.type.caption, color = p.textDim,
                )
            }
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = p.accent,
                )
            } else {
                TextButton(onClick = onSync, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("同步计算", color = p.accent, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(t.spacing.md))

        // ---- 主数字 ----
        if (report.isEmpty) {
            Text(
                "本地还没有可计算的成绩，先点上方「查询成绩」从教务拉一次。",
                fontSize = t.type.caption, color = p.textDim, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(t.spacing.sm))
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    fmt(if (weighted) primary else secondary),
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.accent,
                )
                Spacer(Modifier.size(t.spacing.sm))
                Text(
                    headline,
                    fontSize = t.type.caption,
                    color = p.textDim,
                    modifier = Modifier.padding(bottom = 7.dp),
                )
            }
            Spacer(Modifier.height(t.spacing.xs))
            Text(
                "已计入 ${bucket.counted} 门 · ${fmt(bucket.credits, 1)} 学分 · " +
                    "及格 ${bucket.passed} / 不及格 ${bucket.failed}",
                fontSize = t.type.caption, color = p.textDim,
            )
        }

        // ---- 加权 / 平均 ----
        if (!report.isEmpty) {
            Spacer(Modifier.height(t.spacing.md))
            Segmented(
                options = listOf("学分加权", "算术平均"),
                selected = if (weighted) 0 else 1,
                onSelect = { onWeightedChange(it == 0) },
                modifier = Modifier.fillMaxWidth(),
            )

            // ---- 与教务口径的差额 ----
            val m = report.match
            if (m.serverGpa != null) {
                Spacer(Modifier.height(t.spacing.sm))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(t.radii.small))
                        .background(if (m.agrees) p.greenSoft else p.amberSoft)
                        .padding(horizontal = t.spacing.sm, vertical = t.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = if (m.agrees) p.green else p.amber,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        "教务口径 ${fmt(m.serverGpa)} · 重算 ${fmtDelta(m.delta)}" +
                            if (m.agrees) "" else "（有课程未被教务计入绩点，或换算规则不同）",
                        fontSize = 11.sp,
                        color = if (m.agrees) p.green else p.amber,
                        lineHeight = 16.sp,
                    )
                }
            }
            if (report.unscored > 0) {
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "另有 ${report.unscored} 门没有可识别分数（缺考 / 缓考 / 无成绩），未计入。",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                )
            }
        }

        // ---- 换算规则 ----
        Spacer(Modifier.height(t.spacing.md))
        Text("换算规则", fontSize = t.type.eyebrow, color = p.textDim, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(t.spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            GpaCalculator.RULES.forEach { r ->
                PillChip(
                    text = r.mode.short,
                    selected = GpaCalculator.keyOf(rule) == GpaCalculator.keyOf(r),
                    onClick = { onRuleChange(GpaCalculator.keyOf(r)) },
                )
            }
        }

        // ---- 按学期 ----
        if (report.terms.size > 1) {
            Spacer(Modifier.height(t.spacing.md))
            Text("按学期", fontSize = t.type.eyebrow, color = p.textDim, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(t.spacing.xs))
            report.terms.forEach { term ->
                val name = termLabel(term.name)
                val open = name in expanded
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(t.radii.small))
                        .clickable {
                            expanded = if (open) expanded - name else expanded + name
                        }
                        .padding(vertical = t.spacing.sm, horizontal = t.spacing.xs),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name, fontSize = t.type.caption, color = p.text,
                            fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
                        )
                        Text(
                            fmt(if (weighted) term.bucket.gpa else term.bucket.mean),
                            fontSize = t.type.caption, fontWeight = FontWeight.SemiBold, color = p.accent,
                        )
                        Spacer(Modifier.size(t.spacing.sm))
                        Icon(
                            if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = null, tint = p.textDim, modifier = Modifier.size(18.dp),
                        )
                    }
                    if (open) {
                        Spacer(Modifier.height(t.spacing.xs))
                        term.courses.forEach { c ->
                            CourseLine(
                                name = c.name,
                                credit = c.credit,
                                raw = c.rawScore,
                                gpa = c.gpa,
                                scale = report.scale,
                                dropped = c.excluded,
                                skipReason = c.skipReason,
                                toggleable = false,
                                detailOpen = false,
                            )
                        }
                    }
                }
            }
        }

        // ---- 全部课程明细 ----
        if (!report.isEmpty) {
            Spacer(Modifier.height(t.spacing.md))
            val allKey = "__all__"
            val allOpen = allKey in expanded
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch)
                    .clickable { expanded = if (allOpen) expanded - allKey else expanded + allKey },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "计算明细（${report.courses.size} 门）",
                    fontSize = t.type.eyebrow, color = p.textDim,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                )
                Icon(
                    if (allOpen) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null, tint = p.textDim, modifier = Modifier.size(18.dp),
                )
            }
            if (allOpen) {
                Spacer(Modifier.height(t.spacing.xs))
                report.courses.forEach { c ->
                    CourseLine(
                        name = c.name,
                        credit = c.credit,
                        raw = c.rawScore,
                        gpa = c.gpa,
                        scale = report.scale,
                        dropped = c.excluded,
                        skipReason = c.skipReason,
                        toggleable = false,
                        detailOpen = false,
                    )
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "学分 × 绩点 ÷ 总学分 = 加权绩点。重修同课程号只计等效分最高的一条，" +
                        "其余在明细里标灰，避免同一门课的学分被算两次。",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                )
            }
        }
    }
}

/**
 * 一门课的明细行。
 *
 * [dropped] 是重修去重挤掉的行，[skipReason] 是「无学分 / 缺考」这类不计入的原因。两者都保留可见
 * 而不是直接过滤掉——学生看到「这门课没算进去」时最需要的正是原因，否则只会以为算错了。
 */
@Composable
private fun CourseLine(
    name: String,
    credit: Double,
    raw: String,
    gpa: Double?,
    scale: Double,
    dropped: Boolean,
    skipReason: String,
    toggleable: Boolean,
    detailOpen: Boolean,
) {
    val p = PtuTheme.palette
    val dim = dropped || gpa == null
    // 先落到非空局部量：`when` 的分支不会因为上面那个 if 就智能转换 gpa。
    val g = if (scale > 0.0) gpa else null
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                name,
                fontSize = 12.sp,
                color = if (dim) p.textDim else p.text,
                maxLines = if (detailOpen) 4 else 1,
            )
            val tail = buildString {
                append(raw.ifBlank { "—" })
                append(" 分")
                if (credit > 0) append(" · ${fmt(credit, 1)} 学分")
                if (dropped) append(" · 重修已去重")
                if (skipReason.isNotBlank()) append(" · $skipReason")
            }
            Text(tail, fontSize = 10.sp, color = p.textDim)
        }
        Text(
            if (g == null) "—" else fmt(g),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = when {
                dim -> p.textDim
                g == null -> p.textDim
                g >= 3.0 * scale / 4.0 -> p.green
                g < 1.0 * scale / 4.0 -> p.danger
                else -> p.text
            },
            textAlign = TextAlign.End,
        )
    }
}
