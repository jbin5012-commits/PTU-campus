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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.QrCodeView
import com.ptu.campus.wanxiao.qr.WanxiaoLocalCodeStore
import kotlinx.coroutines.delay

/**
 * 自有前端的本机动态码卡片。只消费内存快照并驱动纯算法每秒重算；
 * 不包含密钥输入框、不调用或读取官方 App、不把材料或派生密钥写到磁盘或日志。
 * 独立短信会话与 TSM 续期由本机 WanxiaoAutoManager 完成，新材料只在内存中交付给本页。
 */
@Composable
fun WanxiaoLocalCodeCard(modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val state by WanxiaoLocalCodeStore.state.collectAsStateWithLifecycle()
    val code = state.code
    var showFull by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            WanxiaoLocalCodeStore.refresh()
            delay(200L)
        }
    }
    LaunchedEffect(state.hasMaterial) {
        if (!state.hasMaterial) showFull = false
    }

    PtuCard(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("本机动态码 · 实验", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(2.dp))
                Text("纯本机计算 · 密钥仅驻留内存 · 每秒刷新", fontSize = 11.sp, color = p.textDim)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(20.dp)).background(p.accentSoft)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text(
                    if (state.code != null) "LIVE ${state.code!!.remainingSeconds}s" else if (state.hasMaterial) "重算中" else "待供料",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.error != null) p.danger else p.accent,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        if (code != null) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(220.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    QrCodeView(code.cToken, Modifier.fillMaxSize())
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "约 ${code.remainingSeconds} 秒后换码 · ${code.cToken.length} 位官方格式码值",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.accent,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    code.cToken,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.text,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "26 位码值 · 当前 ${code.totalSeconds} / ${code.periodSeconds} 秒 · 偏移 ${code.minOffset} 分 ${code.secOffset} 秒",
                    fontSize = 10.sp,
                    color = p.textDim,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showFull = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("全屏展示", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { WanxiaoLocalCodeStore.clear() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("清除本机材料", fontSize = 12.sp, color = p.danger) }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "由本机独立 TSM 账号同步、续期取得的新鲜材料在本机生成，不是官方界面截屏，也不读取或修改官方 App。已复现官方原生算法的输出，但收款端/闸机是否接受本机生成的码仍以实际验证为准；请仅用于本人账号与已获授权的测试。",
                fontSize = 11.sp,
                color = p.textDim,
                lineHeight = 17.sp,
            )
        } else {
            Text(
                state.error ?: "尚无本机材料。请在上方用本人手机号独立登录；登录后会立即同步校园卡并取料，也可在独立账号卡片中手动同步或开启自动续期。不保存密钥，App 重启后需重新同步。",
                fontSize = 12.sp,
                color = if (state.error != null) p.danger else p.textDim,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "说明：取料使用本机独立短信登录会话和 TSM 同步，不依赖官方 App 的进程或登录态，也无需电脑。取得材料后由本应用负责内存计算、每秒刷新与离线展示。",
                fontSize = 11.sp,
                color = p.textDim,
                lineHeight = 17.sp,
            )
        }
    }

    if (showFull && code != null) {
        Dialog(
            onDismissRequest = { showFull = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().background(Color.White).clickable { showFull = false }
                    .padding(horizontal = 18.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("完美校园 · 本机动态码", color = Color(0xFF111827), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("本机生成 · 非官方界面截屏", color = Color(0xFF6B7280), fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    QrCodeView(code.cToken, Modifier.fillMaxSize().padding(8.dp))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "约 ${code.remainingSeconds} 秒后换码 · 到期前保持本页",
                    color = Color(0xFF111827),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                Text("轻触任意位置退出全屏；实际受理以校园扫码设备为准", color = Color(0xFF6B7280), fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }
    }
}
