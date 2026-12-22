package com.ptu.campus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.util.TimeUtils

/**
 * 节次时间自定义：每节起止时间可编辑，V1 课表页与 V2 主壳的日程页共用这一份面板。
 *
 * - 改某一节的「开始」：本节时长不变，结束时间跟着走；后面各节整体顺延同样分钟数。
 * - 改某一节的「结束」：只改这一节时长，后面各节仍按结束时间的位移整体顺延。
 * - 输入框各自保留输入原文（`08:` 这种半截输入不会被打断成格式化后的值），
 *   只有解析出完整 HH:mm 且整张表校验通过才更新预览；保存前再整体校验一遍。
 * 纯计算与校验在 TimeUtils.editPeriodStart / editPeriodEnd / validPeriodRows，这里只做状态编排。
 *
 * @param initial 每节 "HH:mm-HH:mm"；空表回落到默认节次表。
 * @param onSave 已通过校验的整表，每节 "HH:mm-HH:mm"，下标 0 为第 1 节。
 */
@Composable
fun PeriodTimesDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val seed = remember(initial) {
        val parsed = initial.map { TimeUtils.decodePeriod(it) }
        if (parsed.none { it != null }) {
            TimeUtils.PERIOD_TIMES
        } else {
            // 数据里缺失 / 损坏的节次：编辑框给出同下标的默认值，保存后补全；尾部多余空行直接丢掉。
            parsed.mapIndexed { i, row -> row ?: TimeUtils.PERIOD_TIMES.getOrNull(i) ?: ("" to "") }
                .dropLastWhile { it.first.isBlank() || it.second.isBlank() }
        }
    }
    var rows by remember(initial) { mutableStateOf(seed) }
    var drafts by remember(initial) { mutableStateOf(seed.flatMap { (s, e) -> listOf(s, e) }) }
    var err by remember { mutableStateOf("") }

    fun commit(index: Int, isStart: Boolean, raw: String) {
        val slot = index * 2 + if (isStart) 0 else 1
        val cleaned = raw.filter { it.isDigit() || it == ':' }.take(5)
        drafts = drafts.toMutableList().also { it[slot] = cleaned }
        err = ""
        if (TimeUtils.minutesOf(cleaned) == null) return // 还没输完，保留原文，等下一键
        val next = if (isStart) {
            TimeUtils.editPeriodStart(rows, index, cleaned)
        } else {
            TimeUtils.editPeriodEnd(rows, index, cleaned)
        }
        if (next == null) {
            err = if (isStart) {
                "第${index + 1}节改到 $cleaned 后与上一节重叠或越过 24:00，请调整后再保存"
            } else {
                "第${index + 1}节的结束时间必须晚于开始时间，且后续节次不能越过 24:00"
            }
            return
        }
        rows = next
        drafts = drafts.toMutableList().also { d ->
            for (j in index until next.size) {
                d[j * 2] = next[j].first
                d[j * 2 + 1] = next[j].second
            }
        }
    }

    fun resetToDefault() {
        rows = TimeUtils.PERIOD_TIMES
        drafts = TimeUtils.PERIOD_TIMES.flatMap { (s, e) -> listOf(s, e) }
        err = ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = RoundedCornerShape(t.radii.sheet),
        title = { Text("节次时间", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column {
                Text(
                    "修改开始时间时本节时长不变、后续各节自动顺延；修改结束时间则调整本节时长并顺延后续。",
                    fontSize = t.type.caption,
                    color = p.textDim,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(t.spacing.sm))
                Column(
                    modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
                ) {
                    rows.forEachIndexed { i, row ->
                        val len = ((TimeUtils.minutesOf(row.second) ?: 0) - (TimeUtils.minutesOf(row.first) ?: 0)).coerceAtLeast(0)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(t.radii.small))
                                .background(p.surfaceAlt)
                                .padding(horizontal = t.spacing.sm, vertical = t.spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(t.spacing.xs),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("第 ${i + 1} 节", fontSize = t.type.caption, fontWeight = FontWeight.SemiBold, color = p.text)
                                Text("${len} 分钟", fontSize = t.type.eyebrow, color = p.textDim)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
                            ) {
                                PeriodTimeField(
                                    value = drafts.getOrElse(i * 2) { "" },
                                    onValueChange = { commit(i, true, it) },
                                    color = p.text,
                                    modifier = Modifier.weight(1f),
                                )
                                Text("–", fontSize = 14.sp, color = p.textDim)
                                PeriodTimeField(
                                    value = drafts.getOrElse(i * 2 + 1) { "" },
                                    onValueChange = { commit(i, false, it) },
                                    color = p.text,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                if (err.isNotEmpty()) {
                    Spacer(Modifier.height(t.spacing.xs))
                    Text(err, fontSize = t.type.caption, color = p.danger)
                }
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.heightIn(min = t.spacing.touch),
                onClick = {
                    // 输入框里还留着半截或未通过校验的草稿时不能保存，否则会把旧值当成新值落盘。
                    val draftsMatchRows = drafts == rows.flatMap { (s, e) -> listOf(s, e) }
                    if (!draftsMatchRows || !TimeUtils.validPeriodRows(rows)) {
                        err = "还有节次时间格式不正确或先后顺序有误，请检查后再保存"
                    } else {
                        onSave(rows.map { (s, e) -> TimeUtils.encodePeriod(s, e) })
                    }
                },
            ) {
                Text("保存", color = p.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { resetToDefault() }, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("恢复默认", color = p.textDim)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("取消", color = p.textDim)
                }
            }
        },
    )
}

@Composable
private fun PeriodTimeField(
    value: String,
    onValueChange: (String) -> Unit,
    color: Color,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            color = color,
            textAlign = TextAlign.Center,
        ),
        modifier = modifier,
    )
}
