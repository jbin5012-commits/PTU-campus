package com.ptu.campus.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.CookieManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.diag.Diagnostics
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 反馈诊断：先生成、先预览、用户确认后再复制。
 *
 * 不自动上传、不自动发送；文本已脱敏（见 [Diagnostics]）。
 */
@Composable
fun DiagnosticsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }

    LaunchedEffect(tick) {
        busy = true
        text = withContext(Dispatchers.IO) {
            runCatching {
                val data: AppData = vm.data
                val zhs = runCatching {
                    CookieManager.getInstance().getCookie(AppData.ZHIHUISHU_HOME)?.isNotBlank() == true
                }.getOrDefault(false)
                Diagnostics.render(
                    Diagnostics.collect(ctx, data, vm.pangguai.ui.loggedIn, zhs),
                )
            }.getOrElse { "生成诊断信息失败：${it.javaClass.simpleName}" }
        }
        busy = false
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("反馈诊断", onBack = onBack)
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = 36.dp)) {
            PtuCard(Modifier.fillMaxWidth(), color = p.accentSoft) {
                Column {
                    Text("只在本机生成", fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "诊断文本用于反馈问题时说明环境与状态，已做脱敏：不含账号、密码、验证码、Cookie、Token、" +
                            "手机号、学号、宿舍、设备编码、取件码、定位或完整接口响应。" +
                            "它不会自动上传，也不会自动发送到任何服务器或群聊。",
                        fontSize = t.type.caption, color = p.textDim, lineHeight = 18.sp,
                    )
                }
            }

            SectionLabel("预览（确认无误后再复制）")
            PtuCard(Modifier.fillMaxWidth()) {
                Column {
                    if (busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = p.accent)
                            Text("正在整理…", fontSize = t.type.caption, color = p.textDim)
                        }
                    } else {
                        SelectionContainer {
                            Text(
                                text.ifBlank { "（暂无内容）" },
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                fontFamily = FontFamily.Monospace,
                                color = p.text,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(
                    onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (cm == null) {
                            vm.note("无法访问剪贴板")
                        } else {
                            cm.setPrimaryClip(ClipData.newPlainText("ptu-campus-diagnostics", text))
                            vm.note("诊断信息已复制（${text.length} 字符）")
                        }
                    },
                    enabled = !busy && text.isNotBlank(),
                    modifier = Modifier.height(44.dp),
                ) { Text("复制诊断信息", color = p.accent) }
                TextButton(onClick = { tick++ }, enabled = !busy, modifier = Modifier.height(44.dp)) {
                    Text("重新生成", color = p.textDim)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "如果问题与崩溃有关，可先在「更多设置 → 崩溃日志」里确认记录是否存在；这里只保留崩溃类型与时间。",
                fontSize = t.type.eyebrow, color = p.textDim, lineHeight = 17.sp,
            )
        }
    }
}
