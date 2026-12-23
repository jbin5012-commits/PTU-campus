package com.ptu.campus.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.shared.jw.GpaCalculator
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.TimeUtils

/**
 * 正方教务成绩查询面板（N305005）：学期成绩、总绩点、加权均分、及格统计，
 * 成绩按教务原始文本展示（百分制 / 五级制均保留）。
 */
@Composable
fun GradesScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val data = vm.data
    val jw = vm.jw
    val termOptions = remember { com.ptu.campus.net.JwParser.termOptions() }
    val ctx = LocalContext.current
    val termPrefs = remember(ctx) { ctx.getSharedPreferences("grade_term", android.content.Context.MODE_PRIVATE) }
    var selectedTermKey by remember {
        mutableStateOf(
            termPrefs.getString("selected", "")
                ?.takeIf { key -> com.ptu.campus.net.JwParser.termOptions().any { "${it.first}:${it.second}" == key } }
                .orEmpty(),
        )
    }
    val initialTerm = termOptions.firstOrNull { "${it.first}:${it.second}" == selectedTermKey }
        ?: termOptions.firstOrNull { it.first == data.jwXnm && it.second == data.jwXqm }
        ?: termOptions.first()
    var selectedTerm by remember(selectedTermKey, termOptions) { mutableStateOf(initialTerm) }
    val termMatchesCache = com.ptu.campus.ui.GradeCachePolicy.matches(
        data.gradesXnm, data.gradesXqm, selectedTerm.first, selectedTerm.second,
    )
    val grades = if (termMatchesCache) data.grades else emptyList()
    val updatedAt = if (termMatchesCache) data.gradesUpdatedAt else 0L
    var termMenu by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }

    // 绩点规则与加权开关放在 SharedPreferences 里而不是 data 里：它们纯粹是本地展示偏好，
    // 混进 AppData 会让 codec 与同步逻辑多背两个跟教务无关的字段。
    val prefs = remember(ctx) { ctx.getSharedPreferences(GPA_PREFS, android.content.Context.MODE_PRIVATE) }
    var gpaRule by remember {
        mutableStateOf(
            GpaCalculator.keyOf(GpaCalculator.ruleFor(prefs.getString(GPA_KEY_RULE, null) ?: "school4")),
        )
    }
    var gpaWeighted by remember { mutableStateOf(prefs.getBoolean(GPA_KEY_WEIGHTED, true)) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("成绩查询", onBack = onBack, actions = {
            Icon(Icons.Outlined.Refresh, contentDescription = "刷新成绩", tint = p.text)
        })

        PtuCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("查询学年 / 学期", fontSize = 12.sp, color = p.textDim)
            Box {
                OutlinedButton(onClick = { termMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(selectedTerm.third, color = p.text)
                }
                DropdownMenu(expanded = termMenu, onDismissRequest = { termMenu = false }) {
                    termOptions.forEach { term ->
                        DropdownMenuItem(
                            text = { Text(term.third) },
                            onClick = {
                                selectedTerm = term
                                selectedTermKey = "${term.first}:${term.second}"
                                termPrefs.edit().putString("selected", selectedTermKey).apply()
                                termMenu = false
                                vm.jwLoadGrades(term.first, term.second)
                            },
                        )
                    }
                }
            }
        }

        if (!data.jwLoggedIn) {
            PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("还没有登录教务系统", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(8.dp))
                Text("成绩查询需要正方教务登录。进入「教务系统」登录一次，之后成绩会自动随同步更新。", fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp)
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = onBack) { Text("去教务系统登录", color = p.accent) }
            }
            return@Column
        }

        if (jw.busy) {
            PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("正在查询成绩…", fontSize = 14.sp, color = p.textDim)
            }
        }

        if (jw.error.isNotBlank()) {
            PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(jw.error, fontSize = 13.sp, color = p.danger, lineHeight = 18.sp)
            }
        }

        if (grades.isEmpty()) {
            PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(if (updatedAt > 0L) "该学期暂无成绩，或成绩尚未公布" else "还没有成绩数据，点下方「查询成绩」拉取", fontSize = 13.sp, color = p.textDim)
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { vm.jwLoadGrades(selectedTerm.first, selectedTerm.second) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text("查询成绩", fontSize = 13.sp) }
            }
            return@Column
        }

        // 汇总卡
        //
        // 「总绩点」原来写的是 `grades.mapNotNull { it.gpa.toDoubleOrNull() }.average()`，
        // 也就是对教务给的 jd 做纯算术平均。这个口径有硬伤：教务对五级制和部分选修不给 jd，
        // mapNotNull 会把这些课悄悄丢掉；学分完全不参与，6 学分挂科和 0.5 学分选修权重相同。
        // 现在统一由 GpaCalculator 按学分重算，与下方「绩点同步计算」面板同一口径，
        // 两处数字不会再自相矛盾。
        val nums = grades.mapNotNull { it.numericScore }
        val credited = grades.sumOf { it.credit.toDoubleOrNull() ?: 0.0 }
        val weighted = grades.sumOf { (it.numericScore ?: 0.0) * (it.credit.toDoubleOrNull() ?: 0.0) }
        val quickGpa = GpaCalculator.compute(grades.map { it.toJwRow() }, GpaCalculator.ruleFor(gpaRule))
        // 跟随下方面板的「学分加权 / 算术平均」开关，两处永远是同一个数。
        val gpa = (if (gpaWeighted) quickGpa.overall.gpa else quickGpa.overall.mean) ?: 0.0
        val passed = grades.count { it.passed == true }

        PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "${data.gradesTerm.ifBlank { "本学期" }}成绩 · 共 ${grades.size} 门 · 加权均分 ${"%.2f".format(if (credited > 0) weighted / credited else (if (nums.isNotEmpty()) nums.average() else 0.0))}",
                fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text,
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SummaryCell("总绩点", gpa.let { "%.2f".format(it) }, p.accent)
                SummaryCell("及格", "$passed / ${grades.size}", p.green)
                SummaryCell("学分", "%.0f".format(credited), p.text)
                SummaryCell("更新", updatedAt.takeIf { it > 0L }?.let { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(it)) } ?: "—", p.textDim)
            }
        }

        Spacer(Modifier.height(10.dp))

        // 绩点同步计算：数据来自上面同一次教务查询，切换规则只做本地重算，不额外发请求。
        GradesGpaPanel(
            grades = grades,
            ruleKey = gpaRule,
            weighted = gpaWeighted,
            onRuleChange = { key ->
                gpaRule = key
                prefs.edit().putString(GPA_KEY_RULE, key).apply()
            },
            onWeightedChange = { on ->
                gpaWeighted = on
                prefs.edit().putBoolean(GPA_KEY_WEIGHTED, on).apply()
            },
            busy = jw.busy,
            onSync = { vm.jwLoadGrades(selectedTerm.first, selectedTerm.second) },
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(Modifier.height(10.dp))

        // 成绩列表
        PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("课程成绩", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.jwLoadGrades(selectedTerm.first, selectedTerm.second) }) { Text("刷新", color = p.accent, fontSize = 12.sp) }
            }
            Spacer(Modifier.height(10.dp))
            grades.forEachIndexed { idx, g ->
                if (idx > 0) Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(g.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1)
                        Spacer(Modifier.height(3.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(g.code, fontSize = 11.sp, color = p.textDim)
                            if (g.category.isNotBlank()) Text("· ${g.category}", fontSize = 11.sp, color = p.textDim)
                            if (g.examType.isNotBlank()) Text("· ${g.examType}", fontSize = 11.sp, color = p.textDim)
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            g.score, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            color = when {
                                g.passed == false -> p.danger
                                (g.numericScore ?: 0.0) >= 90.0 -> p.green
                                else -> p.text
                            },
                        )
                        if (g.gpa.isNotBlank()) Text("绩点 ${g.gpa}", fontSize = 10.sp, color = p.textDim)
                        if (g.credit.isNotBlank()) Text("${g.credit} 学分", fontSize = 10.sp, color = p.textDim)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
            OutlinedButton(
                onClick = { vm.jwLoadGrades(selectedTerm.first, selectedTerm.second) }, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) { Text("重新查询成绩", fontSize = 13.sp) }
            OutlinedButton(
                onClick = { vm.clearGrades() }, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) { Text("清空本地缓存", fontSize = 13.sp) }
        }
    }
}

@Composable
private fun SummaryCell(label: String, value: String, tint: androidx.compose.ui.graphics.Color) {
    val p = PtuTheme.palette
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = tint)
        Text(label, fontSize = 10.sp, color = p.textDim)
    }
}
