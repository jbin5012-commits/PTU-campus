package com.ptu.campus.ui

import android.content.Context
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 用户协议与隐私政策。
 *
 * - [AGREEMENT_VERSION] 协议版本号：首次启动或版本号变化时弹窗，同意后存 SharedPreferences。
 * - 弹窗在主界面内容渲染前拦截，避免闪出首页。
 * - 全文存 `assets/agreement.txt`、`assets/privacy.txt`，弹窗与设置页共用 [readAssetText] 读取逻辑（IO 线程）。
 * - 「不同意」调用 [onDisagree]（由调用方 finish 退出）。
 */
object Agreement {
    // v2（1.7.0）：隐私政策新增「激活码校验服务器」的说明，数据流向变了，需要重新征得同意。
    // v3（1.8.1）：新增「匿名安装统计」的数据流说明，同样需要重新征得同意。
    const val AGREEMENT_VERSION = 3
    const val PREF_NAME = "ptu_agreement"
    const val KEY_VERSION = "agreed_version"
    const val ASSET_AGREEMENT = "agreement.txt"
    const val ASSET_PRIVACY = "privacy.txt"

    fun agreedVersion(ctx: Context): Int =
        runCatching { ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getInt(KEY_VERSION, 0) }
            .getOrDefault(0)

    /** 是否需要弹协议（首次启动或协议版本号变化）。 */
    fun needsAgreement(ctx: Context): Boolean = agreedVersion(ctx) < AGREEMENT_VERSION

    /** 记录已同意到当前版本。 */
    fun accept(ctx: Context) {
        runCatching {
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putInt(KEY_VERSION, AGREEMENT_VERSION).apply()
        }
    }

    /** 在 IO 线程读取 assets 文本；失败返回空串（不崩溃）。 */
    suspend fun readAssetText(ctx: Context, assetName: String): String =
        try {
            withContext(Dispatchers.IO) {
                ctx.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        } catch (e: Exception) {
            ""
        }
}

/** 拦截式协议弹窗：正文可滚动，勾选框 + 同意/不同意；未勾选同意按钮置灰。 */
@Composable
fun AgreementDialog(
    onAgree: () -> Unit,
    onDisagree: () -> Unit,
    text: String?,
    modifier: Modifier = Modifier,
) {
    val p = PtuTheme.palette
    var agreed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val ready = !text.isNullOrBlank()
    androidx.compose.material3.AlertDialog(
        modifier = modifier,
        onDismissRequest = { onDisagree() },
        containerColor = p.surface.copy(alpha = 1f),
        shape = RoundedCornerShape(p.cardRadius),
        title = { Text("用户协议与隐私政策", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text?.ifBlank { "协议加载失败，请退出后重试" } ?: "正在加载协议…",
                    fontSize = 16.sp, color = p.text, lineHeight = 25.sp,
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                )
                Row(Modifier.fillMaxWidth().toggleable(agreed, enabled = ready,
                    role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = { agreed = it })
                    .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = agreed, enabled = ready, onCheckedChange = null)
                    Text("我已阅读并同意", modifier = Modifier.padding(start = 10.dp), fontSize = 15.sp, color = p.text)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (agreed) onAgree() },
                enabled = agreed && ready,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) { Text("同意并继续") }
        },
        dismissButton = {
            TextButton(onClick = onDisagree) { Text("不同意", color = p.danger) }
        },
    )
}

/** 可滚动的协议/隐私政策全文页面，设置页入口共用。 */
@Composable
fun AgreementTextScreen(
    title: String,
    text: String,
    onBack: () -> Unit,
) {
    val p = PtuTheme.palette
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar(title, onBack = onBack)
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (text.isBlank()) {
                Text("内容加载失败，请稍后重试。", fontSize = 13.sp, color = p.textDim)
            } else {
                Text(
                    text, fontSize = 16.sp, color = p.text, lineHeight = 26.sp,
                )
            }
        }
    }
}

/** 设置页入口：按需在 IO 线程读取 assets 全文后展示，与弹窗共用 [Agreement.readAssetText]。 */
@Composable
fun AgreementFullScreen(
    assetName: String,
    title: String,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(assetName) {
        text = Agreement.readAssetText(ctx, assetName)
    }
    AgreementTextScreen(title = title, text = text ?: "正在加载…", onBack = onBack)
}
