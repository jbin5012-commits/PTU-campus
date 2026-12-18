package com.ptu.campus.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 从相册选一张图（OpenDocument，可持久读取权限），返回 URI 字符串。 */
@Composable
fun rememberImagePicker(onPicked: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val latest by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            latest(uri.toString())
        }
    }
    return { runCatching { launcher.launch(arrayOf("image/*")) } }
}

/** 采样解码本地/相册图片，长边不超过 maxPx，避免 OOM。 */
suspend fun decodeUriBitmap(ctx: Context, uri: String, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
    if (uri.isBlank()) return@withContext null
    runCatching {
        val u = Uri.parse(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (longSide <= 0) return@runCatching null
        var sample = 1
        while (longSide / sample > maxPx) sample *= 2
        // 头像等小尺寸目标用 RGB_565 减半内存带宽；壁纸保持 ARGB_8888 画质。
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (maxPx <= 512) inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
        val bmp = ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) }
        bmp?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun rememberUriImage(uri: String, maxPx: Int = 1080): ImageBitmap? {
    if (uri.isBlank()) return null
    val ctx = LocalContext.current
    val key = "$uri|$maxPx"
    UriImageCache.get(key)?.let { return it }
    val state = produceState<ImageBitmap?>(initialValue = null, key) {
        val bmp = decodeUriBitmap(ctx, uri, maxPx)
        if (bmp != null) UriImageCache.put(key, bmp)
        value = bmp
    }
    return state.value
}

/** 头像 / 壁纸解码结果的内存缓存（按字节计，上限 48 MB）：同一 URI 只解码一次，切页或重组直接命中。 */
private object UriImageCache {
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, value: ImageBitmap) { cache.put(key, value) }
}

/** 用户头像：有自定义图片则显示图片，否则用昵称首字 + 渐变底。 */
@Composable
fun UserAvatar(
    name: String,
    avatarUri: String,
    size: Dp = 52.dp,
    modifier: Modifier = Modifier,
    ring: Boolean = true,
    shape: Shape = CircleShape,
    onClick: (() -> Unit)? = null,
) {
    val p = PtuTheme.palette
    val bmp = rememberUriImage(avatarUri, 256)
    val base = modifier
        .size(size)
        .clip(shape)
        .then(if (ring) Modifier.background(Color.White.copy(alpha = if (p.dark) 0.18f else 0.75f), shape) else Modifier)
        .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
    Box(base, contentAlignment = Alignment.Center) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(shape),
            )
        } else {
            Box(
                Modifier.size(size).clip(shape)
                    .background(Brush.linearGradient(listOf(p.accent, p.accent.copy(alpha = 0.55f)))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name.trim().take(1).ifBlank { "莆" },
                    color = p.onAccent,
                    fontSize = (size.value * 0.42f).sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
