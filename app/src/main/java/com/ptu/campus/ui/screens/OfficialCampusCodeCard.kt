package com.ptu.campus.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.QrCodeView
import com.ptu.campus.wanxiao.capture.OfficialCaptureOutcome
import com.ptu.campus.wanxiao.capture.OfficialCaptureState
import kotlinx.coroutines.delay

/**
 * 「官方实时码」独立卡片：只负责展示 AccessibilityService 识别到的官方画面二维码。
 * 本卡片不调用 WanxiaoClient / WanxiaoAuth / 支付接口，也不读写 IdentityInfo 中的旧码。
 */
@Composable
fun OfficialCampusCodeCard(
    capture: OfficialCaptureState,
    nowMillis: Long,
    onOpenFullscreen: () -> Unit,
    onOpenOfficial: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = PtuTheme.palette
    val context = LocalContext.current
    val liveCode = capture.activeCode(nowMillis)

    PtuCard(
        modifier = modifier.fillMaxWidth(),
        onClick = if (liveCode != null) onOpenFullscreen else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("完美校园 · 官方实时码", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(2.dp))
                Text("本机屏幕识别 · 官方独占登录 · 不联网上传", fontSize = 10.sp, color = p.textDim)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(20.dp)).background(p.accentSoft).padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text(
                    if (liveCode != null) "LIVE ${capture.remainingSeconds(nowMillis)}s" else "待取码",
                    fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.accent,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        if (liveCode != null) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(220.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    QrCodeView(liveCode, Modifier.fillMaxSize())
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "约 ${capture.remainingSeconds(nowMillis)} 秒后换码",
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.accent,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "官方二维码原始内容 · ${liveCode.length} 字符 · 到期自动隐藏",
                    fontSize = 10.sp, color = p.textDim, textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onOpenFullscreen,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) { Text("全屏显示官方实时码", fontSize = 14.sp) }
            Spacer(Modifier.height(8.dp))
            Text(
                "这是从官方 App 当前前台画面原样取出的二维码，不是本机自算的 17code。切回本页后，在倒计时结束前仍可扫描；下一枚新码由取码服务在官方页面自动更新。倒计时按整分钟估算，实际以官方与收款端为准。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
            )
        } else {
            Text(statusMessage(capture), fontSize = 12.sp, color = p.textDim, lineHeight = 19.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(if (capture.serviceConnected) "无障碍设置" else "开启取码权限", fontSize = 12.sp) }
                Button(
                    onClick = onOpenOfficial,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.weight(1f),
                ) { Text("打开官方校园码", fontSize = 12.sp) }
            }
            Spacer(Modifier.height(9.dp))
            Text(
                "开启方式：无障碍设置 → 已下载的应用 →「完美校园实时码（仅本机）」→ 开启。服务只监听窗口切换，仅在完美校园位于前台时截屏识别二维码；不读取控件文本、不保存截图、不写日志、不调用完美校园登录或支付接口。识别到的码仅留在内存，过期自动失效。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
            )
        }
    }
}

private fun statusMessage(capture: OfficialCaptureState): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        return "当前设备是 Android ${Build.VERSION.RELEASE}，需要 Android 11 或更高版本才能使用系统无障碍截屏取码；本机不会上传账号，也不会尝试登录完美校园。"
    }
    if (!capture.serviceConnected) {
        return if (capture.outcome == OfficialCaptureOutcome.UNSUPPORTED) {
            "当前设备需要 Android 11 或更高版本才能使用系统无障碍截屏取码。本机不会上传账号，也不会尝试登录完美校园。"
        } else {
            "取码服务尚未开启。请先授予下面的「完美校园实时码（仅本机）」无障碍权限，再打开完美校园的校园码页面并保持前台。本应用不登录、不占用官方会话。"
        }
    }
    return when (capture.outcome) {
        OfficialCaptureOutcome.UNSUPPORTED ->
            "当前设备需要 Android 11 或更高版本才能使用系统无障碍截屏取码；此机型未进行截屏尝试。"
        OfficialCaptureOutcome.SECURE_WINDOW ->
            "系统拒绝截取完美校园窗口（可能启用了 FLAG_SECURE 或隐私保护）。这条截屏取码路线在该机型上不可用，尚未取得官方动态码；可继续使用手动录入或官方 NFC 读卡。"
        OfficialCaptureOutcome.RATE_LIMITED ->
            "系统暂时限制了截屏频率，稍后会自动重试。"
        OfficialCaptureOutcome.NO_QR ->
            "已看到完美校园在前台，但这一帧没有解出二维码。请进入并停留在校园码二维码页面（不是条形码或加载页），保持亮屏；识别到后会自动显示。"
        OfficialCaptureOutcome.ERROR ->
            "系统暂时未能完成截屏" + (capture.errorCode?.let { "（错误码 $it）" } ?: "") + "，官方页面保持前台时会自动重试。"
        OfficialCaptureOutcome.WAITING, OfficialCaptureOutcome.IDLE ->
            "取码服务已就绪，等待完美校园进入前台。打开官方 App 的校园码页面并保持屏幕亮着；识别成功后切回本应用即可在倒计时内扫码。"
        OfficialCaptureOutcome.CAPTURED ->
            "上一枚码已过期，正在等待官方页面刷新。新二维码出现后会自动替换，过期旧码不会续期或再次展示。"
    }
}

/** 官方实时码全屏页：只重新绘制识别到的原始 payload，过期立即撤下。 */
@Composable
fun FullscreenOfficialCampusCode(payload: String, expiresAt: Long, onClose: () -> Unit) {
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(250L)
        }
    }
    if (now >= expiresAt) return
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().background(Color.White).clickable(onClick = onClose)
                .padding(horizontal = 18.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("完美校园 · 官方实时码", color = Color(0xFF111827), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                QrCodeView(payload, Modifier.fillMaxSize().padding(8.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "约 ${((expiresAt - now + 999L) / 1000L).coerceAtLeast(0L)} 秒后换码 · 到期自动隐藏",
                color = Color(0xFF111827), fontSize = 17.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text("使用官方前台画面的原始二维码内容 · 轻触任意位置退出", color = Color(0xFF6B7280), fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}
