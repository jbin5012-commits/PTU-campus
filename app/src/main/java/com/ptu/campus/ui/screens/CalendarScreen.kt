package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.TimeUtils
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun CalendarScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val data = vm.data
    val today = LocalDate.now()
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var startText by remember(data.semesterStart) { mutableStateOf(data.semesterStart) }
    var weeksText by remember(data.totalWeeks) { mutableStateOf(data.totalWeeks.toString()) }
    var nameText by remember(data.semesterName) { mutableStateOf(data.semesterName) }

    val currentWeek = TimeUtils.weekOf(data, today)
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1
    val daysInMonth = month.lengthOfMonth()
    val cells = ((offset + daysInMonth + 6) / 7) * 7

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("校历 · 学期周次", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            PtuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { month = month.minusMonths(1) }) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "上个月", tint = p.text)
                    }
                    Text(
                        "${month.year}年${month.monthValue}月",
                        modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                        fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text,
                    )
                    IconButton(onClick = { month = month.plusMonths(1) }) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "下个月", tint = p.text)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth()) {
                    TimeUtils.WEEKDAY_CN.forEach {
                        Text(it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, color = p.textDim)
                    }
                }
                Spacer(Modifier.height(6.dp))
                for (row in 0 until cells / 7) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        for (col in 0 until 7) {
                            val idx = row * 7 + col
                            val dayNum = idx - offset + 1
                            Box(Modifier.weight(1f).height(46.dp), contentAlignment = Alignment.Center) {
                                if (dayNum in 1..daysInMonth) {
                                    val date = month.atDay(dayNum)
                                    val wk = TimeUtils.weekOf(data, date)
                                    val inSemester = wk in 1..data.totalWeeks
                                    val isToday = date == today
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(if (isToday) p.accent else if (date.dayOfWeek.value >= 6) p.surfaceAlt else androidx.compose.ui.graphics.Color.Transparent),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                dayNum.toString(), fontSize = 13.sp,
                                                color = if (isToday) p.onAccent else if (inSemester) p.text else p.textDim,
                                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                            )
                                        }
                                        Text(if (inSemester) "第${wk}周" else "假期", fontSize = 8.sp, color = if (inSemester) p.accent else p.textDim)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SectionLabel("当前学期")
            PtuCard(Modifier.fillMaxWidth()) {
                Text("${data.semesterName} · 第 $currentWeek 周（共 ${data.totalWeeks} 周）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "第 1 周周一：${TimeUtils.semesterStart(data)} · 单双周、调休按此推算",
                    fontSize = 12.sp, color = p.textDim,
                )
            }

            SectionLabel("学期配置（可修改）")
            PtuCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(value = nameText, onValueChange = { nameText = it }, label = { Text("学期名称", fontSize = 13.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = startText, onValueChange = { startText = it }, singleLine = true,
                        label = { Text("第1周周一 yyyy-MM-dd", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = weeksText, onValueChange = { weeksText = it.filter(Char::isDigit).take(2) }, singleLine = true,
                        label = { Text("总周数", fontSize = 12.sp) },
                        modifier = Modifier.weight(0.55f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        val d = TimeUtils.parseDate(startText)
                        val w = weeksText.toIntOrNull()
                        if (d == null) {
                            vm.note("日期格式应为 yyyy-MM-dd")
                        } else if (w == null || w !in 1..30) {
                            vm.note("总周数需在 1-30 之间")
                        } else {
                            vm.setSemester(d.toString(), w, nameText.trim().ifEmpty { data.semesterName })
                            vm.note("已更新学期配置")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text("保存学期配置") }
            }
        }
    }
}
