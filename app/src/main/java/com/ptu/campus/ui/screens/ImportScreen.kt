package com.ptu.campus.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.Course
import com.ptu.campus.data.Seed
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Segmented
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.TimetableImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ImportScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sourceIdx by remember { mutableStateOf(0) }
    val sources = listOf("正方教务", "学习通", Course.SOURCE_LAB)
    val source = sources[sourceIdx]
    var url by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var parsed by remember { mutableStateOf<List<Course>>(emptyList()) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var replaceSource by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.onSuccess { content ->
                text = content
                val r = TimetableImporter.parse(content, source)
                parsed = r.courses
                errors = r.errors
                status = "已读取文件：${content.length} 字符"
            }.onFailure { status = "文件读取失败：${it.message}" }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("导入课表", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 36.dp)) {
            Segmented(sources, sourceIdx, { sourceIdx = it; parsed = emptyList(); errors = emptyList(); status = "" })
            Spacer(Modifier.height(10.dp))
            Text("三来源：正方教务（课表/调休）、学习通（单双周）与实验平台（按周实验安排）。从对应平台导出 JSON/CSV 后粘贴或选文件；登录后也可从「教务 / 学习通」官方页面导入。实验平台目前为导出内容导入，不连接未公开的实验预约接口。", fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp)
            Spacer(Modifier.height(4.dp))

            SectionLabel("① 从导出地址抓取")
            PtuCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, singleLine = true,
                    label = { Text("JSON / CSV 数据地址", fontSize = 13.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cookie, onValueChange = { cookie = it }, singleLine = true,
                    label = { Text("Cookie（仅本机使用）", fontSize = 13.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        busy = true; status = "正在拉取 $source 数据…"
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { TimetableImporter.fetch(url, cookie, source) }
                            parsed = r.courses; errors = r.errors
                            status = if (r.courses.isEmpty()) "未解析到课程" else "已解析 ${r.courses.size} 门课程"
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text(if (busy) "抓取中…" else "抓取并解析") }
            }

            SectionLabel("② 粘贴导出内容")
            PtuCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text("JSON 数组 或 CSV（课程名,周几,开始节,结束节,周次,地点,教师[,实验室,实验项目,分组]）", fontSize = 12.sp) },
                    minLines = 5, maxLines = 10, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val r = TimetableImporter.parse(text, source)
                            parsed = r.courses; errors = r.errors
                            status = if (r.courses.isEmpty()) "未解析到课程" else "已解析 ${r.courses.size} 门课程"
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("解析预览", fontSize = 13.sp) }
                    OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                        Text("选择文件", fontSize = 13.sp)
                    }
                }
            }

            if (parsed.isNotEmpty()) {
                SectionLabel("预览 · 共 ${parsed.size} 门")
                PtuCard(Modifier.fillMaxWidth()) {
                    parsed.take(6).forEach { c ->
                        Text(
                            "${c.name} · 周${TimeUtils.WEEKDAY_CN[c.weekday - 1]} 第${c.startPeriod}-${c.endPeriod}节 · ${c.weeksLabel()} · ${c.room}" +
                                (if (c.labProject.isNotBlank()) " · 实验：${c.labProject}" else ""),
                            fontSize = 12.sp, color = p.text, modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                    if (parsed.size > 6) Text("… 其余 ${parsed.size - 6} 门", fontSize = 11.sp, color = p.textDim)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                vm.addCourses(parsed, if (replaceSource) source else null)
                                vm.note("已导入 ${parsed.size} 门「$source」课程")
                                onBack()
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                        ) { Text("导入并合并", fontSize = 13.sp) }
                        OutlinedButton(
                            onClick = {
                                vm.addCourses(parsed, source)
                                vm.note("已替换「$source」来源课表 · ${parsed.size} 门")
                                onBack()
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("替换该来源", fontSize = 13.sp) }
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.material3.Switch(checked = replaceSource, onCheckedChange = { replaceSource = it })
                        Text("合并时先移除同来源旧课（勾选则自动去重）", fontSize = 11.sp, color = p.textDim)
                    }
                }
            }
            if (errors.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                PtuCard(Modifier.fillMaxWidth(), color = p.dangerSoft) {
                    Text("解析提示（${errors.size}）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.danger)
                    errors.take(6).forEach { Text("· $it", fontSize = 11.sp, color = p.danger, modifier = Modifier.padding(top = 2.dp)) }
                }
            }
            if (status.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(status, fontSize = 12.sp, color = p.textDim)
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "格式示例：\n[{\"name\":\"高等数学（上）\",\"weekday\":\"周一\",\"start\":1,\"end\":2,\"weeks\":\"1-16\",\"room\":\"紫霄东区3-A203\",\"teacher\":\"黄老师\"}]\n高等数学（上）,周一,1,2,1-16,紫霄东区3-A203,黄老师\n\n实验平台示例（周次可写 3,5,7 或 [3,5,7]，只排这些周）：\n[{\"name\":\"大学物理实验\",\"weekday\":\"周二\",\"start\":5,\"end\":7,\"weeks\":[3,5,7,9],\"room\":\"实验楼A214\",\"teacher\":\"林老师\",\"labCenter\":\"物理实验中心\",\"labProject\":\"牛顿环测量\",\"labGroup\":\"第2批\"}]",
                fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
            )
        }
    }
}
