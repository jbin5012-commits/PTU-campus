package com.ptu.campus.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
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
import java.io.File
import java.io.FileOutputStream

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
    runCatching { decodeUprightBitmap(ctx, Uri.parse(uri), maxPx, maxPx <= 512)?.asImageBitmap() }.getOrNull()
}

private fun decodeUprightBitmap(ctx: Context, uri: Uri, maxPx: Int, rgb565: Boolean): android.graphics.Bitmap? {
    val sourceFile = if (uri.scheme == "file") File(uri.path.orEmpty()) else null
    var tempFile: File? = null
    val local = sourceFile ?: File.createTempFile("id-card-source-", ".img", ctx.cacheDir).also { tempFile = it }.apply {
        ctx.contentResolver.openInputStream(uri)?.use { input -> outputStream().use(input::copyTo) } ?: error("图片无法读取")
    }
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(local.path, bounds)
        val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
        require(longestSide > 0) { "图片无法读取或格式无效" }
        var sample = 1
        while (longestSide / sample > maxPx) sample *= 2
        val decoded = BitmapFactory.decodeFile(local.path, BitmapFactory.Options().apply {
            inSampleSize = sample
            if (rgb565) inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }) ?: error("图片无法解码")
        val orientation = ExifInterface(local.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        return orientDecoded(decoded, orientation, maxPx)
    } finally {
        tempFile?.delete()
    }
}

private fun orientDecoded(decoded: android.graphics.Bitmap, orientation: Int, maxPx: Int): android.graphics.Bitmap {
    if (IdCardCropGeometry.orientationAction(orientation) == ExifOrientationAction.IDENTITY) return decoded
    val matrix = Matrix()
    when (IdCardCropGeometry.orientationAction(orientation)) {
        ExifOrientationAction.FLIP_H -> matrix.setValues(floatArrayOf(-1f, 0f, decoded.width.toFloat(), 0f, 1f, 0f, 0f, 0f, 1f))
        ExifOrientationAction.ROTATE_180 -> matrix.setValues(floatArrayOf(-1f, 0f, decoded.width.toFloat(), 0f, -1f, decoded.height.toFloat(), 0f, 0f, 1f))
        ExifOrientationAction.FLIP_V -> matrix.setValues(floatArrayOf(1f, 0f, 0f, 0f, -1f, decoded.height.toFloat(), 0f, 0f, 1f))
        ExifOrientationAction.TRANSPOSE -> matrix.setValues(floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f))
        ExifOrientationAction.ROTATE_90 -> matrix.setValues(floatArrayOf(0f, -1f, decoded.height.toFloat(), 1f, 0f, 0f, 0f, 0f, 1f))
        ExifOrientationAction.TRANSVERSE -> matrix.setValues(floatArrayOf(0f, -1f, decoded.height.toFloat(), -1f, 0f, decoded.width.toFloat(), 0f, 0f, 1f))
        ExifOrientationAction.ROTATE_270 -> matrix.setValues(floatArrayOf(0f, 1f, 0f, -1f, 0f, decoded.width.toFloat(), 0f, 0f, 1f))
        ExifOrientationAction.IDENTITY -> return decoded
    }
    val upright = android.graphics.Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    val largest = maxOf(upright.width, upright.height)
    if (largest > maxPx) {
        val ratio = maxPx.toFloat() / largest
        val bounded = android.graphics.Bitmap.createScaledBitmap(upright, (upright.width * ratio).toInt().coerceAtLeast(1), (upright.height * ratio).toInt().coerceAtLeast(1), true)
        if (bounded !== upright) upright.recycle()
        if (decoded !== upright) decoded.recycle()
        return bounded
    }
    if (upright !== decoded) decoded.recycle()
    return upright
}

/** Saves the same crop viewport shown by the editor, with offsets expressed as viewport fractions. */
fun cropPreviewUri(
    ctx: Context,
    uri: String,
    scale: Float,
    offsetXFraction: Float,
    offsetYFraction: Float,
    targetW: Int = 1200,
    targetH: Int = 500,
): String {
    require(scale.isFinite() && scale in IdCardCropGeometry.MIN_SCALE..IdCardCropGeometry.MAX_SCALE)
    require(offsetXFraction.isFinite() && offsetYFraction.isFinite())
    val source = decodeUprightBitmap(ctx, Uri.parse(uri), 2048, false) ?: error("图片无法解码")
    require(targetW > 0 && targetH > 0)
    val offset = IdCardCropGeometry.clampTranslation(
        source.width.toFloat(), source.height.toFloat(), targetW.toFloat(), targetH.toFloat(), scale,
        offsetXFraction * targetW, offsetYFraction * targetH,
    )
    val factor = maxOf(targetW.toFloat() / source.width, targetH.toFloat() / source.height) * scale
    val result = android.graphics.Bitmap.createBitmap(targetW, targetH, android.graphics.Bitmap.Config.ARGB_8888)
    return try {
        val matrix = Matrix().apply {
            setValues(floatArrayOf(factor, 0f, (targetW - source.width * factor) / 2f + offset.x, 0f, factor, (targetH - source.height * factor) / 2f + offset.y, 0f, 0f, 1f))
        }
        android.graphics.Canvas(result).drawBitmap(source, matrix, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        val file = File.createTempFile("id-card-crop-", ".jpg", ctx.filesDir)
        try {
            FileOutputStream(file).use { require(result.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)) }
            Uri.fromFile(file).toString()
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
    } finally {
        source.recycle()
        result.recycle()
    }
}

fun deleteGeneratedIdCardCrop(ctx: Context, uri: String) {
    val file = runCatching { File(Uri.parse(uri).path.orEmpty()).canonicalFile }.getOrNull() ?: return
    val root = ctx.filesDir.canonicalFile
    if (file.parentFile == root && file.name.startsWith("id-card-crop-") && file.extension == "jpg") {
        UriImageCache.remove(uri)
        file.delete()
    }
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
    fun removeUri(uri: String) {
        val prefix = "$uri|"
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach(cache::remove)
    }
    fun remove(uri: String) = removeUri(uri)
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
