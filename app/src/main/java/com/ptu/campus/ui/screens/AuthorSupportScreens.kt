package com.ptu.campus.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.R
import com.ptu.campus.ui.AuthorSupportConfig
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AuthorScreen(onBack: () -> Unit, onSponsor: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val context = LocalContext.current
    val copy: (String, String) -> Unit = { label, value ->
        runCatching {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        }.onSuccess { Toast.makeText(context, "$label 已复制", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(context, "复制失败", Toast.LENGTH_SHORT).show() }
    }
    // 赞助码直接摊在作者简介页上：不必再点一层「赞助作者」才看得到图。
    val sponsorCode = rememberSponsorCodeBitmap()
    // 远程配置里的群号（空 / 非法时回落到包内默认）。读组合里的远程配置状态，
    // 冷启动网络拉取完成后本页自动重组，不需要重进页面。
    val remoteConfig = com.ptu.campus.remote.remoteConfig()
    val qqGroup = com.ptu.campus.remote.RemoteConfigPolicy.effectiveQqGroup(remoteConfig)
    // 应用图标不能走 Compose 的 painterResource：R.mipmap.ic_launcher 在 API 26+ 解析成
    // mipmap-anydpi-v26/ic_launcher.xml（adaptive-icon），painterResource 只接受矢量或位图，
    // 会对它抛 IllegalArgumentException: Only VectorDrawables and rasterized asset types are supported。
    val appIcon = rememberAppIconBitmap()

    Column(Modifier.fillMaxSize()) {
        TopBar("关于作者", onBack)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = t.spacing.page, vertical = t.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.xl)) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (appIcon != null) {
                        Image(
                            bitmap = appIcon.asImageBitmap(),
                            contentDescription = "PTU Campus 应用图标",
                            modifier = Modifier.size(88.dp).clip(RoundedCornerShape(24.dp)),
                        )
                    }
                    Spacer(Modifier.height(t.spacing.md))
                    Text(AuthorSupportConfig.AUTHOR_NAME, color = p.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(t.spacing.xs))
                    Text(AuthorSupportConfig.AUTHOR_INTRO, color = p.text, fontSize = t.type.body, lineHeight = 24.sp, textAlign = TextAlign.Center)
                }
            }

            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                CopyRow("项目 GitHub", AuthorSupportConfig.GITHUB_URL, Icons.AutoMirrored.Outlined.OpenInNew) { copy("GitHub 地址", AuthorSupportConfig.GITHUB_URL) }
                GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                // QQ 群号是作者页唯一受远程配置影响的文案：远程有非空群号就用远程，否则用包内默认。
                // 其它文案（作者名、简介、GitHub 地址）保持包内值不变。
                CopyRow("QQ 交流群", qqGroup, Icons.Outlined.Groups) { copy("QQ 群号", qqGroup) }
            }

            if (sponsorCode != null) {
                SponsorCodeCard(bitmap = sponsorCode) { onSponsor() }
            }

            OutlinedButton(
                onClick = onSponsor,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(t.radii.card),
                border = androidx.compose.foundation.BorderStroke(1.dp, p.line),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = p.text),
            ) {
                Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = p.accent)
                Spacer(Modifier.width(t.spacing.sm))
                Text("赞助作者", fontWeight = FontWeight.Medium)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SponsorScreen(onBack: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val context = LocalContext.current
    val sponsorUrl = AuthorSupportConfig.SPONSOR_URL.trim()
    val qrBitmap = rememberSponsorCodeBitmap()
    val qrAvailable = qrBitmap != null
    val saveQr = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) {
            val result = runCatching {
                val bitmap = qrBitmap ?: error("二维码不可用")
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                } ?: error("无法写入图片")
            }
            Toast.makeText(context, if (result.isSuccess) "二维码已保存" else "二维码保存失败", Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("赞助作者", onBack)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = t.spacing.page, vertical = t.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.lg)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = p.accent, modifier = Modifier.size(25.dp))
                    }
                    Spacer(Modifier.width(t.spacing.md))
                    Column {
                        Text("支持 PTU Campus", color = p.text, fontSize = t.type.section, fontWeight = FontWeight.SemiBold)
                        Text("感谢每一份自愿支持", color = p.textDim, fontSize = t.type.caption)
                    }
                }
                Spacer(Modifier.height(t.spacing.md))
                Text(
                    "本应用免费使用。赞助完全自愿，用于服务器和开发成本。赞助不解锁任何功能，也不影响正常使用。",
                    color = p.text,
                    fontSize = t.type.body,
                    lineHeight = 24.sp,
                )
            }

            if (qrBitmap != null) {
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.lg)) {
                    Text(
                        "赞助码",
                        color = p.text,
                        fontSize = t.type.section,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(t.spacing.md))
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "赞助码，长按可保存",
                        modifier = Modifier.align(Alignment.CenterHorizontally).size(220.dp)
                            .clip(RoundedCornerShape(t.radii.card))
                            .combinedClickable(onClick = {}, onLongClick = { saveQr.launch("ptu-campus-sponsor.png") }),
                    )
                    Spacer(Modifier.height(t.spacing.sm))
                    Text(
                        "长按赞助码可保存图片",
                        color = p.textDim,
                        fontSize = t.type.caption,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (sponsorUrl.isNotEmpty()) {
                Button(
                    onClick = {
                        runCatching {
                            val uri = android.net.Uri.parse(sponsorUrl)
                            require(uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true))
                            val intent = Intent(Intent.ACTION_VIEW, uri)
                            context.startActivity(intent)
                        }.onFailure { Toast.makeText(context, "无法打开赞助链接", Toast.LENGTH_SHORT).show() }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(t.radii.card),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent),
                ) { Text("打开赞助链接", color = p.onAccent) }
            }

            if (!qrAvailable && sponsorUrl.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.lg)) {
                    Text("赞助渠道准备中", color = p.textDim, fontSize = t.type.body, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/**
 * 把启动图标（可能是 adaptive-icon XML）渲染成位图。
 *
 * [android.content.res.Resources.getDrawable] 能正确加载 adaptive-icon 并返回可绘制的
 * AdaptiveIconDrawable，而 Compose 的 `painterResource` 只认 VectorDrawable 与位图，
 * 对 XML 会直接抛异常——「关于作者」页崩溃就是这一条。
 */
private fun appIconBitmap(context: android.content.Context, sizePx: Int = 176): Bitmap? = runCatching {
    val drawable = context.getDrawable(R.mipmap.ic_launcher) ?: return@runCatching null
    if (drawable is BitmapDrawable) return@runCatching drawable.bitmap
    Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).also { bitmap ->
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(Canvas(bitmap))
    }
}.getOrNull()

/** 页面内缓存的图标位图；应用图标不会变，按 Context 记忆一次即可。 */
@Composable
private fun rememberAppIconBitmap(): Bitmap? {
    val context = LocalContext.current
    return remember(context) { appIconBitmap(context) }
}

/**
 * 赞助码位图：先给包内的 [AuthorSupportConfig.SPONSOR_CODE_DRAWABLE]，
 * 远程地址可用时再异步替换。
 *
 * 1.9.5 起的规则：
 * - 首屏立刻显示包内图，**不等网络**、不转圈；
 * - 远程图加载成功才替换；失败 / 超时 / 不是图片 / 太大都静默保留包内图；
 * - 内存缓存，同一进程同一地址只请求一次（[com.ptu.campus.remote.RemoteSponsorImage] 负责）；
 * - 长按保存、点击放大等交互挂在同一个 bitmap 上，所以远程图自动继承这些交互。
 */
@Composable
private fun rememberSponsorCodeBitmap(): Bitmap? {
    val context = LocalContext.current
    val local = rememberLocalSponsorBitmap(context)
    // 远程地址每次都从当前配置算：配置一发布，remember/LaunchedEffect 的 key 就变了，
    // 页面会重新尝试加载新地址（旧图先在，加载成功再替换，不闪白）。
    val remoteConfig = com.ptu.campus.remote.remoteConfig()
    val remoteUrl = com.ptu.campus.remote.RemoteConfigPolicy.effectiveSponsorUrl(remoteConfig)
    // 命中内存缓存时直接用，避免闪一下包内图。
    var remote by remember(remoteUrl) { mutableStateOf(com.ptu.campus.remote.RemoteSponsorImage.peek(remoteUrl)) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    LaunchedEffect(remoteUrl) {
        if (remote != null) return@LaunchedEffect
        com.ptu.campus.remote.RemoteSponsorImage.load(remoteUrl) { bitmap ->
            // 回调在后台线程：成功就切回主线程写状态；失败（null）时什么都不做，
            // 页面继续显示包内图，不弹提示也不留 loading。
            if (bitmap != null) mainHandler.post { remote = bitmap }
        }
    }
    return remote ?: local
}

/** 包内那张赞助码的位图（远程图没到位之前、以及远程失败之后显示的都是它）。 */
@Composable
private fun rememberLocalSponsorBitmap(context: android.content.Context): Bitmap? {
    val qrId = AuthorSupportConfig.SPONSOR_CODE_DRAWABLE
    return remember(qrId) {
        if (qrId == 0) null else runCatching {
            val drawable = context.getDrawable(qrId) ?: return@runCatching null
            if (drawable is BitmapDrawable) drawable.bitmap else {
                val width = (drawable.intrinsicWidth.takeIf { it > 0 } ?: 480).coerceAtMost(1200)
                val height = (drawable.intrinsicHeight.takeIf { it > 0 } ?: 480).coerceAtMost(1200)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                    drawable.setBounds(0, 0, width, height)
                    drawable.draw(Canvas(bitmap))
                }
            }
        }.getOrNull()
    }
}

/** 作者简介页里的赞助码卡片：整张图可见，点一下进赞助页（长按可保存）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SponsorCodeCard(bitmap: Bitmap, onOpen: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val context = LocalContext.current
    val saveCode = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                } ?: error("无法写入图片")
            }.isSuccess
            Toast.makeText(context, if (ok) "赞助码已保存" else "赞助码保存失败", Toast.LENGTH_SHORT).show()
        }
    }

    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = p.accent, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(t.spacing.sm))
            Text("赞助码", color = p.text, fontSize = t.type.section, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(t.spacing.md))
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "赞助码，点击查看大图，长按保存",
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(t.radii.card))
                .combinedClickable(onClick = onOpen, onLongClick = { saveCode.launch("ptu-campus-sponsor.png") }),
            contentScale = ContentScale.Fit,
        )
        Spacer(Modifier.height(t.spacing.sm))
        Text(
            "扫码即可支持 · 长按图片保存",
            color = p.textDim,
            fontSize = t.type.caption,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CopyRow(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onClick)
            .padding(horizontal = t.spacing.lg, vertical = t.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(t.spacing.md))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = t.type.body, fontWeight = FontWeight.Medium)
            Text(value, color = p.textDim, fontSize = t.type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
        }
        Icon(Icons.Outlined.ContentCopy, contentDescription = "复制$title", tint = p.textDim, modifier = Modifier.size(20.dp))
    }
}
